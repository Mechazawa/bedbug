package at.ioexception.mcaddon.bedrock.model;

import java.awt.image.BufferedImage;

/**
 * A texture a `MULTI_COLOR_TINT` material draws, split into the two halves its two colours tint.
 *
 * Bedrock's entity shaders draw such a texel as
 * `mix(r * ChangeColor, g * MultiplicativeTintColor, ceil(g))` and keep its alpha: a texel with no
 * green is its red times the render controller's `color`, and any other is its green times the
 * multiplicative tint. Java tints a pass with one vertex colour, so each half becomes a grey image
 * of its own, clear where the other half is, drawn in a pass of its own.
 */
public record MultiColourTint(BufferedImage painted) {
    /** The texels the controller's `color` tints: those without green, each as grey at its red. */
    public BufferedImage red() {
        return layer(true);
    }

    /** The texels the multiplicative tint takes, each as grey at its green. */
    public BufferedImage green() {
        return layer(false);
    }

    private BufferedImage layer(boolean red) {
        BufferedImage drawn = new BufferedImage(painted.getWidth(), painted.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < painted.getHeight(); y++) {
            for (int x = 0; x < painted.getWidth(); x++) {
                int texel = painted.getRGB(x, y);
                int green = texel >> 8 & 0xFF;
                if (red != (green == 0)) continue;

                int grey = red ? texel >> 16 & 0xFF : green;
                drawn.setRGB(x, y, texel & 0xFF000000 | grey << 16 | grey << 8 | grey);
            }
        }
        return drawn;
    }
}
