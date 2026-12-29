package at.ioexception.mcaddon.gametest;

import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformMobs;
import at.ioexception.mcaddon.platform.PlatformWorldgen;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonRegistry;
import at.ioexception.mcaddon.resource.AddonPacks;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.script.ScriptHost;
import at.ioexception.mcaddon.server.EntityEvents;
import at.ioexception.mcaddon.server.ServerSession;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * What holds on a running server, with or without an add-on installed.
 *
 * No pack content belongs in this repository, so the two tests that need one succeed when none is
 * loaded and assert for real when one is. Putting a `.mcaddon` in the run directory's `addons/`
 * gives them something to work with.
 *
 * `@GameTest` carries no attributes: before 26 it is Mojang's annotation, whose structure name has
 * no default, and the replacements in `build.remap.gradle.kts` fill that in for those versions.
 */
public final class AddonGameTests {
    /** Inside the 8x8x8 the empty structure covers, clear of its edges. */
    private static final BlockPos STAND = new BlockPos(1, 2, 1);

    /**
     * A script that throws costs its tick and nothing else.
     *
     * Both calls reach the guest through a path the pack's own script uses: an index no pack
     * registered a command under, and an event no listener was attached to. Whatever the engine
     * raises there has to be caught, or the tick that follows never happens.
     */
    @GameTest()
    public void scriptFailureKeepsTheServerTicking(GameTestHelper helper) {
        ScriptHost scripts = ServerSession.of(helper.getLevel().getServer()).scripts();
        if (scripts != null) {
            scripts.runCommand(-1, "gametest", "");
            scripts.raiseWorldEvent("gameTestRaisesNoSuchEvent", Map.of());
        }
        helper.runAfterDelay(2, helper::succeed);
    }

    /**
     * The Bedrock commands this mod adds accept what a pack writes.
     *
     * Reading is what every Bedrock line depends on, and it reaches the argument tree without
     * needing a target to exist.
     */
    @GameTest()
    public void bedrockCommandsParse(GameTestHelper helper) {
        BedrockLines.parses(helper, "playanimation @e animation.walk");
        BedrockLines.parses(helper, "playanimation @e animation.walk next.state 0.5 q.is_alive");
        BedrockLines.parses(helper, "event entity @e mcaddon:test_event");
        // Bedrock writes the port or leaves it out, and the line reaches the command as it stands.
        BedrockLines.parses(helper, "transfer @a \"example.test\"");
        BedrockLines.parses(helper, "transfer @a \"example.test\" 25565");
        helper.succeed();
    }

    /**
     * `/camera` and `/camerashake` take every word order Bedrock allows.
     *
     * Both build a deeper argument tree than anything else this mod registers, and each piece after
     * the preset may be left out, so what a pack wrote is only accepted if every one of those routes
     * through the tree ends somewhere. A missing route is a line dropped at load time.
     */
    @GameTest()
    public void cameraCommandsParse(GameTestHelper helper) {
        BedrockLines.parses(helper, "camera @a clear");
        BedrockLines.parses(helper, "camera @a set minecraft:free");
        BedrockLines.parses(helper, "camera @a set free rot 30 -90");
        BedrockLines.parses(helper, "camera @a set minecraft:free pos 1 2 3");
        BedrockLines.parses(helper, "camera @a set minecraft:free pos ~ ~ ~ rot 0 0");
        BedrockLines.parses(helper, "camera @a set minecraft:third_person ease 2 in_out_quad");
        BedrockLines.parses(helper, "camera @a set minecraft:third_person_front ease 0.5 linear pos 1 2 3 rot 0 0");
        BedrockLines.parses(helper, "camerashake add @a");
        BedrockLines.parses(helper, "camerashake add @a 0.5");
        BedrockLines.parses(helper, "camerashake add @a 0.5 3");
        BedrockLines.parses(helper, "camerashake add @a 0.5 3 rotational");
        BedrockLines.parses(helper, "camerashake stop @a");
        BedrockLines.parses(helper, "fog @a push minecraft:fog_crimson_forest \"my fog\"");
        BedrockLines.parses(helper, "fog @a pop \"my fog\"");
        BedrockLines.parses(helper, "fog @a remove \"my fog\"");
        helper.succeed();
    }

    /** Both commands run against a live target, and an event no entity declares is answered. */
    @GameTest()
    public void bedrockCommandsRun(GameTestHelper helper) {
        Entity target = place(helper, vanilla("armor_stand"));
        helper.assertTrue(target != null, "minecraft:armor_stand could not be created.");

        String selector = target.getStringUUID();
        helper.assertTrue(BedrockLines.run(helper, "playanimation " + selector + " animation.walk") == 1,
            "/playanimation reached no target.");
        helper.assertTrue(BedrockLines.run(helper, "event entity " + selector + " mcaddon:no_such_event") == 0,
            "/event fired an event nothing declares.");
        helper.succeed();
    }

