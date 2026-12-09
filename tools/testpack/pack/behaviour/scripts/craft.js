// Crafting, the cursor and the recipe block components, each answered by tagging the player it was
// about with what the script read. `CraftGameTests` asserts on the tags.

import { ItemStack, system, world } from "@minecraft/server";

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

let context;

function readContext(player, [x, y, z]) {
    const block = player.dimension.getBlock({ x, y, z });
    const crafting = block.getComponent("minecraft:recipe_crafting");
    player.addTag(`tp_context_players_${crafting.players.filter(one => one.id === player.id).length}`);
    context = crafting.getCraftingContext(player);
    player.addTag(`tp_context_slots_${context.inputSlotCount}`);
    context.setInputItem(0, new ItemStack("minecraft:stone", 2));
    player.addTag(`tp_context_input_${bare(context.getInputItem(0).typeId)}_${context.getInputItem(0).amount}`);
    const bricks = "minecraft:stone_bricks_from_stone_stonecutting";
    player.addTag(`tp_context_offers_bricks_${context.validRecipes.includes(bricks)}`);
    player.addTag(`tp_context_output_before_${context.getOutputItem()?.typeId ?? "none"}`);
    context.setSelectedRecipe(bricks);
    player.addTag(`tp_context_output_${bare(context.getOutputItem()?.typeId ?? "none")}`);
    try {
        context.setSelectedRecipe("minecraft:oak_planks");
    } catch (error) {
        player.addTag(`tp_context_refused_${error.constructor.name}_${error.recipeId === "minecraft:oak_planks"}`);
    }
    try {
        context.getInputItem(1);
    } catch (error) {
        player.addTag(`tp_context_slot_refused_${error.constructor.name}`);
    }
    player.addTag(`tp_context_valid_${context.isValid}`);
    const stone = player.dimension.getBlock({ x, y: y - 1, z });
    player.addTag(`tp_context_on_stone_${stone.getComponent("minecraft:recipe_crafting") === undefined}`);
}

function readCrafter(player, [x, y, z]) {
    const crafter = player.dimension.getBlock({ x, y, z }).getComponent("minecraft:recipe_processing");
    player.addTag(`tp_crafter_slots_${crafter.inputSlotCount}`);
    crafter.setInputSlotEnabled(4, false);
    player.addTag(`tp_crafter_middle_${crafter.getInputSlotEnabled(4)}`);
    crafter.setInputItem(0, new ItemStack("minecraft:oak_planks"));
    crafter.setInputItem(3, new ItemStack("minecraft:oak_planks"));
    player.addTag(`tp_crafter_input_${bare(crafter.getInputItem(3)?.typeId ?? "none")}`);
    const output = crafter.getOutputItem();
    player.addTag(`tp_crafter_output_${bare(output?.typeId ?? "none")}_${output?.amount ?? 0}`);
    crafter.setInputSlotEnabled(0, false);
    player.addTag(`tp_crafter_filled_${crafter.getInputSlotEnabled(0)}`);
    try {
        crafter.getInputItem(9);
    } catch (error) {
        player.addTag(`tp_crafter_refused_${error.constructor.name}`);
    }
}

system.afterEvents.scriptEventReceive.subscribe(event => {
    const player = event.sourceEntity;
    if (player === undefined) return;

    const at = event.message.split(" ").map(Number);
    switch (event.id) {
        case "tp:craft_context": readContext(player, at); break;
        case "tp:craft_context_closed": player.addTag(`tp_context_closed_${context?.isValid}`); break;
        case "tp:crafter": readCrafter(player, at); break;
    }
});
