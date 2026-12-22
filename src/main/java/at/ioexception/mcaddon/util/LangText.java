package at.ioexception.mcaddon.util;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.JsonAdapter;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A sentence of this mod's `en_us.json` with what fills it in, kept as data until somebody reads it.
 *
 * A player reads it in their own language through {@link #component()}. A log, the console and a
 * connection without this mod read the English, which comes from the same file, so a client that lacks
 * the key shows it too.
 *
 * @param args what fills the pattern, each a string or another of these
 */
@JsonAdapter(LangText.FromJson.class)
public record LangText(String key, List<Object> args) {
    private static final Map<String, String> ENGLISH = english("/assets/mcaddon/lang/en_us.json");

    public static LangText of(String key, Object... args) {
        return new LangText(key, Arrays.stream(args)
            .map(arg -> arg instanceof LangText ? arg : (Object) String.valueOf(arg))
            .toList());
    }

    public String english() {
        return pattern().formatted(args.stream()
            .map(arg -> arg instanceof LangText nested ? nested.english() : arg)
            .toArray());
    }

    public MutableComponent component() {
        return component(Set.of());
    }

    /** As {@link #component()}, with every argument found in `bold` drawn bold. */
    public MutableComponent component(Set<String> bold) {
        return Component.translatableWithFallback(key, pattern(), args.stream()
            .map(arg -> {
                if (arg instanceof LangText nested) return nested.component(bold);
                return bold.contains(arg) ? Component.literal((String) arg).withStyle(ChatFormatting.BOLD) : arg;
            })
            .toArray());
    }

    /** As this, with `from` replaced by `to` wherever it is a whole argument. */
    public LangText replacing(String from, String to) {
        return new LangText(key, args.stream().map(arg -> from.equals(arg) ? (Object) to : arg).toList());
    }

    /** Reads an argument that is an object back as a nested text, which Gson would leave as a map. */
    static final class FromJson implements JsonDeserializer<LangText> {
        @Override
        public LangText deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
            JsonObject text = json.getAsJsonObject();
            return new LangText(text.get("key").getAsString(), text.getAsJsonArray("args").asList().stream()
                .map(arg -> arg.isJsonObject() ? context.deserialize(arg, LangText.class) : (Object) arg.getAsString())
                .toList());
        }
    }

    private String pattern() {
        return ENGLISH.getOrDefault(key, key);
    }

    private static Map<String, String> english(String resource) {
        try (InputStream stream = LangText.class.getResourceAsStream(resource);
             Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            Map<String, String> patterns = new HashMap<>();
            JsonParser.parseReader(reader).getAsJsonObject().entrySet()
                .forEach(entry -> patterns.put(entry.getKey(), entry.getValue().getAsString()));
            return Map.copyOf(patterns);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
