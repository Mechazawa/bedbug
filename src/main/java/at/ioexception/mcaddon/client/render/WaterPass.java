package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.FilterMode;
*///?} else {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.FilterMode;
//?}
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

    private static final FrameCopy COPY = new FrameCopy(LABEL);
    private static ScreenPipeline pipeline;
    private static GpuBuffer uniforms;

    private WaterPass() {
    }

    /** Builds the pass's pipeline. */
    public static void register() {
        pipeline = ScreenPipeline.register(LABEL, "water_medium", false, "WaterMedium", "InSampler", "DepthSampler",
            "LightSampler", "LightmapSampler");
    }

    /**
     * @param projection the projection the level was drawn with
     * @param viewRotation the turn of the view the level was drawn with
     * @param camera the camera's position in the world
     */
    public static void draw(RenderTarget target, Matrix4fc projection, Matrix4fc viewRotation, Vec3 camera,
        WaterFrame frame) {
        if (frame == null) return;

        if (uniforms == null) {
            uniforms = RenderSystem.getDevice().createBuffer(() -> LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(BYTES);
            new Matrix4f(projection).invert().get(buffer);
            new Matrix4f(viewRotation).invert().get(16 * Float.BYTES, buffer);
            buffer.position(2 * 16 * Float.BYTES);
            frame.write(buffer, Platform.depthZeroToOne());
            buffer.putFloat(WaterLight.place(camera.x)).putFloat(WaterLight.place(camera.y))
                .putFloat(WaterLight.place(camera.z)).putFloat(0).flip();
            encoder.writeToBuffer(uniforms.slice(), buffer);
        }
        pipeline.draw(encoder, target.getColorTextureView(), uniforms,
            new ScreenPipeline.Bound("InSampler", COPY.of(encoder, target.getColorTexture()), FilterMode.NEAREST),
            new ScreenPipeline.Bound("DepthSampler", target.getDepthTextureView(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("LightSampler", WaterLight.view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("LightmapSampler", Minecraft.getInstance().gameRenderer.levelLightmap(),
                FilterMode.LINEAR));
    }
}
