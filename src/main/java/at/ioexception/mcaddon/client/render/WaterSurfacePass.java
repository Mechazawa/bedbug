package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.pipeline.RenderTarget;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} else {
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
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
import java.util.stream.Stream;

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
    private static final FrameCopy COPY = new FrameCopy(LABEL);
    private static ScreenPipeline pipeline;
    private static ScreenPipeline clearing;
    private static FogData fog;
    private static GpuBuffer uniforms;

    private WaterSurfacePass() {
    }

    /** Builds the pass's pipelines; up to 26.2 also the one clearing the translucent layer's water. */
    public static void register() {
        pipeline = ScreenPipeline.register(LABEL, "water_surface", false, "WaterSurface", "InSampler",
            "DepthSampler", "SurfaceDepthSampler", "TopsSampler", "BiomesSampler", "WaterSampler", "LightSampler",
            "LightmapSampler");
        //? if <26.3 {
        clearing = ScreenPipeline.register(LABEL, "water_surface_clear", false, "WaterSurface", "DepthSampler",
            "SurfaceDepthSampler", "TopsSampler", "BiomesSampler", "WaterSampler");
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

        if (uniforms == null) {
            uniforms = RenderSystem.getDevice().createBuffer(() -> LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }

        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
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
        GpuTextureView copied = COPY.of(encoder, main.getColorTexture());
        // What the clearing pipeline reads too.
        ScreenPipeline.Bound[] read = {
            new ScreenPipeline.Bound("DepthSampler", main.getDepthTextureView(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("SurfaceDepthSampler", surface, FilterMode.NEAREST),
            new ScreenPipeline.Bound("TopsSampler", tops, FilterMode.NEAREST),
            new ScreenPipeline.Bound("BiomesSampler", made(WaterBiomes.MAP), FilterMode.NEAREST),
            new ScreenPipeline.Bound("WaterSampler", made(WaterBiomes.TABLE), FilterMode.NEAREST)};
        pipeline.draw(encoder, main.getColorTextureView(), uniforms, Stream.concat(Stream.of(read), Stream.of(
            new ScreenPipeline.Bound("InSampler", copied, FilterMode.NEAREST),
            new ScreenPipeline.Bound("LightSampler", WaterLight.view(), FilterMode.NEAREST),
            new ScreenPipeline.Bound("LightmapSampler", client.gameRenderer.levelLightmap(), FilterMode.LINEAR)))
            .toArray(ScreenPipeline.Bound[]::new));
        if (translucent != null) clearing.draw(encoder, translucent, uniforms, read);
    }

    private static GpuTextureView made(net.minecraft.resources.Identifier id) {
        //? if >=26.4 {
        /*return Minecraft.getInstance().getTextureManager().getTexture(id).textureView();
        *///?} else {
        return Minecraft.getInstance().getTextureManager().getTexture(id).getTextureView();
        //?}
    }
}
