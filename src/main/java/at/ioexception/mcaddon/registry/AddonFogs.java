package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.MojangCopy;
import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.convert.Names;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fogs a pack describes, by the identifier a `/fog` names.
 *
 * Nothing is registered with the game: Java has no fog registry, and a fog only ever reaches a
 * client as the numbers the server resolved for it. This is the lookup the server does that with.
 *
 * A client biome named without a namespace is one of the game's own. One of those whose entry names
 * the fog Mojang's own names for it, from a fog file copied unchanged from Mojang's, keeps Java's fog.
 */
public final class AddonFogs {
    private static final Map<String, FogDefinition> DEFINITIONS = new LinkedHashMap<>();

    private static final Map<String, FogDefinition> BY_BIOME = new LinkedHashMap<>();

    private AddonFogs() {
    }

    public static void register(List<ConvertedPack> packs) {
        DEFINITIONS.clear();
        BY_BIOME.clear();

        Set<String> copied = new HashSet<>();
        for (ConvertedPack pack : packs) {
            pack.pack().gaps().during(() -> {
                Set<String> packCopies = FogDefinition.copiedFromMojang(pack.pack());
                FogDefinition.readAll(pack.pack()).forEach((fogId, fog) -> {
                    if (DEFINITIONS.putIfAbsent(fogId, fog) == null && packCopies.contains(fogId)) copied.add(fogId);
                });
            });
        }
        for (ConvertedPack pack : packs) {
            pack.pack().gaps().during(() -> ClientBiomeDefinition.fogNames(pack.pack()).forEach((biome, fogId) -> {
                FogDefinition fog = DEFINITIONS.get(fogId);
                if (fog == null) return;

                Names.Identifier id = Names.split(biome, "minecraft");
                if (id.namespace().equals("minecraft") && copied.contains(fogId)
                    && MojangCopy.BIOME_FOG.leftToJava(id.path(), fogId)) return;
                BY_BIOME.putIfAbsent(id.namespace() + ":" + id.path(), fog);
            }));
        }
        if (!DEFINITIONS.isEmpty()) {
            McAddon.LOGGER.debug("Read {} fog settings from add-ons.", DEFINITIONS.size());
        }
    }

    /** Null when no pack describes a fog under that identifier. */
    public static FogDefinition definitionOf(String identifier) {
        return DEFINITIONS.get(identifier);
    }

    /** Null when the biome, named as Java registers it, paints no fog file. */
    public static FogDefinition forBiome(String registeredName) {
        return BY_BIOME.get(registeredName);
    }

    public static Map<String, FogDefinition> all() {
        return DEFINITIONS;
    }
}
