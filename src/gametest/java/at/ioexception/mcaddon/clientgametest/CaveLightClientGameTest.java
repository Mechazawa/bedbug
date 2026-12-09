package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant lights a cave the way Bedrock does, through a shaft in its roof at noon.
 *
 * The cave is a closed room of white concrete on the stage, 11 blocks wide and 10 high, with a three
 * by three shaft in its roof over z = -11 to -9 and its north wall under the shaft's edge. Bedrock's
 * sky ambient falls with the fifth power of the sky light, so with Sun Shadows on, a point of that wall
 * four blocks along from the light shining down the shaft keeps that power of its sky level's share
 * of the brightness the point in the light has. Neither faces the sun, so the ambient light is all
 * either takes. Java's light map falls far less, and lights a place no light reaches as well, which
 * leaves a cave lit.
 */
public final class CaveLightClientGameTest implements FabricClientGameTest {
    private static final int TOP = Stage.FLOOR + 11;
    private static final int SHAFT_NORTH = -11;
    private static final int SHAFT_SOUTH = -9;
    private static final int FAR_WALL = -24;
    /** A fifth power read off an eight bit channel holds to a quarter either way. */
    private static final double FALLOFF_TOLERANCE = 0.25;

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

            context.runOnClient(client -> {
                VibrantVisuals.SUN_SHADOWS.option.set(false);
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
        context.waitTicks(10);
        int height = Stage.FLOOR + 4;
        Vec3 inLight = new Vec3(0.5, height + 0.5, SHAFT_NORTH);
        Vec3 aside = new Vec3(-3.5, height + 0.5, SHAFT_NORTH);
        int lightLevel = skyLevel(context, BlockPos.containing(inLight.x, inLight.y, inLight.z + 0.5));
        int asideLevel = skyLevel(context, BlockPos.containing(aside.x, aside.y, aside.z + 0.5));
        double expected = Math.pow(asideLevel / (double) lightLevel, 5);
        double ratio = linear(shaders.pixelAt(aside)) / linear(shaders.pixelAt(inLight));
        Assert.that(Math.abs(ratio / expected - 1) <= FALLOFF_TOLERANCE, () -> "with Sun Shadows on a wall at sky"
            + " light " + asideLevel + " is " + ratio + " of the brightness of the wall at sky light " + lightLevel
            + ", against Bedrock's " + expected + ".");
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

    private static int skyLevel(ClientGameTestContext context, BlockPos position) {
        return context.computeOnClient(client -> client.level.getBrightness(LightLayer.SKY, position));
    }

    /** The luminance in linear light, each channel decoded with the pack's 2.2 power. */
    private static double linear(int pixel) {
        return 0.2126 * Math.pow((pixel >> 16 & 0xFF) / 255.0, 2.2) + 0.7152 * Math.pow((pixel >> 8 & 0xFF) / 255.0, 2.2)
            + 0.0722 * Math.pow((pixel & 0xFF) / 255.0, 2.2);
    }
}
