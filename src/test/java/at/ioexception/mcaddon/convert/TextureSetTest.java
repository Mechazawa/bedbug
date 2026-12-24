package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.pack.BedrockPack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The labPBR channels a Bedrock texture set is rewritten into, and where its layers are looked up.
 *
 * Bedrock and labPBR store the same four surface properties, and none of the four is a straight
 * copy. labPBR wants perceptual smoothness where Bedrock stores roughness, reads green above 229 as
 * "this is metal" rather than as a reflectance, reserves the bottom of the blue channel so
 * subsurface scattering starts above 64, and reads a full alpha as "not emissive" instead of as the
 * brightest possible glow.
 */
class TextureSetTest {
    private static final String COLOUR = "textures/blocks/stone";
    private static final String COMBINED = "textures/blocks/stone_mer";
    private static final String HEIGHT = "textures/blocks/stone_height";

    @TempDir
    Path directory;

    /**
     * Each case is one pixel of the metalness, emissive, roughness and subsurface map, written as
     * alpha, red, green, blue, against the sidecar pixel it has to produce.
     */
    @ParameterizedTest
    @CsvSource({
        "00000000, FFFF0A00",
        "00FF00FF, FF00FF00",
        "007F0000, FFFF7200",
        "00800000, FFFF7200",
        "00FF0000, FFFFFF00",
        "0000FF00, FEFF0A00",
        "01000000, FFFF0A41",
        "8064C840, C87F59A0",
    })
    void encodesTheSpecularSidecar(String map, String expected) throws IOException {
        texture(COLOUR, BufferedImage.TYPE_INT_RGB, 0xFF808080);
        texture(COMBINED, BufferedImage.TYPE_INT_ARGB, hex(map));

        List<TextureSet.Sidecar> sidecars =
            TextureSet.shaderSidecars(new TextureSet(COLOUR, null, null, COMBINED, null).layers(pack()), false);

        assertEquals(1, sidecars.size());
        assertEquals("_s", sidecars.get(0).suffix());
        assertEquals(hex(expected), sidecars.get(0).image().getRGB(0, 0));
    }

    /** A map shipped without an alpha channel says nothing about subsurface scattering. */
    @Test
    void readsNoSubsurfaceFromAMapWithNoAlphaChannel() throws IOException {
        texture(COLOUR, BufferedImage.TYPE_INT_RGB, 0xFF808080);
        texture(COMBINED, BufferedImage.TYPE_INT_RGB, 0xFF000000);

        List<TextureSet.Sidecar> sidecars =
            TextureSet.shaderSidecars(new TextureSet(COLOUR, null, null, COMBINED, null).layers(pack()), false);

        assertEquals(0xFFFF0A00, sidecars.get(0).image().getRGB(0, 0));
    }

    @Test
    void writesANormalSidecarOnlyWhenThereIsANormalOrHeightLayer() throws IOException {
        texture(COLOUR, BufferedImage.TYPE_INT_RGB, 0xFF808080);
        texture(COMBINED, BufferedImage.TYPE_INT_ARGB, 0x00000000);
        texture("textures/blocks/stone_normal", BufferedImage.TYPE_INT_RGB, 0xFF8080FF);

        assertEquals(List.of("_s"),
            suffixes(new TextureSet(COLOUR, null, null, COMBINED, null)));
        assertEquals(List.of("_n", "_s"),
            suffixes(new TextureSet(COLOUR, "textures/blocks/stone_normal", null, COMBINED, null)));
    }

    @Test
    void listsEveryLayerThatIsNotTheColourOne() {
        assertEquals(List.of("normal", "height", "combined"),
            List.copyOf(new TextureSet("colour", "normal", "height", "combined", null).auxiliary()));
        assertEquals(List.of("combined"),
            List.copyOf(new TextureSet("colour", null, null, "combined", null).auxiliary()));
        assertEquals(List.of(), List.copyOf(new TextureSet("colour", null, null, null, null).auxiliary()));
    }

    /** A set names its layers by bare file name, which means relative to the set's own directory. */
    @Test
    void resolvesLayerNamesAgainstTheDirectoryTheSetSitsIn() throws IOException {
        Path file = write("textures/blocks/stone.texture_set.json", """
            {
              "minecraft:texture_set": {
                "color": "stone",
                "normal": "stone_normal",
                "metalness_emissive_roughness": "stone_mer"
              }
            }
            """);

        TextureSet set = TextureSet.tryFrom(pack(), file);

        assertEquals("textures/blocks/stone", set.colour());
        assertEquals("textures/blocks/stone_normal", set.normal());
        assertEquals("textures/blocks/stone_mer", set.combined());
        assertNull(set.heightmap());
    }

