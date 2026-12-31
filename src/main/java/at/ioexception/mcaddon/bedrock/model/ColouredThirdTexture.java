package at.ioexception.mcaddon.bedrock.model;

import java.awt.image.BufferedImage;

/**
 * Three textures a `COLOR_SECOND_TEXTURE` material draws as one, the third tinted by the render
 * controller's `color`.
 *
 * Bedrock's multitexture shader lays the second texture over the first by the second's alpha. Where
 * the third texture's alpha is over `ActorFPEpsilon`, 1e-5, which is under one step of an eight bit
 * alpha, so wherever it holds any, it draws the third instead as a colour mask does,
 * `mix(third, third * color, third.a)`, which is how a horse's leather armour takes its dye. The alpha
 * is always the first texture's, and the alpha tested form drops a texel only where that alpha is
 * under half and the second texture is clear.
 *
 * Java binds one texture to a pass and tints it with one colour, so the untinted result is one image
 * and the third texture, weighted by its own alpha, is a second image laid over it in the
 * controller's colour. A missing texture is read as clear. Each is sampled at the same point of the
 * model, so the images are as large as the largest of them.
 */
public record ColouredThirdTexture(BufferedImage first, BufferedImage second, BufferedImage third, boolean tested) {
    /** Every texel as drawn untinted, opaque where Bedrock draws it. */
    public BufferedImage composed() {
        return drawn(false);
    }

    /** The third texture where it shows, its alpha the weight of the tint. */
    public BufferedImage tintWeights() {
        return drawn(true);
    }

    private BufferedImage drawn(boolean weights) {
        int width = Math.max(first.getWidth(), Math.max(size(second, true), size(third, true)));
        int height = Math.max(first.getHeight(), Math.max(size(second, false), size(third, false)));
        BufferedImage drawn = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int base = sample(first, x, y, width, height);
                int over = sample(second, x, y, width, height);
                int tint = sample(third, x, y, width, height);
                if (tested && (base >>> 24) < HALF && over >>> 24 == 0) continue;

                if (weights) {
                    if (tint >>> 24 != 0) drawn.setRGB(x, y, tint);
                    continue;
                }
                int rgb = tint >>> 24 != 0 ? tint : mix(base, over, (over >>> 24) / 255f);
                drawn.setRGB(x, y, 0xFF000000 | rgb & 0xFFFFFF);
            }
        }
        return drawn;
    }

    /** An alpha under this is under half, which the alpha test drops. */
    private static final int HALF = 128;

    private static int mix(int under, int over, float weight) {
        int mixed = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int from = under >> shift & 0xFF;
            int to = over >> shift & 0xFF;
            mixed |= Math.round(from + (to - from) * weight) << shift;
        }
        return mixed;
    }

    private static int size(BufferedImage image, boolean wide) {
        if (image == null) return 0;
        return wide ? image.getWidth() : image.getHeight();
    }

    private static int sample(BufferedImage image, int x, int y, int width, int height) {
        return image == null ? 0 : image.getRGB(x * image.getWidth() / width, y * image.getHeight() / height);
    }
}
