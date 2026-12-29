package at.ioexception.mcaddon.platform;

import at.ioexception.mcaddon.McAddon;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
//? if >=1.21 {
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
//?}
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The calls about building items, blocks, entity types and packs whose spelling differs between versions. */
public final class PlatformRegistries {
    private PlatformRegistries() {
    }

    /** The builder started naming its type with a registry key rather than a string in 1.21.2. */
    public static <T extends Entity> EntityType<T> buildEntityType(EntityType.Builder<T> builder, Identifier id) {
        //? if >=1.21.2 {
        return builder.build(ResourceKey.create(net.minecraft.core.registries.Registries.ENTITY_TYPE, id));
        //?} else {
        /*return builder.build(id.toString());
        *///?}
    }

    /**
     * A pack the game reads out of a directory, built without consulting its metadata.
     *
     * The metadata is supplied here rather than read back off disk so the pack is always reported as
     * compatible: one converted directory is contributed to both the resource and the data pack
     * repository, and a single `pack.mcmeta` cannot carry the right format number for both.
     *
     * `knownAs` is what one installation of an add-on calls itself to another. A pack that names
     * itself is a pack the game registers entries from as stable, which is what keeps a world
     * holding a converted registry entry from opening behind a screen asking whether to load it.
     * The same name on two machines is what lets a server leave the content of those entries out of
     * what it sends, and a name nothing on the far side answers to costs only the saving.
     */
    public static Pack directoryPack(String id, String title, Path directory, PackType type,
        String knownAs, String knownVersion, Pack.Position position) {
        Component name = Component.literal(title);
        //? if >=1.21 {
        Optional<net.minecraft.server.packs.repository.KnownPack> known = Optional.of(
            new net.minecraft.server.packs.repository.KnownPack(McAddon.MOD_ID, knownAs, knownVersion));
        PackLocationInfo location = new PackLocationInfo(id, name, PackSource.BUILT_IN, known);
        Pack.ResourcesSupplier resources = new Pack.ResourcesSupplier() {
            //? if >=26.3 {
            /*@Override
            public net.minecraft.server.packs.PackMetadataResources openMetadata(PackLocationInfo info) {
                return new PathPackResources(info, directory);
            }

            @Override
            public java.util.stream.Stream<PackResources> openResources(PackLocationInfo info,
                Pack.Metadata metadata) {
                return java.util.stream.Stream.of(new PathPackResources(info, directory));
            }
            *///?} else {
            @Override
            public PackResources openPrimary(PackLocationInfo info) {
                return new PathPackResources(info, directory);
            }

            @Override
            public PackResources openFull(PackLocationInfo info, Pack.Metadata metadata) {
                return new PathPackResources(info, directory);
            }
            //?}
        };
        // The features a pack asks for are what the world ends up enabled for, and a world enabled
        // for anything other than the ordinary set is one the game calls experimental: every world
        // with this mod installed would open behind a warning asking whether to load it at all.
        Pack.Metadata metadata = new Pack.Metadata(name, PackCompatibility.COMPATIBLE,
            FeatureFlags.VANILLA_SET, List.of());
        return new Pack(location, resources, metadata, new PackSelectionConfig(true, position, true));
        //?} else {
        /*Pack.ResourcesSupplier resources = ignored -> new PathPackResources(id, directory, false);
        return Pack.readMetaAndCreate(id, name, true, resources, type, position, PackSource.BUILT_IN);
        *///?}
    }

    /** Fabric renamed its creative tab builder in 26 to follow the game's own rename. */
    public static net.minecraft.world.item.CreativeModeTab.Builder creativeTab() {
        //? if >=26 {
        return net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab.builder();
        //?} else {
        /*return net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup.builder();
        *///?}
    }

    /**
     * Puts items into a tab the game already has each time it is built, under the name Fabric gives
     * that event in 26.
     */
    public static void addToCreativeTab(
        net.minecraft.resources.ResourceKey<net.minecraft.world.item.CreativeModeTab> tab,
        java.util.function.Supplier<java.util.List<net.minecraft.world.item.Item>> items) {
        //? if >=26 {
        net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents.modifyOutputEvent(tab)
            .register(output -> items.get().forEach(output::accept));
        //?} else {
        /*net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents.modifyEntriesEvent(tab)
            .register(entries -> items.get().forEach(entries::accept));
        *///?}
    }

