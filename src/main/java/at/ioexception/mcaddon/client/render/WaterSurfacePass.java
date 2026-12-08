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
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Draws what lies under a water surface the camera sees from the air, while Fabulous graphics keep
 * the translucent layer apart from the rest of the level.
 *
 * The pass runs once the level's opaque layer is drawn into the main target and the depth of its
 * nearest translucent surface is known apart from the main depth, and before Java lays the
 * translucent layer over the main target. Up to 26.2 that depth is the translucent target's own;
 * on 26.3 it is the nearest bound order independent transparency keeps. A pixel whose translucent
 * surface is the top of a run of water (`WaterTops`) is seen through that water over the distance
 * from the surface to what the main target shows behind it.
 */
public final class WaterSurfacePass {
    private static final String LABEL = "mcaddon water surface";
    /** Two matrices and five rows of four, in the std140 layout `water_surface.glsl` declares. */
    private static final int BYTES = 2 * 16 * Float.BYTES + WaterFrame.BYTES + 2 * 4 * Float.BYTES;

    private static final Matrix4f PROJECTION = new Matrix4f();
    private static RenderPipeline pipeline;
    private static GpuBuffer uniforms;
    private static GpuTexture copy;
    private static GpuTextureView copyView;

    private WaterSurfacePass() {
    }

    /** Builds the pass's pipeline, as `GradePass.register` does. */
    public static void register() {
        //? if >=26.3 {
        /*pipeline = Platform.screenPipeline(McAddon.id("pipeline/water_surface"),
            McAddon.id("post/water_surface_spirv"), "WaterSurface", "InSampler", "DepthSampler",
            "SurfaceDepthSampler", "TopsSampler");
        *///?} else {
        pipeline = net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/water_surface"), McAddon.id("post/water_surface"), "WaterSurface", "InSampler",
            "DepthSampler", "SurfaceDepthSampler", "TopsSampler"));
        //?}
    }

    /** Keeps the projection the level is about to be drawn with, view bobbing included. */
    public static void projectWith(Matrix4fc projection) {
        PROJECTION.set(projection);
    }

    /**
     * Dims what the main target shows under each water surface in front of it.
     *
     * @param main the level's opaque layer, with its depth
     * @param surface the device depth of the nearest translucent surface, in the channel `channel`
     */
    public static void draw(RenderTarget main, GpuTextureView surface, int channel, CameraRenderState camera) {
        WaterFrame frame = WaterMedia.fromAbove();
        Minecraft client = Minecraft.getInstance();
        if (frame == null || client.level == null) return;

        int radius = client.options.getEffectiveRenderDistance();
        int width = (2 * radius + 1) * 16;
        BlockPos block = BlockPos.containing(camera.pos);
        GpuTextureView tops = WaterTops.around(client.level, block.getX() >> 4, block.getZ() >> 4, radius);

        GpuDevice device = RenderSystem.getDevice();
        GpuTexture colour = main.getColorTexture();
        int screenWidth = colour.getWidth(0);
        int screenHeight = colour.getHeight(0);
        if (copy == null || copy.getWidth(0) != screenWidth || copy.getHeight(0) != screenHeight) {
            if (copy != null) {
                copyView.close();
                copy.close();
            }
            copy = device.createTexture(() -> LABEL, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                colour.getFormat(), screenWidth, screenHeight, 1, 1);
            copyView = device.createTextureView(copy);
        }
        if (uniforms == null) {
            uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }

        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(BYTES);
            new Matrix4f(PROJECTION).invert().get(buffer);
            buffer.position(16 * Float.BYTES);
            frame.write(buffer, Platform.depthZeroToOne());
            new Matrix4f(camera.viewRotationMatrix).invert().get(buffer.position(), buffer);
            buffer.position(buffer.position() + 16 * Float.BYTES);
            buffer.putFloat((float) (camera.pos.x - block.getX())).putFloat((float) camera.pos.y)
                .putFloat((float) (camera.pos.z - block.getZ())).putFloat(width);
            buffer.putFloat(Math.floorMod(block.getX(), width)).putFloat(Math.floorMod(block.getZ(), width))
                .putFloat(client.level.getMinY()).putFloat(channel);
            encoder.writeToBuffer(uniforms.slice(), buffer.flip());
        }
        encoder.copyTextureToTexture(colour, copy, 0, 0, 0, 0, 0, screenWidth, screenHeight);
        try (RenderPass pass = Platform.screenPass(encoder, () -> LABEL, main.getColorTextureView())) {
            //? if >=26.4 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
            *///?} elif >=26.3 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            *///?} else {
            pass.setPipeline(pipeline);
            //?}
            pass.setUniform("WaterSurface", uniforms);
            var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            //? if >=26.3 {
            /*pass.setUniform("InSampler", copyView, nearest);
            pass.setUniform("DepthSampler", main.getDepthTextureView(), nearest);
            pass.setUniform("SurfaceDepthSampler", surface, nearest);
            pass.setUniform("TopsSampler", tops, nearest);
            *///?} else {
            pass.bindTexture("InSampler", copyView, nearest);
            pass.bindTexture("DepthSampler", main.getDepthTextureView(), nearest);
            pass.bindTexture("SurfaceDepthSampler", surface, nearest);
            pass.bindTexture("TopsSampler", tops, nearest);
            //?}
            Platform.drawScreenTriangle(pass);
        }
    }
}
