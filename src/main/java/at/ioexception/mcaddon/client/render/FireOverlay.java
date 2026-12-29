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
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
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
 * unbloomed. The overlay is tested against the depth of the held item and arm, so they show in front of
 * it.
 *
 * `fire_overlay.glsl` finds each pixel's point on the box from one screen covering triangle. The hand
 * Iris drew is in the main target's depth until Java clears it for its own hand, so {@link #keepHandDepth}
 * copies that depth first. Iris narrows the hand's depth to an eighth of the range from 0.4375, which the
 * world reaches only within a tenth of a block of the eye. Decided here: the fire is hidden wherever that
 * band holds the hand. Java holds an item up to a block from the eye, behind the box's walls at the
 * sides, where Bedrock's arm stands in front of them, so a test of the two depths would lay the fire over
 * the hand.
 */
public final class FireOverlay {
    /** The opacity of an opaque texel, Bedrock's `CurrentColor` alpha. */
    public static final float OPACITY = 0.9f;
    /** The least depth Iris's narrowed hand projection writes, reversed: the hand at its far plane. */
    private static final float HAND_DEPTH = 0.4375f;

    private static final String LABEL = "mcaddon fire overlay";
    /** Two rows of four, in the std140 layout `fire_overlay.glsl` declares. */
    private static final int BYTES = 2 * 4 * Float.BYTES;

    //? if >=26.2 {
    private static ScreenPipeline pipeline;
    private static GpuBuffer uniforms;
    private static GpuTexture handDepth;
    private static GpuTextureView handDepthView;
    private static boolean handDepthKept;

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
        float handFov = client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.hudFov;
        float tangent = (float) Math.tan(Math.toRadians(handFov) / 2);

        GpuDevice device = RenderSystem.getDevice();
        if (uniforms == null) {
            uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }
        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(BYTES);
            buffer.putFloat(tangent * width / height).putFloat(tangent).putFloat(HAND_DEPTH).putFloat(OPACITY);
            buffer.putFloat(sprite.getU0()).putFloat(sprite.getV0()).putFloat(sprite.getU1()).putFloat(sprite.getV1());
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
