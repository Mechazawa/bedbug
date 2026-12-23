package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.FireOverlay;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Under Bedbug Vibrant a burning player sees Bedrock's fire box, and a burning mob's fire glows, as
 * read from the Bedrock client 1.26.65.1 (FINDINGS-RE 84.2 and 84.3).
 *
 * The player stands a block and a half from a wall that fills the view, with the colour grade, PBR and
 * sun shadows on, so the frame reaching the grade is encoded. The fire's pixels in the final frame are
 * matched against every frame of Java's `fire_1` laid on Bedrock's box: four walls of a square turned
 * 45 degrees about the vertical, from 1.2 blocks under the eye to 0.2 over it, seen through the hand's
 * projection of 70 degrees, a texel kept from half alpha. Its top edge lies on rows 246 in the middle
 * and 140 at the sides of a frame 1060 by 689. The best frame has to cover the pixels the fire changed,
 * no fire pixel stands over the top edge, and each fire pixel is its texel laid at 0.9 opacity over the
 * graded wall, ungraded. Java's two tilted quads cover other pixels and keep texels Bedrock drops.
 *
 * With the heads-up display shown and a block of stone in hand, the pixels of the stone do not take the
 * fire's colour when the player burns, while the wall beside it does: the hand hides the fire.
 *
 * A burning pig in a closed room no light reaches glows: the brightest of its fire's pixels is lit far
 * past what the fire's own block light gives, by the deferred pass's emission.
 */
public final class FireClientGameTest implements FabricClientGameTest {
    private static final int WALL_Z = 2;
    private static final List<VibrantVisuals> PARTS =
        List.of(VibrantVisuals.COLOUR_GRADING, VibrantVisuals.PBR, VibrantVisuals.SUN_SHADOWS);
    private static final Identifier FIRE = Identifier.withDefaultNamespace("textures/block/fire_1.png");
    private static final int TEXELS = 16;
    /** The burning frames read with stone in hand, and the ticks between them. */
    private static final int BURNING_READS = 4;
    private static final int BURNING_READ_TICKS = 5;
    /** Bedrock's box, in blocks from the eye: its corners across, and its walls' top, floor, width and height. */
    private static final double CORNER = 1.0;
    private static final double TOP = 0.2;
    private static final double FLOOR = -1.2;
    private static final double WIDTH = Math.sqrt(2);
    private static final double HEIGHT = 1.4;
    private static final double HAND_FOV = 70;
    /** A channel moving more than this when the player burns is under the fire. */
    private static final int CHANGED = 12;
    /** How far a pixel's red has to rise past its blue to have taken the fire's colour. */
    private static final int FIERY = 40;
    private static final int RED = 16;
    private static final int GREEN = 8;
    private static final int BLUE = 0;

