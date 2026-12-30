package at.ioexception.mcaddon.state;

import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.convert.FunctionNames;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.BundledAddons;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.resource.AddonSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldAddonListTest {
    private static final UUID ONE = UUID.randomUUID();
    private static final UUID TWO = UUID.randomUUID();
    private static final UUID THREE = UUID.randomUUID();
    private static final UUID CARRIED = UUID.randomUUID();

    @TempDir
    Path world;

    @Test
    void readsBackWhatItWrote() {
        WorldAddonList list = new WorldAddonList(List.of(
            new WorldAddonList.Entry(ONE, "One", true), new WorldAddonList.Entry(TWO, "Two", false)), true);
        list.write(world);
        assertEquals(Optional.of(list), WorldAddonList.read(world));
    }

    @Test
    void bedrockBehaviourForVanillaIsOffUntilTheListTurnsItOn() {
        assertFalse(WorldAddonList.defaults(installed(ONE)).bedrockForVanilla());
        WorldAddonList on = WorldAddonList.defaults(installed(ONE)).withBedrockForVanilla(true);
        assertTrue(on.with(TWO, true).naming(installed(ONE, THREE)).bedrockForVanilla());
    }

    @Test
    void aGameWithNoAddonsWritesNoList() {
        WorldAddonList.open(world, Optional::empty, installed(), AddonSet.EMPTY);
        assertTrue(WorldAddonList.read(world).isEmpty());
        WorldAddonList.open(world, Optional::empty, installed(ONE), AddonSet.EMPTY);
        assertTrue(WorldAddonList.read(world).orElseThrow().plays(ONE));
    }

    @Test
    void bedrockBehaviourForVanillaChosenWithNoAddonsIsKept() {
        WorldAddonList chosen = new WorldAddonList(List.of(), true);
        WorldAddonList.open(world, () -> Optional.of(chosen), installed(), AddonSet.EMPTY);
        assertTrue(WorldAddonList.read(world).orElseThrow().bedrockForVanilla());
    }

    @Test
    void aSavedListIsWrittenNamingEachAddonItLacksAsOff() {
        BundledAddons.markForTest(CARRIED);
        new WorldAddonList(List.of(new WorldAddonList.Entry(ONE, "One", true)), true).write(world);
        WorldAddonList opened = WorldAddonList.open(world, Optional::empty, installed(ONE),
            installed(ONE, TWO, CARRIED));
        WorldAddonList read = WorldAddonList.read(world).orElseThrow();
        assertEquals(opened, read);
        assertEquals(List.of(ONE, TWO, CARRIED), read.addons().stream().map(WorldAddonList.Entry::uuid).toList());
        assertTrue(read.plays(ONE));
        assertTrue(read.turnsOff(TWO));
        assertTrue(read.turnsOff(CARRIED));
        assertTrue(read.bedrockForVanilla());
    }

    @Test
    void aSavedListNamingNothingNewIsLeftAsItWas() {
        WorldAddonList saved = new WorldAddonList(List.of(new WorldAddonList.Entry(ONE, "One", true)));
        saved.write(world);
        assertEquals(saved, WorldAddonList.open(world, Optional::empty, installed(ONE, TWO), AddonSet.EMPTY));
        assertEquals(Optional.of(saved), WorldAddonList.read(world));
        assertTrue(WorldAddonList.read(world).orElseThrow().withNewcomers(installed(ONE, TWO)).isPresent());
    }

    @Test
    void aWorldWithNoListTakesTheDefaultsWhateverItNames() {
        BundledAddons.markForTest(CARRIED);
        WorldAddonList opened = WorldAddonList.open(world, Optional::empty, installed(ONE, CARRIED),
            installed(ONE, TWO, CARRIED));
        assertEquals(List.of(ONE, CARRIED), opened.addons().stream().map(WorldAddonList.Entry::uuid).toList());
    }

    @Test
    void anEntryThatCannotBeReadLeavesTheOthers() throws IOException {
        Files.createDirectories(world.resolve("data"));
        Files.writeString(world.resolve("data").resolve("mcaddon-addons.json"),
            "{\"addons\":[{\"uuid\":\"\",\"on\":true},7,{\"uuid\":\"" + ONE
                + "\",\"name\":\"One\",\"on\":true}],\"bedrock_for_vanilla\":true}");
        WorldAddonList read = WorldAddonList.read(world).orElseThrow();
        assertEquals(List.of(new WorldAddonList.Entry(ONE, "One", true)), read.addons());
        assertTrue(read.bedrockForVanilla());
    }

    @Test
    void aWorldWithNoFileHasNoList() {
        assertTrue(WorldAddonList.read(world).isEmpty());
    }

    @Test
    void anInstalledAddonTheListDoesNotNameIsOff() {
        AddonSet resolved = new WorldAddonList(List.of(new WorldAddonList.Entry(ONE, "One", true)))
            .resolve(installed(ONE, TWO));
        assertEquals(List.of(ONE), uuids(resolved));
    }

    @Test
    void anAddonNoLongerInstalledStaysListed() {
        new WorldAddonList(List.of(new WorldAddonList.Entry(THREE, "Gone", true))).write(world);
        WorldAddonList read = WorldAddonList.read(world).orElseThrow();
        assertEquals(List.of(THREE), read.addons().stream().map(WorldAddonList.Entry::uuid).toList());
        assertTrue(uuids(read.resolve(installed(ONE))).isEmpty());
    }

    @Test
    void withChangesOneEntryAndAppendsAnUnknownOne() {
        WorldAddonList list = WorldAddonList.defaults(installed(ONE, TWO)).with(TWO, false).with(THREE, true);
        assertEquals(List.of(true, false, true), list.addons().stream().map(WorldAddonList.Entry::on).toList());
        assertEquals(ONE, list.addons().get(0).uuid());
    }

    @Test
    void namingAddsAnUnnamedInstalledAddonAsOff() {
        WorldAddonList list = new WorldAddonList(List.of(new WorldAddonList.Entry(TWO, "Two", true)))
            .naming(installed(ONE, TWO));
        assertEquals(List.of(TWO, ONE), list.addons().stream().map(WorldAddonList.Entry::uuid).toList());
        assertTrue(list.plays(TWO));
        assertFalse(list.plays(ONE));
    }

    @Test
    void aListNamingEveryInstalledAddonHasNoNewcomers() {
        WorldAddonList list = new WorldAddonList(List.of(new WorldAddonList.Entry(TWO, "Two", false),
            new WorldAddonList.Entry(ONE, "One", true)));
        assertTrue(list.withNewcomers(installed(ONE, TWO)).isEmpty());
        assertTrue(new WorldAddonList(List.of()).withNewcomers(installed()).isEmpty());
    }

    @Test
    void aNewcomerIsAddedOff() {
        WorldAddonList asked = new WorldAddonList(List.of(new WorldAddonList.Entry(ONE, "One", true)), true)
            .withNewcomers(installed(ONE, TWO)).orElseThrow();
        assertTrue(asked.plays(ONE));
        assertTrue(asked.turnsOff(TWO));
        assertTrue(asked.bedrockForVanilla());
    }

    @Test
    void resolveKeepsOrderAndFunctions() {
        AddonSet installed = installed(ONE, TWO, THREE);
        AddonSet resolved = new WorldAddonList(List.of(new WorldAddonList.Entry(THREE, "", true),
            new WorldAddonList.Entry(ONE, "", true), new WorldAddonList.Entry(TWO, "", false)))
            .resolve(installed);
        assertEquals(List.of(ONE, THREE), uuids(resolved));
        assertSame(installed.functions(), resolved.functions());
        assertEquals(2, resolved.packs().packs().size());
        assertFalse(resolved.packs().packs().stream().anyMatch(pack -> pack.manifest().uuid().equals(TWO)));
    }

    @Test
    void aNewWorldLeavesAnAddOnBedbugCarriesOff() {
        BundledAddons.markForTest(CARRIED);
        WorldAddonList defaults = WorldAddonList.defaults(installed(ONE, CARRIED));
        assertTrue(defaults.plays(ONE));
        assertTrue(defaults.turnsOff(CARRIED));
        assertEquals(List.of(ONE), uuids(defaults.resolve(installed(ONE, CARRIED))));
    }

    @Test
    void anAddOnBedbugCarriesIsNoNewcomerToASavedWorld() {
        BundledAddons.markForTest(CARRIED);
        WorldAddonList saved = new WorldAddonList(List.of(new WorldAddonList.Entry(ONE, "One", true)));
        assertTrue(saved.withNewcomers(installed(ONE, CARRIED)).isEmpty());
        WorldAddonList asked = saved.withNewcomers(installed(ONE, TWO, CARRIED)).orElseThrow();
        assertTrue(asked.turnsOff(TWO));
        assertTrue(asked.turnsOff(CARRIED));
    }

    private static List<UUID> uuids(AddonSet set) {
        return set.converted().stream().map(one -> one.pack().manifest().uuid()).toList();
    }

    private static AddonSet installed(UUID... uuids) {
        List<ConvertedPack> converted = Arrays.stream(uuids).map(WorldAddonListTest::converted).toList();
        List<BedrockPack> packs = converted.stream().map(ConvertedPack::pack).toList();
        return new AddonSet(new PackSet(packs, List.of()), converted, FunctionNames.NONE);
    }

    private static ConvertedPack converted(UUID uuid) {
        PackManifest manifest = new PackManifest(2, uuid, null, "pack-" + uuid, "", null, List.of(), List.of(),
            List.of(), Set.of(), List.of(), List.of(), null, List.of());
        BedrockPack pack = new BedrockPack(Path.of("/none/" + uuid), manifest, uuid.toString());
        return new ConvertedPack(pack, List.of(), Path.of("/none/out/" + uuid), "ns", Map.of(), Map.of(),
            Map.of(), List.of(), Map.of());
    }
}
