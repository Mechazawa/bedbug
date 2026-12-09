package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} else {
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
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Draws what the camera sees through the water it is in, over the level and before the held hand.
 *
 * The level's colour is copied aside and drawn back over itself through `water_medium.glsl`, which
 * reads the level's depth to know how far each pixel is from the eye. Seen from under water every
 * pixel is in water as far as the first surface it shows, the water's own surface from below
 * included.
 *
 * A pixel seen from above the water is left alone. Java draws a water surface into the same colour
 * target as what lies under it, blending its texture over the floor, so once the level is drawn the
 * floor's colour cannot be told apart from the surface's. Running between the opaque and the
 * translucent layers would keep the two apart, but 26.3 and 26.4 draw both layers inside one render
 * pass when improved transparency is off, where no other pass can run.
 */
public final class WaterPass {
    private static final String LABEL = "mcaddon water medium";
    /** Two matrices, the frame's rows and the camera's place, in the std140 layout `water_medium.glsl` declares. */
    private static final int BYTES = 2 * 16 * Float.BYTES + WaterFrame.BYTES + 4 * Float.BYTES;

    private static RenderPipeline pipeline;
    private static GpuBuffer uniforms;
    private static GpuTexture copy;
    private static GpuTextureView copyView;

    private WaterPass() {
    }

    /** Builds the pass's pipeline, as `GradePass.register` does. */
    public static void register() {
        //? if >=26.3 {
        /*pipeline = Platform.screenPipeline(McAddon.id("pipeline/water_medium"),
            McAddon.id("post/water_medium_spirv"), "WaterMedium", "InSampler", "DepthSampler", "LightSampler",
            "LightmapSampler");
        *///?} else {
        pipeline = net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/water_medium"), McAddon.id("post/water_medium"), "WaterMedium", "InSampler",
            "DepthSampler", "LightSampler", "LightmapSampler"));
        //?}
    }

    /**
     * @param projection the projection the level was drawn with
     * @param viewRotation the turn of the view the level was drawn with
     * @param camera the camera's position in the world
     */
    public static void draw(RenderTarget target, Matrix4fc projection, Matrix4fc viewRotation, Vec3 camera,
        WaterFrame frame) {
        if (frame == null) return;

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
            uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }

        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(BYTES);
            new Matrix4f(projection).invert().get(buffer);
            new Matrix4f(viewRotation).invert().get(16 * Float.BYTES, buffer);
            buffer.position(2 * 16 * Float.BYTES);
            frame.write(buffer, depthZeroToOne(device));
            buffer.putFloat(WaterLight.place(camera.x)).putFloat(WaterLight.place(camera.y))
                .putFloat(WaterLight.place(camera.z)).putFloat(0).flip();
            encoder.writeToBuffer(uniforms.slice(), buffer);
        }
        encoder.copyTextureToTexture(colour, copy, 0, 0, 0, 0, 0, width, height);
        try (RenderPass pass = Platform.screenPass(encoder, () -> LABEL, target.getColorTextureView())) {
            //? if >=26.4 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            *///?} elif >=26.3 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            *///?} else {
            pass.setPipeline(pipeline);
            //?}
            pass.setUniform("WaterMedium", uniforms);
            //? if >=26.3 {
            /*pass.setUniform("InSampler", copyView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("DepthSampler", target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("LightSampler", WaterLight.view(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("LightmapSampler", Minecraft.getInstance().gameRenderer.levelLightmap(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            *///?} else {
            pass.bindTexture("InSampler", copyView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.bindTexture("DepthSampler", target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.bindTexture("LightSampler", WaterLight.view(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.bindTexture("LightmapSampler", Minecraft.getInstance().gameRenderer.levelLightmap(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            //?}
            Platform.drawScreenTriangle(pass);
        }
    }

    /** Whether a depth of nothing to one maps straight to the clip space depth, which 26.1.2 never does. */
    private static boolean depthZeroToOne(GpuDevice device) {
        //? if >=26.2 {
        return device.getDeviceInfo().isZZeroToOne();
        //?} else {
        /*return false;
        *///?}
    }
}