    /**
     * Makes an item edible.
     *
     * The saturation field was renamed in 1.21, and from 1.21.2 how long eating takes moved out of
     * the food properties and into a separate consumable component. Before that a food is eaten in
     * one of two times, 1.6 seconds or the 0.8 of a fast one, so a pack asking for 0.8 or less gets
     * the fast one.
     */
    public static Item.Properties food(Item.Properties properties, int nutrition, float saturation,
        boolean alwaysEdible, float seconds) {
        //? if >=1.21.2 {
        net.minecraft.world.food.FoodProperties.Builder food = new net.minecraft.world.food.FoodProperties
            .Builder().nutrition(nutrition).saturationModifier(saturation);
        if (alwaysEdible) food = food.alwaysEdible();
        return properties.food(food.build(), net.minecraft.world.item.component.Consumable.builder()
            .consumeSeconds(seconds).build());
        //?} else if >=1.21 {
        /*net.minecraft.world.food.FoodProperties.Builder food = new net.minecraft.world.food.FoodProperties
            .Builder().nutrition(nutrition).saturationModifier(saturation);
        if (alwaysEdible) food = food.alwaysEdible();
        if (seconds <= FAST_FOOD_SECONDS) food = food.fast();
        return properties.food(food.build());
        *///?} else {
        /*net.minecraft.world.food.FoodProperties.Builder food = new net.minecraft.world.food.FoodProperties
            .Builder().nutrition(nutrition).saturationMod(saturation);
        if (alwaysEdible) food = food.alwaysEat();
        if (seconds <= FAST_FOOD_SECONDS) food = food.fast();
        return properties.food(food.build());
        *///?}
    }

    //? if <1.21.2 {
    /*private static final float FAST_FOOD_SECONDS = 0.8f;
    *///?}

    /**
     * Whether an entity can wear something in a slot. Java lets every mob use its hands and the
     * four humanoid armour slots. The body and the saddle slot it decides by the item, so those
     * count for the entity types some item names as allowed to wear it there.
     */
    public static boolean wearsIn(net.minecraft.world.entity.LivingEntity living,
        net.minecraft.world.entity.EquipmentSlot slot) {
        //? if >=26 {
        if (!living.canUseSlot(slot)) return false;
        if (slot.getType() == net.minecraft.world.entity.EquipmentSlot.Type.HAND
            || slot.getType() == net.minecraft.world.entity.EquipmentSlot.Type.HUMANOID_ARMOR) {
            return true;
        }

        net.minecraft.server.MinecraftServer server = living.level().getServer();
        java.util.Set<net.minecraft.world.entity.EquipmentSlot> allowed = server == null
            ? slotsItemsAllow(living.getType())
            : at.ioexception.mcaddon.server.ServerSession.of(server).wearableSlots.of(living.getType());
        return allowed.contains(slot);
        //?} else {
        /*return true;
        *///?}
    }

    /**
     * The slots some registered item may be worn in by an entity type: those an item's
     * `Equippable` names beside an allow list holding the type. An item with no allow list says
     * nothing about a type. This reads every item, so a server asks through its `WearableSlots`.
     */
    public static java.util.Set<net.minecraft.world.entity.EquipmentSlot> slotsItemsAllow(
        net.minecraft.world.entity.EntityType<?> type) {
        //? if >=26 {
        net.minecraft.core.Holder<net.minecraft.world.entity.EntityType<?>> holder = type.builtInRegistryHolder();
        return BuiltInRegistries.ITEM.stream()
            .map(item -> item.components().get(net.minecraft.core.component.DataComponents.EQUIPPABLE))
            .filter(worn -> worn != null && worn.allowedEntities().isPresent() && worn.canBeEquippedBy(holder))
            .map(net.minecraft.world.item.equipment.Equippable::slot)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        //?} else {
        /*return java.util.Set.of(net.minecraft.world.entity.EquipmentSlot.values());
        *///?}
    }