    /**
     * An event raised on `tp:ember` that its definition does not declare does nothing, as in Bedrock,
     * and is named among the answers as the pack's own loose end rather than among the gaps.
     */
    @GameTest()
    public void anUndeclaredEventIsNamedAsThePacksOwn(GameTestHelper helper) {
        EntityType<?> ember = AddonEntities.typeOf("tp:ember");
        if (ember == null) {
            helper.succeed();
            return;
        }
        Entity target = place(helper, ember);
        helper.assertTrue(target != null, "tp:ember could not be created.");

        String event = "event entity " + target.getStringUUID() + " tp:never_declared";
        helper.assertTrue(BedrockLines.run(helper, event) == 0,
            "/event fired an event tp:ember does not declare.");
        String line = "event tp:never_declared, which tp:ember does not declare";
        helper.assertTrue(ActiveAddons.gaps().answers().stream().anyMatch(answer -> answer.contains(line)),
            "The undeclared event is not named among the answers: " + ActiveAddons.gaps().answers());
        helper.assertTrue(ActiveAddons.gaps().gaps().stream().noneMatch(gap -> gap.contains("tp:never_declared")),
            "The undeclared event is named among the gaps: " + ActiveAddons.gaps().gaps());
        helper.succeed();
    }

    /**
     * Each gap is counted against the add-on that asked for it. The test pack's `tp:pillar` carries a
     * `minecraft:connection` trait, and the second add-on's `tq:hermit` declares
     * `tq:second_pack_component` and its script calls `MolangVariableMap.setVector3`; an event raised
     * on a hermit that it does not declare is the second add-on's loose end. Each add-on's own report
     * names its own and none of the other's.
     */
    @GameTest()
    public void eachGapIsCountedAgainstTheAddOnThatAskedForIt(GameTestHelper helper) {
        ConvertedPack test = addon(pack -> "tp".equals(pack.namespace()));
        ConvertedPack second = addon(pack -> pack.packs().stream()
            .anyMatch(one -> one.manifest().uuid().toString().equals("69ad336a-08f9-460e-96cb-04f5fc523976")));
        EntityType<?> hermit = AddonEntities.typeOf("tq:hermit");
        if (test == null || second == null || hermit == null) {
            helper.succeed();
            return;
        }
        Entity placed = place(helper, hermit);
        helper.assertTrue(placed != null, "tq:hermit could not be created.");
        BedrockLines.run(helper, "event entity " + placed.getStringUUID() + " tq:never_declared");

        List<String> testGaps = test.gaps().lines();
        List<String> secondGaps = second.gaps().lines();
        helper.assertTrue(names(testGaps, "block trait minecraft:connection"),
            "The test pack's connection trait is not counted against it: " + testGaps);
        helper.assertTrue(names(secondGaps, "tq:second_pack_component"),
            "The second add-on's component is not counted against it: " + secondGaps);
        helper.assertTrue(names(secondGaps, "event tq:never_declared"),
            "The event raised on the hermit is not counted against the second add-on: " + secondGaps);
        helper.assertTrue(!names(testGaps, "tq:second_pack_component") && !names(testGaps, "tq:never_declared"),
            "The second add-on's gaps are counted against the test pack: " + testGaps);
        helper.assertTrue(!names(secondGaps, "block trait minecraft:connection"),
            "The test pack's gap is counted against the second add-on: " + secondGaps);

        ScriptHost scripts = ServerSession.of(helper.getLevel().getServer()).scripts();
        helper.assertTrue(scripts != null, "No pack script is running.");
        String member = "MolangVariableMap.setVector3";
        helper.assertTrue(second.packs().stream().anyMatch(pack -> names(scripts.coverage().report(pack), member)),
            "The second add-on's script call is not counted against it: " + scripts.coverage().report());
        helper.assertTrue(test.packs().stream().noneMatch(pack -> names(scripts.coverage().report(pack), member))
                && !names(scripts.coverage().unattributed(), member),
            "The second add-on's script call is counted elsewhere: " + scripts.coverage().report());
        helper.succeed();
    }

    private static ConvertedPack addon(java.util.function.Predicate<ConvertedPack> which) {
        return ActiveAddons.active().converted().stream().filter(which).findFirst().orElse(null);
    }

    private static boolean names(List<String> lines, String text) {
        return lines.stream().anyMatch(line -> line.contains(text));
    }

