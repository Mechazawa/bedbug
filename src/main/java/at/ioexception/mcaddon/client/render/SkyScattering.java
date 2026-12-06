package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.AtmosphereDefinition;
import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Java's sky and fog colours worked out from Bedrock's sky scattering, while the player has the
 * Vibrant Visuals sky scattering option on.
 *
 * A biome takes the atmospherics and the lighting collections its client biome names, and those the
 * pack gives the whole world where it names none. `SKY_COLOR` is the light scattered straight down
 * from overhead. `FOG_COLOR` is the horizon to the north and the south, half each, which is the
 * horizon the sun's own orbit is furthest from. `SUNRISE_SUNSET_COLOR` is the horizon below the sun,
 * at an alpha of the share the mie lobe gives of its brightness: Java lays that colour over the fog
 * as the player turns toward the sun and paints its band around the sun by that alpha, so the glow
 * Bedrock draws around the sun is what reaches both.
 *
 * The colours are blended around the camera the way {@link ColourGrading} blends its grades, a biome
 * no collection paints keeping Java's own share. Bedrock draws its classic sky in rain, so the
 * result fades back to Java's own colours as the rain sets in. Only a dimension with Java's
 * overworld sky is painted.
 */
public final class SkyScattering {
    /** The horizon Java's fog colour stands for, the two sides the sun never crosses. */
    private static final float[][] ACROSS = {{0, 0, 1}, {0, 0, -1}};
    private static final float[] OVERHEAD = {0, 1, 0};

    private static final Map<String, AtmosphereDefinition> ATMOSPHERES = new HashMap<>();
    private static final Map<String, LightingDefinition> LIGHTINGS = new HashMap<>();
    private static final Map<String, String> ATMOSPHERE_NAMED = new HashMap<>();
    private static final Map<String, String> LIGHTING_NAMED = new HashMap<>();

    /** The lighting of a biome whose collection no pack ships: a white sun and no moon. */
    private static final LightingDefinition UNLIT = new LightingDefinition(LightingDefinition.WHOLE_WORLD,
        null, null, null, null, null, null, null, 0);

    private static Moment cached;

    /**
     * What one place's sky looks like, as sRGB channels from 0 to 1.
     *
     * @param sunward the horizon below the sun, its fourth channel the mie lobe's share
     * @param painted how much of the blend around the camera a collection paints, from 0 to 1
     */
    public record Seen(float[] zenith, float[] horizon, float[] sunward, float painted) {
    }

    private record Moment(Level level, Vec3 position, int tick, float sunAngle, float moonAngle, Seen seen) {
        boolean holds(Level otherLevel, Vec3 otherPosition, int otherTick, float otherSun, float otherMoon) {
            return level == otherLevel && position == otherPosition && tick == otherTick
                && sunAngle == otherSun && moonAngle == otherMoon;
        }
    }

    private SkyScattering() {
    }

