// Probes for the block and dimension members of the script API, which `BlockScriptGameTests` runs.
// Each answers by tagging the player that ran it.

import { system, world } from "@minecraft/server";

/** The server tick each block's ticks were scheduled in, by position, so a tick says how long it waited. */
const scheduledAt = new Map();

function key({ x, y, z }) {
    return `${x},${y},${z}`;
}

function append(property, entry) {
    const kept = world.getDynamicProperty(property) ?? "";
    world.setDynamicProperty(property, kept === "" ? entry : `${kept};${entry}`);
}

// `tp:totem` names `tp:ticked` and `tp:rime` names `tp:noted`. What each callback hears is written
// into a world dynamic property as one entry per moment, led by the block's position so that tests
// running beside each other read only their own.
system.beforeEvents.startup.subscribe(event => {
    event.blockComponentRegistry.registerCustomComponent("tp:ticked", {
        onNamedTick(tick) {
            const at = key(tick.block.location);
            const waited = system.currentTick - (scheduledAt.get(at) ?? system.currentTick);
            append("tp:named_ticks", `${at}|${tick.name}|${waited}|${tick.isMine()}|${tick.dimension.id}`);
        },
    });
    event.blockComponentRegistry.registerCustomComponent("tp:noted", {
        onNeighborChanged(change) {
            const sides = change.getChanges()
                .map(side => `${side.direction}:${side.previousPermutation.type.id}>${side.blockPermutation.type.id}`)
                .join(",");
            append("tp:neighbour_changes", `${key(change.block.location)}|${sides}`);
        },
    });
});

function blockAt(player, message) {
    const [x, y, z] = message.split(" ").map(Number);
    return player.dimension.getBlock({ x, y, z });
}

function refusal(player, name, attempt) {
    try {
        attempt();
        player.addTag(`tp_${name}_allowed`);
    } catch (error) {
        player.addTag(`tp_${name}_${error.constructor.name}`);
    }
}

// `/scriptevent tp:named_schedule <x> <y> <z>` schedules `tp:ping` in five ticks and in three, and
// `tp:pong` in three, then says what the block holds and which schedules it refuses.
export function scheduleNamedTicks(player, message) {
    const block = blockAt(player, message);
    scheduledAt.set(key(block.location), system.currentTick);
    block.scheduleNamedTick("tp:ping", 5);
    block.scheduleNamedTick("tp:ping", 3);
    block.scheduleNamedTick("tp:pong", 3);

    player.addTag(`tp_named_count_${block.getScheduledNamedTickCount()}`);
    player.addTag(`tp_named_has_${block.hasScheduledNamedTick("tp:ping")}_${block.hasScheduledNamedTick("tp:pang")}`);
    const listed = block.getAllScheduledNamedTicks().map(tick => `${tick.eventName}_${tick.tickDelay}`).join("_");
    player.addTag(`tp_named_list_${listed}`);
    refusal(player, "named_long", () => block.scheduleNamedTick("x".repeat(32), 1));
    refusal(player, "named_31", () => block.removeScheduledNamedTicks("x".repeat(31)));
    refusal(player, "named_zero", () => block.scheduleNamedTick("tp:zero", 0));
}

// `/scriptevent tp:named_mixed <x> <y> <z>` schedules `tp:kept` in six ticks and `tp:gone` in two,
// takes `tp:gone` away again, then says what the block holds beside what another pack scheduled.
export function mixNamedTicks(player, message) {
    const block = blockAt(player, message);
    scheduledAt.set(key(block.location), system.currentTick);
    block.scheduleNamedTick("tp:kept", 6);
    block.scheduleNamedTick("tp:gone", 2);
    block.removeScheduledNamedTicks("tp:gone");

    player.addTag(`tp_mixed_count_${block.getScheduledNamedTickCount()}`);
    player.addTag(`tp_mixed_list_${block.getAllScheduledNamedTicks().map(tick => tick.eventName).join("_")}`);
    player.addTag(`tp_mixed_gone_${block.hasScheduledNamedTick("tp:gone")}`);
}

// `/scriptevent tp:named_simple <x> <y> <z>` schedules `tp:ping` in three ticks.
export function scheduleOneNamedTick(player, message) {
    const block = blockAt(player, message);
    scheduledAt.set(key(block.location), system.currentTick);
    block.scheduleNamedTick("tp:ping", 3);
}

// `/scriptevent tp:vibration <x> <y> <z>` reads the block's vibration properties.
export function readVibrations(player, message) {
    const block = blockAt(player, message);
    const component = block.getComponent("minecraft:vibration_properties");
    if (component === undefined) {
        player.addTag(`tp_vibration_none_${block.hasComponent("vibration_properties")}`);
        return;
    }
    player.addTag(`tp_vibration_${component.getCanDampenVibrations()}_${component.getCanOccludeVibrations()}`);
}

// `/scriptevent tp:spawn_xp <x> <y> <z>` spawns seven experience there, and tries nothing and too much.
export function spawnExperience(player, message) {
    const [x, y, z] = message.split(" ").map(Number);
    player.dimension.spawnXp({ x, y, z }, 7);
    refusal(player, "xp_none", () => player.dimension.spawnXp({ x, y, z }, 0));
    refusal(player, "xp_lot", () => player.dimension.spawnXp({ x, y, z }, 12001));
}

// `/scriptevent tp:tamed` reads the owner of the wolves tagged `tp_tame_wolf` and `tp_wild_wolf`.
export function readTheTamer(player) {
    const near = { location: player.location, maxDistance: 8 };
    const tame = player.dimension.getEntities({ ...near, tags: ["tp_tame_wolf"] })[0];
    const wild = player.dimension.getEntities({ ...near, tags: ["tp_wild_wolf"] })[0];

    const owned = tame?.getComponent("minecraft:is_tamed");
    player.addTag(`tp_tame_${owned?.tamedToPlayerId === player.id}_${owned?.tamedToPlayer?.id === player.id}`);
    player.addTag(`tp_wild_${wild?.hasComponent("minecraft:is_tamed")}_${wild?.getComponent("is_tamed") === undefined}`);
    const horse = player.dimension.getEntities({ ...near, tags: ["tp_tame_horse"] })[0];
    if (horse !== undefined) {
        player.addTag(`tp_horse_${horse.getComponent("minecraft:is_tamed")?.tamedToPlayerId === player.id}`);
    }
}
