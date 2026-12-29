package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.stream.IntStream;

/**
 * Bedbug Vibrant scatters a point light in the air only where no block stops its light on the
 * straight line from the light, and wherever that holds.
 *
 * The player stands in a closed room of stone filled with `tp:haze`, facing a wall of stone that
 * splits the room, with a lantern two blocks behind that wall. The wall stops the lantern's light,
 * so the air on the player's side takes none of it, under each Block Light Quality that scatters
 * point lights in the air: the wall in the middle of the frame takes the same scene light with the
 * lantern there as with it gone. Air scattering every light whose sphere reached it drew a round glow
 * on the wall in front of the lantern, which showed where the light stood through solid blocks.
 */
public final class HiddenLightAirClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    private static final int SCENE_WINDOW = 9;
    /** The wall with the lantern behind it against without, in scene light, beside a floor for black. */
    private static final double SAME = 1.1;
    private static final double BLACK_LUX = 0.002;
    private static final int FAR_END = -52;
    private static final int FAR_LANTERN = -50;
    /** The air over the far lantern with its point light against without. */
    private static final double FAR_GAIN = 1.1;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders _ = VibrantShaders.choose(context)) {
            VibrantShaders.steadyLight = true;
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("time set noon");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));

            int floor = Stage.FLOOR + 1;
            world.getServer().runCommand("fill -6 " + floor + " -6 8 " + (floor + 6) + " 6 minecraft:stone hollow");
            world.getServer().runCommand("fill 0 " + floor + " -6 0 " + (floor + 6) + " 6 minecraft:stone");
            BlockPos lantern = new BlockPos(-2, floor + 1, 0);
            world.getServer().runCommand("tp @a 6.5 " + (floor + 1) + " 0.5");
            context.waitFor(client -> client.player.getX() == 6.5);
            Worlds.waitForChunks(world);
            world.getServer().runCommand("bedrock fog @a push tp:haze haze");
            Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
                () -> "the pushed tp:haze never reached the client.");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, true));
            Stage.lookAt(context, new Vec3(1, floor + 2.5, 0.5));

            List.of(BlockLightQuality.VOLUMETRIC_LIGHTS, BlockLightQuality.POINT_LIGHTS,
                BlockLightQuality.POINT_SHADOWS).forEach(quality -> {
                    context.runOnClient(client -> BlockLightQuality.OPTION.set(quality));
                    world.getServer().runCommand("setblock " + lantern.getX() + " " + lantern.getY() + " "
                        + lantern.getZ() + " minecraft:lantern");
                    Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
                        lantern) > 0, PATIENCE, () -> "the lantern never lit the room behind the wall.");
                    double lit = sceneLuminance(context);
                    world.getServer().runCommand("setblock " + lantern.getX() + " " + lantern.getY() + " "
                        + lantern.getZ() + " minecraft:air");
                    Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.BLOCK,
                        lantern) == 0, PATIENCE, () -> "the room behind the wall never went dark.");
                    double dark = sceneLuminance(context);
                    Assert.that(lit <= dark * SAME + BLACK_LUX, () -> "under " + quality.getSerializedName()
                        + " the wall in front of a lantern hidden behind it takes " + lit
                        + " lux of scene light, against " + dark + " with the lantern gone.");
                });

            world.getServer().runCommand("fill -6 " + floor + " -6 8 " + (floor + 6) + " 6 minecraft:air");
            farLightScatters(context, world, floor);

            context.runOnClient(client -> {
                BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD);
                VibrantParts.set(VibrantVisuals.VOLUMETRIC_FOG, false);
            });
            world.getServer().runCommand("bedrock fog @a pop haze");
            world.getServer().runCommand("fill " + FAR_END + " " + floor + " -3 8 " + (floor + 6)
                + " 3 minecraft:air");
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
            world.getServer().runCommand("gamerule advance_time true");
        }
    }

    /**
     * A lantern in open view at the far end of a closed tunnel, 56 blocks off, scatters its light in
     * the air round it: under Volumetric Lights, which adds point lights to the air alone, the air
     * over the lantern takes more scene light than under Standard. PBR is on for both frames, so both
     * are lit and exposed with Bedrock's light and differ only by the point light in the air.
     */
    private static void farLightScatters(ClientGameTestContext context, TestSingleplayerContext world,
        int floor) {
        world.getServer().runCommand("fill " + FAR_END + " " + floor + " -3 8 " + (floor + 6)
            + " 3 minecraft:stone hollow");
        world.getServer().runCommand("setblock " + FAR_LANTERN + " " + (floor + 1) + " 0 minecraft:lantern");
        Worlds.waitForChunks(world);
        Stage.lookAt(context, new Vec3(FAR_LANTERN + 0.5, floor + 3.5, 0.5));
        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.PBR, true);
            BlockLightQuality.OPTION.set(BlockLightQuality.STANDARD);
        });
        double dark = sceneLuminance(context);
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.VOLUMETRIC_LIGHTS));
        double lit = sceneLuminance(context);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));
        Assert.that(lit >= dark * FAR_GAIN + BLACK_LUX, () -> "a lantern in open view 56 blocks off adds "
            + (lit - dark) + " lux of scene light to the air over it, against " + dark
            + " without its point light.");
    }

    /** The mean scene luminance, in Bedrock's lux, of a window in the middle of the next frame. */
    private static double sceneLuminance(ClientGameTestContext context) {
        context.waitTicks(10);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        return IntStream.range(0, SCENE_WINDOW * SCENE_WINDOW).mapToDouble(index -> {
            float[] scene = frame.sceneAt(frame.width() / 2 + index % SCENE_WINDOW - SCENE_WINDOW / 2,
                frame.height() / 2 + index / SCENE_WINDOW - SCENE_WINDOW / 2);
            return 0.2126 * scene[0] + 0.7152 * scene[1] + 0.0722 * scene[2];
        }).average().orElseThrow();
    }
}
