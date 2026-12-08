package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;


/**
 * Bedbug Vibrant lights a pack's block by its texture set.
 *
 * `tp:tilt` is a grey cube whose normal map turns every texel 70 degrees from its face. Its top face
 * at noon faces the sun, so with PBR on the mapped normal takes most of the sunlight off it, where
 * Java's colours and a block of the game's own, which has no texture set, keep their brightness.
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
            context.runOnClient(client -> {
                VibrantVisuals.PBR.option.set(false);
                Platform.hideHud(client, false);
            });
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
}
