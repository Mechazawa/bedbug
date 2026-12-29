package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.water.MoteDrift;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.VibrantDebug;
import at.ioexception.mcaddon.client.render.VibrantState;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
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
 *
 * Under water, {@link VibrantDebug#MOTES} draws where the motes composite.csh lists for each tile and
 * the walk through every layer meet each pixel's ray, which have to meet the same motes on every pixel:
 * in the view east, with the game paused and the eye three hundredths of a block from a mote, looking
 * back along its drift, and with a mote four tenths of a block off near the bottom of the frame,
 * drifting toward the eye and across the view.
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
    /** The tiles composite.csh lists motes for, MOTE_TILE pixels a side. */
    private static final int MOTE_TILE = 8;
    /** The most of the tiles that may hold more motes than their list in the view east. */
    private static final double OVERFLOWED = 0.02;
    /** The least share of the frame the mote by the eye covers. */
    private static final double NEAR_COVERS = 0.05;
    /** Where a mote stands from the eye, along the view, to the right and up, in the two views by a mote. */
    private static final double[] NEAR_EYE = {0.03, 0, 0};
    private static final double[] NEAR_EDGE = {0.4, 0.02, -0.27};
    /** The middle of the pool, the motes nearest which the two views are taken by. */
    private static final Vec3 POOL = new Vec3(45, FLOOR - 6, 0.5);
    /** The motes' field as motes.glsl lays it out. */
    private static final int MOTE_CELLS_ACROSS = 5;
    private static final int MOTE_CELLS = MOTE_CELLS_ACROSS * MOTE_CELLS_ACROSS * MOTE_CELLS_ACROSS;
    private static final int MOTES_A_LAYER = 92;
    private static final double MOTE_CELL = MoteDrift.PERIOD / MOTE_CELLS_ACROSS;
    private static final double MOTE_MARGIN = (0.05 + 0.5 * 0.05 / 1.7783411) / MOTE_CELL;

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
                PlatformRender.hideHud(client, true);
            });
            Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
                () -> "the pushed tp:clear never reached the client.");

            // The layers drift for as long as the process runs, so where they stand depends on the classes
            // before this one, and how many motes cross a pixel of the view depends on where they stand.
            context.runOnClient(client -> VibrantState.restartMotes());
            int under = movedLookingEast(context, world, FLOOR - 7, 59);
            MoteCheck east = checked(context);
            double[][] heading = headings(context);
            context.runOnClient(client -> client.pauseGame(false));
            context.waitFor(client -> client.isPaused());
            MoteCheck near = checkedFrom(context, heading, NEAR_EYE, false);
            MoteCheck edge = checkedFrom(context, heading, NEAR_EDGE, false);
            MoteCheck side = checkedFrom(context, heading, NEAR_EDGE, true);
            context.runOnClient(client -> PlatformClient.setScreen(null));
            context.waitFor(client -> !client.isPaused());
            int above = movedLookingEast(context, world, FLOOR + 8, 61);

            double drifted = followed(context, FOLLOWED);
            context.runOnClient(client -> client.pauseGame(false));
            context.waitFor(client -> client.isPaused());
            double driftedPaused = followed(context, FOLLOWED / 2);
            context.runOnClient(client -> PlatformClient.setScreen(null));

            VibrantShaders.pinnedSeconds = Float.NaN;
            world.getServer().runCommand("bedrock fog @a pop clear");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            for (MoteCheck check : new MoteCheck[] {east, near, edge, side}) {
                Assert.that(check.disagree() == 0, () -> check.view() + ", " + check.disagree()
                    + " pixels' rays met another mote through the tile's list than through every layer's walk.");
                Assert.that(check.both() > 0, () -> check.view() + ", no pixel met a mote.");
            }
            Assert.that(east.edge() > 0, () -> "looking east under water, no pixel of the frame's outer tiles met a "
                + "mote.");
            Assert.that(east.overflow() < OVERFLOWED * east.tiles(), () -> "looking east under water, "
                + east.overflow() + " of " + east.tiles() + " tiles held more motes than their list.");
            Assert.that(near.both() >= NEAR_COVERS * near.pixels(),
                () -> "with the eye by a mote, only " + near.both() + " pixels met it.");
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

    /** What {@link VibrantDebug#MOTES} drew over a frame, seen from `view`. */
    private record MoteCheck(String view, int pixels, int tiles, int both, int disagree, int edge, int overflow) {
    }

    private static MoteCheck checked(ClientGameTestContext context) {
        return checked(context, "looking east under water");
    }

    private static MoteCheck checked(ClientGameTestContext context, String view) {
        context.runOnClient(client -> VibrantDebug.draw(VibrantDebug.MOTES));
        UngradedFrame.Frame frame;
        try {
            UngradedFrame.next(context);
            frame = UngradedFrame.next(context);
        } finally {
            context.runOnClient(client -> VibrantDebug.draw(VibrantDebug.OFF));
        }
        int both = 0;
        int disagree = 0;
        int edge = 0;
        // The tiles counted from the frame's bottom left, as composite.csh counts them from gl_FragCoord.
        int tilesAcross = Math.ceilDiv(frame.width(), MOTE_TILE);
        int tilesUp = Math.ceilDiv(frame.height(), MOTE_TILE);
        boolean[] overflowed = new boolean[tilesAcross * tilesUp];
        int walkedOnly = 0;
        for (int down = 0; down < frame.height(); down++) {
            for (int across = 0; across < frame.width(); across++) {
                float[] drawn = frame.sceneAt(across, down);
                boolean outer = across < MOTE_TILE || down < MOTE_TILE || across >= frame.width() - MOTE_TILE
                    || down >= frame.height() - MOTE_TILE;
                if (drawn[0] > 0.5f) {
                    both++;
                    if (outer) edge++;
                }
                if (drawn[1] > 0.5f || drawn[2] > 0.6f) disagree++;
                if (drawn[2] > 0.6f) walkedOnly++;
                if (drawn[2] > 0.1f && drawn[2] < 0.6f) {
                    overflowed[(frame.height() - 1 - down) / MOTE_TILE * tilesAcross + across / MOTE_TILE] = true;
                }
            }
        }
        int overflow = 0;
        for (boolean tile : overflowed) {
            if (tile) overflow++;
        }
        int tiles = tilesAcross * tilesUp;
        UngradedFrame.Frame read = frame;
        System.out.println("Mote check " + view + ": " + read.width() + "x" + read.height() + ", " + both
            + " pixels met a mote, " + edge + " of them in the outer tiles, " + disagree + " disagreed (" + walkedOnly
            + " met one through the walk alone), "
            + overflow + " of " + tiles + " tiles overflowed.");
        return new MoteCheck(view, read.width() * read.height(), tiles, both, disagree, edge, overflow);
    }

    /**
     * The check seen from the paused game, the eye put where the mote nearest the middle of the pool
     * stands `offset` from it (along the view, to the right and up), looking back along the way the
     * mote's layer drifts, or across it.
     */
    private static MoteCheck checkedFrom(ClientGameTestContext context, double[][] headings, double[] offset,
        boolean across) {
        double[][] places = places(context);
        double[] mote = null;
        int moteLayer = 0;
        double nearest = Double.MAX_VALUE;
        for (int layer = 0; layer < MoteDrift.LAYERS; layer++) {
            for (int cell = 0; cell < MOTE_CELLS; cell++) {
                double[] at = motePlace(places[layer], layer, cell);
                if (at == null) continue;
                double distance = POOL.distanceToSqr(at[0], at[1], at[2]);
                if (distance < nearest) {
                    nearest = distance;
                    mote = at;
                    moteLayer = layer;
                }
            }
        }
        Vec3 drift = new Vec3(headings[moteLayer][0], headings[moteLayer][1], headings[moteLayer][2]);
        Vec3 forward = across ? drift.cross(new Vec3(0, 1, 0)).normalize() : drift.scale(-1);
        Vec3 right = forward.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 up = right.cross(forward);
        Vec3 eye = new Vec3(mote[0], mote[1], mote[2]).subtract(forward.scale(offset[0]))
            .subtract(right.scale(offset[1])).subtract(up.scale(offset[2]));
        float yaw = (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));
        float pitch = (float) Math.toDegrees(-Math.asin(forward.y));
        context.runOnClient(client -> {
            var player = client.player;
            double feet = eye.y - player.getEyeHeight();
            player.setPos(eye.x, feet, eye.z);
            player.xo = eye.x;
            player.yo = feet;
            player.zo = eye.z;
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.yRotO = yaw;
            player.xRotO = pitch;
        });
        return checked(context, "with a mote " + offset[0] + " blocks ahead of the eye, " + offset[1]
            + " to the right and " + offset[2] + " up, drifting " + (across ? "across the view" : "toward the eye"));
    }

    /** The unit way each layer moves, from two places a tick apart. */
    private static double[][] headings(ClientGameTestContext context) {
        double[][] before = places(context);
        context.waitTick();
        double[][] after = places(context);
        double[][] headings = new double[MoteDrift.LAYERS][3];
        for (int layer = 0; layer < MoteDrift.LAYERS; layer++) {
            double length = 0;
            for (int axis = 0; axis < 3; axis++) {
                double step = after[layer][axis] - before[layer][axis];
                headings[layer][axis] = step - MoteDrift.PERIOD * Math.rint(step / MoteDrift.PERIOD);
                length += headings[layer][axis] * headings[layer][axis];
            }
            for (int axis = 0; axis < 3; axis++) headings[layer][axis] /= Math.sqrt(length);
        }
        return headings;
    }

    /** The world place of the copy nearest the pool of the mote `cell` of `layer` holds, or null. */
    private static double[] motePlace(double[] field, int layer, int cell) {
        if ((cell * 47 + layer * 29) % MOTE_CELLS >= MOTES_A_LAYER) return null;
        int[] hashed = moteHash(cell, layer, 7919);
        int[] at = {cell % MOTE_CELLS_ACROSS, cell / MOTE_CELLS_ACROSS % MOTE_CELLS_ACROSS,
            cell / (MOTE_CELLS_ACROSS * MOTE_CELLS_ACROSS)};
        double[] pool = {POOL.x, POOL.y, POOL.z};
        double[] place = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            double inCell = MOTE_MARGIN + (1 - 2 * MOTE_MARGIN) * (hashed[axis] >>> 8) / 16777216.0;
            double world = field[axis] + (at[axis] + inCell) * MOTE_CELL;
            place[axis] = world + MoteDrift.PERIOD * Math.rint((pool[axis] - world) / MoteDrift.PERIOD);
        }
        return place;
    }

    /** motes.glsl's moteHash, in unsigned 32 bit arithmetic. */
    private static int[] moteHash(int x, int y, int z) {
        int[] v = {x * 1664525 + 1013904223, y * 1664525 + 1013904223, z * 1664525 + 1013904223};
        for (int round = 0; round < 2; round++) {
            v[0] += v[1] * v[2];
            v[1] += v[2] * v[0];
            v[2] += v[0] * v[1];
            if (round == 0) {
                for (int axis = 0; axis < 3; axis++) v[axis] ^= v[axis] >>> 16;
            }
        }
        return v;
    }

    private static double[][] places(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            double[][] places = new double[MoteDrift.LAYERS][];
            for (int layer = 0; layer < MoteDrift.LAYERS; layer++) places[layer] = VibrantState.motePlace(layer);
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
