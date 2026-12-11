package at.ioexception.mcaddon.clientgametest;

import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
*///?} else {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.textures.GpuTexture;
//?}
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * The middle pixel of the main target as the world left it, read just before `GradePass` exposes and
 * grades it, and decoded as the grade decodes it: `decodeFrame`, the colour times two to the power the
 * alpha stores, less sixteen. A frame the pack does not encode keeps an alpha of one, which decodes to
 * the colour itself.
 */
public final class UngradedFrame {
    private static final int LOWEST_POWER = -16;

    private static volatile boolean wanted;
    private static volatile float[] middle;

    private UngradedFrame() {
    }

    /** The decoded middle pixel of the next frame the client draws, its channels from nothing up. */
    static float[] middle(ClientGameTestContext context) {
        middle = null;
        wanted = true;
        context.waitFor(client -> middle != null);
        return middle;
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
                int abgr = view.data().getInt(((height / 2) * width + width / 2) * texel);
                float scale = (float) Math.pow(2, (abgr >>> 24 & 0xFF) + LOWEST_POWER) / 255f;
                middle = new float[] {(abgr & 0xFF) * scale, (abgr >>> 8 & 0xFF) * scale,
                    (abgr >>> 16 & 0xFF) * scale};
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
        /*middle = new float[0];
        *///?}
    }
}
