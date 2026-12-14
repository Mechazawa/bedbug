package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant lights the enchantment glint as the surface under it.
 *
 * Two item displays hold a block of grey concrete, one with the glint and one without, read before the
 * colour grade at noon and at midnight. Bedrock adds the glint to the albedo, so what the glinting
 * block shows over the plain one is the same share of the plain one's light at any hour. A glint added
 * to the lit frame, as Java draws it, is the same light at any hour, so at midnight it stands many times
 * the moonlit block; a glint the deferred pass never sees shows nothing at all.
 */
public final class GlintClientGameTest implements FabricClientGameTest {
    /** The pixels either way of the middle of the frame a reading averages over, against the glint's movement. */
    private static final int REACH = 6;
    private static final int READINGS = 8;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            display(world, 0.5, true);
            display(world, 3.5, false);
            context.runOnClient(client -> Platform.hideHud(client, true));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            Worlds.waitForChunks(world);

            double noon = glintShare(context);
            world.getServer().runCommand("time set midnight");
            double midnight = glintShare(context);
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("gamerule advance_time true");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));

            Assert.that(noon > 0.03, () -> "the glinting block shows " + noon + " of the plain block's light"
                + " over it at noon, so the glint does not reach the lit frame.");
            Assert.near(midnight / noon, 1, 0.5, "what the glint adds over the plain block's light at"
                + " midnight (" + midnight + ") over at noon (" + noon + ")");
        }
    }

    private static void display(TestSingleplayerContext world, double x, boolean glint) {
        world.getServer().runCommand("summon item_display " + x + " " + (Stage.FLOOR + 2) + " 4 {billboard:\"center\","
            + "item:{id:\"minecraft:gray_concrete\",count:1,components:{\"minecraft:enchantment_glint_override\":"
            + glint + "}},transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
            + "translation:[0f,0f,0f],scale:[2f,2f,2f]}}");
    }

    /** What the glinting display shows over the plain one, as a share of the plain one's luminance. */
    private static double glintShare(ClientGameTestContext context) {
        double glinting = light(context, new Vec3(0.5, Stage.FLOOR + 2, 4));
        double plain = light(context, new Vec3(3.5, Stage.FLOOR + 2, 4));
        return (glinting - plain) / plain;
    }

    /** The mean scene luminance round the middle of the view, over several frames. */
    private static double light(ClientGameTestContext context, Vec3 point) {
        Stage.lookAt(context, point);
        context.waitTicks(10);
        double total = 0;
        for (int reading = 0; reading < READINGS; reading++) {
            UngradedFrame.Frame frame = UngradedFrame.next(context);
            for (int down = -REACH; down <= REACH; down++) {
                for (int across = -REACH; across <= REACH; across++) {
                    float[] scene = frame.sceneAt(frame.width() / 2 + across, frame.height() / 2 + down);
                    total += 0.2126 * scene[0] + 0.7152 * scene[1] + 0.0722 * scene[2];
                }
            }
            context.waitTicks(3);
        }
        return total / READINGS / ((2 * REACH + 1) * (2 * REACH + 1));
    }
}
