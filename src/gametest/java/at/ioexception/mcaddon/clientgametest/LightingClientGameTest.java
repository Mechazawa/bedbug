package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.PackTextures;
import at.ioexception.mcaddon.client.render.VibrantSettings;
import at.ioexception.mcaddon.clientgametest.mixin.EndFlashAccessor;
import at.ioexception.mcaddon.clientgametest.mixin.LightmapExtractorAccessor;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.registry.ActiveAddons;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biomes;
import org.joml.Vector3f;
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
 *
 * First, the whole-world collection's `ambient` block (white at 0.03 lux) and `sky.intensity` (0.8)
 * reach the ambient terms the PBR passes draw with, and the camera's sky light eases as Bedrock's
 * does: shut in a box no sky light reaches, it falls to `exp(-1.10)` of itself in a second.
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
            ambient(context, world);
            biomeLighting(context, world);
            emissive(context);
            world.getServer().runCommand("gamemode creative @a");
            world.getServer().runCommand("execute in minecraft:the_end run forceload add 96 -16 112 16");
            world.getServer().runCommand("execute in minecraft:the_end run fill 98 48 -2 102 48 2 minecraft:obsidian");
            world.getServer().runCommand("execute in minecraft:the_end run tp @a 100.5 49 0.5");
            // The client can hold the End's flash before the chunk carrying the End's biome arrives, and the
            // flash takes the biome at the camera, which moves to the player only as a frame is drawn.
            Worlds.waitForClient(context, client -> client.level.endFlashState() != null
                    && client.level.getBiome(Worlds.camera(client).blockPosition()).is(Biomes.THE_END), PATIENCE,
                () -> "the player was sent to the End and the client has no End flash or no End biome at the camera.");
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

    private static void ambient(ClientGameTestContext context, TestSingleplayerContext world) {
        Stage.build(context, world, "creative");
        SurfaceLight.Ambient open = context.computeOnClient(client -> CameraSkyLight.ambient());
        LightingDefinition lighting = context.computeOnClient(client -> VibrantSettings.active().sky().wholeWorld());
        Assert.near(lighting.skyIntensity(6000), 0.8f, 1e-6f, "the test pack's sky intensity");
        Assert.near(open.floorLux(), 0.03f, 1e-6f, "the test pack's ambient illuminance");
        Assert.that(open.floorColour().equals(new Vector3f(1), 1e-6f), () -> "the test pack's white ambient colour"
            + " reads as " + open.floorColour() + ".");
        Assert.near(open.cameraSky(), 15 / 16f, 0.01f, "the camera's eased sky light under the open sky");
        // The plains' 0.8 lowered by 0.00125 a block from 17 blocks over the sea up, give or take Java's
        // temperature noise. The test world is flat, its sea far down.
        int height = context.computeOnClient(client -> PlatformRender.mainCamera(client).blockPosition().getY()
            - client.level.getSeaLevel() - 17);
        Vector3f lowered = SurfaceLight.Ambient.skyColour(0.8f - height * 0.00125f);
        Vector3f base = SurfaceLight.Ambient.skyColour(0.8f);
        Assert.that(open.skyColour().distance(lowered) < open.skyColour().distance(base) / 2, () -> "the sky"
            + " ambient's colour " + open.skyColour() + " " + height + " blocks up is the plains' own " + base
            + " rather than that of their temperature lowered with height, " + lowered + ".");

        BlockPos feet = context.computeOnClient(client -> client.player.blockPosition());
        world.getServer().runCommand("fill " + (feet.getX() - 2) + " " + (feet.getY() - 1) + " " + (feet.getZ() - 2)
            + " " + (feet.getX() + 2) + " " + (feet.getY() + 3) + " " + (feet.getZ() + 2) + " minecraft:stone hollow");
        Worlds.waitForClient(context, client -> client.level.getBrightness(LightLayer.SKY,
            PlatformRender.mainCamera(client).blockPosition()) == 0, PATIENCE, () -> "the box never shut the sky out.");
        float before = context.computeOnClient(client -> CameraSkyLight.ambient().cameraSky());
        context.waitTicks(20);
        float after = context.computeOnClient(client -> CameraSkyLight.ambient().cameraSky());
        Assert.near(after / before, (float) Math.exp(-1.10), 0.02f, "the camera's sky light eased toward nothing"
            + " for a second, from " + before);
        world.getServer().runCommand("fill " + (feet.getX() - 2) + " " + feet.getY() + " " + (feet.getZ() - 2)
            + " " + (feet.getX() + 2) + " " + (feet.getY() + 3) + " " + (feet.getZ() + 2) + " minecraft:air");
    }

    /**
     * A biome lights the camera with the collection its client biome names: in `tp:glade`, whose
     * `tp:glade_lighting` states a 60 lux noon sun coloured [255, 238, 196] and a sky intensity of 0.6
     * with no ambient block, the noon light is 0.6 of the 100 lux sun and the sky ambient's strength
     * 0.25 x 0.6 x (60 + 0.03) lux, where the whole-world collection would give 0.8 and 16 lux. The 0.03
     * is the whole-world collection's ambient illuminance, which Bedrock does not blend over the biomes,
     * while the floor keeps the glade's own 0.02 (Mojang's, as it states no ambient block). Its client
     * biome's sky colour, #79a6ff, is the sky ambient's colour there, its bytes over 255. On only the western
     * corners of the camera's cell the glade holds their trilinear share of the light.
     */
    private static void biomeLighting(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("time set noon");
        // The lighting blends over the corners of the 16 block cell holding the camera, which this covers.
        fillAround(world, "tp:glade");
        Worlds.waitForClient(context, client -> client.level.getBiome(PlatformRender.mainCamera(client).blockPosition())
            .is(Identifier.parse("tp:glade")), PATIENCE, () -> "the camera never stood in tp:glade.");
        context.waitTicks(5);
        LightingDefinition.Moment glade = context.computeOnClient(client ->
            CameraSkyLight.lighting(PlatformRender.mainCamera(client), 1));
        Assert.near(glade.brightness(), 0.6f, 1e-4f, "the directional light's luminance in tp:glade at noon");
        Assert.near(glade.skyStrength(), 0.25f * 0.6f * 60.03f, 2e-4f,
            "the sky ambient's strength in tp:glade at noon, taking the whole world's 0.03 lux ambient");
        Assert.near(glade.floor().illuminance(), 0.02f, 1e-6f, "the ambient floor in tp:glade");
        Assert.near(glade.hue().y / glade.hue().x, 238 / 255f, 1e-4f, "the green of tp:glade's noon sun");
        Assert.near(glade.skyIntensity(), 0.6f, 1e-6f, "the sky intensity in tp:glade");
        // The whole-world collection states a desaturation of 0.15 and tp:glade_lighting none.
        Assert.near(glade.emissiveDesaturation(), 0, 1e-6f, "the emissive desaturation in tp:glade");
        Vector3f sky = context.computeOnClient(client -> CameraSkyLight.ambient().skyColour());
        Assert.that(sky.equals(new Vector3f(121 / 255f, 166 / 255f, 1), 1e-6f), () -> "the sky ambient's colour in"
            + " tp:glade, whose client biome states a sky colour of #79a6ff, is " + sky + ".");

        // With the glade on the cell's western corners alone, its share is how far the camera stands from
        // the eastern ones, the trilinear weight Bedrock blends its lighting by.
        fillAround(world, "minecraft:plains");
        world.getServer().runCommand("fillbiome 0 112 -56 3 131 56 tp:glade");
        context.waitTicks(5);
        float[] edge = context.computeOnClient(client -> {
            double past = PlatformRender.mainCamera(client).position().x / 16;
            return new float[] {(float) (1 - (past - Math.floor(past))),
                CameraSkyLight.lighting(PlatformRender.mainCamera(client), 1).brightness()};
        });
        Assert.near(edge[1], 0.6f * edge[0] + 0.8f * (1 - edge[0]), 1e-4f,
            "the directional light's luminance with tp:glade holding a share of " + edge[0] + " of the camera's cell");
        fillAround(world, "minecraft:plains");
    }

    /** Fills the camera's surroundings with `biome`, in pieces under fillbiome's limit. */
    private static void fillAround(TestSingleplayerContext world, String biome) {
        for (int bottom = 112; bottom < 132; bottom += 4) {
            for (int west = -56; west < 56; west += 56) {
                world.getServer().runCommand("fillbiome " + west + " " + bottom + " -56 " + (west + 55) + " "
                    + (bottom + 3) + " 56 " + biome);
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
        double[] plain = {Srgb.decode((texels[0] >> 16 & 0xFF) / 255f), Srgb.decode((texels[0] >> 8 & 0xFF) / 255f),
            Srgb.decode((texels[0] & 0xFF) / 255f)};
        double grey = 0.2126 * plain[0] + 0.7152 * plain[1] + 0.0722 * plain[2];
        for (int channel = 0; channel < 3; channel++) {
            float desaturated = (float) (plain[channel] + (grey - plain[channel]) * DESATURATION);
            int wanted = Math.round(Srgb.encode(desaturated) * 255);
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
        float raise = PlatformRender.bossWorldFog(client) ? intensity / 3 : intensity;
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
