package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.pack.SemVer;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.world.level.FoliageColor;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The tint a block's material instance multiplies its texture by, from `tint_method`.
 *
 * `alpha_masked_tint` lays the tint only where the texture's alpha says, as a grass block's sides
 * are tinted (FINDINGS-RE 95.4): `mix(t, t x tint, t.a)`, drawn opaque. Mojang's block documentation
 * and the engine both ask three things of it, a format version of 1.21.120 or later, a tint method
 * other than `none` and the render method `opaque`, and without them the field does nothing.
 */
public record MaterialTint(Method method, boolean alphaMasked) {
    private static final SemVer MASKS_FROM = new SemVer(1, 21, 120);

    /** Bedrock's tint methods, in the order of the tint index each is drawn with in Java. */
    public enum Method {
        NONE, DEFAULT_FOLIAGE, BIRCH_FOLIAGE, EVERGREEN_FOLIAGE, DRY_FOLIAGE, GRASS, WATER;

        /** Java's colour for the method where no biome is at hand, as an item is drawn. */
        public int defaultColour() {
            return switch (this) {
                case NONE -> -1;
                case DEFAULT_FOLIAGE -> FoliageColor.FOLIAGE_DEFAULT;
                case BIRCH_FOLIAGE -> FoliageColor.FOLIAGE_BIRCH;
                case EVERGREEN_FOLIAGE -> FoliageColor.FOLIAGE_EVERGREEN;
                // Java's DryFoliageColor.FOLIAGE_DRY_DEFAULT, which 1.20.1 and 1.21.1 lack.
                case DRY_FOLIAGE -> 0xFF5C3C32;
                // GrassColor at a temperature of 0.5 and a downfall of 1, the grass block item's.
                case GRASS -> 0xFF91BD59;
                // The water colour of a biome stating none.
                case WATER -> 0xFF3F76E4;
            };
        }

        /** The method of that Bedrock name, or null for a name Mojang does not list. */
        public static Method tryFrom(String name) {
            for (Method method : values()) {
                if (method.name().toLowerCase(Locale.ROOT).equals(name)) return method;
            }
            return null;
        }
    }

    /** The tint a material instance states, or null where it states none. */
    public static MaterialTint tryFrom(JsonObject instance, SemVer formatVersion) {
        String named = Json.text(instance, "tint_method", "none");
        Method method = Method.tryFrom(named);
        if (method == null) GapReport.current().unsupported("material instance tint_method " + named);
        if (method == null || method == Method.NONE) return null;

        boolean masked = Json.bool(instance, "alpha_masked_tint", false)
            && formatVersion != null && formatVersion.compareTo(MASKS_FROM) >= 0
            && "opaque".equals(Json.text(instance, "render_method", "opaque"));
        return new MaterialTint(method, masked);
    }

    /** The tint of each face or instance name a `minecraft:material_instances` body tints. */
    public static Map<String, MaterialTint> of(JsonElement instances, SemVer formatVersion) {
        Map<String, MaterialTint> tints = new LinkedHashMap<>();
        if (instances == null || !instances.isJsonObject()) return tints;

        for (Map.Entry<String, JsonElement> entry : instances.getAsJsonObject().entrySet()) {
            if (!entry.getValue().isJsonObject()) continue;
            MaterialTint tint = tryFrom(entry.getValue().getAsJsonObject(), formatVersion);
            if (tint != null) tints.put(entry.getKey(), tint);
        }
        return tints;
    }
}
