package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.PackTextures;
import at.ioexception.mcaddon.clientgametest.mixin.EndFlashAccessor;
import at.ioexception.mcaddon.clientgametest.mixin.LightmapExtractorAccessor;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biomes;
import org.joml.Vector3fc;

/**
 * What the test pack's lighting collections state that is not a timeline.
 *
 * `minecraft:default_lighting` states an `emissive.desaturation` of 0.15, so the glowing copy of
 * `tp:lamp`'s lit texture is each texel mixed that far toward its own grey in linear light, read back
 * against the texel the plain texture holds in the lamp's glowing centre.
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

    private static final float DESATURATION = 0.15f;
    private static final String LAMP = "textures/blocks/lamp_on";
    /** One step of an eight bit channel either way, for the rounding on each side. */
    private static final int CHANNEL_TOLERANCE = 1;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            emissive(context);
            world.getServer().runCommand("gamemode creative @a");
            world.getServer().runCommand("execute in minecraft:the_end run forceload add 96 -16 112 16");
            world.getServer().runCommand("execute in minecraft:the_end run fill 98 48 -2 102 48 2 minecraft:obsidian");
            world.getServer().runCommand("execute in minecraft:the_end run tp @a 100.5 49 0.5");
            // The client can hold the End's flash before the chunk carrying the End's biome arrives.
            Worlds.waitForClient(context, client -> client.level.endFlashState() != null
                    && client.level.getBiome(client.getCameraEntity().blockPosition()).is(Biomes.THE_END), PATIENCE,
                () -> "the player was sent to the End and the client has no End flash or no End biome under it.");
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

    private static void emissive(ClientGameTestContext context) {
        int[] texels = context.computeOnClient(client -> {
            ConvertedPack tp = ActiveAddons.active().converted().stream()
                .filter(converted -> converted.namespace().equals("tp")).findFirst().orElseThrow();
            String glow = tp.emissiveLayers().get(LAMP);
            Assert.that(glow != null, LAMP + " has a texture set whose emissive channel glows, and no "
                + "glowing copy was written.");
            return new int[] {PackTextures.colourAt(texture(tp.texturePaths().get(LAMP)), 8, 8),
                PackTextures.colourAt(texture(glow), 8, 8)};
        });
        double[] plain = {linear(texels[0] >> 16 & 0xFF), linear(texels[0] >> 8 & 0xFF), linear(texels[0] & 0xFF)};
        double grey = 0.2126 * plain[0] + 0.7152 * plain[1] + 0.0722 * plain[2];
        for (int channel = 0; channel < 3; channel++) {
            int wanted = srgb(plain[channel] + (grey - plain[channel]) * DESATURATION);
            int found = texels[1] >> (16 - channel * 8) & 0xFF;
            int index = channel;
            Assert.that(Math.abs(found - wanted) <= CHANNEL_TOLERANCE, () -> "channel " + index
                + " of the glowing lamp texel is " + found + " where a desaturation of 0.15 makes " + wanted
                + " of the plain texel " + Integer.toHexString(texels[0]) + ".");
        }
    }

    private static Identifier texture(String converted) {
        int colon = converted.indexOf(':');
        return Platform.id(converted.substring(0, colon), "textures/" + converted.substring(colon + 1) + ".png");
    }

    private static double linear(int channel) {
        double value = channel / 255.0;
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static int srgb(double linear) {
        double encoded = linear <= 0.0031308 ? linear * 12.92 : 1.055 * Math.pow(linear, 1 / 2.4) - 0.055;
        return (int) Math.round(encoded * 255);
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
