package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

import java.util.stream.IntStream;

/**
 * Bedbug Vibrant reflects the sky and what is on screen in a smooth metal, as Bedrock does.
 *
 * The player looks down at a floor of `tp:mirror`, a smooth metal, past which a wall of red concrete
 * stands in view. With PBR on and Reflections off the floor reflects the sky probe alone, as Bedrock's
 * image based lighting does with its screen space reflections off, so it is bluer than red. Under
 * Screen space it takes the red of the wall it reflects. Looked at steeply, so the reflected ray
 * leaves the screen and only the sky probe answers it, it is what it was with Reflections off. A red
 * ceiling then stands over the floor out of view: Screen space cannot see it, so the steep view still
 * reflects the sky probe there, and Ray traced reflects the ceiling.
 */
public final class ReflectionsClientGameTest implements FabricClientGameTest {
    /** How much redder than green the floor turns once it reflects the red wall, in steps of eight bits. */
    private static final int REDDENED = 30;
    /** How much bluer than red the floor is while it reflects the sky. */
    private static final int BLUED = 30;
    /** Steps of eight bits either way between two frames reflecting the same sky. */
    private static final int SAME_SKY = 3;
    /** How much redder than blue the floor turns once it reflects the ceiling out of view. */
    private static final int TRACED = 20;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("fill -4 " + floor + " 2 4 " + floor + " 10 tp:mirror");
            String wall = "fill -6 " + (floor + 1) + " 12 6 " + (floor + 6) + " 12 ";
            world.getServer().runCommand(wall + "minecraft:red_concrete");
            context.runOnClient(client -> {
                VibrantVisuals.PBR.option.set(true);
                Platform.hideHud(client, true);
            });
            Worlds.waitForChunks(world);
            Vec3 mirror = new Vec3(0.5, floor + 1, 6.5);
            Vec3 below = new Vec3(0.5, floor + 1, 2.5);

            context.runOnClient(client -> Reflections.OPTION.set(Reflections.OFF));
            int ambient = shaders.pixelAt(mirror);
            int ambientBelow = shaders.pixelAt(below);
            context.runOnClient(client -> Reflections.OPTION.set(Reflections.SCREEN_SPACE));
            int wallSeen = shaders.pixelAt(mirror);
            int skySeen = shaders.pixelAt(below);
            world.getServer().runCommand(wall + "minecraft:air");
            world.getServer().runCommand("fill -6 " + (floor + 6) + " 3 6 " + (floor + 6) + " 12 "
                + "minecraft:red_concrete");
            context.waitTicks(10);
            int ceilingMissed = shaders.pixelAt(below);
            context.runOnClient(client -> Reflections.OPTION.set(Reflections.RAY_TRACED));
            int ceilingTraced = shaders.pixelAt(below);

            context.runOnClient(client -> {
                Reflections.OPTION.set(Reflections.OFF);
                VibrantVisuals.PBR.option.set(false);
                Platform.hideHud(client, false);
            });
            world.getServer().runCommand("gamerule advance_time true");

            int reddened = (wallSeen >> 16 & 0xFF) - (wallSeen >> 8 & 0xFF) - (ambient >> 16 & 0xFF)
                + (ambient >> 8 & 0xFF);
            int blued = (ambientBelow & 0xFF) - (ambientBelow >> 16 & 0xFF);
            int skyChange = IntStream.of(16, 8, 0)
                .map(shift -> Math.abs((skySeen >> shift & 0xFF) - (ambientBelow >> shift & 0xFF))).max().orElse(0);
            int traced = (ceilingTraced >> 16 & 0xFF) - (ceilingTraced & 0xFF) - (ceilingMissed >> 16 & 0xFF)
                + (ceilingMissed & 0xFF);
            Assert.that(reddened >= REDDENED, () -> "under Screen space the"
                + " mirror is " + Integer.toHexString(wallSeen & 0xFFFFFF) + " against " + Integer.toHexString(
                ambient & 0xFFFFFF) + " with Reflections off, though it reflects a red wall.");
            Assert.that(blued >= BLUED, () -> "with Reflections off the mirror open to the sky is "
                + Integer.toHexString(ambientBelow & 0xFFFFFF) + ", though it reflects the sky probe.");
            Assert.that(skyChange <= SAME_SKY, () -> "under Screen space the mirror reflecting only the sky is "
                + Integer.toHexString(skySeen & 0xFFFFFF) + " against " + Integer.toHexString(ambientBelow
                & 0xFFFFFF) + " with Reflections off, though both reflect the same sky probe.");
            Assert.that(traced >= TRACED, () -> "under Ray traced the mirror is " + Integer.toHexString(ceilingTraced
                & 0xFFFFFF) + " against " + Integer.toHexString(ceilingMissed & 0xFFFFFF) + " under Screen space,"
                + " though it reflects a red ceiling out of view.");
        }
    }
}