    /**
     * An item a pack said can be worn, in the slot it named.
     *
     * What carries that differs by version. From 1.21.2 any item can say it is equippable through a
     * data component. Before that only an armour item could be worn, and an armour item needs a
     * material, so the item is built as one with a material that adds no protection and no armour
     * layer of its own: a pack's hat is a costume, and its attachable is what draws it.
     *
     * How many of it fit in a slot is whatever the properties already say, because an item carrying
     * durability is one to a slot already and saying so twice is what the older versions refuse.
     */
    public static Item buildWearable(Item.Properties properties, Identifier id,
        net.minecraft.world.entity.EquipmentSlot slot) {
        //? if >=1.21.2 {
        return buildItem(properties.component(net.minecraft.core.component.DataComponents.EQUIPPABLE,
            net.minecraft.world.item.equipment.Equippable.builder(slot).build()), id);
        //?} else {
        /*net.minecraft.world.item.ArmorItem.Type type = armourType(slot);
        if (type == null) return buildItem(properties, id);

        return new net.minecraft.world.item.ArmorItem(costume(), type, properties);
        *///?}
    }

    //? if <1.21.2 {
    /*// The armour slot a Bedrock wearable names, or null for a slot Java has no armour item for.
    private static net.minecraft.world.item.ArmorItem.Type armourType(
        net.minecraft.world.entity.EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> net.minecraft.world.item.ArmorItem.Type.HELMET;
            case CHEST -> net.minecraft.world.item.ArmorItem.Type.CHESTPLATE;
            case LEGS -> net.minecraft.world.item.ArmorItem.Type.LEGGINGS;
            case FEET -> net.minecraft.world.item.ArmorItem.Type.BOOTS;
            default -> null;
        };
    }
    *///?}

    //? if >=1.21 && <1.21.2 {
    /*// A material that protects nothing and draws nothing, which is what a costume is.
    private static net.minecraft.core.Holder<net.minecraft.world.item.ArmorMaterial> costume() {
        return net.minecraft.core.Holder.direct(new net.minecraft.world.item.ArmorMaterial(
            java.util.Map.of(), 0, net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER,
            () -> net.minecraft.world.item.crafting.Ingredient.EMPTY, java.util.List.of(), 0f, 0f));
    }
    *///?}

    //? if <1.21 {
    /*// A material that protects nothing and draws nothing, which is what a costume is.
    private static net.minecraft.world.item.ArmorMaterial costume() {
        return new net.minecraft.world.item.ArmorMaterial() {
            @Override
            public int getDurabilityForType(net.minecraft.world.item.ArmorItem.Type type) {
                return 0;
            }

            @Override
            public int getDefenseForType(net.minecraft.world.item.ArmorItem.Type type) {
                return 0;
            }

            @Override
            public int getEnchantmentValue() {
                return 0;
            }

            @Override
            public net.minecraft.sounds.SoundEvent getEquipSound() {
                return net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_LEATHER;
            }

            @Override
            public net.minecraft.world.item.crafting.Ingredient getRepairIngredient() {
                return net.minecraft.world.item.crafting.Ingredient.EMPTY;
            }

            @Override
            public String getName() {
                return "mcaddon_costume";
            }

            @Override
            public float getToughness() {
                return 0f;
            }

            @Override
            public float getKnockbackResistance() {
                return 0f;
            }
        };
    }
    *///?}

    /** A block carries its own registry id from 1.21.2, the same way an item does. */
    public static Block buildBlock(BlockBehaviour.Properties properties, Identifier id) {
        //? if >=1.21.2 {
        return new Block(properties.setId(ResourceKey.create(net.minecraft.core.registries.Registries.BLOCK, id)));
        //?} else {
        /*return new Block(properties);
        *///?}
    }

    /** The same as {@link #buildBlock}, for a block class that declares its own states. */
    public static at.ioexception.mcaddon.block.AddonBlock buildStatefulBlock(
        BlockBehaviour.Properties properties, Identifier id,
        java.util.List<net.minecraft.world.level.block.state.properties.Property<?>> states) {
        return at.ioexception.mcaddon.block.AddonBlock.build(named(properties, id), states,
            at.ioexception.mcaddon.block.AddonBlock::new);
    }

    /** Properties carrying the registry id a block built from them is registered under. */
    public static BlockBehaviour.Properties named(BlockBehaviour.Properties properties, Identifier id) {
        //? if >=1.21.2 {
        return properties.setId(ResourceKey.create(net.minecraft.core.registries.Registries.BLOCK, id));
        //?} else {
        /*return properties;
        *///?}
    }

