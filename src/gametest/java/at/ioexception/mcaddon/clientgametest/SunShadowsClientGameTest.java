package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.SurfaceShading;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;


/**
 * Bedbug Vibrant casts the sun's shadow on the ground and through the volumetric air.
 *
 * At noon a three by three platform twelve blocks over the stage shades the ground below it. With
 * Sun Shadows on the ground there keeps only the ambient share of Bedrock's lighting, so its
 * brightness against sunlit ground falls far below what Java's own colours give it, where only the
 * sky light under the platform is a little lower. The platform's underside, which no sun reaches,
 * keeps Java's shade of a face turned down and is no brighter than Java draws it. Across the edge of
 * the shadow the ground steps a cell at a time, as Bedrock lights each cell of a face at its middle,
 * the cells being the 32 a block the test pack's `shadows/global.json` states: two points of one cell
 * are as bright as each other.
 *
 * Then the player pushes `tp:haze` and looks south through it at a wall of black concrete, whose
 * pixel is nothing but the light the air scatters. A ceiling between them and the wall puts the air
 * on the way in shadow: with Sun Shadows on the wall's pixel also loses the sunlight that air
 * scattered, beyond the light from all around that the ceiling takes either way.
 *
 * Last, the player stands in a closed room of white concrete lit by a light block, where neither the
 * sky nor the sun reaches. Sun Shadows lights its floor, wall and ceiling by Java's block light less
 * the light Java's map holds where no light reaches, so each is no brighter than Java draws it and
 * keeps most of that brightness, and the haze in the room scatters no light from outside.
 */
