package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.platform.PlatformRender;
import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} elif >=26.2 {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
//? if >=26.2 {
import net.minecraft.client.renderer.Projection;
//?}
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
//? if >=26.2 {
import org.joml.Matrix4f;
//?}
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Draws the fire a burning player sees as Bedrock draws it under Bedbug Vibrant, read from the Bedrock
 * client 1.26.65.1 (FINDINGS-RE sections 84.2 and 117.4), in place of Java's two tilted quads.
 *
 * Bedrock's overlay is a box locked to the camera: four walls of a square turned 45 degrees about the
 * vertical, its corners 0.98995 blocks from the eye, from 1.2 blocks under the eye to 0.2 over it, and a
 * floor, seen through the hand's projection. Each wall carries the fire texture once, its top at the
 * wall's top, and the two walls ahead mirror each other about the corner between them. A texel under half
 * alpha is dropped and the rest is laid over the graded frame at 0.9 opacity, unlit, ungraded and
 * unbloomed. The overlay is tested against the depth of the held item and arm.
 *
 * `fire_overlay.glsl` finds each pixel's point on the box from one screen covering triangle. The hand
 * Iris drew is in the main target's depth until Java clears it for its own hand, so {@link #keepHandDepth}
 * copies that depth first. Iris draws the hand through its own projection (a near plane of 0.05 blocks)
 * with the depth narrowed to an eighth of the range from 0.4375, so the shader takes the hand's distance
 * back out of that depth and hides the fire where the hand is nearer than the box's wall, as Bedrock's
 * depth test does, so they show in front of the fire where they are nearer than it. A depth outside the
 * hand's band, the world's or the cleared one, answers no hand.
 */
public final class FireOverlay {
    /** The opacity of an opaque texel, Bedrock's `CurrentColor` alpha. */
    public static final float OPACITY = 0.9f;
    /** Iris's hand projection: its near plane, and the scale and shift that narrow its depth. */
    private static final float HAND_NEAR = 0.05f;
    private static final float HAND_DEPTH_SCALE = 0.125f;
    private static final float HAND_DEPTH_SHIFT = 0.4375f;

    private static final String LABEL = "mcaddon fire overlay";
    /** Three rows of four, in the std140 layout `fire_overlay.glsl` declares. */
    private static final int BYTES = 3 * 4 * Float.BYTES;

    //? if >=26.2 {
    private static ScreenPipeline pipeline;
    private static GpuBuffer uniforms;
    private static GpuTexture handDepth;
    private static GpuTextureView handDepthView;
    private static boolean handDepthKept;
    private static final Projection HAND_PROJECTION = new Projection();

    private FireOverlay() {
    }

    public static void register() {
        pipeline = ScreenPipeline.register(LABEL, "fire_overlay", true, "FireOverlay", "FireSampler",
            "HandDepthSampler");
    }

    /** Whether Java's own fire gives way to this one. */
    public static boolean replacesJavas() {
        return VibrantPack.drawing();
    }

    /** Copies the depth Iris drew the hand into before Java clears it, while a burning player may see fire. */
    public static void keepHandDepth() {
        Minecraft client = Minecraft.getInstance();
        handDepthKept = false;
        if (!replacesJavas() || client.player == null || !client.player.isOnFire()) return;

        GpuTexture depth = PlatformRender.mainRenderTarget(client).getDepthTexture();
        if (depth == null) return;
        int width = depth.getWidth(0);
        int height = depth.getHeight(0);
        GpuDevice device = RenderSystem.getDevice();
        if (handDepth == null || handDepth.getWidth(0) != width || handDepth.getHeight(0) != height) {
            if (handDepth != null) {
                handDepthView.close();
                handDepth.close();
            }
            handDepth = device.createTexture(() -> LABEL, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                depth.getFormat(), width, height, 1, 1);
            handDepthView = device.createTextureView(handDepth);
        }
        device.createCommandEncoder().copyTextureToTexture(depth, handDepth, 0, 0, 0, 0, 0, width, height);
        handDepthKept = true;
    }

    /** Lays the fire over the graded frame, with `sprite` the fire texture's cell of the block atlas. */
    public static void draw(TextureAtlasSprite sprite) {
        if (!handDepthKept) return;
        Minecraft client = Minecraft.getInstance();
        RenderTarget target = PlatformRender.mainRenderTarget(client);
        int width = target.getColorTexture().getWidth(0);
        int height = target.getColorTexture().getHeight(0);
        var camera = client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        float tangent = (float) Math.tan(Math.toRadians(camera.hudFov) / 2);

        GpuDevice device = RenderSystem.getDevice();
        // The hand's depth as handDepth[0] + handDepth[1] / distance, the distance straight ahead of the eye.
        HAND_PROJECTION.setupPerspective(HAND_NEAR, camera.depthFar, camera.hudFov, width, height);
        Matrix4f hand = new Matrix4f().m22(HAND_DEPTH_SCALE).m32(HAND_DEPTH_SHIFT)
            .mul(HAND_PROJECTION.getMatrix(new Matrix4f()));
        float window = device.getDeviceInfo().isZZeroToOne() ? 1 : 0.5f;
        float[] handDepth = {(1 - window) - window * hand.m22(), window * hand.m32()};

        if (uniforms == null) {
            uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }
        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(BYTES);
            buffer.putFloat(tangent * width / height).putFloat(tangent).putFloat(0).putFloat(OPACITY);
            buffer.putFloat(sprite.getU0()).putFloat(sprite.getV0()).putFloat(sprite.getU1()).putFloat(sprite.getV1());
            buffer.putFloat(handDepth[0]).putFloat(handDepth[1]).putFloat(0).putFloat(0);
            encoder.writeToBuffer(uniforms.slice(), buffer.flip());
        }
        //? if >=26.4 {
        /*GpuTextureView atlas = client.getTextureManager().getTexture(sprite.atlasLocation()).textureView();
        *///?} else {
        GpuTextureView atlas = client.getTextureManager().getTexture(sprite.atlasLocation()).getTextureView();
        //?}
        pipeline.draw(encoder, target.getColorTextureView(), uniforms,
            new ScreenPipeline.Bound("FireSampler", atlas, FilterMode.NEAREST),
            new ScreenPipeline.Bound("HandDepthSampler", handDepthView, FilterMode.NEAREST));
        handDepthKept = false;
    }
    //?} else {
    /*private FireOverlay() {
    }

    public static void register() {
    }

    public static boolean replacesJavas() {
        return false;
    }
    *///?}
}
