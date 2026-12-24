package at.ioexception.mcaddon.bedrock;

/**
 * Bedrock's `StarsColor`, the grey a star's alpha is multiplied by before it is added to the sky, read
 * from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 92.3 and 97).
 *
 * It is `0.5 s^2`, `s = clamp((0.25 - 2 cos a) clamp(1 - 3 L, 0, 1), 0, 1)`, with `a` the angle the sun
 * is turned by (nothing at noon) and `L` the rain level between the last two ticks. Thunder takes no
 * part. Bedrock draws no stars while it is nothing.
 */
public final class StarsColour {
    private StarsColour() {
    }

    public static float of(float sunAngle, float rain) {
        float cosine = (float) Math.cos(Math.toRadians(sunAngle));
        float strength = Math.clamp((0.25f - 2 * cosine) * Math.clamp(1 - 3 * rain, 0f, 1f), 0f, 1f);
        return 0.5f * strength * strength;
    }
}
