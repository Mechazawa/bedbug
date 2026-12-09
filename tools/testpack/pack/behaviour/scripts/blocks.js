// Probes for the block and dimension members of the script API, which `BlockScriptGameTests` runs.
// Each answers by tagging the player that ran it.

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
}