    /** Java's coloured dust, whose colour is a packed integer from 1.21.2 and a vector before. */
    public static net.minecraft.core.particles.DustParticleOptions dust(int rgb, float scale) {
        //? if >=1.21.2 {
        return new net.minecraft.core.particles.DustParticleOptions(rgb, scale);
        //?} else {
        /*return new net.minecraft.core.particles.DustParticleOptions(new org.joml.Vector3f(
            (rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f), scale);
        *///?}
    }

    /**
     * Properties for the item a block places as itself, named by the block's own translation key. From
     * 1.21.2 an item takes `item.<id>` unless asked otherwise, and before that a block item asks its
     * block.
     */
    public static Item.Properties blockItemProperties() {
        //? if >=1.21.2 {
        return new Item.Properties().useBlockDescriptionPrefix();
        //?} else {
        /*return new Item.Properties();
        *///?}
    }

    /**
     * The model a spawn egg painted in two colours is drawn from. 1.21.5 gave each of the game's eggs
     * a picture of its own and dropped the grey template it painted, so from then this mod ships one.
     */
    public static String spawnEggTemplate() {
        //? if >=1.21.5 {
        return "mcaddon:item/template_spawn_egg";
        //?} else {
        /*return "minecraft:item/template_spawn_egg";
        *///?}
    }

    public static Item buildBlockItem(Block block, Item.Properties properties, Identifier id) {
        //? if >=1.21.2 {
        return new net.minecraft.world.item.BlockItem(block,
            properties.setId(ResourceKey.create(net.minecraft.core.registries.Registries.ITEM, id)));
        //?} else {
        /*return new net.minecraft.world.item.BlockItem(block, properties);
        *///?}
    }