    /**
     * `/clearspawnpoint` takes away the respawn point a player was given.
     *
     * Java's own commands only ever give one, so the player is given a point first and then has it
     * taken away by the command this mod registers, named the way a function line names them.
     */
    @GameTest()
    public void aClearedSpawnPointIsGone(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            PlatformMobs.respawnAt(player, helper.getLevel(), helper.absolutePos(STAND));
            helper.assertTrue(PlatformMobs.respawnPosition(player) != null,
                "The player was given no spawn point to clear.");
            helper.assertTrue(BedrockLines.run(helper, "clearspawnpoint " + player.getScoreboardName()) == 1,
                "/clearspawnpoint reached no player.");
            helper.assertTrue(PlatformMobs.respawnPosition(player) == null,
                "/clearspawnpoint left the player's spawn point where it was.");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        helper.succeed();
    }

    /** An add-on entity is still in the world on the tick after it was summoned. */
    @GameTest()
    public void addonEntitySurvivesTheTickItSpawnedIn(GameTestHelper helper) {
        Set<EntityType<?>> types = AddonEntities.all().keySet();
        if (types.isEmpty()) {
            helper.succeed();
            return;
        }

        EntityType<?> type = types.iterator().next();
        Entity spawned = place(helper, type);
        helper.assertTrue(spawned != null, type + " could not be created.");
        helper.runAfterDelay(1, () -> {
            helper.assertFalse(spawned.isRemoved(), type + " was gone a tick after it was summoned.");
            helper.succeed();
        });
    }

    /**
     * Delivering the tick's data-driven triggers ends, and an entity no pack declares raises none.
     *
     * A listener on `dataDrivenEntityTrigger` may trigger another event, so the host holds the
     * trigger until its next tick rather than raising it in place. Ticking twice stands in for that:
     * the second tick has an empty queue and the tick still finishes.
     */
    @GameTest()
    public void entityEventDeliveryEndsInOneTick(GameTestHelper helper) {
        Entity plain = place(helper, vanilla("armor_stand"));
        helper.assertTrue(plain != null, "minecraft:armor_stand could not be created.");
        helper.assertFalse(EntityEvents.trigger(plain, "minecraft:entity_spawned", null),
            "An entity with no add-on definition ran an event.");

        if (ServerSession.of(helper.getLevel().getServer()).scripts() != null) {
            ServerSession.of(helper.getLevel().getServer()).scripts().tick(0);
            ServerSession.of(helper.getLevel().getServer()).scripts().tick(1);
        }
        helper.runAfterDelay(2, helper::succeed);
    }

    /**
     * A converted dimension decodes on the version that has to read it.
     *
     * A dimension type states a different set of fields on each supported version and a `dimension`
     * entry a data pack cannot decode stops a client on the screen asking the player to fix their
     * packs, which is a failure no compile and no count reports. Both are decoded here through the
     * game's own codecs, so a field name that moved fails the version it moved on.
     */
    @GameTest()
    public void aConvertedDimensionDecodes(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        com.mojang.serialization.DynamicOps<com.google.gson.JsonElement> ops =
            net.minecraft.resources.RegistryOps.create(
                com.mojang.serialization.JsonOps.INSTANCE, server.registryAccess());

        decodes(helper, "dimension type",
            net.minecraft.world.level.dimension.DimensionType.DIRECT_CODEC, ops,
            PlatformWorldgen.dimensionType(-64, 384));
        decodes(helper, "dimension",
            net.minecraft.world.level.dimension.LevelStem.CODEC, ops,
            at.ioexception.mcaddon.convert.Worldgen.voidDimension("minecraft:overworld",
                "minecraft:the_void"));
        helper.succeed();
    }

