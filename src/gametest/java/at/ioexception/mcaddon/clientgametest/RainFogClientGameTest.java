package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.WeatherWeights;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;

/**
 * Bedbug Vibrant fogs a rainy frame by the weather fog Bedbug works out.
 *
 * The player stands in `tp:glade` under a roof, so no rain falls between the eye and what it reads,
 * and it rains at full weight. `tp:fog_glade`'s weather fog then runs from a fifth of the render
 * distance to six tenths of it, 16 to 48 blocks at the test's 80. A black wall 20 blocks off is
 * fogged by about a seventh, and one 44 blocks off by seven eighths, so the far wall shows the fog
 * colour where the near one stays dark. Iris hands the pack its own copy of the game's fog, which in
 * rain holds Java's default of 0 to 1024 blocks, so a pack reading that copy drew both walls dark.
 *
 * Then a wall of `tp:glaze`, half clear, stands three blocks ahead across both. Bedrock fogs a
 * translucent block in its own fragment and blends it over a frame already fogged at its own depth, so
 * each black wall keeps its fog behind the glaze and the far one still shows brighter. Fogged at the
 * glaze's depth, three blocks off, both walls behind it showed equally dark.
 */
public final class RainFogClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 400;
    private static final float WEATHER_START = 0.2f;
    private static final float WEATHER_END = 0.6f;
    private static final float DISTANCE_TOLERANCE = 0.01f;
    private static final int NEAR = 20;
    private static final int FAR = 44;
    /** How much brighter the far wall shows than the near one, in sRGB levels of luminance. */
    private static final double LEAST_LIFT = 40;
    /** The glaze stands this far ahead of the player, inside the fog's start. */
    private static final int GLAZE = 3;
    /** How much brighter the far wall shows through the glaze, which covers half of what lies behind it. */
    private static final double LEAST_LIFT_THROUGH_GLAZE = 15;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            int floor = Stage.FLOOR;
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("fillbiome -16 " + (floor - 4) + " -16 16 " + (floor + 16) + " 16 tp:glade");
            world.getServer().runCommand("fill -12 " + (floor + 5) + " -12 12 " + (floor + 5) + " 12 stone");
            world.getServer().runCommand("fill -8 " + (floor + 1) + " " + NEAR + " -4 " + (floor + 4) + " " + NEAR
                + " minecraft:black_concrete");
            world.getServer().runCommand("fill 4 " + (floor + 1) + " " + FAR + " 10 " + (floor + 4) + " " + FAR
                + " minecraft:black_concrete");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));

            world.getServer().runCommand("weather rain 100000");
            Worlds.waitForClient(context, client -> client.level.getRainLevel(1) >= 1, PATIENCE,
                () -> "the rain never reached its full level on the client.");
            context.runOnClient(client -> WeatherWeights.settle());
            context.waitTicks(3);

            float distance = context.computeOnClient(client -> PlayerFog.renderDistanceBlocks());
            FogDefinition.Medium painted = context.computeOnClient(client -> PlayerFog.painted());
            Assert.that(painted != null, "it rains in tp:glade and Bedbug painted no fog.");
            Assert.near(painted.start(), WEATHER_START * distance, DISTANCE_TOLERANCE, "where the rain fog starts");
            Assert.near(painted.end(), WEATHER_END * distance, DISTANCE_TOLERANCE, "where the rain fog ends");

            int near = shaders.pixelAt(new Vec3(-6, floor + 2.5, NEAR));
            int far = shaders.pixelAt(new Vec3(7, floor + 2.5, FAR));
            Assert.that(VibrantShaders.luminance(far) - VibrantShaders.luminance(near) >= LEAST_LIFT,
                () -> "in rain a black wall " + FAR + " blocks off shows " + Integer.toHexString(far & 0xFFFFFF)
                + " and one " + NEAR + " blocks off " + Integer.toHexString(near & 0xFFFFFF)
                + ": the far wall took too little of the rain fog.");

            world.getServer().runCommand("fill -10 " + (floor + 1) + " " + GLAZE + " 12 " + (floor + 4) + " " + GLAZE
                + " tp:glaze");
            Worlds.waitForChunks(world);
            int nearThrough = shaders.pixelAt(new Vec3(-6, floor + 2.5, NEAR));
            int farThrough = shaders.pixelAt(new Vec3(7, floor + 2.5, FAR));
            world.getServer().runCommand("fill -10 " + (floor + 1) + " " + GLAZE + " 12 " + (floor + 4) + " " + GLAZE
                + " minecraft:air");
            Assert.that(VibrantShaders.luminance(farThrough) - VibrantShaders.luminance(nearThrough)
                >= LEAST_LIFT_THROUGH_GLAZE, () -> "through tp:glaze " + GLAZE + " blocks off the black wall " + FAR
                + " blocks off shows " + Integer.toHexString(farThrough & 0xFFFFFF) + " and the one " + NEAR
                + " blocks off " + Integer.toHexString(nearThrough & 0xFFFFFF)
                + ": what lies behind the glaze was not fogged at its own distance.");

            world.getServer().runCommand("weather clear");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }
}
