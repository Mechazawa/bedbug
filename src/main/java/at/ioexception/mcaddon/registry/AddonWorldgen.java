package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.behaviour.BiomeDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.FeatureDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.FeatureRuleDefinition;
import at.ioexception.mcaddon.bedrock.behaviour.PackBiomes;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.convert.Names;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformWorldgen;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectionContext;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.biome.v1.ModificationPhase;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import java.nio.file.Files;
import java.util.List;
import java.util.function.Predicate;

/**
 * Where the worldgen a behaviour pack writes ends up once the pack is converted.
 *
 * The entries themselves are files in the converted data pack. What no file can say is which biomes
 * a feature rule reaches, because a Java biome lists the features it carries and nothing a data pack
 * writes adds one from the other side. Fabric's biome modification API answers exactly that: a
 * predicate over every biome the game builds, and a callback that writes into the one it matched. A
 * rule's Bedrock biome filter becomes that predicate, which is the same shape a spawn rule already
 * takes here.
 *
 * A biome a pack adds generates only where its `minecraft:replace_biomes` takes a share of the
 * vanilla biomes it names, through `BiomeReplacements`, in the overworld and the nether alike.
 * Bedrock offers a pack's biome no other way into a world and no way into the end.
 */
public final class AddonWorldgen {
    private AddonWorldgen() {
    }

    /**
     * Reads the worldgen of every add-on again, to report it and to place what it declares.
     *
     * The converted packs are what is walked rather than the Bedrock packs, because the namespace a
     * pack's own content was written under is decided by the conversion, and a registry key that
     * named a different one would point at no file.
     */
    public static void register(List<ConvertedPack> packs) {
        int biomes = 0;
        int rules = 0;

        // Every pack's biomes are named before any rule is read, because a rule may select on a tag
        // only a biome of another pack carries.
        if (PlatformWorldgen.convertsWorldgen()) packs.forEach(AddonWorldgen::declareBiomes);

        for (ConvertedPack converted : packs) {
            for (BedrockPack pack : converted.behaviours()) {
                List<BiomeDefinition> declared = BiomeDefinition.readAll(pack);
                List<FeatureDefinition> features = FeatureDefinition.readAll(pack);
                List<FeatureRuleDefinition> attached = FeatureRuleDefinition.readAll(pack);

                if (!PlatformWorldgen.convertsWorldgen()) {
                    pack.gaps().during(() -> {
                        tooNew("biomes", declared.size());
                        tooNew("features", features.size());
                        tooNew("feature_rules", attached.size());
                    });
                    continue;
                }

                pack.gaps().during(() -> {
                    declared.forEach(BiomeDefinition::report);
                    features.forEach(FeatureDefinition::report);
                });
                declared.forEach(biome -> {
                    Names.Identifier id = Names.split(biome.identifier(), converted.namespace());
                    ResourceKey<Biome> key =
                        ResourceKey.create(Registries.BIOME, Platform.id(id.namespace(), id.path()));
                    BiomeReplacements.declare(key, biome.replacements());
                    PackSurfaces.declare(key, biome.surface());
                });
                attached.forEach(rule -> attach(rule, converted));
                biomes += declared.size();
                rules += attached.size();
            }
        }

        if (biomes > 0 || rules > 0) {
            McAddon.LOGGER.debug("Added {} biomes and {} feature rules from add-ons.", biomes, rules);
        }
    }

    private static void declareBiomes(ConvertedPack converted) {
        for (BedrockPack pack : converted.behaviours()) {
            for (BiomeDefinition biome : BiomeDefinition.readAll(pack)) {
                Names.Identifier id = Names.split(biome.identifier(), converted.namespace());
                PackBiomes.declare(id.namespace() + ":" + id.path(), biome.tags());
            }
        }
    }

    /**
     * Names a directory this version will not read, with the version that would.
     *
     * 1.20.1 marks every worldgen entry from a pack of its own as experimental and then asks the
     * player whether to open the world at all, every time. A pack shipping worldgen is a pack too
     * new for that version, and saying so is better than a question the player cannot settle.
     */
    private static void tooNew(String directory, int count) {
        for (int index = 0; index < count; index++) {
            GapReport.current().unsupported("behaviour pack " + directory + " (needs 1.21 or newer)");
        }
    }

    /**
     * Hangs one rule's placed feature on every biome its filter accepts.
     *
     * The filter is Bedrock's own, answered against each biome's Java id, and the pass the rule
     * names decides which of Java's eleven decoration steps the feature runs in. A rule the
     * conversion wrote no placed feature for, because what it places did not convert, is left off:
     * a biome naming a placed feature the registries lack stops the world loading.
     */
    private static void attach(FeatureRuleDefinition rule, ConvertedPack converted) {
        String namespace = converted.namespace();
        Names.Identifier id = Names.split(rule.identifier(), namespace);
        if (!Files.isRegularFile(converted.root().resolve("data").resolve(id.namespace())
            .resolve("worldgen/placed_feature").resolve(id.path() + ".json"))) {
            return;
        }
        ResourceKey<PlacedFeature> feature = ResourceKey.create(Registries.PLACED_FEATURE,
            Platform.id(id.namespace(), id.path()));
        GenerationStep.Decoration step = step(rule.decorationStep());

        BiomeModifications.create(McAddon.id("feature_" + id.namespace() + "_" + id.path()))
            .add(ModificationPhase.ADDITIONS, selector(rule, namespace),
                context -> context.getGenerationSettings().addFeature(step, feature));
    }

    private static GenerationStep.Decoration step(String named) {
        for (GenerationStep.Decoration step : GenerationStep.Decoration.values()) {
            if (step.name().equals(named)) return step;
        }
        return GenerationStep.Decoration.VEGETAL_DECORATION;
    }

    /**
     * The biomes one rule reaches: one of Java's when it lies in the world the filter names and its
     * id matches, and a pack's own when the tags its pack gave it do. None while the rule's add-on is
     * not active, because Fabric asks again for every server and a world without the add-on has no
     * placed feature to add.
     */
    private static Predicate<BiomeSelectionContext> selector(FeatureRuleDefinition rule, String namespace) {
        Predicate<BiomeSelectionContext> world = switch (rule.world()) {
            case "nether" -> BiomeSelectors.foundInTheNether();
            case "end" -> BiomeSelectors.foundInTheEnd();
            default -> BiomeSelectors.foundInOverworld();
        };
        return context -> ActiveAddons.isActive(namespace)
            && rule.biomes().allows(Platform.idOf(context.getBiomeKey()).toString(), () -> world.test(context));
    }
}
