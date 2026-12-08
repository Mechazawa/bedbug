package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.SurfaceShading;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;


/**
 * Bedbug Vibrant casts the sun's shadow on the ground and through the volumetric air.
 *
 * At noon a three by three platform twelve blocks over the stage shades the ground below it. With
 * Sun Shadows on the ground there keeps only the ambient share of Bedrock's lighting, so its
 * brightness against sunlit ground falls far below what Java's own colours give it, where only the
 * sky light under the platform is a little lower.
 *
 * Then the player pushes `tp:haze` and looks south through it at a wall of black concrete, whose
 * pixel is nothing but the light the air scatters. A ceiling between them and the wall puts the air
 * on the way in shadow: with Sun Shadows on the wall's pixel loses the sunlight that air scattered,
 * and with it off the ceiling changes nothing, as the air is then lit everywhere.
 */
public final class SunShadowsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int WALL = 30;
    /**
     * Shaded ground keeps Bedrock's ambient share of 0.4 in linear light, about 0.66 once encoded, of
     * the brightness sunlit ground has, where Java's colours keep nearly all of it.
     */
    private static final double SHADED = 0.8;
    /** Two steps of an eight bit channel, for rounding and the ordered steps of the march. */
    private static final int CHANNEL_TOLERANCE = 2;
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

        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(false));
        double javaRatio = VibrantShaders.luminance(shaders.pixelAt(shaded))
            / VibrantShaders.luminance(shaders.pixelAt(sunlit));
        context.runOnClient(client -> VibrantVisuals.SUN_SHADOWS.option.set(true));
        double shadowRatio = VibrantShaders.luminance(shaders.pixelAt(shaded))
            / VibrantShaders.luminance(shaders.pixelAt(sunlit));

        Assert.that(shadowRatio < javaRatio * SHADED, () -> "with Sun Shadows on the ground under the platform is "
            + shadowRatio + " of the sunlit ground's brightness, against " + javaRatio + " in Java's colours.");
        world.getServer().runCommand("fill -1 " + top + " -1 1 " + top + " 1 minecraft:air");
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

        Assert.that(Math.abs(openWithout - roofedWithout) <= CHANNEL_TOLERANCE, () -> "with Sun Shadows off a"
            + " ceiling over the air turned the wall's red from " + openWithout + " to " + roofedWithout + ".");
        Assert.that(openWith - roofedWith >= SHAFT_LOSS, () -> "with Sun Shadows on a ceiling over the air turned"
            + " the wall's red only from " + openWith + " to " + roofedWith + ".");
    }
}
