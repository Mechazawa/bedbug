package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.script.ScriptCoverage;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import org.graalvm.polyglot.HostAccess;

import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * The block points of interest of each dimension, as Java's `PoiManager` holds them.
 *
 * A script claims and releases the same tickets a villager or an add-on dweller does. The filters a
 * pack writes are worked out on the script side into the type names they admit, so every query here
 * takes a list of names.
 */
public final class Pois extends Surface {
    /** The places `addTemporary` added, by dimension and position, until their chunk unloads. */
    private final Map<String, Set<BlockPos>> temporary = new LinkedHashMap<>();

    public Pois(MinecraftServer server, ScriptCoverage coverage) {
        super(server, coverage);
    }

    /** Every point of interest type, with its numeric id, ticket count, usable range and tags. */
    @HostAccess.Export
    public String types() {
        JsonArray types = new JsonArray();
        BuiltInRegistries.POINT_OF_INTEREST_TYPE.listElements().forEach(holder -> {
            JsonObject type = new JsonObject();
            type.addProperty("id", BuiltInRegistries.POINT_OF_INTEREST_TYPE.getId(holder.value()));
            type.addProperty("name", nameOf(holder));
            type.addProperty("tickets", holder.value().maxTickets());
            type.addProperty("usableRange", holder.value().validRange());
            JsonArray tags = new JsonArray();
            holder.tags().forEach(tag -> tags.add(tag.location().toString()));
            type.add("tags", tags);
            types.add(type);
        });
        return types.toString();
    }

    /** The type name of the point of interest at a block, or null where there is none. */
    @HostAccess.Export
    public String at(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        if (level == null) return null;
        return level.getPoiManager().getType(new BlockPos(x, y, z)).map(Pois::nameOf).orElse(null);
    }

    /**
     * The points of interest of the named types around a point, nearest first, each with its squared
     * distance from the point.
     *
     * A sphere holds a place whose squared distance from the centre is at most the radius squared; a
     * square holds one no further than the radius from the centre along any axis. Both measure to
     * the place's block coordinates.
     */
    @HostAccess.Export
    public String find(String dimension, String names, double x, double y, double z, int radius,
        boolean square, String occupancy) {
        ServerLevel level = level(dimension);
        JsonArray found = new JsonArray();
        if (level == null || radius < 0) return found.toString();
        near(level, admitted(names), x, y, z, radius, square, occupancy).forEach(record -> {
            JsonObject place = new JsonObject();
            place.addProperty("x", record.getPos().getX());
            place.addProperty("y", record.getPos().getY());
            place.addProperty("z", record.getPos().getZ());
            place.addProperty("type", nameOf(record.getPoiType()));
            place.addProperty("tickets", freeTickets(record));
            place.addProperty("distance", distanceSquared(record.getPos(), x, y, z));
            found.add(place);
        });
        return found.toString();
    }

    /** Claims one ticket of the nearest place of the named types with one free, and answers where. */
    @HostAccess.Export
    public int[] take(String dimension, String names, double x, double y, double z, int radius) {
        ServerLevel level = level(dimension);
        if (level == null || radius < 0) return null;
        PoiManager places = level.getPoiManager();
        return near(level, admitted(names), x, y, z, radius, false, "HasVacancy").findFirst()
            .flatMap(nearest -> places.take(type -> true, (type, at) -> at.equals(nearest.getPos()),
                nearest.getPos(), 0))
            .map(at -> new int[] {at.getX(), at.getY(), at.getZ()})
            .orElse(null);
    }

    /** Frees one claimed ticket of the place at a block, and answers whether there was one. */
    @HostAccess.Export
    public boolean release(String dimension, int x, int y, int z) {
        ServerLevel level = level(dimension);
        if (level == null) return false;
        BlockPos at = new BlockPos(x, y, z);
        PoiManager places = level.getPoiManager();
        return places.getType(at).isPresent() && places.release(at);
    }

