package at.ioexception.mcaddon.resource;

import at.ioexception.mcaddon.convert.PackOutput;
import at.ioexception.mcaddon.convert.TextureSet;
import at.ioexception.mcaddon.pack.BedrockPack;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Mojang's texture sets for the game's own blocks, turned into the labPBR maps Java's shader packs read.
 *
 * Bedrock describes the surface of most vanilla blocks with a `*.texture_set.json` and its maps under
 * `resource_pack/textures/blocks/` of its resource pack; Java ships none. None of Mojang's files ships
 * with the mod. A client streams the `bedrock-samples` archive of the commit
 * `/mcaddon/block_materials.tsv` names, keeps every listed file whose bytes match the SHA-256 beside
 * its path, and writes `_n` and `_s` maps under the name of the Java block texture each set is paired
 * with, sized to that texture.
 *
 * @param javaNames  each paired set, by its path without the extension, to its Java block texture
 * @param bedrockOwn the sets no Java block texture stands for
 * @param particles  the regions of Mojang's particle texture sets that equal a Java particle texture
 */
public record BlockMaterials(String commit, long archiveBytes, List<DefaultVisuals.Listed> files,
    Map<String, String> javaNames, List<String> bedrockOwn, List<ParticleRegion> particles) {
    private static final String LIST = "/mcaddon/block_materials.tsv";
    private static final String SOURCE = "https://codeload.github.com/Mojang/bedrock-samples/zip/";
    private static final String SET = ".texture_set.json";
    private static final String UNPAIRED = "->";
    private static final String PACK = "pack";
    /** Changes whenever the maps written from the same files would differ. */
    private static final String CONVERTER = "4";
    /** A normal map facing straight out of its texture, one texel standing for all of it. */
    private static final BufferedImage FLAT_NORMAL = flatNormal();

    private static BufferedImage flatNormal() {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xFF7F7FFF);
        return image;
    }

    public static BlockMaterials listed() {
        try (InputStream stream = BlockMaterials.class.getResourceAsStream(LIST)) {
            if (stream == null) throw new IOException("missing " + LIST);
            return read(new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException unreadable) {
            throw new IllegalStateException("Could not read " + LIST, unreadable);
        }
    }

    /**
     * The list written as tab separated lines: `commit` and the commit, `archive` and its size in bytes,
     * `file`, a path, its SHA-256 and its size per file, `set`, a path and its Java texture or `->` per set,
     * and `particle`, a set's path, a region's x, y, width and height and the Java particle texture it equals.
     */
    public static BlockMaterials read(List<String> lines) {
        Map<String, List<String[]>> rows = lines.stream().filter(line -> !line.isBlank())
            .map(line -> line.split("\t"))
            .collect(Collectors.groupingBy(fields -> fields[0], LinkedHashMap::new, Collectors.toList()));
        String commit = rows.getOrDefault("commit", List.of()).stream().findFirst().map(fields -> fields[1])
            .orElseThrow(() -> new IllegalArgumentException("the list names no commit"));
        long archive = rows.getOrDefault("archive", List.of()).stream().findFirst()
            .map(fields -> Long.parseLong(fields[1])).orElse(0L);
        List<DefaultVisuals.Listed> files = rows.getOrDefault("file", List.of()).stream()
            .map(fields -> new DefaultVisuals.Listed(fields[1], fields[2], Long.parseLong(fields[3]))).toList();
        List<String[]> sets = rows.getOrDefault("set", List.of());
        Map<String, String> paired = sets.stream().filter(fields -> !UNPAIRED.equals(fields[2]))
            .collect(Collectors.toMap(fields -> fields[1], fields -> fields[2], (first, second) -> first,
                LinkedHashMap::new));
        List<String> own = sets.stream().filter(fields -> UNPAIRED.equals(fields[2])).map(fields -> fields[1]).toList();
        List<ParticleRegion> particles = rows.getOrDefault("particle", List.of()).stream()
            .map(fields -> new ParticleRegion(fields[1], Integer.parseInt(fields[2]), Integer.parseInt(fields[3]),
                Integer.parseInt(fields[4]), Integer.parseInt(fields[5]), fields[6])).toList();
        return new BlockMaterials(commit, archive, files, paired, own, particles);
    }

    /**
     * A region of a particle texture set's colour image, in texels, and the Java particle texture whose
     * pixels it equals.
     */
    public record ParticleRegion(String set, int x, int y, int width, int height, String javaName) {
    }

    /** The folder the files of this commit and the pack made from them are kept in, under the mod's cache. */
    public Path folder(Path cache) {
        return cache.resolve("block-materials").resolve(commit);
    }

    /** The archive of the whole repository at the pinned commit. Codeload sends it with no length. */
    public URI source() {
        return URI.create(SOURCE + commit);
    }

    /** The listed files the folder lacks or holds with other bytes. */
    public List<DefaultVisuals.Listed> missing(Path folder) {
        return files.stream().filter(file -> !DefaultVisuals.held(folder, file)).toList();
    }

    /**
     * Reads the repository archive as it arrives and writes every listed file the folder lacks, each
     * only once its bytes match the list, beside its place and then moved in. Nothing else in the
     * archive is written. An exception from the stream or from `bytesRead` stops the read and passes
     * out unchanged.
     *
     * @param bytesRead hears how many bytes of the archive have been read so far
     * @throws IOException naming the first file whose bytes differ from the list, or a listed file the
     *     archive did not hold, once the archive has been read to its end
     */
    public void fetch(Path folder, InputStream archive, LongConsumer bytesRead) throws IOException {
        Map<String, DefaultVisuals.Listed> wanted = missing(folder).stream()
            .collect(Collectors.toMap(DefaultVisuals.Listed::path, Function.identity()));
        String prefix = "bedrock-samples-" + commit + "/";
        String mismatch = null;

        Counting counting = new Counting(archive, bytesRead);
        try (ZipInputStream zip = new ZipInputStream(counting)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.isDirectory() || !entry.getName().startsWith(prefix)) continue;
                DefaultVisuals.Listed file = wanted.get(entry.getName().substring(prefix.length()));
                if (file == null) continue;

                byte[] bytes = zip.readAllBytes();
                if (file.sha256().equals(DefaultVisuals.sha256(bytes))) {
                    DefaultVisuals.place(folder.resolve(file.path()), bytes);
                } else if (mismatch == null) {
                    mismatch = file.path();
                }
            }
            // The zip reader stops at the last entry; the central directory after it is read too, so
            // the count reaches the archive's length and the connection is read to its end.
            counting.transferTo(OutputStream.nullOutputStream());
        }

        if (mismatch != null) throw DownloadFailure.checksum(mismatch);
        List<DefaultVisuals.Listed> left = missing(folder);
        if (!left.isEmpty()) {
            throw DownloadFailure.archive(
                "the archive holds no " + left.getFirst().path() + " (" + left.size() + " missing)");
        }
    }

    /** The resource pack `convert` made in the folder, or null while it has not finished one. */
    public Path converted(Path folder) {
        Path pack = folder.resolve(PACK);
        return PackOutput.sealed(pack, CONVERTER) ? pack : null;
    }

    /**
     * Writes the resource pack of `_n` and `_s` maps under `assets/minecraft/textures/block/`, once per
     * converter version; a second call finds it finished and writes nothing. The directory holds no
     * `pack.mcmeta`: `PlatformRegistries.directoryPack` supplies the metadata of a pack it serves.
     *
     * A map is drawn at the size of the Java texture it belongs to. A Java texture taller than it is
     * wide is an animation: its maps are drawn only when each of the set's maps holds as many frames
     * stacked the same way (Mojang's lantern and Java's both stack three), and each map is given the
     * Java texture's `.mcmeta`, which Iris reads beside a map to animate it with the colour. A set is
     * passed over when `javaTexture` answers null for its Java texture, or when the frames differ.
     *
     * Iris builds its normal atlas from the sprites that have an `_n`, and its upload of that atlas
     * fails when every one of them is animated, which leaves every block flat. Mojang's sets give a
     * normal map only to animations (water among them), so when the pack's normal maps are all
     * animated it also gives the first still texture it writes maps for a flat `_n`, which Iris draws
     * as it draws a texture with none.
     *
     * Each particle region writes the part of its set's maps under it as `_s` and `_n` maps of the Java
     * particle texture it equals, at that texture's size.
     *
     * @param javaTexture  Java's own colour texture, by its name under `block/`
     * @param javaParticle Java's own particle texture, by its name under `particle/`, or null
     * @return the pack's directory
     */
    public Path convert(Path folder, Function<String, JavaTexture> javaTexture,
        Function<String, BufferedImage> javaParticle) throws IOException {
        PackOutput out = PackOutput.open(folder.resolve(PACK), CONVERTER);
        if (!out.fresh()) return out.root();

        BedrockPack mojangs = BedrockPack.mojangs(DefaultVisuals.resourcePack(folder), List.of());
        boolean animatedNormal = false;
        boolean stillNormal = false;
        String firstStill = null;
        for (Map.Entry<String, String> pair : javaNames.entrySet()) {
            JavaTexture java = javaTexture.apply(pair.getValue());
            if (java == null) continue;
            TextureSet set = TextureSet.tryFrom(mojangs, folder.resolve(pair.getKey() + SET));
            if (set == null) continue;

            TextureSet.Layers layers = set.layers(mojangs);
            if (!java.framesMatch(layers)) continue;
            List<TextureSet.Sidecar> sidecars = TextureSet.shaderSidecars(
                new TextureSet.Layers(java.colour(), layers.normal(), layers.heightmap(), layers.combined()), false);
            for (TextureSet.Sidecar sidecar : sidecars) {
                Path target = write(out, pair.getValue(), sidecar);
                if (java.animated()) {
                    Files.write(target.resolveSibling(target.getFileName() + ".mcmeta"), java.animation());
                }
            }
            boolean normal = sidecars.stream().anyMatch(sidecar -> sidecar.suffix().equals(TextureSet.NORMAL));
            animatedNormal |= normal && java.animated();
            stillNormal |= normal && !java.animated();
            if (firstStill == null && !java.animated() && !sidecars.isEmpty()) firstStill = pair.getValue();
        }
        if (animatedNormal && !stillNormal && firstStill != null) {
            BufferedImage colour = javaTexture.apply(firstStill).colour();
            write(out, firstStill, TextureSet.shaderSidecars(
                new TextureSet.Layers(colour, FLAT_NORMAL, null, null), false).getFirst());
        }
        for (ParticleRegion region : particles) {
            BufferedImage java = javaParticle.apply(region.javaName());
            if (java == null) continue;
            TextureSet set = TextureSet.tryFrom(mojangs, folder.resolve(region.set() + SET));
            if (set == null) continue;

            TextureSet.Layers part = set.layers(mojangs).crop(region.x(), region.y(), region.width(), region.height());
            for (TextureSet.Sidecar sidecar : TextureSet.shaderSidecars(
                new TextureSet.Layers(java, part.normal(), part.heightmap(), part.combined()), false)) {
                Path target = out.assetFile("minecraft",
                    "textures/particle/" + region.javaName() + sidecar.suffix() + ".png");
                Files.createDirectories(target.getParent());
                ImageIO.write(sidecar.image(), "png", target.toFile());
            }
        }
        out.seal();
        return out.root();
    }

    private static Path write(PackOutput out, String javaName, TextureSet.Sidecar sidecar) throws IOException {
        Path target = out.assetFile("minecraft", "textures/block/" + javaName + sidecar.suffix() + ".png");
        Files.createDirectories(target.getParent());
        ImageIO.write(sidecar.image(), "png", target.toFile());
        return target;
    }

    /**
     * One of Java's block textures: its colour and, for an animation, its `.mcmeta`.
     *
     * @param animation the bytes of the texture's `.mcmeta`, null for a texture with none; copied beside
     *     its maps only while the colour stacks more than one frame
     */
    public record JavaTexture(BufferedImage colour, byte[] animation) {
        /**
         * Whether every map of `layers` stacks as many frames as the colour, a map of one texel
         * standing for every frame. The colour's frames are as tall as it is wide.
         */
        boolean animated() {
            return animation != null && colour.getHeight() > colour.getWidth();
        }

        boolean framesMatch(TextureSet.Layers layers) {
            int frames = colour.getHeight() / colour.getWidth();
            if (frames * colour.getWidth() != colour.getHeight()) return false;
            return Stream.of(layers.normal(), layers.heightmap(), layers.combined())
                .filter(Objects::nonNull)
                .allMatch(map -> map.getWidth() * map.getHeight() == 1
                    || map.getHeight() == frames * map.getWidth());
        }
    }

    /** Counts what is read from the archive itself, before the zip reader inflates it. */
    private static final class Counting extends FilterInputStream {
        private final LongConsumer bytesRead;
        private long total;

        Counting(InputStream in, LongConsumer bytesRead) {
            super(in);
            this.bytesRead = bytesRead;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) heard(1);
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            if (count > 0) heard(count);
            return count;
        }

        @Override
        public long skip(long count) throws IOException {
            long skipped = super.skip(count);
            if (skipped > 0) heard(skipped);
            return skipped;
        }

        private void heard(long count) {
            total += count;
            bytesRead.accept(total);
        }
    }
}