    /**
     * A pack's dimension is written on the version that can hold one and named on the one that
     * cannot, and a generator nothing converts is named on every version that reads dimensions.
     *
     * A world opened a second time reads the conversion the first one cached, and what the packs
     * asked for and did not get has to be named then as well.
     */
    @GameTest()
    public void aPackDimensionIsWrittenOrNamed(GameTestHelper helper) {
        at.ioexception.mcaddon.convert.ConvertedPack pack = ActiveAddons.active().converted().stream()
            .filter(one -> one.namespace().equals("tp")).findFirst().orElse(null);
        if (pack == null) {
            helper.succeed();
            return;
        }

        java.nio.file.Path data = pack.root().resolve("data").resolve("tp");
        boolean written = java.nio.file.Files.isRegularFile(data.resolve("dimension").resolve("grove.json"))
            && java.nio.file.Files.isRegularFile(data.resolve("dimension_type").resolve("grove.json"));
        java.util.List<String> report = ActiveAddons.gaps().gaps();
        if (PlatformWorldgen.convertsDimensions()) {
            helper.assertTrue(written, "tp:grove was not written as a dimension and its type.");
            helper.assertTrue(java.nio.file.Files.isRegularFile(data.resolve("dimension").resolve("chasm.json")),
                "tp:chasm names the overworld's generator, which Bedrock builds empty, and was not written.");
            helper.assertTrue(!java.nio.file.Files.exists(data.resolve("dimension").resolve("mire.json")),
                "tp:mire is a dimension Bedrock does not make and was written anyway.");
        } else {
            helper.assertTrue(!written, "tp:grove was written on a version that makes such a world experimental.");
            helper.assertTrue(report.stream().anyMatch(line -> line.contains("behaviour pack dimensions (needs ")),
                "tp:grove is not named among what the packs asked for: " + report);
        }
        helper.assertTrue(ActiveAddons.gaps().answers().stream()
                .anyMatch(line -> line.contains("dimensions/mire.json")),
            "tp:mire is not named among the files Bedrock does not load: " + ActiveAddons.gaps().answers());
        helper.succeed();
    }

    /** `tp:file` and `tp:brute` have no text in the test pack and are named from their ids. */
    @GameTest()
    public void anUnnamedItemAndEntityAreNamedFromTheirIds(GameTestHelper helper) throws java.io.IOException {
        at.ioexception.mcaddon.convert.ConvertedPack pack = ActiveAddons.active().converted().stream()
            .filter(one -> one.namespace().equals("tp")).findFirst().orElse(null);
        if (pack == null) {
            helper.succeed();
            return;
        }

        com.google.gson.JsonObject english = at.ioexception.mcaddon.util.Json.parseObject(
            pack.root().resolve("assets").resolve("tp").resolve("lang").resolve("en_us.json"));
        helper.assertValueEqual(english.get("item.tp.file").getAsString(), "File", "the name of tp:file");
        helper.assertValueEqual(english.get("entity.tp.brute").getAsString(), "Brute", "the name of tp:brute");
        helper.assertValueEqual(english.get("item.tp.wand").getAsString(), "Test Wand", "the name of tp:wand");
        helper.succeed();
    }

    /** The test pack's texture list names one image it ships and one it does not, and only the second is named. */
    @GameTest()
    public void aTextureListNamesWhatItListsAndThePackLacks(GameTestHelper helper) {
        boolean packLoaded = ActiveAddons.active().converted().stream()
            .anyMatch(one -> one.namespace().equals("tp"));
        if (!packLoaded) {
            helper.succeed();
            return;
        }

        java.util.List<String> report = ActiveAddons.gaps().gaps();
        helper.assertTrue(report.stream().anyMatch(line -> line.contains("textures/items/vanished_wand is listed")),
            "The listed texture the pack lacks is not named: " + report);
        helper.assertTrue(report.stream().noneMatch(line -> line.contains("textures/items/wand is listed")),
            "A listed texture the pack ships was named: " + report);
        helper.succeed();
    }

    /**
     * A pack's `cameras/presets` and `camera/splines` are read, and no preset field the test pack
     * states is named as unread: `tp:overlook`'s player effects and rendering reach, the orbit fields
     * `tp:orbit` and `tp:boom` state and the target fields of `tp:watch`, `tp:slow` and `tp:lookout`
     * are all drawn.
     */
    @GameTest()
    public void aCameraPresetsReadFieldsAreNotNamed(GameTestHelper helper) {
        if (ActiveAddons.active().converted().stream().noneMatch(one -> one.namespace().equals("tp"))) {
            helper.succeed();
            return;
        }

        java.util.List<String> report = ActiveAddons.gaps().gaps();
        for (String directory : java.util.List.of("cameras", "camera")) {
            helper.assertTrue(report.stream()
                    .noneMatch(line -> line.startsWith("    behaviour pack " + directory + ",")),
                "the pack's " + directory + " directory is named as one nothing reads: " + report);
        }
        for (String field : java.util.List.of("radius", "view_offset", "entity_offset", "starting_rot_x",
            "rotation_speed", "horizontal_rotation_limit", "tracking_radius", "align_target_and_camera_forward",
            "player_effects", "extend_player_rendering")) {
            helper.assertTrue(report.stream().noneMatch(line -> line.startsWith("    camera preset " + field + " x")),
                "the camera preset field " + field + " is read and is named as one that is not: " + report);
        }
        helper.succeed();
    }

