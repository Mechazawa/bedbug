// Probes for the block and dimension members of the script API, which `BlockScriptGameTests` runs.
// Each answers by tagging the player that ran it.

// `/scriptevent tp:tamed` reads the owner of the wolves tagged `tp_tame_wolf` and `tp_wild_wolf`.
export function readTheTamer(player) {
    const near = { location: player.location, maxDistance: 8 };
    const tame = player.dimension.getEntities({ ...near, tags: ["tp_tame_wolf"] })[0];
    const wild = player.dimension.getEntities({ ...near, tags: ["tp_wild_wolf"] })[0];

    const owned = tame?.getComponent("minecraft:is_tamed");
    player.addTag(`tp_tame_${owned?.tamedToPlayerId === player.id}_${owned?.tamedToPlayer?.id === player.id}`);
    player.addTag(`tp_wild_${wild?.hasComponent("minecraft:is_tamed")}_${wild?.getComponent("is_tamed") === undefined}`);
}
