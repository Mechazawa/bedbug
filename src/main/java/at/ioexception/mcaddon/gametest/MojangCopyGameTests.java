package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.bedrock.MojangCopy;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonSounds;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.npc.villager.Villager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A pack's `sounds.json` entry for one of the game's own mobs reaches the mob only where it differs
 * from Mojang's own entry.
 *
 * The test pack's `villager_v2` entry silences the idle sound. Marked as Mojang's own, it is left
 * out and the villager keeps Java's idle sound at full volume; unmarked, it silences it again. With
 * no pack loaded this succeeds without asserting.
 */
public final class MojangCopyGameTests {
    @GameTest()
    public void aMobsSoundsEntryCopiedFromMojangLeavesTheMobsOwnVoice(GameTestHelper helper) throws IOException {
        ConvertedPack pack = ActiveAddons.active().converted().stream()
            .filter(converted -> "tp".equals(converted.namespace()))
            .filter(converted -> Files.isRegularFile(converted.pack().file("sounds.json")))
            .findFirst().orElse(null);
        if (pack == null) {
            helper.succeed();
            return;
        }

        Villager villager = (Villager) PlatformMobs.createMob(BuiltInRegistries.ENTITY_TYPE
            .getOptional(Platform.id("minecraft", "villager")).orElseThrow(), helper.getLevel());
        JsonElement entry = entry(pack.pack().file("sounds.json"));
        MojangCopy.Mark copied = MojangCopy.ENTITY_SOUNDS.markForTest("villager_v2", entry);
        try {
            AddonSounds.readVoices(ActiveAddons.active().converted());
            helper.assertTrue(idleVolume(villager) == 1, "the copied entry was applied: the idle sound plays at "
                + idleVolume(villager));
        } finally {
            copied.close();
            AddonSounds.readVoices(ActiveAddons.active().converted());
        }

        helper.assertTrue(idleVolume(villager) == 0, "the pack's own entry silences the idle sound, which plays at "
            + idleVolume(villager));
        helper.succeed();
    }

    private static float idleVolume(Villager villager) {
        AddonSounds.Played played = AddonSounds.voiceOf(villager, SoundEvents.VILLAGER_AMBIENT, 1, 1);
        return played == null ? 0 : played.volume();
    }

    private static JsonElement entry(Path sounds) throws IOException {
        return Json.parseObject(sounds).getAsJsonObject("entity_sounds").getAsJsonObject("entities").get("villager_v2");
    }
}
