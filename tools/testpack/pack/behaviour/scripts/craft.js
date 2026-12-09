// Crafting and the cursor, each answered by tagging the player it was about with what the script
// read. `CraftGameTests` asserts on the tags.

import { world } from "@minecraft/server";

function bare(id) {
    return id.replace("minecraft:", "");
}

// Every take is one tag; a shift click crafting several times adds to a count kept per player.
const crafts = new Map();

world.afterEvents.playerCraftRecipe.subscribe(event => {
    const block = event.block === undefined ? "none" : bare(event.block.typeId);
    event.player.addTag(`tp_craft_${bare(event.itemStack.typeId)}_${event.itemStack.amount}_${block}`);
    const count = (crafts.get(event.player.id) ?? 0) + 1;
    crafts.set(event.player.id, count);
    event.player.addTag(`tp_crafts_${count}`);
});

world.afterEvents.playerCraftRecipe.subscribe(event => {
    event.player.addTag("tp_craft_at_stonecutter");
}, { blockFilter: { includeTypes: ["minecraft:stonecutter"] } });

world.afterEvents.playerCraftRecipe.subscribe(event => {
    event.player.addTag("tp_craft_a_stick");
}, { itemFilter: { includeTypes: ["minecraft:stick"] } });

world.afterEvents.playerCraftRecipe.subscribe(event => {
    event.player.addTag("tp_craft_by_crafter");
}, { playerFilter: { tags: ["tp_crafter"] } });

world.afterEvents.playerCursorItemGrab.subscribe(event => {
    event.player.addTag(`tp_grab_${bare(event.item.typeId)}_${event.item.amount}`);
});

world.afterEvents.playerCursorItemRelease.subscribe(event => {
    event.player.addTag(`tp_release_${bare(event.item.typeId)}_${event.item.amount}`);
});
