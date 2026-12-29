package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.AtmosphereDefinition;
import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.client.render.SkyScattering;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The sky the client draws is the one Bedrock's scattering paints, while the option is on.
 *
 * The test pack's whole-world atmosphere states a zenith of `[84, 134, 198]`, a horizon of
 * `#b9c6d8` at noon, a rayleigh strength of 8 and blend stops of 0, 0.5, 0.5 and 0.25, under a sun of
 * 80 lux whose orbit `lighting/global.json` tilts 12 degrees south. `SkyScatteringTest` works the
 * untilted noon through by hand. The tilt leaves the sun's cosine with straight up at cos 12 and with
 * the horizon to the north and south at plus and minus sin 12, so the rayleigh phase is
 * `(1 + cos^2 12) / 2`, 0.97839, of its peak overhead and `(1 + sin^2 12) / 2`, 0.52161, across.
 * Exposed by the middle grey over the log average of the sky straight up and at the four horizons,
 * held to Bedrock's top clamp, and shown through `generic`, that is sRGB (94, 152, 223) overhead and
 * (137, 165, 207) at the southern horizon the camera starts facing, which is the fog colour.
 * `tp:glade` names `tp:glade_atmospherics` and `tp:glade_lighting`, whose orbit is not tilted, so its
 * noon sky overhead is (112, 165, 224).
 *
 * Bedrock's own noon sky stands at a luminance of 0.33 on its screen, and its sky over a low sun keeps
 * an orange glow below the sun, (183, 120, 83) in its desert sunset, of a luminance of 0.24. At 11850,
 * where the sun has made 0.208 of its turn from noon and the keys are read, the test pack's sun is
 * down to 13 of its 80 lux, and the horizon below it has to be orange and lit.
 *
 * Early in the morning the sky straight up is read off the frame, with the option on and off, and
 * has to be the sky colour the camera reads in each case.
 *
 * The frame draws the scattering in every direction it looks. At noon the sky twelve degrees over
 * the northern horizon has to be the scattering's own colour there, a clear blue: Bedrock keeps its
 * low sky over the hills at (150, 169, 224), a blue at least 60 over the red, where Java's sky disc
 * fogs everything that low to its one fog colour. Over the low sun at 11850 the sky two degrees up,
 * fifteen degrees round from the sun, has to be the scattering's mie glow there, and warmer than the
 * same height on the far side. The test pack's mie lobe ends about eight degrees up. Under the Bedbug
 * Vibrant shader pack the sky toward the low sun is the scattering there as well.
 */
