package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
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

import java.util.Locale;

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
 * out. The player stands in the cave, where `c` is neither nought nor one, and waits for it to settle.
 * Neither point faces the sun, so the ambient light is all either takes. Java's light map falls far
 * less, and lights a place no light reaches as well, which leaves a cave lit. Across one face the level
 * is the blend of its corners, so the wall darkens smoothly along it rather than in a step at each
 * block's edge.
 *
 * Then the cave runs from z = -24 to 9, with `tp:haze` pushed and Volumetric fog on. The player stands
 * at the south end, where no sky light reaches, and looks north through the air the sun lights below
 * the shaft at the far wall, which no light reaches. That point of the wall is at least {@link #BEAM}
 * times as bright, in linear light, as a point beside it seen past the sunlit air.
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
     * Bedrock's picture of sunlight falling into a lush cave (the Minecraft Wiki's "Light falling into
     * lush cave") shows its beams at 4.3 times the linear luminance of the dark cave beside them.
     */
    private static final double BEAM = 4;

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
                VibrantVisuals.SUN_SHADOWS.option.set(true);
            });

            skyAmbientFalls(context, world, shaders);
            beamThroughTheAir(context, world, shaders);

            context.runOnClient(client -> {
                VibrantVisuals.SUN_SHADOWS.option.set(false);
                VibrantVisuals.VOLUMETRIC_FOG.option.set(false);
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
        double expected = share(ambient, asideLevel) / share(ambient, lightLevel);
        double ratio = linear(shaders.pixelAt(aside)) / linear(shaders.pixelAt(inLight));
        Assert.that(Math.abs(ratio / expected - 1) <= FALLOFF_TOLERANCE, () -> "with Sun Shadows on a wall at sky"
            + " light " + asideLevel + " is " + ratio + " of the brightness of the wall at sky light " + lightLevel
            + ", against Bedrock's " + expected + " with the camera's sky light at " + ambient.cameraSky() + ".");

        // Across one face the level runs between its corners' blend of the levels around them, and
        // Bedrock keeps that blend: a quarter of a block either side of the face's middle, the levels a
        // quarter of the way to each neighbour's.
        int nearer = skyLevel(context, BlockPos.containing(aside.x + 1, aside.y, aside.z + 0.5));
        int farther = skyLevel(context, BlockPos.containing(aside.x - 1, aside.y, aside.z + 0.5));
        double slope = (nearer - farther) / 2.0;
        double blended = share(ambient, asideLevel - QUARTER * slope) / share(ambient, asideLevel + QUARTER * slope);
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
        world.getServer().runCommand(String.format(Locale.ROOT, "tp @a %.4f %d 8.5 180 0", beamX,
            Stage.FLOOR + 1));
        context.waitFor(client -> client.player.getZ() == 8.5);
        Worlds.waitForChunks(world);
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        context.runOnClient(client -> VibrantVisuals.VOLUMETRIC_FOG.option.set(true));
        context.waitTicks(10);
        int cameraLevel = skyLevel(context, BlockPos.containing(beamX, eye, 8.5));
        Assert.that(cameraLevel == 0, () -> "the player stands at sky light " + cameraLevel + " in the cave.");

        int through = shaders.pixelAt(new Vec3(beamX, eye, FAR_WALL));
        int beside = shaders.pixelAt(new Vec3(beamX - 6, eye, FAR_WALL));
        world.getServer().runCommand("bedrock fog @a pop haze");
        double ratio = linear(through) / linear(beside);
        Assert.that(ratio >= BEAM, () -> "the far wall seen through the sunlit air under the shaft is "
            + Integer.toHexString(through & 0xFFFFFF) + ", " + ratio + " times the brightness of "
            + Integer.toHexString(beside & 0xFFFFFF) + " beside it.");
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
        Vector3f light = ambient.diffuse(new Vector3f(1), (float) level / 15, new Vector3f());
        return 0.2126 * light.x + 0.7152 * light.y + 0.0722 * light.z;
    }

    private static int skyLevel(ClientGameTestContext context, BlockPos position) {
        return context.computeOnClient(client -> client.level.getBrightness(LightLayer.SKY, position));
    }

    /** The luminance in linear light, each channel decoded with the pack's 2.2 power. */
    private static double linear(int pixel) {
        return 0.2126 * SurfaceLight.linear((pixel >> 16 & 0xFF) / 255f)
            + 0.7152 * SurfaceLight.linear((pixel >> 8 & 0xFF) / 255f)
            + 0.0722 * SurfaceLight.linear((pixel & 0xFF) / 255f);
    }
}