public final class SunShadowsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int WALL = 30;
    /**
     * Shaded ground keeps Bedrock's ambient share of 0.2 in linear light, about 0.48 once encoded, of
     * the brightness sunlit ground has, where Java's colours keep nearly all of it.
     */
    private static final double SHADED = 0.8;
    /**
     * In the Minecraft Wiki's picture of Bedrock's sun shadows in a forest, ground in shadow keeps 0.8
     * of the encoded brightness the same ground has in the morning sun; a noon sun lights it more.
     */
    private static final double BEDROCK_SHADED = 0.8;
    /** Two steps of an eight bit channel, for rounding and the ordered steps of the march. */
    private static final int CHANNEL_TOLERANCE = 2;
    /** Two points of one texel of the ground differ by no more than rounding. */
    private static final double SAME_TEXEL = 1;
    /** The shadow's edge steps by at least this much luminance from one cell to the next. */
    private static final double EDGE_STEP = 3;
    /** And by at least this much from one cell to the next within a sixteenth of a block. */
    private static final double HALF_STEP = 2;
    /** The test pack's `shadows/global.json` `texel_size`. */
    private static final int PACK_TEXELS = 32;
    /** What a face lit by a light block keeps without the light of nothing in Java's map, about 0.85. */
    private static final double ROOM_KEPT = 0.75;
    /** Less than half of the sunlight tp:haze scatters toward the wall in red, about 22 steps. */
    private static final int SHAFT_LOSS = 8;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            context.runOnClient(client -> Platform.hideHud(client, true));

            groundInShadow(context, world, shaders);
            airInShadow(context, world, shaders);
            closedRoom(context, world, shaders);

            context.runOnClient(client -> {
                VibrantVisuals.SUN_SHADOWS.option.set(false);
                VibrantVisuals.VOLUMETRIC_FOG.option.set(false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    private static void groundInShadow(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int top = Stage.FLOOR + 12;
        world.getServer().runCommand("fill -1 " + top + " -1 1 " + top + " 1 minecraft:stone");
        world.getServer().runCommand("fill -8 " + Stage.FLOOR + " -8 8 " + Stage.FLOOR + " 8 minecraft:white_concrete");
        world.getServer().runCommand("tp @a 6.5 " + (Stage.FLOOR + 1) + " 6.5");
        context.waitFor(client -> client.player.getX() == 6.5);
        Worlds.waitForChunks(world);
        // The sun at noon need not stand straight up, so the shadow falls along its way across the sky.
        double sunAngle = Math.toRadians(context.computeOnClient(client -> SurfaceShading.sunAngle()));
        Vec3 shaded = new Vec3(0.5 + (top - Stage.FLOOR - 1) * Math.tan(sunAngle), Stage.FLOOR + 1, 0.5);
        Vec3 sunlit = new Vec3(0.5, Stage.FLOOR + 1, -5.5);
        Vec3 underside = new Vec3(0.5, top, 0.5);

        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(false));
        double javaRatio = VibrantShaders.luminance(shaders.pixelAt(shaded))
            / VibrantShaders.luminance(shaders.pixelAt(sunlit));
        double javaUnderside = VibrantShaders.luminance(shaders.pixelAt(underside));
        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(true));
        double shadowRatio = VibrantShaders.luminance(shaders.pixelAt(shaded))
            / VibrantShaders.luminance(shaders.pixelAt(sunlit));
        double shadowUnderside = VibrantShaders.luminance(shaders.pixelAt(underside));

        Assert.that(shadowRatio < javaRatio * SHADED, () -> "with Sun Shadows on the ground under the platform is "
            + shadowRatio + " of the sunlit ground's brightness, against " + javaRatio + " in Java's colours.");
        Assert.that(shadowRatio <= BEDROCK_SHADED, () -> "with Sun Shadows on the ground under the platform is "
            + shadowRatio + " of the sunlit ground's brightness.");
        Assert.that(shadowUnderside <= javaUnderside + CHANNEL_TOLERANCE, () -> "with Sun Shadows on the"
            + " platform's underside is " + shadowUnderside + " bright against " + javaUnderside
            + " in Java's colours.");
        edgeStepsByTexel(context, world, shaders, shaded.x);
        world.getServer().runCommand("fill -1 " + top + " -1 1 " + top + " 1 minecraft:air");
    }

    /**
     * Reads the ground across the platform's southern shadow edge, which runs along x at z = 2, at two
     * points in each of the 32 cells a block the test pack's `shadows/global.json` cuts a face into,
     * from z = 1.5 to 2.5, from a block and a half away, where a pixel covers a few hundredths of a
     * cell. Two cells of one sixteenth of a block differ somewhere in the shadow's soft edge, which a
     * sixteenth of a block lit at its middle would not.
     */
    private static void edgeStepsByTexel(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, double x) {
        double ground = Stage.FLOOR + 1;
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a %.4f %d 2", x + 1.5, Stage.FLOOR + 1));
        context.waitFor(client -> Math.abs(client.player.getX() - x - 1.5) < 1e-3);
        double[] cells = new double[PACK_TEXELS];
        for (int cell = 0; cell < PACK_TEXELS; cell++) {
            double start = 1.5 + cell / (double) PACK_TEXELS;
            double first = VibrantShaders.luminance(shaders.pixelAt(new Vec3(x, ground, start + 0.25 / PACK_TEXELS)));
            double second = VibrantShaders.luminance(shaders.pixelAt(new Vec3(x, ground, start + 0.75 / PACK_TEXELS)));
            double at = start;
            Assert.that(Math.abs(first - second) <= SAME_TEXEL, () -> "with Sun Shadows on two points of the cell"
                + " of the ground at z = " + at + " are " + first + " and " + second + " bright.");
            cells[cell] = first;
        }
        double largestStep = 0;
        double largestHalfStep = 0;
        for (int cell = 1; cell < PACK_TEXELS; cell++) {
            double step = Math.abs(cells[cell] - cells[cell - 1]);
            largestStep = Math.max(largestStep, step);
            if (cell % 2 == 1) largestHalfStep = Math.max(largestHalfStep, step);
        }
        double step = largestStep;
        double halfStep = largestHalfStep;
        Assert.that(step >= EDGE_STEP, () -> "the ground from z = 1.5 to 2.5 changes by at most " + step
            + " from one cell to the next, so the shadow's edge is not there.");
        Assert.that(halfStep >= HALF_STEP, () -> "the ground changes by at most " + halfStep + " within a"
            + " sixteenth of a block, so the pack's texel_size of " + PACK_TEXELS + " is not read.");
    }

    private static void airInShadow(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " 0.5 0 0");
        context.waitFor(client -> client.player.getX() == 0.5 && client.player.getYRot() == 0);
        world.getServer().runCommand("fill -6 112 " + WALL + " 6 132 " + WALL + " minecraft:black_concrete");
        world.getServer().runCommand("fillbiome -12 108 -12 12 136 40 minecraft:plains");
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        context.runOnClient(client -> VibrantVisuals.VOLUMETRIC_FOG.option.set(true));
        Worlds.waitForChunks(world);
        Vec3 wall = new Vec3(0.5, Stage.FLOOR + 2.62, WALL);
        String ceiling = "fill -12 " + (Stage.FLOOR + 5) + " -4 12 " + (Stage.FLOOR + 5) + " " + (WALL - 4) + " ";

        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(false));
        int openWithout = shaders.pixelAt(wall) >> 16 & 0xFF;
        world.getServer().runCommand(ceiling + "minecraft:stone");
        context.waitTicks(10);
        int roofedWithout = shaders.pixelAt(wall) >> 16 & 0xFF;

        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(true));
        int roofedWith = shaders.pixelAt(wall) >> 16 & 0xFF;
        world.getServer().runCommand(ceiling + "minecraft:air");
        context.waitTicks(10);
        int openWith = shaders.pixelAt(wall) >> 16 & 0xFF;
        world.getServer().runCommand("bedrock fog @a pop haze");

        int shaftLoss = openWith - roofedWith - (openWithout - roofedWithout);
        Assert.that(shaftLoss >= SHAFT_LOSS, () -> "with Sun Shadows on a ceiling over the air took only " + shaftLoss
            + " more of the wall's red than with it off: " + openWith + " to " + roofedWith + " against "
            + openWithout + " to " + roofedWithout + ".");
    }

    private static void closedRoom(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int floor = Stage.FLOOR + 1;
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6"
            + " minecraft:white_concrete hollow");
        world.getServer().runCommand("setblock 0 " + (floor + 3) + " 0 minecraft:light");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 0.5");
        context.waitFor(client -> client.player.getY() == floor + 1);
        Worlds.waitForChunks(world);
        List<Vec3> faces = List.of(new Vec3(2.5, floor + 1, -3.5), new Vec3(-5, floor + 2.5, -2.5),
            new Vec3(2.5, floor + 6, -2.5));

        context.runOnClient(client -> {
            VibrantVisuals.SUN_SHADOWS.option.set(false);
            VibrantVisuals.VOLUMETRIC_FOG.option.set(false);
        });
        List<Integer> java = faces.stream().map(shaders::pixelAt).toList();
        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(true));
        List<Integer> shadowed = faces.stream().map(shaders::pixelAt).toList();
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        int clear = shaders.pixelAt(faces.get(1));
        context.runOnClient(client -> VibrantVisuals.VOLUMETRIC_FOG.option.set(true));
        int hazy = shaders.pixelAt(faces.get(1));
        world.getServer().runCommand("bedrock fog @a pop haze");
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6 minecraft:air");

        for (int face = 0; face < faces.size(); face++) {
            int javaPixel = java.get(face);
            int shadowPixel = shadowed.get(face);
            for (int shift = 0; shift <= 16; shift += 8) {
                int javaChannel = javaPixel >> shift & 0xFF;
                int shadowChannel = shadowPixel >> shift & 0xFF;
                Assert.that(shadowChannel <= javaChannel + CHANNEL_TOLERANCE, () -> "with Sun Shadows on a closed"
                    + " room's face is " + Integer.toHexString(shadowPixel & 0xFFFFFF) + ", brighter than "
                    + Integer.toHexString(javaPixel & 0xFFFFFF) + " in Java's colours.");
            }
            Assert.that(VibrantShaders.luminance(shadowPixel) >= ROOM_KEPT * VibrantShaders.luminance(javaPixel),
                () -> "with Sun Shadows on a closed room's face is " + Integer.toHexString(shadowPixel & 0xFFFFFF)
                    + " against " + Integer.toHexString(javaPixel & 0xFFFFFF) + " in Java's colours.");
        }
        for (int shift = 0; shift <= 16; shift += 8) {
            int clearChannel = clear >> shift & 0xFF;
            int hazyChannel = hazy >> shift & 0xFF;
            Assert.that(hazyChannel <= clearChannel + CHANNEL_TOLERANCE, () -> "the haze in a closed room turned its"
                + " wall from " + Integer.toHexString(clear & 0xFFFFFF) + " to " + Integer.toHexString(hazy & 0xFFFFFF)
                + ", lit from outside.");
        }
    }
}
