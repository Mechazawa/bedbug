package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.ClientBiomeDefinition;
import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.convert.BedrockBiomeNames;
import at.ioexception.mcaddon.convert.Names;
import at.ioexception.mcaddon.pack.BedrockPack;

import java.util.HashMap;
import java.util.Map;

/**
 * The fog Mojang's own client biome names for each of the game's biomes, by the biome as Java
 * registers it, and Mojang's `minecraft:fog_default`. It is the biome fog of a biome no add-on gives a
 * fog, and only its volumetric block ({@link PlayerFog#volumetric}) and its water colour
 * ({@link PlayerFog#waterColour}) are read, so Java's own distance fog stays as it is.
 *
 * @param wholeWorld Mojang's `minecraft:fog_default`, or null
 */
public record BiomeFogs(Map<String, FogDefinition> byBiome, FogDefinition wholeWorld) {
    static final BiomeFogs NONE = new BiomeFogs(Map.of(), null);

    static BiomeFogs read(BedrockPack mojangs) {
        Map<String, FogDefinition> fogs = FogDefinition.readAll(mojangs);
        Map<String, FogDefinition> byBiome = new HashMap<>();
        ClientBiomeDefinition.fogNames(mojangs).forEach((biome, fog) -> {
            Names.Identifier id = Names.split(biome, "minecraft");
            if (id.namespace().equals("minecraft") && fogs.containsKey(fog)) {
                byBiome.put("minecraft:" + BedrockBiomeNames.toJava(id.path()), fogs.get(fog));
            }
        });
        return new BiomeFogs(Map.copyOf(byBiome), fogs.get(PlayerFog.WHOLE_WORLD));
    }

    /** Null where Mojang names no fog for the biome. */
    FogDefinition of(String registeredName) {
        return byBiome.get(registeredName);
    }
}
