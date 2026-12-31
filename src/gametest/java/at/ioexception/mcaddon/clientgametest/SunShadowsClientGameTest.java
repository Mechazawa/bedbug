package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.ShadowTexels;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.stream.IntStream;


/**
 * Bedbug Vibrant casts the sun's shadow on the ground and through the volumetric air.
 *
 * At noon a three by three platform twelve blocks over the stage shades the ground below it. With
 * Sun Shadows on the ground there keeps only the ambient share of Bedrock's lighting, so its
 * brightness against sunlit ground falls far below what Java's own colours give it, where only the
 * sky light under the platform is a little lower. The platform's underside, which no sun reaches,
 * keeps Java's shade of a face turned down, so it is darker than the shaded ground under it by at
 * least {@link #UNDERSIDE_SHADE}, where the two take much the same sky ambient. Across the edge of
 * the shadow the ground steps a cell at a time, as Bedrock lights each cell of a face at its middle,
 * the cells being the 32 a block the test pack's blocky `shadows/global.json` states, or the player's
 * Blocky Shadow Detail of 16 once it overrides the pack's. Two points of one 32nd of a block are
 * as bright as each other, and the edge steps at an odd 32nd at 32 cells and at an even one at 16.
 *
 * A torch on a block of glass and an item frame, lying flat or hung on a side, shade the ground under
 * them in that place.
 *
 * A platform of glass, of copper grate or of glass carrying rails in the same place casts nothing, as
 * Bedrock draws these blended and its blended layer into no shadow cascade: every
 * point of a block of ground under it keeps at least {@link #UNSHADED} of the sunlit ground's
 * brightness, where stone shades them. Iron bars, which Bedrock draws alpha tested, shade them.
 *
 * A big slime and a sulfur cube cast their core's shadow alone, as Bedrock draws their outer layer
 * blended: ground under that layer beside the core is as bright as open ground.
 *
 * In first person the player's own body shades the ground at their feet, as Bedrock draws it into a
 * shadow layer of its own: the ground where the body's shadow falls keeps at most {@link #OWN_SHADOW}
 * of its brightness with the player a spectator, who casts none.
 *
 * What the player holds casts no shadow in first person and casts one in third person, as in Bedrock:
 * with a shield in each hand in a morning sun, no more points of the ground where their shadows fall
 * than the arms' bob moves are darker than with a gold nugget in each in first person, and at least
 * {@link #HELD_SHADOW_POINTS} are in third person, seen from in front with the exposure held.
 *
 * A sun five degrees over the horizon casts its shadows from ten degrees, as Bedrock holds every shadow
 * light: the shadow of a bar ten blocks east of a wall falls on the wall where a ten degree light puts
 * it, and not where the sun itself would.
 *
 * Then the player pushes `tp:haze` and looks south through it at a wall of black concrete, whose
 * pixel is nothing but the light the air scatters. A ceiling between them and the wall puts the air
 * on the way in shadow: with Sun Shadows on the wall's pixel also loses the sunlight that air
 * scattered, beyond the light from all around that the ceiling takes either way.
 *
 * Last, the player stands in a closed room of white concrete lit by a light block, where neither the
 * sky nor the sun reaches, with the Colour Grading option off. Sun Shadows lights its floor, wall and
 * ceiling by Bedrock's block ambient, 0.1414 of the light Java draws it with in linear light, and the
 * frame is then exposed as Bedrock exposes every frame under Vibrant Visuals, so each face keeps at
 * least {@link #ROOM_KEPT} of Java's brightness. The haze in the room scatters no light from outside.
 */
