package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.clientgametest.mixin.EndFlashAccessor;
import at.ioexception.mcaddon.clientgametest.mixin.LightmapExtractorAccessor;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector3fc;

/**
 * What the test pack's lighting collections state that is not a timeline.
 *
 * The End flash lights the world in the colour and strength the End's lighting collection states.
 * The test pack ships `minecraft:end_lighting` with a flash of 6 lux in `[80, 200, 120]`, twice the
 * 3 lux of Mojang's own End flash that Java's flash stands for. The player stands in the End, the
 * flash is set to half its brightest, the game extracts its lightmap, and the test reads back a sky
 * light raised by twice what Java's flash raises it by and coloured by the share of it the flash
 * gives. The test world holds its clocks still, so no flash would come by itself.
 */
public final class LightingClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;
    private static final float HALF = 0.5f;
    private static final float TOLERANCE = 1e-3f;
    private static final float LUX_SHARE = 6f / 3f;
    private static final float[] FLASH = {80 / 255f, 200 / 255f, 120 / 255f};

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            world.getServer().runCommand("gamemode creative @a");
            world.getServer().runCommand("execute in minecraft:the_end run forceload add 96 -16 112 16");
            world.getServer().runCommand("execute in minecraft:the_end run fill 98 48 -2 102 48 2 minecraft:obsidian");
            world.getServer().runCommand("execute in minecraft:the_end run tp @a 100.5 49 0.5");
            Worlds.waitForClient(context, client -> client.level.endFlashState() != null, PATIENCE,
                () -> "the player was sent to the End and the client has no End flash.");
            float[] read = context.computeOnClient(LightingClientGameTest::extract);
            float sky = read[0];
            float raise = read[1] * LUX_SHARE;
            float total = sky + raise;
            Assert.near(read[2], total, TOLERANCE, "the sky light factor during a flash of 6 lux, where "
                + "Java's own flash of " + read[1] + " stands for 3 lux over a sky light of " + sky);
            for (int channel = 0; channel < 3; channel++) {
                Assert.near(read[3 + channel], (read[6 + channel] * sky + FLASH[channel] * raise) / total, TOLERANCE,
                    "channel " + channel + " of the sky light colour during a flash coloured [80, 200, 120]");
            }
        }
    }

    /**
     * The sky light factor and colour the game states at the camera, what Java's own flash raises
     * the factor by, and the factor and colour the extracted lightmap carries, all at the start of a
     * tick, where the attributes are exactly the tick's own.
     */
    private static float[] extract(Minecraft client) {
        EndFlashAccessor flash = (EndFlashAccessor) client.level.endFlashState();
        flash.mcaddon$setIntensity(HALF);
        flash.mcaddon$setOldIntensity(HALF);
        LightmapRenderState state = new LightmapRenderState();
        var extractor = ((LightmapExtractorAccessor) client.gameRenderer).mcaddon$lightmapExtractor();
        extractor.tick();
        extractor.extract(state, 0f);
        float intensity = client.level.endFlashState().getIntensity(0f);
        float raise = Platform.bossWorldFog(client) ? intensity / 3 : intensity;
        float sky = Worlds.camera(client).attributeProbe().getValue(EnvironmentAttributes.SKY_LIGHT_FACTOR, 0f);
        Vector3fc colour = skyLightColour(client);
        return new float[] {sky, raise, state.skyFactor, state.skyLightColor.x(), state.skyLightColor.y(),
            state.skyLightColor.z(), colour.x(), colour.y(), colour.z()};
    }

    /** The sky light colour the camera's attributes state, which 26.3 keeps as a vector. */
    private static Vector3fc skyLightColour(Minecraft client) {
        //? if >=26.3 {
        /*return Worlds.camera(client).attributeProbe().getValue(EnvironmentAttributes.SKY_LIGHT_COLOR, 0f);
        *///?} else {
        return net.minecraft.util.ARGB.vector3fFromRGB24(
            Worlds.camera(client).attributeProbe().getValue(EnvironmentAttributes.SKY_LIGHT_COLOR, 0f));
        //?}
    }
}
