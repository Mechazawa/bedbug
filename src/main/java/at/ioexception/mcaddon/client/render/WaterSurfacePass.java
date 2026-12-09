package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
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
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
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
 * surface is the top of a run of water (`WaterTops`) is seen through the water of its own place
 * (`WaterBiomes`) over the distance from the surface to what the main target shows behind it, and
 * fogged as Java fogs the surface.
 *
 * Where the translucent layer is a target of its own, up to 26.2, the pass also draws the surface
 * as Bedrock's: what lies under it comes through by Bedrock's transmittance, and the surface reflects
 * the sky and the sun. It then clears those pixels of the translucent target, so Java's own surface
 * is not laid over them.
 */
public final class WaterSurfacePass {
    private static final String LABEL = "mcaddon water surface";
    /** Two matrices and the rows of four after them, in the std140 layout `water_surface.glsl` declares. */
    private static final int BYTES = 2 * 16 * Float.BYTES + 11 * 4 * Float.BYTES;

    private static final Matrix4f PROJECTION = new Matrix4f();
    private static RenderPipeline pipeline;
    private static RenderPipeline clearing;
    private static FogData fog;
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
            "SurfaceDepthSampler", "TopsSampler", "BiomesSampler", "WaterSampler", "LightSampler",
            "LightmapSampler");
        *///?} else {
        pipeline = net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/water_surface"), McAddon.id("post/water_surface"), "WaterSurface", "InSampler",
            "DepthSampler", "SurfaceDepthSampler", "TopsSampler", "BiomesSampler", "WaterSampler", "LightSampler",
            "LightmapSampler"));
        clearing = net.minecraft.client.renderer.RenderPipelines.register(Platform.screenPipeline(
            McAddon.id("pipeline/water_surface_clear"), McAddon.id("post/water_surface_clear"), "WaterSurface",
            "DepthSampler", "SurfaceDepthSampler", "TopsSampler", "BiomesSampler", "WaterSampler"));
        //?}
    }

    /** Keeps the fog the level is about to be drawn with, which the surface is fogged by. */
    public static void fogWith(FogData frameFog) {
        fog = frameFog;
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
     * @param translucent the translucent layer's colour, whose water surfaces the pass draws itself, or
     *     null where the layer is not a target of its own
     */
    public static void draw(RenderTarget main, GpuTextureView surface, int channel, CameraRenderState camera,
        @Nullable GpuTextureView translucent) {
        WaterMedia.Above water = WaterMedia.fromAbove();
        Minecraft client = Minecraft.getInstance();
        if (water == null || client.level == null || fog == null) return;

        int radius = client.options.getEffectiveRenderDistance();
        int width = (2 * radius + 1) * 16;
        BlockPos block = BlockPos.containing(camera.pos);
        if (!WaterBiomes.around(client.level, block.getX() >> 4, block.getZ() >> 4, radius)) return;
        GpuTextureView tops = WaterTops.around(client.level, block.getX() >> 4, block.getZ() >> 4, radius);

        Camera view = Platform.mainCamera(client);
        float partialTicks = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float skyLevel = client.level.getBrightness(LightLayer.SKY, block) / 15f;
        Vector3f toward = SurfaceLight.lightDirection(SurfaceShading.sunAngle());
        // Bedrock's sun reaches no surface whose sky light is nothing; the camera's stands for it here.
        Vector3f sun = skyLevel > 0 ? Platform.skyLight(view, partialTicks).mul((float) Math.PI) : new Vector3f();
        Vector3f sky = Platform.skyColour(view, partialTicks);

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
            buffer.putFloat(water.light().g()).putFloat(water.reach()).putFloat(WaterBiomes.cellsAcross())
                .putFloat(0);
            buffer.putFloat(Platform.depthZeroToOne() ? 1 : 0).putFloat(0).putFloat(0).putFloat(0);
            new Matrix4f(camera.viewRotationMatrix).invert().get(buffer.position(), buffer);
            buffer.position(buffer.position() + 16 * Float.BYTES);
            buffer.putFloat((float) (camera.pos.x - block.getX())).putFloat((float) camera.pos.y)
                .putFloat((float) (camera.pos.z - block.getZ())).putFloat(width);
            buffer.putFloat(Math.floorMod(block.getX(), width)).putFloat(Math.floorMod(block.getZ(), width))
                .putFloat(client.level.getMinY()).putFloat(channel);
            buffer.putFloat(toward.x).putFloat(toward.y).putFloat(toward.z).putFloat(skyLevel);
            buffer.putFloat(sun.x).putFloat(sun.y).putFloat(sun.z).putFloat(translucent == null ? 0 : 1);
            buffer.putFloat(sky.x).putFloat(sky.y).putFloat(sky.z).putFloat(0);
            buffer.putFloat(fog.color.x).putFloat(fog.color.y).putFloat(fog.color.z).putFloat(fog.color.w);
            buffer.putFloat(fog.environmentalStart).putFloat(fog.environmentalEnd).putFloat(fog.renderDistanceStart)
                .putFloat(fog.renderDistanceEnd);
            float[] radiance = water.light().radiance();
            buffer.putFloat(radiance[0]).putFloat(radiance[1]).putFloat(radiance[2]).putFloat(0);
            buffer.putFloat(WaterLight.place(camera.pos.x)).putFloat(WaterLight.place(camera.pos.y))
                .putFloat(WaterLight.place(camera.pos.z)).putFloat(0);
            encoder.writeToBuffer(uniforms.slice(), buffer.flip());
        }
        encoder.copyTextureToTexture(colour, copy, 0, 0, 0, 0, 0, screenWidth, screenHeight);
        run(encoder, pipeline, main.getColorTextureView(), main, surface, tops);
        if (translucent != null) run(encoder, clearing, translucent, main, surface, tops);
    }

    private static void run(CommandEncoder encoder, RenderPipeline drawn, GpuTextureView target, RenderTarget main,
        GpuTextureView surface, GpuTextureView tops) {
        try (RenderPass pass = Platform.screenPass(encoder, () -> LABEL, target)) {
            //? if >=26.4 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(drawn, pass.activeSubpass()));
            *///?} elif >=26.3 {
            /*pass.setPipeline(RenderSystem.getCompiledPipeline(drawn));
            *///?} else {
            pass.setPipeline(drawn);
            //?}
            pass.setUniform("WaterSurface", uniforms);
            var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            //? if >=26.3 {
            /*pass.setUniform("InSampler", copyView, nearest);
            pass.setUniform("DepthSampler", main.getDepthTextureView(), nearest);
            pass.setUniform("SurfaceDepthSampler", surface, nearest);
            pass.setUniform("TopsSampler", tops, nearest);
            pass.setUniform("BiomesSampler", made(WaterBiomes.MAP), nearest);
            pass.setUniform("WaterSampler", made(WaterBiomes.TABLE), nearest);
            pass.setUniform("LightSampler", WaterLight.view(), nearest);
            pass.setUniform("LightmapSampler", Minecraft.getInstance().gameRenderer.levelLightmap(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            *///?} else {
            if (drawn != clearing) pass.bindTexture("InSampler", copyView, nearest);
            pass.bindTexture("DepthSampler", main.getDepthTextureView(), nearest);
            pass.bindTexture("SurfaceDepthSampler", surface, nearest);
            pass.bindTexture("TopsSampler", tops, nearest);
            pass.bindTexture("BiomesSampler", made(WaterBiomes.MAP), nearest);
            pass.bindTexture("WaterSampler", made(WaterBiomes.TABLE), nearest);
            if (drawn != clearing) {
                pass.bindTexture("LightSampler", WaterLight.view(), nearest);
                pass.bindTexture("LightmapSampler", Minecraft.getInstance().gameRenderer.levelLightmap(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            }
            //?}
            Platform.drawScreenTriangle(pass);
        }
    }

    private static GpuTextureView made(net.minecraft.resources.Identifier id) {
        //? if >=26.4 {
        /*return Minecraft.getInstance().getTextureManager().getTexture(id).textureView();
        *///?} else {
        return Minecraft.getInstance().getTextureManager().getTexture(id).getTextureView();
        //?}
    }
}
