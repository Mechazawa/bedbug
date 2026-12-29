package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.platform.PlatformLoot;
import at.ioexception.mcaddon.platform.PlatformWorldgen;

/** A data pack folder the conversion writes into, spelt the way the running version reads it. */
public enum DataFolder {
    RECIPE("recipe", true),
    ADVANCEMENT("advancement", true),
    LOOT_TABLE("loot_table", true),
    FUNCTION("function", true),
    ITEM_TAG("tags/item", true),
    BLOCK_TAG("tags/block", true),
    FUNCTION_TAG("tags/function", true),
    BIOME_TAG("tags/worldgen/biome", false),
    BIOME("worldgen/biome", false),
    FEATURE("worldgen/configured_feature", false),
    PLACED_FEATURE("worldgen/placed_feature", false),
    DIMENSION("dimension", false),
    DIMENSION_TYPE("dimension_type", false),
    JUKEBOX_SONG("jukebox_song", false),
    CONTEXT_INT_PROVIDER("context_int_provider", false);

    private final String singular;
    /** Whether the folder carried a plural name before 1.21, which dropped the plural from these. */
    private final boolean pluralBefore121;

    DataFolder(String singular, boolean pluralBefore121) {
        this.singular = singular;
        this.pluralBefore121 = pluralBefore121;
    }

    public String folder() {
        if (this == FEATURE) return PlatformWorldgen.featureDirectory();
        return pluralBefore121 && !PlatformLoot.singularDataDirectories() ? singular + "s" : singular;
    }
}
