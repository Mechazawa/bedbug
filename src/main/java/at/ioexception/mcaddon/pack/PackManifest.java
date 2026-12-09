package at.ioexception.mcaddon.pack;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A pack's `manifest.json`.
 *
 * `name` and `description` are usually the translation keys `pack.name` and `pack.description`
 * rather than literals, resolved later from the pack's own `texts/*.lang`.
 */
public record PackManifest(
    int formatVersion,
    UUID uuid,
    SemVer version,
    String name,
    String description,
    SemVer minEngineVersion,
    List<Module> modules,
    List<PackDependency> packDependencies,
    List<ModuleDependency> moduleDependencies,
    Set<String> capabilities,
    List<Subpack> subpacks,
    List<Setting> settings,
    Metadata metadata,
    List<String> unread
) {
    /** The newest Bedrock release whose published schemas and files this mod follows. */
    public static final SemVer KNOWN_ENGINE = new SemVer(1, 26, 70);

    /**
     * Whether the pack is made for a Bedrock release newer than {@link #KNOWN_ENGINE}, whose additions
     * this mod may lack. A hotfix of a known release, such as 1.26.51, is not newer.
     */
    public boolean newerThanKnown() {
        return minEngineVersion != null && new SemVer(minEngineVersion.major(), minEngineVersion.minor(),
            minEngineVersion.patch() / 10 * 10).compareTo(KNOWN_ENGINE) > 0;
    }

    public enum ModuleType {
        RESOURCES, DATA, SCRIPT, CLIENT_DATA, INTERFACE, WORLD_TEMPLATE, SKIN_PACK, UNKNOWN;

        static ModuleType of(String name) {
            for (ModuleType type : values()) {
                if (type.name().toLowerCase(Locale.ROOT).equals(name)) return type;
            }
            return UNKNOWN;
        }
    }

    /**
     * `entry` and `language` are set only on a script module. `version` and `description` are what the
     * add-on list shows under the pack; either is null where the manifest states none. `uuid` is what a
     * script debugger names the module it attaches to and the folder under `config/` holding its own
     * variables, secrets and permissions, and is null where the manifest states none.
     */
    public record Module(ModuleType type, UUID uuid, String entry, String language, SemVer version,
        String description) {
    }

    /** One pack requiring another, by the required pack's header uuid. */
    public record PackDependency(UUID uuid, SemVer version) {
    }

    /**
     * One pack requiring a script API, such as `@minecraft/server` 2.6.0.
     *
     * An optional one is a script API the pack runs without, so a game that lacks it is no problem.
     * A beta one names a version carrying Bedrock's `beta` label, which `permissions.json` under
     * `config/` decides whether the pack may import.
     */
    public record ModuleDependency(String moduleName, SemVer version, boolean optional, boolean beta) {
    }

    /** Who wrote the pack, under what licence, and where it lives. */
    public record Metadata(List<String> authors, String license, String url) {
        static final Metadata NONE = new Metadata(List.of(), null, null);

        public boolean isEmpty() {
            return authors.isEmpty() && license == null && url == null;
        }
    }

    /**
     * One of the several forms of itself a pack ships, under `subpacks/<folder_name>/`.
     *
     * Files in that folder stand in for the pack's own files of the same path, which is how one
     * resource pack offers a player several texture resolutions.
     */
    public record Subpack(String folderName, String name, int memoryTier, int performanceTier) {
        /**
         * The lowest `memory_tier` in each of Mojang's five performance tiers.
         *
         * A `memory_tier` counts 250 MB of device memory, and Mojang's own table groups those
         * numbers into the five platform tiers: 11 and below is tier 1, 12 to 16 is tier 2, 18 to
         * 20 is tier 3, 24 to 28 is tier 4, and 32 and above is tier 5. The numbers between two
         * bands belong to the lower of the two.
         */
        private static final int[] BANDS = {0, 12, 18, 24, 32};

        /**
         * The tier this subpack asks for, on the one to five scale, whichever spelling it was
         * written in.
         *
         * `memory_performance_tier` is the manifest format version 3 spelling and is the one the
         * engine reads there. `memory_tier` is the older spelling and counts device memory rather
         * than a platform, so it is read through Mojang's bands. A pack stating only the newer
         * spelling in an older manifest is taken at its word, because a subpack with no tier can
         * never be chosen and losing a pack's best form to a version number helps nobody.
         */
        public int tier(int formatVersion) {
            if (performanceTier > 0 && (formatVersion >= 3 || memoryTier == 0)) return performanceTier;
            if (memoryTier <= 0) return performanceTier;

            int band = 0;
            while (band + 1 < BANDS.length && memoryTier >= BANDS[band + 1]) band++;
            return band + 1;
        }
    }

    /**
     * One entry of a pack's settings screen: a label, or a slider, toggle or dropdown at its value.
     *
     * A control starts at `default`, brought inside what the control could have been set to: a
     * slider's value lies within `min` and `max` and on a multiple of `step` from `min`, and a
     * dropdown's value is one of its options, the first when the pack names another. A value a
     * player sets later is brought inside the same way, through {@link #with}. A label has no name
     * and no value, and is kept only for the screen. `text` may be a translation key.
     *
     * Each answer checks the kind it is being asked for, because the three Molang queries are three
     * names for one index: a slider read as a toggle answers no, and a toggle read as a slider
     * answers zero rather than being parsed as a number it never was.
     */
    public record Setting(String type, String name, String text, JsonElement value, double min, double max,
        double step, List<Option> options) {

        /** One choice of a dropdown: the name a query compares against and the text it is shown as. */
        public record Option(String name, String text) {
        }

        static Setting tryFrom(JsonObject setting) {
            String type = Json.text(setting, "type", "");
            String name = Json.text(setting, "name", null);
            if (name == null && !"label".equals(type)) return null;

            List<Option> options = Json.list(setting, "options").stream()
                .filter(JsonElement::isJsonObject)
                .map(JsonElement::getAsJsonObject)
                .map(option -> new Option(Json.text(option, "name", null), Json.text(option, "text", "")))
                .filter(option -> option.name() != null)
                .toList();
            JsonElement shipped = setting.get("default");
            return new Setting(type, name, Json.text(setting, "text", ""), shipped,
                Json.number(setting, "min", Double.NEGATIVE_INFINITY),
                Json.number(setting, "max", Double.POSITIVE_INFINITY),
                Json.number(setting, "step", 0), options).with(shipped);
        }

        /**
         * This setting at `candidate`, brought inside what its control can be set to. A candidate of
         * a kind the control cannot hold leaves the setting where it was.
         */
        public Setting with(JsonElement candidate) {
            if (candidate == null || !candidate.isJsonPrimitive()) return this;

            JsonPrimitive offered = candidate.getAsJsonPrimitive();
            JsonElement accepted = switch (type) {
                case "toggle" -> offered.isBoolean() ? offered : null;
                case "slider" -> offered.isNumber() ? new JsonPrimitive(onSlider(offered.getAsDouble())) : null;
                case "dropdown" -> options.isEmpty() || options.stream().anyMatch(option ->
                    option.name().equals(offered.getAsString())) ? offered : new JsonPrimitive(options.get(0).name());
                default -> offered;
            };
            return accepted == null ? this : new Setting(type, name, text, accepted, min, max, step, options);
        }

        private double onSlider(double offered) {
            double inside = Math.max(min, Math.min(max, offered));
            if (step <= 0 || !Double.isFinite(min)) return inside;

            double snapped = min + Math.round((inside - min) / step) * step;
            return snapped > max ? snapped - step : snapped;
        }

        public double number() {
            return "slider".equals(type) && value != null && value.isJsonPrimitive()
                ? value.getAsDouble() : 0.0;
        }

        public boolean enabled() {
            return "toggle".equals(type) && value != null && value.isJsonPrimitive()
                && value.getAsBoolean();
        }

        public boolean selected(String option) {
            return "dropdown".equals(type) && value != null && value.isJsonPrimitive()
                && value.getAsString().equals(option);
        }

        /** The value as one of the three kinds `World.getPackSettings` hands a script. */
        public Object plain() {
            if (value == null || !value.isJsonPrimitive()) return null;
            if (value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
            if (value.getAsJsonPrimitive().isNumber()) return value.getAsDouble();
            return value.getAsString();
        }
    }

    /**
     * The capabilities a pack may declare that this mod already answers.
     *
     * `pbr` and `raytraced` both ask for physically based rendering, which the texture set
     * conversion writes as labPBR sidecars for every pack that ships one. `script_eval` asks for
     * `eval` and the `Function` constructor, which the GraalJS host evaluates with no permission of
     * its own to grant. Every other capability is named to the author instead.
     */
    private static final Set<String> ANSWERED_CAPABILITIES = Set.of("pbr", "raytraced", "script_eval");

    /**
     * The top level fields Bedrock defines that nothing here acts on.
     *
     * `has_education_metadata` is in the schema with no description and in no Microsoft reference.
     * Its name ties it to Minecraft Education, which the Java game has no edition of.
     */
    private static final Set<String> MANIFEST_DROPPED = Set.of("has_education_metadata");

    /**
     * The header fields Bedrock defines that nothing here acts on.
     *
     * `base_game_version`, `allow_random_seed` and `lock_template_options` describe a world
     * template, which names a `world_template` module and is refused as neither a resource nor a
     * behaviour pack before any of this is reached. `pack_scope` says whether a resource pack may
     * be added to a world's pack list, to Global Resources or to both. An add-on here is switched
     * on or off as a whole in each world's list, and there is no global list of add-ons to refuse
     * or allow it in. `platform_locked` and `pack_optimization_version` are in the schema with no
     * description, and Microsoft's manifest reference leaves both out, so nothing is stated for a
     * reader to act on.
     */
    private static final Set<String> HEADER_DROPPED = Set.of(
        "allow_random_seed", "base_game_version", "lock_template_options", "pack_optimization_version",
        "pack_scope", "platform_locked");

    /**
     * `product_type` marks a pack as an add-on, and Microsoft's manifest reference says it should
     * not change how the pack works in game. `generated_with` names the tools that wrote the
     * manifest, which nothing here has to answer for.
     */
    private static final Set<String> METADATA_DROPPED = Set.of("generated_with", "product_type");

    /**
     * The subpack spelling Mojang's newest schema has dropped and its documentation still carries.
     *
     * `memory_tier` counts device memory in units of 250 MB and is what a pack written before
     * `memory_performance_tier` states. Mojang's own subpack example writes both, so a reader that
     * knew only the newer one would drop every subpack of every pack that has not been rewritten.
     */
    private static final Set<String> SUBPACK_LEGACY = Set.of("memory_tier");

    public static PackManifest tryFrom(JsonObject json) {
        JsonObject header = json.getAsJsonObject("header");
        if (header == null) return null;

        UUID uuid = uuid(header.get("uuid"));
        if (uuid == null) return null;

        List<Module> modules = new ArrayList<>();
        for (JsonElement element : Json.list(json, "modules")) {
            if (!element.isJsonObject()) continue;
            JsonObject module = element.getAsJsonObject();
            modules.add(new Module(
                ModuleType.of(Json.text(module, "type", "").toLowerCase(Locale.ROOT)),
                uuid(module.get("uuid")),
                Json.text(module, "entry", null),
                Json.text(module, "language", null),
                SemVer.tryFrom(module.get("version")),
                Json.text(module, "description", null)
            ));
        }

        List<PackDependency> packDependencies = new ArrayList<>();
        List<ModuleDependency> moduleDependencies = new ArrayList<>();
        for (JsonElement element : Json.list(json, "dependencies")) {
            if (!element.isJsonObject()) continue;
            JsonObject dependency = element.getAsJsonObject();
            SemVer version = SemVer.tryFrom(dependency.get("version"));
            String moduleName = Json.text(dependency, "module_name", null);
            if (moduleName != null) {
                moduleDependencies.add(new ModuleDependency(moduleName, version,
                    Json.bool(dependency, "optional", false),
                    Json.text(dependency, "version", "").contains("beta")));
                continue;
            }
            UUID required = uuid(dependency.get("uuid"));
            if (required != null) packDependencies.add(new PackDependency(required, version));
        }

        List<Subpack> subpacks = new ArrayList<>();
        for (JsonElement element : Json.list(json, "subpacks")) {
            if (!element.isJsonObject()) continue;
            JsonObject subpack = element.getAsJsonObject();
            subpacks.add(new Subpack(
                Json.text(subpack, "folder_name", null),
                Json.text(subpack, "name", null),
                (int) Json.number(subpack, "memory_tier", 0),
                (int) Json.number(subpack, "memory_performance_tier", 0)
            ));
        }

        List<Setting> settings = new ArrayList<>();
        for (JsonElement element : Json.list(json, "settings")) {
            if (!element.isJsonObject()) continue;
            Setting setting = Setting.tryFrom(element.getAsJsonObject());
            if (setting != null) settings.add(setting);
        }

        SemVer version = SemVer.tryFrom(header.get("version"));

        return new PackManifest(
            formatVersion(json.get("format_version")),
            uuid,
            version == null ? SemVer.ZERO : version,
            Json.text(header, "name", "pack.name"),
            Json.text(header, "description", ""),
            SemVer.tryFrom(header.get("min_engine_version")),
            List.copyOf(modules),
            List.copyOf(packDependencies),
            List.copyOf(moduleDependencies),
            Json.list(json, "capabilities").stream()
                .filter(JsonElement::isJsonPrimitive)
                .map(JsonElement::getAsString)
                .collect(Collectors.toUnmodifiableSet()),
            List.copyOf(subpacks),
            List.copyOf(settings),
            metadata(json.getAsJsonObject("metadata")),
            unread(json)
        );
    }

    public boolean has(ModuleType type) {
        return modules.stream().anyMatch(module -> module.type() == type);
    }

    /** The script module's entry file, or null when the pack ships no script. */
    public String scriptEntry() {
        Module script = scriptModule();
        return script == null ? null : script.entry();
    }

    /** The module naming the pack's script entry, or null when the pack ships no script. */
    public Module scriptModule() {
        return modules.stream()
            .filter(module -> module.type() == ModuleType.SCRIPT && module.entry() != null)
            .findFirst()
            .orElse(null);
    }

    /**
     * The one of its forms this pack is loaded as, or null when it ships only itself.
     *
     * Bedrock picks the highest tier the player's device reaches. A Java client has no memory tier
     * to compare against, and Mojang's own table names a PC at tier 5 and at no other tier, so the
     * highest tier the pack declares is the one a Java player gets. Two subpacks at one tier go to
     * the last of them, which is the rule Bedrock states for that tie.
     */
    public Subpack subpack() {
        return subpacks.stream()
            .reduce((held, offered) -> offered.tier(formatVersion) >= held.tier(formatVersion) ? offered : held)
            .orElse(null);
    }

    /** Names every field and capability this manifest states that nothing here acts on. */
    public void report() {
        unread.forEach(field -> GapReport.current().unsupported("manifest " + field));
        capabilities.stream()
            .filter(capability -> !ANSWERED_CAPABILITIES.contains(capability))
            .forEach(capability -> GapReport.current().unsupported("manifest capability " + capability));
    }

    /**
     * The manifest version, or zero for anything that is not a whole number.
     *
     * Mojang's own subpack example writes a game version string here where the schema asks for a
     * number, and a version this reader cannot place decides nothing rather than deciding wrongly.
     */
    private static int formatVersion(JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) return 0;
        try {
            return value.getAsInt();
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    private static Metadata metadata(JsonObject metadata) {
        if (metadata == null) return Metadata.NONE;

        return new Metadata(
            Json.list(metadata, "authors").stream()
                .filter(JsonElement::isJsonPrimitive)
                .map(JsonElement::getAsString)
                .toList(),
            Json.text(metadata, "license", null),
            Json.text(metadata, "url", null));
    }

    /** Every field this manifest states that nothing here acts on, qualified by the level holding it. */
    private static List<String> unread(JsonObject json) {
        List<String> found = new ArrayList<>();
        dropped(json, "", MANIFEST_DROPPED, found);
        dropped(json.getAsJsonObject("header"), "header.", HEADER_DROPPED, found);
        dropped(json.getAsJsonObject("metadata"), "metadata.", METADATA_DROPPED, found);
        return List.copyOf(found);
    }

    private static void dropped(JsonObject body, String level, Set<String> fields, List<String> found) {
        if (body == null) return;

        fields.stream()
            .filter(body::has)
            .map(field -> level + field)
            .filter(name -> !found.contains(name))
            .forEach(found::add);
    }

    private static JsonObject object(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static UUID uuid(JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) return null;
        try {
            return UUID.fromString(value.getAsString());
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
