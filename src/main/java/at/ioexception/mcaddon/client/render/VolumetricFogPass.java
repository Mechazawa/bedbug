package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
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
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;

/**
 * Draws the volumetric air of the fog in force over the world's frame, once the world is drawn and
 * before the hand is, while the camera is in air.
 *
 * Every pixel holding geometry is dimmed by the air between it and the eye and lit by what that air
 * scatters toward the eye. The sky is left alone. The frame is copied aside and drawn back over itself
 * through `volumetric_fog.glsl`, which reads the depth buffer to find each pixel's distance and height.
 */
public final class VolumetricFogPass {
    private static final String LABEL = "mcaddon volumetric fog";

    /** Two matrices and seven rows of four, in the std140 layout `volumetric_fog.glsl` declares. */
    private static final int BYTES = 2 * 16 * Float.BYTES + 7 * 4 * Float.BYTES;

    private static final FrameCopy COPY = new FrameCopy(LABEL);
    private static ScreenPipeline pipeline;
    private static GpuBuffer uniforms;
    private static Frame last;

    private VolumetricFogPass() {
    }

    /**
     * What one frame's pass draws with: the air, the eye's height, and the light it scatters. The
     * directional light is the sun, or the moon while the sun is down, at π times Java's sky light,
     * which is the radiance that lights a white surface facing it to the sky light's own brightness.
     * The ambient light is {@link #ambient}. The pass adds what the air scatters to the frame in linear
     * light, the frame decoded by {@link SurfaceLight#linear}.
     */
    public record Frame(Volumetric.Volume volume, float eyeHeight, Vector3fc towardLight, Vector3fc directional,
        Vector3fc ambient) {

        ByteBuffer write(ByteBuffer buffer, Matrix4fc inverseProjection, Matrix4fc inverseViewRotation) {
            Volumetric.Density density = volume.density();
            Vector3f albedo = volume.coefficients().albedo();
            inverseProjection.get(0, buffer);
            inverseViewRotation.get(16 * Float.BYTES, buffer);
            buffer.position(2 * 16 * Float.BYTES);
            buffer.putFloat(Platform.emptyDepth()).putFloat(Platform.depthZeroToOne() ? 1 : 0).putFloat(eyeHeight)
                .putFloat(0);
            buffer.putFloat(density.maxDensity()).putFloat(density.zeroDensityHeight())
                .putFloat(density.maxDensityHeight()).putFloat(density.uniform() ? 1 : 0);
            buffer.putFloat(albedo.x).putFloat(albedo.y).putFloat(albedo.z).putFloat(volume.henyeyGreensteinG());
            buffer.putFloat(volume.coefficients().extinction()).putFloat(0).putFloat(0).putFloat(0);
            row(buffer, directional);
            row(buffer, towardLight);
            row(buffer, ambient);
            return buffer.flip();
        }

        private static void row(ByteBuffer buffer, Vector3fc value) {
            buffer.putFloat(value.x()).putFloat(value.y()).putFloat(value.z()).putFloat(0);
        }
    }

    /** Builds the pass's pipeline. */
    public static void register() {
        pipeline = ScreenPipeline.register(LABEL, "volumetric_fog", false, "VolumetricFog", "InSampler",
            "DepthSampler");
    }

    /** The air the last frame was drawn through, or null where the pass drew nothing. */
    public static Frame last() {
        return last;
    }

    /**
     * The frame the pass draws with, or null while the option is off, a shader pack draws the world,
     * the camera is in anything but air, or no fog in force states volumetric air.
     */
    public static Frame frame(ClientLevel level, Camera camera, CameraRenderState state, float partialTicks) {
        if (!VibrantVisuals.VOLUMETRIC_FOG.on() || VibrantPack.shaderPackInUse()
            || state.fogType != FogType.NONE) return null;

        Volumetric.Volume volume = PlayerFog.volumetric(level.getBiome(BlockPos.containing(state.pos)), "air");
        if (volume == null) return null;

        Vector3f toward = celestial(camera.attributeProbe().getValue(EnvironmentAttributes.SUN_ANGLE, partialTicks));
        if (toward.y < 0) {
            toward = celestial(camera.attributeProbe().getValue(EnvironmentAttributes.MOON_ANGLE, partialTicks));
        }
        Vector3f directional = level.dimensionType().hasSkyLight()
            ? Platform.skyLight(camera, partialTicks).mul((float) Math.PI) : new Vector3f();
        return new Frame(volume, (float) state.pos.y, toward, directional, ambient(level, camera, partialTicks));
    }

    /**
     * The light the air takes from all around, as Bedrock's `PopulateVolume` adds it with no sky light
     * samples of its own: the sky's light summed over the whole sphere, by the camera's sky light level,
     * times 1/(4 pi), which is the sky's mean radiance. Java's sky colour overhead and its fog colour at
     * the horizon stand for the sky, so dense air in daylight takes the sky's own colour. Bedrock's block
     * light share is a fifth of its sky light share (`block_light_indirect_contribution_multiplier` 0.05
     * against 0.25) and is left out. The two colours are averaged in linear light, which the air is
     * integrated in.
     */
    public static Vector3f ambient(ClientLevel level, Camera camera, float partialTicks) {
        if (!level.dimensionType().hasSkyLight()) return new Vector3f();
        float skyLevel = level.getBrightness(LightLayer.SKY, camera.blockPosition()) / 15f;
        return SurfaceLight.linear(Platform.skyColour(camera, partialTicks))
            .add(SurfaceLight.linear(Platform.fogColour(camera, partialTicks))).mul(skyLevel / 2);
    }

    /** The way to a body of the sky at this angle, in degrees, as `SkyRenderer` turns it into place. */
    private static Vector3f celestial(float degrees) {
        float radians = (float) Math.toRadians(degrees);
        return new Vector3f((float) -Math.sin(radians), (float) Math.cos(radians), 0);
    }

    public static void draw(RenderTarget target, Frame frame, Matrix4fc projection, Matrix4fc viewRotation) {
        last = frame;
        if (frame == null) return;

        if (uniforms == null) {
            uniforms = RenderSystem.getDevice().createBuffer(() -> LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, BYTES);
        }
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            encoder.writeToBuffer(uniforms.slice(), frame.write(stack.malloc(BYTES),
                new Matrix4f(projection).invert(), new Matrix4f(viewRotation).invert()));
        }
        pipeline.draw(encoder, target.getColorTextureView(), uniforms,
            new ScreenPipeline.Bound("InSampler", COPY.of(encoder, target.getColorTexture()), FilterMode.NEAREST),
            new ScreenPipeline.Bound("DepthSampler", target.getDepthTextureView(), FilterMode.NEAREST));
    }
}