    public static void load() {
        ATMOSPHERES.clear();
        LIGHTINGS.clear();
        ATMOSPHERE_NAMED.clear();
        LIGHTING_NAMED.clear();
        cached = null;
        for (ConvertedPack converted : ActiveAddons.active().converted()) {
            AtmosphereDefinition.collections(converted.pack()).forEach((identifier, atmosphere) -> {
                if (atmosphere.coloured()) ATMOSPHERES.put(identifier, atmosphere);
            });
            LIGHTINGS.putAll(LightingDefinition.collections(converted.pack()));
            ATMOSPHERE_NAMED.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(),
                converted.namespace(), "atmosphere_identifier"));
            LIGHTING_NAMED.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(),
                converted.namespace(), "lighting_identifier"));
        }
    }

    /**
     * The value Java's attribute probe hands out, with the sky worked out from the scattering where
     * the option is on and a pack paints it.
     */
    @SuppressWarnings("unchecked")
    public static <V> V over(EnvironmentAttributeProbe probe, EnvironmentAttribute<V> attribute, Level level,
        Vec3 position, float partialTicks, V java) {
        boolean sky = attribute == EnvironmentAttributes.SKY_COLOR;
        boolean fog = attribute == EnvironmentAttributes.FOG_COLOR;
        boolean band = attribute == EnvironmentAttributes.SUNRISE_SUNSET_COLOR;
        if (!sky && !fog && !band || !VibrantVisuals.SKY_SCATTERING.on() || ATMOSPHERES.isEmpty()) return java;
        if (!(level instanceof ClientLevel client) || position == null
            || client.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) {
            return java;
        }

        Seen seen = at(client, position, (int) Math.floorMod(Platform.dayTime(level), 24000L),
            probe.getValue(EnvironmentAttributes.SUN_ANGLE, partialTicks),
            probe.getValue(EnvironmentAttributes.MOON_ANGLE, partialTicks));
        if (seen.painted() <= 0) return java;

        float[] ours = sky ? seen.zenith() : fog ? seen.horizon() : seen.sunward();
        float[] theirs = channels(java);
        float keep = 1 - seen.painted() + seen.painted() * client.getRainLevel(partialTicks);
        float[] mixed = new float[4];
        for (int channel = 0; channel < 4; channel++) {
            float own = channel < ours.length ? ours[channel] : 1;
            mixed[channel] = own + (theirs[channel] - own) * keep;
        }
        return (V) value(mixed, band);
    }

    /**
     * The sky around the camera at one moment, blended over the biomes around it.
     *
     * @param sunAngle Java's `SUN_ANGLE`, in degrees
     * @param moonAngle Java's `MOON_ANGLE`, in degrees
     */
    public static Seen at(ClientLevel level, Vec3 position, int tick, float sunAngle, float moonAngle) {
        Moment last = cached;
        if (last != null && last.holds(level, position, tick, sunAngle, moonAngle)) return last.seen();

        Map<Holder<Biome>, Float> weights = new IdentityHashMap<>();
        ColourGrading.weigh(level, position, (biome, weight) -> weights.merge(biome, weight, Float::sum));
        float total = (float) weights.values().stream().mapToDouble(Float::doubleValue).sum();

        float[] zenith = new float[3];
        float[] horizon = new float[3];
        float[] sunward = new float[4];
        float painted = 0;
        for (Map.Entry<Holder<Biome>, Float> entry : weights.entrySet()) {
            Seen one = of(entry.getKey(), tick, sunAngle, moonAngle);
            if (one == null) continue;

            float weight = entry.getValue() / total;
            painted += weight;
            for (int channel = 0; channel < 4; channel++) {
                if (channel < 3) {
                    zenith[channel] += one.zenith()[channel] * weight;
                    horizon[channel] += one.horizon()[channel] * weight;
                }
                sunward[channel] += one.sunward()[channel] * weight;
            }
        }
        if (painted > 0) {
            for (int channel = 0; channel < 4; channel++) {
                if (channel < 3) {
                    zenith[channel] /= painted;
                    horizon[channel] /= painted;
                }
                sunward[channel] /= painted;
            }
        }

        Seen seen = new Seen(zenith, horizon, sunward, painted);
        cached = new Moment(level, position, tick, sunAngle, moonAngle, seen);
        return seen;
    }

    /** One biome's sky on its own, or nothing where no collection the packs ship paints it. */
    public static Seen of(Holder<Biome> biome, int tick, float sunAngle, float moonAngle) {
        String name = biome.getRegisteredName();
        AtmosphereDefinition atmosphere = ATMOSPHERES.get(
            ATMOSPHERE_NAMED.getOrDefault(name, AtmosphereDefinition.WHOLE_WORLD));
        if (atmosphere == null) return null;

        LightingDefinition lighting = LIGHTINGS.getOrDefault(
            LIGHTING_NAMED.getOrDefault(name, LightingDefinition.WHOLE_WORLD),
            LIGHTINGS.getOrDefault(LightingDefinition.WHOLE_WORLD, UNLIT));
        return seen(atmosphere, lighting, tick, (float) Math.toRadians(sunAngle), (float) Math.toRadians(moonAngle));
    }

    /**
     * The three colours one collection paints at one moment.
     *
     * @param sunAngle Java's `SUN_ANGLE`, in radians
     * @param moonAngle Java's `MOON_ANGLE`, in radians
     */
    public static Seen seen(AtmosphereDefinition atmosphere, LightingDefinition lighting, int tick,
        float sunAngle, float moonAngle) {
        LightingDefinition.Orbital sun = lighting.sun(tick, sunAngle);
        LightingDefinition.Orbital moon = lighting.moon(tick, moonAngle);
        float exposure = atmosphere.exposure(lighting);

        float[] zenith = AtmosphereDefinition.displayed(atmosphere.scatter(tick, OVERHEAD, sun, moon).total(),
            exposure);
        float[] across = new float[3];
        for (float[] side : ACROSS) {
            float[] light = atmosphere.scatter(tick, side, sun, moon).total();
            for (int channel = 0; channel < 3; channel++) across[channel] += light[channel] / ACROSS.length;
        }
        float[] horizon = AtmosphereDefinition.displayed(across, exposure);

        float[] below = {Math.sin(sunAngle) > 0 ? -1 : 1, 0, 0};
        AtmosphereDefinition.Scattered toward = atmosphere.scatter(tick, below, sun, moon);
        float[] shown = AtmosphereDefinition.displayed(toward.total(), exposure);
        float[] sunward = {shown[0], shown[1], shown[2], toward.mieShare()};
        return new Seen(zenith, horizon, sunward, 1);
    }

    /** A colour attribute's value as sRGB channels from 0 to 1, alpha last. */
    private static float[] channels(Object value) {
        //? if >=26.3 {
        /*if (value instanceof org.joml.Vector4fc colour) {
            return new float[] {colour.x(), colour.y(), colour.z(), colour.w()};
        }
        org.joml.Vector3fc colour = (org.joml.Vector3fc) value;
        return new float[] {colour.x(), colour.y(), colour.z(), 1};
        *///?} else {
        int colour = (Integer) value;
        return new float[] {(colour >> 16 & 0xFF) / 255f, (colour >> 8 & 0xFF) / 255f, (colour & 0xFF) / 255f,
            (colour >>> 24) / 255f};
        //?}
    }

    /** The value of a colour attribute holding these channels, alpha last. */
    private static Object value(float[] channels, boolean withAlpha) {
        //? if >=26.3 {
        /*return withAlpha ? new org.joml.Vector4f(channels[0], channels[1], channels[2], channels[3])
            : new org.joml.Vector3f(channels[0], channels[1], channels[2]);
        *///?} else {
        return net.minecraft.util.ARGB.colorFromFloat(withAlpha ? channels[3] : 1, channels[0], channels[1],
            channels[2]);
        //?}
    }
}
