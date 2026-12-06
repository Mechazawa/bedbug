package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.bedrock.hud.WaypointPicture;
import at.ioexception.mcaddon.script.ScriptCoverage;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.waypoints.Waypoint;
import net.minecraft.world.waypoints.WaypointStyleAssets;
import org.graalvm.polyglot.HostAccess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The waypoints scripts put on players' locator bars.
 *
 * Each waypoint is tracked on the client under an id of its own through Java's
 * `ClientboundTrackedWaypointPacket`, sent only to the players whose bar holds it. The server works
 * out every tick what each of those players should see: whether the waypoint shows at all, which
 * texture its selector picks at that player's distance and where it stands, and sends what changed.
 */
public final class Waypoints extends Surface {
    /** Mojang publishes no number for `LocatorBar.maxCount`. */
    private static final int MAX_COUNT = 64;

    private final Map<Integer, Mark> marks = new HashMap<>();
    private final Map<UUID, Bar> bars = new LinkedHashMap<>();
    private int nextHandle;

    public Waypoints(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }

    @HostAccess.Export
    public int create(String json) {
        int handle = nextHandle++;
        marks.put(handle, new Mark(UUID.randomUUID(), JsonParser.parseString(json).getAsJsonObject()));
        return handle;
    }

    @HostAccess.Export
    public void update(int handle, String json) {
        Mark mark = marks.get(handle);
        if (mark != null) mark.define(JsonParser.parseString(json).getAsJsonObject());
    }

    @HostAccess.Export
    public boolean isValid(int handle) {
        Mark mark = marks.get(handle);
        return mark != null && mark.isValid();
    }

    /** Where the waypoint stands as `[dimension, x, y, z]`, or null once it is invalid. */
    @HostAccess.Export
    public Object[] location(int handle) {
        Mark mark = marks.get(handle);
        if (mark == null || !mark.isValid()) return null;
        Vec3 at = mark.position();
        return new Object[] {mark.dimension(), at.x, at.y, at.z};
    }

    @HostAccess.Export
    public void remove(int handle) {
        Mark mark = marks.get(handle);
        if (mark == null) return;
        mark.removed = true;
        bars.values().forEach(bar -> bar.held.remove(handle));
    }

    /** Adds the waypoint to the player's bar, and answers the reason it was refused, or null. */
    @HostAccess.Export
    public String add(String player, int handle) {
        Mark mark = marks.get(handle);
        if (mark == null || !mark.isValid()) return "InvalidWaypoint";
        Bar bar = bar(player);
        if (bar.held.contains(handle)) return "WaypointAlreadyExists";
        if (bar.held.size() >= MAX_COUNT) return "WaypointLimitExceeded";
        bar.held.add(handle);
        return null;
    }

    @HostAccess.Export
    public boolean has(String player, int handle) {
        return bar(player).held.contains(handle);
    }

    /** Takes the waypoint off the player's bar, and answers the reason it could not, or null. */
    @HostAccess.Export
    public String take(String player, int handle) {
        return bar(player).held.remove(handle) ? null : "WaypointNotFound";
    }

    @HostAccess.Export
    public void clear(String player) {
        bar(player).held.clear();
    }

    @HostAccess.Export
    public int[] held(String player) {
        return bar(player).held.stream().mapToInt(Integer::intValue).toArray();
    }

    @HostAccess.Export
    public int maxCount() {
        return MAX_COUNT;
    }

