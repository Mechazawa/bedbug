# Packs, manifests and settings

## Loading

- `.mcaddon`, `.mcpack` and unpacked pack folders in `addons/` all load.
- Bedbug orders packs by their dependencies and reports problems.
- When two files hold the same add-on (the same header uuid), Bedbug loads the higher version once
  and ignores the other copy. Of two copies of one version, it loads the first by file name.
- When a file could not load, a red line at the top of the **Add-Ons** screen counts the problems.
  Click it to go to the card that names each file and the reason, in one sentence:
  a file that is not a valid add-on (for example a web page saved as `.mcaddon`, or a broken
  download), a Bedrock world or world template, a pack that needs another pack that is not
  installed, a script module Bedbug does not provide, and an ignored copy. The log has the same
  lines as warnings. **Open the Add-Ons Folder** opens `addons/`.
- Converted output is cached in `.mcaddon/` next to `addons/`. Deleting it costs one slower start.
- `/mcaddon packs` lists what loaded, with the authors, license and URL from the manifest's
  `metadata`, and the subpack that loaded.
- Many packs ship a copy of one of Mojang's own files to change one entry of it. An entry for one of
  the game's own mobs, items, biomes or the player that is the same as Mojang's own changes nothing,
  as in Bedrock: the game keeps its own sounds, armor, fog, lighting and hunger. This covers the
  mob entries of `sounds.json`, attachables, the fog a biome names, `lighting/`, `atmospherics/`
  and each field of `entities/player.json`. `/mcaddon entities` lists such copies as left to Java.

## Installing by dropping files

Drag `.mcaddon` or `.mcpack` files, or pack folders, onto the game window while it shows the title
screen, the world list or an **Add-Ons** screen. Bedbug reads them and shows a card for each file:
the add-on's icon, name, version and packs, and what installing it does. Green means it installs,
yellow means it waits for a restart or has a warning, and red means it is not installed, with the
reason. The **Install** button names how many add-ons it installs, and is grayed out when none of the
files can be installed. Press it to install, or press **Cancel**. When every file is an update of an
installed add-on, the screen is **Update Add-Ons** and the button says **Update**.

- A new add-on is copied into `addons/`, converted and loaded at once, with no restart. A progress
  screen shows while it converts.
- In a world, a new add-on loads when you leave the world. It is off in that world until you press
  **Turn on in this world** in its card after the install, and then plays from the next time the
  world opens. **Reopen World** on the pause menu's **Add-Ons...** screen opens it again at once.
- A world being created plays the new add-on. A saved world asks about it the next time it opens,
  as for any new add-on.
- A newer version of an installed add-on, or a copy with other content and the same version,
  replaces it the next time you start the game. The old file is kept in `.mcaddon/replaced/`.
- An add-on that changes something already loaded in a way a running game cannot follow, such as the
  size of a mob of the same name, is copied into `addons/` and loads at the next start.
- These are refused, with the reason: a file that is not an add-on, an archive with no pack in it, a
  Bedrock world or world template, an add-on that is installed already, an older version of an
  installed add-on, and the same add-on dropped twice.
- An add-on whose script needs a module Bedbug does not provide, or that needs a pack that is not
  installed, installs with a warning, as it would from `addons/`.
- On a server, add-ons cannot be installed. The server gives you its add-ons.

## Removing an add-on

Outside a world, open the **Add-Ons...** screen (the button beside the search box of the world list),
click an add-on to open its row, and press **Remove**. The add-on stays loaded until you close the
game. At the next start Bedbug moves it out of `addons/` and keeps it in `.mcaddon/replaced/`. Older
copies of it go too, and so does its other half when the resource pack and the behavior pack are
separate files. A file holding more than one add-on goes as a whole. The question names each other
add-on that goes. Until the next start, **Keep** on the same row takes the removal back. A removed
Showcase or Tour is not installed again. You can also delete the
file from `addons/` while the game is closed.

## Example add-ons

Each release attaches three add-ons built from this repository. They are written here from nothing
and carry no content from any other pack. The archive is the same for every Minecraft version.

