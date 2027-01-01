package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Bedbug Vibrant lights a room from the blocks that shed light in it the way Bedrock's point lights
 * do.
 *
 * The player stands in a closed room of white concrete with a torch on its floor. Java's block light
 * falls by a level a block, so the floor four blocks from the torch keeps most of the brightness of
 * the floor beside it. With Point Lights on, the torch lights the floor by the inverse square, so the
 * floor four blocks off is darker against the floor beside the torch than Java draws it.
 *
 * Then `tp:haze` fills the room. With Volumetric Fog on and Point Lights off a closed room's air
 * scatters no light; with both on the air round the torch scatters its light toward the player.
 *
 * Then two points of the floor stand as far from the torch's middle, one straight along X and one on
 * the diagonal. Bedrock's point lights fall off by the Manhattan distance, so the light the torch adds to
 * the first is {@link #MANHATTAN} times or more what it adds to the second, where a straight line would
 * give both the same. Its intensity is 4 pi L^2 lux a block off, so the torch adds the first
 * {@link #TORCH_ADDS} lux or more of scene light; 90.19 lumens a unit of emission added 0.39.
 *
 * Then the torch goes and the room is dark. Volumetric Lights alone relights no surface, so the floor
 * keeps the brightness Java gives it, as under Standard: the colour grade exposes only a frame the pack
 * lights with Bedrock's light.
 *
 * Then a brown mushroom, glowstone, four lit candles, a lit candle cake and four sea pickles stand in
 * turn where the torch stood. None is a point light unless a pack names it, so the floor beside each
 * takes the same scene light with Point Lights on as off. A brown mushroom of block light 1 drawn as
 * a point light lit the floor under its cap to 0.78 lux, 39 times the 0.02 it takes as a static light.
 *
 * Then the test pack's `local_lighting.json` decides three blocks, each standing where the torch stood:
 * it makes the soul lantern, cyan on Mojang's page, a red point light, the end rod a static light, and
 * its own lamp, lit, a green point light. What each adds to the floor beside it with Point Lights on
 * against off is red for the soul lantern and green for the lamp, {@link #TINTED} times or more the
 * other channels, and nothing for the end rod. With point lights off the soul lantern's and the lamp's
 * static block light take their colour too, in place of Bedrock's warm curve: the floor beside each
 * is red or green, its other channels under {@link #STATIC_TINT} of that one.
 *
 * Then, under Standard, each exact colour a lighting file names is a static light of its own: the
 * floor beside a red soul lantern a block off and a verdant froglight two blocks off, which the file
 * names blue with no `light_type`, takes the red of the lantern alone and the blue of the froglight
 * alone, each {@link #CLASS_KEPT} of it or more. A rule that let the brightest named block decide drew
 * that floor blue and no red. A second soul lantern two blocks off on the other side adds nothing: the
 * floor takes {@link #SAME_COLOUR} of the nearer lantern's red at most, where a sum gives 1.8 of it.
 *
 * Then the test pack's lamp, lit and named green, stands outside the room's wall, and glowstone inside
 * lights the floor two blocks from the lamp brighter than the lamp's level would. The floor's green over
 * red stays within {@link #WALLED_TINT} of its own with no lamp there. A rule that took any named block
 * the face's level does not fall short of drew that floor green through the wall, which drew green bands
 * on the walls of a cave lit by glow berries wherever the ore rule buried a lamp in the rock.
 *
 * Then the test pack's lamp, lit, a green point light, stands in a block of concrete four blocks wide,
 * and glowstone lights the floor beside the block to level 14. The lamp stands over the floor's plane, so
 * its point light would reach the floor's face, and Java's block light spreads none of its light past the
 * concrete. So the floor takes the same light with the lamp lit as with concrete in its place, each
 * channel within {@link #WALLED}, with Point Lights off and on. Then a shaft opens from the lamp to the top
 * of the block, so the lamp's light spreads round it, though more than a level short of the glowstone's at
 * the floor: the floor takes the same light again. A gate that let a light through wherever the face was
 * as bright as the light could make it drew a buried ore's colour on the walls of a cave another light
 * lit.
 *
 * Then a wall of concrete splits the room beside a lantern. Bedbug draws no point light shadows,
 * and Java's block light reaches nothing past the wall, so the floor behind it is no brighter with
 * Point Lights on than off: a point light that reached through walls lit the walls of a cave from the
 * blocks shedding light in the rock round it.
 *
 * Then the room is raised so its ceiling's lower face lies on the top of the grid the point lights are
 * filed in, with glowstone hung under it. Each pixel of the ceiling takes its lights from the cell on
 * its own side of that boundary, so across a window round a point a block from a lantern no row's
 * mean brightness strays from another's by more than {@link #ROWS_AGREE}. A pixel that took the cell
 * past the grid by the rounding of its depth drew no point light, which left the ceiling streaked
 * along the rows.
 *
 * Last, a redstone torch of block light 7 stands on the floor of a larger closed room. Its
 * point light reaches 7 blocks in a straight line, past the diamond of floor Java's block light reaches,
 * so a row of floor read across that diamond's edge an eighth of a block at a time has no step from one
 * reading to the next above {@link #EDGE_STEP}. A light cut off where Java's light reaches nothing drew
 * the floor there a quarter darker than the floor a pixel nearer the bulb.
 */
public final class PointLightsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /**
     * The inverse square makes the near floor's scene light at least this many times the far floor's
     * against what Standard gives: about 6, 12 against 2.
     */
    private static final double SHARPER = 3;
    /** The light the air round the torch scatters to a wall beyond it, in steps of the red channel. */
    private static final int SCATTERED = 4;
    /**
     * What the torch adds to the floor 2.5 blocks along X against what it adds on the diagonal as far
     * off: 1.83 by the Manhattan distance, 1 by a straight line.
     */
    private static final double MANHATTAN = 1.5;
    /** The least scene light a torch adds to white concrete 2.5 blocks along X, about 9.6 lux. */
    private static final double TORCH_ADDS = 5;
    /** A point light's own channel against each other channel of what it adds to a white floor. */
    private static final double TINTED = 3;
    /**
     * The most a lit floor's other channels reach of the channel its named light's colour holds, under
     * Standard. The warm curve gives green about 0.9 of red near a light.
     */
    private static final double STATIC_TINT = 0.3;
    /** The least share a colour keeps of the light it gives alone, with a light of another colour beside it. */
    private static final double CLASS_KEPT = 0.85;
    /** The most two blocks of one colour give against the nearer one alone. */
    private static final double SAME_COLOUR = 1.15;
    /** The floor beside a block that sheds light and is no point light, Point Lights on against off. */
    private static final double STATIC = 1.1;
    private static final double WALLED_TINT = 1.1;
    private static final int SCENE_WINDOW = 5;
    /** The most two readings of a settled frame differ by, as a share of the brighter. */
    private static final double SETTLED = 0.01;
    private static final int SETTLE_READINGS = 20;
    /**
     * A dark floor under Volumetric Lights alone against Standard. Neither relights a surface, so the
     * frame keeps Java's light; exposed as Bedrock's light, the dark room came out several times brighter.
     */
    private static final double JAVAS_LIGHT = 1.1;
    /** The floor behind the wall with Point Lights on against off; a light through it doubles it. */
    private static final double WALLED = 1.1;
    /**
     * The window's brightest row against its darkest. The concrete's texture and the light's fall across
     * the window keep it under 1.2, and a row that took no point light is about half as bright as one that did.
     */
    private static final double ROWS_AGREE = 1.4;
    private static final int WINDOW = 15;
    /**
     * The most one floor reading across the edge of Java's light reach may be brighter than the next,
     * an eighth of a block apart. The inverse square near the torch and the fade at the edge move a
     * reading by about a twentieth.
     */
    private static final double EDGE_STEP = 1.15;
    private static final int EDGE_READINGS = 49;
    /** How far the grid reaches above the block holding the camera's eye, as voxels.glsl centres it. */
    private static final int GRID_ABOVE = 32;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            // The torch's light flickers each tick, which moves the walls it lights by a few steps.
            VibrantShaders.steadyLight = true;
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));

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

            int javaWall = shaders.pixelAt(wall);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
            int pointWall = shaders.pixelAt(wall);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));
            // Sun Shadows lights the frame with Bedrock's light either way, so only the point lights differ.
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            double[][] floors = List.of(near, far).stream().map(point -> {
                Stage.lookAt(context, point);
                double standard = sceneLuminance(context);
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
                double lit = sceneLuminance(context);
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));
                return new double[] {standard, lit};
            }).toArray(double[][]::new);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
            Stage.lookAt(context, wall);
            double javaRatio = floors[0][0] / floors[1][0];
            double pointRatio = floors[0][1] / floors[1][1];
            Assert.that(pointRatio >= javaRatio * SHARPER, () -> "with Point Lights on the floor beside the torch"
                + " takes " + pointRatio + " times the scene light of the floor four blocks off, against " + javaRatio
                + " under Standard.");

            hazeScatters(context, world, shaders, wall, javaWall, pointWall);
            manhattanFalloff(context, floor);
            volumetricLightsKeepJavasLight(context, world, shaders, floor);
            staticLights(context, world, floor);
            packLighting(context, world, floor);
            colourClasses(context, world, floor);
            walledColour(context, world, floor);
            shutInLight(context, world, floor);
            wallStopsLight(context, world, shaders, floor);
            ceilingOnTheGridsTop(context, world, shaders, floor);
            edgeOfReach(context, world, shaders, floor);

            world.getServer().runCommand("fill -9 " + floor + " -9 9 " + (floor + GRID_ABOVE + 2) + " 9 minecraft:air");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    private static void manhattanFalloff(ClientGameTestContext context, int floor) {
        // Sun Shadows lights the frame with Bedrock's light either way, so only the point lights differ.
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        double across = Math.sqrt(2.5 * 2.5 / 2);
        double[] added = List.of(new Vec3(3, floor + 1, 0.5), new Vec3(0.5 + across, floor + 1, 0.5 + across))
            .stream().mapToDouble(point -> {
                Stage.lookAt(context, point);
                double off = sceneLuminance(context);
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
                double on = sceneLuminance(context);
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));
                return on - off;
            }).toArray();
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
        double ratio = added[0] / Math.max(added[1], 1e-6);
        Assert.that(ratio >= MANHATTAN, () -> "the torch adds " + added[0] + " lux to the floor 2.5 blocks along X"
            + " and " + added[1] + " on the diagonal as far off, " + ratio + " times as much.");
        Assert.that(added[0] >= TORCH_ADDS, () -> "the torch adds " + added[0] + " lux to the floor 2.5 blocks"
            + " along X.");
    }

    private static void volumetricLightsKeepJavasLight(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:air");
        Vec3 dark = new Vec3(1.5, floor + 1, 0.5);
        Stage.lookAt(context, dark);
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            BlockPos.containing(dark.add(0, 0.5, 0))) == 0, PATIENCE, () -> "the room never went dark.");
        Worlds.waitForChunks(world);
        int standard = shaders.pixelAt(dark);
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.VOLUMETRIC_LIGHTS));
        int volumetric = shaders.pixelAt(dark);
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD));
        double share = (VibrantShaders.luminance(volumetric) + 1) / (VibrantShaders.luminance(standard) + 1);
        Assert.that(share <= JAVAS_LIGHT && share >= 1 / JAVAS_LIGHT, () -> "under Volumetric Lights alone the"
            + " dark floor is " + Integer.toHexString(volumetric & 0xFFFFFF) + " against "
            + Integer.toHexString(standard & 0xFFFFFF) + " under Standard.");
    }

    private static void staticLights(ClientGameTestContext context, TestSingleplayerContext world, int floor) {
        world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:air");
        // Sun Shadows lights the frame with Bedrock's light either way, so only the point lights differ.
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        // The floor under the mushroom's cap on the player's side, between the two planes it is drawn with.
        Vec3 under = new Vec3(0.5, floor + 1, 0.9);
        Stage.lookAt(context, under);
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            BlockPos.containing(under)) == 0, PATIENCE, () -> "the room never went dark.");
        // Strict placement keeps the sea pickles' water in their own block.
        List.of("minecraft:brown_mushroom", "minecraft:glowstone", "minecraft:candle[candles=4,lit=true]",
            "minecraft:candle_cake[lit=true]", "minecraft:sea_pickle[pickles=4,waterlogged=true] strict"
        ).forEach(block -> {
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:air");
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 " + block);
            Vec3 floorBeside = block.endsWith("brown_mushroom") ? under : new Vec3(1.5, floor + 1, 0.5);
            Stage.lookAt(context, floorBeside);
            Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
                BlockPos.containing(floorBeside.add(0, 0.5, 0))) > 0, PATIENCE, () -> block + " never lit the room.");
            Worlds.waitForChunks(world);
            double off = sceneLuminance(context);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
            double on = sceneLuminance(context);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));
            Assert.that(on <= off * STATIC, () -> "with Point Lights on the floor beside " + block + " takes "
                + on + " lux against " + off + " with them off.");
        });
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
    }

    private static void packLighting(ClientGameTestContext context, TestSingleplayerContext world, int floor) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        Vec3 beside = new Vec3(1.5, floor + 1, 0.5);
        Stage.lookAt(context, beside);
        List.of(new String[] {"minecraft:soul_lantern", "red"}, new String[] {"minecraft:end_rod", "none"},
            new String[] {"tp:lamp[tp_lit=true]", "green"}).forEach(light -> {
                world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:air");
                Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
                    BlockPos.containing(beside.add(0, 0.5, 0))) == 0, PATIENCE, () -> "the room never went dark.");
                world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 " + light[0]);
                Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
                    BlockPos.containing(beside.add(0, 0.5, 0))) > 0, PATIENCE, () -> light[0] + " never lit the room.");
                Worlds.waitForChunks(world);
                double[] off = sceneColour(context);
                if (!light[1].equals("none")) {
                    int tint = light[1].equals("red") ? 0 : 1;
                    Assert.that(IntStream.range(0, 3).filter(channel -> channel != tint)
                        .allMatch(channel -> off[channel] <= STATIC_TINT * off[tint]), () -> "under Standard "
                        + light[0] + " lights the floor beside it " + Arrays.toString(off) + ".");
                }
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
                double[] on = sceneColour(context);
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));
                double[] added = IntStream.range(0, 3).mapToDouble(channel -> on[channel] - off[channel]).toArray();
                String seen = light[0] + " adds " + Arrays.toString(added) + " lux to the floor beside it, from "
                    + Arrays.toString(off) + ".";
                if (light[1].equals("none")) {
                    Assert.that(on[0] + on[1] + on[2] <= (off[0] + off[1] + off[2]) * STATIC,
                        () -> "with Point Lights on " + seen);
                } else {
                    int own = light[1].equals("red") ? 0 : 1;
                    Assert.that(IntStream.range(0, 3).filter(channel -> channel != own)
                        .allMatch(channel -> added[own] >= TINTED * Math.max(added[channel], 1e-3)), () -> seen);
                }
            });
        world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:air");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
    }

    private static void colourClasses(ClientGameTestContext context, TestSingleplayerContext world, int floor) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        Vec3 point = new Vec3(0.5, floor + 1, 0.5);
        Stage.lookAt(context, point);
        String red = "-1 " + (floor + 1) + " 0 minecraft:soul_lantern";
        String blue = "2 " + (floor + 1) + " 0 minecraft:verdant_froglight";
        String secondRed = "2 " + (floor + 1) + " 0 minecraft:soul_lantern";
        double[] redAlone = staticColour(context, world, floor, point, List.of(red));
        double[] blueAlone = staticColour(context, world, floor, point, List.of(blue));
        double[] both = staticColour(context, world, floor, point, List.of(red, blue));
        double[] twoReds = staticColour(context, world, floor, point, List.of(red, secondRed));
        Assert.that(blueAlone[0] <= STATIC_TINT * blueAlone[2] && blueAlone[1] <= STATIC_TINT * blueAlone[2],
            () -> "the verdant froglight, named blue with no light_type, lights the floor " + Arrays.toString(blueAlone)
                + ".");
        Assert.that(both[0] >= CLASS_KEPT * redAlone[0] && both[2] >= CLASS_KEPT * blueAlone[2], () -> "the red"
            + " lantern and the blue froglight light the floor " + Arrays.toString(both) + ", against "
            + Arrays.toString(redAlone) + " and " + Arrays.toString(blueAlone) + " alone.");
        Assert.that(twoReds[0] <= SAME_COLOUR * redAlone[0], () -> "two red lanterns light the floor "
            + Arrays.toString(twoReds) + ", against " + Arrays.toString(redAlone) + " from the nearer alone.");
        world.getServer().runCommand("fill -1 " + (floor + 1) + " 0 2 " + (floor + 1) + " 0 minecraft:air");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
    }

    private static void shutInLight(ClientGameTestContext context, TestSingleplayerContext world, int floor) {
        world.getServer().runCommand("fill -5 " + (floor + 1) + " -1 -2 " + (floor + 3) + " 1"
            + " minecraft:white_concrete");
        world.getServer().runCommand("setblock 1 " + (floor + 1) + " 0 minecraft:glowstone");
        Stage.lookAt(context, new Vec3(0.5, floor + 1, 0.5));
        // Sun Shadows lights the frame with Bedrock's light either way, so only the lamp and the point lights differ.
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        List.of("shut in", "open above").forEach(how -> {
            if (how.equals("open above")) {
                world.getServer().runCommand("setblock -4 " + (floor + 3) + " 0 minecraft:air");
            }
            List.of(false, true).forEach(points -> {
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, points));
                double[] without = floorBeside(context, world, floor, "minecraft:white_concrete", 0);
                double[] lit = floorBeside(context, world, floor, "tp:lamp[tp_lit=true]", 15);
                Assert.that(IntStream.range(0, 3).allMatch(channel -> lit[channel] <= WALLED * without[channel]
                    && without[channel] <= WALLED * lit[channel]), () -> "with Point Lights " + (points ? "on" : "off")
                    + " the lamp " + how + " in concrete lights the floor glowstone makes bright "
                    + Arrays.toString(lit) + ", against " + Arrays.toString(without) + " with concrete in its place.");
            });
        });
        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false);
            VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
        });
        world.getServer().runCommand("fill -5 " + (floor + 1) + " -1 1 " + (floor + 3) + " 1 minecraft:air");
    }

    /** The scene light of the floor beside the concrete with `block` in the lamp's place, once Java's light holds. */
    private static double[] floorBeside(ClientGameTestContext context, TestSingleplayerContext world, int floor,
        String block, int emission) {
        BlockPos lamp = new BlockPos(-4, floor + 2, 0);
        world.getServer().runCommand("setblock -4 " + (floor + 2) + " 0 " + block);
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK, lamp) == emission
            && client.level.getBrightness(LightLayer.BLOCK, new BlockPos(0, floor + 1, 0)) == 14, PATIENCE,
            () -> block + " never settled in the concrete.");
        Worlds.waitForChunks(world);
        return settledColour(context);
    }

    private static void walledColour(ClientGameTestContext context, TestSingleplayerContext world, int floor) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        BlockPos outside = new BlockPos(-8, floor + 1, 0);
        Vec3 point = new Vec3(-4.5, floor + 1, 0.5);
        world.getServer().runCommand("setblock -5 " + (floor + 1) + " 1 minecraft:glowstone");
        Stage.lookAt(context, point);
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            BlockPos.containing(point.add(0, 0.5, 0))) > 0, PATIENCE, () -> "the glowstone never lit the floor.");
        Worlds.waitForChunks(world);
        double[] alone = sceneColour(context);
        world.getServer().runCommand("setblock -7 " + (floor + 1) + " 0 tp:lamp[tp_lit=true]");
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK, outside) > 0, PATIENCE,
            () -> "the lamp never lit.");
        Worlds.waitForChunks(world);
        double[] walled = sceneColour(context);
        double aloneGreen = alone[1] / Math.max(alone[0], 1e-6);
        double walledGreen = walled[1] / Math.max(walled[0], 1e-6);
        Assert.that(walledGreen <= WALLED_TINT * aloneGreen, () -> "with the green lamp lit behind the wall the floor"
            + " the glowstone lights is " + Arrays.toString(walled) + ", against " + Arrays.toString(alone)
            + " with no lamp.");
        world.getServer().runCommand("setblock -5 " + (floor + 1) + " 1 minecraft:air");
        world.getServer().runCommand("setblock -7 " + (floor + 1) + " 0 minecraft:air");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
    }

    /** The scene light of the floor at `point` with only the blocks `placed` shedding light in the room. */
    private static double[] staticColour(ClientGameTestContext context, TestSingleplayerContext world, int floor,
        Vec3 point, List<String> placed) {
        world.getServer().runCommand("fill -1 " + (floor + 1) + " 0 2 " + (floor + 1) + " 0 minecraft:air");
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            BlockPos.containing(point.add(0, 0.5, 0))) == 0, PATIENCE, () -> "the room never went dark.");
        placed.forEach(block -> world.getServer().runCommand("setblock " + block));
        // Java's light of each block arrives on its own; the floor is read once the brightest has reached it.
        BlockPos above = BlockPos.containing(point.add(0, 0.5, 0));
        List<BlockPos> sources = placed.stream().map(block -> block.split(" "))
            .map(words -> new BlockPos(Integer.parseInt(words[0]), Integer.parseInt(words[1]),
                Integer.parseInt(words[2])))
            .toList();
        Worlds.waitForClient(context, client -> {
            int brightest = sources.stream().mapToInt(source -> client.level.getBlockState(source).getLightEmission()
                - source.distManhattan(above)).max().orElseThrow();
            return brightest > 0 && client.level.getBrightness(LightLayer.BLOCK, above) == brightest;
        }, PATIENCE, () -> placed + " never lit the room.");
        Worlds.waitForChunks(world);
        return settledColour(context);
    }

    /**
     * The scene light of the middle of the frame once two readings ten ticks apart agree. In about one run
     * in six the first reading after the soul lantern was set read the floor beside it a bright bluish
     * white, three times the lantern's red, with Java's light already settled, and the next reading as it
     * should be.
     */
    private static double[] settledColour(ClientGameTestContext context) {
        double[] last = sceneColour(context);
        for (int reading = 0; reading < SETTLE_READINGS; reading++) {
            double[] next = sceneColour(context);
            double[] before = last;
            if (IntStream.range(0, 3).allMatch(channel -> Math.abs(next[channel] - before[channel])
                <= SETTLED * Math.max(Math.max(next[channel], before[channel]), 0.1))) {
                return next;
            }
            last = next;
        }
        throw new AssertionError("the scene light never settled: " + Arrays.toString(last) + ".");
    }

    /** The mean scene light, in Bedrock's lux, of each channel of a window in the middle of the next frame. */
    private static double[] sceneColour(ClientGameTestContext context) {
        context.waitTicks(10);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        double[] sum = new double[3];
        IntStream.range(0, SCENE_WINDOW * SCENE_WINDOW).forEach(index -> {
            float[] scene = frame.sceneAt(frame.width() / 2 + index % SCENE_WINDOW - SCENE_WINDOW / 2,
                frame.height() / 2 + index / SCENE_WINDOW - SCENE_WINDOW / 2);
            for (int channel = 0; channel < 3; channel++) {
                sum[channel] += scene[channel] / (SCENE_WINDOW * SCENE_WINDOW);
            }
        });
        return sum;
    }

    /** The mean scene luminance, in Bedrock's lux, of a small window in the middle of the next frame. */
    private static double sceneLuminance(ClientGameTestContext context) {
        context.waitTicks(10);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        return IntStream.range(0, SCENE_WINDOW * SCENE_WINDOW).mapToDouble(index -> {
            float[] scene = frame.sceneAt(frame.width() / 2 + index % SCENE_WINDOW - SCENE_WINDOW / 2,
                frame.height() / 2 + index / SCENE_WINDOW - SCENE_WINDOW / 2);
            return 0.2126 * scene[0] + 0.7152 * scene[1] + 0.0722 * scene[2];
        }).average().orElseThrow();
    }

    private static void wallStopsLight(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:lantern");
        world.getServer().runCommand("fill 2 " + floor + " -6 2 " + (floor + 6) + " 6 minecraft:white_concrete");
        world.getServer().runCommand("tp @a 4.5 " + (floor + 1) + " 4.5");
        context.waitFor(client -> client.player.getX() == 4.5 && client.player.getZ() == 4.5);
        Vec3 behind = new Vec3(4.5, floor + 1, -1.5);
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            BlockPos.containing(behind)) == 0, PATIENCE, () -> "the wall never shut the lantern's light out.");
        Worlds.waitForChunks(world);
        // Sun Shadows keeps the frame exposed either way, so only the point lights differ.
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        int off = shaders.pixelAt(behind);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
        int on = shaders.pixelAt(behind);
        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false);
            VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
        });
        world.getServer().runCommand("fill 2 " + floor + " -5 2 " + (floor + 5) + " 5 minecraft:air");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 4.5");
        context.waitFor(client -> client.player.getX() == 0.5);

        double gain = VibrantShaders.luminance(on) / Math.max(VibrantShaders.luminance(off), 1e-3);
        Assert.that(gain <= WALLED, () -> "with Point Lights on the lantern lights the floor behind a wall "
            + gain + " times as bright as with them off (" + Integer.toHexString(on & 0xFFFFFF) + " against "
            + Integer.toHexString(off & 0xFFFFFF) + ").");
    }

    private static void ceilingOnTheGridsTop(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6 minecraft:air");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 0.5");
        context.waitFor(client -> client.player.getZ() == 0.5 && client.player.getY() == floor + 1);
        int ceiling = context.computeOnClient(client -> Mth.floor(client.player.getEyeY())) + GRID_ABOVE;
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + ceiling + " 6 minecraft:white_concrete hollow");
        world.getServer().runCommand("setblock 0 " + (ceiling - 1) + " 4 minecraft:lantern[hanging=true]");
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
            + " lantern has rows " + spread + " times as bright as others: " + Arrays.toString(rows) + ".");
    }

    private static void edgeOfReach(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, int floor) {
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + GRID_ABOVE + 2) + " 6 minecraft:air");
        world.getServer().runCommand("fill -9 " + floor + " -9 9 " + (floor + 5) + " 9"
            + " minecraft:white_concrete hollow");
        world.getServer().runCommand("setblock 0 " + (floor + 1) + " 0 minecraft:redstone_torch");
        world.getServer().runCommand("tp @a 3.5 " + (floor + 1) + " 8.5");
        context.waitFor(client -> client.player.getX() == 3.5 && client.player.getZ() == 8.5);
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
            new BlockPos(2, floor + 1, 4)) == 1, PATIENCE, () -> "the torch never lit the floor.");
        Worlds.waitForChunks(world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, true));
        // Java's light reaches nothing past x = 3 on this row, where the torch's point light still reaches.
        List<Vec3> row = IntStream.range(0, EDGE_READINGS)
            .mapToObj(step -> new Vec3(0.5 + step / 8.0, floor + 1, 4.5)).toList();
        double[] readings = IntStream.of(shaders.pixelsAt(new Vec3(3.5, floor + 1, 4.5), row))
            .mapToDouble(VibrantShaders::luminance).toArray();
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.POINT_LIGHTS, false));

        double step = IntStream.range(1, readings.length)
            .mapToDouble(index -> Math.max(readings[index - 1], readings[index])
                / Math.max(Math.min(readings[index - 1], readings[index]), 1))
            .max().orElseThrow();
        Assert.that(step <= EDGE_STEP, () -> "with Point Lights on the floor across the edge of the torch's Java"
            + " light steps " + step + " times as bright from one reading to the next: "
            + Arrays.toString(readings) + ".");
    }

    private static void hazeScatters(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, Vec3 wall, int javaWall, int pointWall) {
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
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
