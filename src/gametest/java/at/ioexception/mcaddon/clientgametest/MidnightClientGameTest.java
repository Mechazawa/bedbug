package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant lights the world at midnight in the hue of Bedrock's moon.
 *
 * The player looks down at white concrete in the open at midnight, the moon overhead, with Sun
 * Shadows on and the test pack's `minecraft:default_lighting`, whose moon is #8fa8ff. Bedrock lights
 * the top face by that moon and its sky ambient (0.473, 0.656, 1), both blues with more green than
 * red, so the face's hue lies between {@link #LEAST_HUE} and {@link #MOST_HUE}. Java's night sky
 * light, #7a7aff, has as much red as green, which turns every lit colour toward violet: lit by it the
 * face shows a hue of about 235, and a pink cherry leaf shows purple. Lit by the moon's hue it shows
 * about 219.
 *
 * Then the player looks straight up with Sky Scattering on, and the sky's hue lies within
 * {@link #SKY_HUE_SPREAD} degrees of the test pack's midnight zenith colour, (10, 12, 28).
 */
public final class MidnightClientGameTest implements FabricClientGameTest {
    private static final float LEAST_HUE = 210;
    private static final float MOST_HUE = 228;
    private static final float ZENITH_HUE = hue(10, 12, 28);
    private static final float SKY_HUE_SPREAD = 20;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set midnight");
            context.runOnClient(client -> Platform.hideHud(client, true));
            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -1 " + Stage.FLOOR + " 2 1 " + Stage.FLOOR + " 4"
                + " minecraft:white_concrete");
            context.waitTicks(10);

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            int face = shaders.pixelAt(new Vec3(0.5, floor, 3.5));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
            float faceHue = hue(face >> 16 & 0xFF, face >> 8 & 0xFF, face & 0xFF);
            Assert.that(faceHue >= LEAST_HUE && faceHue <= MOST_HUE, () -> "with Sun Shadows on white concrete under"
                + " the midnight moon is " + Integer.toHexString(face & 0xFFFFFF) + ", a hue of " + faceHue + ".");

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true));
            int sky = shaders.pixelAt(new Vec3(0.5, floor + 100, 0.5));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false));
            float skyHue = hue(sky >> 16 & 0xFF, sky >> 8 & 0xFF, sky & 0xFF);
            Assert.that(Math.abs(skyHue - ZENITH_HUE) <= SKY_HUE_SPREAD, () -> "with Sky Scattering on the midnight"
                + " sky overhead is " + Integer.toHexString(sky & 0xFFFFFF) + ", a hue of " + skyHue + " against the"
                + " zenith colour's " + ZENITH_HUE + ".");

            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> Platform.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    /** The hue in degrees, red at nought, of a colour with a blue channel at least its others. */
    private static float hue(int red, int green, int blue) {
        int least = Math.min(red, green);
        return blue == least ? 0 : 240 + 60f * (red - green) / (blue - least);
    }
}