    /**
     * Whether a jukebox reads what it plays out of a registry a data pack writes into.
     *
     * 1.21 moved a record's sound, length and comparator reading out of the item class and into a
     * `jukebox_song` entry, which the converter writes as a file. Before that a record carries all
     * three itself and there is no such registry to write to.
     */
    public static boolean jukeboxSongsAreARegistry() {
        //? if >=1.21 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    /**
     * Names the song a record plays, which from 1.21 is all the item itself says about it.
     *
     * The song is named rather than held, so the entry it names is looked up when a jukebox needs
     * it and not while items are being registered, which is before any data pack has been read.
     *
     * From 26 the song is looked up as each data load builds the item's components, and a world
     * opened without the add-on's data pack has no such song, so the record then plays nothing.
     */
    public static Item.Properties jukeboxPlayable(Item.Properties properties, Identifier song) {
        //? if >=1.21 {
        ResourceKey<net.minecraft.world.item.JukeboxSong> key =
            ResourceKey.create(net.minecraft.core.registries.Registries.JUKEBOX_SONG, song);
        //?}
        //? if >=26 {
        return properties.delayedComponent(net.minecraft.core.component.DataComponents.JUKEBOX_PLAYABLE,
            registries -> registries.lookupOrThrow(net.minecraft.core.registries.Registries.JUKEBOX_SONG)
                .get(key).map(net.minecraft.world.item.JukeboxPlayable::new).orElse(null));
        //?} elif >=1.21 {
        /*return properties.jukeboxPlayable(key);
        *///?} else {
        /*return properties;
        *///?}
    }

    /**
     * The class a record is before 1.21, or null on the versions where a plain item is one.
     *
     * A 1.20.1 jukebox tells its client which record is playing by the item's numeric id, and the
     * client asks the `RecordItem` at that id for the sound to play, so a record that is not one of
     * those plays nothing however it is described.
     */
    public static Item buildRecord(Item.Properties properties, Identifier sound,
        int comparatorOutput, int lengthInSeconds) {
        //? if >=1.21 {
        return null;
        //?} else {
        /*net.minecraft.sounds.SoundEvent event = BuiltInRegistries.SOUND_EVENT.get(sound);
        if (event == null) return null;
        // The constructor is protected, and a record is meant to be one of the game's own.
        return new net.minecraft.world.item.RecordItem(comparatorOutput, event, properties, lengthInSeconds) {
        };
        *///?}
    }

    /** An item has carried its own registry id since 1.21.2, so it must be set before registering. */
    public static Item buildItem(Item.Properties properties, Identifier id) {
        //? if >=1.21.2 {
        return new Item(properties.setId(ResourceKey.create(net.minecraft.core.registries.Registries.ITEM, id)));
        //?} else {
        /*return new Item(properties);
        *///?}
    }

    /**
     * A bag that holds other items, which is what Bedrock's `minecraft:storage_item` describes.
     *
     * Java keeps the picking up and putting back in `BundleItem` rather than in a component, and
     * from 1.20.5 the contents are a component the item has to carry from the start.
     */
    public static Item buildStorage(Item.Properties properties, Identifier id) {
        Item.Properties bag = properties.stacksTo(1);
        //? if >=1.21.2 {
        return new net.minecraft.world.item.BundleItem(bag
            .setId(ResourceKey.create(net.minecraft.core.registries.Registries.ITEM, id))
            .component(net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS,
                net.minecraft.world.item.component.BundleContents.EMPTY));
        //?} else if >=1.21 {
        /*return new net.minecraft.world.item.BundleItem(bag.component(
            net.minecraft.core.component.DataComponents.BUNDLE_CONTENTS,
            net.minecraft.world.item.component.BundleContents.EMPTY));
        *///?} else {
        /*return new net.minecraft.world.item.BundleItem(bag);
        *///?}
    }

    /**
     * A spawn egg for an entity type.
     *
     * From 1.21.2 the entity moved into a data component, but the behaviour still lives in
     * `SpawnEggItem`: a plain item carrying the component registers, shows an icon, and spawns
     * nothing.
     */
    public static Item spawnEgg(EntityType<?> type, Identifier id, int baseColour, int overlayColour) {
        //? if >=1.21.2 {
        // From 1.21.4 the two colours are tints in the item's own model definition, which the
        // conversion writes, so the item itself carries only the entity it spawns.
        return new net.minecraft.world.item.SpawnEggItem(new Item.Properties()
            //? if >=26.4 {
            /*.spawns(type)
            *///?} else {
            .spawnEgg(type)
            //?}
            .setId(ResourceKey.create(net.minecraft.core.registries.Registries.ITEM, id)));
        //?} else {
        /*return new net.minecraft.world.item.SpawnEggItem(castType(type), baseColour, overlayColour,
            new Item.Properties());
        *///?}
    }

    //? if <1.21.2 {
    /*@SuppressWarnings("unchecked")
    private static net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob>
        castType(EntityType<?> type) {
        return (net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.Mob>) type;
    }
    *///?}

    /**
     * Gives an item registered after startup what the game gives every item as it starts.
     *
     * Before 26 the item renderer maps every item to its inventory model once, when it is built,
     * and a reload only rebuilds what that map points at; and a spawn egg is coloured by a provider
     * registered once, for the eggs there were. From 26 an item's model is looked up by its id and
     * its colours are tints in that model, so nothing is missing.
     */
    public static void prepareLateItem(Item item) {
        //? if >=1.21 && <26 {
        /*net.minecraft.client.Minecraft.getInstance().getItemRenderer().getItemModelShaper().register(item,
            net.minecraft.client.resources.model.ModelResourceLocation.inventory(BuiltInRegistries.ITEM.getKey(item)));
        *///?} else if <1.21 {
        /*net.minecraft.client.Minecraft.getInstance().getItemRenderer().getItemModelShaper().register(item,
            new net.minecraft.client.resources.model.ModelResourceLocation(BuiltInRegistries.ITEM.getKey(item),
                "inventory"));
        *///?}
        //? if <1.21.2 {
        /*if (item instanceof net.minecraft.world.item.SpawnEggItem egg) {
            net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.ITEM.register(
                (stack, layer) -> egg.getColor(layer), egg);
        }
        *///?}
    }

    /** The resource pack format this version reads, taken from the game rather than a table. */
    public static int resourcePackFormat() {
        //? if >=26 {
        return net.minecraft.SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES).major();
        //?} else {
        /*return net.minecraft.SharedConstants.getCurrentVersion().getPackVersion(PackType.CLIENT_RESOURCES);
        *///?}
    }
}
