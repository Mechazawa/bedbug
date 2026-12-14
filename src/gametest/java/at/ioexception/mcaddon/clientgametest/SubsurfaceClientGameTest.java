package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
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

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set " + AFTERNOON);
            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("setblock 0 " + floor + " -2 tp:veil");
            world.getServer().runCommand("setblock 0 " + floor + " -5 tp:cloth");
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

            // High enough in the west to leave the panels' sky light and the camera's alone.
            world.getServer().runCommand("fill -10 " + (floor + 10) + " -8 -5 " + (floor + 10) + " 1 minecraft:stone");
            Worlds.waitForChunks(world);
            Vector3f clothShaded = BlockPbrClientGameTest.ungraded(context, clothWest);
            stand(context, world, 3.5, floor, -3);
            Vector3f veilRoofed = BlockPbrClientGameTest.ungraded(context, veilEast);
            Vector3f clothRoofed = BlockPbrClientGameTest.ungraded(context, clothEast);
            float sunAngle = context.computeOnClient(client -> CameraSkyLight.sunAngle());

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
        }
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
