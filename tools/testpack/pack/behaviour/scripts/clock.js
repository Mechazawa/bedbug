// World clocks. The startup event registers three clocks of the pack's own: `tp:tide` with a
// marker every ten ticks, `tp:dial` with a repeating and a single marker for the moves and the
// errors, and `tp:brink` for the restart at the top of a clock's range. Each probe tags the player
// with what the script read back, and `WorldClockGameTests` asserts on the tags.

import { system, world } from "@minecraft/server";

const MAX_TIME = 2147483647;

/** The registry kept past the startup event, which refuses a registration made with it later. */
let laterRegistry;

/** What the registry refused while the startup event ran. */
const refusals = [];

system.beforeEvents.startup.subscribe(event => {
    const clocks = event.worldClockRegistry;
    laterRegistry = clocks;
    clocks.registerClock("tp:tide", { timeMarkers: [{ name: "tp:wave", time: 5, period: 10 }] });
    clocks.registerClock("tp:dial", {
        timeMarkers: [{ name: "tp:mark", time: 100, period: 50 }, { name: "tp:once", time: 30 }],
    });
    clocks.registerClock("tp:brink");
    for (const [label, name, options] of [
        ["bare", "plain"], ["twice", "tp:tide"], ["minecraft", "minecraft:sundial"],
        ["marker", "tp:broken", { timeMarkers: [{ name: "tp:sunk", time: -1 }] }],
    ]) {
        try {
            clocks.registerClock(name, options);
        } catch (error) {
            refusals.push(`${label}_${error.constructor.name}`);
        }
    }
});

const heard = { waves: 0, tidePaused: 0, tideResumed: 0, dialModified: 0, dialOnce: 0, brinkModified: 0,
    restarts: [], world: new Set() };

world.afterEvents.worldClockOnTimeMarker.subscribe(() => heard.waves++, { clock: "tp:tide" });
world.afterEvents.worldClockOnPaused.subscribe(() => heard.tidePaused++, { clock: "tp:tide" });
world.afterEvents.worldClockOnResumed.subscribe(() => heard.tideResumed++, { clock: "tp:tide" });
world.afterEvents.worldClockOnTimeModified.subscribe(() => heard.dialModified++, { clock: "tp:dial" });
world.afterEvents.worldClockOnTimeMarker.subscribe(() => heard.dialOnce++,
    { clock: "tp:dial", timeMarker: "tp:once" });
world.afterEvents.worldClockOnTimeModified.subscribe(() => heard.brinkModified++, { clock: "tp:brink" });
world.beforeEvents.worldClockOnRestart.subscribe(event => {
    heard.restarts.push(event.clock.time);
    if (heard.restarts.length === 1) {
        event.cancel = true;
    } else {
        event.newTime = 7;
    }
}, { clock: "tp:brink" });

// What happened to the overworld's own clock, by a bare name the way Java's clocks may be named.
world.afterEvents.worldClockOnTimeModified.subscribe(() => heard.world.add("modified"), { clock: "overworld" });
world.afterEvents.worldClockOnTimeMarker.subscribe(event => heard.world.add("marker_" + event.timeMarker.name),
    { clock: "minecraft:overworld", timeMarker: "minecraft:noon" });
world.afterEvents.worldClockOnPaused.subscribe(event => heard.world.add("paused_" + event.clock.name),
    { clock: "minecraft:overworld" });
world.afterEvents.worldClockOnResumed.subscribe(() => heard.world.add("resumed"), { clock: "minecraft:overworld" });

function errorOf(attempt) {
    try {
        attempt();
        return "none";
    } catch (error) {
        return error.constructor.name;
    }
}

// `/scriptevent tp:clock_tide start|pause|resume|read` runs the tide from nothing, stops and starts
// it, and reads its time together with how many markers it has passed since the start.
export function tideProbe(player, step) {
    const tide = world.getClock("tp:tide");
    switch (step) {
        case "start":
            tide.isPaused = false;
            tide.time = 0;
            heard.waves = 0;
            heard.tidePaused = 0;
            heard.tideResumed = 0;
            break;
        case "pause": tide.isPaused = true; break;
        case "resume": tide.isPaused = false; break;
        default:
            player.addTag(`tp:tide_read_${tide.time}_${heard.waves}_${tide.isPaused}`);
            player.addTag(`tp:tide_heard_${heard.tidePaused}_${heard.tideResumed}`);
            break;
    }
}