    /** Newer packs spell the combined layer with its fourth channel in the key. */
    @Test
    void readsEitherSpellingOfTheCombinedLayer() throws IOException {
        Path file = write("textures/blocks/stone.texture_set.json", """
            {
              "minecraft:texture_set": {
                "color": "stone",
                "metalness_emissive_roughness_subsurface": "stone_mers"
              }
            }
            """);

        assertEquals("textures/blocks/stone_mers", TextureSet.tryFrom(pack(), file).combined());
    }

    /**
     * A combined layer written as values fills every texel with them: three channels as an array or
     * as `#RRGGBB`, four with subsurface last in an array and first in `#AARRGGBB`.
     */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "metalness_emissive_roughness; [130, 135, 140]; FF82878C",
        "metalness_emissive_roughness; \"#FBA34C\"; FFFBA34C",
        "metalness_emissive_roughness_subsurface; [64, 0, 0, 128]; 80400000",
        "metalness_emissive_roughness_subsurface; \"#80400000\"; 80400000",
    })
    void readsACombinedLayerWrittenAsValues(String key, String value, String expected) throws IOException {
        texture(COLOUR, BufferedImage.TYPE_INT_RGB, 0xFF808080);
        Path file = write("textures/blocks/stone.texture_set.json",
            "{\"minecraft:texture_set\": {\"color\": \"stone\", \"" + key + "\": " + value + "}}");

        TextureSet set = TextureSet.tryFrom(pack(), file);

        assertNull(set.combined());
        assertEquals(hex(expected), set.layers(pack()).combined().getRGB(0, 0));
    }

    /** A hex heightmap passes Bedrock's schema as a string and reaches no slot: the rest of the set stays. */
    @Test
    void dropsAHeightmapWrittenAsAHexValue() throws IOException {
        texture(COLOUR, BufferedImage.TYPE_INT_RGB, 0xFF808080);
        Path file = write("textures/blocks/stone.texture_set.json",
            "{\"minecraft:texture_set\": {\"color\": \"stone\", \"heightmap\": \"#808080\"}}");

        TextureSet set = TextureSet.tryFrom(pack(), file);

        assertFalse(set.refused());
        assertNull(set.heightmap());
        assertEquals(List.of(), suffixes(set));
    }

    /**
     * Bedrock's schema refuses a heightmap that is not a string, and a set naming both a heightmap and
     * a normal map. Either set is refused whole: its texture is the missing texture with no maps, and
     * the pack is told with Bedrock's message.
     */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "\"heightmap\": 0.5; unknown child schema option type",
        "\"heightmap\": [128, 128, 128]; unknown child schema option type",
        "\"heightmap\": \"stone_height\", \"normal\": \"stone_normal\"; both `heightmap` AND `normal`",
    })
    void refusesASetItsSchemaRefuses(String layers, String message) throws IOException {
        BedrockPack pack = pack();
        Path file = write("textures/blocks/stone.texture_set.json",
            "{\"minecraft:texture_set\": {\"color\": \"stone\", \"metalness_emissive_roughness\": [0, 0, 0], "
                + layers + "}}");

        TextureSet set = TextureSet.tryFrom(pack, file);

        assertTrue(set.refused());
        assertEquals(COLOUR, set.colour());
        assertEquals(List.of(), suffixes(set));
        assertTrue(pack.gaps().answers().stream().anyMatch(line -> line.strip().startsWith(
            "textures/blocks/stone.texture_set.json") && line.contains(message)), pack.gaps().answers().toString());
    }

    /**
     * Bedrock's loader turns a heightmap into the slopes at each texel's edges, each the texel's height
     * less its neighbour's, the neighbour at the image's border taken from its other side. A ramp from
     * 0 to 255 slopes up toward its right everywhere and falls the whole way where it wraps. The sidecar
     * keeps left, right, bottom and top in red, green, blue and alpha.
     */
    @ParameterizedTest
    @CsvSource({
        "0, 7F00557F",
        "1, 7FAA557F",
        "3, 7FAAFF7F",
    })
    void writesARampAsTheSlopesAtItsEdges(int column, String expected) throws IOException {
        image(COLOUR, 4, 1, (x, y) -> 0xFF808080);
        image(HEIGHT, 4, 1, (x, y) -> 0xFF000000 | x * 85 * 0x010101);

        assertEquals(hex(expected), heightSidecar().getRGB(column, 0));
    }

    /** One height everywhere is flat, whatever its colour: Bedrock turns (255, 128, 0) into 127 at every edge. */
    @Test
    void writesAHeightmapOfOneColourFlat() throws IOException {
        image(COLOUR, 2, 2, (x, y) -> 0xFF808080);
        image(HEIGHT, 2, 2, (x, y) -> 0xFFFF8000);

        assertEquals(0x7F7F7F7F, heightSidecar().getRGB(1, 1));
    }

    /** A coloured heightmap is read by its red: steps in green and blue alone slope nothing. */
    @Test
    void readsAColouredHeightmapByItsRed() throws IOException {
        image(COLOUR, 2, 1, (x, y) -> 0xFF808080);
        image(HEIGHT, 2, 1, (x, y) -> x == 0 ? 0xFFFF00FF : 0xFF00FF00);

        assertEquals(0x7FFFFF7F, heightSidecar().getRGB(0, 0));
    }

    /**
     * A heightmap Bedbug Vibrant reads with no add-on mark, as on an entity, keeps its heights in alpha
     * over a flat normal and a whole blue, which a labPBR shader pack reads as heights.
     */
    @Test
    void writesHeightsWhereNoEdgeSlopesAreRead() throws IOException {
        image(COLOUR, 2, 1, (x, y) -> 0xFF808080);
        image(HEIGHT, 2, 1, (x, y) -> x == 0 ? 0xFF646464 : 0xFFFF8000);

        BufferedImage sidecar = TextureSet.shaderSidecars(
            new TextureSet(COLOUR, null, HEIGHT, null, null).layers(pack()), false).getFirst().image();

        assertEquals(0x647F7FFF, sidecar.getRGB(0, 0));
        assertEquals(0xFF7F7FFF, sidecar.getRGB(1, 0));
    }

    /** A grey heightmap is read by the bytes it stores, which Java's grey colour space would change. */
    @Test
    void readsAGreyHeightmapByItsStoredValue() throws IOException {
        image(COLOUR, 2, 1, (x, y) -> 0xFF808080);
        BufferedImage grey = new BufferedImage(2, 1, BufferedImage.TYPE_BYTE_GRAY);
        grey.getRaster().setSample(0, 0, 0, 100);
        ImageIO.write(grey, "png", directory.resolve(HEIGHT + ".png").toFile());

        assertEquals(0x7FB1B17F, heightSidecar().getRGB(0, 0));
    }

    @Test
    void answersNullForAFileThatIsNotATextureSet() throws IOException {
        assertNull(TextureSet.tryFrom(pack(), write("textures/blocks/stone.json", "{\"other\": {}}")));
    }

    private List<String> suffixes(TextureSet set) {
        return TextureSet.shaderSidecars(set.layers(pack()), true).stream().map(TextureSet.Sidecar::suffix).toList();
    }

    private BedrockPack pack() {
        return new BedrockPack(directory, null, "test.mcaddon");
    }

    private BufferedImage heightSidecar() {
        return TextureSet.shaderSidecars(new TextureSet(COLOUR, null, HEIGHT, null, null).layers(pack()), true)
            .getFirst().image();
    }

    private void image(String path, int width, int height, IntBinaryOperator paint)
        throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) image.setRGB(x, y, paint.applyAsInt(x, y));
        }
        Path file = directory.resolve(path + ".png");
        Files.createDirectories(file.getParent());
        ImageIO.write(image, "png", file.toFile());
    }

    private void texture(String path, int type, int argb) throws IOException {
        BufferedImage image = new BufferedImage(1, 1, type);
        image.setRGB(0, 0, argb);

        Path file = directory.resolve(path + ".png");
        Files.createDirectories(file.getParent());
        ImageIO.write(image, "png", file.toFile());
    }

    private Path write(String path, String body) throws IOException {
        Path file = directory.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, body);
        return file;
    }

    private static int hex(String value) {
        return (int) Long.parseLong(value, 16);
    }
}
