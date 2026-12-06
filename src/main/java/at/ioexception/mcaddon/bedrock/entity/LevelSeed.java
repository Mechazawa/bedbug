package at.ioexception.mcaddon.bedrock.entity;

import at.ioexception.mcaddon.network.Channels;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;

/**
 * A number fixed to one world, which `query.get_level_seed_based_fraction` answers from.
 *
 * It is the scrambled form of the world's seed the game places biomes by, so a client never learns
 * the seed itself. From 26.4 the game no longer sends a client that form, so the server tells each
 * player as they join.
 */
public final class LevelSeed {
    public static final String KIND = "level_seed";

    private static volatile long told;

    private LevelSeed() {
    }

    public static void joined(ServerPlayer player) {
        Channels.sendInstruction(player, KIND, Long.toString(of(player.level())));
    }

    public static void accept(String body) {
        told = Long.parseLong(body);
    }

    /** Between nothing and one, the same every time this world is opened. */
    public static double fraction(Level level) {
        return (of(level) >>> 11) / (double) (1L << 53);
    }

    private static long of(Level level) {
        return level instanceof ServerLevel server ? BiomeManager.obfuscateSeed(server.getSeed()) : told;
    }
}
