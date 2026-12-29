package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.bedrock.shape.ShownText;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.script.RawMessage;
import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.graalvm.polyglot.HostAccess;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The text primitives the packs added through `world.primitiveShapesManager`.
 *
 * The script side keeps each shape's fields and hands the whole description over whenever one
 * changes. The server keeps the count down of a shape with a duration, and at the end of every tick
 * sends each player the set of shapes that player may see, when it is not the set that player was
 * sent last.
 */
public final class Shapes extends Surface {
    /** Mojang publishes no number for `maxShapes`. */
    private static final int MAX_SHAPES = 1000;
    private static final int TICKS_PER_SECOND = 20;
    /** Java's own name tag plate, a quarter of black. */
    private static final int DEFAULT_BACKGROUND = 0x40000000;

    private final Map<Integer, Stored> shapes = new LinkedHashMap<>();
    private final Map<UUID, String> sent = new HashMap<>();
    private int nextId = 1;

    public Shapes(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }

    @HostAccess.Export
    public int maxShapes() {
        return MAX_SHAPES;
    }

    /** The new shape's id, or -1 when the world already holds as many as it may. */
    @HostAccess.Export
    public int add(String descriptionJson, double seconds) {
        if (shapes.size() >= MAX_SHAPES) return -1;

        int id = nextId++;
        Stored stored = new Stored(JsonParser.parseString(descriptionJson).getAsJsonObject());
        stored.last(seconds);
        shapes.put(id, stored);
        return id;
    }

    @HostAccess.Export
    public boolean holds(int id) {
        return shapes.containsKey(id);
    }

    @HostAccess.Export
    public void update(int id, String descriptionJson) {
        Stored stored = shapes.get(id);
        if (stored != null) stored.description = JsonParser.parseString(descriptionJson).getAsJsonObject();
    }

    /** A negative time takes the shape's duration away. */
    @HostAccess.Export
    public void setTimeLeft(int id, double seconds) {
        Stored stored = shapes.get(id);
        if (stored != null) stored.last(seconds);
    }

    @HostAccess.Export
    public Double timeLeft(int id) {
        Stored stored = shapes.get(id);
        return stored == null || stored.ticksLeft < 0 ? null : (double) stored.ticksLeft / TICKS_PER_SECOND;
    }

    @HostAccess.Export
    public Double totalTimeLeft(int id) {
        Stored stored = shapes.get(id);
        return stored == null || stored.ticksLeft < 0 ? null : stored.totalSeconds;
    }

    @HostAccess.Export
    public void remove(int id) {
        shapes.remove(id);
    }

    @HostAccess.Export
    public void removeAll() {
        shapes.clear();
    }

    /** Counts the shapes with a duration down and tells every player whose set changed. */
    public void tick() {
        shapes.values().removeIf(Stored::expires);

        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        sent.keySet().retainAll(players.stream().map(Entity::getUUID).toList());
        for (ServerPlayer player : players) {
            List<ShownText> shown = shapes.entrySet().stream()
                .map(entry -> entry.getValue().shownTo(entry.getKey(), player))
                .filter(Objects::nonNull).toList();
            String body = ShownText.encode(shown);
            if (body.equals(sent.put(player.getUUID(), body))) continue;
            Channels.sendInstruction(player, ShownText.KIND, body);
        }
    }

    private final class Stored {
        private JsonObject description;
        private int ticksLeft = -1;
        private double totalSeconds;

        private Stored(JsonObject description) {
            this.description = description;
        }

        private void last(double seconds) {
            ticksLeft = seconds < 0 ? -1 : (int) Math.round(seconds * TICKS_PER_SECOND);
            totalSeconds = seconds;
        }

        private boolean expires() {
            return ticksLeft >= 0 && --ticksLeft <= 0;
        }

        /** The shape as this player is shown it, or null when it is not for this player or not here. */
        private ShownText shownTo(int id, ServerPlayer viewer) {
            String viewerId = viewer.getUUID().toString();
            if (players(description, "hiddenFrom").contains(viewerId)) return null;
            List<String> visibleTo = players(description, "visibleTo");
            boolean shown = visibleTo.isEmpty() ? Json.bool(description, "defaultVisibleToAll", true)
                : visibleTo.contains(viewerId);
            if (!shown) return null;

            String dimension = Json.text(description, "dimension", null);
            if (dimension != null && !dimension.equals(dimensionOf(viewer.level()))) return null;

            String attachedTo = Json.text(description, "attachedTo", null);
            Entity entity = attachedTo == null ? null : entity(attachedTo);
            if (attachedTo != null && (entity == null || entity.level() != viewer.level())) return null;

            JsonObject location = description.getAsJsonObject("location");
            JsonObject rotation = description.getAsJsonObject("rotation");
            return new ShownText(id,
                new Vec3(Json.numberWithoutReport(location, "x", 0), Json.numberWithoutReport(location, "y", 0),
                    Json.numberWithoutReport(location, "z", 0)),
                entity == null ? -1 : entity.getId(), argb(description.getAsJsonObject("color")),
                (float) Json.numberWithoutReport(rotation, "x", 0), (float) Json.numberWithoutReport(rotation, "y", 0),
                (float) Json.numberWithoutReport(rotation, "z", 0),
                (float) Json.numberWithoutReport(description, "scale", 1),
                Json.numberWithoutReport(description, "maximumRenderDistance", -1),
                new RawMessage(description.get("text")).to(server, viewer),
                (float) Json.numberWithoutReport(description, "lineGapHeight", 0),
                description.get("background") instanceof JsonObject background ? argb(background)
                    : DEFAULT_BACKGROUND,
                Json.bool(description, "depthTest", false), Json.bool(description, "backfaceVisible", true),
                Json.bool(description, "textBackfaceVisible", true), Json.bool(description, "useRotation", false));
        }
    }

    private static List<String> players(JsonObject description, String list) {
        return description.has(list) ? description.getAsJsonArray(list).asList().stream()
            .map(JsonElement::getAsString).toList() : List.of();
    }

    /** An `RGBA` of channels from nothing to one as Java's packed colour. */
    private static int argb(JsonObject colour) {
        return channel(colour, "alpha") << 24 | channel(colour, "red") << 16 | channel(colour, "green") << 8
            | channel(colour, "blue");
    }

    private static int channel(JsonObject colour, String name) {
        return (int) Math.round(Math.clamp(Json.numberWithoutReport(colour, name, 1), 0, 1) * 255);
    }
}
