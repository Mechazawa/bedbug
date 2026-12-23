package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.blaze3d.systems.RenderSystem;
*///?} else if >=26.2 {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.systems.RenderSystem;
//?} else {
/*import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.systems.RenderSystem;
*///?}
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * The main target as the world left it, read just before `GradePass` exposes and
 * grades it, and decoded as the grade decodes it: `decodeFrame`, the colour times two to the power the
 * alpha stores, less sixteen. A frame the pack does not encode keeps an alpha of one, which decodes to
 * the colour itself.
 */
public final class UngradedFrame {
    private static final int LOWEST_POWER = -16;

    private static volatile boolean wanted;
    private static volatile Frame frame;

    private UngradedFrame() {
    }

    /**
     * A decoded frame, `width` by `height`, its pixels three channels each, row after row as the
     * target holds them: the bottom row first.
     */
    public record Frame(int width, int height, float[] pixels) {
        /** The scene light in Bedrock's lux the colour grade reads the pixel `down` rows from the top as. */
        float[] sceneAt(int across, int down) {
            float[] shown = at(across, height - 1 - down);
            for (int channel = 0; channel < 3; channel++) shown[channel] = Srgb.decode(shown[channel]);
            return AutoExposure.scene(shown);
        }

        float[] at(int x, int y) {
            int index = (y * width + x) * 3;
            return new float[] {pixels[index], pixels[index + 1], pixels[index + 2]};
        }
    }

    /** The next frame the client draws, decoded. */
    static Frame next(ClientGameTestContext context) {
        frame = null;
        wanted = true;
        context.waitFor(client -> frame != null);
        return frame;
    }

    /** The decoded middle pixel of the next frame the client draws, its channels from nothing up. */
    static float[] middle(ClientGameTestContext context) {
        Frame drawn = next(context);
        return drawn.at(drawn.width() / 2, drawn.height() / 2);
    }

    public static void read(RenderTarget target) {
        if (!wanted) return;
        wanted = false;

        //? if >=26.2 {
        GpuTexture colour = target.getColorTexture();
        int width = colour.getWidth(0);
        int height = colour.getHeight(0);
        int texel = colour.getFormat().blockSize();
        GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "mcaddon ungraded frame",
            GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) width * height * texel);
        Runnable decode = () -> {
            try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                float[] pixels = new float[width * height * 3];
                for (int index = 0; index < width * height; index++) {
                    int abgr = view.data().getInt(index * texel);
                    float scale = (float) Math.pow(2, (abgr >>> 24 & 0xFF) + LOWEST_POWER) / 255f;
                    pixels[index * 3] = (abgr & 0xFF) * scale;
                    pixels[index * 3 + 1] = (abgr >>> 8 & 0xFF) * scale;
                    pixels[index * 3 + 2] = (abgr >>> 16 & 0xFF) * scale;
                }
                frame = new Frame(width, height, pixels);
            }
            buffer.close();
        };
        //? if >=26.4 {
        /*RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(colour, buffer, 0, 0);
        RenderSystem.queueFencedTask(decode);
        *///?} else {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(colour, buffer, 0, decode, 0);
        //?}
        //?} else {
        /*// No frame is encoded before 26.2, which has no sixteen bit format for the grade to read it into.
        GpuTexture colour = target.getColorTexture();
        int width = colour.getWidth(0);
        int height = colour.getHeight(0);
        int texel = colour.getFormat().pixelSize();
        GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "mcaddon ungraded frame",
            GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) width * height * texel);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.copyTextureToBuffer(colour, buffer, 0, () -> {
            try (GpuBuffer.MappedView view = encoder.mapBuffer(buffer, true, false)) {
                float[] pixels = new float[width * height * 3];
                for (int index = 0; index < width * height; index++) {
                    int abgr = view.data().getInt(index * texel);
                    pixels[index * 3] = (abgr & 0xFF) / 255f;
                    pixels[index * 3 + 1] = (abgr >>> 8 & 0xFF) / 255f;
                    pixels[index * 3 + 2] = (abgr >>> 16 & 0xFF) / 255f;
                }
                frame = new Frame(width, height, pixels);
            }
            buffer.close();
        }, 0);
        *///?}
    }
}
