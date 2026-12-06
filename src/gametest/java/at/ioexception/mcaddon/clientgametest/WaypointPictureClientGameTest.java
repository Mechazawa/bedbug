package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.registry.ActiveAddons;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * A script's waypoint drawn with a pack's own image on the locator bar.
 *
 * The test add-on's `tp:waypoint_picture` probe puts two waypoints straight ahead of the player.
 * The first names the pack's berry, a full dot wide and half a dot high, within 20 blocks and the
 * circle past them; the second names an image no add-on ships. Near, the berry is drawn at 9 by 5
 * pixels and no circle; far, the circle and no berry. The second waypoint is Java's own dot at
 * either distance.
 */
public final class WaypointPictureClientGameTest implements FabricClientGameTest {
    private static final String CIRCLE = "mcaddon:hud/locator_bar_dot/circle";
    private static final String DOT = "minecraft:hud/locator_bar_dot/default_0";
    private static final int WATCHED = 10;
    private static final int PATIENCE = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage.build(context, world, "creative");
            String berry = context.computeOnClient(
                client -> ActiveAddons.active().texture("textures/items/berry").toString());

            world.getServer().runCommand("bedrock execute as @a run scriptevent tp:waypoint_picture near");
            drawn(context, berry, "the near waypoint naming the pack's berry");
            drawn(context, DOT, "the waypoint naming an image no add-on ships");
            String size = context.computeOnClient(client -> Drawn.lastSize(berry));
            Assert.that("9x5".equals(size), "Expected the berry drawn a whole dot wide and half a dot high, 9x5,"
                + " and it was drawn at " + size + ".");
            undrawn(context, CIRCLE, "the near waypoint, whose circle starts past 20 blocks");

            world.getServer().runCommand("bedrock execute as @a run scriptevent tp:waypoint_picture far");
            drawn(context, CIRCLE, "the far waypoint");
            undrawn(context, berry, "the far waypoint, whose berry ends at 20 blocks");
        }
    }

    private static void drawn(ClientGameTestContext context, String image, String what) {
        long before = context.computeOnClient(client -> Drawn.times(image));
        Worlds.waitForClient(context, client -> Drawn.times(image) > before, PATIENCE,
            () -> "Expected " + image + " to be drawn for " + what + ", and it was not.");
    }

    private static void undrawn(ClientGameTestContext context, String image, String what) {
        context.waitTicks(2);
        long before = context.computeOnClient(client -> Drawn.times(image));
        context.waitTicks(WATCHED);
        long since = context.computeOnClient(client -> Drawn.times(image)) - before;
        Assert.that(since == 0, "Expected " + image + " not to be drawn for " + what + ", and it was drawn "
            + since + " more times.");
    }
}
