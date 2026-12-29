package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.SkyScattering;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.EnumMap;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * Bedbug Vibrant reflects the sky and what is on screen in a smooth metal, as Bedrock does.
 *
 * The player looks down at a floor of `tp:mirror`, a smooth metal, past which a wall of red concrete
 * stands in view. With PBR on and Reflections off the floor reflects the sky probe alone, as Bedrock's
 * image based lighting does with its screen space reflections off, so it is bluer than red. Under
 * Screen space it takes the red of the wall it reflects. Looked at steeply, so the reflected ray
 * leaves the screen and only the sky probe answers it, it is what it was with Reflections off. A red
 * ceiling then stands over the floor out of view: Screen space cannot see it, so the steep view still
 * reflects the sky probe there, and Ray traced reflects the ceiling. Last, walls of red, green and
 * blue concrete close the room, and under each choice the frames of the still room stay the same.
 *
 * The sky probe holds what the sky pass draws, as Bedrock's does: with Sky Scattering on and the sun
 * setting in the west, the mirror low in the east reflects the blue of the sky there. Below the horizon
 * it holds the sky term at the true direction times its face's fade: a mirror wall keeps 0.42 of the
 * sky 30 degrees down.
 *
 * A translucent block reflects the sky too: `tp:pane`, the mirror's metal at half alpha, laid as a
 * floor over black concrete, is bluer than red with Reflections off, as Bedrock's forward pass lights a
 * translucent block by its texture set and adds the ambient specular.
 *
 * Last, a wide mirror before a wide red wall is read across the middle row of the frame: near the
 * frame's side, where Bedrock's march fades its reflection by the cube of the distance from the middle
 * (times the aspect ratio across), the mirror keeps under two thirds of the red it takes in the middle.
 */
