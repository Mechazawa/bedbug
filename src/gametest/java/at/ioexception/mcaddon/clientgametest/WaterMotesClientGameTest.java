package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.water.MoteDrift;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * With the eye under water Bedbug Vibrant draws the motes Bedrock's weather pass draws there: small
 * blue specks suspended in the water ahead of the camera, drifting once a game tick at Bedrock's
 * measured mean of about 0.1 blocks a second, and standing still while the game is paused.
 *
 * A spectator floats in the middle of a pool of the test pack's water walled in black concrete, at
 * noon, with the pack's clock held, and looks level at the far wall. The middle of the frame is read
 * twice, a second of game ticks apart: the motes have drifted about a tenth of a block between the
 * two, and nothing else in that view moves, so the pixels that changed are the motes'. The same view
 * from the air over the pool, toward a black wall above the water, changes nowhere. Then the layers
 * are followed for ten seconds of game ticks, and for five seconds with the game paused.
 */
public final class WaterMotesClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final int PATIENCE = 100;
    /** The rows read either side of the middle of the frame, as a share of its height. */
    private static final float BAND = 0.15f;
    /** The time the pack's clock is held at. */
    private static final float SECONDS = 10;
    /** The game ticks between the two frames read. */
    private static final int APART = 20;
    /** The game ticks the layers are followed for, and the least and most their mean drift there may be. */
    private static final int FOLLOWED = 200;
    private static final double LEAST_DRIFT = 0.5;
    private static final double MOST_DRIFT = 1.5;
    /** How far a pixel's blue has to move between the two, as a share of the larger. */
    private static final float MOVED = 0.1f;
    /** The fewest moved pixels the view under water has to hold. */
    private static final int UNDER_WATER = 20;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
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
            Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
                () -> "the pushed tp:clear never reached the client.");

            // The layers drift for as long as the process runs, so where they stand depends on the classes
            // before this one, and how many motes cross a pixel of the view depends on where they stand.
            context.runOnClient(client -> VibrantPack.restartMotes());
            int under = movedLookingEast(context, world, FLOOR - 7, 59);
            int above = movedLookingEast(context, world, FLOOR + 8, 61);

            double drifted = followed(context, FOLLOWED);
            context.runOnClient(client -> client.pauseGame(false));
            context.waitFor(client -> client.isPaused());
            double driftedPaused = followed(context, FOLLOWED / 2);
            context.runOnClient(client -> Platform.setScreen(null));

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
                + "frame changed over a second, though motes are drawn only under water.");
            Assert.that(drifted >= LEAST_DRIFT && drifted <= MOST_DRIFT, () -> "the motes' layers drifted "
                + drifted + " blocks on average over " + FOLLOWED + " game ticks, where Bedrock's drift about one.");
            Assert.that(driftedPaused == 0, () -> "the motes' layers drifted " + driftedPaused
                + " blocks on average while the game was paused.");
        }
    }

    /**
     * The pixels in the middle of the frame whose blue moves by {@link #MOVED} over {@link #APART} game
     * ticks, seen from feet at `feet`, looking east at a wall at `wall`.
     */
    private static int movedLookingEast(ClientGameTestContext context, TestSingleplayerContext world, int feet,
        int wall) {
        world.getServer().runCommand("tp @a 45.5 " + feet + " 0.5");
        context.waitFor(client -> client.player.getY() == feet);
        Worlds.waitForChunks(world);
        double eye = context.computeOnClient(client -> client.player.getEyeY());
        Stage.lookAt(context, new Vec3(wall, eye, 0.5));
        VibrantShaders.pinnedSeconds = SECONDS;
        // The water fog clears over the first seconds under water.
        context.waitTicks(FOLLOWED);
        UngradedFrame.Frame first = UngradedFrame.next(context);
        context.waitTicks(APART);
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

    private static double[][] places(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            double[][] places = new double[MoteDrift.LAYERS][];
            for (int layer = 0; layer < MoteDrift.LAYERS; layer++) places[layer] = VibrantPack.motePlace(layer);
            return places;
        });
    }

    /** How far the layers moved on average over `ticks` client ticks, read a tick at a time. */
    private static double followed(ClientGameTestContext context, int ticks) {
        double total = 0;
        double[][] last = places(context);
        for (int tick = 0; tick < ticks; tick++) {
            context.waitTick();
            double[][] now = places(context);
            total += meanDrift(last, now);
            last = now;
        }
        return total;
    }

    /** How far the layers moved between `from` and `to` on average, each across the shortest way round. */
    private static double meanDrift(double[][] from, double[][] to) {
        double total = 0;
        for (int layer = 0; layer < MoteDrift.LAYERS; layer++) {
            double squared = 0;
            for (int axis = 0; axis < 3; axis++) {
                double step = to[layer][axis] - from[layer][axis];
                step -= MoteDrift.PERIOD * Math.rint(step / MoteDrift.PERIOD);
                squared += step * step;
            }
            total += Math.sqrt(squared);
        }
        return total / MoteDrift.LAYERS;
    }
}
