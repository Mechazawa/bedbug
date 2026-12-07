package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.GapReport;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fog one `fogs/` file paints, as much of it as a Java biome has a field for.
 *
 * Bedrock states a fog per camera location: the `air` a player stands in, the `water` they swim in,
 * and four more for weather, lava and powder snow. Java carries one fog colour and one water fog
 * colour on a biome, so those two locations land here. The other four are not biome data in Java:
 * the client reads them from the pack's fog file while the camera is in that medium
 * (`bedrock.fog.FogDefinition`), so they are read and not reported here.
 *
 * A distance is either a count of blocks or a fraction of the render distance, which is what
 * `render_distance_type` says. An attribute holds blocks, so a fraction is left to the client, which
 * knows its render distance and draws it from the fog file.
 */
public record FogDefinition(Location air, Location water) {

    /** No fog at all, which leaves the game's own where it is. */
    public static final FogDefinition NONE = new FogDefinition(Location.NONE, Location.NONE);

    /** The camera locations a Java biome has a field for. */
    private static final Set<String> READ = Set.of("air", "water");

    /** The locations the client draws from the fog file itself. */
    private static final List<String> CLIENT_DRAWN =
        List.of("lava", "lava_resistance", "powder_snow", "weather");

    /**
     * The volumetric media the client draws; the others are named once per medium a fog states. The
     * water pass scatters evenly, so a water medium's `henyey_greenstein_g` is named.
     */
    private static final Set<String> VOLUMETRIC_DRAWN = Set.of("air", "water");

    /**
     * One camera location: the colour it paints, and where what it paints begins and ends.
     *
     * A colour or a distance of -1 is one the file does not state, or one stated as a fraction of
     * the render distance, which the client draws itself.
     */
    public record Location(int colour, float start, float end) {
        /** Nothing stated for this location. */
        public static final Location NONE = new Location(-1, -1, -1);

        /** Whether anything here is worth writing. */
        public boolean painted() {
            return colour >= 0 || start >= 0 || end >= 0;
        }
    }

    /** Every fog the resource pack defines, by identifier. */
    public static Map<String, FogDefinition> readAll(BedrockPack pack) {
        Map<String, FogDefinition> found = new LinkedHashMap<>();

        for (Path file : pack.list("fogs", ".json")) {
            try {
                read(Json.parseObject(file), found);
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {}: {}", file.getFileName(), error.toString());
            }
        }
        return found;
    }

    private static void read(JsonObject root, Map<String, FogDefinition> into) {
        JsonObject body = root.has("minecraft:fog_settings")
            && root.get("minecraft:fog_settings").isJsonObject()
            ? root.getAsJsonObject("minecraft:fog_settings") : null;
        if (body == null) return;

        JsonObject description = body.getAsJsonObject("description");
        String identifier = description == null ? null : Json.text(description, "identifier", null);
        JsonObject distance = body.getAsJsonObject("distance");
        if (identifier == null || distance == null) return;

        reportVolumetric(body.getAsJsonObject("volumetric"));
        distance.keySet().stream().filter(name -> !READ.contains(name) && !CLIENT_DRAWN.contains(name))
            .forEach(name -> GapReport.current().unsupported("fog distance " + name));

        into.put(identifier,
            new FogDefinition(location(distance, "air"), location(distance, "water")));
    }

    private static void reportVolumetric(JsonObject volumetric) {
        if (volumetric == null) return;

        //? if >=26 {
        java.util.stream.Stream.of("density", "media_coefficients", "henyey_greenstein_g")
            .map(volumetric::getAsJsonObject).filter(java.util.Objects::nonNull)
            .flatMap(part -> part.keySet().stream()).distinct().filter(medium -> !VOLUMETRIC_DRAWN.contains(medium))
            .forEach(medium -> GapReport.current().unsupported("fog volumetric " + medium));
        JsonObject phase = volumetric.getAsJsonObject("henyey_greenstein_g");
        if (phase != null && phase.has("water")) {
            GapReport.current().unsupported("fog volumetric henyey_greenstein_g water");
        }
        //?} else {
        /*GapReport.current().unsupported("fog volumetric");
        *///?}
    }

    private static Location location(JsonObject distance, String name) {
        JsonObject body = distance.getAsJsonObject(name);
        if (body == null) return Location.NONE;

        boolean blocks = "fixed".equals(Json.text(body, "render_distance_type", "render"));
        return new Location(Json.colour(Json.text(body, "fog_color", null)),
            blocks ? (float) Json.number(body, "fog_start", -1) : -1,
            blocks ? (float) Json.number(body, "fog_end", -1) : -1);
    }
}
