package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.FireOverlay;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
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
import java.util.stream.IntStream;

/**
 * Under Bedbug Vibrant a burning player sees Bedrock's fire box, and a burning mob's fire glows, as
 * read from the Bedrock client 1.26.65.1 (FINDINGS-RE 84.2, 84.3 and 117.4).
 *
 * The player stands a block and a half from a wall that fills the view, with the colour grade, PBR and
 * sun shadows on, so the frame reaching the grade is encoded. The fire's pixels in the final frame are
 * matched against every frame of Java's `fire_1` laid on Bedrock's box: four walls of a square turned
 * 45 degrees about the vertical, its corners 0.98995 blocks from the eye, from 1.2 blocks under the eye to
 * 0.2 over it, seen through the hand's projection of 70 degrees, a texel kept from half alpha, with the
 * texture's left column on both walls at the corner straight ahead. Its top edge lies on rows 245 in the
 * middle and 138 at the sides of a frame 1060 by 689. The best frame has to cover the pixels the fire changed,
 * no fire pixel stands over the top edge, and each fire pixel is its texel laid at 0.9 opacity over the
 * graded wall, ungraded. Java's two tilted quads cover other pixels and keep texels Bedrock drops.
 *
 * With the heads-up display shown, the held item and arm hide the fire where they stand nearer the eye
 * than the box's wall, and take its colour where they stand beyond it, as Bedrock's depth test gives. How
 * far off the hand stands at each pixel is read from the depth Iris drew it at. Java holds a block of
 * stone as far off as the wall at the bottom right of the view or further, so the fire lies over it, and
 * draws a bow nearer than the wall, so the bow hides the fire. Each is read in the bottom right of the
 * view, where three frames of the fire in four cover the box.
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
    /** The burning frames read with an item in hand, and the ticks between them. */
    private static final int BURNING_READS = 4;
    private static final int BURNING_READ_TICKS = 5;
    /** How far from the hand's outline a pixel is read, in pixels. */
    private static final int EDGE = 3;
    /** Bedrock's box, in blocks from the eye: its corners across, and its walls' top and height. */
    private static final double CORNER = 0.7 * Math.sqrt(2);
    private static final double TOP = 0.2;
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
                PlatformRender.hideHud(client, true);
                PARTS.forEach(part -> VibrantParts.set(part, true));
            });
            Worlds.waitForChunks(world);
            int[][] fire = context.computeOnClient(FireClientGameTest::fireFrames);

            int[][] white = framesBefore(context, world, "white_concrete");
            int[][] blue = framesBefore(context, world, "blue_concrete");
            HandFrames stone = handFrames(context, world, "minecraft:stone", false);
            HandFrames bow = handFrames(context, world, "minecraft:bow", true);
            double glow = burningPigGlow(context, world);

            context.runOnClient(client -> {
                PARTS.forEach(part -> VibrantParts.set(part, false));
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(topEdgeRow(530, 1060, 689) == 245 && topEdgeRow(0, 1060, 689) == 138,
                () -> "the box's top edge lies on rows " + topEdgeRow(530, 1060, 689) + " and "
                    + topEdgeRow(0, 1060, 689) + " of a frame 1060 by 689, where Bedrock's lies on 245 and 138.");
            assertBox(white, fire, "white");
            assertBox(blue, fire, "blue");
            assertHandHides(stone, fire, "a block of stone held", false);
            assertHandHides(bow, fire, "a bow drawn", true);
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

    /** The frame before the player burns and {@link #BURNING_READS} burning ones, and the hand's distances. */
    private record HandFrames(int[][] frames, double[] distances) {
    }

    /** Over the white wall with `item` in hand and the display shown, drawn with the use key when `drawn`. */
    private static HandFrames handFrames(ClientGameTestContext context, TestSingleplayerContext world, String item,
        boolean drawn) {
        world.getServer().runCommand("fill -4 " + Stage.FLOOR + " " + WALL_Z + " 4 " + (Stage.FLOOR + 6) + " "
            + WALL_Z + " minecraft:white_concrete");
        Stage.hold(context, world, item, 1);
        world.getServer().runCommand("give @a minecraft:arrow");
        context.runOnClient(client -> PlatformRender.hideHud(client, false));
        if (drawn) context.getInput().holdKey(options -> options.keyUse);
        context.waitTicks(30);
        int[][] frames = new int[1 + BURNING_READS][];
        frames[0] = frame(context);
        burn(context, world, true);
        // The fire is animated, and a frame of it can leave the bottom of the view nearly clear, so it is
        // read over several frames of the animation.
        for (int read = 0; read < BURNING_READS; read++) {
            if (read > 0) context.waitTicks(BURNING_READ_TICKS);
            frames[1 + read] = frame(context);
        }
        double[] distances = HandDepth.distances(context);
        if (drawn) context.getInput().releaseKey(options -> options.keyUse);
        burn(context, world, false);
        context.runOnClient(client -> PlatformRender.hideHud(client, true));
        world.getServer().runCommand("clear @a");
        return new HandFrames(frames, distances);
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
        double hitY = rayY * distance;
        if (hitY > TOP) return -1;
        double u = Math.abs(rayX * distance) / CORNER;
        double v = (TOP - hitY) / HEIGHT;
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

    /**
     * Over the pixels of the bottom right of the view, clear of the hotbar, the hand's outline and the
     * frame's border, that three frames of the fire in four cover: the wall beside the hand burns, and the
     * hand stands only nearer than the box's wall and does not burn when `nearer`, and only beyond it and
     * burns otherwise.
     */
    private static void assertHandHides(HandFrames hand, int[][] fire, String held, boolean nearer) {
        int[][] frames = hand.frames();
        int width = frames[0][0];
        int height = frames[0][1];
        int[] counts = new int[3];
        int[] burntCounts = new int[3];
        for (int down = height * 4 / 5; down < height; down++) {
            for (int across = width * 3 / 4; across < width; across++) {
                int acrossAt = across;
                int downAt = down;
                long covering = Arrays.stream(fire)
                    .filter(frame -> covers(frame, acrossAt, downAt, width, height)).count();
                if (covering * 4 < fire.length * 3) continue;
                if (onEdge(hand.distances(), across, down, width, height)) continue;
                double distance = hand.distances()[down * width + across];
                int kind = Double.isNaN(distance) ? 0 : distance < wallDistance(across, width, height) ? 1 : 2;
                counts[kind]++;
                if (IntStream.range(1, frames.length).anyMatch(read -> burnt(frames[0], frames[read], acrossAt,
                    downAt))) {
                    burntCounts[kind]++;
                }
            }
        }
        double[] shares = IntStream.range(0, 3)
            .mapToDouble(kind -> (double) burntCounts[kind] / Math.max(counts[kind], 1)).toArray();
        int nearPixels = counts[1];
        int farPixels = counts[2];
        Assert.that(counts[0] > 30 && shares[0] > 0.9, () -> "with " + held + " the fire changes " + shares[0]
            + " of the " + counts[0] + " pixels of the wall it covers.");
        Assert.that((nearer ? nearPixels : farPixels) > 200 && (nearer ? farPixels : nearPixels) == 0,
            () -> "of the pixels of " + held + " under the fire " + nearPixels + " stand nearer than the box's wall"
                + " and " + farPixels + " beyond it.");
        Assert.that(nearer ? shares[1] < 0.03 : shares[2] > 0.9, () -> "the fire changes "
            + shares[nearer ? 1 : 2] + " of the pixels of " + held + ", which stand "
            + (nearer ? "nearer than" : "beyond") + " the box's wall.");
    }

    /**
     * Whether the hand's outline or the frame's border passes within {@link #EDGE} pixels of a pixel. A
     * drawn bow shakes, so a pixel there shows the hand in one frame and the wall in another.
     */
    private static boolean onEdge(double[] distances, int across, int down, int width, int height) {
        if (across < EDGE || down < EDGE || across >= width - EDGE || down >= height - EDGE) return true;
        boolean hand = !Double.isNaN(distances[down * width + across]);
        for (int y = down - EDGE; y <= down + EDGE; y++) {
            for (int x = across - EDGE; x <= across + EDGE; x++) {
                if (Double.isNaN(distances[y * width + x]) == hand) return true;
            }
        }
        return false;
    }

    /** How far straight ahead of the eye the box's wall lies in the column `across` of a `width` wide frame. */
    private static double wallDistance(int across, int width, int height) {
        double tangent = Math.tan(Math.toRadians(HAND_FOV) / 2);
        double rayX = ((across + 0.5) / width * 2 - 1) * tangent * width / height;
        return CORNER / (Math.abs(rayX) + 1);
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
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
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