    // Bedbug Vibrant draws Bedrock's fire box and the burning entity's glowing fire from 26.2
    // (ScreenEffectFireMixin, FlameMarkMixin); before it Java's fire stands.
    //? if >=26.2 {
    private static final boolean BEDROCK_FIRE = true;
    //?} else {
    /*private static final boolean BEDROCK_FIRE = false;
    *///?}

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available() || !BEDROCK_FIRE) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "survival");
            world.getServer().runCommand("effect give @a resistance infinite 255 true");
            world.getServer().runCommand("gamerule advance_time false");
            context.runOnClient(client -> {
                client.options.bobView().set(false);
                client.options.damageTiltStrength().set(0.0);
                Platform.hideHud(client, true);
                PARTS.forEach(part -> VibrantParts.set(part, true));
            });
            Worlds.waitForChunks(world);
            int[][] fire = context.computeOnClient(FireClientGameTest::fireFrames);

            int[][] white = framesBefore(context, world, "white_concrete");
            int[][] blue = framesBefore(context, world, "blue_concrete");
            int[][] hand = handFrames(context, world);
            context.runOnClient(client -> Platform.hideHud(client, true));
            double glow = burningPigGlow(context, world);

            context.runOnClient(client -> {
                PARTS.forEach(part -> VibrantParts.set(part, false));
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(topEdgeRow(530, 1060, 689) == 246 && topEdgeRow(0, 1060, 689) == 140,
                () -> "the box's top edge lies on rows " + topEdgeRow(530, 1060, 689) + " and "
                    + topEdgeRow(0, 1060, 689) + " of a frame 1060 by 689, where Bedrock's lies on 246 and 140.");
            assertBox(white, fire, "white");
            assertBox(blue, fire, "blue");
            assertHandInFront(hand);
            Assert.that(glow > 40, () -> "the brightest pixel of a burning pig's fire in a dark room holds " + glow
                + " lux, so the fire does not glow.");
        }
    }

    /** The plain and the burning frame over a wall of `wall`. */
    private static int[][] framesBefore(ClientGameTestContext context, TestSingleplayerContext world, String wall) {
        world.getServer().runCommand("fill -4 " + Stage.FLOOR + " " + WALL_Z + " 4 " + (Stage.FLOOR + 6) + " "
            + WALL_Z + " minecraft:" + wall);
        Stage.lookAt(context, new Vec3(0.5, Stage.FLOOR + 1 + 1.62, WALL_Z));
        burn(context, world, false);
        int[] plain = frame(context);
        burn(context, world, true);
        int[] burning = frame(context);
        burn(context, world, false);
        return new int[][] {plain, burning};
    }

    /**
     * Over the white wall with a block of stone in hand: no display, the display, and then burning with it
     * over {@link #BURNING_READS} frames.
     */
    private static int[][] handFrames(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("fill -4 " + Stage.FLOOR + " " + WALL_Z + " 4 " + (Stage.FLOOR + 6) + " "
            + WALL_Z + " minecraft:white_concrete");
        Stage.hold(context, world, "minecraft:stone", 1);
        context.waitTicks(20);
        int[] bare = frame(context);
        context.runOnClient(client -> Platform.hideHud(client, false));
        context.waitTicks(5);
        int[] held = frame(context);
        burn(context, world, true);
        // The fire is animated, and a frame of it can leave the bottom of the view nearly clear, so it is
        // read over several frames of the animation.
        int[][] frames = new int[2 + BURNING_READS][];
        frames[0] = bare;
        frames[1] = held;
        for (int read = 0; read < BURNING_READS; read++) {
            if (read > 0) context.waitTicks(BURNING_READ_TICKS);
            frames[2 + read] = frame(context);
        }
        burn(context, world, false);
        Stage.emptyHand(context, world);
        return frames;
    }

    /** The frames of Java's fire texture, each its texels row by row, ARGB. */
    private static int[][] fireFrames(Minecraft client) {
        try (InputStream in = client.getResourceManager().open(FIRE); NativeImage image = NativeImage.read(in)) {
            int[][] frames = new int[image.getHeight() / TEXELS][TEXELS * TEXELS];
            for (int index = 0; index < frames.length; index++) {
                for (int texel = 0; texel < TEXELS * TEXELS; texel++) {
                    frames[index][texel] = image.getPixel(texel % TEXELS, index * TEXELS + texel / TEXELS);
                }
            }
            return frames;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * The texel of Bedrock's fire box the pixel `across`, `down` of a `width` by `height` frame shows, as
     * `row * 16 + column`, or -1 where the pixel looks over the box.
     */
    private static int boxTexel(int across, int down, int width, int height) {
        double tangent = Math.tan(Math.toRadians(HAND_FOV) / 2);
        double rayX = ((across + 0.5) / width * 2 - 1) * tangent * width / height;
        double rayY = (1 - (down + 0.5) / height * 2) * tangent;
        double distance = CORNER / (Math.abs(rayX) + 1);
        double hitX = rayX * distance;
        double hitY = rayY * distance;
        double hitZ = -distance;
        double u;
        double v;
        if (hitY < FLOOR) {
            double floor = FLOOR / rayY;
            u = rayX * floor / (2 * CORNER) + 0.5;
            v = -floor / (2 * CORNER) + 0.5;
        } else {
            if (hitY > TOP) return -1;
            double outwardX = hitX < 0 ? -1 : 1;
            double outwardZ = hitZ < 0 ? -1 : 1;
            u = (hitX * -outwardZ + hitZ * outwardX) / Math.sqrt(2) / WIDTH + 0.5;
            v = (TOP - hitY) / HEIGHT;
        }
        int column = Math.clamp((int) Math.floor(u * TEXELS), 0, TEXELS - 1);
        int row = Math.clamp((int) Math.floor(v * TEXELS), 0, TEXELS - 1);
        return row * TEXELS + column;
    }

    /** The topmost row, from the top, of the box in the column `across` of a `width` by `height` frame. */
    private static int topEdgeRow(int across, int width, int height) {
        double tangent = Math.tan(Math.toRadians(HAND_FOV) / 2);
        double rayX = ((across + 0.5) / width * 2 - 1) * tangent * width / height;
        double rayY = TOP * (Math.abs(rayX) + 1) / CORNER;
        return (int) Math.ceil((1 - rayY / tangent) / 2 * height - 0.5);
    }

    private static void assertBox(int[][] frames, int[][] fire, String wall) {
        int[] plain = frames[0];
        int[] burning = frames[1];
        int width = plain[0];
        int height = plain[1];

        int best = 0;
        double bestShare = 0;
        for (int index = 0; index < fire.length; index++) {
            int agreed = 0;
            int either = 0;
            for (int down = 0; down < height; down++) {
                for (int across = 0; across < width; across++) {
                    boolean shown = changed(plain, burning, across, down);
                    boolean laid = covers(fire[index], across, down, width, height);
                    if (shown || laid) either++;
                    if (shown && laid) agreed++;
                }
            }
            double share = (double) agreed / Math.max(either, 1);
            if (share > bestShare) {
                bestShare = share;
                best = index;
            }
        }
        double matched = bestShare;
        Assert.that(matched > 0.9, () -> "over the " + wall + " wall the fire and Bedrock's fire box, at its best"
            + " frame of fire_1, share " + matched + " of the pixels either covers.");

        double error = 0;
        int counted = 0;
        for (int down = 0; down < height; down++) {
            for (int across = 0; across < width; across++) {
                int above = topEdgeRow(across, width, height);
                int downAt = down;
                int acrossAt = across;
                Assert.that(down >= above - 1 || !changed(plain, burning, across, down), () -> "the fire reaches row "
                    + downAt + " in column " + acrossAt + ", over the box's top edge at row " + above + ".");
                if (!covers(fire[best], across, down, width, height)) continue;
                int texel = fire[best][boxTexel(across, down, width, height)];
                int under = pixel(plain, across, down);
                int over = pixel(burning, across, down);
                for (int shift : new int[] {RED, GREEN, BLUE}) {
                    double expected = FireOverlay.OPACITY * channel(texel, shift)
                        + (1 - FireOverlay.OPACITY) * channel(under, shift);
                    error += Math.abs(channel(over, shift) - expected);
                    counted++;
                }
            }
        }
        double mean = error / Math.max(counted, 1);
        Assert.that(mean < 4, () -> "over the " + wall + " wall a fire pixel lies " + mean + " a channel from its"
            + " texel laid at " + FireOverlay.OPACITY + " opacity over the graded wall.");
    }

    private static void assertHandInFront(int[][] frames) {
        int[] bare = frames[0];
        int[] held = frames[1];
        int width = bare[0];
        int height = bare[1];
        int[] opaque = new int[TEXELS * TEXELS];
        Arrays.fill(opaque, 0xFFFFFFFF);
        int hand = 0;
        int handChanged = 0;
        int beside = 0;
        int besideChanged = 0;
        for (int down = height * 4 / 5; down < height; down++) {
            for (int across = width * 3 / 4; across < width; across++) {
                if (!covers(opaque, across, down, width, height)) continue;
                boolean burnt = false;
                for (int read = 2; read < frames.length && !burnt; read++) {
                    burnt = burnt(held, frames[read], across, down);
                }
                if (changed(bare, held, across, down)) {
                    hand++;
                    if (burnt) handChanged++;
                } else {
                    beside++;
                    if (burnt) besideChanged++;
                }
            }
        }
        int handPixels = hand;
        double overHand = (double) handChanged / Math.max(hand, 1);
        double overWall = (double) besideChanged / Math.max(beside, 1);
        Assert.that(handPixels > 500, () -> "only " + handPixels + " pixels of the held stone lie in the bottom right"
            + " of the view.");
        Assert.that(overWall > 0.2, () -> "the fire changes " + overWall + " of the wall beside the hand.");
        Assert.that(overHand < 0.03, () -> "the fire changes " + overHand + " of the pixels of the held stone, so the"
            + " hand does not hide it.");
    }

    /**
     * Whether a pixel took the fire's colour between two frames: its red rose past its blue by 40 or more.
     * The held item and the shown display move the auto exposure between the frames, which changes the
     * whole frame without turning it toward red.
     */
    private static boolean burnt(int[] before, int[] after, int across, int down) {
        int was = pixel(before, across, down);
        int is = pixel(after, across, down);
        return channel(is, RED) - channel(is, BLUE) - (channel(was, RED) - channel(was, BLUE)) >= FIERY;
    }

    private static boolean covers(int[] fireFrame, int across, int down, int width, int height) {
        int texel = boxTexel(across, down, width, height);
        return texel >= 0 && (fireFrame[texel] >>> 24) >= 128;
    }

    /** The brightest scene light of a burning pig's fire, in a closed room no light reaches. */
    private static double burningPigGlow(ClientGameTestContext context, TestSingleplayerContext world) {
        String room = "-4 " + Stage.FLOOR + " -4 4 " + (Stage.FLOOR + 6) + " 6";
        world.getServer().runCommand("fill " + room + " minecraft:stone hollow");
        world.getServer().runCommand("summon pig 0.5 " + (Stage.FLOOR + 1) + " 3.5 {NoAI:1b,Fire:32000s,"
            + "Invulnerable:1b,Rotation:[90f,0f]}");
        Stage.lookAt(context, new Vec3(0.5, Stage.FLOOR + 1.6, 3.5));
        context.waitTicks(20);
        VibrantShaders.exposeAfresh(context);
        context.waitTicks(5);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        world.getServer().runCommand("kill @e[type=pig]");
        world.getServer().runCommand("fill -4 " + (Stage.FLOOR + 1) + " -4 4 " + (Stage.FLOOR + 6) + " 6"
            + " minecraft:air");
        double brightest = 0;
        for (int down = frame.height() / 6; down < frame.height() * 5 / 6; down++) {
            for (int across = frame.width() / 3; across < frame.width() * 2 / 3; across++) {
                float[] scene = frame.sceneAt(across, down);
                if (scene[0] > 2 * scene[2]) brightest = Math.max(brightest, scene[0]);
            }
        }
        return brightest;
    }

    private static void burn(ClientGameTestContext context, TestSingleplayerContext world, boolean burning) {
        world.getServer().runOnServer(server -> Stage.player(server).setRemainingFireTicks(burning ? 32000 : 0));
        context.waitFor(client -> client.player.isOnFire() == burning);
        context.waitTicks(10);
    }

    /** The final frame, exposed afresh, as {width, height, ARGB pixels row by row}. */
    private static int[] frame(ClientGameTestContext context) {
        VibrantShaders.exposeAfresh(context);
        context.waitTicks(3);
        AtomicReference<int[]> read = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (NativeImage owned = image) {
                int width = owned.getWidth();
                int height = owned.getHeight();
                int[] pixels = new int[2 + width * height];
                pixels[0] = width;
                pixels[1] = height;
                for (int down = 0; down < height; down++) {
                    for (int across = 0; across < width; across++) {
                        pixels[2 + down * width + across] = owned.getPixel(across, down);
                    }
                }
                read.set(pixels);
            }
        }));
        context.waitFor(client -> read.get() != null);
        return read.get();
    }

    private static boolean changed(int[] before, int[] after, int across, int down) {
        int was = pixel(before, across, down);
        int is = pixel(after, across, down);
        return Math.abs(channel(was, RED) - channel(is, RED)) > CHANGED
            || Math.abs(channel(was, GREEN) - channel(is, GREEN)) > CHANGED
            || Math.abs(channel(was, BLUE) - channel(is, BLUE)) > CHANGED;
    }

    private static int pixel(int[] frame, int across, int down) {
        return frame[2 + down * frame[0] + across];
    }

    private static int channel(int pixel, int shift) {
        return pixel >> shift & 0xFF;
    }
}
