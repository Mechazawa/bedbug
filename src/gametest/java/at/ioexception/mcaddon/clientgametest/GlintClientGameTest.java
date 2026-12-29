package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant lights the enchantment glint as the surface under it.
 *
 * An armour stand wears a dark grey leather helmet with the glint and then without it, the glint held
 * still, read before the colour grade at noon and at midnight. Bedrock adds the glint to the albedo,
 * so what the glinting helmet shows over the plain one is the same share of the plain one's light at
 * any hour. A glint added to the lit frame, as Java draws it, is the same light at any hour, so at
 * midnight it stands many times the moonlit helmet; a glint the deferred pass never sees shows nothing.
 * An item display draws its item in the translucent pass, after the deferred pass, so it keeps Java's
 * light whatever the shader pack does and cannot stand in for the helmet.
 */
public final class GlintClientGameTest implements FabricClientGameTest {
    /** The pixels either way of the middle of the frame a reading averages over. */
    private static final int REACH = 6;
    private static final int READINGS = 8;
    /** The middle of the helmet of an armour stand standing on the stage. */
    private static final double HELMET = Stage.FLOOR + 1 + 1.75;
    /**
     * How far beside the helmet's middle the view is aimed, onto its dyed layer. The strap down the
     * middle is the helmet's undyed overlay layer, which Java 26.4 draws with no glint.
     */
    private static final double DYED = 0.18;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("summon armor_stand 0.5 " + (Stage.FLOOR + 1) + " 2 {Rotation:[180f,0f],"
                + "NoGravity:1b,Invisible:1b}");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            // A glint standing still lays the same light on the helmet at noon and at midnight.
            double speed = context.computeOnClient(client -> client.options.glintSpeed().get());
            context.runOnClient(client -> client.options.glintSpeed().set(0.0));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            Worlds.waitForChunks(world);

            Stage.lookAt(context, new Vec3(0.5 + DYED, HELMET, 1.72));
            double noon = glintShare(context, world);
            world.getServer().runCommand("time set midnight");
            double midnight = glintShare(context, world);
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("gamerule advance_time true");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));
            context.runOnClient(client -> client.options.glintSpeed().set(speed));

            Assert.that(noon > 0.01, () -> "the glinting helmet shows " + noon + " of the plain helmet's light"
                + " over it at noon, so the glint does not reach the lit frame.");
            // The moonlit helmet reads as nothing in the eight bit frame 26.1.2 hands on.
            if (!VibrantShaders.SCENE_LIGHT_PAST_ONE) return;
            double kept = midnight / noon;
            Assert.that(kept > 0.5 && kept < 2, () -> "what the glint adds over the plain helmet's light at midnight ("
                + midnight + ") is " + kept + " times what it adds at noon (" + noon + "), though the glint is lit as"
                + " the helmet is.");
        }
    }

    private static void wear(ClientGameTestContext context, TestSingleplayerContext world, boolean glint) {
        world.getServer().runCommand("item replace entity @e[type=armor_stand] armor.head with "
            + "minecraft:leather_helmet[minecraft:dyed_color=4210752,"
            + "minecraft:enchantment_glint_override=" + glint + "]");
        context.waitTicks(10);
    }

    /** What the glinting helmet shows over the plain one, as a share of the plain one's luminance. */
    private static double glintShare(ClientGameTestContext context, TestSingleplayerContext world) {
        wear(context, world, true);
        double glinting = light(context);
        wear(context, world, false);
        double plain = light(context);
        return (glinting - plain) / plain;
    }

    /** The mean scene luminance round the middle of the view, over several frames. */
    private static double light(ClientGameTestContext context) {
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
