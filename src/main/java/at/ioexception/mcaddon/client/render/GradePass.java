package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} elif >=26 {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Grades, exposes and tone maps the finished frame of the world, before the heads-up display is
 * drawn over it.
 *
 * The frame is copied aside through `frame_decode.glsl`, which reads back the encoding the Bedbug
 * Vibrant pack hands its frame in (VibrantState.encodesFrames), and drawn back over itself through
 * `colour_grade.glsl`, one triangle covering the screen, as a pipeline of the game's own device. A
 * grade that leaves every pixel alone draws nothing, unless the frame has to be read back. A grade
 * naming a tone mapper first has `exposure.glsl` draw the frame's adapted average into one texel,
 * from the copy and the average it drew last, which the grade then reads.
 * Such a grade also draws Bedrock's bloom pyramid and what its local exposure reads, in the order of
 * Bedrock's post chain: the pyramid's six levels on the way down (`bloom_down.glsl`), the bilateral grid
 * of the log luminance from the second level (`local_grid.glsl`) and the Gaussian of the fourth
 * (`local_blur.glsl`), the pyramid's way up (`bloom_up.glsl`), and the grid filtered across its cells
 * (`local_filter.glsl`). The grade then lays the local exposure over the scene light and adds a share of
 * the pyramid after it.
 * Before 26 nothing is drawn.
 */
public final class GradePass {
    private static final String LABEL = "mcaddon colour grade";
    private static final String EXPOSURE_LABEL = "mcaddon auto exposure";
    private static final String LOCAL_LABEL = "mcaddon local exposure";
    private static final String BLOOM_LABEL = "mcaddon bloom";

    /** Four rows of four, in the std140 layout `exposure.glsl` declares. */
    private static final int EXPOSURE_BYTES = 4 * 4 * Float.BYTES;
    /** One row of four, in the std140 layout `frame_decode.glsl` declares. */
    private static final int DECODE_BYTES = 4 * Float.BYTES;
    /** Three rows of four, in the std140 layout `local_block.glsl` declares. */
    private static final int LOCAL_BYTES = 3 * 4 * Float.BYTES;
    /** The bilateral grid's slices of log luminance, as `local_exposure.glsl` lays them out. */
    private static final int SLICES = 32;

    /** A pause longer than this starts the average afresh, as a frame after it shows another place. */
    private static final float LONGEST_ADAPTATION = 1f;

    private GradePass() {
    }

    //? if >=26 {
    private static ScreenPipeline pipeline;
    private static ScreenPipeline decodePipeline;
    private static ScreenPipeline exposurePipeline;
    private static ScreenPipeline gridPipeline;
    private static ScreenPipeline filterPipeline;
    private static ScreenPipeline blurPipeline;
    private static ScreenPipeline bloomFirstPipeline;
    private static ScreenPipeline bloomDownPipeline;
    private static ScreenPipeline bloomUpPipeline;

    private static GpuBuffer uniforms;
    private static GpuBuffer exposureUniforms;
    private static GpuBuffer localUniforms;
    private static GpuBuffer decodeUniforms;
    /** The frame as the grade's passes read it. */
    private static Target frame;
    /** The adapted average this frame draws and the one the last frame drew, swapped every frame. */
    private static final Target[] AVERAGES = new Target[2];
    private static int latest;
    private static long lastExposed;
    /** The bilateral grid as built and as filtered, and the blurred log luminance, sized to the frame. */
    private static Target rawGrid;
    private static Target grid;
    private static Target blur;
    /** The bloom pyramid from half the frame down, as the way down draws it. */
    private static final Target[] DOWN = new Target[EngineValues.BLOOM_LEVELS];
    /** The pyramid's levels but the last, as the way up leaves them. */
    private static final Target[] UP = new Target[EngineValues.BLOOM_LEVELS - 1];

    /** A texture a pass draws into and a later one reads. */
    private record Target(GpuTexture texture, GpuTextureView view) {
        /** 26.1.2 offers no sixteen bit format, so there the copy keeps eight bits a channel. */
        static Target of(String label, int width, int height, boolean sixteenBits) {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture(() -> label,
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                //? if >=26.3 {
                /*sixteenBits ? com.mojang.renderpearl.api.GpuFormat.RGBA16_FLOAT
                    : com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,
                *///?} elif >=26.2 {
                sixteenBits ? com.mojang.blaze3d.GpuFormat.RGBA16_FLOAT : com.mojang.blaze3d.GpuFormat.RGBA8_UNORM,
                //?} else {
                /*com.mojang.blaze3d.textures.TextureFormat.RGBA8,
                *///?}
                width, height, 1, 1);
            return new Target(texture, device.createTextureView(texture));
        }

        boolean fits(int width, int height) {
            return texture.getWidth(0) == width && texture.getHeight(0) == height;
        }

        void close() {
            view.close();
            texture.close();
        }
    }

    /** Builds the pass's pipelines. */
    public static void register() {
        decodePipeline = ScreenPipeline.registerSixteenBits(LABEL, "frame_decode", "FrameDecode", "InSampler");
        pipeline = ScreenPipeline.register(LABEL, "colour_grade", false, "ColourGrade", "InSampler",
            "AverageSampler", "GridSampler", "BlurSampler", "BloomSampler");
        exposurePipeline = ScreenPipeline.register(EXPOSURE_LABEL, "exposure", false, "AutoExposure", "InSampler",
            "LastSampler");
        gridPipeline = ScreenPipeline.register(LOCAL_LABEL, "local_grid", false, "LocalExposure", "InSampler");
        filterPipeline = ScreenPipeline.register(LOCAL_LABEL, "local_filter", false, "LocalExposure", "InSampler");
        blurPipeline = ScreenPipeline.register(LOCAL_LABEL, "local_blur", false, "LocalExposure", "InSampler");
        bloomFirstPipeline = ScreenPipeline.registerSixteenBits(BLOOM_LABEL, "bloom_first", "LocalExposure",
            "InSampler");
        bloomDownPipeline = ScreenPipeline.registerSixteenBits(BLOOM_LABEL, "bloom_down", "LocalExposure",
            "InSampler");
        bloomUpPipeline = ScreenPipeline.registerSixteenBits(BLOOM_LABEL, "bloom_up", "LocalExposure",
            "InSampler", "LowerSampler");
    }

    public static void draw(RenderTarget target, GradeUniforms grade) {
        boolean encoded = VibrantState.encodesFrames();
        if (grade.leavesFrameAlone() && !encoded) {
            lastExposed = 0;
            return;
        }

        GpuDevice device = RenderSystem.getDevice();
        GpuTexture colour = target.getColorTexture();
        int width = colour.getWidth(0);
        int height = colour.getHeight(0);
        if (uniforms == null) {
            uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
                GradeUniforms.BYTES);
            exposureUniforms = device.createBuffer(() -> EXPOSURE_LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, EXPOSURE_BYTES);
            localUniforms = device.createBuffer(() -> LOCAL_LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, LOCAL_BYTES);
            decodeUniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
                DECODE_BYTES);
            for (int index = 0; index < AVERAGES.length; index++) {
                AVERAGES[index] = Target.of(EXPOSURE_LABEL, 1, 1, false);
            }
        }
        int cellsAcross = Math.max(1, width / EngineValues.LOCAL_EXPOSURE_CELL);
        int cellsDown = Math.max(1, height / EngineValues.LOCAL_EXPOSURE_CELL);
        int blurAcross = levelSize(width, EngineValues.LOCAL_BLUR_LEVEL);
        int blurDown = levelSize(height, EngineValues.LOCAL_BLUR_LEVEL);
        if (grid == null || !grid.fits(cellsAcross * SLICES, cellsDown)) {
            if (grid != null) {
                rawGrid.close();
                grid.close();
            }
            rawGrid = Target.of(LOCAL_LABEL, cellsAcross * SLICES, cellsDown, false);
            grid = Target.of(LOCAL_LABEL, cellsAcross * SLICES, cellsDown, false);
        }
        if (frame == null || !frame.fits(width, height)) {
            if (frame != null) frame.close();
            frame = Target.of(LABEL, width, height, true);
        }
        if (blur == null || !blur.fits(blurAcross, blurDown)) {
            if (blur != null) blur.close();
            blur = Target.of(LOCAL_LABEL, blurAcross, blurDown, false);
        }
        for (int level = 0; level < DOWN.length; level++) {
            int across = levelSize(width, level + 1);
            int down = levelSize(height, level + 1);
            if (DOWN[level] != null && DOWN[level].fits(across, down)) continue;
            if (DOWN[level] != null) DOWN[level].close();
            DOWN[level] = Target.of(BLOOM_LABEL, across, down, true);
            if (level < UP.length) {
                if (UP[level] != null) UP[level].close();
                UP[level] = Target.of(BLOOM_LABEL, across, down, true);
            }
        }

        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoder.writeToBuffer(uniforms.slice(), grade.write(stack.malloc(GradeUniforms.BYTES)));
        }
        // The exposure passes read the copy too, so it is taken before them.
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(DECODE_BYTES).order(ByteOrder.nativeOrder());
            buffer.putFloat(encoded ? 1 : 0).putFloat(0).putFloat(0).putFloat(0);
            encoder.writeToBuffer(decodeUniforms.slice(), buffer.flip());
        }
        decodePipeline.draw(encoder, frame.view(), decodeUniforms,
            new ScreenPipeline.Bound("InSampler", target.getColorTextureView(), FilterMode.NEAREST));
        GpuTextureView copied = frame.view();
        if (grade.toneMaps()) {
            expose(encoder, copied);
            bloomAndExposeLocally(encoder, copied, cellsAcross, cellsDown, blurAcross, blurDown);
        }
        pipeline.draw(encoder, target.getColorTextureView(), uniforms,
            new ScreenPipeline.Bound("InSampler", copied, FilterMode.NEAREST),
            new ScreenPipeline.Bound("AverageSampler", AVERAGES[latest].view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("GridSampler", grid.view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("BlurSampler", blur.view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("BloomSampler", UP[0].view(), FilterMode.NEAREST));
    }

    /** Draws this frame's adapted average from the copy of the frame and the last average. */
    private static void expose(CommandEncoder encoder, GpuTextureView copied) {
        long now = System.nanoTime();
        float seconds = lastExposed == 0 ? -1 : (now - lastExposed) / 1e9f;
        if (seconds > LONGEST_ADAPTATION) seconds = -1;
        lastExposed = now;
        int last = latest;
        latest = 1 - latest;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(EXPOSURE_BYTES).order(ByteOrder.nativeOrder());
            buffer.putFloat(EngineValues.GENERIC_CONTRAST).putFloat(EngineValues.GENERIC_SCALE)
                .putFloat(EngineValues.GENERIC_OFFSET).putFloat(EngineValues.GENERIC_CROSSTALK);
            buffer.putFloat(EngineValues.GENERIC_CROSS_SATURATION).putFloat(AutoExposure.REFERENCE)
                .putFloat(seconds).putFloat(EngineValues.ADAPTIVE_TIME);
            buffer.putFloat(EngineValues.HISTOGRAM_MIN_LOG).putFloat(EngineValues.HISTOGRAM_RANGE)
                .putFloat(EngineValues.QUANTILE_LOW).putFloat(EngineValues.QUANTILE_HIGH);
            buffer.putFloat(EngineValues.LIGHT_ADAPTATION).putFloat(EngineValues.DARK_ADAPTATION)
                .putFloat(EngineValues.HISTOGRAM_CENTRE_WEIGHT).putFloat(0);
            encoder.writeToBuffer(exposureUniforms.slice(), buffer.flip());
        }
        exposurePipeline.draw(encoder, AVERAGES[latest].view(), exposureUniforms,
            new ScreenPipeline.Bound("InSampler", copied, FilterMode.LINEAR),
            new ScreenPipeline.Bound("LastSampler", AVERAGES[last].view(), FilterMode.NEAREST));
    }

    /** A level's size along one axis, the frame's halved `level` times, as Bedrock halves it. */
    private static int levelSize(int frame, int level) {
        return Math.max(1, frame >> level);
    }

    /**
     * Draws the bloom pyramid and what Bedrock's local exposure reads from it: the bilateral grid of the
     * second level's log luminance, built and then filtered across its cells, and the fourth level's
     * log luminance blurred, each read before the way up adds into its level.
     */
    private static void bloomAndExposeLocally(CommandEncoder encoder, GpuTextureView copied, int cellsAcross,
        int cellsDown, int blurAcross, int blurDown) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(LOCAL_BYTES).order(ByteOrder.nativeOrder());
            buffer.putFloat(EngineValues.GENERIC_CONTRAST).putFloat(EngineValues.GENERIC_SCALE)
                .putFloat(EngineValues.GENERIC_OFFSET).putFloat(EngineValues.GENERIC_CROSSTALK);
            buffer.putFloat(EngineValues.GENERIC_CROSS_SATURATION).putFloat(AutoExposure.REFERENCE)
                .putFloat(0).putFloat(0);
            buffer.putFloat(cellsAcross).putFloat(cellsDown).putFloat(blurAcross).putFloat(blurDown);
            encoder.writeToBuffer(localUniforms.slice(), buffer.flip());
        }
        bloomFirstPipeline.draw(encoder, DOWN[0].view(), localUniforms,
            new ScreenPipeline.Bound("InSampler", copied, FilterMode.LINEAR));
        for (int level = 1; level < DOWN.length; level++) {
            bloomDownPipeline.draw(encoder, DOWN[level].view(), localUniforms,
                new ScreenPipeline.Bound("InSampler", DOWN[level - 1].view(), FilterMode.NEAREST));
        }
        gridPipeline.draw(encoder, rawGrid.view(), localUniforms,
            new ScreenPipeline.Bound("InSampler", DOWN[EngineValues.LOCAL_GRID_LEVEL - 1].view(), FilterMode.NEAREST));
        blurPipeline.draw(encoder, blur.view(), localUniforms,
            new ScreenPipeline.Bound("InSampler", DOWN[EngineValues.LOCAL_BLUR_LEVEL - 1].view(), FilterMode.NEAREST));
        for (int level = UP.length - 1; level >= 0; level--) {
            GpuTextureView lower = level == UP.length - 1 ? DOWN[level + 1].view() : UP[level + 1].view();
            bloomUpPipeline.draw(encoder, UP[level].view(), localUniforms,
                new ScreenPipeline.Bound("InSampler", DOWN[level].view(), FilterMode.NEAREST),
                new ScreenPipeline.Bound("LowerSampler", lower, FilterMode.NEAREST));
        }
        filterPipeline.draw(encoder, grid.view(), localUniforms,
            new ScreenPipeline.Bound("InSampler", rawGrid.view(), FilterMode.NEAREST));
    }
    //?} else {
    /*// Before 26 the frame is left as drawn, and the conversion names every grade a pack ships.
    public static void register() {
    }

    public static void draw(RenderTarget target, GradeUniforms grade) {
    }
    *///?}
}