    /** Drops what became invalid and sends each player what changed on their bar. */
    public void send() {
        bars.values().forEach(bar -> bar.held.removeIf(handle -> !marks.get(handle).isValid()));
        bars.forEach((id, bar) -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player != null) bar.sendTo(player);
        });
    }

    /** Takes every waypoint off every client, as the scripts that made them stop. */
    public void close() {
        bars.values().forEach(bar -> bar.held.clear());
        send();
    }

    private Bar bar(String player) {
        return bars.computeIfAbsent(UUID.fromString(player), ignored -> new Bar());
    }

    /** What one player's client was last told about one waypoint. */
    private record Shown(String style, Integer color, BlockPos at) {
        Waypoint.Icon icon() {
            Waypoint.Icon icon = new Waypoint.Icon();
            icon.style = ResourceKey.create(WaypointStyleAssets.ROOT_ID, Identifier.parse(style));
            icon.color = Optional.ofNullable(color);
            return icon;
        }
    }

    private final class Bar {
        final Set<Integer> held = new LinkedHashSet<>();
        final Map<UUID, Shown> shown = new HashMap<>();
        ServerGamePacketListenerImpl connection;

        void sendTo(ServerPlayer player) {
            if (player.connection != connection) {
                connection = player.connection;
                shown.clear();
            }

            Map<UUID, Shown> wanted = new HashMap<>();
            held.stream().map(marks::get).forEach(mark -> {
                Shown view = mark.viewedBy(player);
                if (view != null) wanted.put(mark.id, view);
            });

            List<UUID> gone = new ArrayList<>(shown.keySet());
            gone.removeAll(wanted.keySet());
            gone.forEach(id -> {
                shown.remove(id);
                connection.send(ClientboundTrackedWaypointPacket.removeWaypoint(id));
            });
            wanted.forEach((id, view) -> {
                Shown before = shown.put(id, view);
                if (before == null) {
                    connection.send(ClientboundTrackedWaypointPacket.addWaypointPosition(id, view.icon(), view.at()));
                } else if (!before.equals(view)) {
                    connection.send(
                        ClientboundTrackedWaypointPacket.updateWaypointPosition(id, view.icon(), view.at()));
                }
            });
        }
    }

    /** One waypoint: what it points at and how a script asked for it to be drawn. */
    private final class Mark {
        final UUID id;
        boolean removed;
        private String entity;
        private String dimension;
        private Vec3 location;
        private List<Bound> bounds;
        private Integer color;
        private boolean enabled;
        private JsonObject rules;

        Mark(UUID id, JsonObject json) {
            this.id = id;
            define(json);
        }

        void define(JsonObject json) {
            entity = json.has("entity") ? json.get("entity").getAsString() : null;
            if (entity == null) {
                dimension = json.get("dimension").getAsString();
                location = new Vec3(json.get("x").getAsDouble(), json.get("y").getAsDouble(),
                    json.get("z").getAsDouble());
            }
            bounds = json.getAsJsonArray("bounds").asList().stream().map(bound -> Bound.of(bound, coverage)).toList();
            color = json.has("color") ? json.get("color").getAsInt() : null;
            enabled = json.get("enabled").getAsBoolean();
            rules = json.getAsJsonObject("rules");
        }

        Entity tracked() {
            return entity == null ? null : entity(entity);
        }

        boolean isValid() {
            if (removed) return false;
            if (entity == null) return true;
            Entity tracked = tracked();
            return tracked != null && !tracked.isRemoved();
        }

        String dimension() {
            return entity == null ? dimension : dimensionOf(tracked().level());
        }

        Vec3 position() {
            return entity == null ? location : tracked().position();
        }

        /** What the player sees of this waypoint, or null while it is hidden from them. */
        Shown viewedBy(ServerPlayer viewer) {
            if (!enabled || !isValid() || !dimension().equals(dimensionOf(viewer.level()))) return null;
            if (entity != null && hiddenFrom(viewer, tracked())) return null;

            double distance = viewer.position().distanceTo(position());
            BlockPos at = entity == null ? BlockPos.containing(location) : tracked().blockPosition();
            return bounds.stream().filter(bound -> bound.holds(distance)).findFirst()
                .map(bound -> new Shown(bound.style, color, at)).orElse(null);
        }

        private boolean hiddenFrom(ServerPlayer viewer, Entity tracked) {
            if (!shows("showSneaking") && tracked.isShiftKeyDown()) return true;
            if (!shows("showInvisible") && tracked.isInvisible()) return true;
            if (!shows("showDead") && tracked instanceof LivingEntity living && !living.isAlive()) return true;
            if (!(tracked instanceof ServerPlayer player)) return false;
            if (!shows("showHidden") && player.getAttributeValue(Attributes.WAYPOINT_TRANSMIT_RANGE) <= 0) {
                return true;
            }
            if (!shows("showSpectator") && player.isSpectator()) return true;
            return !shows("showSpectatorToSpectator") && player.isSpectator() && viewer.isSpectator();
        }

        private boolean shows(String rule) {
            JsonElement value = rules.get(rule);
            return value == null || value.isJsonNull() || value.getAsBoolean();
        }
    }

    /**
     * One entry of a texture selector: the texture shown past `lower` and up to `upper`. A style
     * written as an object is a `CustomTexture`, drawn as a {@link WaypointPicture}, or with Java's
     * own dot and reported where no active add-on ships its image.
     */
    private record Bound(double lower, Double upper, String style) {
        static Bound of(JsonElement element, ScriptCoverage coverage) {
            JsonObject json = element.getAsJsonObject();
            JsonElement upper = json.get("upper");
            JsonElement style = json.get("style");
            return new Bound(json.get("lower").getAsDouble(),
                upper == null || upper.isJsonNull() ? null : upper.getAsDouble(),
                style.isJsonObject() ? pictured(style.getAsJsonObject(), coverage) : style.getAsString());
        }

        private static String pictured(JsonObject texture, ScriptCoverage coverage) {
            WaypointPicture picture = WaypointPicture.tryFrom(texture.get("path").getAsString(),
                texture.get("width").getAsDouble(), texture.get("height").getAsDouble());
            if (picture != null) return picture.style();
            coverage.unsupported("WaypointTextureBounds.texture (CustomTexture naming an image no add-on ships)");
            return "minecraft:default";
        }

        boolean holds(double distance) {
            return distance > lower && (upper == null || distance <= upper);
        }
    }
}
