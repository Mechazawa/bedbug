package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.bedrock.water.WaterSettings;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.VibrantSettings;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.WaterMedia;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.DefaultVisuals;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * A world no add-on paints draws Bedrock's own water and grade once Mojang's default visuals are held.
 *
 * The build copies Mojang's files out of a local `bedrock-samples` checkout into the client's cache
 * (`stageDefaultVisuals`), so nothing is downloaded. Without that checkout the test says so and
 * passes without asserting.
 *
 * The world turns every add-on off. With the option off a plains frame is left ungraded and plains
 * holds no water. With it on, plains holds Mojang's `minecraft:default_water`, the frame standing in
 * plains is graded by Mojang's `minecraft:default_color_grading`, which differs from the grade of a
 * taiga, and `minecraft:ice_spikes` takes the atmospherics Mojang's `ice_plains_spikes` names.
 */
public final class BedrockDefaultsClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        DefaultVisuals listed = DefaultVisuals.listed();
        Path folder = listed.folder(McAddonPaths.cache());
        if (!listed.missing(folder).isEmpty()) {
            McAddon.LOGGER.warn("BedrockDefaultsClientGameTest asserts nothing: {} of Mojang's files are not staged "
                + "in {}; check out bedrock-samples {} under scratchpad/bedrock.", listed.missing(folder).size(),
                folder, listed.commit());
            return;
        }

        Served.waitForInstalled(context);
        TestWorldSave save;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            save = world.getWorldSave();
            Worlds.waitForChunks(world);
        }
        WorldAddonList list = WorldAddonList.defaults(ActiveAddons.installed());
        for (var converted : ActiveAddons.installed().converted()) {
            list = list.with(converted.pack().manifest().uuid(), false);
        }
        list.write(save.getSaveDirectory());

        try (TestSingleplayerContext world = save.open()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fillbiome -12 108 -12 12 136 12 minecraft:plains");
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, true));

            Worlds.waitForClient(context, client -> water(client, "plains") == null
                    && ColourGrading.current().leavesFrameAlone(), PATIENCE,
                () -> "with the option off and no add-on, plains holds water or the frame is graded.");

            context.runOnClient(client -> MojangDownload.VISUALS.agree());
            WaterSettings mojangs = WaterSettings.readAll(BedrockPack.mojangs(DefaultVisuals.resourcePack(folder),
                List.of())).get("minecraft:default_water");
            Worlds.waitForClient(context, client -> water(client, "plains") != null, PATIENCE,
                () -> "with Mojang's files held, plains holds no water.");
            Assert.that(context.computeOnClient(client -> same(water(client, "plains"), mojangs.optics())),
                "plains does not hold Mojang's minecraft:default_water.");

            Worlds.waitForClient(context, client -> !ColourGrading.current().leavesFrameAlone(), PATIENCE,
                () -> "the frame in plains is not graded with Mojang's files held.");
            Assert.that(context.computeOnClient(client -> sameGrade(ColourGrading.current(), grade(client, "plains"))
                    && !sameGrade(grade(client, "plains"), grade(client, "taiga"))),
                "the frame in plains is not graded by Mojang's default grade, apart from a taiga's.");
            Assert.that("minecraft:ice_plains_spikes_atmospherics".equals(context.computeOnClient(client ->
                    VibrantSettings.active().sky().atmosphereNamed().get("minecraft:ice_spikes"))),
                "minecraft:ice_spikes does not take the atmospherics Mojang's ice_plains_spikes names.");

            context.runOnClient(client -> {
                MojangDownload.VISUALS.decline();
                VibrantParts.set(VibrantVisuals.COLOUR_GRADING, false);
            });
            Worlds.waitForClient(context, client -> water(client, "plains") == null, PATIENCE,
                () -> "with the option off again, plains still holds Mojang's water.");
        }
        Served.waitForInstalled(context);
    }

    private static Holder<Biome> biome(Minecraft client, String name) {
        return client.level.registryAccess().lookupOrThrow(Registries.BIOME)
            .getOrThrow(ResourceKey.create(Registries.BIOME, Platform.id("minecraft", name)));
    }

    private static WaterOptics water(Minecraft client, String name) {
        return WaterMedia.optics(biome(client, name));
    }

    private static GradeUniforms grade(Minecraft client, String name) {
        return VibrantSettings.active().grades().of(biome(client, name));
    }

    private static boolean same(WaterOptics one, WaterOptics other) {
        return Arrays.equals(one.extinction(), other.extinction()) && Arrays.equals(one.albedo(), other.albedo())
            && one.volumeExtinction() == other.volumeExtinction();
    }

    private static boolean sameGrade(GradeUniforms one, GradeUniforms other) {
        return java.util.stream.IntStream.range(0, GradeUniforms.ROWS * 4)
            .allMatch(index -> one.value(index / 4, index % 4) == other.value(index / 4, index % 4));
    }
}
