package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * With the eye under water Bedbug Vibrant draws the motes Bedrock's weather pass draws there: small
 * blue specks suspended in the water round the camera.
 *
 * A spectator floats in the middle of a pool of the test pack's water walled in black concrete, at
 * noon, and looks level at the far wall. The light the water scatters toward the eye is smooth across
 * each row of the middle of the frame, so a pixel much bluer than its row's median belongs to a mote,
 * and a mote near the eye covers many. The same view from the air over the pool, toward a black wall
 * above the water, shows none.
 */
public final class WaterMotesClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final int PATIENCE = 100;
    /** The rows read either side of the middle of the frame, as a share of its height. */
    private static final float BAND = 0.15f;
    /** How much bluer than its row's median a pixel of a speck has to be. */
    private static final float SPECK = 1.3f;
    /** And how much bluer in scene light, so a dark wall's texture holds none. */
    private static final float MARGIN = 0.5f;
    /** The fewest speck pixels the view under water has to hold. */
    private static final int UNDER_WATER = 10;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("fillbiome 28 104 -17 64 124 17 minecraft:plains");
            world.getServer().runCommand("fill 30 " + (FLOOR - 13) + " -15 60 " + FLOOR + " 15 "
                + "minecraft:black_concrete");
            world.getServer().runCommand("fill 31 " + (FLOOR - 12) + " -14 59 " + FLOOR + " 14 minecraft:water");
            world.getServer().runCommand("fill 61 " + (FLOOR + 1) + " -40 61 " + (FLOOR + 20) + " 40 "
                + "minecraft:black_concrete");
            world.getServer().runCommand("bedrock fog @a push tp:clear clear");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
                Platform.hideHud(client, true);
            });
            Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
                () -> "the pushed tp:clear never reached the client.");

            int under = specksLookingEast(context, world, FLOOR - 7, 59);
            int above = specksLookingEast(context, world, FLOOR + 8, 61);

            world.getServer().runCommand("bedrock fog @a pop clear");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(under >= UNDER_WATER, () -> "looking level through a pool from under water, the middle of "
                + "the frame holds " + under + " blue speck pixels, where Bedrock's motes give at least "
                + UNDER_WATER + ".");
            Assert.that(above == 0, () -> "looking level from the air, the middle of the frame holds " + above
                + " blue speck pixels, though motes are drawn only under water.");
        }
    }

    /**
     * The pixels in the middle of the frame at least {@link #SPECK} times as blue as their row's median
     * and {@link #MARGIN} more, seen from feet at `feet`, looking east at a wall at `wall`.
     */
    private static int specksLookingEast(ClientGameTestContext context, TestSingleplayerContext world, int feet,
        int wall) {
        world.getServer().runCommand("tp @a 45.5 " + feet + " 0.5");
        context.waitFor(client -> client.player.getY() == feet);
        Worlds.waitForChunks(world);
        double eye = context.computeOnClient(client -> client.player.getEyeY());
        Stage.lookAt(context, new Vec3(wall, eye, 0.5));
        context.waitTicks(40);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        int reach = Math.round(frame.height() * BAND);
        int specks = 0;
        for (int down = frame.height() / 2 - reach; down <= frame.height() / 2 + reach; down++) {
            float[] row = new float[frame.width()];
            for (int across = 0; across < row.length; across++) row[across] = frame.sceneAt(across, down)[2];
            float[] sorted = row.clone();
            Arrays.sort(sorted);
            float median = sorted[sorted.length / 2];
            for (float blue : row) {
                if (blue > SPECK * median + MARGIN) specks++;
            }
        }
        return specks;
    }
}
