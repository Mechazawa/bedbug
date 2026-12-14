package at.ioexception.mcaddon.resource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Block materials are read out of one streamed archive, a file kept only when its bytes match the
 * list, and turned into labPBR maps under Java's texture names. Every byte here is made up.
 */
class BlockMaterialsTest {
    private static final String COMMIT = "abc123";
    private static final String SET = "resource_pack/textures/blocks/rock.texture_set.json";
    private static final String MAP = "resource_pack/textures/blocks/rock_mers.png";
    private static final byte[] SET_BYTES = ("{\"minecraft:texture_set\": {\"color\": \"rock\","
        + " \"metalness_emissive_roughness_subsurface\": \"rock_mers\"}}").getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path cache;

    private static byte[] png(int argb) throws IOException {
        return png(argb, 2, 2);
    }

    private static byte[] png(int argb, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) image.setRGB(x, y, argb);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static byte[] archive(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("bedrock-samples-" + COMMIT + "/"));
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry("bedrock-samples-" + COMMIT + "/" + entry.getKey()));
                zip.write(entry.getValue());
            }
        }
        return out.toByteArray();
    }

    private static BlockMaterials listing(Map<String, byte[]> files, String javaName) {
        List<String> lines = new ArrayList<>(List.of("commit\t" + COMMIT, "archive\t1000"));
        files.forEach((path, bytes) -> lines.add("file\t" + path + "\t" + DefaultVisuals.sha256(bytes) + "\t"
            + bytes.length));
        lines.add("set\tresource_pack/textures/blocks/rock\t" + javaName);
        return BlockMaterials.read(lines);
    }

    private static Map<String, byte[]> rock() throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(SET, SET_BYTES);
        files.put(MAP, png(0x00FF00FF));
        return files;
    }

    @Test
    void theListedFilesAreWrittenAndEverythingElseInTheArchiveIsNot() throws IOException {
        Map<String, byte[]> files = rock();
        BlockMaterials materials = listing(files, "stone");
        Map<String, byte[]> entries = new LinkedHashMap<>(files);
        entries.put("resource_pack/textures/blocks/rock.png", png(0xFF808080));
        entries.put("behavior_pack/manifest.json", "{}".getBytes(StandardCharsets.UTF_8));
        byte[] zip = archive(entries);
        Path folder = materials.folder(cache);
        AtomicLong read = new AtomicLong();

        materials.fetch(folder, new ByteArrayInputStream(zip), read::set);

        assertTrue(folder.endsWith(Path.of("block-materials", COMMIT)));
        assertTrue(materials.missing(folder).isEmpty());
        assertFalse(Files.exists(folder.resolve("resource_pack/textures/blocks/rock.png")));
        assertFalse(Files.exists(folder.resolve("behavior_pack")));
        assertEquals(zip.length, read.get());
        assertEquals("https://codeload.github.com/Mojang/bedrock-samples/zip/" + COMMIT, materials.source().toString());
    }

    @Test
    void aFileWhoseBytesDifferFromTheListIsRefusedAndNotWritten() throws IOException {
        Map<String, byte[]> files = rock();
        BlockMaterials materials = listing(files, "stone");
        Map<String, byte[]> entries = new LinkedHashMap<>(files);
        entries.put(MAP, png(0x00000000));
        Path folder = materials.folder(cache);

        IOException refused = assertThrows(IOException.class,
            () -> materials.fetch(folder, new ByteArrayInputStream(archive(entries)), read -> { }));

        assertTrue(refused.getMessage().contains(MAP), refused.getMessage());
        assertFalse(Files.exists(folder.resolve(MAP)));
        assertEquals(List.of(MAP), materials.missing(folder).stream().map(DefaultVisuals.Listed::path).toList());
    }

    @Test
    void aListedFileTheArchiveLacksIsNamed() throws IOException {
        Map<String, byte[]> files = rock();
        BlockMaterials materials = listing(files, "stone");

        IOException refused = assertThrows(IOException.class, () -> materials.fetch(materials.folder(cache),
            new ByteArrayInputStream(archive(Map.of(SET, SET_BYTES))), read -> { }));

        assertTrue(refused.getMessage().contains(MAP), refused.getMessage());
    }

    @Test
    void anExceptionFromTheProgressListenerStopsTheRead() throws IOException {
        Map<String, byte[]> files = rock();
        BlockMaterials materials = listing(files, "stone");
        UncheckedIOException stop = new UncheckedIOException(new IOException("stopped"));

        UncheckedIOException thrown = assertThrows(UncheckedIOException.class, () -> materials.fetch(
            materials.folder(cache), new ByteArrayInputStream(archive(files)), read -> {
                throw stop;
            }));

        assertSame(stop, thrown);
    }

    @Test
    void convertWritesTheMapsUnderJavasNameOnce() throws IOException {
        Map<String, byte[]> files = rock();
        BlockMaterials materials = listing(files, "stone");
        Path folder = materials.folder(cache);
        materials.fetch(folder, new ByteArrayInputStream(archive(files)), read -> { });
        BufferedImage stone = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
        List<String> asked = new ArrayList<>();
        assertNull(materials.converted(folder));

        Path pack = materials.convert(folder, name -> {
            asked.add(name);
            return new BlockMaterials.JavaTexture(stone, null);
        }, name -> null);

        assertEquals(pack, materials.converted(folder));
        BufferedImage specular = ImageIO.read(pack.resolve("assets/minecraft/textures/block/stone_s.png").toFile());
        assertEquals(4, specular.getWidth());
        assertEquals(0xFF00FF00, specular.getRGB(3, 3));
        assertFalse(Files.exists(pack.resolve("assets/minecraft/textures/block/stone_n.png")));
        assertEquals(List.of("stone"), asked);

        materials.convert(folder, name -> {
            asked.add(name);
            return new BlockMaterials.JavaTexture(stone, null);
        }, name -> null);
        assertEquals(List.of("stone"), asked);
    }

    @Test
    void aSetWithNoJavaTextureWritesNothing() throws IOException {
        Map<String, byte[]> files = rock();
        BlockMaterials materials = listing(files, "->");
        Path folder = materials.folder(cache);
        materials.fetch(folder, new ByteArrayInputStream(archive(files)), read -> { });

        Path pack = materials.convert(folder,
            name -> new BlockMaterials.JavaTexture(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), null),
            name -> null);

        assertEquals(List.of("resource_pack/textures/blocks/rock"), materials.bedrockOwn());
        assertFalse(Files.exists(pack.resolve("assets")));
    }

    @Test
    void anAnimationTakesItsMapsAndItsMetadataOnlyWhenTheFramesMatch() throws IOException {
        byte[] animation = "{\"animation\": {\"frametime\": 8}}".getBytes(StandardCharsets.UTF_8);
        BufferedImage frames = new BufferedImage(4, 12, BufferedImage.TYPE_INT_ARGB);

        Map<String, byte[]> stacked = rock();
        stacked.put(MAP, png(0x00FF00FF, 2, 6));
        BlockMaterials matching = listing(stacked, "lantern");
        Path folder = matching.folder(cache.resolve("stacked"));
        matching.fetch(folder, new ByteArrayInputStream(archive(stacked)), read -> { });
        Path pack = matching.convert(folder, name -> new BlockMaterials.JavaTexture(frames, animation),
            name -> null);
        Path specular = pack.resolve("assets/minecraft/textures/block/lantern_s.png");
        assertEquals(12, ImageIO.read(specular.toFile()).getHeight());
        assertArrayEquals(animation, Files.readAllBytes(specular.resolveSibling("lantern_s.png.mcmeta")));

        Map<String, byte[]> single = rock();
        BlockMaterials still = listing(single, "lantern");
        Path stillFolder = still.folder(cache.resolve("single"));
        still.fetch(stillFolder, new ByteArrayInputStream(archive(single)), read -> { });
        Path stillPack = still.convert(stillFolder, name -> new BlockMaterials.JavaTexture(frames, animation),
            name -> null);
        assertFalse(Files.exists(stillPack.resolve("assets/minecraft/textures/block/lantern_s.png")));
    }

    @Test
    void aParticleRegionWritesItsEmissionUnderTheJavaParticleTexture() throws IOException {
        String set = "resource_pack/textures/particle/glow.texture_set.json";
        String map = "resource_pack/textures/particle/glow_mers.png";
        BufferedImage mers = new BufferedImage(16, 8, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 16; x++) mers.setRGB(x, y, x < 8 ? 0xFF000000 : 0xFF006300);
        }
        ByteArrayOutputStream mersBytes = new ByteArrayOutputStream();
        ImageIO.write(mers, "png", mersBytes);
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(set, ("{\"minecraft:texture_set\": {\"color\": \"glow\","
            + " \"metalness_emissive_roughness\": \"glow_mers\"}}").getBytes(StandardCharsets.UTF_8));
        files.put(map, mersBytes.toByteArray());
        List<String> lines = new ArrayList<>(List.of("commit\t" + COMMIT, "archive\t1000"));
        files.forEach((path, bytes) -> lines.add("file\t" + path + "\t" + DefaultVisuals.sha256(bytes) + "\t"
            + bytes.length));
        lines.add("particle\tresource_pack/textures/particle/glow\t8\t0\t8\t8\tflame");
        BlockMaterials materials = BlockMaterials.read(lines);
        Path folder = materials.folder(cache);
        materials.fetch(folder, new ByteArrayInputStream(archive(files)), read -> { });

        Path pack = materials.convert(folder, name -> null,
            name -> "flame".equals(name) ? new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB) : null);

        BufferedImage specular = ImageIO.read(pack.resolve("assets/minecraft/textures/particle/flame_s.png").toFile());
        assertEquals(8, specular.getWidth());
        assertEquals(8, specular.getHeight());
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) assertEquals(99, specular.getRGB(x, y) >>> 24);
        }
    }

    @Test
    void aStillTextureTakesAFlatNormalMapWhenEveryOtherNormalMapIsAnimated() throws IOException {
        byte[] animation = "{\"animation\": {\"frametime\": 2}}".getBytes(StandardCharsets.UTF_8);
        String waveSet = "resource_pack/textures/blocks/wave.texture_set.json";
        String waveNormal = "resource_pack/textures/blocks/wave_normal.png";
        Map<String, byte[]> files = rock();
        files.put(waveSet, ("{\"minecraft:texture_set\": {\"color\": \"wave\", \"normal\": \"wave_normal\"}}")
            .getBytes(StandardCharsets.UTF_8));
        files.put(waveNormal, png(0xFFC07FFF, 2, 6));
        List<String> lines = new ArrayList<>(List.of("commit\t" + COMMIT, "archive\t1000"));
        files.forEach((path, bytes) -> lines.add("file\t" + path + "\t" + DefaultVisuals.sha256(bytes) + "\t"
            + bytes.length));
        lines.add("set\tresource_pack/textures/blocks/rock\tstone");
        lines.add("set\tresource_pack/textures/blocks/wave\twater_still");
        BlockMaterials materials = BlockMaterials.read(lines);
        Path folder = materials.folder(cache);
        materials.fetch(folder, new ByteArrayInputStream(archive(files)), read -> { });

        Path pack = materials.convert(folder, name -> name.equals("water_still")
            ? new BlockMaterials.JavaTexture(new BufferedImage(4, 12, BufferedImage.TYPE_INT_ARGB), animation)
            : new BlockMaterials.JavaTexture(new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB), null),
            name -> null);

        Path block = pack.resolve("assets/minecraft/textures/block");
        assertTrue(Files.exists(block.resolve("water_still_n.png.mcmeta")));
        BufferedImage flat = ImageIO.read(block.resolve("stone_n.png").toFile());
        assertEquals(4, flat.getWidth());
        assertEquals(0xFF7F7FFF, flat.getRGB(2, 2));
        assertFalse(Files.exists(block.resolve("stone_n.png.mcmeta")));
    }
}
