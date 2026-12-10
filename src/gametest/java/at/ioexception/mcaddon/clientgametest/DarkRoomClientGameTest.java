package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant draws a closed room no light reaches as dark as Bedrock does.
 *
 * The player stands in a closed room of stone at noon with Sun Shadows and PBR on. Only the ambient
 * floor of 0.02 lux lights it, and the frame's exposure lifts it from the histogram's floor, as
 * Bedrock's does. Bedrock 1.26.65.1 shows the floor of such a room at about 28 in each channel; the
 * floor here shows between {@link #LEAST} and {@link #MOST} of that in linear light. The pack once
 * handed its lit frame on with a 2.2 power that the exposure read as sRGB, which raised a pixel this
 * dark twelvefold before the exposure, and the floor showed at 47; and once handed on its linear light
 * as it stood, which the grade read as 0.4 of Bedrock's lux, and the floor showed at 7.
 *
 * The floor six blocks off is no brighter than the floor at the player's feet: Bedrock lays no fog
 * that near, and Java's environmental fog at its defaults, a hundredth of the fog colour every ten
 * blocks, once showed there as a blue haze the exposure lifted.
 */
public final class DarkRoomClientGameTest implements FabricClientGameTest {
    private static final float BEDROCK_FLOOR = Srgb.decode(28 / 255f);
    private static final float LEAST = 0.33f;
    private static final float MOST = 1.6f;
    /** Two steps of an eight bit channel, for rounding and the texture's own grain. */
    private static final int CHANNEL_TOLERANCE = 2;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> Platform.hideHud(client, true));
            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 7) + " 6 minecraft:stone hollow");
            world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 4.5");
            context.waitFor(client -> client.player.getY() == floor + 1);
            Worlds.waitForChunks(world);
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                VibrantParts.set(VibrantVisuals.PBR, true);
            });

            int near = shaders.pixelAt(new Vec3(0.5, floor + 1, 2.5));
            int far = shaders.pixelAt(new Vec3(0.5, floor + 1, -3.5));
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.PBR, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 7) + " 6 minecraft:air");
            world.getServer().runCommand("gamerule advance_time true");

            float share = luminance(near) / BEDROCK_FLOOR;
            Assert.that(share >= LEAST && share <= MOST, () -> "a closed room's floor lit by the ambient floor"
                + " alone is "
                + Integer.toHexString(near & 0xFFFFFF) + ", " + share + " of Bedrock's in linear light.");
            for (int shift = 0; shift <= 16; shift += 8) {
                int nearChannel = near >> shift & 0xFF;
                int farChannel = far >> shift & 0xFF;
                Assert.that(farChannel <= nearChannel + CHANNEL_TOLERANCE, () -> "a closed room's floor six blocks"
                    + " off is "
                    + Integer.toHexString(far & 0xFFFFFF) + " against " + Integer.toHexString(near & 0xFFFFFF)
                    + " at the player's feet: a haze lies over it.");
            }
        }
    }

    private static float luminance(int pixel) {
        return 0.2126f * Srgb.decode((pixel >> 16 & 0xFF) / 255f) + 0.7152f * Srgb.decode((pixel >> 8 & 0xFF) / 255f)
            + 0.0722f * Srgb.decode((pixel & 0xFF) / 255f);
    }
}