// `/scriptevent tp:clock_dial` moves the dial to its markers and asks for each error a clock throws.
// `/scriptevent tp:clock_dial_heard` reads what the listeners heard once the events were delivered.
export function dialProbe(player) {
    const dial = world.getClock("tp:dial");
    const tag = text => player.addTag("tp:dial_" + text);
    dial.isPaused = true;
    dial.time = 1;
    heard.dialModified = 0;
    heard.dialOnce = 0;

    dial.set("tp:mark");
    tag("set_" + dial.time);
    dial.skipTo("tp:mark");
    tag("skip_" + dial.time);
    dial.rewindTo("tp:once");
    tag("rewind_" + dial.time);
    dial.time = 10;
    tag("early_" + errorOf(() => dial.rewindTo("tp:once")));
    dial.skipTo("tp:once");
    dial.skipTo("tp:once");
    tag("again_" + dial.time);
    dial.time = 120;
    dial.rewindTo(dial.timeMarkers.find(marker => marker.name === "tp:mark"));
    tag("back_" + dial.time);

    tag("missing_" + errorOf(() => dial.removeTimeMarker("tp:nope")));
    tag("unset_" + errorOf(() => dial.set("tp:nope")));
    tag("bare_" + errorOf(() => dial.addTimeMarker({ name: "plain", time: 1 })));
    tag("same_" + errorOf(() => dial.addTimeMarker({ name: "tp:once", time: 1 })));
    tag("negative_" + errorOf(() => dial.addTimeMarker({ name: "tp:late", time: -3 })));
    tag("range_" + errorOf(() => { dial.time = -1; }));

    dial.addTimeMarker({ name: "tp:late", time: 7, period: 3 });
    const late = dial.timeMarkers.find(marker => marker.name === "tp:late");
    tag(`late_${late.time}_${late.period}`);
    dial.removeTimeMarker(late);
    tag("gone_" + errorOf(() => late.time));
    tag("once_" + dial.timeMarkers.find(marker => marker.name === "tp:once").period);

    tag("unknown_" + errorOf(() => world.getClock("tp:missing")));
    const overworld = world.getClock("overworld");
    tag("overworld_" + overworld.name);
    tag("noon_" + overworld.timeMarkers.find(marker => marker.name === "minecraft:noon")?.time);
    tag("keep_" + errorOf(() => overworld.removeTimeMarker("minecraft:noon")));
    tag("late_registry_" + errorOf(() => laterRegistry.registerClock("tp:after")));
    refusals.forEach(refusal => tag("refused_" + refusal));
}

export function dialHeardProbe(player) {
    player.addTag(`tp:dial_heard_${heard.dialModified}_${heard.dialOnce}`);
}

// `/scriptevent tp:clock_brink start|read` puts the brink three ticks short of the top of its range.
// The first restart is called off and the second restarts it at seven.
export function brinkProbe(player, step) {
    const brink = world.getClock("tp:brink");
    if (step === "start") {
        brink.isPaused = false;
        brink.time = MAX_TIME - 3;
        heard.restarts = [];
        heard.brinkModified = 0;
        return;
    }
    player.addTag(`tp:brink_restarts_${heard.restarts.join("_")}`);
    player.addTag(`tp:brink_read_${brink.time}_${heard.brinkModified}`);
}

// `/scriptevent tp:clock_world start|pause|resume|read` watches the overworld's own clock while the
// game test moves it.
export function worldProbe(player, step) {
    const overworld = world.getClock("minecraft:overworld");
    switch (step) {
        case "start": heard.world.clear(); break;
        case "pause": overworld.isPaused = true; break;
        case "resume": overworld.isPaused = false; break;
        default:
            heard.world.forEach(what => player.addTag("tp:world_heard_" + what));
            player.addTag(`tp:world_time_${overworld.time}`);
            break;
    }
}
