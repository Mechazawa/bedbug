package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.water.MoteDrift;
import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * The texels of {@link VibrantPack#STATE}, each a float, laid out in declaration order. The shader
 * pack reads a slot by its index as `SLOT_<name>`, which `lib/slots.glsl` holds; `ShaderLayoutTest`
 * writes that file from this enum and fails while the committed one differs.
 */
public enum StateSlot {
    /** One bit per {@link VibrantVisuals} part, in declaration order. */
    PARTS(1),
    /** Max density per block, zero density height, max density height, and 1 where uniform. */
    AIR_DENSITY(4),
    AIR_ALBEDO(3),
    AIR_PHASE_G(1),
    AIR_EXTINCTION(1),
    /** The sun's or the moon's radiance, π times Java's sky light colour and factor. */
    DIRECTIONAL_LIGHT(3),
    /** 1 where a pack states the water around the camera. */
    WATER_STATED(1),
    WATER_EXTINCTION(3),
    WATER_ALBEDO(3),
    WATER_VOLUME_EXTINCTION(1),
    WATER_REACH(1),
    /** Enabled, depth, frequency, frequency scaling, mix, octaves, pull, shape, speed, speed scaling. */
    WAVES(10),
    /** Enabled, frame length, power, scale and the frames of the texture shown. */
    CAUSTICS(5),
    REFLECTIONS(1),
    AIR_AMBIENT(3),
    WATER_PHASE_G(1),
    EMISSIVE_DESATURATION(1),
    SHADOW_TEXELS(1),
    BLOCKY_SHADOWS(1),
    /** 1 while `final` hands the frame to the colour grade through encodeFrame. */
    FRAME_ENCODED(1),
    SKY_STRENGTH(1),
    CAMERA_SKY(1),
    /** The ambient floor's colour, bytes over 255, and its lux. */
    AMBIENT_FLOOR(4),
    DIRECTIONAL_HUE(3),
    /** The directional light's lux over 100. */
    DIRECTIONAL_BRIGHTNESS(1),
    CASCADE_COUNT(1),
    AIR_SLICES(1),
    BLOCK_LIGHT_QUALITY(1),
    MARCH_STEPS(1),
    MARCH_HALVINGS(1),
    PROBE_SAMPLES(1),
    /** The rows of `sky_scattering.glsl`'s Atmosphere, four floats each. */
    SKY(40),
    /** Bedrock's underground fog colour, in the sky's units: nothing unless the camera is in water. */
    UNDERGROUND_FOG(3),
    GRADE_READS_SCENE(1),
    /** `generic`'s contrast, scale, offset and crosstalk. */
    GENERIC_CURVE(4),
    GENERIC_CROSS_SATURATION(1),
    REFERENCE_EXPOSURE(1),
    SKY_COLOUR(3),
    CLOUD_COLOUR(3),
    CLOUD_FOG_REACH(1),
    WATER_AMBIENT(3),
    /** Where the water fog the camera is in starts and ends, in blocks. */
    WATER_FOG(2),
    /** The lowest block `WaterLight`'s image holds. */
    WATER_LIGHT_CORNER(3),
    /** Four cascades at most, four floats each: view depth reached, bias and slope bias in blocks, taps. */
    CASCADES(4 * 4),
    /** Four cascades at most, two floats each: the middle of the slice and the half width of the box. */
    CASCADE_BOXES(4 * 2),
    CLOUDS_SHADE(1),
    CLOUD_DRIFT(1),
    CLOUD_BOTTOM(1),
    SURFACE_CLOUD_EDGE(1),
    AIR_CLOUD_EDGE(1),
    /** Where `PlayerFog` painted the fog to start and end, in blocks, nothing where it painted none. */
    PAINTED_FOG(2),
    /** {@link MoteDrift#slots}. */
    MOTES(MoteDrift.LAYERS * MoteDrift.SLOTS_PER_LAYER),
    /** The corner of the lattice `WaterBiomes`' map is centred on, x and z in blocks. */
    WATER_BIOMES_ORIGIN(2),
    END_SKY(1),
    STARS_COLOUR(1),
    END_FLASH_LIGHT(1),
    /** {@link ProbeSky#writeState}: the star angle, the stars' mean light and the moon tile's mean texel. */
    PROBE_SKY(5),
    CLOUDS_DRAWN(1),
    CLOUD_REACH(1),
    /** The term {@link VibrantDebug} draws, its ordinal. */
    DEBUG_TERM(1),
    SKY_INTENSITY(1),
    /** 1 while the active packs name a colour for any block's static block light. */
    TINTED_LIGHTS(1);

    private static final int[] INDICES = new int[values().length];
    public static final int COUNT;

    static {
        int index = 0;
        for (StateSlot slot : values()) {
            INDICES[slot.ordinal()] = index;
            index += slot.width;
        }
        COUNT = index;
    }

    public final int width;

    StateSlot(int width) {
        this.width = width;
    }

    public int index() {
        return INDICES[ordinal()];
    }

    public void put(FloatBuffer state, float... values) {
        if (values.length != width) {
            throw new IndexOutOfBoundsException(name() + " holds " + width + " floats, not " + Arrays.toString(values));
        }
        putAt(state, 0, values);
    }

    /** Writes `values` from `offset` floats into the slot. */
    public void putAt(FloatBuffer state, int offset, float... values) {
        if (offset < 0 || offset + values.length > width) {
            throw new IndexOutOfBoundsException(name() + " holds " + width + " floats, not "
                + Arrays.toString(values) + " at " + offset);
        }
        state.put(index() + offset, values);
    }
}
