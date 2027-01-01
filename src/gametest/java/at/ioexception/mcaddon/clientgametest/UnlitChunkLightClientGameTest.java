package at.ioexception.mcaddon.clientgametest;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;

/**
 * A roof built in a chunk the client holds but has not switched the light of on yet is lit on the
 * client as on the server. The client switches a chunk's light on from a queue it works through over
 * several ticks, and the server sends light only for the chunks at the edge of what a player tracks,
 * so a roof set in between leaves the section under it at sky light 0 unless the client checks it again
 * (`UnlitBlockChecks`). The test holds the client's light queue (`LightQueue.held`) across the teleport
 * and the build, which makes that order certain, then lets it go and reads the client's sky light
 * against the server's round the roof. The roof reaches to the chunk's east edge, and the reads go on
 * into the chunk beside it, whose open sky lights the edge of the roofed chunk only when that chunk's
 * light is spread again after its neighbour's light is on.
 *
 * A glowstone sits high over the roof, alone in its section, so the held queue leaves the client's
 * light engine with no light for that section. The chunks are then marked lit while the queue is
 * still held, as a light update the server sends on its own does. The client has to leave their light
 * sources alone until the queue is let go, and light round the glowstone afterwards.
 */
public final class UnlitChunkLightClientGameTest implements FabricClientGameTest {
    private static final int CENTRE = 4008;
    private static final int ROOF = 196;
    private static final int LAMP = ROOF + 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            world.getServer().runCommand("gamemode spectator @a");
            world.getServer().runCommand("forceload add " + CENTRE + " " + CENTRE);
            context.waitTicks(20);
            world.getServer().runCommand("setblock " + CENTRE + " " + LAMP + " " + CENTRE + " glowstone");
            LightQueue.held = true;
            try {
                world.getServer().runCommand("tp @a " + CENTRE + " " + (ROOF + 4) + " " + CENTRE);
                int chunk = SectionPos.blockToSectionCoord(CENTRE);
                // The server sends light only for a chunk beside one the player is still waiting for, so the
                // roof waits until the chunks round it have all arrived.
                Worlds.waitForClient(context, client -> IntStream.rangeClosed(-1, 1).allMatch(dx -> IntStream
                    .rangeClosed(-1, 1).allMatch(dz -> client.level.getChunkSource().hasChunk(chunk + dx, chunk + dz))),
                    600, () -> "The client never received the chunks round " + CENTRE);
                Assert.that(!context.computeOnClient(client -> client.level.getChunkSource().getLightEngine()
                    .lightOnInColumn(SectionPos.getZeroNode(chunk, chunk))),
                    () -> "The chunk's light was on before the queue was let go");
                world.getServer().runCommand("fill " + (CENTRE - 6) + " " + ROOF + " " + (CENTRE - 6) + " "
                    + (CENTRE + 7) + " " + ROOF + " " + (CENTRE + 5) + " stone");
                BlockPos roof = new BlockPos(CENTRE, ROOF, CENTRE);
                Worlds.waitForClient(context, client -> client.level.getBlockState(roof).is(Blocks.STONE), 200,
                    () -> "The client never received the roof");
                context.runOnClient(client -> IntStream.rangeClosed(-1, 1).forEach(dx -> IntStream.rangeClosed(-1, 1)
                    .forEach(dz -> client.level.getChunkSource().getLightEngine()
                        .setLightEnabled(new ChunkPos(chunk + dx, chunk + dz), true))));
                context.waitTicks(5);
            } finally {
                LightQueue.held = false;
            }
            context.waitTicks(40);
            List<String> wrong = new ArrayList<>();
            for (int y : new int[] {ROOF - 2, ROOF - 1, ROOF + 2}) {
                for (int offset = -7; offset <= 12; offset++) {
                    BlockPos pos = new BlockPos(CENTRE + offset, y, CENTRE + offset / 3);
                    int client = context.computeOnClient(minecraft -> minecraft.level
                        .getBrightness(LightLayer.SKY, pos));
                    int server = world.getServer().computeOnServer(minecraft -> minecraft.overworld()
                        .getBrightness(LightLayer.SKY, pos));
                    if (client != server) wrong.add(pos.toShortString() + " client " + client + " server " + server);
                }
            }
            BlockPos beside = new BlockPos(CENTRE + 1, LAMP, CENTRE);
            int lamplight = context.computeOnClient(minecraft -> minecraft.level
                .getBrightness(LightLayer.BLOCK, beside));
            Assert.that(lamplight == 14, () -> "The client's block light beside the glowstone is " + lamplight);
            Assert.that(wrong.isEmpty(), () -> "The client's sky light round a roof built before the chunk's light "
                + "was on is not the server's: " + wrong);
        }
    }
}
