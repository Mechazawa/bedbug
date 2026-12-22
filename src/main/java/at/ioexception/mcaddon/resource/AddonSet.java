package at.ioexception.mcaddon.resource;

import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.convert.FunctionNames;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.util.LangText;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A set of add-ons after conversion: the packs as read, what they were converted into, and the
 * functions they ship, which a function line in any of them may call.
 *
 * The add-ons a player installed are one set; the add-ons a server plays with are another.
 */
public record AddonSet(PackSet packs, List<ConvertedPack> converted, FunctionNames functions) {
    public static final AddonSet EMPTY = new AddonSet(new PackSet(List.of(), List.of()), List.of(),
        FunctionNames.NONE);

    /** The files a pack asks about an entity in: its scripts, its entities and what draws them. */
    private static final Map<String, String> READERS = Map.of("scripts", ".js", "entities", ".json",
        "entity", ".json", "render_controllers", ".json", "animations", ".json", "animation_controllers", ".json");

    /** Whether a script, an entity file, a render controller or an animation of this set names `word`. */
    public boolean names(String word) {
        return packs.packs().stream()
            .flatMap(pack -> READERS.entrySet().stream().flatMap(reader -> pack.list(reader.getKey(),
                reader.getValue()).stream()))
            .anyMatch(file -> {
                try {
                    return Files.readString(file).contains(word);
                } catch (IOException | UncheckedIOException unreadable) {
                    return false;
                }
            });
    }

    /**
     * The image an add-on of this set ships under a Bedrock texture path, with or without its
     * extension, the first add-on's where several do, or null where none does.
     */
    public Identifier texture(String bedrockPath) {
        String path = bedrockPath.replaceFirst("\\.(png|tga)$", "");
        return converted.stream()
            .map(one -> one.texturePaths().get(path))
            .filter(Objects::nonNull)
            .findFirst()
            .map(mapped -> Platform.id(mapped.substring(0, mapped.indexOf(':')),
                "textures/" + mapped.substring(mapped.indexOf(':') + 1) + ".png"))
            .orElse(null);
    }

    /** The namespace the add-on this pack came out of was converted to, or null for a pack of none. */
    public String namespaceOf(BedrockPack pack) {
        return converted.stream()
            .filter(one -> one.pack().origin().equals(pack.origin()))
            .map(ConvertedPack::namespace)
            .findFirst()
            .orElse(null);
    }

    /**
     * The add-ons of this set whose converted pack passes, in the same order and with the same
     * functions. Nothing is converted again, and the packs of an add-on that is left out go with it.
     */
    public AddonSet only(Predicate<ConvertedPack> keep) {
        List<ConvertedPack> kept = converted.stream().filter(keep).toList();
        Set<String> dropped = converted.stream()
            .filter(keep.negate())
            .flatMap(one -> Stream.concat(Stream.of(one.pack()), one.behaviours().stream()))
            .map(BedrockPack::origin)
            .collect(Collectors.toSet());
        List<BedrockPack> remaining = packs.packs().stream()
            .filter(pack -> !dropped.contains(pack.origin()))
            .toList();
        return new AddonSet(new PackSet(remaining, packs.problems()), kept, functions);
    }

    /**
     * This set with `added` after it. The functions are `added`'s, which were read against every
     * add-on of both.
     */
    public AddonSet plus(AddonSet added) {
        List<BedrockPack> every = Stream.concat(packs.packs().stream(), added.packs().packs().stream()).toList();
        List<LangText> problems = Stream.concat(packs.problems().stream(), added.packs().problems().stream()).toList();
        return new AddonSet(new PackSet(every, problems),
            Stream.concat(converted.stream(), added.converted().stream()).toList(), added.functions());
    }
}
