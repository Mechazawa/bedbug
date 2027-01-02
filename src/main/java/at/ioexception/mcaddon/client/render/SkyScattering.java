package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.AtmosphereDefinition;
import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bedrock's sky scattering on Java's sky, while the player has the Vibrant Visuals sky scattering
 * option on.
 *
 * A biome takes the atmospherics and the lighting collections its client biome names, and those the
 * pack gives the whole world where it names none, and the settings of the biomes at the corners of the
 * cell holding the camera are blended by their weights ({@link BiomeCorners}), as Bedrock blends them.
 * {@link SkyPass} draws the blended sky in every direction the frame looks, over the sky disc Java has
 * drawn.
 *
 * Java's sky colours follow the same sky. `SKY_COLOR` is the light scattered straight down from
 * overhead. `FOG_COLOR` is the horizon the camera faces, which is the colour Bedrock fogs the middle of
 * the frame with. `SUNRISE_SUNSET_COLOR` is the horizon below the sun at an alpha of the share the mie
 * lobe gives of its brightness, which Java paints as its band around the sun; while the sky pass draws
 * that glow itself, the band's alpha is nothing.
 *
 * A biome no collection paints keeps Java's own share. In weather the sky is the same term with the
 * weather's grey in it ({@link AtmosphereDefinition.Sky#weathered}). Only a dimension with Java's
 * overworld sky is painted.
 */
public final class SkyScattering {
    private static final float[] OVERHEAD = {0, 1, 0};
    /** The horizon faced when the camera looks straight up or down. */
    private static final float[] SOUTH = {0, 0, 1};

    /** The lighting of a biome whose collection no pack ships: a white sun and no moon. */
    private static final LightingDefinition UNLIT = new LightingDefinition(LightingDefinition.WHOLE_WORLD,
        null, null, null, null, null, 0, null, null, null, null);

    private static Moment cached;

    /**
     * The sky around the camera at one moment.
     *
     * @param sky the settings blended over the biomes a collection paints, or nothing where none does
     * @param painted how much of the blend around the camera a collection paints, from 0 to 1
     */
    public record Around(AtmosphereDefinition.Sky sky, float exposure, float painted) {
        /**
         * The three colours Java's sky is drawn with, as sRGB channels from 0 to 1.
         *
         * @param facing the horizontal direction the camera faces, of length one
         */
        public Seen seen(float[] facing, float sunAngle) {
            float[] zenith = AtmosphereDefinition.displayed(sky.scatter(OVERHEAD).total(), exposure);
            float[] horizon = AtmosphereDefinition.displayed(sky.scatter(facing).total(), exposure);
            float[] below = {Math.sin(sunAngle) > 0 ? -1 : 1, 0, 0};
            AtmosphereDefinition.Scattered toward = sky.scatter(below);
            float[] shown = AtmosphereDefinition.displayed(toward.total(), exposure);
            return new Seen(zenith, horizon, new float[] {shown[0], shown[1], shown[2], toward.mieShare()});
        }
    }

    /**
     * Java's three sky colours, as sRGB channels from 0 to 1.
     *
     * @param sunward the horizon below the sun, its fourth channel the mie lobe's share
     */
    public record Seen(float[] zenith, float[] horizon, float[] sunward) {
    }

    private record Moment(Atmospheres settings, Level level, Vec3 position, int tick, float sunAngle,
        float moonAngle, float rain, float thunder, float weather, Around around) {
        boolean holds(Atmospheres otherSettings, Level otherLevel, Vec3 otherPosition, int otherTick,
            float otherSun, float otherMoon, float otherRain, float otherThunder, float otherWeather) {
            return settings == otherSettings && level == otherLevel && position.equals(otherPosition)
                && tick == otherTick && sunAngle == otherSun && moonAngle == otherMoon && rain == otherRain
                && thunder == otherThunder && weather == otherWeather;
        }
    }

