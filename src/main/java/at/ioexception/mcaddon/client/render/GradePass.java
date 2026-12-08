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
 * Before 26 nothing is drawn.
 */
public final class GradePass {
    private static final String LABEL = "mcaddon colour grade";
    private static final String EXPOSURE_LABEL = "mcaddon auto exposure";

    /** Four rows of four, in the std140 layout `exposure.glsl` declares. */
    private static final int EXPOSURE_BYTES = 4 * 4 * Float.BYTES;

    /** A pause longer than this starts the average afresh, as a frame after it shows another place. */
    private static final float LONGEST_ADAPTATION = 1f;

    private GradePass() {
    }

    //? if >=26 {
    private static RenderPipeline pipeline;
    private static RenderPipeline exposurePipeline;

    private static GpuBuffer uniforms;
    private static GpuBuffer exposureUniforms;
    private static GpuTexture copy;
    private static GpuTextureView copyView;
    /** The adapted average this frame draws and the one the last frame drew, swapped every frame. */
    private static final GpuTexture[] AVERAGES = new GpuTexture[2];
    private static final GpuTextureView[] AVERAGE_VIEWS = new GpuTextureView[2];
    private static int latest;
    private static long lastExposed;

    /**
     * Builds the pass's pipelines. Before 26.3 it joins the game's own list, which the shader manager
     * compiles as resources load; from 26.3 the game compiles a pipeline the first time it is used.
     */
    public static void register() {
        //? if >=26.3 {
        /*pipeline = Platform.screenPipeline(McAddon.id("pipeline/colour_grade"),
            McAddon.id("post/colour_grade_spirv"), "ColourGrade", "InSampler", "AverageSampler");
        exposurePipeline = Platform.screenPipeline(McAddon.id("pipeline/auto_exposure"),
            McAddon.id("post/exposure_spirv"), "AutoExposure", "InSampler", "LastSampler");
        *///?} else {
        pipeline = net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/colour_grade"), McAddon.id("post/colour_grade"), "ColourGrade", "InSampler",
            "AverageSampler"));
        exposurePipeline = net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/auto_exposure"), McAddon.id("post/exposure"), "AutoExposure", "InSampler",
            "LastSampler"));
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
            for (int index = 0; index < AVERAGES.length; index++) {
                AVERAGES[index] = device.createTexture(() -> EXPOSURE_LABEL,
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
                    //? if >=26.3 {
                    /*com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,
                    *///?} elif >=26.2 {
                    com.mojang.blaze3d.GpuFormat.RGBA8_UNORM,
                    //?} else {
                    /*com.mojang.blaze3d.textures.TextureFormat.RGBA8,
                    *///?}
                    1, 1, 1, 1);
                AVERAGE_VIEWS[index] = device.createTextureView(AVERAGES[index]);
            }
        }

        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoder.writeToBuffer(uniforms.slice(), grade.write(stack.malloc(GradeUniforms.BYTES)));
        }
        encoder.copyTextureToTexture(colour, copy, 0, 0, 0, 0, 0, width, height);
        if (grade.toneMaps()) expose(encoder);
        try (RenderPass pass = Platform.screenPass(encoder, () -> LABEL, target.getColorTextureView())) {
            //? if >=26.4 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            *///?} elif >=26.3 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            *///?} else {
            pass.setPipeline(pipeline);
            //?}
            pass.setUniform("ColourGrade", uniforms);
            //? if >=26.3 {
            /*pass.setUniform("InSampler", copyView,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("AverageSampler", AVERAGE_VIEWS[latest],
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            *///?} else {
            pass.bindTexture("InSampler", copyView,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.bindTexture("AverageSampler", AVERAGE_VIEWS[latest],
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            //?}
            Platform.drawScreenTriangle(pass);
        }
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
        try (RenderPass pass = Platform.screenPass(encoder, () -> EXPOSURE_LABEL, AVERAGE_VIEWS[latest])) {
            //? if >=26.4 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(exposurePipeline, pass.activeSubpass()));
            *///?} elif >=26.3 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(exposurePipeline));
            *///?} else {
            pass.setPipeline(exposurePipeline);
            //?}
            pass.setUniform("AutoExposure", exposureUniforms);
            //? if >=26.3 {
            /*pass.setUniform("InSampler", copyView,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("LastSampler", AVERAGE_VIEWS[last],
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            *///?} else {
            pass.bindTexture("InSampler", copyView,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.bindTexture("LastSampler", AVERAGE_VIEWS[last],
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            //?}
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