public final class SunShadowsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int WALL = 30;
    /**
     * Shaded ground keeps only Bedrock's sky ambient, about a quarter of the light sunlit ground has in
     * linear light and half once encoded, where Java's colours keep nearly all of it. The exposed frame's
     * local term gives part of that back, and the bloom lends it some of the sunlit ground round it, so
     * the shaded ground reads about 0.83 of Java's share.
     */
    private static final double SHADED = 0.86;
    /**
     * In the Minecraft Wiki's picture of Bedrock's sun shadows in a forest, ground in shadow keeps 0.8
     * of the encoded brightness the same ground has in the morning sun; a noon sun lights it more.
     */
    private static final double BEDROCK_SHADED = 0.8;
    /**
     * The underside against the shaded ground. Java's shade of a face turned down, 0.5, is 0.22 in
     * linear light, which the exposed and encoded frame shows at about half the ground's brightness.
     */
    private static final double UNDERSIDE_SHADE = 0.8;
    /** The least of the sunlit ground's brightness ground under a blended block keeps. */
    private static final double UNSHADED = 0.95;
    /** Two steps of an eight bit channel, for rounding and the ordered steps of the march. */
    private static final int CHANNEL_TOLERANCE = 2;
    /**
     * Two points of one texel of the ground differ by no more than rounding, a luminance of 1.5, or by
     * the share the exposed frame's local term moves with the view, which differs a little for each.
     */
    private static final double SAME_TEXEL = 1.5;
    private static final double SAME_TEXEL_SHARE = 0.015;
    /** The shadow's edge steps by at least this much luminance from one cell to the next. */
    private static final double EDGE_STEP = 3;
    /** The cells a block is read in across the shadow's edge, a 32nd of a block each. */
    private static final int READ_CELLS = 32;
    /**
     * Where the points across the edge stand along z: in the middle of a cell at 32 cells a block and
     * inside one at 16. The shadow map's own edge wanders by a few thousandths of a block from one row
     * of cells to the next, so where the edge falls near a cell's middle it steps a cell further along
     * in one row than in the next. A point on the boundary of two rows takes either from one pixel to
     * the next.
     */
    private static final double READ_Z = 0.5 + 0.5 / READ_CELLS;
    /**
     * The least share of Java's linear light a face of the closed room keeps once exposed. Unexposed it
     * keeps 0.14, and Bedrock's own dim interiors show at about Java's brightness.
     */
    private static final double ROOM_KEPT = 0.5;
    /**
     * The sunlight a ceiling takes from tp:haze toward the wall, in steps of red beyond what it takes
     * with Sun Shadows off. Unexposed it took about 22; Sun Shadows exposes the frame, whose local term
     * gives back most of a change as broad as the ceiling's shade, and about 4 remain.
     */
    private static final int SHAFT_LOSS = 3;
    /** The most of its brightness the ground under the player's own shadow keeps at noon. */
    private static final double OWN_SHADOW = 0.85;
    /** The least of its brightness ground keeps where a part of the body outside Bedrock's box would shade it. */
    private static final double OUTSIDE_THE_BOX = 0.95;
    /** A player three times the usual size, whose legs reach past the first person box. */
    private static final int GIANT = 3;
    /** The time of a morning sun about 60 degrees from the zenith. */
    private static final int MORNING = 2000;
    /** The least angle from the zenith the camera's sun reads once the clock is set to {@link #MORNING}. */
    private static final float MORNING_SUN = 45;
    /** The least of the points under the held shields a third person view finds darker. */
    private static final int HELD_SHADOW_POINTS = 20;
    /**
     * The most points a first person view may find darker. Java bobs the arms as the player stands, so
     * the arms' own shadow moves a little between the two frames.
     */
    private static final int ARM_BOB_POINTS = 8;
    /** A point darker than this share of itself with gold nuggets in hand lies in a held item's shadow. */
    private static final double HELD_SHADED = 0.85;
    /** A blaze rod, which the test pack's `paddle.json` draws in the hand as three half blocks in a row. */
    private static final String PADDLE = "blaze_rod";
    /** A time whose sun stands about five degrees over the eastern horizon. */
    private static final int LOW_SUN = 23550;
    /** The least angle over the horizon, in degrees, Bedrock holds every shadow light to. */
    private static final double LEAST_RISE = 10;
    /** How far west of the bar the wall's face stands. */
    private static final int BAR_TO_WALL = 10;
    /** How near the camera's eye, in blocks, stands to the player's once it has eased to it. */
    private static final double EYE_SETTLED = 0.01;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));

            groundInShadow(context, world, shaders);
            blendedBlocksShadeNothing(context, world, shaders);
            slimeShadesByItsCore(context, world, shaders);
            //? if >=26.2 {
            sulfurCubeShadesByItsCore(context, world, shaders);
            //?}
            torchAndItemFramesShade(context, world, shaders);
            ownShadow(context, world, shaders);
            ownShadowInItsBox(context, world, shaders);
            heldItemsCastOnlyInThirdPerson(context, world, shaders);
            lowSunCastsFromTenDegrees(context, world, shaders);
            airInShadow(context, world, shaders);
            closedRoom(context, world, shaders);

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    private static void groundInShadow(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int top = Stage.FLOOR + 12;
        world.getServer().runCommand("fill -1 " + top + " -1 1 " + top + " 1 minecraft:stone");
        world.getServer().runCommand("fill -8 " + Stage.FLOOR + " -8 8 " + Stage.FLOOR + " 8 minecraft:white_concrete");
        world.getServer().runCommand("tp @a 6.5 " + (Stage.FLOOR + 1) + " 6.5");
        context.waitFor(client -> client.player.getX() == 6.5);
        Worlds.waitForChunks(world);
        // The sun at noon need not stand straight up, so the shadow falls along its way across the sky.
        double sunAngle = Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle()));
        Vec3 shaded = new Vec3(0.5 + (top - Stage.FLOOR - 1) * Math.tan(sunAngle), Stage.FLOOR + 1, 0.5);
        Vec3 sunlit = new Vec3(0.5, Stage.FLOOR + 1, -5.5);
        Vec3 underside = new Vec3(0.5, top, 0.5);

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
        double javaRatio = VibrantShaders.luminance(shaders.pixelAt(shaded))
            / VibrantShaders.luminance(shaders.pixelAt(sunlit));
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        double shadedGround = VibrantShaders.luminance(shaders.pixelAt(shaded));
        double shadowRatio = shadedGround / VibrantShaders.luminance(shaders.pixelAt(sunlit));
        double shadowUnderside = VibrantShaders.luminance(shaders.pixelAt(underside));

        Assert.that(shadowRatio < javaRatio * SHADED, () -> "with Sun Shadows on the ground under the platform is "
            + shadowRatio + " of the sunlit ground's brightness, against " + javaRatio + " in Java's colours.");
        Assert.that(shadowRatio <= BEDROCK_SHADED, () -> "with Sun Shadows on the ground under the platform is "
            + shadowRatio + " of the sunlit ground's brightness.");
        Assert.that(shadowUnderside <= shadedGround * UNDERSIDE_SHADE, () -> "with Sun Shadows on the"
            + " platform's underside is " + shadowUnderside + " bright against " + shadedGround
            + " for the shaded ground under it.");
        world.getServer().runCommand("fill -1 " + top + " -1 1 " + top + " 1 minecraft:air");
        edgeStepsByTexel(context, world, shaders, false, 32);
        edgeStepsByTexel(context, world, shaders, true, 16);
    }

    /**
     * Reads a block of the ground where a platform's shadow falls at noon, a point every 32nd of a block
     * along two lines, which cross the bars of a grate and the rails. Runs on the ground
     * {@link #groundInShadow} laid, from where it left the player.
     */
    private static void blendedBlocksShadeNothing(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int top = Stage.FLOOR + 12;
        double sunAngle = Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle()));
        double centre = 0.5 + (top - Stage.FLOOR - 1) * Math.tan(sunAngle);
        List<Vec3> under = IntStream.range(0, 2 * READ_CELLS).mapToObj(index -> new Vec3(
            centre - 0.5 + (index % READ_CELLS + 0.5) / READ_CELLS, Stage.FLOOR + 1,
            index < READ_CELLS ? 0.3 : 0.8)).toList();
        Vec3 sunlit = new Vec3(0.5, Stage.FLOOR + 1, -5.5);
        String platform = "fill -1 " + top + " -1 1 " + top + " 1 minecraft:";
        String above = "fill -1 " + (top + 1) + " -1 1 " + (top + 1) + " 1 minecraft:";

        List<String> platforms = List.of("glass", "tinted_glass", "copper_grate", "rail", "iron_bars", "stone");
        for (String block : platforms) {
            boolean rails = block.equals("rail");
            world.getServer().runCommand(platform + (rails ? "glass" : block));
            if (rails) world.getServer().runCommand(above + block);
            context.waitTicks(10);
            double open = VibrantShaders.luminance(shaders.pixelAt(sunlit));
            double darkest = IntStream.of(shaders.pixelsAt(new Vec3(centre, Stage.FLOOR + 1, 0.5), under))
                .mapToDouble(VibrantShaders::luminance).min().orElseThrow() / open;
            if (block.equals("stone") || block.equals("iron_bars")) {
                Assert.that(darkest <= BEDROCK_SHADED, () -> "the ground under a platform of " + block + " is "
                    + darkest + " of the sunlit ground's brightness, so the points read miss the shadow.");
            } else {
                Assert.that(darkest >= UNSHADED, () -> "the ground under a platform of " + block + " is as dark as "
                    + darkest + " of the sunlit ground, where Bedrock's blended blocks cast no shadow.");
            }
            world.getServer().runCommand(above + "air");
            world.getServer().runCommand(platform + "air");
        }
    }

    /**
     * Reads the ground under a slime of size 8 hung six blocks over it at noon. Its gel is four blocks
     * wide and its core three.
     */
    private static void slimeShadesByItsCore(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        world.getServer().runCommand("difficulty easy");
        shadesByItsCore(context, world, shaders, "slime", "{Size:7,NoAI:1b,NoGravity:1b,Rotation:[90f,0f]}",
            1.75);
        world.getServer().runCommand("difficulty peaceful");
        context.waitTicks(10);
    }

    //? if >=26.2 {
    /**
     * Reads the ground under a large sulfur cube of four times its size. Its outer layer is four and a
     * half blocks wide and its core four.
     */
    private static void sulfurCubeShadesByItsCore(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        shadesByItsCore(context, world, shaders, "sulfur_cube",
            "{Size:1,NoAI:1b,NoGravity:1b,Rotation:[90f,0f],attributes:[{id:\"minecraft:scale\",base:4}]}",
            2.125);
        world.getServer().runCommand("kill @e[type=minecraft:sulfur_cube]");
        context.waitTicks(30);
    }
    //?}

    /**
     * Hangs a `mob` facing west six blocks over the ground at noon and reads the ground under its core
     * and, `gel` blocks north and south of its middle, under its outer layer alone. Runs on the ground
     * {@link #groundInShadow} laid, from where it left the player.
     */
    private static void shadesByItsCore(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, String mob, String data, double gel) {
        int bottom = Stage.FLOOR + 7;
        double sunAngle = Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle()));
        double centre = 0.5 + (bottom + 2 - Stage.FLOOR - 1) * Math.tan(sunAngle);
        Vec3 sunlit = new Vec3(0.5, Stage.FLOOR + 1, -5.5);
        world.getServer().runCommand("summon minecraft:" + mob + " 0.5 " + bottom + " 0.5 " + data);
        context.waitTicks(20);

        double open = VibrantShaders.luminance(shaders.pixelAt(sunlit));
        double core = VibrantShaders.luminance(shaders.pixelAt(new Vec3(centre, Stage.FLOOR + 1, 0.5))) / open;
        double north = VibrantShaders.luminance(shaders.pixelAt(new Vec3(centre, Stage.FLOOR + 1, 0.5 - gel))) / open;
        double south = VibrantShaders.luminance(shaders.pixelAt(new Vec3(centre, Stage.FLOOR + 1, 0.5 + gel))) / open;

        Assert.that(core <= BEDROCK_SHADED, () -> "the ground under the core of a " + mob + " is " + core
            + " of the sunlit ground's brightness.");
        Assert.that(Math.min(north, south) >= UNSHADED, () -> "the ground under the outer layer of a " + mob
            + " beside its core is " + north + " and " + south
            + " of the sunlit ground's brightness, where that layer casts no shadow.");
    }

    /**
     * Reads the ground where a torch standing on a block of glass, an item frame lying flat and one
     * facing south cast their shadows at noon, a point every 32nd of a block along each shadow. Runs on
     * the ground {@link #groundInShadow} laid, from where it left the player.
     */
    private static void torchAndItemFramesShade(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int top = Stage.FLOOR + 12;
        double tan = Math.tan(Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle())));
        double height = top - Stage.FLOOR - 1;
        Vec3 sunlit = new Vec3(0.5, Stage.FLOOR + 1, -5.5);
        String frame = "summon minecraft:item_frame 0 " + top + " 0 {Fixed:1b,Facing:";
        String noFrame = "kill @e[type=minecraft:item_frame]";

        world.getServer().runCommand("setblock 0 " + top + " 0 minecraft:glass");
        world.getServer().runCommand("setblock 0 " + (top + 1) + " 0 minecraft:torch");
        shaded(context, shaders, "a torch", sunlit, 0.4375 + (height + 1) * tan,
            0.5625 + (height + 1.625) * tan, 0.5);
        world.getServer().runCommand("setblock 0 " + (top + 1) + " 0 minecraft:air");
        world.getServer().runCommand("setblock 0 " + top + " 0 minecraft:air");
        world.getServer().runCommand(frame + "1b}");
        shaded(context, shaders, "an item frame lying flat", sunlit, 0.125 + height * tan, 0.875 + height * tan, 0.5);
        world.getServer().runCommand(noFrame);
        world.getServer().runCommand(frame + "3b}");
        shaded(context, shaders, "an item frame facing south", sunlit, 0.125 + (height + 0.125) * tan,
            0.875 + (height + 0.875) * tan, 1.0 / READ_CELLS);
        world.getServer().runCommand(noFrame);
    }

    /** Fails unless some ground between `from` and `to` along x at `z` lies in the shadow of `what`. */
    private static void shaded(ClientGameTestContext context, VibrantShaders shaders, String what, Vec3 sunlit,
        double from, double to, double z) {
        context.waitTicks(10);
        List<Vec3> points = IntStream.range(0, (int) Math.ceil((to - from) * READ_CELLS))
            .mapToObj(index -> new Vec3(from + (index + 0.5) / READ_CELLS, Stage.FLOOR + 1, z)).toList();
        double open = VibrantShaders.luminance(shaders.pixelAt(sunlit));
        double darkest = IntStream.of(shaders.pixelsAt(new Vec3((from + to) / 2, Stage.FLOOR + 1, z), points))
            .mapToDouble(VibrantShaders::luminance).min().orElseThrow() / open;
        Assert.that(darkest <= BEDROCK_SHADED, () -> "the ground under " + what + " is " + darkest
            + " of the sunlit ground's brightness, so it casts no sun shadow.");
    }

    /**
     * Reads the ground where the shadow of the player's hips falls at noon, in first person, against the
     * same ground with the player a spectator.
     */
    private static void ownShadow(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        world.getServer().runCommand("tp @a 4.5 " + (Stage.FLOOR + 1) + " 4.5");
        context.waitFor(client -> client.player.getX() == 4.5);
        Worlds.waitForChunks(world);
        double sunAngle = Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle()));
        Vec3 shadow = new Vec3(4.5 + 0.9 * Math.tan(sunAngle), Stage.FLOOR + 1, 4.5);
        double cast = VibrantShaders.luminance(shaders.pixelAt(shadow));
        world.getServer().runCommand("gamemode spectator @a");
        context.waitFor(client -> client.player.isSpectator());
        double none = VibrantShaders.luminance(shaders.pixelAt(shadow));
        world.getServer().runCommand("gamemode creative @a");
        context.waitFor(client -> !client.player.isSpectator());
        Assert.that(cast <= none * OWN_SHADOW, () -> "in first person the ground where the player's own shadow"
            + " falls is " + cast + " bright against " + none + " with the player a spectator.");
    }

    /**
     * Reads the ground under the shadow of a giant player's shins and chest in a morning sun, in first
     * person, against the same ground with the player a spectator. Bedrock casts the first person body
     * shadow only from what lies inside a box 1.09 blocks either side across the light round a point
     * 0.71 blocks under the eye, so the chest, beside that point, shades the ground and the shins, three
     * blocks under it, do not.
     */
    private static void ownShadowInItsBox(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        world.getServer().runCommand("time set " + MORNING);
        world.getServer().runCommand("attribute @p minecraft:scale base set " + GIANT);
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " 0.5");
        // The first person box stands round the camera, whose eye eases toward the grown player's over
        // several ticks, and the camera's sun angle eases over the tick after the clock moved. Read while
        // either moves, the sun put the chest's point beside the feet and the box under the chest.
        context.waitFor(client -> {
            EnvironmentAttributeProbe probe = PlatformRender.mainCamera(client).attributeProbe();
            float sun = probe.getValue(EnvironmentAttributes.SUN_ANGLE, 1f);
            double eyeGap = PlatformRender.mainCamera(client).position().y - client.player.getEyeY();
            return client.player.getX() == 0.5 && client.player.getScale() == GIANT
                && probe.getValue(EnvironmentAttributes.SUN_ANGLE, 0f) == sun
                && Mth.degreesDifferenceAbs(sun, 0) > MORNING_SUN && Math.abs(eyeGap) < EYE_SETTLED;
        });
        Worlds.waitForChunks(world);
        double tan = Math.tan(Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle())));
        double eye = context.computeOnClient(client -> client.player.getEyeHeight());
        Vec3 shins = new Vec3(0.5 + tan, Stage.FLOOR + 1, 0.5);
        Vec3 chest = new Vec3(0.5 + (eye - 1) * tan, Stage.FLOOR + 1, 0.5);
        double shinsCast = VibrantShaders.luminance(shaders.pixelAt(shins));
        double chestCast = VibrantShaders.luminance(shaders.pixelAt(chest));
        world.getServer().runCommand("gamemode spectator @a");
        context.waitFor(client -> client.player.isSpectator());
        double shinsNone = VibrantShaders.luminance(shaders.pixelAt(shins));
        double chestNone = VibrantShaders.luminance(shaders.pixelAt(chest));
        world.getServer().runCommand("gamemode creative @a");
        world.getServer().runCommand("attribute @p minecraft:scale base set 1");
        world.getServer().runCommand("time set noon");
        context.waitFor(client -> !client.player.isSpectator() && client.player.getScale() == 1);
        Assert.that(chestCast <= chestNone * OWN_SHADOW, () -> "in first person the ground where a giant player's"
            + " chest casts its shadow is " + chestCast + " bright against " + chestNone + " with the player a"
            + " spectator.");
        Assert.that(shinsCast >= shinsNone * OUTSIDE_THE_BOX, () -> "in first person the ground where a giant"
            + " player's shins would cast their shadow, outside Bedrock's first person box, is " + shinsCast
            + " bright against " + shinsNone + " with the player a spectator.");
    }

    /**
     * Reads the ground west of a player holding a shield in each hand in a morning sun, in first person
     * and from in front in third person, against the same ground with a gold nugget in each hand.
     */
    private static void heldItemsCastOnlyInThirdPerson(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        world.getServer().runCommand("time set " + MORNING);
        world.getServer().runCommand("tp @a 2.5 " + (Stage.FLOOR + 1) + " 0.5");
        context.waitFor(client -> client.player.getX() == 2.5);
        Worlds.waitForChunks(world);
        List<Vec3> ground = IntStream.range(0, 32 * 40).mapToObj(index -> new Vec3(
            -0.5 + (index % 40 + 0.5) / 16, Stage.FLOOR + 1, -0.7 + (index / 40 + 0.5) / 16)).toList();

        context.getInput().lookAt(90, 45);
        int firstShields = darkenedByHeldItems(context, world, shaders, ground, "shield");
        int firstPaddles = darkenedByHeldItems(context, world, shaders, ground, PADDLE);
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_FRONT));
        context.getInput().lookAt(90, -45);
        int thirdShields = darkenedByHeldItems(context, world, shaders, ground, "shield");
        int thirdPaddles = darkenedByHeldItems(context, world, shaders, ground, PADDLE);
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        world.getServer().runCommand("time set noon");
        context.waitTicks(5);
        heldCasts(firstShields, thirdShields, "a shield");
        heldCasts(firstPaddles, thirdPaddles, "the test pack's attachable of a blaze rod");
    }

    private static void heldCasts(int firstPerson, int thirdPerson, String what) {
        Assert.that(firstPerson <= ARM_BOB_POINTS, () -> "in first person " + firstPerson + " points of the ground"
            + " are darker with " + what + " in each hand than with a gold nugget in each, where Bedrock casts no"
            + " shadow of a held item.");
        Assert.that(thirdPerson >= HELD_SHADOW_POINTS, () -> "in third person only " + thirdPerson + " points of the"
            + " ground are darker with " + what + " in each hand than with a gold nugget in each.");
    }

    /**
     * How many of the `ground` points the frame shows are darker with `item` in each hand than with a
     * gold nugget in each. Any held item poses the arm alike, so only the items' own shadows differ.
     */
    private static int darkenedByHeldItems(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, List<Vec3> ground, String item) {
        hold(context, world, "gold_nugget");
        VibrantShaders.exposeAfresh(context);
        context.waitTicks(3);
        VibrantShaders.heldExposure = true;
        int width = context.computeOnClient(client -> PlatformRender.mainRenderTarget(client).width);
        int[] nuggets = shaders.frame();
        int height = nuggets.length / width;
        hold(context, world, item);
        int[] held = shaders.frame();
        hold(context, world, "air");
        VibrantShaders.heldExposure = false;
        List<int[]> places = shaders.placesOf(ground, width, height).stream()
            .filter(place -> place != null && place[0] >= 0 && place[0] < width && place[1] >= 0 && place[1] < height)
            .toList();
        Assert.that(places.size() >= 100, () -> "the frame shows only " + places.size() + " of the points read.");
        return (int) places.stream().map(place -> place[1] * width + place[0])
            .filter(at -> VibrantShaders.luminance(held[at]) < HELD_SHADED * VibrantShaders.luminance(nuggets[at]))
            .count();
    }

    /** Puts `item` in both of the player's hands and lets the frames draw it. */
    private static void hold(ClientGameTestContext context, TestSingleplayerContext world, String item) {
        world.getServer().runCommand("item replace entity @p weapon.mainhand with minecraft:" + item);
        world.getServer().runCommand("item replace entity @p weapon.offhand with minecraft:" + item);
        context.waitTicks(10);
    }

    /**
     * Reads the east face of a wall of white concrete in a sun about five degrees up, with a stone bar
     * {@link #BAR_TO_WALL} blocks east of it. The bar's shadow falls on the wall in the band the held ten
     * degree light gives it, and the band the sun itself would give it stays lit.
     */
    private static void lowSunCastsFromTenDegrees(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int wallFace = -6;
        int bar = Stage.FLOOR + 4;
        world.getServer().runCommand("time set " + LOW_SUN);
        world.getServer().runCommand("fill -7 " + (Stage.FLOOR + 1) + " -4 -7 " + (Stage.FLOOR + 7) + " 4"
            + " minecraft:white_concrete");
        world.getServer().runCommand("fill " + (wallFace + BAR_TO_WALL) + " " + bar + " -4 " + (wallFace + BAR_TO_WALL)
            + " " + bar + " 4 minecraft:stone");
        world.getServer().runCommand("gamemode spectator @a");
        world.getServer().runCommand("tp @a -0.5 " + (Stage.FLOOR + 2) + " 6.5");
        context.waitFor(client -> client.player.isSpectator() && client.player.getZ() == 6.5);
        Worlds.waitForChunks(world);
        context.waitTicks(5);
        float sunAngle = context.computeOnClient(client -> CameraSkyLight.sunAngle());
        double rise = 90 - Math.abs(Mth.wrapDegrees(sunAngle));
        Assert.that(rise > 3.5 && rise < 6.5, () -> "the sun at " + LOW_SUN + " stands " + rise
            + " degrees up, where the test needs about five.");
        // The bar's shadow on the wall: from the ray past its western foot to the one past its eastern top.
        double sunDrop = Math.tan(Math.toRadians(rise));
        double heldDrop = Math.tan(Math.toRadians(LEAST_RISE));
        double underSun = bar + 0.5 - (BAR_TO_WALL + 0.5) * sunDrop;
        double underHeld = bar + 0.5 - (BAR_TO_WALL + 0.5) * heldDrop;
        Vec3 sunBand = new Vec3(wallFace + 1e-3, underSun, 0.5);
        Vec3 heldBand = new Vec3(wallFace + 1e-3, underHeld, 0.5);
        Vec3 sunlit = new Vec3(wallFace + 1e-3, bar + 2.5, 0.5);
        int[] pixels = shaders.pixelsAt(sunBand, List.of(sunBand, heldBand, sunlit));
        double open = VibrantShaders.luminance(pixels[2]);
        double sunShare = VibrantShaders.luminance(pixels[0]) / open;
        double heldShare = VibrantShaders.luminance(pixels[1]) / open;
        world.getServer().runCommand("fill -7 " + (Stage.FLOOR + 1) + " -4 -7 " + (Stage.FLOOR + 7) + " 4"
            + " minecraft:air");
        world.getServer().runCommand("fill " + (wallFace + BAR_TO_WALL) + " " + bar + " -4 " + (wallFace + BAR_TO_WALL)
            + " " + bar + " 4 minecraft:air");
        world.getServer().runCommand("gamemode creative @a");
        world.getServer().runCommand("time set noon");
        context.waitFor(client -> !client.player.isSpectator());
        Assert.that(heldShare <= BEDROCK_SHADED, () -> "under a sun " + rise + " degrees up the wall where a ten degree"
            + " light puts the bar's shadow is " + heldShare + " of the sunlit wall's brightness.");
        Assert.that(sunShare >= UNSHADED, () -> "under a sun " + rise + " degrees up the wall where the sun itself"
            + " would put the bar's shadow is " + sunShare + " of the sunlit wall's brightness, where Bedrock"
            + " casts from ten degrees.");
    }

    /**
     * Reads the ground across the eastern edge of a platform's shadow at two points in each 32nd of a
     * block, with Blocky Shadow Detail at 16 and the override `overridden`, which gives `texels`.
     * The platform stands at the height that puts the edge within a quarter cell of an odd 32nd of a
     * block, so a face lit at the middle of each 32nd steps there and one lit at the middle of each
     * 16th steps at an even 32nd. Every point is read in one frame centred on the edge, and again in
     * frames looking past it, where the edge has to step at the same point.
     * Read from a block and a half away, a pixel covers a few hundredths of a cell.
     */
    private static void edgeStepsByTexel(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders, boolean overridden, int texels) {
        context.runOnClient(client -> {
            ShadowTexels.OPTION.set(ShadowTexels.SIXTEEN);
            ShadowTexels.OVERRIDE.set(overridden);
        });
        // At noon the sun stands overhead and every edge of a block's shadow lies on the block grid.
        world.getServer().runCommand("time set 5000");
        context.waitTicks(5);
        double sunAngle = Math.toRadians(context.computeOnClient(client -> CameraSkyLight.sunAngle()));
        int height = 0;
        double edge = 0;
        for (int above = 6; above <= 24 && height == 0; above++) {
            double at = 2 + above * Math.tan(sunAngle);
            double place = (at - Math.floor(at)) * READ_CELLS;
            long boundary = Math.round(place);
            if (boundary % 2 == 1 && Math.abs(place - boundary) < 0.25 && boundary > 1 && boundary < READ_CELLS - 1) {
                height = above;
                edge = at;
            }
        }
        Assert.that(height > 0, "no platform height from 6 to 24 puts the shadow's edge at an odd 32nd of a block"
            + " under a sun at " + Math.toDegrees(sunAngle) + " degrees.");
        int top = Stage.FLOOR + 1 + height;
        world.getServer().runCommand("fill -1 " + top + " -1 1 " + top + " 1 minecraft:stone");
        double ground = Stage.FLOOR + 1;
        double from = Math.floor(edge);
        world.getServer().runCommand(String.format(java.util.Locale.ROOT, "tp @a %.4f %d 2.0", edge, Stage.FLOOR + 1));
        context.waitFor(client -> Math.abs(client.player.getZ() - 2) < 1e-3);
        Worlds.waitForChunks(world);
        List<Vec3> points = IntStream.range(0, 2 * READ_CELLS)
            .mapToObj(half -> new Vec3(from + (half + 0.5) / (2 * READ_CELLS), ground, READ_Z)).toList();
        List<Vec3> aims = List.of(new Vec3(edge, ground, READ_Z), new Vec3(from + 0.5, ground, -1.5),
            new Vec3(from + 1.3, ground, READ_Z));
        List<double[]> frames = aims.stream().map(aim -> IntStream.of(shaders.pixelsAt(aim, points))
            .mapToDouble(VibrantShaders::luminance).toArray()).toList();
        double[] centred = frames.getFirst();
        double[] cells = new double[READ_CELLS];
        for (int cell = 0; cell < READ_CELLS; cell++) {
            double first = centred[2 * cell];
            double second = centred[2 * cell + 1];
            double at = from + cell / (double) READ_CELLS;
            Assert.that(Math.abs(first - second) <= Math.max(SAME_TEXEL, SAME_TEXEL_SHARE * first),
                () -> "with Sun Shadows on two points of the cell"
                + " of the ground at x = " + at + " are " + first + " and " + second + " bright.");
            cells[cell] = first;
        }
        int stepAt = largestStep(cells);
        double step = Math.abs(cells[stepAt] - cells[stepAt - 1]);
        double expected = (edge - from) * READ_CELLS;
        Assert.that(step >= EDGE_STEP, () -> "the ground across x = " + from + " changes by at most " + step
            + " from one cell to the next, so the shadow's edge is not there.");
        int parity = texels == 32 ? 1 : 0;
        Assert.that(stepAt % 2 == parity, () -> "with " + texels + " shadow texels a block"
            + " the shadow's edge steps at the " + stepAt + "th 32nd of a block, where"
            + " it falls at " + expected + ": the face is not lit at the middle of each of its "
            + texels + " cells a block.");
        for (int index = 1; index < aims.size(); index++) {
            Vec3 aim = aims.get(index);
            int seenAt = largestStep(frames.get(index));
            Assert.that(seenAt == 2 * stepAt, () -> "the shadow's edge steps at the " + stepAt + "th 32nd of a"
                + " block in the frame centred on it and at the " + seenAt / 2.0 + "th in one frame looking at "
                + aim + ".");
        }
        context.runOnClient(client -> ShadowTexels.OVERRIDE.set(false));
        world.getServer().runCommand("fill -1 " + top + " -1 1 " + top + " 1 minecraft:air");
        world.getServer().runCommand("time set noon");
        context.waitTicks(5);
    }

    /** The cell whose brightness differs most from the cell before it. */
    private static int largestStep(double[] cells) {
        return IntStream.range(1, cells.length).boxed()
            .max(java.util.Comparator.comparingDouble(cell -> Math.abs(cells[cell] - cells[cell - 1]))).orElseThrow();
    }

    private static void airInShadow(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " 0.5 0 0");
        context.waitFor(client -> client.player.getX() == 0.5 && client.player.getYRot() == 0);
        world.getServer().runCommand("fill -6 112 " + WALL + " 6 132 " + WALL + " minecraft:black_concrete");
        world.getServer().runCommand("fillbiome -12 108 -12 12 136 40 minecraft:plains");
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
        Worlds.waitForChunks(world);
        Vec3 wall = new Vec3(0.5, Stage.FLOOR + 2.62, WALL);
        String ceiling = "fill -12 " + (Stage.FLOOR + 5) + " -4 12 " + (Stage.FLOOR + 5) + " " + (WALL - 4) + " ";

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
        int openWithout = shaders.pixelAt(wall) >> 16 & 0xFF;
        world.getServer().runCommand(ceiling + "minecraft:stone");
        context.waitTicks(10);
        VibrantShaders.waitForCameraSkyLight(context);
        int roofedWithout = shaders.pixelAt(wall) >> 16 & 0xFF;

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        int roofedWith = shaders.pixelAt(wall) >> 16 & 0xFF;
        world.getServer().runCommand(ceiling + "minecraft:air");
        context.waitTicks(10);
        VibrantShaders.waitForCameraSkyLight(context);
        int openWith = shaders.pixelAt(wall) >> 16 & 0xFF;
        world.getServer().runCommand("bedrock fog @a pop haze");

        int shaftLoss = openWith - roofedWith - (openWithout - roofedWithout);
        Assert.that(shaftLoss >= SHAFT_LOSS, () -> "with Sun Shadows on a ceiling over the air took only " + shaftLoss
            + " more of the wall's red than with it off: " + openWith + " to " + roofedWith + " against "
            + openWithout + " to " + roofedWithout + ".");
    }


    private static void closedRoom(ClientGameTestContext context, TestSingleplayerContext world,
        VibrantShaders shaders) {
        int floor = Stage.FLOOR + 1;
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6"
            + " minecraft:white_concrete hollow");
        world.getServer().runCommand("setblock 0 " + (floor + 3) + " 0 minecraft:light");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 0.5");
        context.waitFor(client -> client.player.getY() == floor + 1);
        Worlds.waitForChunks(world);
        List<Vec3> faces = List.of(new Vec3(2.5, floor + 1, -3.5), new Vec3(-5, floor + 2.5, -2.5),
            new Vec3(2.5, floor + 6, -2.5));

        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
            VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false);
            VibrantParts.set(VibrantVisuals.COLOUR_GRADING, false);
        });
        List<Integer> java = faces.stream().map(shaders::pixelAt).toList();
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
        List<Integer> shadowed = faces.stream().map(shaders::pixelAt).toList();
        world.getServer().runCommand("bedrock fog @a push tp:haze haze");
        Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
            () -> "the pushed tp:haze never reached the client.");
        int clear = shaders.pixelAt(faces.get(1));
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
        int hazy = shaders.pixelAt(faces.get(1));
        world.getServer().runCommand("bedrock fog @a pop haze");
        world.getServer().runCommand("fill -6 " + floor + " -6 6 " + (floor + 6) + " 6 minecraft:air");

        for (int face = 0; face < faces.size(); face++) {
            int javaPixel = java.get(face);
            int shadowPixel = shadowed.get(face);
            double kept = VibrantShaders.linearLuminance(shadowPixel, true)
                / VibrantShaders.linearLuminance(javaPixel, false);
            Assert.that(kept >= ROOM_KEPT, () -> "with Sun Shadows on and Colour Grading off a closed room's"
                + " face is " + Integer.toHexString(shadowPixel & 0xFFFFFF) + " against "
                + Integer.toHexString(javaPixel & 0xFFFFFF) + " in Java's colours, " + kept + " of it in linear"
                + " light, where the exposed frame keeps at least " + ROOM_KEPT + ".");
        }
        for (int shift = 0; shift <= 16; shift += 8) {
            int clearChannel = clear >> shift & 0xFF;
            int hazyChannel = hazy >> shift & 0xFF;
            Assert.that(hazyChannel <= clearChannel + CHANNEL_TOLERANCE, () -> "the haze in a closed room turned its"
                + " wall from " + Integer.toHexString(clear & 0xFFFFFF) + " to " + Integer.toHexString(hazy & 0xFFFFFF)
                + ", lit from outside.");
        }
    }
}