    /**
     * The coloured atmospherics and the lighting collections the packs ship, and the collections each
     * biome names.
     */
    public record Atmospheres(Map<String, AtmosphereDefinition> atmospheres, Map<String, LightingDefinition> lightings,
        Map<String, String> atmosphereNamed, Map<String, String> lightingNamed, Map<String, String> skyColourNamed) {
        static Atmospheres read(List<ConvertedPack> packs) {
            Map<String, AtmosphereDefinition> atmospheres = new HashMap<>();
            Map<String, LightingDefinition> lightings = new HashMap<>();
            Map<String, String> atmosphereNamed = new HashMap<>();
            Map<String, String> lightingNamed = new HashMap<>();
            Map<String, String> skyColourNamed = new HashMap<>();
            EndFlash.END.forEach(biome -> atmosphereNamed.put("minecraft:" + biome, EndSky.END_ATMOSPHERICS));
            for (ConvertedPack converted : packs) {
                AtmosphereDefinition.readAll(converted.pack()).forEach((identifier, atmosphere) -> {
                    if (atmosphere.coloured()) atmospheres.put(identifier, atmosphere);
                });
                lightings.putAll(LightingDefinition.readAll(converted.pack()));
                atmosphereNamed.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(),
                    converted.namespace(), "atmosphere_identifier"));
                lightingNamed.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(),
                    converted.namespace(), "lighting_identifier"));
                skyColourNamed.putAll(ClientBiomeDefinition.collectionsNamed(converted.pack(),
                    converted.namespace(), "sky_color"));
            }
            return new Atmospheres(Collections.unmodifiableMap(atmospheres),
                Collections.unmodifiableMap(lightings), Collections.unmodifiableMap(atmosphereNamed),
                Collections.unmodifiableMap(lightingNamed), Collections.unmodifiableMap(skyColourNamed));
        }

        /**
         * The whole-world lighting, or where no pack states one Mojang's sky intensity and ambient
         * floor with no emissive desaturation.
         */
        public LightingDefinition wholeWorld() {
            return lightings.getOrDefault(LightingDefinition.WHOLE_WORLD, UNLIT);
        }

        /**
         * The sky colour a biome's client biome states, as its bytes over 255, which Bedrock's sky
         * ambient takes in place of the colour of the biome's temperature, or nothing where it states
         * none or one that is no `#rrggbb`.
         */
        public Vector3f skyColour(Holder<Biome> biome) {
            String stated = skyColourNamed.get(biome.getRegisteredName());
            if (stated == null || !stated.matches("#[0-9a-fA-F]{6}")) return null;
            int rgb = Integer.parseInt(stated.substring(1), 16);
            return new Vector3f((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f);
        }

        /**
         * The lighting collection a biome names, else the whole-world one, else Mojang's sky intensity
         * and ambient floor with a white sun and no moon.
         */
        public LightingDefinition lighting(Holder<Biome> biome) {
            return lightings.getOrDefault(lightingNamed.getOrDefault(biome.getRegisteredName(),
                LightingDefinition.WHOLE_WORLD), wholeWorld());
        }

        /**
         * The atmospherics a biome names, else the whole-world ones, or nothing where no pack ships them.
         * Java's End biomes name `minecraft:end_atmospherics`, as Bedrock's one End biome does.
         */
        public AtmosphereDefinition atmosphere(Holder<Biome> biome) {
            return atmospheres.get(atmosphereNamed.getOrDefault(biome.getRegisteredName(),
                AtmosphereDefinition.WHOLE_WORLD));
        }

        /**
         * One biome's sky settings on their own, or nothing where no collection the packs ship paints it.
         *
         * @param sunAngle Java's `SUN_ANGLE`, in degrees
         * @param moonAngle Java's `MOON_ANGLE`, in degrees
         */
        public AtmosphereDefinition.Sky of(Holder<Biome> biome, int tick, float sunAngle, float moonAngle) {
            AtmosphereDefinition atmosphere = atmosphere(biome);
            if (atmosphere == null) return null;

            LightingDefinition lighting = lighting(biome);
            return atmosphere.at(tick, lighting.sun(tick, (float) Math.toRadians(sunAngle)),
                lighting.moon(tick, (float) Math.toRadians(moonAngle)));
        }
    }

    private SkyScattering() {
    }

    /**
     * The sky the frame draws around this camera, or nothing where the option is off, no pack paints
     * it, or the dimension has no overworld sky.
     */
    public static Around around(Level level, Camera camera, float partialTicks) {
        if (!VibrantVisuals.SKY_SCATTERING.on() || VibrantSettings.active().sky().atmospheres().isEmpty()) {
            return null;
        }
        if (!(level instanceof ClientLevel client)
            || client.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) {
            return null;
        }
        EnvironmentAttributeProbe probe = camera.attributeProbe();
        Around around = at(client, camera.position(), (int) Math.floorMod(Platform.dayTime(level), 24000L),
            probe.getValue(EnvironmentAttributes.SUN_ANGLE, partialTicks),
            probe.getValue(EnvironmentAttributes.MOON_ANGLE, partialTicks));
        return around.painted() > 0 ? around : null;
    }

    /**
     * The sky Bedrock swaps in while the camera is in water, under this moment's sun, moon and blend
     * stops, whether or not the option is on or a pack paints the sky, or nothing in a dimension with no
     * overworld sky.
     */
    public static AtmosphereDefinition.Sky underWater(Level level, Camera camera, float partialTicks) {
        if (!(level instanceof ClientLevel client)
            || client.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) {
            return null;
        }
        EnvironmentAttributeProbe probe = camera.attributeProbe();
        int tick = (int) Math.floorMod(Platform.dayTime(level), 24000L);
        float sunAngle = probe.getValue(EnvironmentAttributes.SUN_ANGLE, partialTicks);
        float moonAngle = probe.getValue(EnvironmentAttributes.MOON_ANGLE, partialTicks);
        Around around = at(client, camera.position(), tick, sunAngle, moonAngle);
        if (around.sky() != null) return around.sky().underWater();
        LightingDefinition lighting = VibrantSettings.active().sky().lighting(client.getBiome(camera.blockPosition()));
        return AtmosphereDefinition.Sky.underWater(lighting.sun(tick, (float) Math.toRadians(sunAngle)),
            lighting.moon(tick, (float) Math.toRadians(moonAngle)));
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
        if (!sky && !fog && !band || !VibrantVisuals.SKY_SCATTERING.on()
            || VibrantSettings.active().sky().atmospheres().isEmpty()) {
            return java;
        }
        if (!(level instanceof ClientLevel client) || position == null
            || client.dimensionType().skybox() != DimensionType.Skybox.OVERWORLD) {
            return java;
        }

        float sunAngle = probe.getValue(EnvironmentAttributes.SUN_ANGLE, partialTicks);
        Around around = at(client, position, (int) Math.floorMod(Platform.dayTime(level), 24000L), sunAngle,
            probe.getValue(EnvironmentAttributes.MOON_ANGLE, partialTicks));
        if (around.painted() <= 0) return java;

        Seen seen = around.seen(facing(PlatformRender.mainCamera(Minecraft.getInstance()).forwardVector()),
            (float) Math.toRadians(sunAngle));
        float[] ours = sky ? seen.zenith() : fog ? seen.horizon() : seen.sunward();
        if (band && !VibrantPack.shaderPackInUse()) ours = new float[] {ours[0], ours[1], ours[2], 0};
        float[] theirs = channels(java);
        float keep = 1 - around.painted();
        float[] mixed = new float[4];
        for (int channel = 0; channel < 4; channel++) {
            float own = channel < ours.length ? ours[channel] : 1;
            mixed[channel] = own + (theirs[channel] - own) * keep;
        }
        return (V) value(mixed, band);
    }

    /** The horizontal part of a direction, of length one. */
    static float[] facing(Vector3fc forward) {
        float length = (float) Math.sqrt(forward.x() * forward.x() + forward.z() * forward.z());
        return length < 1e-4f ? SOUTH : new float[] {forward.x() / length, 0, forward.z() / length};
    }

    /**
     * The sky around the camera at one moment, its settings blended over the biomes around it.
     *
     * @param sunAngle Java's `SUN_ANGLE`, in degrees
     * @param moonAngle Java's `MOON_ANGLE`, in degrees
     */
    public static Around at(ClientLevel level, Vec3 position, int tick, float sunAngle, float moonAngle) {
        Atmospheres settings = VibrantSettings.active().sky();
        float rain = level.getRainLevel(1);
        float thunder = level.getThunderLevel(1);
        float weather = WeatherWeights.weight();
        Moment last = cached;
        if (last != null && last.holds(settings, level, position, tick, sunAngle, moonAngle, rain, thunder, weather)) {
            return last.around();
        }

        AtmosphereDefinition.Sky.Blend blend = new AtmosphereDefinition.Sky.Blend();
        float painted = 0;
        for (BiomeCorners.Corner corner : BiomeCorners.around(level, position).corners()) {
            AtmosphereDefinition.Sky one = settings.of(corner.biome(), tick, sunAngle, moonAngle);
            if (one == null) continue;
            blend.add(one, corner.weight());
            painted += corner.weight();
        }
        AtmosphereDefinition.Sky blended = blend.result();
        AtmosphereDefinition.Sky sky = blended == null ? null : blended.weathered(rain > 0, thunder, weather);
        Around around = new Around(sky, sky == null ? 0 : sky.exposure(), painted);
        cached = new Moment(settings, level, position, tick, sunAngle, moonAngle, rain, thunder, weather, around);
        return around;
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


    /**
     * The rows of the sky the pack paints. Bedrock swaps its sky for the one under water while the camera
     * is in water, whatever the atmospherics, and the fog under water and the sky probe follow it. In
     * lava and powder snow it swaps in the same zenith and horizon under its own sky. A frame the grade
     * exposes takes the sky in the scene's light like everything else.
     */
    static void writeSky(FloatBuffer state, StateRows.Tick tick) {
        ClientLevel level = tick.level();
        Camera camera = tick.camera();
        AtmosphereDefinition.Sky underWater = UnderwaterSky.underWater() ? underWater(level, camera, 1) : null;
        Around sky = underWater == null ? around(level, camera, 1) : null;
        AtmosphereDefinition.Sky end = underWater == null ? EndSky.around(level, camera) : null;
        if (underWater == null && sky == null && end == null) return;

        ByteBuffer rows = ByteBuffer.allocate(StateSlot.SKY.width * Float.BYTES).order(ByteOrder.nativeOrder());
        boolean toneMaps = ColourGrading.current().toneMaps();
        if (underWater != null) {
            underWater.write(rows, toneMaps ? AutoExposure.REFERENCE : underWater.exposure(), 1,
                AtmosphereDefinition.Fluid.WATER).flip();
            int day = (int) Math.floorMod(Platform.dayTime(level), 24000L);
            StateSlot.UNDERGROUND_FOG.put(state,
                underWater.undergroundFog(VibrantSettings.active().sky().wholeWorld().ambient(day).illuminance()));
        } else if (UnderwaterSky.inLavaOrPowderSnow(camera)) {
            AtmosphereDefinition.Sky inFluid = sky.sky().inFluid();
            inFluid.write(rows, toneMaps ? AutoExposure.REFERENCE : inFluid.exposure(), sky.painted(),
                AtmosphereDefinition.Fluid.LAVA_OR_POWDER_SNOW).flip();
        } else if (end != null) {
            end.write(rows, toneMaps ? AutoExposure.REFERENCE : end.exposure(), 1).flip();
            StateSlot.END_SKY.put(state, 1);
        } else {
            sky.sky().write(rows, toneMaps ? AutoExposure.REFERENCE : sky.exposure(), sky.painted()).flip();
        }
        for (int index = 0; index < StateSlot.SKY.width; index++) {
            StateSlot.SKY.putAt(state, index, rows.getFloat());
        }
    }
}