The Bedbug Showcase and the Vibrant Visuals Tour also come inside the mod. The first start copies
them into `addons/`, and `config/mcaddon-bundled.json` records this. New worlds have them off. A
newer Bedbug that carries a changed copy replaces the copy in `addons/` when the game starts. If you
delete one from `addons/`, Bedbug does not install it again. A dedicated server installs them the
same way, and its world has them off until you turn them on in its world's list.

- **`bedbug-showcase.mcaddon`** is the Bedbug Showcase. It has two mobs with their own models,
  animations and render controllers, two blocks, four items, two particles, a biome with its own
  fog and color grade, a camera preset, a script that opens a form, and settings in both
  manifests. Use it to see what an add-on looks like in game.
- **`bedbug-test-addon.mcaddon`** is the add-on the mod's tests run against. It carries one of
  nearly everything Bedbug has a reader for, such as recipes, loot, trades, entities with many
  behaviors, particles, fogs and scripts. Use it to check that an install works.
- **`bedbug-vibrant-visuals-tour.mcaddon`** is the Vibrant Visuals Tour. It gives each player a tour
  guide book, which opens a menu of 14 scenes: sun shadows, the sky at noon, at sunset and at night,
  light shafts, dense fog, water from above and under water, reflections, materials, block lights,
  a cave exit, rain and snow. The add-on builds each scene on a stage of its own far from spawn, in
  any world, so you can compare the same scene in Bedrock and in Java. `/vvtour:menu` also opens the
  menu. In Java, use Iris, set Graphics Mode to Vibrant Visuals and accept the download of Bedrock's
  default visuals. The tour changes the world it runs in: its stages stay in the world, it loads
  chunks, and it changes the time and the weather. Use it only in a new world that you do not mind
  changing. The guide book asks you to confirm before it builds the first stage in a world.

Drop one onto the game window to install it. To build them, run `python3 tools/showcase/build.py`,
`python3 tools/testpack/build.py` and `python3 tools/vvtour/build.py`. The archives land in
`build/showcase/`, `build/testpack/` and `build/vvtour/`.

## Add-ons per world

Each world keeps its own list of add-ons in `data/mcaddon-addons.json`. The file is written only
when an add-on is installed, so a game with no add-ons leaves its worlds as they are.

- A new world plays every installed add-on except the Showcase and the Tour that come with Bedbug,
  or the ones you chose in Create World.
- Bedbug never adds an add-on to a saved world by itself, as in Bedrock. When you open a saved
  world that has not used an installed add-on before, or a world with no list, the world's add-on
  list opens first, with a note that the world has not used these add-ons before. The new add-ons
  are off. Turn on the ones you want, or press **Turn All On**, then press **Open World**, and the
  world opens. **Cancel** or Escape go back to the world list and change nothing. The Showcase and
  the Tour that come with Bedbug are not asked about, and **Turn All On** leaves them off: they stay
  off until you turn them on with their own switch.
