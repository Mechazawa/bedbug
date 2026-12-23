package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;


/**
 * Bedbug Vibrant lets the sun through a texel that scatters light under its surface, as Bedrock does.
 *
 * `tp:veil` and `tp:cloth` are the same green panel, two pixels thick and standing north to south, and
 * only the veil's texture set states a subsurface share, a whole one. In the afternoon the sun stands
 * in the west, so their east faces see it from behind. The cloth's east face keeps only the ambient
 * light. The veil's takes the light the panel lets through as well, `T (0.307 - NL) / 1.307^2` of the
 * sun at its albedo, `T` being what the panel's thickness along the light lets through. The cloth's
 * west face takes the sun as any rough dielectric does, which is read as what it loses once a stone
 * roof high in the west shades it. So the light from behind is weighed against the light in front, in
 * the light the pack lit them with before the colour grade, and against what {@link SurfaceLight}
 * gives the two faces from where the camera stood. The specular light the front face also takes is
 * the same for any albedo, so it is worked out at the albedo the texture paints.
 *
 * The roof also stands between the veil and the sun. A block of stone lets nothing through, so the
 * veil's east face is then no brighter than the cloth's.
 *
 * Bedrock's forward pass scatters light in a translucent block the same way (FINDINGS-RE section 91.3).
 * `tp:frost` and `tp:glaze` are whole cubes of the same green at half alpha, drawn blended, floating so
 * no occlusion darkens them, and only the frost scatters. Neither stands in the shadow map, so the sun
 * comes through the frost whole. The frost's east face shows over the glaze's what `SurfaceLight` gives
 * a face lit from behind, read against what the glaze's west face loses under the roof, which is what
 * it takes from the sun in front. Both are seen at the cubes' alpha over a wall of black concrete
 * far behind them, low enough to leave the sun alone: over the sky the frame's shared exponent is the
 * sky's, and the few hundredths the sun gives a face fell within a step or two of it. Under the roof
 * the frost shows no more than the glaze.
 *
 * A point light takes the wrap and the back term as the sun does (section 91.1). In a closed room of
 * stone two torches stand two blocks west of a veil and a cloth, mirrored about the plane between the
 * panels, so each panel takes the same light. Under Point Lights the veil's east face takes over the
 * cloth's the light from behind `SurfaceLight` gives it from both torches; under Standard the two read
 * alike, and under Point Lights too once a wall of stone stands across the room between the torches and
 * the panels.
 */
