// Asks for one script member this mod does not implement, which no other test pack asks for, so a
// report naming it names this add-on. `/bedrock scriptevent tq:throw` makes it stop with an error,
// which is counted against this add-on.

import { MolangVariableMap, system } from "@minecraft/server";

new MolangVariableMap().setVector3("variable.second_pack", { x: 0, y: 0, z: 0 });

system.afterEvents.scriptEventReceive.subscribe((event) => {
    if (event.id === "tq:throw") throw new Error("the second add-on throws on purpose");
});
