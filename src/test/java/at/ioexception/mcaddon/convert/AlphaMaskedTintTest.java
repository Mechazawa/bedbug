package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.bedrock.behaviour.MaterialTint;
import at.ioexception.mcaddon.pack.SemVer;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * `alpha_masked_tint` masks a material instance's tint only with all three conditions Mojang states,
 * and a masked texture is drawn from an opaque base and a mask whose `_s` blue holds the alpha.
 */
class AlphaMaskedTintTest {
    private static final SemVer MASKING = new SemVer(1, 21, 120);

    @Test
    void aTintIsMaskedOnlyWithEveryConditionMojangStates() {
        MaterialTint masked = MaterialTint.tryFrom(instance("grass", "opaque"), MASKING);
        assertEquals(MaterialTint.Method.GRASS, masked.method());
        assertTrue(masked.alphaMasked());

        assertFalse(MaterialTint.tryFrom(instance("grass", "opaque"), new SemVer(1, 21, 110)).alphaMasked(),
            "a format before 1.21.120");
        assertFalse(MaterialTint.tryFrom(instance("grass", "alpha_test"), MASKING).alphaMasked(),
            "a render method other than opaque");
        assertNull(MaterialTint.tryFrom(instance("none", "opaque"), MASKING), "the tint method none");
    }

    @Test
    void theMaskKeepsTheAlphaInItsSpecularBlue(@TempDir Path root) throws IOException {
        PackOutput out = PackOutput.open(root, "test");
        Path textures = out.assetFile("tp", "textures/blocks");
        Files.createDirectories(textures);
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        BufferedImage specular = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                image.setRGB(x, y, (x < 8 ? 0 : x == 8 ? 0x80000000 : 0xFF000000) | 0xC8C8C8);
                specular.setRGB(x, y, 0xFE30A0F0);
            }
        }
        ImageIO.write(image, "PNG", textures.resolve("sod.png").toFile());
        ImageIO.write(specular, "PNG", textures.resolve("sod_s.png").toFile());

        AlphaMaskedTint copies = AlphaMaskedTint.write(out, "tp:blocks/sod");
        assertEquals("tp:blocks/sod" + AlphaMaskedTint.BASE, copies.base());
        assertEquals("tp:blocks/sod" + AlphaMaskedTint.MASK, copies.mask());

        BufferedImage base = ImageIO.read(textures.resolve("sod" + AlphaMaskedTint.BASE + ".png").toFile());
        BufferedImage mask = ImageIO.read(textures.resolve("sod" + AlphaMaskedTint.MASK + ".png").toFile());
        BufferedImage marked = ImageIO.read(textures.resolve("sod" + AlphaMaskedTint.MASK + "_s.png").toFile());
        assertEquals(0xFFC8C8C8, base.getRGB(0, 0), "the base is the texture made opaque");
        assertEquals(0, mask.getRGB(0, 0) >>> 24, "a clear texel stays clear in the mask");
        assertEquals(0xFF, mask.getRGB(8, 0) >>> 24, "a texel at half alpha is cut to opaque for Java's cutout");
        assertEquals(0xFE30A000 | 1, marked.getRGB(0, 0), "a clear texel's blue, the rest of its _s kept");
        assertEquals(33, marked.getRGB(8, 0) & 0xFF, "a texel at half alpha");
        assertEquals(AlphaMaskedTint.MARKER_TOP, marked.getRGB(15, 0) & 0xFF, "an opaque texel's blue");
    }

    private static JsonObject instance(String tint, String renderMethod) {
        return Json.parse("""
            {"texture": "sod", "render_method": "%s", "tint_method": "%s", "alpha_masked_tint": true}
            """.formatted(renderMethod, tint)).getAsJsonObject();
    }
}
