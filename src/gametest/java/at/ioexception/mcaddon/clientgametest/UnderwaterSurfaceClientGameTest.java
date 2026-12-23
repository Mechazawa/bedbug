package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.UnderwaterSky;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant draws what lies under water as Bedrock does with the camera in water: fogged by the
 * water fog's distances toward the sky Bedrock swaps in under water, and the surface seen from below
 * reflecting the pool as the frame shows it.
 *
 * A spectator floats just under the surface of a pool of shroomlight flooded to its rim, under the
 * open sky, facing the pool's end wall two and a half blocks off, once the sky's colour under water has
 * settled. The test pack's water is murky, so everything is read within a few blocks, and the pool
 * glows so that the share of it the surface reflects stands several steps of eight bits clear of the
 * probe wherever the reflection lands in it: red concrete lit by the teal sky under water reflects one
 * or two, and with only the end wall glowing the reflection on the cluster's runners showed none of its
 * orange.
 *
 * The wall is read with `tp:dusk` pushed, whose water fog ends at 32 blocks, and with `tp:silt`,
 * whose water fog ends at 2 blocks and states a red fog colour Bedrock does not read: the nearer end
 * fogs the wall toward the teal sky under water, so it is less red. The surface a block and a half
 * ahead is then seen from below at a low angle, past Snell's window, where nothing comes through it.
 * Under High its reflection finds the wall just below it, so it is redder than under Low, which
 * reflects the sky probe alone. That reflection is the wall as the frame shows it, fogged and dimmed
 * by the water, so it adds only a share of the red the wall shows seen directly.
 */
public final class UnderwaterSurfaceClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    /** How much redder the surface seen from below is under High than under Low, in steps of eight bits. */
    private static final int REFLECTED = 2;
    /** The most of the wall's own red, in linear light, that the surface's reflection may add. */
    private static final double REFLECTED_SHARE = 0.25;
    /** How much less red the wall is under the nearer water fog, in steps of eight bits. */
    private static final int FOGGED = 6;
    /** The shader pack's clock while the surface is read. */
    private static final float PINNED_SECONDS = 10;
    /** The spectator's feet, so its eyes stand 0.3 blocks under the surface. */
    private static final double FEET = FLOOR + 0.88 - 0.3 - 1.62;
    /** Ticks for the sky's colour under water to settle once the eyes are under (`UnderwaterSky`). */
    private static final int UNDER_WATER_TICKS = 16 * 20;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("fillbiome 28 100 -16 56 136 16 minecraft:plains");
            world.getServer().runCommand("fill 30 " + (FLOOR - 5) + " -12 52 " + FLOOR + " 12 minecraft:shroomlight");
            world.getServer().runCommand("fill 31 " + (FLOOR - 4) + " -11 51 " + FLOOR + " 9 minecraft:water");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, true);
                Platform.hideHud(client, true);
            });
            world.getServer().runCommand("tp @a 41.5 " + FEET + " 7.5");
            context.waitFor(client -> client.player.getZ() == 7.5);
            Worlds.waitForChunks(world);
            // The sky's colour under water eases by the seconds the frames draw, so how far it has come
            // depends on the renderer's pace until it settles.
            Worlds.waitForClient(context, client -> UnderwaterSky.settled(), UNDER_WATER_TICKS,
                () -> "the sky's colour under water never settled.");

            Vec3 wall = new Vec3(41.5, FLOOR + 0.6, 9.95);
            world.getServer().runCommand("bedrock fog @a push tp:dusk far");
            context.waitTicks(10);
            int farFog = shaders.pixelAt(wall);
            world.getServer().runCommand("bedrock fog @a push tp:silt near");
            context.waitTicks(10);
            int nearFog = shaders.pixelAt(wall);
            world.getServer().runCommand("bedrock fog @a pop near");
            world.getServer().runCommand("bedrock fog @a pop far");

            // The waves are held still, so both reads see the same surface.
            VibrantShaders.pinnedSeconds = PINNED_SECONDS;
            Vec3 surface = new Vec3(41.5, FLOOR + 0.88, 9.0);
            context.runOnClient(client -> Reflections.OPTION.set(Reflections.LOW));
            int probeOnly = shaders.pixelAt(surface);
            context.runOnClient(client -> Reflections.OPTION.set(Reflections.HIGH));
            int reflecting = shaders.pixelAt(surface);
            int wallSeen = shaders.pixelAt(wall);
            VibrantShaders.pinnedSeconds = Float.NaN;

            context.runOnClient(client -> {
                Reflections.OPTION.set(Reflections.ULTRA);
                VibrantParts.set(VibrantVisuals.WATER, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Assert.that(red(farFog) - red(nearFog) >= FOGGED, () -> "under water a glowing wall 2.5 blocks off is "
                + Integer.toHexString(nearFog & 0xFFFFFF) + " with a red water fog ending at 2 blocks and "
                + Integer.toHexString(farFog & 0xFFFFFF) + " with one ending at 32, though the nearer end fogs it"
                + " further toward the teal sky under water.");
            Assert.that(red(reflecting) - red(probeOnly) >= REFLECTED, () -> "the surface seen from below is "
                + Integer.toHexString(reflecting & 0xFFFFFF) + " under High and " + Integer.toHexString(probeOnly
                & 0xFFFFFF) + " under Low, though under High it reflects the glowing pool under it.");
            double added = linearRed(reflecting) - linearRed(probeOnly);
            Assert.that(added <= linearRed(wallSeen) * REFLECTED_SHARE, () -> "the surface's reflection adds "
                + added + " red in linear light, where the wall it reflects shows " + linearRed(wallSeen)
                + " seen through the water.");
        }
    }

    private static int red(int pixel) {
        return pixel >> 16 & 0xFF;
    }

    private static double linearRed(int pixel) {
        double channel = red(pixel) / 255.0;
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