public final class SkyScatteringClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int CHANNEL_TOLERANCE = 2;
    private static final float SKY_DISC_HEIGHT = 16;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 minecraft:plains");
            world.getServer().runCommand("tick freeze");
            world.getServer().runCommand("time set noon");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.OFF);
            });
            context.waitTicks(5);

            int javaFog = attribute(context, EnvironmentAttributes.FOG_COLOR);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true));
            waitFor(context, EnvironmentAttributes.FOG_COLOR, 0x89a5cf, "the southern horizon at noon");
            waitFor(context, EnvironmentAttributes.SKY_COLOR, 0x5e98df, "the zenith at noon");
            Assert.that(!near(javaFog, 0x89a5cf), () -> "Java's own fog colour "
                + Integer.toHexString(javaFog) + " is already the scattered horizon.");
            int noon = attribute(context, EnvironmentAttributes.SKY_COLOR);
            Assert.that(luminance(noon) >= 0.27f && luminance(noon) <= 0.42f
                && (noon & 0xFF) > (noon >> 8 & 0xFF) && (noon >> 8 & 0xFF) > (noon >> 16 & 0xFF),
                () -> "the noon zenith " + Integer.toHexString(noon) + " is not a blue as bright as Bedrock's.");

            Vec3 eye = context.computeOnClient(client -> client.player.getEyePosition());
            float[] north = direction(180, 12);
            Stage.lookAt(context, eye.add(new Vec3(north[0], north[1], north[2]).scale(50)));
            context.waitTicks(3);
            int lowSky = centre(context);
            int lowScattered = context.computeOnClient(client -> scattered(client, north));
            Assert.that(near(lowSky, lowScattered), () -> "the noon sky twelve degrees over the north is drawn "
                + Integer.toHexString(lowSky & 0xFFFFFF) + " where the scattering paints "
                + Integer.toHexString(lowScattered) + ".");
            Assert.that((lowSky & 0xFF) - (lowSky >> 16 & 0xFF) >= 60, () -> "the noon sky twelve degrees over the "
                + "north is " + Integer.toHexString(lowSky & 0xFFFFFF) + ", greyer than Bedrock's low sky.");

            world.getServer().runCommand("time set 11850");
            context.waitTicks(3);
            float[] sunward = direction(105, 2);
            float[] away = direction(-75, 2);
            int glowPixel = look(context, eye, sunward);
            int glowScattered = context.computeOnClient(client -> scattered(client, sunward));
            int awayPixel = look(context, eye, away);
            Assert.that(near(glowPixel, glowScattered), () -> "the sky two degrees up toward the low sun is drawn "
                + Integer.toHexString(glowPixel & 0xFFFFFF) + " where the scattering paints "
                + Integer.toHexString(glowScattered) + ".");
            Assert.that(warmth(glowPixel) - warmth(awayPixel) >= 5, () -> "the sky two degrees up toward the low "
                + "sun is " + Integer.toHexString(glowPixel & 0xFFFFFF) + " and away from it "
                + Integer.toHexString(awayPixel & 0xFFFFFF) + ": the sun has no glow around it.");
            if (VibrantShaders.available()) {
                packedSky(context, eye, sunward, glowScattered);
            }
            int glow = attribute(context, EnvironmentAttributes.SUNRISE_SUNSET_COLOR);
            Assert.that(luminance(glow) >= 0.15f && (glow >> 16 & 0xFF) > (glow >> 8 & 0xFF)
                && (glow >> 8 & 0xFF) > (glow & 0xFF), () -> "the horizon below a low sun is "
                + Integer.toHexString(glow & 0xFFFFFF) + ", not a lit orange.");

            world.getServer().runCommand("time set 1000");
            Stage.lookAt(context, context.computeOnClient(client -> client.player.getEyePosition())
                .add(new Vec3(0.001, 50, 0)));
            context.waitTicks(3);
            int scatteredSky = attribute(context, EnvironmentAttributes.SKY_COLOR);
            int scatteredPixel = centre(context);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false));
            context.waitTicks(3);
            int javaSky = attribute(context, EnvironmentAttributes.SKY_COLOR);
            int javaOverhead = context.computeOnClient(client -> overhead(client, javaSky));
            int javaPixel = centre(context);
            Assert.that(!near(javaSky, scatteredSky), () -> "the morning sky is "
                + Integer.toHexString(scatteredSky) + " with the option on and off.");
            Assert.that(near(scatteredPixel, scatteredSky), () -> "the sky overhead is drawn "
                + Integer.toHexString(scatteredPixel) + " where the scattering paints "
                + Integer.toHexString(scatteredSky) + ".");
            Assert.that(near(javaPixel, javaOverhead), () -> "with the option off the sky overhead is drawn "
                + Integer.toHexString(javaPixel) + " where Java's sky colour is " + Integer.toHexString(javaSky)
                + ", fogged to " + Integer.toHexString(javaOverhead) + ".");

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true));
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 tp:glade");
            waitFor(context, EnvironmentAttributes.SKY_COLOR, 0x70a5e0, "the zenith of tp:glade at noon");

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false);
                client.options.cloudStatus().set(clouds);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");
        }
    }

    /**
     * The sky the Bedbug Vibrant pack draws toward the low sun, which has to be the scattering in that
     * direction too: Java's sky colour fogged toward the horizon, with Java's band over it, is not.
     */
    private static void packedSky(ClientGameTestContext context, Vec3 eye, float[] direction, int scattered) {
        try (VibrantShaders shaders = VibrantShaders.choose(context)) {
            int pixel = shaders.pixelAt(eye.add(new Vec3(direction[0], direction[1], direction[2]).scale(50)));
            Assert.that(near(pixel, scattered), () -> "under " + VibrantPack.NAME
                + " the sky two degrees up toward the low sun is drawn " + Integer.toHexString(pixel & 0xFFFFFF)
                + " where the scattering paints " + Integer.toHexString(scattered) + ".");
        }
    }

    private static void waitFor(ClientGameTestContext context, EnvironmentAttribute<?> attribute, int colour,
        String what) {
        Worlds.waitForClient(context, client -> near(read(client, attribute), colour), PATIENCE,
            () -> what + " is " + Integer.toHexString(read(Minecraft.getInstance(), attribute) & 0xFFFFFF)
                + " where the scattering paints " + Integer.toHexString(colour) + ".");
    }

    private static int attribute(ClientGameTestContext context, EnvironmentAttribute<?> attribute) {
        return context.computeOnClient(client -> read(client, attribute));
    }

    /** A colour attribute as the camera reads it, which 26.3 keeps as a vector of three or four channels. */
    private static int read(Minecraft client, EnvironmentAttribute<?> attribute) {
        Object value = Worlds.camera(client).attributeProbe().getValue(attribute, 0);
        //? if >=26.3 {
        /*if (value instanceof org.joml.Vector4fc colour) {
            return net.minecraft.util.ARGB.colorFromFloat(colour.w(), colour.x(), colour.y(), colour.z());
        }
        return net.minecraft.util.ARGB.colorFromVector3f((org.joml.Vector3fc) value);
        *///?} else {
        return (Integer) value;
        //?}
    }

    /**
     * The sky colour as the frame draws it straight up: the sky disc sixteen blocks overhead, fogged
     * toward the frame's fog colour by its distance over the sky's fog end, as `sky.fsh` does.
     */
    private static int overhead(Minecraft client, int sky) {
        net.minecraft.client.renderer.fog.FogData fog = Worlds.fog(client);
        float share = Math.min(SKY_DISC_HEIGHT / fog.skyEnd, 1) * fog.color.w();
        float[] fogged = {fog.color.x(), fog.color.y(), fog.color.z()};
        int drawn = 0;
        for (int channel = 0; channel < 3; channel++) {
            float own = (sky >> (16 - channel * 8) & 0xFF) / 255f;
            drawn |= Math.round((own + (fogged[channel] - own) * share) * 255) << (16 - channel * 8);
        }
        return drawn;
    }

    /**
     * The way to look in, of length one.
     *
     * @param bearing degrees from the south toward the west, as Java turns a camera's yaw
     * @param elevation degrees over the horizon
     */
    private static float[] direction(float bearing, float elevation) {
        double yaw = Math.toRadians(bearing);
        double pitch = Math.toRadians(elevation);
        return new float[] {(float) (-Math.sin(yaw) * Math.cos(pitch)), (float) Math.sin(pitch),
            (float) (Math.cos(yaw) * Math.cos(pitch))};
    }

    private static int look(ClientGameTestContext context, Vec3 eye, float[] direction) {
        Stage.lookAt(context, eye.add(new Vec3(direction[0], direction[1], direction[2]).scale(50)));
        context.waitTicks(3);
        return centre(context);
    }

    /** The colour the scattering paints in one direction around the camera, as sRGB. */
    private static int scattered(Minecraft client, float[] direction) {
        SkyScattering.Around around = SkyScattering.around(client.level, Worlds.camera(client), 0);
        float[] shown = AtmosphereDefinition.displayed(around.sky().scatter(direction).total(), around.exposure());
        return Math.round(shown[0] * 255) << 16 | Math.round(shown[1] * 255) << 8 | Math.round(shown[2] * 255);
    }

    /** How much redder than blue an sRGB colour is. */
    private static int warmth(int colour) {
        return (colour >> 16 & 0xFF) - (colour & 0xFF);
    }

    /** The linear luminance of an sRGB colour. */
    private static float luminance(int colour) {
        return 0.2126f * linear(colour >> 16 & 0xFF) + 0.7152f * linear(colour >> 8 & 0xFF)
            + 0.0722f * linear(colour & 0xFF);
    }

    private static float linear(int channel) {
        return Srgb.decode(channel / 255f);
    }

    private static boolean near(int found, int wanted) {
        return Math.abs((found >> 16 & 0xFF) - (wanted >> 16 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found >> 8 & 0xFF) - (wanted >> 8 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found & 0xFF) - (wanted & 0xFF)) <= CHANNEL_TOLERANCE;
    }

    /** The pixel in the middle of the last frame, read out of the main target. */
    private static int centre(ClientGameTestContext context) {
        AtomicInteger pixel = new AtomicInteger();
        AtomicBoolean read = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                pixel.set(image.getPixel(image.getWidth() / 2, image.getHeight() / 2));
            }
            read.set(true);
        }));
        context.waitFor(client -> read.get());
        return pixel.get();
    }
}
