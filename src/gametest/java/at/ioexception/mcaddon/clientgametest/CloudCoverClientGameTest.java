package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.CloudGrid;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CloudStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.stream.IntStream;

/**
 * What the translucent pass draws under Bedbug Vibrant, seen from high over the world.
 *
 * At noon, from above the cloud layer, a cloud hides the water under it as it hides the land: Java
 * draws the clouds after the translucent terrain, and the water surface gbuffers_water left behind a
 * cloud was once drawn over it by the composite pass, a flat blue in the shape of every lake. The
 * camera walks along a row of cloud cells, sixteen blocks apart, over a channel of water between two
 * strips of red concrete, until a cloud lies over both strips. Two points 1.1 blocks apart in the
 * cloud's own slab that it covers have the cloud between them too, so the pixel over the water has to
 * be the cloud's, as near the pixels over the red strips as those two are to each other.
 *
 * At midnight, ice over white concrete is no brighter than the bare concrete beside it. Ice is drawn
 * by the translucent pass over a frame the deferred pass lit with Bedrock's light, and lit by Java's
 * light map instead it stood several times brighter than the ground at night, which the frame's
 * exposure lifted into a blue glow.
 */
public final class CloudCoverClientGameTest implements FabricClientGameTest {
    private static final int CELL = (int) CloudGrid.CELL;
    private static final int CELLS = 40;
    /**
     * The middle of row 44 of the cloud texture, which holds a cloud in 134 of its 256 cells, so both
     * red strips lie in one row and the walk soon finds a cloud over them.
     */
    private static final int ROW_MIDDLE = 44 * CELL + CELL / 2;
    /** The floor the water and the ice lie on, well under the cloud layer (192.33 to 196.33). */
    private static final int FLOOR = 150;
    /** The player stands this high, its eyes nine blocks over the cloud tops. */
    private static final int STAND = 204;
    /** How far apart the pixels over the two red strips may be and still read as one cloud. */
    private static final int SAME = 12;
    /** How much brighter than the bare concrete the ice over it may be. */
    private static final double ICE_OVER_CONCRETE = 1.15;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            world.getServer().runCommand("tick freeze");
            CloudStatus clouds = context.computeOnClient(client -> client.options.cloudStatus().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.cloudStatus().set(CloudStatus.FANCY);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                VibrantParts.set(VibrantVisuals.WATER, true);
            });

            overWater(context, world, shaders);
            iceAtNight(context, world, shaders);

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.WATER, false);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                client.options.cloudStatus().set(clouds);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("tick unfreeze");
        }
    }

    private static void overWater(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int z = ROW_MIDDLE;
        for (int cell = 0; cell < CELLS; cell++) {
            int x = cell * CELL;
            standOn(context, world, new BlockPos(x, STAND, z));
            context.waitTicks(5);
            world.getServer().runCommand("fill " + (x - 3) + " " + (FLOOR - 1) + " " + (z - 4) + " " + (x + 3)
                + " " + FLOOR + " " + (z + 4) + " minecraft:red_concrete");
            world.getServer().runCommand("fill " + (x - 2) + " " + FLOOR + " " + (z - 1) + " " + (x + 2) + " "
                + FLOOR + " " + (z + 1) + " minecraft:water");
            context.waitTicks(10);
            Vec3 water = new Vec3(x + 0.5, FLOOR + 0.9, z + 0.5);
            int[] pixels = shaders.pixelsAt(water, List.of(water, new Vec3(x + 0.5, FLOOR + 1, z - 2.5),
                new Vec3(x + 0.5, FLOOR + 1, z + 3.5)));
            if (red(pixels[1]) || red(pixels[2]) || apart(pixels[1], pixels[2]) > SAME) continue;
            int seen = apart(pixels[0], pixels[1]);
            Assert.that(seen <= SAME, () -> "from above a cloud, the cloud over the water is "
                + Integer.toHexString(pixels[0] & 0xFFFFFF) + " where the cloud over the land beside it is "
                + Integer.toHexString(pixels[1] & 0xFFFFFF) + " (" + seen + " apart, wanted at most " + SAME + ").");
            return;
        }
        throw new AssertionError("no cloud over the red strips along " + CELLS + " cells.");
    }

    private static void iceAtNight(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        world.getServer().runCommand("time set midnight");
        context.runOnClient(client -> client.options.cloudStatus().set(CloudStatus.OFF));
        int x = -CELL;
        standOn(context, world, new BlockPos(x, FLOOR + 8, 6));
        context.waitTicks(10);
        world.getServer().runCommand("fill " + (x - 4) + " " + (FLOOR - 1) + " -4 " + (x + 4) + " " + FLOOR
            + " 4 minecraft:white_concrete");
        world.getServer().runCommand("fill " + (x - 4) + " " + (FLOOR + 1) + " -4 " + x + " " + (FLOOR + 1)
            + " 4 minecraft:ice");
        context.waitTicks(10);
        Vec3 ice = new Vec3(x - 1.5, FLOOR + 2, 0.5);
        Vec3 concrete = new Vec3(x + 2.5, FLOOR + 1, 0.5);
        int[] pixels = shaders.pixelsAt(new Vec3(x + 0.5, FLOOR + 1, 0.5), List.of(ice, concrete));
        double iceLight = VibrantShaders.luminance(pixels[0]);
        double concreteLight = VibrantShaders.luminance(pixels[1]);
        Assert.that(iceLight <= concreteLight * ICE_OVER_CONCRETE, () -> "at midnight, ice over white concrete is "
            + Integer.toHexString(pixels[0] & 0xFFFFFF) + " beside bare concrete at "
            + Integer.toHexString(pixels[1] & 0xFFFFFF) + " (luminance " + iceLight + " against " + concreteLight
            + ").");
    }


    /**
     * Stands the player in the middle of `feet`, on a barrier under it. The search for a cloud can walk
     * the player further than the render distance from the ice, and a block set in a chunk the server
     * has not loaded is refused, so the player goes there first, falling, and is stood up once the
     * barrier is in place.
     */
    private static void standOn(ClientGameTestContext context, TestSingleplayerContext world, BlockPos feet) {
        String teleport = "tp @p " + (feet.getX() + 0.5) + " " + feet.getY() + " " + (feet.getZ() + 0.5);
        world.getServer().runCommand(teleport);
        Worlds.waitForServer(context, world.getServer(),
            minecraft -> Stage.player(minecraft).level().isLoaded(feet.below()), 200,
            "the chunk under " + feet + " never loaded.");
        world.getServer().runCommand("setblock " + feet.getX() + " " + (feet.getY() - 1) + " " + feet.getZ()
            + " minecraft:barrier");
        world.getServer().runCommand(teleport);
        context.waitFor(client -> client.player.blockPosition().equals(feet) && client.player.onGround());
    }

    /**
     * Whether a pixel shows the red concrete rather than a cloud. The colour grade's bloom lends the
     * concrete the light of the clouds round it, which lifts its green and blue to over half its red.
     */
    private static boolean red(int pixel) {
        int red = pixel >> 16 & 0xFF;
        return red > 1.5 * (pixel >> 8 & 0xFF) && red > 1.5 * (pixel & 0xFF);
    }

    /** The largest difference of one channel of the two pixels, in steps of eight bits. */
    private static int apart(int first, int second) {
        return IntStream.of(0, 8, 16)
            .map(shift -> Math.abs((first >> shift & 0xFF) - (second >> shift & 0xFF))).max().orElse(0);
    }
}