    /**
     * Makes the block a point of interest of the named type until its chunk unloads, when the block
     * is again whatever its own state makes it. A name no type carries adds nothing.
     */
    @HostAccess.Export
    public void addTemporary(String dimension, int x, int y, int z, String name) {
        ServerLevel level = level(dimension);
        Holder<PoiType> type = typeNamed(name);
        if (level == null || type == null) return;
        BlockPos at = new BlockPos(x, y, z);
        PoiManager places = level.getPoiManager();
        Optional<Holder<PoiType>> present = places.getType(at);
        if (present.isPresent() && present.get().equals(type)) return;
        if (present.isPresent()) places.remove(at);
        places.add(at, type);
        temporary.computeIfAbsent(dimension, ignored -> new HashSet<>()).add(at);
    }

    /** Puts back what the blocks of a chunk make of the places `addTemporary` added there. */
    public void forgetChunk(ServerLevel level, ChunkPos chunk) {
        Set<BlockPos> added = temporary.get(dimensionOf(level));
        if (added == null) return;
        added.removeIf(at -> {
            if (at.getX() >> 4 != chunk.getMinBlockX() >> 4 || at.getZ() >> 4 != chunk.getMinBlockZ() >> 4) {
                return false;
            }
            restore(level, at);
            return true;
        });
    }

    /** Puts back every place `addTemporary` added, before the world is saved for the last time. */
    public void forgetAll() {
        temporary.forEach((dimension, added) -> {
            ServerLevel level = level(dimension);
            if (level != null) added.forEach(at -> restore(level, at));
        });
        temporary.clear();
    }

    private static void restore(ServerLevel level, BlockPos at) {
        PoiManager places = level.getPoiManager();
        Optional<Holder<PoiType>> own = PoiTypes.forState(level.getBlockState(at));
        Optional<Holder<PoiType>> present = places.getType(at);
        if (present.equals(own)) return;
        if (present.isPresent()) places.remove(at);
        own.ifPresent(type -> places.add(at, type));
    }

    private static Stream<PoiRecord> near(ServerLevel level, Predicate<Holder<PoiType>> types, double x, double y,
        double z, int radius, boolean square, String occupancy) {
        BlockPos centre = BlockPos.containing(x, y, z);
        double radiusSquared = (double) radius * radius;
        return level.getPoiManager().getInSquare(types, centre, radius + 1, PoiManager.Occupancy.ANY)
            .filter(record -> square
                ? Math.abs(record.getPos().getX() - x) <= radius && Math.abs(record.getPos().getY() - y) <= radius
                    && Math.abs(record.getPos().getZ() - z) <= radius
                : distanceSquared(record.getPos(), x, y, z) <= radiusSquared)
            .filter(record -> switch (occupancy) {
                case "Full" -> !record.hasSpace();
                case "HasVacancy" -> record.hasSpace();
                default -> true;
            })
            .sorted(Comparator.comparingDouble(record -> distanceSquared(record.getPos(), x, y, z)));
    }

    private static double distanceSquared(BlockPos at, double x, double y, double z) {
        double dx = at.getX() - x;
        double dy = at.getY() - y;
        double dz = at.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    @SuppressWarnings("deprecation")
    private static int freeTickets(PoiRecord record) {
        return record.getFreeTickets();
    }

    private static Predicate<Holder<PoiType>> admitted(String names) {
        Set<String> wanted = new HashSet<>();
        for (JsonElement name : JsonParser.parseString(names).getAsJsonArray()) wanted.add(name.getAsString());
        return type -> wanted.contains(nameOf(type));
    }

    private static Holder<PoiType> typeNamed(String name) {
        if (name == null) return null;
        String wanted = namespaced(name);
        return BuiltInRegistries.POINT_OF_INTEREST_TYPE.listElements()
            .filter(holder -> nameOf(holder).equals(wanted))
            .findFirst()
            .orElse(null);
    }

    private static String nameOf(Holder<PoiType> type) {
        return type.unwrapKey().map(key -> Platform.idOf(key).toString()).orElse("");
    }
}
