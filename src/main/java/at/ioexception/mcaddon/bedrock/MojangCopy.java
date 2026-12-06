package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.registry.AddonEntities;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * A kind of entry a pack may copy unchanged out of one of Mojang's own files.
 *
 * Packs ship whole copies of Mojang's `sounds.json`, attachables, fogs and the player definition to
 * change one entry of them. Bedrock reads such a copy as Mojang's own entry and changes nothing, so
 * an entry naming one of the game's own mobs, items, biomes or the player is applied only where it
 * differs from every version of Mojang's that `tools/mojang/fingerprints.py` hashed into
 * `mcaddon/mojang_copies.tsv`. A changed entry applies whole.
 */
public enum MojangCopy {
    /** An entity's entry in a resource pack's `sounds.json`, by the name it is keyed under. */
    ENTITY_SOUNDS("entity_sounds", "sounds.json entry for "),
    /** An attachable file's `minecraft:attachable` body, by its identifier. */
    ATTACHABLE("attachable", "attachable "),
    /** One field of one of the player's own components, as `<component> <field>`. */
    PLAYER("player", "player.json "),
    /** A fog file's `minecraft:fog_settings` body, by its identifier. */
    FOG("fog", "fog "),
    /** The fog a client biome names, by the biome's identifier without `minecraft:`. */
    BIOME_FOG("biome_fog", "fog of biome "),
    /** A lighting file's `minecraft:lighting_settings` body, by its identifier. */
    LIGHTING("lighting", "lighting "),
    /** An atmospherics file's `minecraft:atmosphere_settings` body, by its identifier. */
    ATMOSPHERICS("atmospherics", "atmospherics ");

    private static final String TABLE = "/mcaddon/mojang_copies.tsv";

    private static final Map<String, Set<String>> FINGERPRINTS = read();

    private final String kind;
    private final String described;

    MojangCopy(String kind, String described) {
        this.kind = kind;
        this.described = described;
    }

    /** Whether this value, under this id, is what one of Mojang's own files says. */
    public boolean matches(String id, JsonElement value) {
        Set<String> known = FINGERPRINTS.get(kind + "\t" + id);
        return known != null && value != null && known.contains(fingerprint(value));
    }

    /**
     * Whether this value is Mojang's own, which the game is left to answer as it would without
     * the pack; one that is is named among the answers of the add-on report.
     */
    public boolean leftToJava(String id, JsonElement value) {
        if (!matches(id, value)) return false;
        AddonEntities.mojangCopy(described + id);
        return true;
    }

    /** {@link #leftToJava(String, JsonElement)} for a value written as a single string. */
    public boolean leftToJava(String id, String value) {
        return value != null && leftToJava(id, new JsonPrimitive(value));
    }

    /**
     * Counts this value as Mojang's own until the returned handle is closed, which is how a test
     * makes an entry written in this repository stand for one of Mojang's.
     */
    public Mark markForTest(String id, JsonElement value) {
        String key = kind + "\t" + id;
        String added = fingerprint(value);
        Set<String> known = FINGERPRINTS.computeIfAbsent(key, ignored -> ConcurrentHashMap.newKeySet());
        boolean fresh = known.add(added);
        return () -> {
            if (fresh) known.remove(added);
        };
    }

    /** A value counted as Mojang's own until it is closed. */
    public interface Mark extends AutoCloseable {
        @Override
        void close();
    }

    /** The first sixteen hex digits of the SHA-256 of the value's canonical form. */
    public static String fingerprint(JsonElement value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(canonical(value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    /**
     * The value as one string, keys sorted and every number in its shortest plain decimal form, so
     * `1.0` and `1` and a reordered object are one value. `fingerprints.py` writes the same form.
     */
    static String canonical(JsonElement value) {
        if (value == null || value.isJsonNull()) return "null";
        if (value.isJsonObject()) {
            JsonObject object = value.getAsJsonObject();
            return new TreeSet<>(object.keySet()).stream()
                .map(key -> quoted(key) + ":" + canonical(object.get(key)))
                .collect(Collectors.joining(",", "{", "}"));
        }
        if (value.isJsonArray()) {
            StringBuilder items = new StringBuilder("[");
            value.getAsJsonArray().forEach(item -> items.append(items.length() > 1 ? "," : "").append(canonical(item)));
            return items.append(']').toString();
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) return primitive.getAsBoolean() ? "true" : "false";
        if (primitive.isNumber()) {
            BigDecimal number = primitive.getAsBigDecimal();
            return number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
        }
        return quoted(primitive.getAsString());
    }

    private static String quoted(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static Map<String, Set<String>> read() {
        Map<String, Set<String>> table = new ConcurrentHashMap<>();
        try (InputStream stream = MojangCopy.class.getResourceAsStream(TABLE)) {
            if (stream == null) throw new IOException("missing " + TABLE);
            new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).lines()
                .map(line -> line.split("\t"))
                .filter(fields -> fields.length == 3)
                .forEach(fields -> {
                    Set<String> hashes = ConcurrentHashMap.newKeySet();
                    hashes.addAll(List.of(fields[2].split(",")));
                    table.put(fields[0] + "\t" + fields[1], hashes);
                });
        } catch (IOException | RuntimeException unreadable) {
            McAddon.LOGGER.error("Could not read Mojang's fingerprints: {}", unreadable.toString());
        }
        return table;
    }
}
