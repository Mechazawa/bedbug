package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * One Bedrock pack after conversion: a directory the game can read as a resource pack, plus the
 * lookups the rest of the mod needs.
 *
 * @param behaviours     the behaviour packs that came out of the same file as this one
 * @param namespace      the namespace the pack's own assets were written under
 * @param texturePaths   Bedrock texture path, extension dropped, to the Java resource id
 * @param emissiveLayers those of them that a physically based texture set said have glowing pixels
 * @param textureKeys    `item_texture.json` and `terrain_texture.json` keys to Java resource ids
 * @param soundEvents    every sound event the pack defines, as `namespace:path`
 * @param spawnEggs      how each entity's egg looks, by the entity's identifier
 */
public record ConvertedPack(BedrockPack pack, List<BedrockPack> behaviours, Path root,
    String namespace, Map<String, String> texturePaths, Map<String, String> emissiveLayers,
    Map<String, String> textureKeys, List<String> soundEvents,
    Map<String, SpawnEggAppearance> spawnEggs) {

    /**
     * Bedrock's own resource pack, read from a folder as it is, under these packs
     * (`BedrockPack.mojangs`). Nothing of it is converted.
     */
    public static ConvertedPack mojangs(Path root, List<ConvertedPack> above) {
        return new ConvertedPack(BedrockPack.mojangs(root, above.stream().map(ConvertedPack::pack).toList()),
            List.of(), root, "minecraft", Map.of(), Map.of(), Map.of(), List.of(), Map.of());
    }

    public String displayName() {
        return pack.displayName();
    }

    /** The resource pack first, then each behaviour pack, every pack once. */
    public List<BedrockPack> packs() {
        return java.util.stream.Stream.concat(java.util.stream.Stream.of(pack), behaviours.stream())
            .distinct()
            .toList();
    }

    /** What every pack of this add-on asked for and did not get. */
    public GapReport gaps() {
        return GapReport.sum(packs().stream().map(BedrockPack::gaps).toList());
    }

    /**
     * Whether the conversion wrote a dimension. A world that opened with it keeps the dimension in
     * its own data, and may not open again without it.
     */
    public boolean addsDimension() {
        try (java.util.stream.Stream<Path> namespaces = Files.list(root.resolve("data"))) {
            String dimensions = DataFolder.DIMENSION.folder();
            return namespaces.anyMatch(namespace -> Files.isDirectory(namespace.resolve(dimensions)));
        } catch (java.io.IOException none) {
            return false;
        }
    }

    /** The image the conversion wrote for a Bedrock texture path, or null where it wrote none. */
    public Path textureFile(String bedrockPath) {
        String mapped = texturePaths.get(bedrockPath);
        return mapped == null ? null : written(mapped);
    }

    /**
     * The image of a Bedrock texture as the pack painted it, or null where the conversion wrote none.
     *
     * {@link AlphaMask} raises a faint texel to opaque in the texture itself, and the alpha it
     * started with is kept in the tint weights form, which is written for every texture holding one.
     */
    public Path paintedFile(String bedrockPath) {
        String mapped = texturePaths.get(bedrockPath);
        if (mapped == null) return null;

        Path weights = written(mapped + TintWeights.SUFFIX);
        return weights != null ? weights : written(mapped);
    }

    /**
     * The resource id of the form of a texture Bedrock's plain alpha test draws, or null where the
     * conversion wrote none because the test would drop nothing Java keeps.
     */
    public String alphaTested(String bedrockPath) {
        String mapped = texturePaths.get(bedrockPath);
        String tested = mapped == null ? null : mapped + AlphaTested.SUFFIX;
        return tested != null && written(tested) != null ? tested : null;
    }

    /**
     * The resource id of the form of a texture a colour mask weighs its tint by, or null where the
     * conversion wrote none because every texel is clear or opaque.
     */
    public String tintWeights(String bedrockPath) {
        String mapped = texturePaths.get(bedrockPath);
        String weights = mapped == null ? null : mapped + TintWeights.SUFFIX;
        return weights != null && written(weights) != null ? weights : null;
    }

    /**
     * The resource id of a map the conversion wrote beside a texture, by the suffix
     * {@link TextureSet} gives it, or null where it wrote none.
     */
    public String beside(String bedrockPath, String suffix) {
        String mapped = texturePaths.get(bedrockPath);
        String map = mapped == null ? null : mapped + suffix;
        return map != null && written(map) != null ? map : null;
    }

    /** The file a texture's resource id names inside this pack, or null where none was written. */
    private Path written(String id) {
        int colon = id.indexOf(':');
        Path file = root.resolve("assets").resolve(id.substring(0, colon)).resolve("textures")
            .resolve(id.substring(colon + 1) + ".png");
        return Files.isRegularFile(file) ? file : null;
    }
}