    private static <T> void decodes(GameTestHelper helper, String what,
        com.mojang.serialization.Codec<T> codec,
        com.mojang.serialization.DynamicOps<com.google.gson.JsonElement> ops,
        com.google.gson.JsonObject json) {
        com.mojang.serialization.DataResult<T> result = codec.parse(ops, json);
        helper.assertTrue(result.result().isPresent(),
            "A converted " + what + " did not decode: "
                + result.error().map(Object::toString).orElse(""));
    }

    /**
     * Loading an add-on reads each of its files once, so a gap one of them carries is counted once,
     * whether the load converts the add-on or finds the conversion cached, and registering the same
     * add-ons again counts nothing.
     *
     * Each load is the one a client's visit makes: the packs are checked against what is
     * registered, converted and registered. Both loads read one copy of the test pack, so the second
     * finds the conversion the first one wrote. `tp:pillar` carries a `minecraft:connection` trait.
     */
    @GameTest()
    public void aLoadCountsEachGapOnce(GameTestHelper helper) {
        List<BedrockPack> installed = ActiveAddons.installed().packs().packs().stream()
            .filter(pack -> "tp".equals(ActiveAddons.installed().namespaceOf(pack)))
            .toList();
        if (installed.isEmpty()) {
            helper.succeed();
            return;
        }

        Map<BedrockPack, Path> copies = new LinkedHashMap<>();
        installed.forEach(pack -> copies.put(pack, copyOf(pack)));
        for (String load : List.of("converting", "cached")) {
            PackSet packs = new PackSet(copies.entrySet().stream()
                .map(copy -> new BedrockPack(copy.getValue(), copy.getKey().manifest(), "parse-once copy"))
                .toList(), List.of());
            Map<String, Integer> before = gaps(packs);
            AddonRegistry.conflict(packs);
            AddonSet set = AddonPacks.convert(packs);
            AddonRegistry.ensureRegistered(set);
            Map<String, Integer> loaded = gaps(packs);
            helper.assertTrue(rise(before, loaded).getOrDefault("block trait minecraft:connection", 0) == 1,
                "A " + load + " load did not count tp:pillar's connection trait once: " + rise(before, loaded));

            AddonRegistry.ensureRegistered(set);
            helper.assertTrue(rise(loaded, gaps(packs)).isEmpty(),
                "Registering the same add-ons again counted gaps again: " + rise(loaded, gaps(packs)));
        }
        // Registering the copies bound the test pack's entities to them, and every test after this
        // one counts an entity's gaps against the pack it is bound to.
        AddonRegistry.ensureRegistered(ActiveAddons.active());
        helper.succeed();
    }

    /** Every gap these packs hold, with how often it was counted. */
    private static Map<String, Integer> gaps(PackSet packs) {
        Map<String, Integer> counts = new HashMap<>();
        GapReport.sum(packs.packs().stream().map(BedrockPack::gaps).toList()).gaps().stream().skip(1).forEach(line -> {
            int times = line.lastIndexOf(" x");
            counts.put(line.substring(4, times), Integer.parseInt(line.substring(times + 2)));
        });
        return counts;
    }

    /** How much each gap counted in `after` rose over `before`, leaving out the ones that did not. */
    private static Map<String, Integer> rise(Map<String, Integer> before, Map<String, Integer> after) {
        Map<String, Integer> risen = new TreeMap<>();
        after.forEach((gap, count) -> {
            if (count > before.getOrDefault(gap, 0)) risen.put(gap, count - before.getOrDefault(gap, 0));
        });
        return risen;
    }

    /** A copy of the pack's directory in a directory of its own. */
    private static Path copyOf(BedrockPack pack) {
        try {
            Path original = pack.file("manifest.json").getParent();
            Path copy = Files.createTempDirectory("mcaddon-parse-once");
            try (Stream<Path> walk = Files.walk(original)) {
                for (Path source : walk.toList()) {
                    Path target = copy.resolve(original.relativize(source).toString());
                    if (Files.isDirectory(source)) {
                        Files.createDirectories(target);
                    } else {
                        Files.copy(source, target);
                    }
                }
            }
            return copy;
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static EntityType<?> vanilla(String path) {
        return BuiltInRegistries.ENTITY_TYPE.getOptional(Platform.id("minecraft", path)).orElse(null);
    }

    /** Null when the type has no entity to build, which every assertion here treats as a failure. */
    private static Entity place(GameTestHelper helper, EntityType<?> type) {
        ServerLevel level = helper.getLevel();
        Entity entity = type == null ? null : PlatformMobs.createMob(type, level);
        if (entity == null) return null;

        BlockPos where = helper.absolutePos(STAND);
        PlatformMobs.placeAt(entity, where.getX() + 0.5, where.getY(), where.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(entity);
        return entity;
    }
}
