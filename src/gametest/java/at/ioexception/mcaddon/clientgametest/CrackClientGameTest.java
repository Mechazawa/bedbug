package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

/**
 * Bedbug Vibrant multiplies the lit scene by the crack texel of a block being mined, once, as Bedrock's
 * crack pass does (FINDINGS-RE 84.1).
 *
 * A block of blue terracotta stands in front of the player in a closed stone room lit by a light block,
 * under Sun Shadows, read before the colour grade with no cracks and then at the last stage of breaking.
 * No sky reaches the room, so the block takes no reflection the crack is laid under. Every pixel the
 * cracks change has to keep, in each channel, one of the greys of Java's `destroy_stage_9` texels that
 * are at least half opaque (61 and 155 out of 255, Bedrock's own), and both greys have to show. A crack
 * that darkens the albedo instead, or doubles the texel as Java's crumbling blend does, keeps other
 * shares, and turns the brighter grey into a brightening.
 *
 * Then a half clear `tp:glaze` takes the terracotta's place, with the terracotta a block behind it. Bedrock
 * draws the crack before the translucent blocks and writes its depth, so where a crack texel lies on the
 * glaze the glaze is not drawn and the terracotta behind keeps a crack grey of its own light, read against
 * the terracotta with no glaze in front.
 */
public final class CrackClientGameTest implements FabricClientGameTest {
    /** The pixels either way of the middle of the frame the reading covers. */
    private static final int REACH = 40;
    private static final BlockPos BLOCK = new BlockPos(0, Stage.FLOOR + 1, 2);
    /** Who the server says is breaking the block: no player, so the client of the test is sent it. */
    private static final int BREAKER = 4242;
    /** The last of Java's ten destroy stages. */
    private static final int LAST_STAGE = 9;
    private static final Identifier LAST_STAGE_TEXTURE =
        Identifier.withDefaultNamespace("textures/block/destroy_stage_9.png");
    /** A pixel the crack moves this share of its uncracked luminance or more counts as cracked. */
    private static final double CHANGED = 0.15;
    /** How far a channel's share of its uncracked light may lie from a crack grey. */
    private static final double TOLERANCE = 0.02;

    @Override
    public void runTest(ClientGameTestContext context) {
        // A crack grey is read as a share of a dark texel's light, which eight bits a channel cannot hold.
        if (!VibrantShaders.available() || !VibrantShaders.SCENE_LIGHT_PAST_ONE) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fill -2 " + Stage.FLOOR + " -2 2 " + (Stage.FLOOR + 4) + " 4 stone hollow");
            world.getServer().runCommand("setblock 1 " + (Stage.FLOOR + 3) + " 1 light[level=15]");
            world.getServer().runCommand("setblock " + BLOCK.getX() + " " + BLOCK.getY() + " " + BLOCK.getZ()
                + " minecraft:blue_terracotta");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            Worlds.waitForChunks(world);
            Stage.lookAt(context, new Vec3(0.5, BLOCK.getY() + 0.5, BLOCK.getZ()));

            double[] greys = context.computeOnClient(CrackClientGameTest::crackGreys);
            UngradedFrame.Frame plain = settled(context);
            crack(world, LAST_STAGE);
            UngradedFrame.Frame cracked = settled(context);
            crack(world, -1);

            world.getServer().runCommand("setblock " + BLOCK.getX() + " " + BLOCK.getY() + " " + (BLOCK.getZ() + 1)
                + " minecraft:blue_terracotta");
            world.getServer().runCommand("setblock " + BLOCK.getX() + " " + BLOCK.getY() + " " + BLOCK.getZ()
                + " minecraft:air");
            Worlds.waitForChunks(world);
            UngradedFrame.Frame behind = settled(context);
            world.getServer().runCommand("setblock " + BLOCK.getX() + " " + BLOCK.getY() + " " + BLOCK.getZ()
                + " tp:glaze");
            Worlds.waitForChunks(world);
            UngradedFrame.Frame glazed = settled(context);
            crack(world, LAST_STAGE);
            UngradedFrame.Frame crackedGlaze = settled(context);
            crack(world, -1);
            world.getServer().runCommand("gamerule advance_time true");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));

            assertCracked("the blue terracotta", plain, plain, cracked, greys);
            assertCracked("the terracotta behind a cracked tp:glaze", behind, glazed, crackedGlaze, greys);
        }
    }

    /**
     * Every pixel of `cracked` that differs from `plain` keeps one crack grey of the light `lit` shows there in
     * every channel, and both greys show.
     */
    private static void assertCracked(String what, UngradedFrame.Frame lit, UngradedFrame.Frame plain,
        UngradedFrame.Frame cracked, double[] greys) {
        int changed = 0;
        int[] atGrey = new int[greys.length];
        String stray = null;
        for (int down = -REACH; down <= REACH; down++) {
            for (int across = -REACH; across <= REACH; across++) {
                int x = plain.width() / 2 + across;
                int y = plain.height() / 2 + down;
                float[] before = lit.sceneAt(x, y);
                float[] after = cracked.sceneAt(x, y);
                if (Math.abs(luminance(after) / luminance(plain.sceneAt(x, y)) - 1) < CHANGED) continue;
                changed++;
                int grey = greyOf(before, after, greys);
                if (grey >= 0) {
                    atGrey[grey]++;
                } else if (stray == null) {
                    stray = "(" + x + ", " + y + ") from " + Arrays.toString(before) + " (uncracked "
                        + Arrays.toString(plain.sceneAt(x, y)) + ") to " + Arrays.toString(after);
                }
            }
        }
        String where = stray;
        int cracks = changed;
        Assert.that(where == null, () -> "a pixel of " + what + " the cracks change keeps a share of its light"
            + " that is no crack grey of " + Arrays.toString(greys) + " in every channel, at " + where
            + ", so the crack does not multiply the lit scene by its texel once.");
        for (int grey = 0; grey < greys.length; grey++) {
            int count = atGrey[grey];
            double share = greys[grey];
            Assert.that(count > 20, () -> "only " + count + " of the " + cracks + " pixels of " + what
                + " the cracks change keep " + share + " of their light.");
        }
    }

    /** The greys of the last destroy stage's texels that are at least half opaque, as shares of one. */
    private static double[] crackGreys(Minecraft client) {
        try (InputStream in = client.getResourceManager().open(LAST_STAGE_TEXTURE);
             NativeImage image = NativeImage.read(in)) {
            Set<Integer> greys = new TreeSet<>();
            for (int down = 0; down < image.getHeight(); down++) {
                for (int across = 0; across < image.getWidth(); across++) {
                    int pixel = image.getPixel(across, down);
                    if ((pixel >>> 24) >= 128) greys.add(pixel & 0xFF);
                }
            }
            return greys.stream().mapToDouble(grey -> grey / 255.0).toArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** The crack grey every channel of the pixel keeps of its uncracked light, or -1. */
    private static int greyOf(float[] before, float[] after, double[] greys) {
        for (int grey = 0; grey < greys.length; grey++) {
            boolean kept = true;
            for (int channel = 0; channel < 3; channel++) {
                kept &= Math.abs(after[channel] / before[channel] - greys[grey]) < TOLERANCE;
            }
            if (kept) return grey;
        }
        return -1;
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
}
