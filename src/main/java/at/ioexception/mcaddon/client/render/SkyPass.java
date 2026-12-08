package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.platform.Platform;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
*///?} else {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
//?}
//? if >=26.4 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
*///?} elif >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?}
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Draws Bedrock's sky in every direction the frame looks, over the sky disc Java has drawn and
 * before its sun, moon and stars, while {@link SkyScattering} paints the sky and no shader pack draws
 * it.
 *
 * One triangle covers the screen and `sky_scattering.glsl` works each pixel's direction out of the
 * frame's projection and view rotation. It is laid over Java's disc at the share of the sky the
 * scattering paints, so the rain and a biome no collection paints bring Java's own sky back.
 */
public final class SkyPass {
    private static final String LABEL = "mcaddon sky scattering";

    /** Two matrices and eight rows of four, in the std140 layout `sky_scattering.glsl` declares. */
    private static final int BYTES = 2 * 16 * Float.BYTES + 8 * 4 * Float.BYTES;

    private static RenderPipeline pipeline;
    private static GpuBuffer uniforms;
    private static final Matrix4f INVERSE_PROJECTION = new Matrix4f();
    private static final Matrix4f INVERSE_VIEW_ROTATION = new Matrix4f();
    private static boolean ready;

    private SkyPass() {
    }

    /**
     * Builds the pass's pipeline. Before 26.3 it joins the game's own list, which the shader manager
     * compiles as resources load; from 26.3 the game compiles a pipeline the first time it is used.
     */
    public static void register() {
        //? if >=26.3 {
        /*pipeline = Platform.screenPipeline(McAddon.id("pipeline/sky_scattering"),
            McAddon.id("post/sky_scattering_spirv"), true, "SkyScattering");
        *///?} else {
        pipeline = net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/sky_scattering"), McAddon.id("post/sky_scattering"), true, "SkyScattering"));
        //?}
    }

    /** The projection and the view rotation the frame about to be drawn looks through. */
    public static void look(Matrix4fc projection, Matrix4fc viewRotation) {
        INVERSE_PROJECTION.set(projection).invert();
        INVERSE_VIEW_ROTATION.set(viewRotation).invert();
    }

    /**
     * Works out this frame's sky and writes it for {@link #draw}, outside any render pass. Answers
     * whether there is a sky to draw.
     */
    public static boolean prepare() {
        ready = false;
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || VibrantPack.shaderPackInUse()) return false;

        float partialTicks = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        SkyScattering.Around around = SkyScattering.around(client.level, Platform.mainCamera(client), partialTicks);
        if (around == null) return false;
        float drawn = around.painted() * (1 - client.level.getRainLevel(partialTicks));
        if (drawn <= 0) return false;

        GpuDevice device = RenderSystem.getDevice();
        if (uniforms == null) {
            uniforms = device.createBuffer(() -> LABEL, GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }
        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buffer = stack.malloc(BYTES);
            INVERSE_PROJECTION.get(0, buffer);
            INVERSE_VIEW_ROTATION.get(16 * Float.BYTES, buffer);
            buffer.position(2 * 16 * Float.BYTES);
            encoder.writeToBuffer(uniforms.slice(), around.sky().write(buffer, around.exposure(), drawn).flip());
        }
        ready = true;
        return true;
    }

    /** Draws the sky {@link #prepare} wrote into a pass drawing the sky, if it wrote one. */
    public static void draw(RenderPass pass) {
        if (!ready) return;
        //? if >=26.4 {
        /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
        *///?} elif >=26.3 {
        /*pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
        *///?} else {
        pass.setPipeline(pipeline);
        //?}
        pass.setUniform("SkyScattering", uniforms);
        Platform.drawScreenTriangle(pass);
    }

    //? if <26.3 {
    /** Draws the sky into the main target in a pass of its own, which is how Java draws its disc here. */
    public static void drawOverDisc() {
        if (!prepare()) return;
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        try (RenderPass pass = Platform.screenPass(encoder, () -> LABEL,
            Platform.mainRenderTarget(Minecraft.getInstance()).getColorTextureView())) {
            draw(pass);
        }
    }
    //?}
}
