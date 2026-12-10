package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Bedbug Vibrant lights a room from the blocks that shed light in it the way Bedrock's point lights
 * do.
 *
 * The player stands in a closed room of white concrete with a torch on its floor. Java's block light
 * falls by a level a block, so the floor four blocks from the torch keeps most of the brightness of
 * the floor beside it. With Point Lights on, the torch lights the floor by the inverse square and the
 * block light keeps only Bedrock's ambient weight, so the floor four blocks off is far darker than
 * Java draws it, and darker against the floor beside the torch.
 *
 * Then `tp:haze` fills the room. With Volumetric Fog on and Point Lights off a closed room's air
 * scatters no light; with both on the air round the torch scatters its light toward the player.
 *
 * Then glowstone stands where the torch stood. It is no point light of Bedrock's own, so it takes its
 * colour from Java's light map, and with Point Lights on it lights the floor beside it far above the
 * same floor in the dark room.
 *
 * Last, the room is raised so its ceiling's lower face lies on the top of the grid the point lights are
 * filed in, with glowstone hung under it. Each pixel of the ceiling takes its lights from the cell on
 * its own side of that boundary, so across a window round a point a block from the glowstone no row's
 * mean brightness strays from another's by more than {@link #ROWS_AGREE}. A pixel that took the cell
 * past the grid by the rounding of its depth drew no point light, which left the ceiling streaked
 * along the rows.
 */
