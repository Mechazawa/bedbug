package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.SurfaceShading;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * Bedbug Vibrant lights a cave the way Bedrock does, through a shaft in its roof at noon.
 *
 * The cave is a closed room of white concrete on the stage, 11 blocks wide and 10 high, with a three
 * by three shaft in its roof over z = -11 to -9.
 *
 * First a short cave whose north wall stands under the shaft's edge. Bedrock's sky ambient falls with
 * `mix(s^5, s^3, c)` of the sky light `s`, `c` being the camera's sky light as Bedrock eases it, so with
 * Sun Shadows on, a point of that wall four blocks along from the light shining down the shaft keeps
 * that share of the brightness the point in the light has, as {@link SurfaceLight.Ambient} works it
 * out, raised to the share of the stops the exposed frame's local term keeps. The player stands in
 * the cave, where `c` is neither nought nor one, and waits for it to settle.
 * Neither point faces the sun, so the ambient light is all either takes. Java's light map falls far
 * less, and lights a place no light reaches as well, which leaves a cave lit. Across one face the level
 * is the blend of its corners, so the wall darkens smoothly along it rather than in a step at each
 * block's edge.
 *
 * Then the cave runs from z = -24 to 9, with `tp:haze` pushed. The player stands at the south end,
 * where no sky light reaches, and looks north through the air under the shaft at the far wall. What
 * the air adds is the pixel with Volumetric fog on less the same pixel with it off. Bedrock's air takes
 * neither the sun nor the sky's ambient light while the camera has no sky light, so it adds nothing:
 * the pixel grows by no more than {@link #CHANNEL_TOLERANCE} steps, and the air's extinction may dim
 * it. A hole is then cut in the roof just behind the player, which gives the player sky light while
 * the sun it lets in stays out of view. The air under the shaft then also scatters the sun, so it
 * adds at least {@link #BEAM} times what the air beside the shaft adds from the sky's ambient light
 * alone.
 *
 * Then the long cave is closed and lit by a light block of level 15 three blocks from its far wall.
 * Along the middle row of the frame the wall darkens away from the light, its block light falling a
 * level a block. No pixel there may differ by more than {@link #STEEPEST_CHANGE} from the one beside it:
 * Bedrock lights a pixel by the block light its face's corners blend, where Java's light map read at
 * its nearest texel lights it in steps of a level, whose edges follow the light's diamond contours.
 *
 * Last, from 26.2, the long cave is opened again and graded, in `tp:glade`, whose grade tone maps,
 * with a floor of gray concrete. The player stands south of the shaft looking south, so the frame is
 * dark and exposed up. Down the middle column of the frame the floor brightens toward the shaft, its
 * sky light rising a level a block. Of its dark pixels, fewer than {@link #FLAT_SHARE} may equal the
 * one beside them: Bedrock grades its frame in floating point, so the floor brightens smoothly,
 * where a frame handed over in eight bits of sRGB brightens in bands, one for each step of its darkest
 * values.
 */
public final class CaveLightClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int TOP = Stage.FLOOR + 11;
    private static final int SHAFT_NORTH = -11;
    private static final int SHAFT_SOUTH = -9;
    private static final int FAR_WALL = -24;
    /** A steep power of the level read off an eight bit channel holds to a quarter either way. */
    private static final double FALLOFF_TOLERANCE = 0.25;
    private static final double QUARTER = 0.25;
    /**
     * Bedrock's air scatters the sky ambient's 25 lux at the camera's sky level, about 14 of 16, by
     * 1/(4 pi), 1.7 a block of air, along the whole 32.5 blocks to the wall. Seen from the side,
     * `tp:haze` (g 0.5) scatters the noon sun's 100 lux at a phase of 0.043, 4.3 a block, across the
     * shaft's 3 blocks. So the air under the shaft adds about 1.23 times what the air beside it adds.
     */
    private static final double BEAM = 1.15;
    /** Two steps of an eight bit channel, for rounding and the ordered steps of the march. */
    private static final int CHANNEL_TOLERANCE = 2;
    private static final double STAND = 8.5;
    private static final int BEHIND = 9;
    /** How far toward the frame's edge the far wall is read: about three blocks, short of its corner. */
    private static final double WALL_SHARE = 0.2;
    private static final int SPREAD = 9;
    /** A share of a pixel's brightness, past what the white concrete's texture and a smooth rise give. */
    private static final double STEEPEST_CHANGE = 0.06;
    /**
     * The brightest a pixel of the graded floor may be in its darkest channel to count toward a band:
     * under it a smooth rise still changes most pixels from one to the next in eight bits.
     */
    private static final int BANDED_BELOW = 64;
    /**
     * The share of those pixels that may equal the one beside them. A smooth graded floor leaves 1 of
     * 42 flat, where a frame handed over in eight bits left 15 of 37 flat, the steps of a band.
     */
    private static final double FLAT_SHARE = 0.2;
    /**
     * The least channel value a compared pixel holds. Below it one step of the final eight bit frame is over
     * three percent of a channel, so two channels stepping together pass {@link #STEEPEST_CHANGE} without any
     * band in the light.
     */
    private static final int DARKEST_COMPARED = 32;
    /** Seconds to adapt: Bedrock moves the average `1 - e^-t` of the way in `t` seconds. */
    private static final long ADAPTING_NANOS = 8_000_000_000L;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });

            skyAmbientFalls(context, world, shaders);
            beamThroughTheAir(context, world, shaders);
            blockLitWallFallsSmoothly(context, world, shaders);
            //? if >=26.2 {
            gradedFloorFallsSmoothly(context, world, shaders);
            //?}

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false);
                VibrantParts.set(VibrantVisuals.COLOUR_GRADING, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    private static void skyAmbientFalls(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        cave(world, SHAFT_NORTH - 1, 0);
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " -4.5 180 0");
        context.waitFor(client -> client.player.getZ() == -4.5);
        Worlds.waitForChunks(world);
        // Five seconds take the eased camera sky light to within a hundredth of the level it eases toward.
        context.waitTicks(100);
        int height = Stage.FLOOR + 4;
        Vec3 inLight = new Vec3(0.5, height + 0.5, SHAFT_NORTH);
        Vec3 aside = new Vec3(-3.5, height + 0.5, SHAFT_NORTH);
        int lightLevel = skyLevel(context, BlockPos.containing(inLight.x, inLight.y, inLight.z + 0.5));
        int asideLevel = skyLevel(context, BlockPos.containing(aside.x, aside.y, aside.z + 0.5));
        SurfaceLight.Ambient ambient = context.computeOnClient(client -> CameraSkyLight.ambient());
        Assert.that(ambient.cameraSky() > 0.05f && ambient.cameraSky() < 0.9f, () -> "the camera's eased sky"
            + " light in the cave is " + ambient.cameraSky()
            + ", which tells the third and fifth powers nothing apart.");
        // The exposed frame keeps LOCAL_BASE_CONTRAST of the stops between two walls lit apart, each
        // read from a view of much the same frame.
        double expected = Math.pow(share(ambient, asideLevel) / share(ambient, lightLevel),
            EngineValues.LOCAL_BASE_CONTRAST);
        double ratio = linear(shaders.pixelAt(aside)) / linear(shaders.pixelAt(inLight));
        Assert.that(Math.abs(ratio / expected - 1) <= FALLOFF_TOLERANCE, () -> "with Sun Shadows on a wall at sky"
            + " light " + asideLevel + " is " + ratio + " of the brightness of the wall at sky light " + lightLevel
            + ", against Bedrock's exposed " + expected + " with the camera's sky light at "
            + ambient.cameraSky() + ".");

        // Across one face the level runs between its corners' blend of the levels around them, and
        // Bedrock keeps that blend: a quarter of a block either side of the face's middle, the levels a
        // quarter of the way to each neighbour's. Each is read from a view centred on it, which keeps
        // LOCAL_BASE_CONTRAST of the stops between them.
        int nearer = skyLevel(context, BlockPos.containing(aside.x + 1, aside.y, aside.z + 0.5));
        int farther = skyLevel(context, BlockPos.containing(aside.x - 1, aside.y, aside.z + 0.5));
        double slope = (nearer - farther) / 2.0;
        double blended = Math.pow(share(ambient, asideLevel - QUARTER * slope)
            / share(ambient, asideLevel + QUARTER * slope), EngineValues.LOCAL_BASE_CONTRAST);
        double across = linear(shaders.pixelAt(aside.add(-QUARTER, 0, 0)))
            / linear(shaders.pixelAt(aside.add(QUARTER, 0, 0)));
        Assert.that(across <= 1 - (1 - blended) / 2, () -> "across one face at sky light " + asideLevel
            + " the far quarter is " + across + " of the near quarter's brightness, against Bedrock's "
            + blended + ".");
    }

    private static void beamThroughTheAir(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        cave(world, FAR_WALL - 1, 10);
        double eye = Stage.FLOOR + 1 + context.computeOnClient(client -> (double) client.player.getEyeHeight());
        // The light leaves the shaft along the sun's way across the sky, so it crosses the player's eye
        // height that far east of the shaft.
        double sunAngle = Math.toRadians(context.computeOnClient(client -> SurfaceShading.sunAngle()));
        double beamX = 0.5 + (TOP - eye) * Math.tan(sunAngle);
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        Vec3 through = new Vec3(beamX, eye, FAR_WALL);
        Vec3 beside = new Vec3(beamX - 6, eye, FAR_WALL);

        standOnTheBeam(context, world, beamX, eye, false);
        int clear = shaders.pixelAt(through);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
        int hazy = shaders.pixelAt(through);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));
        for (int shift = 0; shift <= 16; shift += 8) {
            int clearChannel = clear >> shift & 0xFF;
            int hazyChannel = hazy >> shift & 0xFF;
            Assert.that(hazyChannel <= clearChannel + CHANNEL_TOLERANCE, () -> "from sky light nought"
                + " the air under the shaft turned the far wall from " + Integer.toHexString(clear & 0xFFFFFF)
                + " to " + Integer.toHexString(hazy & 0xFFFFFF) + ", as if it took the sun or the sky.");
        }

        world.getServer().runCommand("setblock " + (int) Math.floor(beamX) + " " + TOP + " " + BEHIND
            + " minecraft:air");
        standOnTheBeam(context, world, beamX, eye, true);
        double beam = airAdds(context, shaders, through);
        double ambient = airAdds(context, shaders, beside);
        world.getServer().runCommand("bedrock fog @a pop haze");
        Assert.that(ambient > 0 && beam >= ambient * BEAM, () -> "under a hole in the roof behind the player the"
            + " sunlit air under the shaft adds " + beam + " to the far wall in linear light, against " + ambient
            + " beside it.");
    }

    private static void standOnTheBeam(ClientGameTestContext context, TestSingleplayerContext world,
        double beamX, double eye, boolean skyLit) {
        world.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.4f %d %.1f 180 0", beamX,
            Stage.FLOOR + 1, STAND));
        context.waitFor(client -> client.player.getZ() == STAND);
        Worlds.waitForChunks(world);
        context.waitTicks(10);
        int cameraLevel = skyLevel(context, BlockPos.containing(beamX, eye, STAND));
        Assert.that(cameraLevel > 0 == skyLit, () -> "the player stands at sky light " + cameraLevel
            + " in the cave.");
    }

    /** What the air adds to the pixel at `point` in linear light: Volumetric fog on less off. */
    private static double airAdds(ClientGameTestContext context, VibrantShaders shaders, Vec3 point) {
        int clear = shaders.pixelAt(point);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
        int hazy = shaders.pixelAt(point);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));
        return linear(hazy) - linear(clear);
    }

    private static void blockLitWallFallsSmoothly(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        cave(world, FAR_WALL - 1, 10);
        world.getServer().runCommand("fill -1 " + TOP + " " + SHAFT_NORTH + " 1 " + TOP + " " + SHAFT_SOUTH
            + " minecraft:white_concrete");
        world.getServer().runCommand("setblock 0 " + (Stage.FLOOR + 5) + " " + (FAR_WALL + 3)
            + " minecraft:light[level=15]");
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " -12.5 180 0");
        context.waitFor(client -> client.player.getZ() == -12.5);
        Worlds.waitForChunks(world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false));
        Stage.lookAt(context, new Vec3(0.5, Stage.FLOOR + 5.5, FAR_WALL));
        context.waitTicks(10);
        Change change = changes(context, shaders, 1, 0, WALL_SHARE);
        Assert.that(change.steepest() <= STEEPEST_CHANGE, () -> "along the block lit cave's far wall a pixel is "
            + change.steepest() + " brighter than the one beside it, a step of a light level:" + change.profile());
    }

    /**
     * How much each pixel differs from the next, as a share of the darker, from the middle of the frame
     * in steps of `across` and `down` for `share` of the way to its edge, and the pixels every fourth step.
     * Each pixel is the median of the {@link #SPREAD} pixels across the line, so a particle drifting
     * over it is passed over.
     */
    private static Change changes(ClientGameTestContext context, VibrantShaders shaders, int across,
        int down, double share) {
        int width = context.computeOnClient(client -> Platform.mainRenderTarget(client).width);
        int[] frame = shaders.frame();
        int height = frame.length / width;
        List<Step> steps = new ArrayList<>();
        StringBuilder profile = new StringBuilder();
        int count = (int) (share * (across != 0 ? width / 2 : height / 2)) - 1;
        for (int step = 0, x = width / 2, y = height / 2; step < count; step++, x += across, y += down) {
            int here = median(frame, width, x, y, down, across);
            int next = median(frame, width, x + across, y + down, down, across);
            if (step % 4 == 0) profile.append(' ').append(Integer.toHexString(here & 0xFFFFFF));
            if (Math.min(darkest(here), darkest(next)) < DARKEST_COMPARED) continue;
            double ratio = VibrantShaders.luminance(here) / VibrantShaders.luminance(next);
            steps.add(new Step(Math.max(ratio, 1 / ratio) - 1, Math.min(darkest(here), darkest(next))));
        }
        return new Change(steps, profile.toString());
    }

    private record Step(double share, int darkest) {
    }

    private record Change(List<Step> steps, String profile) {
        double steepest() {
            return steps.stream().mapToDouble(Step::share).max().orElse(0);
        }

        /** The share of the steps from pixels darker than `darkest` in every channel that change nothing. */
        double flat(int darkest) {
            List<Step> dark = steps.stream().filter(step -> step.darkest() < darkest).toList();
            return dark.isEmpty() ? 0 : (double) dark.stream().filter(step -> step.share() == 0).count() / dark.size();
        }
    }

    private static int median(int[] frame, int width, int x, int y, int across, int down) {
        return IntStream.rangeClosed(-SPREAD / 2, SPREAD / 2)
            .mapToObj(offset -> frame[(y + offset * down) * width + x + offset * across])
            .sorted(Comparator.comparingDouble(VibrantShaders::luminance))
            .toList().get(SPREAD / 2);
    }

    private static void gradedFloorFallsSmoothly(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        cave(world, FAR_WALL - 1, 10);
        world.getServer().runCommand("fill -5 " + Stage.FLOOR + " " + FAR_WALL + " 5 " + Stage.FLOOR + " 9"
            + " minecraft:gray_concrete");
        world.getServer().runCommand("fillbiome -10 112 -26 10 132 12 tp:glade");
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " -6.5 0 0");
        context.waitFor(client -> client.player.getZ() == -6.5);
        Worlds.waitForChunks(world);
        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false);
            VibrantParts.set(VibrantVisuals.COLOUR_GRADING, true);
        });
        Stage.lookAt(context, new Vec3(0.5, Stage.FLOOR + 1, 3));
        Worlds.waitForClient(context, client -> ColourGrading.current().toneMaps(), PATIENCE,
            () -> "the player stands in tp:glade and the frame is not tone mapped.");
        long start = System.nanoTime();
        context.waitFor(client -> System.nanoTime() - start > ADAPTING_NANOS, 2000);

        Change change = changes(context, shaders, 0, 1, 1);
        Assert.that(change.flat(BANDED_BELOW) < FLAT_SHARE, () -> "down the graded cave's floor "
            + change.flat(BANDED_BELOW) + " of the dark pixels equal the one beside them, the bands of an eight"
            + " bit frame:" + change.profile());
    }

    private static int darkest(int pixel) {
        return Math.min(pixel >> 16 & 0xFF, Math.min(pixel >> 8 & 0xFF, pixel & 0xFF));
    }

    /** A closed cave of white concrete from z = `north` to `south` with the shaft cut in its roof. */
    private static void cave(TestSingleplayerContext world, int north, int south) {
        world.getServer().runCommand("fill -6 " + Stage.FLOOR + " " + (FAR_WALL - 1) + " 6 " + TOP + " 10"
            + " minecraft:air");
        world.getServer().runCommand("fill -6 " + Stage.FLOOR + " " + north + " 6 " + TOP + " " + south
            + " minecraft:white_concrete hollow");
        world.getServer().runCommand("fill -1 " + TOP + " " + SHAFT_NORTH + " 1 " + TOP + " " + SHAFT_SOUTH
            + " minecraft:air");
    }

    /** The luminance of Bedrock's diffuse ambient light at a sky level from 0 to 15 and no block light. */
    private static double share(SurfaceLight.Ambient ambient, double level) {
        Vector3f light = ambient.diffuse((float) level / 15, new Vector3f());
        return 0.2126 * light.x + 0.7152 * light.y + 0.0722 * light.z;
    }

    private static int skyLevel(ClientGameTestContext context, BlockPos position) {
        return context.computeOnClient(client -> client.level.getBrightness(LightLayer.SKY, position));
    }

    /** The luminance in linear light, each channel decoded as the sRGB the frame is. */
    private static double linear(int pixel) {
        return VibrantShaders.linearLuminance(pixel, true);
    }
}
