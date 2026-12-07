// Asks for one script member this mod does not implement, which no other test pack asks for, so a
// report naming it names this add-on.

import { MolangVariableMap } from "@minecraft/server";

new MolangVariableMap().setVector3("variable.second_pack", { x: 0, y: 0, z: 0 });
