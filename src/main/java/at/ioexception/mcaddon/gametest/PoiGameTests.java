package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.server.ServerSession;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

import java.util.function.Consumer;

/**
 * A script reads, claims, frees and adds the block points of interest Java keeps.
 *
 * The places stand a hundred blocks over the test, so no villager, dweller or village of another
 * test reaches them and none of theirs is in reach of the queries.
 */
public final class PoiGameTests {
    private static final BlockPos BELL = new BlockPos(1, 100, 1);
    private static final BlockPos LECTERN = BELL.south(2);
    private static final BlockPos COMPOSTER = BELL.east(5);

    /** Long enough for a script event to have been delivered. */
    private static final int DELIVERED = 3;

    /**
     * The script answers a bell, a lectern and a composter through every query, and the lectern's
     * one ticket it takes and frees is the ticket Java's own claimers see.
     */
    @GameTest(maxTicks = 60)
    public void aScriptReadsTakesAndFreesThePlacesJavaKeeps(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }
        helper.setBlock(BELL.below(), Blocks.STONE);
        helper.setBlock(BELL, Blocks.BELL);
        helper.setBlock(LECTERN, Blocks.LECTERN);
        helper.setBlock(COMPOSTER, Blocks.COMPOSTER);
        BlockPos bell = helper.absolutePos(BELL);
        BlockPos lectern = helper.absolutePos(LECTERN);
        PoiManager places = helper.getLevel().getPoiManager();

        probe(helper, "tp:poi_read", bell, player -> {
            expect(helper, player, "at_minecraft:meeting_32_6");
            expect(helper, player, "tags_true_false");
            expect(helper, player, "same_true_false");
            expect(helper, player, "nothing_true");
            expect(helper, player, "exists_true_false");
            expect(helper, player, "range2_librarian+meeting");
            expect(helper, player, "range4_librarian+meeting");
            expect(helper, player, "jobs_farmer+librarian");
            expect(helper, player, "square1_farmer");
            expect(helper, player, "sorted_meeting0+librarian4+farmer25");
            expect(helper, player, "took_0_0_2");
            expect(helper, player, "again_true");
            expect(helper, player, "full_librarian");
            expect(helper, player, "vacant_farmer+meeting");
            expect(helper, player, "tickets_0");
            helper.assertTrue(places.getInRange(type -> type.is(PoiTypes.LIBRARIAN), lectern, 0,
                PoiManager.Occupancy.HAS_SPACE).findAny().isEmpty(), "The script's claim left the lectern free");

            probe(helper, "tp:poi_free", lectern, freer -> {
                expect(helper, freer, "released_true_false_false");
                helper.assertTrue(places.getInRange(type -> type.is(PoiTypes.LIBRARIAN), lectern, 0,
                    PoiManager.Occupancy.HAS_SPACE).findAny().isPresent(), "The script's release kept the lectern");
                helper.succeed();
            });
        });
    }

    /**
     * A place added for the moment stands until its chunk unloads, and then the block is again what
     * its own state makes it: nothing for air, a librarian's job site for a lectern.
     */
    @GameTest(maxTicks = 40)
    public void aTemporaryPlaceLastsUntilItsChunkUnloads(GameTestHelper helper) {
        if (ServerSession.of(helper.getLevel().getServer()).scripts() == null) {
            helper.succeed();
            return;
        }
        helper.setBlock(BELL.below(), Blocks.STONE);
        helper.setBlock(BELL, Blocks.BELL);
        helper.setBlock(LECTERN, Blocks.LECTERN);
        BlockPos beside = helper.absolutePos(BELL.east());
        BlockPos lectern = helper.absolutePos(LECTERN);
        PoiManager places = helper.getLevel().getPoiManager();

        probe(helper, "tp:poi_add", helper.absolutePos(BELL), player -> {
            expect(helper, player, "added_minecraft:lodestone_minecraft:meeting");
            helper.assertTrue(places.getType(beside).filter(type -> type.is(PoiTypes.LODESTONE)).isPresent(),
                "Java holds no lodestone beside the bell");

            var pois = ServerSession.of(helper.getLevel().getServer()).scripts().bridge().pois;
            pois.forgetChunk(helper.getLevel(), ChunkPos.containing(beside));
            if (!ChunkPos.containing(beside).equals(ChunkPos.containing(lectern))) {
                pois.forgetChunk(helper.getLevel(), ChunkPos.containing(lectern));
            }
            helper.assertTrue(places.getType(beside).isEmpty(), "The lodestone outlived its chunk");
            helper.assertTrue(places.getType(lectern).filter(type -> type.is(PoiTypes.LIBRARIAN)).isPresent(),
                "The lectern is not a librarian's job site again");
            helper.succeed();
        });
    }

    private static void expect(GameTestHelper helper, ServerPlayer player, String answer) {
        helper.assertTrue(Platform.tagsOf(player).contains("tp:poi_" + answer),
            "The script did not answer tp:poi_" + answer + ", only " + Platform.tagsOf(player));
    }

    private static void probe(GameTestHelper helper, String id, BlockPos at, Consumer<ServerPlayer> check) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        PlatformMobs.placeAt(player, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 0f, 0f);
        try {
            BedrockLines.run(helper, PlatformCommands.commandSourceOf(player, helper.getLevel()),
                "scriptevent " + id + " " + at.getX() + " " + at.getY() + " " + at.getZ());
        } catch (RuntimeException failed) {
            helper.getLevel().getServer().getPlayerList().remove(player);
            throw failed;
        }
        helper.runAfterDelay(DELIVERED, () -> {
            helper.getLevel().getServer().getPlayerList().remove(player);
            check.accept(player);
        });
    }
}
