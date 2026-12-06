package at.ioexception.mcaddon.registry;

import at.ioexception.mcaddon.bedrock.behaviour.SurfaceBuilder;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
//? if >=26.3 {
/*import net.minecraft.world.level.levelgen.material.rule.MaterialRule;

import static net.minecraft.world.level.levelgen.material.MaterialRules.sequence;
*///?} else {
import net.minecraft.world.level.levelgen.SurfaceRules.RuleSource;

import static net.minecraft.world.level.levelgen.SurfaceRules.sequence;
//?}

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The surface rules of the pack biomes a running server holds, laid ahead of each dimension's own.
 *
 * A biome's rule asks for that biome by its holder, so it is built against the biome registry of the
 * server that generates with it. One server generates at a time in a process, which is the one the
 * rules are built for; an add-on outside its active set has no biome there and adds no rule.
 */
public final class PackSurfaces {
    private static final Map<ResourceKey<Biome>, SurfaceBuilder> DECLARED = new HashMap<>();

    private static volatile PackSurfaces running;

    private final MinecraftServer server;
    private final HolderGetter<Biome> biomes;
    private final Map<Object, Object> laid = new IdentityHashMap<>();

    private PackSurfaces(MinecraftServer server, HolderGetter<Biome> biomes) {
        this.server = server;
        this.biomes = biomes;
    }

    static void declare(ResourceKey<Biome> biome, SurfaceBuilder builder) {
        if (builder != null) DECLARED.put(biome, builder);
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            if (!DECLARED.isEmpty()) {
                running = new PackSurfaces(server, server.registryAccess().lookupOrThrow(Registries.BIOME));
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PackSurfaces current = running;
            if (current != null && current.server == server) running = null;
        });
    }

    /** A dimension's surface rule with the running server's pack biomes laid ahead of it. */
    //? if >=26.3 {
    /*public static MaterialRule around(MaterialRule original, int seaLevel, BlockState defaultBlock) {
    *///?} else {
    public static RuleSource around(RuleSource original, int seaLevel, BlockState defaultBlock) {
    //?}
        PackSurfaces current = running;
        if (current == null) return original;

        synchronized (current.laid) {
            //? if >=26.3 {
            /*return (MaterialRule) current.laid.computeIfAbsent(original, ignored -> {
                List<MaterialRule> rules = new ArrayList<>();
            *///?} else {
            return (RuleSource) current.laid.computeIfAbsent(original, ignored -> {
                List<RuleSource> rules = new ArrayList<>();
            //?}
                DECLARED.forEach((biome, builder) -> {
                    if (current.biomes.get(biome).isEmpty()) return;
                    var rule = builder.rule(current.biomes, biome, seaLevel, defaultBlock);
                    if (rule != null) rules.add(rule);
                });
                if (rules.isEmpty()) return original;
                rules.add(original);
                //? if >=26.3 {
                /*return sequence(rules);
                *///?} else {
                return sequence(rules.toArray(RuleSource[]::new));
                //?}
            });
        }
    }
}
