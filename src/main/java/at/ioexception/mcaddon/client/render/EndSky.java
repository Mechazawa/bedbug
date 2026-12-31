package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.AtmosphereDefinition;
import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.EndFlashState;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3f;

import java.nio.FloatBuffer;

/**
 * Bedrock's End sky, which the Bedbug Vibrant pack draws in place of Java's while the sky scattering
 * option is on and the End's atmospherics are shipped.
 *
 * Read from the Bedrock client 1.26.65.1, the End sky is the overworld's sky term lit by the End flash
 * in place of a sun and a moon: the flash brightens the sky through the rayleigh term. Bedrock draws no
 * flash in the sky itself, so while the pack draws this sky Java's End sky cube and flash quad are left
 * out.
 *
 * Java's flash times each flash and picks its direction; Bedrock's waveform
 * ({@link LightingDefinition.Flash#waveform}) is laid over that time, read once a game tick as Bedrock
 * steps it. Java's intensity is a sine over the flash, so how far through the flash it is follows from
 * the sine and whether it still rises.
 */
public final class EndSky {
    /** The atmospherics Bedrock's End biome names. */
    static final String END_ATMOSPHERICS = "minecraft:end_atmospherics";

    private static final LightingDefinition.Orbital DARK = new LightingDefinition.Orbital(new float[] {0, 1, 0},
        new float[] {0, 0, 0}, 0);

    private EndSky() {
    }

    /**
     * The End sky around this camera, or nothing where the option is off, the level has no End sky or
     * no pack ships the atmospherics the camera's biome names.
     */
    public static AtmosphereDefinition.Sky around(ClientLevel level, Camera camera) {
        if (!VibrantVisuals.SKY_SCATTERING.on() || level.dimensionType().skybox() != DimensionType.Skybox.END) {
            return null;
        }
        Holder<Biome> biome = level.getBiome(camera.blockPosition());
        AtmosphereDefinition atmosphere = VibrantSettings.active().sky().atmosphere(biome);
        if (atmosphere == null) return null;
        return atmosphere.at((int) Math.floorMod(Platform.dayTime(level), 24000L), flash(level, biome), DARK);
    }

    /** Whether the Bedbug Vibrant pack draws Bedrock's End sky this frame, in place of Java's. */
    public static boolean drawn(Minecraft client) {
        return client.level != null && VibrantPack.drawing()
            && around(client.level, PlatformRender.mainCamera(client)) != null;
    }

    /**
     * The light the End flash throws this game tick, nothing between flashes or while the player hides
     * the flash. Its direction is the one Iris's `endFlashShadows` turns the shadow map to. A boss's
     * world fog stands for the ender dragon being alive in the End, under which Bedrock keeps a third
     * of the flash's light, as Java keeps a third of its own raise of the lightmap.
     */
    static LightingDefinition.Orbital flash(ClientLevel level, Holder<Biome> biome) {
        EndFlashState state = level.endFlashState();
        Minecraft client = Minecraft.getInstance();
        if (state == null || client.options.hideLightningFlash().get()) return DARK;

        LightingDefinition.Flash flash = VibrantSettings.active().flashes().of(biome);
        Vector3f way = new Vector3f(0, 1, 0).rotateX((float) Math.toRadians(-90 - state.getXAngle()))
            .rotateY((float) Math.toRadians(180 - state.getYAngle()));
        return flash.light(progress(state), new float[] {way.x, way.y, way.z}, PlatformRender.bossWorldFog(client));
    }

    /** How far through its flash Java's End flash is this game tick, from 0 to 1, or nothing between flashes. */
    static float progress(EndFlashState state) {
        float intensity = state.getIntensity(1);
        if (intensity <= 0) return 0;
        float half = (float) (Math.asin(Math.min(intensity, 1)) / Math.PI);
        return intensity >= state.getIntensity(0) ? half : 1 - half;
    }


    /**
     * In the End, the flash as the directional light, shadowed and with no sky light cut (FINDINGS-RE
     * 92.4). Iris turns the shadow map to the flash in the End (endFlashShadows), so
     * shadowLightPosition is the flash's direction.
     */
    static void writeFlash(FloatBuffer state, StateRows.Tick tick) {
        ClientLevel level = tick.level();
        if (level.dimension() != Level.END) return;

        LightingDefinition.Orbital flash = flash(level, level.getBiome(tick.camera().blockPosition()));
        float brightness = flash.intensity() / SurfaceLight.SUN_LUX;
        StateSlot.DIRECTIONAL_LIGHT.put(state, flash.colour()[0] * brightness * (float) Math.PI,
            flash.colour()[1] * brightness * (float) Math.PI, flash.colour()[2] * brightness * (float) Math.PI);
        StateSlot.DIRECTIONAL_HUE.put(state, flash.colour());
        StateSlot.DIRECTIONAL_BRIGHTNESS.put(state, brightness);
        StateSlot.END_FLASH_LIGHT.put(state, 1);
    }
}
