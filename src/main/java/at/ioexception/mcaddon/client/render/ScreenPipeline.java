package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.platform.PlatformRender;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} else {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
//? if >=26.4 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
*///?} elif >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?}
import com.mojang.blaze3d.systems.RenderSystem;

/**
 * A pipeline drawing one screen covering triangle through a shader of `shaders/post/`, which reads one
 * uniform block and the textures it is handed.
 */
public record ScreenPipeline(String label, RenderPipeline pipeline, String block) {

    /** A texture the shader reads under a sampler's name, clamped to its edge. */
    public record Bound(String name, GpuTextureView view, FilterMode filter) {
    }

    /**
     * Builds the pipeline of `shaders/post/<shader>` (`<shader>_spirv` from 26.3). Before 26.3 it joins
     * the game's own list, which the shader manager compiles as resources load; from 26.3 the game
     * compiles a pipeline the first time it is used.
     *
     * @param blended whether what it draws is blended over the target by its alpha
     */
    public static ScreenPipeline register(String label, String shader, boolean blended, String block,
        String... samplers) {
        return register(label, shader, blended, false, block, samplers);
    }

    /** Builds a pipeline as {@link #register} does, drawing into a target of sixteen bits a channel. */
    public static ScreenPipeline registerSixteenBits(String label, String shader, String block, String... samplers) {
        return register(label, shader, false, true, block, samplers);
    }

    private static ScreenPipeline register(String label, String shader, boolean blended, boolean sixteenBits,
        String block, String... samplers) {
        //? if >=26.3 {
        /*return new ScreenPipeline(label, PlatformRender.screenPipeline(McAddon.id("pipeline/" + shader),
            McAddon.id("post/" + shader + "_spirv"), blended, sixteenBits, block, samplers), block);
        *///?} else {
        return new ScreenPipeline(label, net.minecraft.client.renderer.RenderPipelines.register(
            PlatformRender.screenPipeline(McAddon.id("pipeline/" + shader), McAddon.id("post/" + shader), blended,
                sixteenBits, block, samplers)), block);
        //?}
    }

    /** Draws into `into` in a render pass of its own. */
    public void draw(CommandEncoder encoder, GpuTextureView into, GpuBuffer uniforms, Bound... samplers) {
        try (RenderPass pass = PlatformRender.screenPass(encoder, () -> label, into)) {
            drawIn(pass, uniforms, samplers);
        }
    }

    /** Draws inside a pass already open, binding exactly the textures given. */
    public void drawIn(RenderPass pass, GpuBuffer uniforms, Bound... samplers) {
        //? if >=26.4 {
        /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
        *///?} elif >=26.3 {
        /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
        *///?} else {
        pass.setPipeline(pipeline);
        //?}
        pass.setUniform(block, uniforms);
        for (Bound sampler : samplers) {
            //? if >=26.3 {
            /*pass.setUniform(sampler.name(), sampler.view(),
                RenderSystem.getSamplerCache().getClampToEdge(sampler.filter()));
            *///?} else {
            pass.bindTexture(sampler.name(), sampler.view(),
                RenderSystem.getSamplerCache().getClampToEdge(sampler.filter()));
            //?}
        }
        PlatformRender.drawScreenTriangle(pass);
    }
}
