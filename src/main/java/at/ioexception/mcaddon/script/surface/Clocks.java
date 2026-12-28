package at.ioexception.mcaddon.script.surface;

import at.ioexception.mcaddon.script.ScriptCoverage;
import at.ioexception.mcaddon.state.AddonState;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import org.graalvm.polyglot.HostAccess;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The world clocks a script reads and moves: Java's own, which the game ticks, and the ones a script
 * registers, which are kept here and tick once per server tick.
 *
 * What happens to a clock is written down as it happens and handed to the script side once per
 * tick, which raises the events. A change to one of Java's clocks is heard through
 * `ServerClockManagerMixin`, so a command moving the overworld's clock is heard the same way a
 * script moving it is. Before 26 Java has no world clocks and nothing here is offered.
 */
public final class Clocks extends Surface {
    /** Bedrock counts a clock's time in a signed 32 bit integer, and restarts it here. */
    public static final int MAX_TIME = Integer.MAX_VALUE;

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]+:[A-Za-z0-9_./-]+");

    private static final String SAVED = "worldClocks";

    private final AddonState state;
    private final Map<String, Clock> clocks = new LinkedHashMap<>();
    private JsonArray pending = new JsonArray();

    /** Set while a held clock is put back to its last time, which is no change a script hears of. */
    private boolean quiet;

    public Clocks(MinecraftServer server, ScriptCoverage coverage, AddonState state) {
        super(server, coverage);
        this.state = state;
        //? if >=26 {
        server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK).listElements()
            .forEach(holder -> {
                JavaClock clock = new JavaClock(holder);
                clocks.put(clock.name, clock);
            });
        //?}
    }

    /** One moment on a clock, which happens at `time` and, with a period, every `period` ticks after. */
    record Marker(String name, int time, Integer period) {
        private boolean repeats() {
            return period != null && period > 0;
        }

        /** How many times the marker has happened by the given time. */
        long count(long at) {
            if (at < time) return 0;
            return repeats() ? (at - time) / period + 1 : 1;
        }

        boolean occursAt(long at) {
            return at >= time && (at == time || repeats() && (at - time) % period == 0);
        }

        /** The first time after the given one the marker happens, or null when it never does again. */
        Long next(long after) {
            if (after < time) return (long) time;
            return repeats() ? time + ((after - time) / period + 1) * period : null;
        }

        /** The last time at or before the given one the marker happened, or null when it has not yet. */
        Long previous(long at) {
            if (at < time) return null;
            return repeats() ? time + (at - time) / period * period : (long) time;
        }

        JsonObject json() {
            JsonObject json = new JsonObject();
            json.addProperty("name", name);
            json.addProperty("time", time);
            if (period != null) json.addProperty("period", period);
            return json;
        }
    }

    /** A clock as the script side sees it, whichever of the two keeps its time. */
    private abstract static class Clock {
        final String name;
        final Map<String, Marker> added = new LinkedHashMap<>();

        /** The time the clock stood at when its markers were last looked at. */
        long seen;

        Clock(String name) {
            this.name = name;
        }

        abstract long ticks();

        abstract boolean paused();

        /** Moves the clock, through Java's own clock manager where the clock is Java's. */
        abstract void move(long ticks);

        abstract void pause(boolean paused);

        /** The markers the game declares for the clock, which no script can take away. */
        List<Marker> declared() {
            return List.of();
        }

        List<Marker> markers() {
            List<Marker> all = new ArrayList<>(declared());
            all.addAll(added.values());
            return all;
        }

        Marker marker(String markerName) {
            return markers().stream().filter(marker -> marker.name().equals(markerName)).findFirst().orElse(null);
        }

        int time() {
            return (int) Math.min(Math.max(ticks(), 0), MAX_TIME);
        }
    }

    /** A clock a script registered. Its time and whether it stands still are saved with the world. */
    private static final class ScriptClock extends Clock {
        private int time;
        private boolean paused;

        ScriptClock(String name, int time, boolean paused) {
            super(name);
            this.time = time;
            this.paused = paused;
            seen = time;
        }

        @Override
        long ticks() {
            return time;
        }

        @Override
        boolean paused() {
            return paused;
        }

        @Override
        void move(long ticks) {
            time = (int) ticks;
        }

        @Override
        void pause(boolean pause) {
            paused = pause;
        }
    }

    //? if >=26 {
    /** One of Java's clocks, which Java ticks and saves. */
    private final class JavaClock extends Clock {
        private final net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> holder;
        private final net.minecraft.resources.ResourceKey<net.minecraft.world.clock.WorldClock> key;

        JavaClock(net.minecraft.core.Holder.Reference<net.minecraft.world.clock.WorldClock> holder) {
            super(holder.key().identifier().toString());
            this.holder = holder;
            this.key = holder.key();
            seen = ticks();
        }

        @Override
        long ticks() {
            return at.ioexception.mcaddon.platform.Platform.clockTicks(server.clockManager(), holder);
        }

        @Override
        boolean paused() {
            return at.ioexception.mcaddon.platform.Platform.clockPaused(server.clockManager(), holder);
        }

        @Override
        void move(long ticks) {
            server.clockManager().setTotalTicks(holder, ticks);
        }

        @Override
        void pause(boolean pause) {
            server.clockManager().setPaused(holder, pause);
        }

        @Override
        List<Marker> declared() {
            Map<String, Marker> found = new LinkedHashMap<>();
            server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TIMELINE).listElements()
                .forEach(timeline -> timeline.value().registerTimeMarkers((markerKey, marker) -> {
                    if (marker.clock().is(key)) {
                        String markerName = markerKey.identifier().toString();
                        found.putIfAbsent(markerName,
                            new Marker(markerName, marker.ticks(), marker.periodTicks().orElse(null)));
                    }
                }));
            return List.copyOf(found.values());
        }
    }

    /**
     * Hears a change Java's clock manager made to one of its clocks, from any caller.
     *
     * Every change Java makes outside its own tick goes through one method, so the state before and
     * after it is all that is needed to tell a pause, a resume and a new time apart.
     */
    public static void javaChanged(net.minecraft.server.MinecraftServer server,
        net.minecraft.core.Holder<net.minecraft.world.clock.WorldClock> holder, long ticksBefore,
        boolean pausedBefore) {
        at.ioexception.mcaddon.script.ScriptHost scripts =
            at.ioexception.mcaddon.server.ServerSession.of(server).scripts();
        if (scripts == null) return;
        Clocks surface = scripts.bridge().clocks;
        surface.clocks.values().stream()
            .filter(clock -> clock instanceof JavaClock java && holder.is(java.key))
            .findFirst()
            .ifPresent(clock -> surface.changed(clock, ticksBefore, pausedBefore));
    }
    //?}

    /** Whether this version of the game has world clocks at all. */
    @HostAccess.Export
    public boolean available() {
        //? if >=26 {
        return true;
        //?} else {
        /*return false;
        *///?}
    }

    @HostAccess.Export
    public String[] names() {
        return clocks.keySet().toArray(String[]::new);
    }

    @HostAccess.Export
    public boolean exists(String name) {
        return clocks.containsKey(name);
    }

    @HostAccess.Export
    public int time(String name) {
        return clocks.get(name).time();
    }

    @HostAccess.Export
    public void setTime(String name, int time) {
        move(clocks.get(name), time);
    }

    @HostAccess.Export
    public boolean paused(String name) {
        return clocks.get(name).paused();
    }

    @HostAccess.Export
    public void setPaused(String name, boolean paused) {
        Clock clock = clocks.get(name);
        long ticks = clock.ticks();
        boolean before = clock.paused();
        clock.pause(paused);
        if (clock instanceof ScriptClock) changed(clock, ticks, before);
    }

    /** Every marker of a clock as JSON, the game's own first. */
    @HostAccess.Export
    public String markers(String name) {
        JsonArray all = new JsonArray();
        clocks.get(name).markers().forEach(marker -> all.add(marker.json()));
        return all.toString();
    }

    /** One marker as JSON, or null once the clock no longer has it. */
    @HostAccess.Export
    public String marker(String clock, String marker) {
        Marker found = clocks.get(clock).marker(marker);
        return found == null ? null : found.json().toString();
    }

    /**
     * Registers a clock a script keeps, or says why it cannot be.
     *
     * A clock this world has run before starts from the time it was saved at.
     */
    @HostAccess.Export
    public String register(String name, String markersJson) {
        if (!NAME.matcher(name).matches()) {
            return "The world clock name " + name + " must have a namespace and use only identifier characters.";
        }
        if (name.startsWith("minecraft:")) return "The world clock name " + name + " may not use minecraft.";
        if (clocks.containsKey(name)) return "A world clock named " + name + " is already registered.";

        JsonObject saved = savedClocks().getAsJsonObject(name);
        ScriptClock clock = saved == null ? new ScriptClock(name, 0, false)
            : new ScriptClock(name, saved.get("time").getAsInt(), saved.get("paused").getAsBoolean());
        for (JsonElement element : JsonParser.parseString(markersJson).getAsJsonArray()) {
            JsonObject options = element.getAsJsonObject();
            String refused = refusal(clock, options);
            if (refused != null) return refused;
            clock.added.put(options.get("name").getAsString(), markerOf(options));
        }
        clocks.put(name, clock);
        return null;
    }

    /** Adds a marker a script asks for, or says why it cannot be. */
    @HostAccess.Export
    public String addMarker(String name, String optionsJson) {
        Clock clock = clocks.get(name);
        JsonObject options = JsonParser.parseString(optionsJson).getAsJsonObject();
        String refused = refusal(clock, options);
        if (refused != null) return refused;
        String markerName = options.get("name").getAsString();
        if (markerName.startsWith("minecraft:")) return "The time marker " + markerName + " may not use minecraft.";
        clock.added.put(markerName, markerOf(options));
        return null;
    }

    /** Takes a marker away. The answer names why it could not be: `NotFound` or `Minecraft`. */
    @HostAccess.Export
    public String removeMarker(String name, String markerName) {
        Clock clock = clocks.get(name);
        if (clock.marker(markerName) == null) return "NotFound";
        if (markerName.startsWith("minecraft:")) return "Minecraft";
        clock.added.remove(markerName);
        return null;
    }

    /**
     * Moves a clock to a marker: `set` to its first time, `skip` to its next time after now, back to
     * its first time when there is none within the clock's range, and `rewind` to its last time at or
     * before now. The answer names why it could not: `NotFound` or `Rewind`.
     */
    @HostAccess.Export
    public String moveTo(String name, String markerName, String how) {
        Clock clock = clocks.get(name);
        Marker marker = clock.marker(markerName);
        if (marker == null) return "NotFound";

        long now = clock.time();
        long target = switch (how) {
            case "skip" -> {
                Long next = marker.next(now);
                yield next == null || next > MAX_TIME ? marker.time() : next;
            }
            case "rewind" -> {
                Long previous = marker.previous(now);
                if (previous == null) yield -1;
                yield previous;
            }
            default -> marker.time();
        };
        if (target < 0) return "Rewind";
        move(clock, target);
        return null;
    }

    /**
     * Moves every clock on a tick: a script's own by one tick unless it stands still, Java's by
     * whatever Java moved them. Hands back the clocks that have reached the end of their range and
     * would move past it, which the script side asks whether to restart.
     */
    @HostAccess.Export
    public String[] advance() {
        List<String> restarting = new ArrayList<>();
        for (Clock clock : clocks.values()) {
            if (clock instanceof ScriptClock own && !own.paused && own.time < MAX_TIME) own.time++;
            long now = Math.min(clock.ticks(), MAX_TIME);
            if (now > clock.seen) passed(clock, clock.seen, now);
            clock.seen = now;
            boolean ticking = clock instanceof ScriptClock ? !clock.paused() : clock.ticks() > MAX_TIME;
            if (ticking && clock.ticks() >= MAX_TIME) restarting.add(clock.name);
        }
        saveClocks();
        return restarting.toArray(String[]::new);
    }

    /** Restarts a clock at the end of its range, or holds it there when a listener called it off. */
    @HostAccess.Export
    public void restart(String name, boolean cancel, int newTime) {
        Clock clock = clocks.get(name);
        if (!cancel) {
            move(clock, newTime);
            return;
        }
        quiet = true;
        try {
            clock.move(MAX_TIME);
        } finally {
            quiet = false;
        }
        clock.seen = MAX_TIME;
    }

    /** What happened to the clocks since the last call, as JSON, oldest first. */
    @HostAccess.Export
    public String drain() {
        String events = pending.toString();
        pending = new JsonArray();
        return events;
    }

    private void move(Clock clock, long ticks) {
        long before = clock.ticks();
        boolean pausedBefore = clock.paused();
        clock.move(ticks);
        if (clock instanceof ScriptClock) changed(clock, before, pausedBefore);
    }

    /**
     * Writes down what a change did: a pause or a resume, and a new time together with the markers
     * that happen exactly at it. A clock set past a marker does not pass it; only a tick does.
     */
    private void changed(Clock clock, long ticksBefore, boolean pausedBefore) {
        if (quiet) return;
        boolean paused = clock.paused();
        if (paused != pausedBefore) event(paused ? "worldClockOnPaused" : "worldClockOnResumed", clock, null);

        long now = Math.min(clock.ticks(), MAX_TIME);
        if (clock.ticks() == ticksBefore) return;
        event("worldClockOnTimeModified", clock, null);
        clock.markers().stream().filter(marker -> marker.occursAt(now))
            .forEach(marker -> event("worldClockOnTimeMarker", clock, marker));
        clock.seen = now;
    }

    /** Writes down each time a tick took the clock past a marker, a repeating marker once per repeat. */
    private void passed(Clock clock, long from, long to) {
        for (Marker marker : clock.markers()) {
            for (long count = marker.count(to) - marker.count(from); count > 0; count--) {
                event("worldClockOnTimeMarker", clock, marker);
            }
        }
    }

    private void event(String kind, Clock clock, Marker marker) {
        JsonObject event = new JsonObject();
        event.addProperty("event", kind);
        event.addProperty("clock", clock.name);
        if (marker != null) event.addProperty("marker", marker.name());
        pending.add(event);
    }

    /** Why a marker's options cannot be added to a clock, or null when they can. */
    private static String refusal(Clock clock, JsonObject options) {
        String name = options.has("name") && options.get("name").isJsonPrimitive()
            ? options.get("name").getAsString() : "";
        if (!NAME.matcher(name).matches()) {
            return "The time marker name " + name + " must have a namespace and use only identifier characters.";
        }
        if (clock.marker(name) != null) return "The world clock " + clock.name + " already has " + name + ".";
        if (!inRange(options.get("time"))) return "The time of " + name + " must be a whole number of ticks.";
        if (options.has("period") && !inRange(options.get("period"))) {
            return "The period of " + name + " must be a whole number of ticks.";
        }
        return null;
    }

    private static boolean inRange(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return false;
        double number = value.getAsDouble();
        return number >= 0 && number <= MAX_TIME && number == Math.rint(number);
    }

    private static Marker markerOf(JsonObject options) {
        return new Marker(options.get("name").getAsString(), options.get("time").getAsInt(),
            options.has("period") ? options.get("period").getAsInt() : null);
    }

    private JsonObject savedClocks() {
        JsonElement saved = state.section(SAVED);
        return saved != null && saved.isJsonObject() ? saved.getAsJsonObject() : new JsonObject();
    }

    private void saveClocks() {
        JsonObject saved = savedClocks();
        clocks.values().stream().filter(ScriptClock.class::isInstance).forEach(clock -> {
            JsonObject entry = new JsonObject();
            entry.addProperty("time", clock.time());
            entry.addProperty("paused", clock.paused());
            saved.add(clock.name, entry);
        });
        if (!saved.isEmpty()) state.setSection(SAVED, saved);
    }
}
