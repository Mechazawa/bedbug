package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * A face the sun lies exactly in the plane of is lit the same from wherever it is seen.
 *
 * Java's sun travels in the plane across east and west, so in the afternoon a face looking south
 * has the sun along it. `tp:relief` carries a normal map whose diamonds tilt their sides 45 degrees
 * toward and away from the sun, so with Sun Shadows and PBR on the side facing the sun takes its
 * light and the side facing away does not, whether or not the face itself counts as turned toward
 * the sun. The camera looks at the face from points on two arcs in front of it, ten degrees apart,
 * and the share by which the side facing the sun outshines the side facing away moves little from
 * one point to the next.
 */
public final class EdgeOnSunClientGameTest implements FabricClientGameTest {
    /**
     * The most the share by which the sunward side outshines the other side may move between two
     * neighbouring views. Lit, it rises steadily from 1.10 to 1.32 along an arc, never by more than
     * 0.04 a step. A face that counts as turned from the sun in some views and toward it in others
     * falls to between 0.89 and 1.09 in the first, jumps of up to 0.27.
     */
    private static final double SAME_LIGHT = 0.1;
    private static final double[] REACHES = {1.6, 2.4};
    private static final int WIDEST_DEGREES = 50;
    private static final int STEP_DEGREES = 10;
    private static final int PER_ARC = 2 * WIDEST_DEGREES / STEP_DEGREES + 1;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set 10500");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("fill 0 " + (floor + 1) + " -3 0 " + (floor + 2) + " -3 tp:relief");
            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, true);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true);
                PlatformRender.hideHud(client, true);
            });

            // The south face of the upper block, a sixteenth of a block in front of it, at texel row 4
            // of its upper diamonds: column 1 tilts west, toward the afternoon sun, and column 6 east.
            double row = floor + 3 - 4.5 / 16;
            double front = -1.99;
            List<Vec3> points = List.of(new Vec3(1.5 / 16, row, front), new Vec3(6.5 / 16, row, front),
                new Vec3(9.5 / 16, row, front), new Vec3(14.5 / 16, row, front));
            Vec3 centre = new Vec3(0.5, floor + 2.6, -2);
            double[] shares = IntStream.range(0, REACHES.length * PER_ARC)
                .mapToDouble(view -> {
                    double reach = REACHES[view / PER_ARC];
                    double angle = Math.toRadians(-WIDEST_DEGREES + STEP_DEGREES * (view % PER_ARC));
                    double x = 0.5 + reach * Math.sin(angle);
                    double z = -2 + reach * Math.cos(angle);
                    world.getServer().runCommand("tp @a " + x + " " + (floor + 1.2) + " " + z);
                    context.waitFor(client -> Math.abs(client.player.getX() - x) < 0.01
                        && Math.abs(client.player.getZ() - z) < 0.01);
                    int[] pixels = shaders.pixelsAt(centre, points);
                    return (VibrantShaders.luminance(pixels[0]) + VibrantShaders.luminance(pixels[2]))
                        / (VibrantShaders.luminance(pixels[1]) + VibrantShaders.luminance(pixels[3]));
                }).toArray();

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.PBR, false);
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                PlatformRender.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");
            int jump = IntStream.range(1, shares.length).filter(view -> view % PER_ARC != 0)
                .boxed().max(Comparator.comparingDouble(view -> Math.abs(shares[view] - shares[view - 1])))
                .orElse(1);
            Assert.that(Math.abs(shares[jump] - shares[jump - 1]) <= SAME_LIGHT, () -> "seen from points ten degrees"
                + " apart, the side of tp:relief's diamonds facing the sun outshines the side facing away by "
                + shares[jump - 1] + " and then " + shares[jump] + ": " + Arrays.toString(shares) + ".");
        }
    }
}
