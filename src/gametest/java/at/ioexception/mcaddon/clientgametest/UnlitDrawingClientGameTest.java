package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * What Bedbug Vibrant draws with a program the deferred pass does not light stays drawn over what lies
 * behind it.
 *
 * A lead, which Java draws as an untextured strip, hangs between a fence knot and a pig in front of a
 * wall of white concrete, with Sun Shadows on: the middle of the frame has to change where the lead
 * crosses it once the lead is gone. A wandering trader made invisible and visible again, as milk does,
 * has to be drawn again in front of the same wall.
 */
public final class UnlitDrawingClientGameTest implements FabricClientGameTest {
    /** The pixels across the square in the middle of the frame the lead crosses. */
    private static final int SQUARE = 48;
    /** How far a pixel's channel moves before it counts as changed. */
    private static final int CHANGED = 40;
    private static final int HIGH = Stage.FLOOR + 3;
    /** A luminance a lead in daylight is well above. */
    private static final double DARK = 25;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fill -4 " + (Stage.FLOOR + 1) + " 6 4 " + (Stage.FLOOR + 6)
                + " 6 white_concrete");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            try {
                lead(context, world, shaders);
                trader(context, world, shaders);
            } finally {
                context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false));
                world.getServer().runCommand("gamerule advance_time true");
            }
        }
    }

    private static void lead(ClientGameTestContext context, TestSingleplayerContext world, VibrantShaders shaders) {
        world.getServer().runCommand("fill -2 " + (Stage.FLOOR + 1) + " 3 -2 " + (HIGH - 1) + " 3 stone");
        world.getServer().runCommand("setblock -2 " + HIGH + " 3 oak_fence");
        world.getServer().runCommand("summon pig 2.5 " + HIGH + " 3.5 {NoAI:1b,NoGravity:1b,Silent:1b,"
            + "Rotation:[90f,0f],leash:[I;-2," + HIGH + ",3]}");
        context.waitTicks(10);
        Assert.that(context.computeOnClient(client -> client.level.getEntitiesOfClass(
                net.minecraft.world.entity.animal.pig.Pig.class, client.player.getBoundingBox().inflate(16)).stream()
                .anyMatch(pig -> pig.getLeashHolder() != null)),
            () -> "the client holds no pig on a lead.");
        Vec3 middle = new Vec3(0.25, HIGH + 0.45, 3.5);
        int[] led = square(context, shaders, middle);
        world.getServer().runCommand("kill @e[type=leash_knot]");
        world.getServer().runCommand("kill @e[type=item]");
        context.waitTicks(10);
        int[] bare = square(context, shaders, middle);
        long changed = java.util.stream.IntStream.range(0, led.length).filter(index -> differs(led[index], bare[index]))
            .count();
        world.getServer().runCommand("kill @e[type=pig]");
        world.getServer().runCommand("fill -2 " + (Stage.FLOOR + 1) + " 3 -2 " + HIGH + " 3 air");
        Assert.that(changed >= SQUARE, () -> "the lead across the middle of the frame changes " + changed
            + " of its " + SQUARE * SQUARE + " pixels, so the lead is not drawn.");
        double lit = java.util.stream.IntStream.range(0, led.length).filter(index -> differs(led[index], bare[index]))
            .mapToDouble(index -> VibrantShaders.luminance(led[index])).average().orElse(0);
        Assert.that(lit > DARK, () -> "the lead is drawn at a mean luminance of " + lit + " at noon, which is"
            + " nearly black where Java draws it brown in daylight.");
    }

    private static void trader(ClientGameTestContext context, TestSingleplayerContext world, VibrantShaders shaders) {
        Vec3 body = new Vec3(0.5, Stage.FLOOR + 2.2, 3.5);
        int wall = shaders.pixelAt(body);
        world.getServer().runCommand("summon wandering_trader 0.5 " + (Stage.FLOOR + 1) + " 3.5 {NoAI:1b,Silent:1b,"
            + "Rotation:[180f,0f]}");
        context.waitTicks(10);
        int seen = shaders.pixelAt(body);
        world.getServer().runCommand("effect give @e[type=wandering_trader] invisibility 60 0 true");
        context.waitTicks(10);
        int hidden = shaders.pixelAt(body);
        world.getServer().runCommand("effect clear @e[type=wandering_trader]");
        context.waitTicks(10);
        int again = shaders.pixelAt(body);
        world.getServer().runCommand("kill @e[type=wandering_trader]");
        Assert.that(differs(seen, wall), () -> "the wandering trader is not drawn in front of the wall: "
            + hex(seen) + " against " + hex(wall) + ".");
        Assert.that(!differs(hidden, wall), () -> "the invisible wandering trader is drawn: "
            + hex(hidden) + " against the wall's " + hex(wall) + ".");
        Assert.that(differs(again, wall), () -> "the wandering trader made visible again is not drawn: "
            + hex(again) + " against the wall's " + hex(wall) + ", where it showed " + hex(seen) + ".");
    }

    private static int[] square(ClientGameTestContext context, VibrantShaders shaders, Vec3 point) {
        shaders.pixelAt(point);
        return shaders.middle(SQUARE);
    }

    private static boolean differs(int first, int second) {
        return java.util.stream.IntStream.of(0, 8, 16)
            .anyMatch(shift -> Math.abs((first >> shift & 0xFF) - (second >> shift & 0xFF)) > CHANGED);
    }

    private static String hex(int pixel) {
        return String.format("%06x", pixel & 0xFFFFFF);
    }
}
