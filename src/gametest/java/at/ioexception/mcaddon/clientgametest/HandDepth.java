package at.ioexception.mcaddon.clientgametest;

//? if >=26.2 {
import at.ioexception.mcaddon.client.render.FireOverlay;
import at.ioexception.mcaddon.client.render.ScreenPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
//?}
//? if >=26.3 {
/*import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} elif >=26.2 {
import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.concurrent.atomic.AtomicReference;

/**
 * How far from the eye the held item and arm stand at each pixel, read from the depth `FireOverlay` kept
 * of the last burning frame. The game cannot copy a depth texture to a buffer, so a pass of its own writes
 * each texel's bits into a colour texture first. Iris draws the hand through a perspective of a 0.05 block
 * near plane, its depth reversed and then scaled by an eighth and moved up by 0.4375.
 */
public final class HandDepth implements ClientModInitializer {
    private static final double NEAR = 0.05;
    private static final double SCALE = 0.125;
    private static final double SHIFT = 0.4375;
    private static final String LABEL = "mcaddon hand depth probe";

    //? if >=26.2 {
    private static ScreenPipeline pipeline;
    //?}

    @Override
    public void onInitializeClient() {
        //? if >=26.2 {
        pipeline = ScreenPipeline.register(LABEL, "hand_depth_probe", false, "HandDepthProbe", "HandDepthSampler");
        //?}
    }

    /**
     * The distance straight ahead of the eye of the hand at each pixel, row by row from the top, or NaN
     * where no hand is drawn.
     */
    static double[] distances(ClientGameTestContext context) {
        AtomicReference<double[]> read = new AtomicReference<>();
        //? if >=26.2 {
        context.runOnClient(client -> {
            float far = client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState.depthFar;
            GpuDevice device = RenderSystem.getDevice();
            boolean zeroToOne = device.getDeviceInfo().isZZeroToOne();
            GpuTextureView depth = kept();
            int width = depth.texture().getWidth(0);
            int height = depth.texture().getHeight(0);
            GpuTexture bits = device.createTexture(() -> LABEL,
                GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC, GpuFormat.RGBA8_UNORM, width, height,
                1, 1);
            GpuTextureView bitsView = device.createTextureView(bits);
            GpuBuffer uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
                4 * Float.BYTES);
            GpuBuffer buffer = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
                (long) width * height * Integer.BYTES);
            CommandEncoder encoder = device.createCommandEncoder();
            encoder.writeToBuffer(uniforms.slice(), java.nio.ByteBuffer.allocateDirect(4 * Float.BYTES)
                .order(java.nio.ByteOrder.nativeOrder()).putFloat(1).putFloat(0).putFloat(0).putFloat(0).flip());
            pipeline.draw(encoder, bitsView, uniforms, new ScreenPipeline.Bound("HandDepthSampler", depth,
                FilterMode.NEAREST));
            Runnable decode = () -> {
                try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                    double[] distances = new double[width * height];
                    for (int down = 0; down < height; down++) {
                        for (int across = 0; across < width; across++) {
                            int index = (height - 1 - down) * width + across;
                            float stored = Float.intBitsToFloat(view.data().getInt(index * Integer.BYTES));
                            distances[down * width + across] = distance(stored, far, zeroToOne);
                        }
                    }
                    read.set(distances);
                }
                buffer.close();
                uniforms.close();
                bitsView.close();
                bits.close();
            };
            //? if >=26.4 {
            /*encoder.copyTextureToBuffer(bits, buffer, 0, 0);
            RenderSystem.queueFencedTask(decode);
            *///?} else {
            encoder.copyTextureToBuffer(bits, buffer, 0, decode, 0);
            //?}
        });
        //?}
        context.waitFor(client -> read.get() != null);
        return read.get();
    }

    /** The hand's distance at a stored depth, or NaN where the depth lies outside the hand's band. */
    private static double distance(double stored, double far, boolean zeroToOne) {
        double narrowed = zeroToOne ? stored : 2 * stored - 1;
        double perspective = (narrowed - SHIFT) / SCALE;
        if (perspective <= (zeroToOne ? 0 : -1) || perspective > 1) return Double.NaN;
        return zeroToOne
            ? far * NEAR / (perspective * (far - NEAR) + NEAR)
            : 2 * far * NEAR / (perspective * (far - NEAR) + NEAR + far);
    }

    //? if >=26.2 {
    private static GpuTextureView kept() {
        try {
            var field = FireOverlay.class.getDeclaredField("handDepthView");
            field.setAccessible(true);
            return (GpuTextureView) field.get(null);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }
    //?}
}
