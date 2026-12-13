package at.ioexception.mcaddon.bedrock;

/**
 * What Bedrock's `renderer/atmospheric_weather.json` states for the sky in weather, which no pack
 * changes, and how the client uses it, read from the Bedrock client 1.26.65.1. The client reads the
 * file's `sky_transition_speed` nowhere, so it sets neither weather weight (`WeatherWeights`).
 */
public final class AtmosphericWeather {
    /** `rain_sky_color`, one grey in bytes. */
    public static final float RAIN_SKY = 103;
    /** `base_thunder_sky_color` and `thunder_sky_color_contribution`. */
    private static final float THUNDER_SKY = 51;
    private static final float THUNDER_SKY_SHARE = 0.75f;
    /** `directional_light_strength`, the share of its lux the directional light keeps in full weather. */
    public static final float DIRECTIONAL_LIGHT_STRENGTH = 0;
    /** `cloud_render_distance_scale`, the clouds' reach in full weather, in render distances. */
    public static final float CLOUD_SCALE = 1;

    private AtmosphericWeather() {
    }

    /**
     * The grey the sky takes in weather, in bytes: the rain's, mixed toward the thunder's by 0.75 of
     * the thunder level, 64 at full thunder.
     */
    public static float skyBytes(float thunder) {
        return RAIN_SKY + (THUNDER_SKY - RAIN_SKY) * Math.clamp(thunder, 0f, 1f) * THUNDER_SKY_SHARE;
    }

    /**
     * The share of its lux a directional light keeps at the weather's tint weight `k`:
     * `min(1, max(directional_light_strength, 1 - 2 k))`, which with Mojang's strength of nothing is
     * `max(0, 1 - 2 k)`.
     */
    public static float directionalShare(float weather) {
        return Math.min(1, Math.max(DIRECTIONAL_LIGHT_STRENGTH, 1 - 2 * Math.clamp(weather, 0f, 1f)));
    }
}