- A dedicated server uses the list of the world `level-name` names. It sends an add-on that is off
  to joining players as inactive. Nobody can answer a question there, so a server world with no
  list plays every installed add-on except the two that come with Bedbug. An add-on installed
  after the list was made is off. The server adds it to the list with `"on": false`, so you can
  turn it on there. See [Which add-ons the world plays](servers.md#which-add-ons-the-world-plays).

The Add-Ons screen in the pause menu of a single player world has an **On** or **Off** switch on
each row. A change is saved in the world at once and applies the next time the world opens. Press
**Reopen World** to save, leave and open the world again at once with the change. It asks first,
and names the add-ons that it turns on and off. On a server you do
not host, the screen only shows which add-ons the server plays. Yours come back when you leave.

When a file in `addons/` could not be loaded, a notice on the title screen says so, and the Add-Ons
screen says why.

To choose the add-ons of a world:

- When you create a world, open the **More** tab and press **Add-Ons...**. Every installed add-on is on,
  except the Showcase and the Tour that come with Bedbug.
  Press **On** or **Off** on a row to change it, then **Done**. The game loads the world's data
  again without the add-ons that are off.
- For a saved world, press **Edit** in the world list, then **Add-Ons...**. Each change is saved in the
  world at once and applies the next time the world opens. **Cancel** on Edit World does not undo it.
- **Re-Create** starts from the add-ons of the world it copies. An add-on that world has not used
  starts off, and you turn it on in the new world's **Add-Ons**. The world it copies is not changed,
  unless it has never saved a choice of add-ons: then the game asks first, as when you open that
  world, and saves your answer in it.

### Bedrock behavior for vanilla

The Add-Ons screen of Create World and Edit World also has **Bedrock behavior for vanilla**. It is
off by default. When it is on, the game's own mobs act as in Bedrock where Bedbug knows a difference,
also when no add-on asks for it. Today this changes one thing: a cured zombie villager keeps its job,
and a cured nitwit becomes jobless. When it is off, a cure works as in Java. The setting is saved in
the world's `data/mcaddon-addons.json`, so a dedicated server reads it from its world.

An add-on that adds a dimension shows a warning when you turn it off in a saved world that played
it: if a player is in that dimension when the world opens, the world may not open. In Edit World
and in the pause menu, an add-on the world played that you turn off also says that its blocks, mobs
and items are deleted from the world the next time it opens.

Turning an add-on off in a world deletes its content from that world, as Bedrock does. When the
world opens, the add-on's blocks become air, its mobs are removed, and its items are removed from
player inventories, ender chests, containers, shulker boxes, item frames, mob equipment and items
on the ground. Turning the add-on on again does not bring them back. Items in a bundle, on a
campfire or lectern, or in a horse's inventory are kept.

## The Add-Ons screen

Bedrock lists behavior packs and resource packs apart, each with its own manifest description. The
Add-Ons screen shows one entry per add-on, so it shows the behavior pack's description first and
then the resource pack's, if it says something else. Click a row to see all of its description,
its authors and the kinds of pack it holds. The **Compatibility** screen lists each pack and its
modules with their versions under **Show details**.

Outside a world, a row says **On in new worlds** or **Off in new worlds**. You switch add-ons for a
world in Create World or Edit World.

## Pack settings

A pack's settings open from **Settings** on the Add-Ons screen.

Add-on packs are not listed in Java's Resource Packs and Data Packs screens. They are managed in the Add-Ons screen.

- Labels, toggles, sliders and dropdowns appear in manifest order, translated through the pack's
  `texts/`.
- A slider stops on its steps. A dropdown moves to its next option on each press.
- A setting nobody changed holds its `default`, brought inside the slider's range and step or the
  dropdown's options.

Behavior pack settings belong to the world, under **For this world**:

- They are saved in the world's `data/mcaddon-state.json`.
- Only an operator, or the owner of a single player world, can change them. Others see them grayed
  out, and so does everybody while the world does not play the add-on.
- A change applies at once. `World.getPackSettings` and the server's `query.*_pack_setting*` read
  the new value, and the script receives `packSettingChange`.

Resource pack settings belong to each player, under **For you**:

- They are saved in `config/mcaddon-pack-settings.json`.
- They can be changed for an add-on that is off, and apply once it plays.
- The client's `query.get_pack_setting`, `query.is_pack_setting_enabled` and
  `query.is_pack_setting_selected` read them.

## Manifest fields that are reported

These are named by `/mcaddon entities` and otherwise ignored:

- `has_education_metadata` and the `chemistry` capability (Education Edition)
- `platform_locked`, `pack_scope`, `product_type`, `pack_optimization_version`
- a module's `uuid` and `version`. The header uuid and version identify an add-on.
- the `editorExtension` and `experimental_custom_ui` capabilities

A world template (`world_template` module, with `base_game_version`, `allow_random_seed` and
`lock_template_options`) is refused before it is read.

A script API dependency that Bedbug does not provide is reported by `/mcaddon packs`, unless it is
`optional`. If the script imports that module, the script still fails to load.

The `pbr`, `raytraced` and `script_eval` capabilities work.
