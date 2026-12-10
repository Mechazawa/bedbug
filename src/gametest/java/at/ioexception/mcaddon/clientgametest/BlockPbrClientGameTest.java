package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.SurfaceShading;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;


/**
 * Bedbug Vibrant lights a pack's block by its texture set.
 *
 * `tp:tilt` is a grey cube whose normal map turns every texel 70 degrees from its face. Its top face
 * at noon faces the sun, so with PBR on the mapped normal takes most of the sunlight off it, where
 * Java's colours keep its brightness. A block of the game's own, white concrete, has no texture set,
 * so with PBR on it is a rough dielectric lit by the sun and Bedrock's sky ambient, its albedo read
 * off Java's colours, as {@link SurfaceLight} works it out.
 *
 * Then the player stands in a closed room in front of a wall of `tp:gloss`, a smooth stone that is no
 * metal, with a niche in it and a light block at its mouth. No sky light reaches the niche, so its
 * side faces, seen at a grazing angle, reflect no sky, and are no brighter than the wall around it.
 */
public final class BlockPbrClientGameTest implements FabricClientGameTest {
    /**
     * A face turned 70 degrees from a sun near the zenith keeps under this share of its light against
     * flat concrete. Bedrock's sky ambient, at noon nearly as strong as the sun, lights it from all
     * round, and the exposed frame keeps three quarters of the stops between the two.
     */
    private static final double TILTED = 0.95;
    /** The share a channel of the concrete may miss by in linear light: eight bit channels, a filtered lightmap. */
    private static final double PLAIN_TOLERANCE = 0.06;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("setblock 0 " + (Stage.FLOOR + 1) + " 2 tp:tilt");
            world.getServer().runCommand("setblock 2 " + (Stage.FLOOR + 1) + " 2 minecraft:white_concrete");
            context.runOnClient(client -> Platform.hideHud(client, true));
            Worlds.waitForChunks(world);
            Vec3 tilt = new Vec3(0.5, Stage.FLOOR + 2, 2.5);
            Vec3 plain = new Vec3(2.5, Stage.FLOOR + 2, 2.5);

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));
            double tiltOff = VibrantShaders.luminance(shaders.pixelAt(tilt));
            int plainOff = shaders.pixelAt(plain);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            double tiltOn = VibrantShaders.luminance(shaders.pixelAt(tilt));
            int plainOn = shaders.pixelAt(plain);
            Vector3f plainWanted = litConcrete(context, plainOff, plain);
            glow(context, world, shaders);
            niche(context, world, shaders);
            world.getServer().runCommand("gamerule advance_time true");

            // PBR exposes the frame, so the tilted face is weighed against the concrete beside it.
            double tiltShare = tiltOn / VibrantShaders.luminance(plainOn);
            double javaShare = tiltOff / VibrantShaders.luminance(plainOff);
            Assert.that(tiltShare < javaShare * TILTED, () -> "with PBR on tp:tilt's top face is " + tiltShare
                + " of the concrete's brightness against " + javaShare + " in Java's colours, though its normal"
                + " map turns it from the sun.");
            Vector3f plainSeen = linear(plainOn);
            for (int channel = 0; channel < 3; channel++) {
                int at = channel;
                Assert.near(plainSeen.get(at) / plainWanted.get(at), 1, PLAIN_TOLERANCE, "channel " + at + " of white"
                    + " concrete, which has no texture set, with PBR on (" + Integer.toHexString(plainOn & 0xFFFFFF)
                    + ", " + Integer.toHexString(plainOff & 0xFFFFFF) + " in Java's colours), over the " + plainWanted
                    + " SurfaceLight works out");
            }
        }
    }

    /**
     * `tp:glow` is an orange block that glows at full strength and `tp:dull` is the same orange with no
     * emission, so what the first shows over the second is the glow alone. That is the albedo mixed
     * toward its luminance by the whole-world lighting's desaturation of 0.15, as {@link SurfaceLight}
     * works it out, which has a different green over red than the albedo itself.
     */
    private static void glow(ClientGameTestContext context, TestSingleplayerContext world, VibrantShaders shaders) {
        world.getServer().runCommand("setblock 4 " + (Stage.FLOOR + 1) + " 2 tp:glow");
        world.getServer().runCommand("setblock 6 " + (Stage.FLOOR + 1) + " 2 tp:dull");
        Worlds.waitForChunks(world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
        Vector3f lit = linear(shaders.pixelAt(new Vec3(4.5, Stage.FLOOR + 2, 2.5)));
        Vector3f unlit = linear(shaders.pixelAt(new Vec3(6.5, Stage.FLOOR + 2, 2.5)));
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));

        Vector3f albedo = new Vector3f(SurfaceLight.linear(160 / 255f), SurfaceLight.linear(80 / 255f),
            SurfaceLight.linear(20 / 255f));
        float emissive = 254 / 255f;
        Vector3f wanted = SurfaceLight.emission(albedo, emissive, 0.15f);
        Vector3f plain = SurfaceLight.emission(albedo, emissive, 0);
        Vector3f seen = lit.sub(unlit);
        Assert.that(wanted.y / wanted.x / (plain.y / plain.x) > 1.2, () -> "a desaturation of 0.15 barely moves the"
            + " green over red of tp:glow, which tells nothing apart.");
        Assert.near(seen.y / seen.x / (wanted.y / wanted.x), 1, 0.1, "the green over the red that tp:glow shows"
            + " over tp:dull under Bedbug Vibrant with PBR on, over the " + wanted.y / wanted.x + " SurfaceLight"
            + " works out with the emissive desaturation (" + plain.y / plain.x + " with none; seen " + seen + ")");
        // PBR exposes the frame, whose local term keeps three quarters of the stops between the glowing
        // block and its surroundings, so the glow's strength is held to a fifth.
        Assert.near(seen.x / wanted.x, 1, 0.2, "the red that tp:glow shows over tp:dull under Bedbug Vibrant"
            + " with PBR on (seen " + seen + ", wanted " + wanted + ")");
    }

    /**
     * What white concrete's top face at `point` shows with PBR on: a rough dielectric whose albedo is
     * Java's colour over Java's light map at full sky, lit at noon under the open sky.
     */
    private static Vector3f litConcrete(ClientGameTestContext context, int javaPixel, Vec3 point) {
        SurfaceLight.Light around = SurfaceShadingClientGameTest.around(context);
        Vector3f albedo = linear(javaPixel).div(around.fullSky());
        Vec3 eye = context.computeOnClient(client -> client.player.getEyePosition());
        Vector3f view = new Vector3f((float) (eye.x - point.x), (float) (eye.y - point.y), (float) (eye.z - point.z))
            .normalize();
        Vector3f light = SurfaceLight.lightDirection(context.computeOnClient(client -> SurfaceShading.sunAngle()));
        return SurfaceLight.shade(albedo, new Vector3f(0, 1, 0), view, light, 0, 0, 1, around, 0);
    }

    private static Vector3f linear(int pixel) {
        return new Vector3f(SurfaceLight.linear((pixel >> 16 & 0xFF) / 255f),
            SurfaceLight.linear((pixel >> 8 & 0xFF) / 255f), SurfaceLight.linear((pixel & 0xFF) / 255f));
    }

    private static void niche(ClientGameTestContext context, TestSingleplayerContext world, VibrantShaders shaders) {
        int floor = Stage.FLOOR + 1;
        world.getServer().runCommand("fill -4 " + floor + " -7 4 " + (floor + 6) + " 3 minecraft:stone hollow");
        world.getServer().runCommand("fill -3 " + (floor + 1) + " -6 3 " + (floor + 5) + " -5 tp:gloss");
        world.getServer().runCommand("fill 0 " + (floor + 2) + " -5 0 " + (floor + 3) + " -5 minecraft:air");
        world.getServer().runCommand("setblock 0 " + (floor + 2) + " -4 minecraft:light");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 1.5");
        context.waitFor(client -> client.player.getZ() == 1.5);
        Worlds.waitForChunks(world);
        Vec3 inner = new Vec3(0.01, floor + 2.5, -4.6);
        Vec3 outer = new Vec3(1.5, floor + 2.5, -4);

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
        double innerOn = VibrantShaders.luminance(shaders.pixelAt(inner));
        double outerOn = VibrantShaders.luminance(shaders.pixelAt(outer));
        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.PBR, false);
            Platform.hideHud(client, false);
        });
        world.getServer().runCommand("fill -4 " + floor + " -7 4 " + (floor + 6) + " 3 minecraft:air");

        Assert.that(innerOn <= outerOn, () -> "with PBR on the side of a niche in tp:gloss is " + innerOn
            + " bright against " + outerOn + " for the wall around it, though no sky light reaches it.");
    }
}
