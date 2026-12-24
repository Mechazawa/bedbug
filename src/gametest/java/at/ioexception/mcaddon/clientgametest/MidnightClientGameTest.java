package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
 *
 * Last, the player looks 45 degrees up to the north with Sky Scattering and Sun Shadows on, and the
 * frame is read in scene light before the colour grade. Bedrock's star adds its alpha, 178 to 254 out of
 * 255, times its star colour to the sky behind it (FINDINGS-RE sections 92.3 and 97): 0.5 at midnight,
 * 0.069 at 13000, and at midnight in rain 0.5 at a rain level of 0.1, 0.158 at 0.25 and nothing at 0.4.
 * Java's own star brightness is several times as much at 13000 and still draws stars at 0.4. Every pixel
 * brighter than the sky around it by a share of the faintest star is a star, and the middle one of them
 * lies within the range.
 */
public final class MidnightClientGameTest implements FabricClientGameTest {
    private static final float LEAST_HUE = 210;
    private static final float MOST_HUE = 228;
    private static final float ZENITH_HUE = hue(10, 12, 28);
    private static final float SKY_HUE_SPREAD = 20;
    private static final int STAR_LEAST = 178;
    private static final int STAR_MOST = 254;
    private static final int STAR_GAP = 3;
    private static final int LEAST_STARS = 5;
    private static final float STAR_TOLERANCE = 0.05f;
    private static final float MIDNIGHT_STARS = 0.5f;
    private static final float DUSK_STARS = 0.0689f;
    private static final float LIGHT_RAIN = 0.1f;
    private static final float HEAVIER_RAIN = 0.25f;
    private static final float HEAVIER_RAIN_STARS = 0.1582f;
    private static final float STARLESS_RAIN = 0.4f;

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

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
            });
            // A desert, so light rain draws no drops across the stars.
            world.getServer().runCommand("fillbiome -24 100 -24 24 150 24 minecraft:desert");
            world.getServer().runCommand("tp @a ~ ~ ~ 180 -45");
            stars(context, MIDNIGHT_STARS);
            context.runOnClient(client -> client.level.setRainLevel(LIGHT_RAIN));
            stars(context, MIDNIGHT_STARS);
            context.runOnClient(client -> client.level.setRainLevel(HEAVIER_RAIN));
            stars(context, HEAVIER_RAIN_STARS);
            context.runOnClient(client -> client.level.setRainLevel(STARLESS_RAIN));
            noStars(context);
            context.runOnClient(client -> client.level.setRainLevel(0));
            world.getServer().runCommand("time set 13000");
            stars(context, DUSK_STARS);
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
            });

            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> Platform.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    /**
     * Asserts the stars of the next frame are Bedrock's: the middle star pixel lies between the faintest
     * and the brightest star.
     */
    private static void stars(ClientGameTestContext context, float brightness) {
        float faintest = STAR_LEAST / 255f * brightness;
        float brightest = STAR_MOST / 255f * brightness;
        List<Float> excess = starPixels(context, faintest / 3);
        Assert.that(excess.size() >= LEAST_STARS, () -> "only " + excess.size() + " pixels of the night sky"
            + " stand over the sky around them by a third of the faintest star, " + faintest + ".");
        float middle = excess.get(excess.size() / 2);
        Assert.that(middle >= faintest * (1 - STAR_TOLERANCE) && middle <= brightest * (1 + STAR_TOLERANCE),
            () -> "the middle star pixel holds " + middle + " over the sky in scene light, where Bedrock's stars"
                + " hold " + faintest + " to " + brightest + ".");
    }

    /** Asserts the next frame holds no star, down to a third of the faintest one at 13000. */
    private static void noStars(ClientGameTestContext context) {
        List<Float> excess = starPixels(context, STAR_LEAST / 255f * DUSK_STARS / 3);
        Assert.that(excess.size() < LEAST_STARS, () -> excess.size() + " pixels of the sky stand over the sky"
            + " around them in rain that hides every star in Bedrock.");
    }

    /**
     * The green light each pixel of the next frame holds over the mean of the four pixels three away from
     * it, wherever that is more than `least`, in ascending order.
     */
    private static List<Float> starPixels(ClientGameTestContext context, float least) {
        context.waitTicks(10);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        List<Float> excess = new ArrayList<>();
        for (int down = STAR_GAP; down < frame.height() - STAR_GAP; down++) {
            for (int across = STAR_GAP; across < frame.width() - STAR_GAP; across++) {
                float around = (frame.sceneAt(across - STAR_GAP, down)[1] + frame.sceneAt(across + STAR_GAP, down)[1]
                    + frame.sceneAt(across, down - STAR_GAP)[1] + frame.sceneAt(across, down + STAR_GAP)[1]) / 4;
                float over = frame.sceneAt(across, down)[1] - around;
                if (over > least) excess.add(over);
            }
        }
        Collections.sort(excess);
        return excess;
    }

    /** The hue in degrees, red at nought, of a colour with a blue channel at least its others. */
    private static float hue(int red, int green, int blue) {
        int least = Math.min(red, green);
        return blue == least ? 0 : 240 + 60f * (red - green) / (blue - least);
    }
}
