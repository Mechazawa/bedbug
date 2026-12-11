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
 * Vibrant pack hands its frame in (VibrantPack.encodesFrames), and drawn back over itself through
 * `colour_grade.glsl`, one triangle covering the screen, as a pipeline of the game's own device. A
 * grade that leaves every pixel alone draws nothing, unless the frame has to be read back. A grade
 * naming a tone mapper first has `exposure.glsl` draw the frame's adapted average into one texel,
 * from the copy and the average it drew last, which the grade then reads.
 * Such a grade also draws what Bedrock's local exposure reads, which the grade lays over the scene
 * light before anything else: `local_grid.glsl` and `local_filter.glsl` build and filter the bilateral
 * grid of the log luminance, and `local_blur.glsl` blurs the log luminance at a sixteenth of the frame.
 * Beside those, Bedrock's bloom: `bloom_down.glsl` takes the scene light to a quarter of the frame and
 * `bloom_blur.glsl` blurs it, and the grade adds a share of it to the scene light.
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
    private static ScreenPipeline bloomDownPipeline;
    private static ScreenPipeline bloomBlurPipeline;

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
    /** The bilateral grid as built, as filtered, and the blurred log luminance, sized to the frame. */
    private static Target rawGrid;
    private static Target grid;
    private static Target blur;
    /** The scene light at a quarter of the frame, and the same blurred: Bedrock's bloom. */
    private static Target bloomDown;
    private static Target bloom;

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
        bloomDownPipeline = ScreenPipeline.registerSixteenBits(BLOOM_LABEL, "bloom_down", "LocalExposure",
            "InSampler");
        bloomBlurPipeline = ScreenPipeline.registerSixteenBits(BLOOM_LABEL, "bloom_blur", "LocalExposure",
            "InSampler");
    }

    public static void draw(RenderTarget target, GradeUniforms grade) {
        boolean encoded = VibrantPack.encodesFrames();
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
        int blurAcross = Math.max(1, width / EngineValues.LOCAL_EXPOSURE_BLUR_SCALE);
        int blurDown = Math.max(1, height / EngineValues.LOCAL_EXPOSURE_BLUR_SCALE);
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
        int bloomAcross = Math.max(1, width / EngineValues.BLOOM_SCALE);
        int bloomTall = Math.max(1, height / EngineValues.BLOOM_SCALE);
        if (bloom == null || !bloom.fits(bloomAcross, bloomTall)) {
            if (bloom != null) {
                bloomDown.close();
                bloom.close();
            }
            bloomDown = Target.of(BLOOM_LABEL, bloomAcross, bloomTall, true);
            bloom = Target.of(BLOOM_LABEL, bloomAcross, bloomTall, true);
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
            exposeLocally(encoder, copied, cellsAcross, cellsDown, blurAcross, blurDown);
            bloomDownPipeline.draw(encoder, bloomDown.view(), localUniforms,
                new ScreenPipeline.Bound("InSampler", copied, FilterMode.LINEAR));
            bloomBlurPipeline.draw(encoder, bloom.view(), localUniforms,
                new ScreenPipeline.Bound("InSampler", bloomDown.view(), FilterMode.NEAREST));
        }
        pipeline.draw(encoder, target.getColorTextureView(), uniforms,
            new ScreenPipeline.Bound("InSampler", copied, FilterMode.NEAREST),
            new ScreenPipeline.Bound("AverageSampler", AVERAGES[latest].view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("GridSampler", grid.view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("BlurSampler", blur.view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("BloomSampler", bloom.view(), FilterMode.LINEAR));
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

    /**
     * Draws what Bedrock's local exposure reads: the bilateral grid of the frame's log luminance, built
     * and then filtered across its cells, and the log luminance blurred at a sixteenth of the frame.
     */
    private static void exposeLocally(CommandEncoder encoder, GpuTextureView copied, int cellsAcross,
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
        gridPipeline.draw(encoder, rawGrid.view(), localUniforms,
            new ScreenPipeline.Bound("InSampler", copied, FilterMode.LINEAR));
        filterPipeline.draw(encoder, grid.view(), localUniforms,
            new ScreenPipeline.Bound("InSampler", rawGrid.view(), FilterMode.NEAREST));
        blurPipeline.draw(encoder, blur.view(), localUniforms,
            new ScreenPipeline.Bound("InSampler", copied, FilterMode.LINEAR));
    }
    //?} else {
    /*// Before 26 the frame is left as drawn, and the conversion names every grade a pack ships.
    public static void register() {
    }

    public static void draw(RenderTarget target, GradeUniforms grade) {
    }
    *///?}
}
