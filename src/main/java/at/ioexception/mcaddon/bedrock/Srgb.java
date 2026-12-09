package at.ioexception.mcaddon.bedrock;

/** The sRGB transfer of a colour channel from 0 to 1, which `transfer.glsl` holds for the shaders. */
public final class Srgb {
    private Srgb() {
    }

    /** An sRGB channel as linear light. */
    public static float decode(float value) {
        return value <= 0.04045f ? value / 12.92f : (float) Math.pow((value + 0.055) / 1.055, 2.4);
    }

    /** Linear light as an sRGB channel, a value past one staying past one. */
    public static float encode(float linear) {
        return linear <= 0.0031308f ? linear * 12.92f
            : (float) (Math.pow(Math.abs(linear), 1 / 2.4) * 1.055 - 0.055);
    }
}
