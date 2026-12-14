package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant draws the cracks of a block being mined as a darker albedo, lit as the block is.
 *
 * A block of blue terracotta stands in front of the player in a closed stone room lit by a light block,
 * under Sun Shadows, read before the colour grade with no cracks and then at the last stage of breaking.
 * No sky reaches the room, so the block takes no reflection of the sky, whose light an albedo does not
 * scale, and every pixel the cracks change has to keep the hue of the uncracked pixel: the crack
 * multiplies the albedo by a grey, and the light on it is the block's. Iris draws the cracks after the
 * deferred pass, so a crack laid over the lit frame as Java lays it takes the colour of Java's light
 * map with it and turns the hue.
 */
public final class CrackClientGameTest implements FabricClientGameTest {
    /** The pixels either way of the middle of the frame the reading covers. */
    private static final int REACH = 40;
    private static final BlockPos BLOCK = new BlockPos(0, Stage.FLOOR + 1, 2);
    /** Who the server says is breaking the block: no player, so the client of the test is sent it. */
    private static final int BREAKER = 4242;
    /** The last of Java's ten destroy stages. */
    private static final int LAST_STAGE = 9;
    /** A pixel the crack moves this share of its uncracked luminance or more, either way, counts as cracked. */
    private static final double CHANGED = 0.15;
    /** The most a channel's share of the pixel's light may move under the crack. */
    private static final double HUE_TOLERANCE = 0.03;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fill -2 " + Stage.FLOOR + " -2 2 " + (Stage.FLOOR + 4) + " 4 stone hollow");
            world.getServer().runCommand("setblock 1 " + (Stage.FLOOR + 3) + " 1 light[level=15]");
            world.getServer().runCommand("setblock " + BLOCK.getX() + " " + BLOCK.getY() + " " + BLOCK.getZ()
                + " minecraft:blue_terracotta");
            context.runOnClient(client -> Platform.hideHud(client, true));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            Worlds.waitForChunks(world);
            Stage.lookAt(context, new Vec3(0.5, BLOCK.getY() + 0.5, BLOCK.getZ()));

            UngradedFrame.Frame plain = settled(context);
            crack(world, LAST_STAGE);
            UngradedFrame.Frame cracked = settled(context);
            crack(world, -1);
            world.getServer().runCommand("gamerule advance_time true");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));

            int changed = 0;
            int darkened = 0;
            double total = 0;
            double worst = 0;
            String worstPixel = "";
            for (int down = -REACH; down <= REACH; down++) {
                for (int across = -REACH; across <= REACH; across++) {
                    int x = plain.width() / 2 + across;
                    int y = plain.height() / 2 + down;
                    float[] before = plain.sceneAt(x, y);
                    float[] after = cracked.sceneAt(x, y);
                    double ratio = luminance(after) / luminance(before);
                    if (Math.abs(ratio - 1) < CHANGED) continue;
                    changed++;
                    if (ratio < 1) darkened++;
                    double moved = hueShift(before, after);
                    total += moved;
                    if (moved > worst) {
                        worst = moved;
                        worstPixel = "(" + x + ", " + y + ") from " + java.util.Arrays.toString(before) + " to "
                            + java.util.Arrays.toString(after);
                    }
                }
            }
            int cracks = changed;
            double mean = total / Math.max(changed, 1);
            double shift = worst;
            String where = worstPixel;
            Assert.that(shift < HUE_TOLERANCE, () -> "a pixel the cracks change moved a channel's share of its light"
                + " by " + shift + " at " + where + " (" + mean + " on average over " + cracks + " pixels), though"
                + " the crack only darkens the albedo the block's light lights.");
            int darker = darkened;
            Assert.that(darker > 20, () -> "only " + darker + " of the " + cracks + " pixels the cracks change are"
                + " darker, so the cracks do not darken the lit frame.");
        }
    }

    private static void crack(TestSingleplayerContext world, int stage) {
        world.getServer().runOnServer(server -> server.overworld().destroyBlockProgress(BREAKER, BLOCK, stage));
    }

    /** A frame read once the change has reached the client and the exposure has settled. */
    private static UngradedFrame.Frame settled(ClientGameTestContext context) {
        context.waitTicks(20);
        VibrantShaders.exposeAfresh(context);
        context.waitTicks(5);
        return UngradedFrame.next(context);
    }

    private static double luminance(float[] scene) {
        return 0.2126 * scene[0] + 0.7152 * scene[1] + 0.0722 * scene[2];
    }

    /** The largest change of one channel's share of the sum of the three. */
    private static double hueShift(float[] before, float[] after) {
        double beforeSum = before[0] + before[1] + before[2];
        double afterSum = after[0] + after[1] + after[2];
        double shift = 0;
        for (int channel = 0; channel < 3; channel++) {
            shift = Math.max(shift, Math.abs(before[channel] / beforeSum - after[channel] / afterSum));
        }
        return shift;
    }
}