public final class PointLightsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /** Bedrock's inverse square leaves the far floor under this share of the brightness Java gives it. */
    private static final double DARK_BETWEEN = 0.6;
    /**
     * And makes the near floor at least this many times as bright against the far floor as Java does.
     * Bedrock's block ambient of 5.625 lux a unit of block light, which falls as Java's block light does,
     * is most of the far floor's light, so the ratio is about one and a half.
     */
    private static final double SHARPER = 1.3;
    /** The light the air round the torch scatters to a wall beyond it, in steps of the red channel. */
    private static final int SCATTERED = 4;
    /**
     * How many times as bright glowstone makes the floor beside it as the dark room leaves it, each
     * read exposed: the exposure lifts the dark room by as much as seven stops, which leaves about 2.2.
     */
    private static final double LIT = 1.8;
    /**
     * The window's brightest row against its darkest. The concrete's texture and the light's fall across
     * the window keep it under 1.2, and a row that took no point light is about half as bright as one that did.
     */
    private static final double ROWS_AGREE = 1.4;
    private static final int WINDOW = 15;
    /** How far the grid reaches above the block holding the camera's eye, as voxels.glsl centres it. */
    private static final int GRID_ABOVE = 32;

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
            world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6"
                + " minecraft:white_concrete hollow");
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:torch");
            world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 4.5");
            context.waitFor(client -> client.player.getZ() == 4.5);
            Worlds.waitForChunks(world);
            Vec3 near = new Vec3(1.5, floor + 1, 0.5);
            Vec3 far = new Vec3(4.5, floor + 1, 0.5);
            Vec3 wall = new Vec3(-5, floor + 2.5, 0.5);

            int javaNear = shaders.pixelAt(near);
            int javaFar = shaders.pixelAt(far);
            int javaWall = shaders.pixelAt(wall);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
            int pointNear = shaders.pixelAt(near);
            int pointFar = shaders.pixelAt(far);
            int pointWall = shaders.pixelAt(wall);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));
            double farShare = VibrantShaders.luminance(pointFar) / VibrantShaders.luminance(javaFar);
            Assert.that(farShare <= DARK_BETWEEN, () -> "with Point Lights on the floor four blocks from the torch"
                + " keeps " + farShare + " of the brightness Java gives it (" + Integer.toHexString(pointFar & 0xFFFFFF)
                + " against " + Integer.toHexString(javaFar & 0xFFFFFF) + ").");
            double javaRatio = VibrantShaders.luminance(javaNear) / VibrantShaders.luminance(javaFar);
            double pointRatio = VibrantShaders.luminance(pointNear) / VibrantShaders.luminance(pointFar);
            Assert.that(pointRatio >= javaRatio * SHARPER, () -> "with Point Lights on the floor beside the torch is "
                + pointRatio + " times as bright as the floor four blocks off, against " + javaRatio
                + " in Java's colours.");

            hazeScatters(context, world, shaders, wall, javaWall, pointWall);
            glowstoneLights(context, world, shaders, floor, near);
            ceilingOnTheGridsTop(context, world, shaders, floor);

            world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + GRID_ABOVE + 2) + " 6 minecraft:air");
            context.runOnClient(client -> Platform.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    private static void glowstoneLights(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor, Vec3 near) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
        world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:air");
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            BlockPos.containing(near)) == 0, PATIENCE, () -> "the room never went dark.");
        Worlds.waitForChunks(world);
        int dark = shaders.pixelAt(near);
        world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:glowstone");
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            BlockPos.containing(near)) > 0, PATIENCE, () -> "the glowstone never lit the room.");
        Worlds.waitForChunks(world);
        int lit = shaders.pixelAt(near);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));

        double gain = VibrantShaders.luminance(lit) / Math.max(VibrantShaders.luminance(dark), 1e-3);
        Assert.that(gain >= LIT, () -> "with Point Lights on glowstone makes the floor beside it " + gain
            + " times as bright as the dark room (" + Integer.toHexString(lit & 0xFFFFFF) + " against "
            + Integer.toHexString(dark & 0xFFFFFF) + ").");
    }

    private static void ceilingOnTheGridsTop(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6 minecraft:air");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 0.5");
        context.waitFor(client -> client.player.getZ() == 0.5 && client.player.getY() == floor + 1);
        int ceiling = context.computeOnClient(client -> Mth.floor(client.player.getEyeY())) + GRID_ABOVE;
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + ceiling + " 6 minecraft:white_concrete hollow");
        world.getServer().runCommand("setblock 0 " + (ceiling - 1) + " 4 minecraft:glowstone");
        Worlds.waitForChunks(world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
        Stage.lookAt(context, new Vec3(1.5, ceiling, 4.5));
        context.waitTicks(10);
        int[] window = shaders.middle(WINDOW);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));

        double[] rows = IntStream.range(0, WINDOW).mapToDouble(row -> IntStream.range(0, WINDOW)
            .mapToDouble(column -> VibrantShaders.luminance(window[row * WINDOW + column])).average().orElseThrow())
            .toArray();
        double spread = Arrays.stream(rows).max().orElseThrow() / Math.max(Arrays.stream(rows).min().orElseThrow(), 1);
        Assert.that(spread <= ROWS_AGREE, () -> "with Point Lights on the ceiling on the grid's top beside the"
            + " glowstone has rows " + spread + " times as bright as others: " + Arrays.toString(rows) + ".");
    }

    private static void hazeScatters(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, Vec3 wall, int javaWall, int pointWall) {
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> PlayerFog.active() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
        int hazyWithout = shaders.pixelAt(wall);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
        int hazyWith = shaders.pixelAt(wall);
        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false);
            VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false);
        });
        world.getServer().runCommand("bedrock fog @a pop haze");

        int withoutGain = (hazyWithout >> 16 & 0xFF) - (javaWall >> 16 & 0xFF);
        int withGain = (hazyWith >> 16 & 0xFF) - (pointWall >> 16 & 0xFF);
        Assert.that(withGain - withoutGain >= SCATTERED, () -> "with Point Lights on the haze round the torch added "
            + withGain + " to the wall's red beyond it, against " + withoutGain + " with Point Lights off ("
            + Integer.toHexString(pointWall & 0xFFFFFF) + " to " + Integer.toHexString(hazyWith & 0xFFFFFF) + ", "
            + Integer.toHexString(javaWall & 0xFFFFFF) + " to " + Integer.toHexString(hazyWithout & 0xFFFFFF) + ").");
    }
}
