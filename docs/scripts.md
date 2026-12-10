# Scripts, forms and dialogue

## Scripts

Behaviour pack scripts run against a Java implementation of `@minecraft/server`.

- A script sees its own pack's files and nothing else on disk.
- The world, system, entity, dimension, block, scoreboard, game rule and structure APIs are answered
  by the game.
- Commands a script registers at startup are typed by their own name, such as `/vn:menu`, and
  through `/bedrock vn:menu`.
- Other modules: `@minecraft/server-ui`, `@minecraft/server-gametest`, `@minecraft/server-admin`
  (see [Servers](servers.md#script-configuration)), `@minecraft/math`, `@minecraft/common` and
  `@minecraft/vanilla-data`. The vanilla data tables come from the running game's registries.

### Bedrock ids

Vanilla mobs, items and blocks reach a script under Bedrock's ids. A Java villager's `typeId` is
`minecraft:villager_v2`, a powered rail is `minecraft:golden_rail`, a lit furnace is
`minecraft:lit_furnace`. Queries, spawns, permutations, item stacks and filters accept Bedrock's and
Java's spelling.

A Java villager also gives Bedrock's states:

- `minecraft:variant`: its profession
- `minecraft:mark_variant`: its biome
- `minecraft:skin_id`: a face, picked once and kept through a cure or an infection. A villager gets
  one only while an active add-on names `skin_id` in a script, an entity, a render controller or an
  animation.
- Taking a job fires the `minecraft:become_*` event.
- With **Bedrock behaviour for vanilla** on for the world (see
  [Add-ons per world](packs.md#bedrock-behaviour-for-vanilla)), a cured zombie villager keeps its
  job, and a cured nitwit has none. With it off, a cure works as in Java.

### Events

- A listener's options filter what it receives, as in Bedrock: entities, entity types, entity
  filter, event ids, damage and heal causes.
- `entitySpawn` fires on the tick after an entity arrives and `entityLoad` when one is read back from
  storage, never both for one arrival. A script that spawns an
  entity and marks it has done both before a listener runs.
- World events come from the game:
  - a player breaking, placing, using, picking up and swinging, moving and changing held item
  - weather and game rule changes
  - explosions and each block they take
  - pistons, pressure plates, tripwires, target blocks, buttons and levers
  - containers opening and closing on blocks and on entities
  - a player crouching and standing up
  - taming of wolves, cats, parrots, horses and pack entities
  - a player crafting in the inventory grid, a crafting table, a stonecutter or a smithing table,
    once per crafted result
  - a player moving an item onto the cursor or off it in a menu. The creative inventory screen
    tells the server nothing of this, so it raises neither event
- Explosions and taming have before events, so a listener can cancel them. The blocks an explosion
  lists are the ones still standing.

### Other surfaces

- A player's fog stack is the one `/fog` uses. A camera shake is the one `/camerashake` sends.
- A dimension clones a region with Java's `/clone`. A filter picks blocks one at a time.
- A crafting table, a stonecutter and a smithing table carry `minecraft:recipe_crafting`, whose
  context reads and fills the inputs of the menu a player has open there and picks a stonecutter's
  recipe. A crafter carries `minecraft:recipe_processing`: its nine slots, their locks and what it
  would craft.
- Text primitives from `world.primitiveShapesManager` are drawn in the world like name tags, for the
  players they are visible to. The world holds at most 1000.
- Waypoints a script adds to `Player.locatorBar` show on that player's locator bar only. The four
  Bedrock textures are drawn as dots of this mod's own, picked by distance as the selector says. A
  `CustomTexture` is drawn with the add-on's own image at the `iconWidth` and `iconHeight` share of a
  dot, tinted by the waypoint's colour. A path no add-on ships is drawn with Java's own dot and
  reported.
- A behaviour pack's `sounds/sound_definitions.json` (the server sound definitions) gives a sound a
  script plays its length, music, tags and broadcast range. `world.soundDefinitionRegistry` lists
  them, and the `SoundInstance` of such a sound carries `durationInfo` and raises
  `world.afterEvents.soundCompleted` once its length has run out. Java's own sounds carry no length,
  as Bedrock's vanilla sounds carry none.
- `SoundInstance.stop` stops the sound on the clients it was sent to. Java stops a sound by its name,
  so every copy of that sound a script played on those clients stops with it.

## Forms

`@minecraft/server-ui` forms open as screens: a framed panel with the title in its header.

- A 2.x `CustomForm` stays open while its button handlers run, and redraws when its observables
  change.
- A form taller than the window scrolls inside its panel.
- An `ActionFormData` button's icon is drawn to the left of the button. The icon is an image an
  active add-on ships, or the icon of the game's own item or block for a Bedrock
  `textures/items/<name>` or `textures/blocks/<name>` path. An icon from a web address is not drawn.
- A `ModalFormData` always ends with its submit button, labelled "Submit" unless the pack names it.
- A resource pack can lay out forms in `ui/server_form.json`. See
  [Rendering](rendering.md#interface-files).

## NPC dialogue

A scene in `dialogue/` has a name, text and buttons. It opens in the same screen as a form, with the
NPC drawn in a portrait box to the left of its words.

- Each button runs its commands as the NPC, with function authority. `@initiator` is the player
  reading the screen.
- The scene's open and close commands run before and after.
- `/bedrock dialogue change` and `dialogue open` set and show scenes. Using an NPC with a scene opens
  it.

## Developer tools

Through `/bedrock script`:

- `debugger listen <port>` and `debugger connect [host] [port]` attach Mojang's Minecraft Bedrock
  Edition Debugger for Visual Studio Code, in either mode, with the same `launch.json`. Breakpoints,
  stop on uncaught exceptions, stepping, call stack, scopes, variables, debug console, command box,
  profiler buttons and live diagnostics work. A breakpoint holds the server thread. The debugger
  listens on the loopback address only.
- `profiler start` and `profiler stop` write a `.cpuprofile` under `logs/profiles/`.
- `diagnostics startcapture` and `stopcapture` write per tick statistics to an `.mcstats` file under
  `logs/diagnostics/`.

## Game tests

A behaviour pack's `@minecraft/server-gametest` tests run through `/bedrock gametest`.

- `run <name>`, `runset <tag>` and `runall` build the test's structure next to you, call the test
  and report the result. `clearall` removes the areas.
- `run` with a repeat count runs the test again, and can stop at the first failure.
- `runsetuntilfail` repeats a set in the same areas until a test fails.
- `create <name>` lays out a test: a structure block over the area, a floor of polished andesite on
  dirt, and a command block with a button.
- `runthis` runs the test of the nearest structure block within 15 blocks. `runthese` runs every one
  within 200. `pos` gives your position in the nearest test area.
- A test is always built unrotated. Rotation steps are refused.
- `spawnSimulatedPlayer` adds a player with no client, which walks, looks, jumps, breaks blocks, uses
  items and attacks as the test asks. It leaves when the test ends.
- `navigateToLocation`, `navigateToBlock`, `navigateToEntity` and `navigateToLocations` walk the
  simulated player along a path Java plans for a body of the player's size: round walls, up one block
  steps and down drops. The answer says whether the path reaches the spot and lists its blocks. A
  player off the ground does not start. A player that stays stuck stops. `navigateToEntity` follows
  the entity to within one block and keeps following it.

## What does not work

`/mcaddon scripts` reports each of these:

- `SimulatedPlayer.startBuild` and `stopBuild`. Repeated or rotated runs of one test.
- The events `entityUpgrade`, `playerEmote` and `playerInputModeChange` never fire, because Java has
  no moment for them: Mojang publishes no shape for an entity's `upgrades`, Java has no emotes, and a
  Java player only ever uses a keyboard and a mouse. Subscribing to them works.
