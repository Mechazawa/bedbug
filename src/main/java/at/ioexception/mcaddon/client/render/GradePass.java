package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} elif >=26 {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
//? if >=26.4 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
*///?} elif >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?}
import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Grades, exposes and tone maps the finished frame of the world, before the heads-up display is
 * drawn over it.
 *
 * The frame is copied aside and drawn back over itself through `colour_grade.glsl`, one triangle
 * covering the screen, as a pipeline of the game's own device. A grade that leaves every pixel alone
 * draws nothing. A grade naming a tone mapper first has `exposure.glsl` draw the frame's adapted
 * average into one texel, from the copy and the average it drew last, which the grade then reads.
 * Such a grade also draws what Bedrock's local exposure reads, which the grade lays over the scene
 * light before anything else: `local_grid.glsl` and `local_filter.glsl` build and filter the bilateral
 * grid of the log luminance, and `local_blur.glsl` blurs the log luminance at a sixteenth of the frame.
 * Before 26 nothing is drawn.
 */
public final class GradePass {
    private static final String LABEL = "mcaddon colour grade";
    private static final String EXPOSURE_LABEL = "mcaddon auto exposure";
    private static final String LOCAL_LABEL = "mcaddon local exposure";

    /** Four rows of four, in the std140 layout `exposure.glsl` declares. */
    private static final int EXPOSURE_BYTES = 4 * 4 * Float.BYTES;
    /** Three rows of four, in the std140 layout `local_block.glsl` declares. */
    private static final int LOCAL_BYTES = 3 * 4 * Float.BYTES;
    /** The bilateral grid's slices of log luminance, as `local_exposure.glsl` lays them out. */
    private static final int SLICES = 32;

    /** A pause longer than this starts the average afresh, as a frame after it shows another place. */
    private static final float LONGEST_ADAPTATION = 1f;

    private GradePass() {
    }

    //? if >=26 {
    private static RenderPipeline pipeline;
    private static RenderPipeline exposurePipeline;
    private static RenderPipeline gridPipeline;
    private static RenderPipeline filterPipeline;
    private static RenderPipeline blurPipeline;

    private static GpuBuffer uniforms;
    private static GpuBuffer exposureUniforms;
    private static GpuBuffer localUniforms;
    private static GpuTexture copy;
    private static GpuTextureView copyView;
    /** The adapted average this frame draws and the one the last frame drew, swapped every frame. */
    private static final Target[] AVERAGES = new Target[2];
    private static int latest;
    private static long lastExposed;
    /** The bilateral grid as built, as filtered, and the blurred log luminance, sized to the frame. */
    private static Target rawGrid;
    private static Target grid;
    private static Target blur;

    /** A texture a pass draws into and a later one reads. */
    private record Target(GpuTexture texture, GpuTextureView view) {
        static Target of(String label, int width, int height) {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture(() -> label,
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                //? if >=26.3 {
                /*com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,
                *///?} elif >=26.2 {
                com.mojang.blaze3d.GpuFormat.RGBA8_UNORM,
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

    /** A texture a pass reads under a sampler's name. */
    private record Bound(String name, GpuTextureView view, FilterMode filter) {
    }

    /**
     * Builds the pass's pipelines. Before 26.3 it joins the game's own list, which the shader manager
     * compiles as resources load; from 26.3 the game compiles a pipeline the first time it is used.
     */
    public static void register() {
        pipeline = register("colour_grade", "ColourGrade", "InSampler", "AverageSampler", "GridSampler",
            "BlurSampler");
        exposurePipeline = register("exposure", "AutoExposure", "InSampler", "LastSampler");
        gridPipeline = register("local_grid", "LocalExposure", "InSampler");
        filterPipeline = register("local_filter", "LocalExposure", "InSampler");
        blurPipeline = register("local_blur", "LocalExposure", "InSampler");
    }

    private static RenderPipeline register(String shader, String block, String... samplers) {
        //? if >=26.3 {
        /*return Platform.screenPipeline(McAddon.id("pipeline/" + shader), McAddon.id("post/" + shader + "_spirv"),
            block, samplers);
        *///?} else {
        return net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/" + shader), McAddon.id("post/" + shader), block, samplers));
        //?}
    }

    public static void draw(RenderTarget target, GradeUniforms grade) {
        if (grade.leavesFrameAlone()) {
            lastExposed = 0;
            return;
        }

        GpuDevice device = RenderSystem.getDevice();
        GpuTexture colour = target.getColorTexture();
        int width = colour.getWidth(0);
        int height = colour.getHeight(0);
        if (copy == null || copy.getWidth(0) != width || copy.getHeight(0) != height) {
            if (copy != null) {
                copyView.close();
                copy.close();
            }
            copy = device.createTexture(() -> LABEL, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                colour.getFormat(), width, height, 1, 1);
            copyView = device.createTextureView(copy);
        }
        if (uniforms == null) {
            uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
                GradeUniforms.BYTES);
            exposureUniforms = device.createBuffer(() -> EXPOSURE_LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, EXPOSURE_BYTES);
            localUniforms = device.createBuffer(() -> LOCAL_LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, LOCAL_BYTES);
            for (int index = 0; index < AVERAGES.length; index++) {
                AVERAGES[index] = Target.of(EXPOSURE_LABEL, 1, 1);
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
            rawGrid = Target.of(LOCAL_LABEL, cellsAcross * SLICES, cellsDown);
            grid = Target.of(LOCAL_LABEL, cellsAcross * SLICES, cellsDown);
        }
        if (blur == null || !blur.fits(blurAcross, blurDown)) {
            if (blur != null) blur.close();
            blur = Target.of(LOCAL_LABEL, blurAcross, blurDown);
        }

        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoder.writeToBuffer(uniforms.slice(), grade.write(stack.malloc(GradeUniforms.BYTES)));
        }
        encoder.copyTextureToTexture(colour, copy, 0, 0, 0, 0, 0, width, height);
        if (grade.toneMaps()) {
            expose(encoder);
            exposeLocally(encoder, cellsAcross, cellsDown, blurAcross, blurDown);
        }
        screen(encoder, LABEL, target.getColorTextureView(), pipeline, "ColourGrade", uniforms,
            new Bound("InSampler", copyView, FilterMode.NEAREST),
            new Bound("AverageSampler", AVERAGES[latest].view(), FilterMode.NEAREST),
            new Bound("GridSampler", grid.view(), FilterMode.NEAREST),
            new Bound("BlurSampler", blur.view(), FilterMode.LINEAR));
    }

    /** Draws this frame's adapted average from the copy of the frame and the last average. */
    private static void expose(CommandEncoder encoder) {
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
                .putFloat(0).putFloat(0);
            encoder.writeToBuffer(exposureUniforms.slice(), buffer.flip());
        }
        screen(encoder, EXPOSURE_LABEL, AVERAGES[latest].view(), exposurePipeline, "AutoExposure", exposureUniforms,
            new Bound("InSampler", copyView, FilterMode.LINEAR),
            new Bound("LastSampler", AVERAGES[last].view(), FilterMode.NEAREST));
    }

    /**
     * Draws what Bedrock's local exposure reads: the bilateral grid of the frame's log luminance, built
     * and then filtered across its cells, and the log luminance blurred at a sixteenth of the frame.
     */
    private static void exposeLocally(CommandEncoder encoder, int cellsAcross, int cellsDown, int blurAcross,
        int blurDown) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(LOCAL_BYTES).order(ByteOrder.nativeOrder());
            buffer.putFloat(EngineValues.GENERIC_CONTRAST).putFloat(EngineValues.GENERIC_SCALE)
                .putFloat(EngineValues.GENERIC_OFFSET).putFloat(EngineValues.GENERIC_CROSSTALK);
            buffer.putFloat(EngineValues.GENERIC_CROSS_SATURATION).putFloat(AutoExposure.REFERENCE)
                .putFloat(0).putFloat(0);
            buffer.putFloat(cellsAcross).putFloat(cellsDown).putFloat(blurAcross).putFloat(blurDown);
            encoder.writeToBuffer(localUniforms.slice(), buffer.flip());
        }
        screen(encoder, LOCAL_LABEL, rawGrid.view(), gridPipeline, "LocalExposure", localUniforms,
            new Bound("InSampler", copyView, FilterMode.LINEAR));
        screen(encoder, LOCAL_LABEL, grid.view(), filterPipeline, "LocalExposure", localUniforms,
            new Bound("InSampler", rawGrid.view(), FilterMode.NEAREST));
        screen(encoder, LOCAL_LABEL, blur.view(), blurPipeline, "LocalExposure", localUniforms,
            new Bound("InSampler", copyView, FilterMode.LINEAR));
    }

    /** Draws one screen covering triangle into `into` through `pipeline`. */
    private static void screen(CommandEncoder encoder, String label, GpuTextureView into, RenderPipeline pipeline,
        String block, GpuBuffer buffer, Bound... samplers) {
        try (RenderPass pass = Platform.screenPass(encoder, () -> label, into)) {
            //? if >=26.4 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            *///?} elif >=26.3 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            *///?} else {
            pass.setPipeline(pipeline);
            //?}
            pass.setUniform(block, buffer);
            for (Bound sampler : samplers) {
                //? if >=26.3 {
                /*pass.setUniform(sampler.name(), sampler.view(),
                    RenderSystem.getSamplerCache().getClampToEdge(sampler.filter()));
                *///?} else {
                pass.bindTexture(sampler.name(), sampler.view(),
                    RenderSystem.getSamplerCache().getClampToEdge(sampler.filter()));
                //?}
            }
            Platform.drawScreenTriangle(pass);
        }
    }
    //?} else {
    /*// Before 26 the frame is left as drawn, and the conversion names every grade a pack ships.
    public static void register() {
    }

    public static void draw(RenderTarget target, GradeUniforms grade) {
    }
    *///?}
}
