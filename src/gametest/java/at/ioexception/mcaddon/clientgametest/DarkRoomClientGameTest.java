package at.ioexception.mcaddon.clientgametest;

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
 * Bedrock's does. Bedrock 1.26.65.1 shows the floor of such a room at about 28 in each channel under
 * Mojang's own colour grading, and so does Bedbug in the same room of the Bedrock pairs. Here no grade
 * is drawn, only the exposure and `generic`, which shows the room's floor brighter, about 42, so the
 * floor here shows within a stop and a half of Bedrock's in linear light, between {@link #LEAST} and
 * {@link #MOST} of it. The exposure climbs toward a dark frame a stop a second, so the floor is read
 * once it has climbed, which a read within a few seconds misses by half. The pack once
 * handed its lit frame on with a 2.2 power that the exposure read as sRGB, which raised a pixel this
 * dark twelvefold before the exposure, and the floor showed at 47; and once handed on its linear light
 * as it stood, which the grade read as 0.4 of Bedrock's lux, and the floor showed at 7.
 *
 * The floor six blocks off is no bluer than the floor at the player's feet and at most
 * {@link #FARTHER} as bright in linear light, which the local exposure of a view centred on it allows:
 * Bedrock lays no fog that near, and Java's environmental fog at its defaults, a hundredth of the fog
 * colour every ten blocks, once showed there as a blue haze the exposure lifted.
 */
public final class DarkRoomClientGameTest implements FabricClientGameTest {
    /** Bedrock's frame leaves with the plain 2.2 power, as a tone mapped frame here does. */
    private static final double BEDROCK_FLOOR = Math.pow(28 / 255.0, 2.2);
    private static final float LEAST = 0.35f;
    private static final float MOST = 2.83f;
    /** Two steps of an eight bit channel, for rounding and the texture's own grain. */
    private static final int CHANNEL_TOLERANCE = 2;
    private static final double FARTHER = 1.3;
    private static final int EXPOSURE_TICKS = 240;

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
            // Bedrock's exposure climbs a stop a second toward a dark frame, and this frame sits seven stops
            // under the top clamp, so the reads wait until it has climbed all the way.
            Stage.lookAt(context, new Vec3(0.5, floor + 1, 2.5));
            context.waitTicks(EXPOSURE_TICKS);

            int near = shaders.pixelAt(new Vec3(0.5, floor + 1, 2.5));
            int far = shaders.pixelAt(new Vec3(0.5, floor + 1, -3.5));
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.PBR, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 7) + " 6 minecraft:air");
            world.getServer().runCommand("gamerule advance_time true");

            double share = VibrantShaders.linearLuminance(near, true) / BEDROCK_FLOOR;
            Assert.that(share >= LEAST && share <= MOST, () -> "a closed room's floor lit by the ambient floor"
                + " alone is "
                + Integer.toHexString(near & 0xFFFFFF) + ", " + share + " of Bedrock's in linear light.");
            int nearBlue = (near & 0xFF) - (near >> 16 & 0xFF);
            int farBlue = (far & 0xFF) - (far >> 16 & 0xFF);
            double brighter = VibrantShaders.linearLuminance(far, true) / VibrantShaders.linearLuminance(near, true);
            Assert.that(farBlue <= nearBlue + CHANNEL_TOLERANCE && brighter <= FARTHER, () -> "a closed room's"
                + " floor six blocks off is " + Integer.toHexString(far & 0xFFFFFF) + " against "
                + Integer.toHexString(near & 0xFFFFFF) + " at the player's feet: a haze lies over it.");
        }
    }

}
