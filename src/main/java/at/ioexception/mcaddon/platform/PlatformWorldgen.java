package at.ioexception.mcaddon.platform;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

import java.util.List;
import java.util.Optional;

/** The calls about worldgen data, structures and templates whose spelling differs between versions. */
public final class PlatformWorldgen {
    private PlatformWorldgen() {
    }

    /** The placed feature a level's registries hold under that id, or null. */
    public static net.minecraft.world.level.levelgen.placement.PlacedFeature placedFeature(ServerLevel level,
        Identifier id) {
        //? if >=26 {
        return level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE)
            .getValue(id);
        //?} else {
        /*return level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE)
            .get(id);
        *///?}
    }

    /**
     * Whether a jigsaw can be placed without waterlogging what it puts into water. 1.20.1 has no
     * liquid settings and waterlogs every block that can be.
     */
    public static boolean placesJigsawsDry() {
        //? if >=1.21 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * Java's `place jigsaw` with the settings Bedrock's command adds. False when nothing fits at that
     * position.
     */
    public static boolean placeJigsaw(ServerLevel level,
        net.minecraft.core.Holder<net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool> pool,
        Identifier target, int depth, net.minecraft.core.BlockPos at, JigsawSettings settings) {
        return place(level, pool, Optional.of(target), depth, at, false, Optional.empty(), null, settings);
    }

    /**
     * A jigsaw structure placed from its own definition with the settings Bedrock's `place structure`
     * adds. Its start height is sampled at the position's column unless `ignoreStartHeight` puts the
     * start at the position's own height, which also drops the heightmap projection. False when
     * nothing fits there.
     */
    public static boolean placeStructure(ServerLevel level,
        net.minecraft.world.level.levelgen.structure.structures.JigsawStructure structure,
        net.minecraft.core.BlockPos at, boolean ignoreStartHeight, JigsawSettings settings) {
        var fields = (at.ioexception.mcaddon.mixin.JigsawStructureAccessor) (Object) structure;
        var generator = level.getChunkSource().getGenerator();
        var start = ignoreStartHeight ? at : at.atY(fields.mcaddon$startHeight().sample(level.getRandom(),
            //? if >=26.4 {
            /*net.minecraft.world.level.levelgen.VerticalAnchor.Context.from(generator, level)));
            *///?} else {
            new net.minecraft.world.level.levelgen.WorldGenerationContext(generator, level)));
            //?}
        return place(level, fields.mcaddon$startPool(), fields.mcaddon$startJigsawName(), fields.mcaddon$maxDepth(),
            start, fields.mcaddon$useExpansionHack(),
            ignoreStartHeight ? Optional.empty() : fields.mcaddon$projectStartToHeightmap(), structure, settings);
    }

    /**
     * Builds the pieces of a jigsaw and places them, counting the entities the pieces bring along as
     * new when they were not standing in the area beforehand. A null `from` is a pool placed on its
     * own, which has no structure definition to take the limits from.
     */
    private static boolean place(ServerLevel level,
        net.minecraft.core.Holder<net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool> pool,
        Optional<Identifier> target, int depth, net.minecraft.core.BlockPos start, boolean expansionHack,
        Optional<net.minecraft.world.level.levelgen.Heightmap.Types> project,
        net.minecraft.world.level.levelgen.structure.structures.JigsawStructure from, JigsawSettings settings) {
        net.minecraft.world.level.chunk.ChunkGenerator generator = level.getChunkSource().getGenerator();
        net.minecraft.world.level.levelgen.RandomState random = level.getChunkSource().randomState();
        net.minecraft.world.level.levelgen.structure.Structure.GenerationContext context =
            new net.minecraft.world.level.levelgen.structure.Structure.GenerationContext(level.registryAccess(),
                //? if >=26.3 {
                /*generator, generator.getBiomeSource(),
                random.createClimateSampler(
                    net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED),
                random,
                *///?} else {
                generator, generator.getBiomeSource(), random,
                //?}
                structureTemplates(level.getServer()), level.getSeed(),
                new net.minecraft.world.level.ChunkPos(start.getX() >> 4, start.getZ() >> 4), level, biome -> true);
        var fields = (at.ioexception.mcaddon.mixin.JigsawStructureAccessor) (Object) from;
        Optional<net.minecraft.world.level.levelgen.structure.Structure.GenerationStub> stub;
        //? if >=1.21 {
        var liquid = settings.waterlog()
            ? net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.APPLY_WATERLOGGING
            : net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.IGNORE_WATERLOGGING;
        //? if >=26 {
        var maxDistance = from == null
            ? new net.minecraft.world.level.levelgen.structure.structures.JigsawStructure.MaxDistance(128)
            : fields.mcaddon$maxDistanceFromCenter();
        //?} else {
        /*int maxDistance = from == null ? 128 : fields.mcaddon$maxDistanceFromCenter();
        *///?}
        var aliases = from == null
            ? net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup.EMPTY
            : net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasLookup.create(
                fields.mcaddon$poolAliases(), start, level.getSeed());
        var padding = from == null
            ? net.minecraft.world.level.levelgen.structure.structures.JigsawStructure.DEFAULT_DIMENSION_PADDING
            : fields.mcaddon$dimensionPadding();
        stub = net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement.addPieces(context, pool, target,
            depth, start, expansionHack, project, maxDistance, aliases, padding, liquid);
        //?} else {
        /*int maxDistance = from == null ? 128 : fields.mcaddon$maxDistanceFromCenter();
        stub = net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement.addPieces(context, pool, target,
            depth, start, expansionHack, project, maxDistance);
        *///?}
        if (stub.isEmpty()) return false;

        var pieces = stub.get().getPiecesBuilder().build();
        var area = net.minecraft.world.phys.AABB.of(pieces.calculateBoundingBox());
        java.util.Set<Entity> before = new java.util.HashSet<>(level.getEntities((Entity) null, area, entity -> true));
        pieces.pieces().stream()
            .filter(net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece.class::isInstance)
            .map(net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece.class::cast)
            .forEach(piece -> piece.place(level, level.structureManager(), generator, level.getRandom(),
                net.minecraft.world.level.levelgen.structure.BoundingBox.infinite(), start, settings.keepJigsaws()));
        if (!settings.includeEntities()) {
            level.getEntities((Entity) null, area,
                entity -> !before.contains(entity) && !(entity instanceof net.minecraft.world.entity.player.Player))
                .forEach(Entity::discard);
        }
        return true;
    }

    /**
     * Adds one natural spawn to a biome.
     *
     * The weight moved out of the spawner entry and into the call in 26, and Fabric renamed its
     * accessor for the settings in the same release.
     */
    public static void addSpawn(net.fabricmc.fabric.api.biome.v1.BiomeModificationContext context,
        MobCategory category, EntityType<?> type, int weight, int minimum, int maximum) {
        //? if >=26.3 {
        /*context.getMobSpawnSettings().addSpawn(category,
            new net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData(type,
                net.minecraft.util.valueproviders.UniformInt.of(minimum, maximum)), weight);
        *///?} elif >=26 {
        context.getMobSpawnSettings().addSpawn(category,
            new net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData(type, minimum, maximum), weight);
        //?} else {
        /*context.getSpawnSettings().addSpawn(category,
            new net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData(type, weight, minimum, maximum));
        *///?}
    }

    /**
     * The tag that lets a snow layer lie on a block whatever the shape of its top face.
     *
     * Without it a snow layer only settles where the face below it is full, which is the rule
     * `minecraft:precipitation_interactions` overrides when it asks for snow to gather.
     */
    public static String snowSupportTag() {
        //? if >=26 {
        return "minecraft:support_override_snow_layer";
        //?} else {
        /*return "minecraft:snow_layer_can_survive_on";
        *///?}
    }

    /**
     * Reads a template out of Java's structure NBT, its block names looked up in the registry.
     *
     * A registry is its own lookup from 1.21.2; before that it hands one out. From 26.4 a template
     * is made by reading it, and nothing reads into one that exists.
     */
    public static StructureTemplate templateOf(net.minecraft.nbt.CompoundTag tag) {
        //? if >=26.4 {
        /*return StructureTemplate.load(BuiltInRegistries.BLOCK, tag);
        *///?} else {
        StructureTemplate template = new StructureTemplate();
        //? if >=1.21.2 {
        template.load(BuiltInRegistries.BLOCK, tag);
        //?} else {
        /*template.load(BuiltInRegistries.BLOCK.asLookup(), tag);
        *///?}
        return template;
        //?}
    }

    /**
     * Keeps a template under an id, where a load finds it and the world's save of that id writes it.
     *
     * Before 26.4 the manager hands out an empty template of its own to fill.
     */
    public static void storeTemplate(
        net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager manager,
        Identifier id, StructureTemplate template) {
        //? if >=26.4 {
        /*manager.store(id, template);
        *///?} else {
        manager.getOrCreate(id).load(BuiltInRegistries.BLOCK, template.save(new net.minecraft.nbt.CompoundTag()));
        //?}
    }

    /** Where a structure the world saved under this id is written. */
    public static java.nio.file.Path savedStructureFile(
        StructureTemplateManager manager, Identifier id) {
        //? if >=26 {
        return manager.worldTemplates().createAndValidatePathToStructure(id,
            StructureTemplateManager.WORLD_STRUCTURE_LISTER);
        //?} else if >=1.21 {
        /*return manager.createAndValidatePathToGeneratedStructure(id, ".nbt");
        *///?} else {
        /*return manager.getPathToGeneratedStructure(id, ".nbt");
        *///?}
    }

    /** Whether a block a template places into water keeps the water, which 1.21 made a setting. */
    public static void keepLiquids(
        net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings settings, boolean keep) {
        //? if >=1.21 {
        settings.setLiquidSettings(keep
            ? net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.APPLY_WATERLOGGING
            : net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings.IGNORE_WATERLOGGING);
        //?} else {
        /*settings.setKeepLiquids(keep);
        *///?}
    }

    /**
     * Copies a region of the world into a structure template, leaving out structure voids the way a
     * structure block does in either edition.
     */
    public static StructureTemplate captured(ServerLevel level, net.minecraft.core.BlockPos corner,
        net.minecraft.core.Vec3i size, boolean entities) {
        //? if >=26.4 {
        /*return StructureTemplate.createFromWorld(level, corner, size, "?", entities,
            List.of(net.minecraft.world.level.block.Blocks.STRUCTURE_VOID));
        *///?} else {
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, corner, size, entities,
            List.of(net.minecraft.world.level.block.Blocks.STRUCTURE_VOID));
        return template;
        //?}
    }

    /**
     * Whether a pack's worldgen is converted at all on this version.
     *
     * An entry a data pack puts in a worldgen registry is stable only while the pack it came from
     * carries a `KnownPack`, and 1.20.1 has no such class: everything a pack that is not built in
     * supplies decodes as experimental there, the level data keeps that lifecycle, and the client
     * then asks the player whether to load the world at all, on every open, with no way to answer
     * once. A pack whose biomes would do that to a world is a pack too new for the version, so its
     * worldgen is named through `/mcaddon entities` and none of it is written.
     */
    public static boolean convertsWorldgen() {
        //? if >=1.21 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * The block a dimension's terrain is made of before its surface is painted. From 26.4 the
     * settings name none and the material rule lays every block, ending in the dimension's own, so
     * it is told from the fluid the dimension's seas are filled with.
     */
    public static net.minecraft.world.level.block.state.BlockState defaultBlock(
        net.minecraft.world.level.levelgen.NoiseGeneratorSettings settings) {
        //? if >=26.4 {
        /*net.minecraft.world.level.block.state.BlockState fluid = settings.defaultFluid();
        if (fluid.is(net.minecraft.world.level.block.Blocks.WATER)) {
            return net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
        }
        return fluid.is(net.minecraft.world.level.block.Blocks.LAVA)
            ? net.minecraft.world.level.block.Blocks.NETHERRACK.defaultBlockState()
            : net.minecraft.world.level.block.Blocks.END_STONE.defaultBlockState();
        *///?} else {
        return settings.defaultBlock();
        //?}
    }

    /**
     * Whether a pack's own dimensions are converted at all on this version.
     *
     * `WorldDimensions.bake` decides the level stem registry's lifecycle from the set of dimensions
     * the world ends up with, and the two editions of that test disagree. From 26 it is
     * `keys.containsAll(BUILTIN_ORDER)`, so a world carrying the three the game ships stays stable
     * however many more a pack adds. Before that it is `list.size() == VANILLA_DIMENSION_COUNT`, so
     * a fourth dimension of any kind makes the world experimental and a client asks the player
     * whether to load it at all, every time they open it. A pack whose dimensions would do that is
     * a pack too new for the version, so they are named through `/mcaddon entities` and none of
     * them is written.
     */
    public static boolean convertsDimensions() {
        //? if >=26 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /** Java grows poplars from 26.3, with placers of their own. */
    public static boolean growsPoplars() {
        //? if >=26.3 {
        /*return true;
        *///?} else {
        return false;
        //?}
    }

    /**
     * How many timelines of a namespace's own the overworld is given, or -1 where there are none.
     *
     * Versions before 26 have no such registry and answer -1.
     */
    public static int overworldTimelines(net.minecraft.server.level.ServerLevel level,
        String namespace) {
        //? if >=26 {
        int found = 0;
        for (net.minecraft.core.Holder<net.minecraft.world.timeline.Timeline> timeline
            : level.dimensionType().timelines()) {
            java.util.Optional<net.minecraft.resources.ResourceKey<
                net.minecraft.world.timeline.Timeline>> key = timeline.unwrapKey();
            if (key.isPresent() && key.get().identifier().getNamespace().equals(namespace)) found++;
        }
        return found;
        //?} else {
        /*return -1;
        *///?}
    }

    /**
     * The empty carver list a converted biome carries.
     *
     * A Bedrock biome states no carvers, and the field is required either way. 26 made it one list;
     * before that it is a map from the carving step to a list, and the two steps are `air` and
     * `liquid`.
     */
    public static void emptyCarvers(com.google.gson.JsonObject biome) {
        //? if >=26 {
        biome.add("carvers", new com.google.gson.JsonArray());
        //?} else {
        /*biome.add("carvers", new com.google.gson.JsonObject());
        *///?}
    }

    /**
     * How often a converted biome's chunks are stocked with creatures as they generate, and the
     * empty spawn lists a pack's spawn rules fill.
     *
     * Up to 26.2 a biome carries both as fields and the lists are required. From 26.3 they are
     * environment attributes, and a biome without the spawn attribute spawns nothing of its own.
     */
    public static void biomeSpawning(com.google.gson.JsonObject biome, float creatureProbability) {
        //? if >=26.3 {
        /*com.google.gson.JsonObject attributes = biome.has("attributes")
            ? biome.getAsJsonObject("attributes") : new com.google.gson.JsonObject();
        attributes.addProperty("minecraft:gameplay/creature_world_gen_spawn_probability",
            creatureProbability);
        biome.add("attributes", attributes);
        *///?} else {
        biome.add("spawners", new com.google.gson.JsonObject());
        biome.add("spawn_costs", new com.google.gson.JsonObject());
        biome.addProperty("creature_spawn_probability", creatureProbability);
        //?}
    }

    /** The data pack directory a configured feature is read from. */
    public static String featureDirectory() {
        //? if >=26.3 {
        /*return "worldgen/feature";
        *///?} else {
        return "worldgen/configured_feature";
        //?}
    }

    /**
     * A configured feature as the version writes one: from 26.3 the type's own fields sit beside
     * the type name, and before that they sit under `config`.
     */
    public static com.google.gson.JsonObject feature(String type, com.google.gson.JsonObject config) {
        com.google.gson.JsonObject json = new com.google.gson.JsonObject();
        json.addProperty("type", type);
        //? if >=26.3 {
        /*config.entrySet().forEach(field -> json.add(field.getKey(), field.getValue()));
        *///?} else {
        json.add("config", config);
        //?}
        return json;
    }

    /**
     * A block state as worldgen data writes one. 26.3 renamed `Name` to `id` and `Properties` to
     * `properties`.
     */
    public static com.google.gson.JsonObject blockState(String block,
        java.util.Map<String, String> properties) {
        com.google.gson.JsonObject state = new com.google.gson.JsonObject();
        com.google.gson.JsonObject written = new com.google.gson.JsonObject();
        properties.forEach(written::addProperty);
        //? if >=26.3 {
        /*state.addProperty("id", block);
        if (!properties.isEmpty()) state.add("properties", written);
        *///?} else {
        state.addProperty("Name", block);
        if (!properties.isEmpty()) state.add("Properties", written);
        //?}
        return state;
    }

    /** A block state provider of one state. 26.3 reads the state itself as one. */
    public static com.google.gson.JsonObject simpleProvider(com.google.gson.JsonObject state) {
        //? if >=26.3 {
        /*return state;
        *///?} else {
        com.google.gson.JsonObject provider = new com.google.gson.JsonObject();
        provider.addProperty("type", stateProvider("simple"));
        provider.add("state", state);
        return provider;
        //?}
    }

    /**
     * The type name of a block state provider, given as the part both versions share: `simple` or
     * `weighted`. Up to 26.2 each ends in `_state_provider`.
     */
    public static String stateProvider(String kind) {
        //? if >=26.3 {
        /*return "minecraft:" + kind;
        *///?} else {
        return "minecraft:" + kind + "_state_provider";
        //?}
    }

    /** Whether fire burns out sooner in a converted biome, an environment attribute from 26. */
    public static void fireBurnout(com.google.gson.JsonObject biome, boolean humid) {
        //? if >=26 {
        if (!biome.has("attributes")) biome.add("attributes", new com.google.gson.JsonObject());
        biome.getAsJsonObject("attributes").addProperty("minecraft:gameplay/increased_fire_burnout", humid);
        //?} else {
        /*at.ioexception.mcaddon.pack.GapReport.current().unsupported("biome minecraft:humidity (needs 26 or newer)");
        *///?}
    }

    /**
     * How a converted biome looks and sounds, as the version writes it.
     *
     * Up to 1.21 a biome states its own fog, sky and water fog beside the water colour, and all
     * four are required. Its ambient particle, its three ambient sound moments and its music are
     * fields of the same `effects` block. 26 left the water colour and the tints in `effects` and
     * moved the rest onto environment attributes, which a biome contributes a layer of, and which
     * carry the two fog distances, the music volume and an underwater track as well.
     */
    public static void biomeEffects(com.google.gson.JsonObject biome,
        at.ioexception.mcaddon.bedrock.ClientBiomeDefinition painted) {
        at.ioexception.mcaddon.bedrock.FogDefinition fog = painted.fog();
        at.ioexception.mcaddon.bedrock.BiomeSounds sounds = painted.sounds();
        at.ioexception.mcaddon.bedrock.BiomeMusic music = painted.music();

        com.google.gson.JsonObject effects = new com.google.gson.JsonObject();
        effects.addProperty("water_color", painted.water() >= 0 ? painted.water()
            : at.ioexception.mcaddon.bedrock.ClientBiomeDefinition.DEFAULT_WATER);
        if (painted.grass() >= 0) effects.addProperty("grass_color", painted.grass());
        if (painted.foliage() >= 0) effects.addProperty("foliage_color", painted.foliage());

        //? if >=26 {
        if (painted.dryFoliage() >= 0) {
            effects.addProperty("dry_foliage_color", painted.dryFoliage());
        }

        com.google.gson.JsonObject attributes = new com.google.gson.JsonObject();
        if (painted.sky() >= 0) attributes.addProperty("minecraft:visual/sky_color", painted.sky());
        attribute(attributes, "fog", fog.air());
        attribute(attributes, "water_fog", fog.water());

        if (painted.particles().painted()) {
            com.google.gson.JsonArray drawn = new com.google.gson.JsonArray();
            drawn.add(ambientParticle(painted.particles()));
            attributes.add("minecraft:visual/ambient_particles", drawn);
        }
        if (sounds.heard()) {
            com.google.gson.JsonObject heard = new com.google.gson.JsonObject();
            if (sounds.loop() != null) heard.addProperty("loop", sounds.loop());
            if (sounds.mood() != null) heard.add("mood", moodSound(sounds.mood()));
            if (sounds.addition() != null) {
                com.google.gson.JsonArray additions = new com.google.gson.JsonArray();
                additions.add(additionsSound(sounds));
                heard.add("additions", additions);
            }
            attributes.add("minecraft:audio/ambient_sounds", heard);
        }
        if (music.track() != null || music.underwater() != null) {
            com.google.gson.JsonObject background = new com.google.gson.JsonObject();
            if (music.track() != null) background.add("default", music(music.track()));
            if (music.underwater() != null) {
                background.add("underwater", music(music.underwater()));
            }
            attributes.add("minecraft:audio/background_music", background);
        }
        if (music.volume() >= 0) {
            attributes.addProperty("minecraft:audio/music_volume", music.volume());
        }
        if (attributes.size() > 0) biome.add("attributes", attributes);
        //?} else {
        /*effects.addProperty("sky_color", painted.sky() >= 0 ? painted.sky()
            : at.ioexception.mcaddon.convert.Worldgen.skyColour(
                biome.get("temperature").getAsFloat()));
        effects.addProperty("fog_color", fog.air().colour() >= 0 ? fog.air().colour() : 12638463);
        effects.addProperty("water_fog_color",
            fog.water().colour() >= 0 ? fog.water().colour() : 329011);
        if (painted.dryFoliage() >= 0) {
            at.ioexception.mcaddon.pack.GapReport.current()
                .unsupported("client biome minecraft:dry_foliage_color");
        }
        if (fog.air().start() >= 0 || fog.air().end() >= 0
            || fog.water().start() >= 0 || fog.water().end() >= 0) {
            at.ioexception.mcaddon.pack.GapReport.current()
                .unsupported("fog distance (needs 26 or newer)");
        }

        if (painted.particles().painted()) {
            effects.add("particle", ambientParticle(painted.particles()));
        }
        if (sounds.loop() != null) effects.addProperty("ambient_sound", sounds.loop());
        if (sounds.mood() != null) effects.add("mood_sound", moodSound(sounds.mood()));
        if (sounds.addition() != null) effects.add("additions_sound", additionsSound(sounds));
        if (music.track() != null) effects.add("music", music(music.track()));
        if (music.underwater() != null) {
            at.ioexception.mcaddon.pack.GapReport.current().unsupported(
                "client biome minecraft:biome_music underwater_music (needs 26 or newer)");
        }
        if (music.volume() >= 0) {
            at.ioexception.mcaddon.pack.GapReport.current().unsupported(
                "client biome minecraft:biome_music volume_multiplier (needs 26 or newer)");
        }
        *///?}
        biome.add("effects", effects);
    }

    /**
     * The dimension type a converted dimension stands in, as the version spells one.
     *
     * A Bedrock dimension states a band of height and nothing else about the world it makes, so
     * everything beside `min_y` and `height` is the overworld's own answer. What differs is the
     * rest of the field list: up to 1.21 a dimension type carries `ultrawarm`, `natural`,
     * `bed_works`, `respawn_anchor_works`, `piglin_safe`, `has_raids` and an `effects` name, and 26
     * replaced all seven with environment attributes it reads off the biome and a flag for the
     * dragon fight.
     */
    public static com.google.gson.JsonObject dimensionType(int minimumY, int height) {
        com.google.gson.JsonObject type = new com.google.gson.JsonObject();
        type.addProperty("has_skylight", true);
        type.addProperty("has_ceiling", false);
        type.addProperty("coordinate_scale", 1.0);
        type.addProperty("ambient_light", 0.0f);
        type.addProperty("min_y", minimumY);
        type.addProperty("height", height);
        type.addProperty("logical_height", height);
        type.addProperty("infiniburn", "#minecraft:infiniburn_overworld");
        type.addProperty("monster_spawn_block_light_limit", 0);

        type.add("monster_spawn_light_level", monsterSpawnLight());

        //? if >=26 {
        type.addProperty("has_ender_dragon_fight", false);
        //?} else {
        /*type.addProperty("ultrawarm", false);
        type.addProperty("natural", true);
        type.addProperty("bed_works", true);
        type.addProperty("respawn_anchor_works", false);
        type.addProperty("piglin_safe", false);
        type.addProperty("has_raids", true);
        type.addProperty("effects", "minecraft:overworld");
        *///?}
        return type;
    }

    /**
     * The light levels monsters spawn at, which is the overworld's own band of nought to seven.
     *
     * It is an int provider, and the two editions of Java write a dispatched value differently: from
     * 1.21 the chosen type's own fields sit beside the type name, and before that they sit under a
     * `value` block of their own.
     */
    private static com.google.gson.JsonObject monsterSpawnLight() {
        com.google.gson.JsonObject light = new com.google.gson.JsonObject();
        light.addProperty("type", "minecraft:uniform");
        //? if >=1.21 {
        light.addProperty("min_inclusive", 0);
        light.addProperty("max_inclusive", 7);
        //?} else {
        /*com.google.gson.JsonObject band = new com.google.gson.JsonObject();
        band.addProperty("min_inclusive", 0);
        band.addProperty("max_inclusive", 7);
        light.add("value", band);
        *///?}
        return light;
    }

    /**
     * The particle a biome drops through its air, and how often.
     *
     * Both versions state a particle and a probability. 26 keys the particle under `particle` and
     * holds a list of these, and before that it is `options` and one entry at most.
     */
    private static com.google.gson.JsonObject ambientParticle(
        at.ioexception.mcaddon.bedrock.BiomeParticles particles) {
        com.google.gson.JsonObject options = new com.google.gson.JsonObject();
        options.addProperty("type", particles.particle());

        com.google.gson.JsonObject drawn = new com.google.gson.JsonObject();
        //? if >=26 {
        drawn.add("particle", options);
        //?} else {
        /*drawn.add("options", options);
        *///?}
        drawn.addProperty("probability", particles.probability());
        return drawn;
    }

    /**
     * The mood sound, with the timing Java's own caves use.
     *
     * Bedrock names the sound and nothing else, so how long the silence is, how far a dark block is
     * searched for and how far in front of it the sound plays are the numbers Java states for the
     * mood every biome without one of its own falls back to.
     */
    private static com.google.gson.JsonObject moodSound(String sound) {
        com.google.gson.JsonObject mood = new com.google.gson.JsonObject();
        mood.addProperty("sound", sound);
        mood.addProperty("tick_delay", 6000);
        mood.addProperty("block_search_extent", 8);
        mood.addProperty("offset", 2.0);
        return mood;
    }

    private static com.google.gson.JsonObject additionsSound(
        at.ioexception.mcaddon.bedrock.BiomeSounds sounds) {
        com.google.gson.JsonObject additions = new com.google.gson.JsonObject();
        additions.addProperty("sound", sounds.addition());
        additions.addProperty("tick_chance", sounds.additionChance());
        return additions;
    }

    /**
     * One track and the silence around it.
     *
     * Bedrock has no equivalent of Java's `replace_current_music`, and a biome the player walks
     * into waits for the current track to end, which is what false means.
     */
    private static com.google.gson.JsonObject music(
        at.ioexception.mcaddon.bedrock.MusicDefinitions track) {
        com.google.gson.JsonObject playing = new com.google.gson.JsonObject();
        playing.addProperty("sound", track.event());
        playing.addProperty("min_delay", track.minDelay());
        playing.addProperty("max_delay", track.maxDelay());
        playing.addProperty("replace_current_music", false);
        return playing;
    }

    //? if >=26 {
    /**
     * One camera location as the environment attributes a biome layer states it with.
     *
     * An attribute written as a bare value replaces whatever the dimension beneath it holds, which
     * is what a Bedrock fog does to the location it names.
     */
    private static void attribute(com.google.gson.JsonObject attributes, String name,
        at.ioexception.mcaddon.bedrock.FogDefinition.Location location) {
        if (!location.painted()) return;

        if (location.colour() >= 0) {
            attributes.addProperty("minecraft:visual/" + name + "_color", location.colour());
        }
        if (location.start() >= 0) {
            attributes.addProperty("minecraft:visual/" + name + "_start_distance", location.start());
        }
        if (location.end() >= 0) {
            attributes.addProperty("minecraft:visual/" + name + "_end_distance", location.end());
        }
    }
    //?}

    /** The structure templates a server saves and loads by name. */
    public static net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager
        structureTemplates(net.minecraft.server.MinecraftServer server) {
        //? if >=26.3 {
        /*return server.getStructureTemplateManager();
        *///?} else {
        return server.getStructureManager();
        //?}
    }
}
