package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.pack.GapReport;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The two textures a face whose tint its texture's alpha masks is drawn from, which Java draws the
 * way it draws a grass block's side: an untinted base and a tinted cutout over it.
 *
 * The base is the texture made opaque. The mask keeps the colour, its alpha cut at half for Java's
 * cutout, and an `_s` whose blue holds the alpha as `1 + round(63 a)`, the range labPBR reads as
 * porosity. Bedbug's own `_s` never writes it otherwise, so on an add-on block, the only place it reads
 * the mark, Bedbug Vibrant draws a texel whose blue lies in it as Bedrock's tint mask,
 * `mix(t, t x tint, a)` at an alpha of one, with the alpha read back from the blue.
 *
 * @param base the base texture's sprite id
 * @param mask the mask texture's sprite id
 */
public record AlphaMaskedTint(String base, String mask) {
    public static final String BASE = "_tint_base";
    public static final String MASK = "_tint_mask";

    /** The highest blue of the range the alpha is written in, its lowest being one. */
    public static final int MARKER_TOP = 64;

    /**
     * Writes both textures beside the converted texture `sprite` names, with its sidecars and its
     * animation, or reports the face and answers null where the texture is not the pack's own.
     */
    public static AlphaMaskedTint write(PackOutput out, String sprite) throws IOException {
        int colon = sprite.indexOf(':');
        Path textures = out.assetFile(sprite.substring(0, colon), "textures");
        String path = sprite.substring(colon + 1);
        Path colour = textures.resolve(path + ".png");
        BufferedImage image = Files.isRegularFile(colour) ? ImageIO.read(colour.toFile()) : null;
        if (image == null) {
            GapReport.current().unsupported("alpha_masked_tint on a texture the pack does not ship");
            return null;
        }

        int width = image.getWidth();
        int height = image.getHeight();
        BufferedImage base = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        BufferedImage mask = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int pixel = image.getRGB(x, y);
                base.setRGB(x, y, pixel | 0xFF000000);
                mask.setRGB(x, y, (pixel >>> 24 >= 128 ? 0xFF000000 : 0) | pixel & 0xFFFFFF);
            }
        }

        Path specular = textures.resolve(path + "_s.png");
        BufferedImage surface = Files.isRegularFile(specular) ? ImageIO.read(specular.toFile()) : null;
        BufferedImage marked = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                // A texture with no `_s` is a rough dielectric: smoothness and reflectance nothing,
                // and an emission of 255, which labPBR reads as none.
                int under = surface == null ? 0xFF000000
                    : surface.getRGB(x * surface.getWidth() / width, y * surface.getHeight() / height);
                int alpha = image.getRGB(x, y) >>> 24;
                marked.setRGB(x, y, under & 0xFFFFFF00 | marker(alpha));
            }
        }

        ImageIO.write(base, "PNG", textures.resolve(path + BASE + ".png").toFile());
        ImageIO.write(mask, "PNG", textures.resolve(path + MASK + ".png").toFile());
        ImageIO.write(marked, "PNG", textures.resolve(path + MASK + "_s.png").toFile());
        if (surface != null) copy(specular, textures.resolve(path + BASE + "_s.png"));
        for (String suffix : new String[] {BASE, MASK}) {
            copy(textures.resolve(path + "_n.png"), textures.resolve(path + suffix + "_n.png"));
            copy(textures.resolve(path + ".png.mcmeta"), textures.resolve(path + suffix + ".png.mcmeta"));
        }
        return new AlphaMaskedTint(sprite + BASE, sprite + MASK);
    }

    /** The blue an `_s` texel of the mask carries for a texture alpha from 0 to 255. */
    public static int marker(int alpha) {
        return 1 + Math.round(alpha * (MARKER_TOP - 1) / 255F);
    }

    private static void copy(Path from, Path to) throws IOException {
        if (Files.isRegularFile(from)) Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
    }
}
