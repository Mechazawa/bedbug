package at.ioexception.mcaddon.bedrock.pbr;

import at.ioexception.mcaddon.bedrock.AtmosphericWeather;
import at.ioexception.mcaddon.bedrock.Keyframes;

/**
 * Bedrock's clouds under Vibrant Visuals, as its `CloudsForwardPBR` lights them, read from the
 * Bedrock client 1.26.65.1. `cloud_light.glsl` is the same arithmetic for the Bedbug Vibrant pack.
 *
 * A face's colour is the cloud colour times the shade the cloud mesh gives that face. It takes the
 * sky's ambient light, a Lambert term of the directional light wrapped by {@link #WRAP} on both sides,
 * the back half fading over 16 blocks of the view's thickness, and the directional light scattered
 * forward through the cloud by Henyey-Greenstein at {@link #PHASE_G}, dimmed by {@link #EXTINCTION} a
 * block toward the light and fading over 16 blocks of half the view's thickness. The scattered part
 * does not take the face's colour. The cloud layer is a slab from {@link #BOTTOM} to {@link #TOP}.
 * Bedrock draws a cloud with blending off, so it hides the sky behind it whole, whatever the cloud
 * colour's alpha of 0.9.
 */
public final class CloudLight {
    public static final float BOTTOM = 192.33f;
    public static final float TOP = 196.33f;
    public static final float REACH = 16;
    public static final float PHASE_G = 0.5f;
    public static final float EXTINCTION = 0.0625f;
    public static final float WRAP = 0.307f;

    /** The grey a full rain turns the clouds toward, and the share it takes: `atmospheric_weather.json`. */
    private static final float RAIN_GREY = 191 / 255f;
    private static final float RAIN_SHARE = 0.95f;
    private static final float THUNDER_GREY = 30 / 255f;
    private static final float THUNDER_SHARE = 0.95f;

    /** `cloud_render_distance_scale` of Bedrock's PC ultra cloud settings, in render distances. */
    private static final float CLEAR_SCALE = 3;

    private CloudLight() {
    }

    /**
     * The distance a cloud starts to fog toward the sky at 0.9 of, fogging over the next whole of it:
     * `R mix(3, 1, k)`, R the render distance and k the weather weight, the clouds' own
     * `cloud_render_distance_scale` mixed toward `atmospheric_weather.json`'s, read from the Bedrock
     * client 1.26.65.1 (960 blocks in clear weather at a render distance of 320).
     */
    public static float fogReach(float weather, float renderDistance) {
        float scale = CLEAR_SCALE + (AtmosphericWeather.CLOUD_SCALE - CLEAR_SCALE) * Math.clamp(weather, 0f, 1f);
        return renderDistance * scale;
    }

    /**
     * The cloud colour at one tick of Java's clock and in this weather: white by day, falling to
     * (0.1, 0.1, 0.15) at night by the sun's turn, then mixed toward the rain's and the thunder's grey.
     */
    public static float[] colour(int tick, float rain, float thunder) {
        float day = Math.clamp((float) Math.cos(2 * Math.PI * Keyframes.sunTurn(tick)) * 2 + 0.5f, 0f, 1f);
        float[] colour = {0.1f + 0.9f * day, 0.1f + 0.9f * day, 0.15f + 0.85f * day};
        for (int channel = 0; channel < 3; channel++) {
            colour[channel] += (RAIN_GREY - colour[channel]) * rain * RAIN_SHARE;
            colour[channel] += (THUNDER_GREY - colour[channel]) * thunder * THUNDER_SHARE;
        }
        return colour;
    }

    /** The shade Bedrock's cloud mesh gives a face by the way it turns: 1 up, 0.749 down, 0.922 east and west. */
    public static float shade(float[] normal) {
        float x = Math.abs(normal[0]);
        float y = Math.abs(normal[1]);
        float z = Math.abs(normal[2]);
        if (y >= x && y >= z) return normal[1] > 0 ? 1 : 191 / 255f;
        return x >= z ? 235 / 255f : 1;
    }

    /** How far a ray from `from` along `way` runs inside the cloud slab, at most {@link #REACH}. */
    public static float throughSlab(float[] from, float[] way) {
        float run = way[1] > 1e-4f ? (TOP - from[1]) / way[1]
            : way[1] < -1e-4f ? (BOTTOM - from[1]) / way[1] : REACH;
        return Math.clamp(run, 0f, REACH);
    }

    /**
     * The light a face sends toward the eye besides the ambient light, in the unit of `sun`.
     *
     * @param face the face's colour, the cloud colour times its shade
     * @param normal the face's normal, toward the eye
     * @param toEye the way from the face to the eye, of length one
     * @param light the way to the directional light, of length one
     * @param thickness how far the view runs inside the cloud
     * @param lightDepth how far the light runs inside the cloud to the middle of that stretch
     */
    public static float[] direct(float[] face, float[] normal, float[] toEye, float[] light, float[] sun,
        float thickness, float lightDepth) {
        float squared = PHASE_G * PHASE_G;
        float spread = 1 + squared + 2 * PHASE_G * dot(light, toEye);
        float phase = (1 - squared) / (4 * (float) Math.PI * spread * (float) Math.sqrt(spread));
        float scattered = phase * (float) Math.exp(-lightDepth * EXTINCTION) * (1 - smoothstep(thickness / 2));
        float facing = dot(normal, light);
        float wrapped = (1 + WRAP) * (1 + WRAP);
        float lambert = (Math.max((facing + WRAP) / wrapped, 0) + Math.max((-facing + WRAP) / wrapped, 0)
            * (1 - smoothstep(thickness))) / (float) Math.PI;
        return new float[] {sun[0] * (scattered + face[0] * lambert), sun[1] * (scattered + face[1] * lambert),
            sun[2] * (scattered + face[2] * lambert)};
    }

    private static float smoothstep(float value) {
        float place = Math.clamp(value / REACH, 0f, 1f);
        return place * place * (3 - 2 * place);
    }

    private static float dot(float[] left, float[] right) {
        return left[0] * right[0] + left[1] * right[1] + left[2] * right[2];
    }
}
