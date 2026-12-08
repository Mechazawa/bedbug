package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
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
 * Java's colours and a block of the game's own, which has no texture set, keep their brightness.
 *
 * Then the player stands in a closed room in front of a wall of `tp:gloss`, a smooth stone that is no
 * metal, with a niche in it and a light block at its mouth. No sky light reaches the niche, so its
 * side faces, seen at a grazing angle, reflect no sky, and are no brighter than the wall around it.
 */
public final class BlockPbrClientGameTest implements FabricClientGameTest {
    /** A face turned 70 degrees from a sun near the zenith keeps well under nine tenths of its light. */
    private static final double TILTED = 0.9;
    /** Four steps of an eight bit channel, for the specular term Java's colours have no share of. */
    private static final int PLAIN_TOLERANCE = 4;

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

            context.runOnClient(client -> VibrantVisuals.PBR.option.set(false));
            double tiltOff = VibrantShaders.luminance(shaders.pixelAt(tilt));
            int plainOff = shaders.pixelAt(plain);
            context.runOnClient(client -> VibrantVisuals.PBR.option.set(true));
            double tiltOn = VibrantShaders.luminance(shaders.pixelAt(tilt));
            int plainOn = shaders.pixelAt(plain);
            glow(context, world, shaders);
            niche(context, world, shaders);
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(tiltOn < tiltOff * TILTED, () -> "with PBR on tp:tilt's top face is " + tiltOn
                + " bright against " + tiltOff + " in Java's colours, though its normal map turns it from the sun.");
            for (int shift = 0; shift <= 16; shift += 8) {
                int channelOff = plainOff >> shift & 0xFF;
                int channelOn = plainOn >> shift & 0xFF;
                Assert.that(Math.abs(channelOn - channelOff) <= PLAIN_TOLERANCE, () -> "with PBR on white concrete,"
                    + " which has no texture set, is " + Integer.toHexString(plainOn & 0xFFFFFF) + " against "
                    + Integer.toHexString(plainOff & 0xFFFFFF) + " in Java's colours.");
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
        context.runOnClient(client -> VibrantVisuals.PBR.option.set(true));
        Vector3f lit = linear(shaders.pixelAt(new Vec3(4.5, Stage.FLOOR + 2, 2.5)));
        Vector3f unlit = linear(shaders.pixelAt(new Vec3(6.5, Stage.FLOOR + 2, 2.5)));
        context.runOnClient(client -> VibrantVisuals.PBR.option.set(false));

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
        Assert.near(seen.x / wanted.x, 1, 0.1, "the red that tp:glow shows over tp:dull under Bedbug Vibrant"
            + " with PBR on (seen " + seen + ", wanted " + wanted + ")");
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

        context.runOnClient(client -> VibrantVisuals.PBR.option.set(true));
        double innerOn = VibrantShaders.luminance(shaders.pixelAt(inner));
        double outerOn = VibrantShaders.luminance(shaders.pixelAt(outer));
        context.runOnClient(client -> {
            VibrantVisuals.PBR.option.set(false);
            Platform.hideHud(client, false);
        });
        world.getServer().runCommand("fill -4 " + floor + " -7 4 " + (floor + 6) + " 3 minecraft:air");

        Assert.that(innerOn <= outerOn, () -> "with PBR on the side of a niche in tp:gloss is " + innerOn
            + " bright against " + outerOn + " for the wall around it, though no sky light reaches it.");
    }
}