public final class SubsurfaceClientGameTest implements FabricClientGameTest {
    private static final int AFTERNOON = 9000;
    /** The panel's thickness in blocks, along X. */
    private static final double PANEL = 2 / 16.0;
    /** How far the shadow map's normal offset moves a texel off its face, at a light along the face. */
    private static final double NORMAL_OFFSET = 0.065;
    /** The green of the panels' texture, over 255, and the shade Java gives a face turned east or west. */
    private static final float GREEN = 220 / 255f;
    private static final float SIDE_SHADE = 0.6f;
    /**
     * The shadow map gives the panel a little more thickness than its two pixels along the light: its
     * texels sample the west face, which the light crosses at a slant, a little off the receiver's line,
     * and the vertex colour's occlusion moves the albedo the specular share is weighed against.
     */
    private static final double TOLERANCE = 0.2;
    /** What the veil may show over the cloth under the roof, as a share of what it shows in the open. */
    private static final double ROOFED = 0.1;
    /** The emission and the colour's green of a torch, as a point light. */
    private static final float TORCH = 14;
    private static final float TORCH_GREEN = 0xE3 / 255f;
    /**
     * What the veil's light from behind the torches may miss Bedrock's arithmetic by: Java draws a
     * torch's light from its block's middle, a little off the flame, and the panel's texels are lit at
     * the middle of their cell under blocky shadows.
     */
    private static final double POINT_TOLERANCE = 0.3;
    /** The room's west wall, and where its panels and torches stand along X. */
    private static final int ROOM_WEST = 14;
    private static final int ROOM_PANEL = 20;
    private static final int ROOM_TORCH = 18;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set " + AFTERNOON);
            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("setblock 0 " + floor + " -2 tp:veil");
            world.getServer().runCommand("setblock 0 " + floor + " -5 tp:cloth");
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 2 tp:frost");
            world.getServer().runCommand("setblock 0 " + (floor + 1) + " 5 tp:glaze");
            // Walls of black concrete behind the cubes as either side's camera sees them.
            world.getServer().runCommand("fill -13 " + floor + " -10 -13 " + (floor + 4) + " 16"
                + " minecraft:black_concrete");
            world.getServer().runCommand("fill 13 " + floor + " -10 13 " + (floor + 4) + " 16"
                + " minecraft:black_concrete");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                Platform.hideHud(client, true);
            });
            Worlds.waitForChunks(world);

            double height = floor + 0.5;
            Vec3 veilEast = new Vec3(9.2 / 16, height, -1.5);
            Vec3 clothEast = new Vec3(9.2 / 16, height, -4.5);
            Vec3 clothWest = new Vec3(6.8 / 16, height, -4.5);
            Vec3 eastEye = stand(context, world, 3.5, floor, -3);
            Vector3f veilBehind = BlockPbrClientGameTest.ungraded(context, veilEast);
            Vector3f clothBehind = BlockPbrClientGameTest.ungraded(context, clothEast);
            Vec3 westEye = stand(context, world, -3.5, floor, -3);
            Vector3f clothFront = BlockPbrClientGameTest.ungraded(context, clothWest);
            Vec3 frostEast = new Vec3(1.01, floor + 1.5, 2.5);
            Vec3 glazeEast = new Vec3(1.01, floor + 1.5, 5.5);
            Vec3 cubeEye = stand(context, world, 3.5, floor, 4);
            Vector3f frostBehind = BlockPbrClientGameTest.ungraded(context, frostEast);
            Vector3f glazeBehind = BlockPbrClientGameTest.ungraded(context, glazeEast);
            Vec3 glazeWest = new Vec3(-0.01, floor + 1.5, 5.5);
            Vec3 cubeWestEye = stand(context, world, -3.5, floor, 4);
            Vector3f glazeFront = BlockPbrClientGameTest.ungraded(context, glazeWest);

            // High enough in the west to leave the panels' sky light and the camera's alone.
            world.getServer().runCommand("fill -10 " + (floor + 10) + " -8 -5 " + (floor + 10) + " 7 minecraft:stone");
            Worlds.waitForChunks(world);
            Vector3f clothShaded = BlockPbrClientGameTest.ungraded(context, clothWest);
            stand(context, world, 3.5, floor, -3);
            Vector3f veilRoofed = BlockPbrClientGameTest.ungraded(context, veilEast);
            Vector3f clothRoofed = BlockPbrClientGameTest.ungraded(context, clothEast);
            stand(context, world, 3.5, floor, 4);
            Vector3f frostRoofed = BlockPbrClientGameTest.ungraded(context, frostEast);
            Vector3f glazeRoofed = BlockPbrClientGameTest.ungraded(context, glazeEast);
            stand(context, world, -3.5, floor, 4);
            Vector3f glazeShaded = BlockPbrClientGameTest.ungraded(context, glazeWest);
            float sunAngle = context.computeOnClient(client -> CameraSkyLight.sunAngle());

            PointReading points = pointLights(context, world, floor);

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            Vector3f light = SurfaceLight.lightDirection(sunAngle);
            double sine = -light.x;
            double thickness = Math.min(PANEL / sine + NORMAL_OFFSET * (1 - sine) * sine, 1);
            float transmission = (float) (1 - thickness * thickness * (3 - 2 * thickness));
            double back = direct(new Vector3f(1, 0, 0), towards(eastEye, veilEast), light,
                new SurfaceLight.Scattering(1, transmission));
            double front = direct(new Vector3f(-1, 0, 0), towards(westEye, clothWest), light,
                SurfaceLight.Scattering.NONE);
            double wanted = back / front;
            double through = veilBehind.y - clothBehind.y;
            double sunlit = clothFront.y - clothShaded.y;
            Assert.near(through / sunlit / wanted, 1, TOLERANCE, "the green tp:veil's east face lets through from"
                + " the afternoon sun behind it, over what tp:cloth's west face takes from the sun (" + through
                + " over " + sunlit + "), against the " + wanted + " SurfaceLight gives a panel " + PANEL
                + " blocks thick lit from " + light);
            double roofed = veilRoofed.y - clothRoofed.y;
            Assert.that(roofed < through * ROOFED, () -> "with a roof of stone between it and the sun tp:veil's east"
                + " face still shows " + roofed + " over tp:cloth's, against " + through + " in the open.");

            double frostThrough = frostBehind.y - glazeBehind.y;
            double glazeSunlit = glazeFront.y - glazeShaded.y;
            double frostWanted = direct(new Vector3f(1, 0, 0), towards(cubeEye, frostEast), light,
                new SurfaceLight.Scattering(1, 1)) / direct(new Vector3f(-1, 0, 0), towards(cubeWestEye, glazeWest),
                light, SurfaceLight.Scattering.NONE);
            Assert.near(frostThrough / glazeSunlit / frostWanted, 1, TOLERANCE, "the green tp:frost's east face lets"
                + " through from the afternoon sun behind it, over what tp:glaze's west face takes from the sun ("
                + frostThrough + " over " + glazeSunlit + "), against the " + frostWanted + " SurfaceLight gives a"
                + " translucent cube that lets all of it through");
            double frostRoofedThrough = frostRoofed.y - glazeRoofed.y;
            Assert.that(frostRoofedThrough < frostThrough * ROOFED, () -> "with a roof of stone between it and the"
                + " sun tp:frost's east face still shows " + frostRoofedThrough + " over tp:glaze's, against "
                + frostThrough + " in the open.");

            Assert.that(Math.abs(points.standard()) < points.wanted() * ROOFED, () -> "under Standard, which draws"
                + " no point lights, tp:veil's east face shows " + points.standard() + " over tp:cloth's.");
            Assert.near(points.lit() / points.wanted(), 1, POINT_TOLERANCE, "the green tp:veil's east face lets"
                + " through from the torches behind it under Point Lights, " + points.lit() + " over tp:cloth's,"
                + " against the " + points.wanted() + " SurfaceLight gives it");
            Assert.that(Math.abs(points.walled()) < points.wanted() * ROOFED, () -> "under Point Lights, with a wall"
                + " of stone between it and the torches, tp:veil's east face shows " + points.walled()
                + " over tp:cloth's.");
        }
    }

    /**
     * The veil's east face over the cloth's in the closed room, under Point Lights and under Standard,
     * then under Point Lights with a wall of stone across the room between the torches and the panels,
     * and what SurfaceLight gives the veil's from behind under Point Lights.
     */
    private record PointReading(double lit, double standard, double walled, double wanted) {
    }

    private static PointReading pointLights(ClientGameTestContext context, TestSingleplayerContext world, int floor) {
        world.getServer().runCommand("time set midnight");
        world.getServer().runCommand("fill " + ROOM_WEST + " " + (floor - 1) + " -3 " + (ROOM_WEST + 10) + " "
            + (floor + 5) + " 6 minecraft:stone hollow");
        // A block up, with nothing under them, so no occlusion darkens the panels' faces, and the torches
        // on posts at their height.
        int raised = floor + 1;
        world.getServer().runCommand("setblock " + ROOM_PANEL + " " + raised + " 0 tp:veil");
        world.getServer().runCommand("setblock " + ROOM_PANEL + " " + raised + " 3 tp:cloth");
        for (int torchZ : new int[] {0, 3}) {
            world.getServer().runCommand("setblock " + ROOM_TORCH + " " + floor + " " + torchZ + " minecraft:stone");
            world.getServer().runCommand("setblock " + ROOM_TORCH + " " + raised + " " + torchZ + " minecraft:torch");
        }
        Worlds.waitForChunks(world);
        Vec3 veilEast = new Vec3(ROOM_PANEL + 9.2 / 16, raised + 0.5, 0.5);
        Vec3 clothEast = new Vec3(ROOM_PANEL + 9.2 / 16, raised + 0.5, 3.5);
        Vec3 eye = stand(context, world, ROOM_WEST + 8.5, floor, 2);

        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_LIGHTS));
        double lit = BlockPbrClientGameTest.ungraded(context, veilEast).y
            - BlockPbrClientGameTest.ungraded(context, clothEast).y;
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD));
        double standard = BlockPbrClientGameTest.ungraded(context, veilEast).y
            - BlockPbrClientGameTest.ungraded(context, clothEast).y;
        world.getServer().runCommand("fill " + (ROOM_TORCH + 1) + " " + floor + " -2 " + (ROOM_TORCH + 1) + " "
            + (floor + 4) + " 5 minecraft:stone");
        Worlds.waitForChunks(world);
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_LIGHTS));
        double walled = BlockPbrClientGameTest.ungraded(context, veilEast).y
            - BlockPbrClientGameTest.ungraded(context, clothEast).y;
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD));

        Vector3f normal = new Vector3f(1, 0, 0);
        Vector3f view = towards(eye, veilEast);
        double wanted = 0;
        for (double torchZ : new double[] {0.5, 3.5}) {
            Vector3f toward = new Vector3f((float) (ROOM_TORCH + 0.5 - veilEast.x), 0,
                (float) (torchZ - veilEast.z));
            float distance = toward.length();
            // direct() lights by SurfaceLight.DIRECT of its light, which pointLight already carries.
            float light = SurfaceLight.pointLight(TORCH, distance) * TORCH_GREEN / SurfaceLight.DIRECT;
            wanted += light * direct(normal, view, toward.normalize(), new SurfaceLight.Scattering(1, 1));
        }
        return new PointReading(lit, standard, walled, wanted);
    }

    /** Stands the player at the point and hands back where their eyes are. */
    private static Vec3 stand(ClientGameTestContext context, TestSingleplayerContext world, double x, int y,
        double z) {
        world.getServer().runCommand("tp @a " + x + " " + y + " " + z);
        context.waitFor(client -> Math.abs(client.player.getX() - x) < 0.01
            && Math.abs(client.player.getZ() - z) < 0.01);
        return context.computeOnClient(client -> client.player.getEyePosition());
    }

    private static Vector3f towards(Vec3 eye, Vec3 point) {
        return new Vector3f((float) (eye.x - point.x), (float) (eye.y - point.y), (float) (eye.z - point.z))
            .normalize();
    }

    /**
     * The green the directional light gives a face of the panels' texture through {@link SurfaceLight}:
     * what it shades under a sky light of one less what it shades under none.
     */
    private static double direct(Vector3f normal, Vector3f view, Vector3f light, SurfaceLight.Scattering scattering) {
        Vector3f albedo = new Vector3f(SurfaceLight.linear(GREEN * SIDE_SHADE));
        return lit(albedo, normal, view, light, scattering, new Vector3f(1)).y
            - lit(albedo, normal, view, light, scattering, new Vector3f()).y;
    }

    private static Vector3f lit(Vector3f albedo, Vector3f normal, Vector3f view, Vector3f light,
        SurfaceLight.Scattering scattering, Vector3f sky) {
        SurfaceLight.Light around = new SurfaceLight.Light(sky, sky, 1, new Vector3f(), new Vector3f(),
            new Vector3f(), 128, SurfaceLight.Ambient.VANILLA);
        return SurfaceLight.shade(albedo, normal, view, light, 0, 0, 1, scattering, around, 0);
    }
}