public final class ReflectionsClientGameTest implements FabricClientGameTest {
    /** How much redder than green the floor turns once it reflects the red wall, in steps of eight bits. */
    private static final int REDDENED = 30;
    /** How much bluer than red the floor is while it reflects the sky. */
    private static final int BLUED = 30;
    /** Steps of eight bits either way between two frames reflecting the same sky. */
    private static final int SAME_SKY = 3;
    /** How much redder than blue the floor turns once it reflects the ceiling out of view. */
    private static final int TRACED = 20;
    /** Frames read after the first, each compared with it. */
    private static final int FRAMES = 6;
    /** One pixel in this many may change between frames of a still scene. */
    private static final int STILL = 1000;
    /** How much bluer than red the half clear mirror over black concrete is, in steps of eight bits. */
    private static final int PANE_BLUED = 35;
    /** How much bluer than red the mirror reflecting the sky away from a setting sun is, in steps of eight bits. */
    private static final int AWAY_FROM_SUN = 20;
    /** How far, as a natural logarithm, a ratio of two reflected skies may stand from the sky term's. */
    private static final double SAME_TERM = 0.25;
    /** Where across the frame the mirror's side is read, as a share of its width. */
    private static final double SIDE = 0.95;
    /** The most of the middle's reflected red the mirror keeps at {@link #SIDE}. */
    private static final double FADED_AT_SIDE = 0.65;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("fill -4 " + floor + " 2 4 " + floor + " 10 tp:mirror");
            String wall = "fill -6 " + (floor + 1) + " 12 6 " + (floor + 6) + " 12 ";
            world.getServer().runCommand(wall + "minecraft:red_concrete");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, true);
                PlatformRender.hideHud(client, true);
            });
            Worlds.waitForChunks(world);
            Vec3 mirror = new Vec3(0.5, floor + 1, 6.5);
            Vec3 below = new Vec3(0.5, floor + 1, 2.5);

            context.runOnClient(client -> Reflections.OPTION.set(Reflections.OFF));
            int ambient = shaders.pixelAt(mirror);
            int ambientBelow = shaders.pixelAt(below);
            context.runOnClient(client -> Reflections.OPTION.set(Reflections.ULTRA));
            int wallSeen = shaders.pixelAt(mirror);
            int skySeen = shaders.pixelAt(below);
            world.getServer().runCommand(wall + "minecraft:air");
            world.getServer().runCommand("fill -6 " + (floor + 6) + " 3 6 " + (floor + 6) + " 12 "
                + "minecraft:red_concrete");
            context.waitTicks(10);
            int ceilingMissed = shaders.pixelAt(below);
            context.runOnClient(client -> Reflections.OPTION.set(Reflections.RAY_TRACED));
            int ceilingTraced = shaders.pixelAt(below);

            world.getServer().runCommand(wall + "minecraft:red_concrete");
            String side = " " + (floor + 1) + " 2 ";
            world.getServer().runCommand("fill -6" + side + "-6 " + (floor + 5) + " 12 minecraft:green_concrete");
            world.getServer().runCommand("fill 6" + side + "6 " + (floor + 5) + " 12 minecraft:blue_concrete");
            context.waitTicks(10);
            Stage.lookAt(context, mirror);
            Map<Reflections, Integer> flickering = new EnumMap<>(Reflections.class);
            for (Reflections mode : Reflections.values()) {
                flickering.put(mode, changedPixels(context, shaders, mode));
            }

            context.runOnClient(client -> Reflections.OPTION.set(Reflections.OFF));
            world.getServer().runCommand("fill -6 " + (floor + 1) + " 2 6 " + (floor + 6) + " 12 minecraft:air");
            BelowTheHorizon downward = belowTheHorizon(context, world, shaders, floor);
            int awayFromSun = awayFromSun(context, world, shaders, floor);
            int paneBlued = translucentMirror(context, world, shaders, floor);
            double[] acrossRow = acrossRow(context, world, shaders, floor);
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            int reddened = (wallSeen >> 16 & 0xFF) - (wallSeen >> 8 & 0xFF) - (ambient >> 16 & 0xFF)
                + (ambient >> 8 & 0xFF);
            int blued = (ambientBelow & 0xFF) - (ambientBelow >> 16 & 0xFF);
            int skyChange = IntStream.of(16, 8, 0)
                .map(shift -> Math.abs((skySeen >> shift & 0xFF) - (ambientBelow >> shift & 0xFF))).max().orElse(0);
            int traced = (ceilingTraced >> 16 & 0xFF) - (ceilingTraced & 0xFF) - (ceilingMissed >> 16 & 0xFF)
                + (ceilingMissed & 0xFF);
            Assert.that(reddened >= REDDENED, () -> "under Screen space the"
                + " mirror is " + Integer.toHexString(wallSeen & 0xFFFFFF) + " against " + Integer.toHexString(
                ambient & 0xFFFFFF) + " with Reflections off, though it reflects a red wall.");
            Assert.that(blued >= BLUED, () -> "with Reflections off the mirror open to the sky is "
                + Integer.toHexString(ambientBelow & 0xFFFFFF) + ", though it reflects the sky probe.");
            Assert.that(skyChange <= SAME_SKY, () -> "under Screen space the mirror reflecting only the sky is "
                + Integer.toHexString(skySeen & 0xFFFFFF) + " against " + Integer.toHexString(ambientBelow
                & 0xFFFFFF) + " with Reflections off, though both reflect the same sky probe.");
            Assert.that(traced >= TRACED, () -> "under Ray traced the mirror is " + Integer.toHexString(ceilingTraced
                & 0xFFFFFF) + " against " + Integer.toHexString(ceilingMissed & 0xFFFFFF) + " under Screen space,"
                + " though it reflects a red ceiling out of view.");
            Assert.that(paneBlued >= PANE_BLUED, () -> "a floor of the half clear metal tp:pane over black"
                + " concrete is " + paneBlued + " bluer than red, though the translucent pass reflects the sky in it.");
            Assert.that(awayFromSun >= AWAY_FROM_SUN, () -> "with the sun setting in the west the mirror reflecting"
                + " the eastern sky is " + awayFromSun + " bluer than red, though the sky's own colour there is blue.");
            Assert.that(acrossRow[0] >= REDDENED && acrossRow[1] <= acrossRow[0] * FADED_AT_SIDE, () -> "under"
                + " Ultra a wide mirror takes " + acrossRow[0] + " of a red wall's red in the middle of the frame and "
                + acrossRow[1] + " near its side, where the screen edge fades the reflection.");
            Assert.that(Math.abs(Math.log(downward.read() / downward.expected())) < SAME_TERM, () -> "a mirror wall"
                + " shows " + downward.read() + " as much of the sky 30 degrees below the horizon as 30 degrees"
                + " above, where the sky term at the true direction times the probe's fade gives "
                + downward.expected() + " and the term held at 0.1 over the horizon " + downward.heldAtTheHorizon()
                + ".");
            int limit = context.computeOnClient(
                client -> client.getWindow().getWidth() * client.getWindow().getHeight()) / STILL;
            flickering.forEach((mode, changed) -> Assert.that(changed <= limit, () -> "under "
                + mode.getSerializedName() + " " + changed + " pixels of a still room with a mirror floor change"
                + " between frames."));
        }
    }

    /**
     * The mirror low in the east, reflecting the eastern sky just over the horizon with the sun setting
     * in the west and Sky Scattering painting the sky: how much bluer than red it is. Bedrock's sky term
     * is blue there; Java's own sky colours hold its sunset fog toward every horizon.
     */
    private static int awayFromSun(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("fill -9 " + floor + " 0 9 " + floor + " 1 tp:mirror");
        world.getServer().runCommand("time set 11850");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true));
        context.waitTicks(5);
        int east = shaders.pixelAt(new Vec3(8.5, floor + 1, 0.5));
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false));
        world.getServer().runCommand("time set noon");
        return (east & 0xFF) - (east >> 16 & 0xFF);
    }

    /**
     * How much bluer than red a floor of `tp:pane`, over black concrete and open to the sky, is at noon
     * with Reflections off.
     * The pane is the mirror's smooth metal at half alpha in a blended material, so the translucent pass
     * lights it by its texture set: a metal takes no diffuse light and shows the sky probe it reflects.
     */
    private static int translucentMirror(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("fill -4 " + (floor - 1) + " 2 4 " + (floor - 1) + " 10 minecraft:black_concrete");
        world.getServer().runCommand("fill -4 " + floor + " 2 4 " + floor + " 10 tp:pane");
        context.waitTicks(10);
        int pane = shaders.pixelAt(new Vec3(0.5, floor + 1, 2.5));
        world.getServer().runCommand("fill -4 " + floor + " 2 4 " + floor + " 10 tp:mirror");
        return (pane & 0xFF) - (pane >> 16 & 0xFF);
    }

    /**
     * How much redder than green a wide mirror before a wide red wall turns under Ultra than under Low,
     * in the middle of the frame's middle row and at {@link #SIDE} of its width.
     */
    private static double[] acrossRow(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("fill -30 " + floor + " 2 30 " + floor + " 10 tp:mirror");
        world.getServer().runCommand("fill -34 " + (floor + 1) + " 12 34 " + (floor + 6)
            + " 12 minecraft:red_concrete");
        context.waitTicks(10);
        Stage.lookAt(context, new Vec3(0.5, floor + 1, 6.5));
        context.runOnClient(client -> Reflections.OPTION.set(Reflections.LOW));
        context.waitTicks(3);
        int[] sky = shaders.frame();
        context.runOnClient(client -> Reflections.OPTION.set(Reflections.ULTRA));
        context.waitTicks(3);
        int[] wall = shaders.frame();
        int width = context.computeOnClient(client -> client.getWindow().getWidth());
        int row = wall.length / width / 2 * width;
        return IntStream.of(width / 2, (int) (width * SIDE)).mapToDouble(x -> redderThanGreen(wall[row + x])
            - redderThanGreen(sky[row + x])).toArray();
    }

    /**
     * What a mirror wall shows of the sky 30 degrees below the horizon against what it shows 30 degrees
     * above it, in the grade's scene light, beside what the sky term gives the two: at the true direction
     * times the probe's fade, and held at a height of 0.1 as the probe once held it. The camera looks
     * level at the wall, and the two points lie as far above and below its eye, so both face it alike
     * and only the probe's directions differ: the one below keeps 0.42 of the sky, the one above all of
     * it. Reflections is off, so the probe alone answers both.
     */
    private static BelowTheHorizon belowTheHorizon(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        String wallBlocks = "fill -3 " + (floor + 1) + " 6 3 " + (floor + 12) + " 6 ";
        world.getServer().runCommand(wallBlocks + "tp:mirror");
        world.getServer().runCommand("time set 3000");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 5) + " 0.5");
        context.waitFor(client -> Math.abs(client.player.getY() - (floor + 5)) < 1e-3);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true));
        double eyeHeight = context.computeOnClient(client -> client.player.getEyeY());
        double rise = Math.tan(Math.toRadians(30)) * 5.5;
        Vec3 high = new Vec3(0.5, eyeHeight + rise, 6);
        Vec3 low = new Vec3(0.5, eyeHeight - rise, 6);
        Stage.lookAt(context, new Vec3(0.5, eyeHeight, 6));
        context.waitTicks(10);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        double read = luminance(sceneOf(shaders, frame, low)) / luminance(sceneOf(shaders, frame, high));
        double[] expected = context.computeOnClient(client -> {
            Vec3 eye = PlatformRender.mainCamera(client).position();
            SkyScattering.Around sky = SkyScattering.around(client.level, PlatformRender.mainCamera(client), 1);
            Assert.that(sky != null && sky.painted() >= 1, () -> "the sky scattering paints only part of the sky.");
            Vector3f down = reflectedOffWall(low.subtract(eye));
            Vector3f up = reflectedOffWall(high.subtract(eye));
            Vector3f held = new Vector3f(down.x, Math.max(down.y, 0.1f), down.z).normalize();
            double above = term(sky, up) * SurfaceLight.probeFade(up);
            return new double[] {term(sky, down) * SurfaceLight.probeFade(down) / above, term(sky, held) / above};
        });
        world.getServer().runCommand(wallBlocks + "minecraft:air");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 0.5");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false));
        world.getServer().runCommand("time set noon");
        McAddon.LOGGER.info("A mirror wall shows {} as much of the sky 30 degrees down as 30 degrees up; the term at"
            + " the true direction gives {} and the term held at the horizon {}.", read, expected[0], expected[1]);
        return new BelowTheHorizon(read, expected[0], expected[1]);
    }

    /** The way a view along `seen` leaves a wall facing north, of length one. */
    private static Vector3f reflectedOffWall(Vec3 seen) {
        Vec3 along = seen.normalize();
        return new Vector3f((float) along.x, (float) along.y, (float) -along.z);
    }

    private record BelowTheHorizon(double read, double expected, double heldAtTheHorizon) {
    }

    private static double term(SkyScattering.Around sky, Vector3f direction) {
        return luminance(sky.sky().scatter(new float[] {direction.x, direction.y, direction.z}).total());
    }

    private static float[] sceneOf(VibrantShaders shaders, UngradedFrame.Frame frame, Vec3 point) {
        int[] place = shaders.placeOf(point, frame.width(), frame.height());
        return frame.sceneAt(place[0], place[1]);
    }

    private static double luminance(float[] colour) {
        return 0.2126 * colour[0] + 0.7152 * colour[1] + 0.0722 * colour[2];
    }

    private static int redderThanGreen(int pixel) {
        return (pixel >> 16 & 0xFF) - (pixel >> 8 & 0xFF);
    }

    /** The pixels that differ between frames drawn a few ticks apart under `mode`, with nothing moving. */
    private static int changedPixels(ClientGameTestContext context, VibrantShaders shaders, Reflections mode) {
        context.runOnClient(client -> Reflections.OPTION.set(mode));
        context.waitTicks(3);
        // An exposed frame takes seconds to adapt to the closed room, which would move every pixel meanwhile,
        // so the first frame read exposes afresh, at the exposure the adaptation ends at.
        if (context.computeOnClient(client -> ColourGrading.current().toneMaps())) VibrantShaders.exposeAfresh(context);
        int[] first = shaders.frame();
        int changed = 0;
        for (int frame = 0; frame < FRAMES; frame++) {
            context.waitTicks(2);
            int[] later = shaders.frame();
            changed = Math.max(changed, (int) IntStream.range(0, first.length).filter(pixel -> IntStream.of(16, 8, 0)
                .anyMatch(shift -> Math.abs((first[pixel] >> shift & 0xFF) - (later[pixel] >> shift & 0xFF))
                    > SAME_SKY)).count());
        }
        return changed;
    }
}
