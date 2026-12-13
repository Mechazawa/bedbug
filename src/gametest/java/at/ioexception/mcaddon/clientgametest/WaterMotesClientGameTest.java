package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * With the eye under water Bedbug Vibrant draws the motes Bedrock's weather pass draws there: small
 * blue specks suspended in the water round the camera, drifting with the shader pack's clock.
 *
 * A spectator floats in the middle of a pool of the test pack's water walled in black concrete, at
 * noon, and looks level at the far wall. The middle of the frame is read twice, with the pack's clock
 * held at two times a hundred seconds apart: the motes have drifted twenty blocks between the two, and
 * nothing else in that view moves with the clock, so the pixels that changed are the motes'. The same
 * view from the air over the pool, toward a black wall above the water, changes nowhere.
 */
public final class WaterMotesClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final int PATIENCE = 100;
    /** The rows read either side of the middle of the frame, as a share of its height. */
    private static final float BAND = 0.15f;
    /** The two times the pack's clock is held at. */
    private static final float FIRST_SECONDS = 10;
    private static final float SECOND_SECONDS = 110;
    /** How far a pixel's blue has to move between the two, as a share of the larger. */
    private static final float MOVED = 0.1f;
    /** The fewest moved pixels the view under water has to hold. */
    private static final int UNDER_WATER = 20;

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

            int under = movedLookingEast(context, world, FLOOR - 7, 59);
            int above = movedLookingEast(context, world, FLOOR + 8, 61);

            VibrantShaders.pinnedSeconds = Float.NaN;
            world.getServer().runCommand("bedrock fog @a pop clear");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(under >= UNDER_WATER, () -> "looking level through a pool from under water, " + under
                + " pixels of the middle of the frame changed as the motes drifted, where at least "
                + UNDER_WATER + " should.");
            Assert.that(above == 0, () -> "looking level from the air, " + above + " pixels of the middle of the "
                + "frame changed with the pack's clock, though motes are drawn only under water.");
        }
    }

    /**
     * The pixels in the middle of the frame whose blue moves by {@link #MOVED} between the pack's clock
     * at {@link #FIRST_SECONDS} and at {@link #SECOND_SECONDS}, seen from feet at `feet`, looking east
     * at a wall at `wall`.
     */
    private static int movedLookingEast(ClientGameTestContext context, TestSingleplayerContext world, int feet,
        int wall) {
        world.getServer().runCommand("tp @a 45.5 " + feet + " 0.5");
        context.waitFor(client -> client.player.getY() == feet);
        Worlds.waitForChunks(world);
        double eye = context.computeOnClient(client -> client.player.getEyeY());
        Stage.lookAt(context, new Vec3(wall, eye, 0.5));
        VibrantShaders.pinnedSeconds = FIRST_SECONDS;
        context.waitTicks(40);
        UngradedFrame.Frame first = UngradedFrame.next(context);
        VibrantShaders.pinnedSeconds = SECOND_SECONDS;
        context.waitTicks(5);
        UngradedFrame.Frame second = UngradedFrame.next(context);
        int reach = Math.round(first.height() * BAND);
        int moved = 0;
        for (int down = first.height() / 2 - reach; down <= first.height() / 2 + reach; down++) {
            for (int across = 0; across < first.width(); across++) {
                float before = first.sceneAt(across, down)[2];
                float after = second.sceneAt(across, down)[2];
                if (Math.abs(after - before) > MOVED * Math.max(before, after)) moved++;
            }
        }
        return moved;
    }
}
