# Bedbug

**Bedrock add-ons, in Java Edition. Drop one in and play.**

![Bedbugs and lumen moths from the Bedbug Showcase add-on on a quilt under cherry trees at sunset](docs/images/hero.jpg)

Bedbug is a Fabric mod that plays Bedrock Edition add-ons in Minecraft Java Edition. Drag a
`.mcaddon` onto the game window and press **Install**. The add-on's mobs, items, blocks, scripts
and world generation are then in your game. You do not convert the pack and you do not restart.

- Mobs think with Bedrock's AI goals, scripts run against `@minecraft/server`, forms and NPC
  dialogue open, and biomes, features and structures generate.
- A server gives its add-ons to each player who joins.
- Each world has its own add-on list, as in Bedrock.
- Each add-on has a Compatibility screen that says first whether it works.
- Bedrock's Vibrant Visuals are there as a graphics mode with Bedrock's own quality settings, off by
  default.

Use it in any modpack, video or server. Bedbug is under the MIT licence.

## Install

You need Fabric Loader and Fabric API. [Iris](https://modrinth.com/mod/iris) is recommended: Vibrant
Visuals uses it for fog, shadows, lights, water, PBR and reflections.

1. Put the Bedbug jar in `mods/`.
2. Start the game.
3. Drag your add-ons onto the game window on the title screen, the world list or an **Add-Ons**
   screen. Bedbug shows what each file does, then installs on **Install**, with no restart. See
   [Installing by dropping files](docs/packs.md#installing-by-dropping-files).

![The install screen with a card for the dropped Bedbug Showcase add-on](docs/images/install-card.jpg)

You can also put add-ons in `addons/` before you start the game. `.mcaddon`, `.mcpack` and unpacked
pack folders all work.

```
.minecraft/
  mods/mcaddon-<version>.jar
  addons/My Add-On.mcaddon
```

Bedbug caches converted packs in `.mcaddon/`. Deleting that folder costs one slower start.

| Minecraft | Java | Status |
| --- | --- | --- |
| 26.3 | 25 | Supported |
| 26.2 | 25 | Supported |
| 26.1.2 | 25 | Supported |
| 1.21.1 | 21 | Built from the same source, no new work for now |
| 1.20.1 | 21 | Built from the same source, no new work for now |

Each version has its own jar.

## Try it

Bedbug comes with two add-ons: the **Bedbug Showcase** and the **Vibrant Visuals Tour**. The first
start puts both in `addons/`. They are off in new worlds: turn them on in Create World's
**Add-Ons** screen. If you delete one, Bedbug does not put it back. Each
[release](https://github.com/Mechazawa/bedbug/releases) also carries them as separate files, with
`bedbug-test-addon.mcaddon`. See [Example add-ons](docs/packs.md#example-add-ons).

## Servers and LAN

Install Bedbug on the server and on every client. Put the add-ons in the server's `addons/` only.

A joining client gets the server's add-ons during the join, with no restart, and plays with exactly
those for the visit. Its own add-ons come back when it leaves. A world opened to LAN gives its
add-ons to guests the same way. See [Servers and LAN](docs/servers.md) for limits and server
administration.

## In game

- **Add-Ons**, on the pause menu or on Bedbug's Mod Menu screen, lists the loaded add-ons. Each
  row has the add-on's own **Settings** and its **Compatibility** screen, which says first whether
  the add-on works, then what is ignored, grouped by what you notice. **Show details** lists the raw
  names. A script that did not start or stopped with an error shows in red on the add-on's row.
- Each world keeps its own list of add-ons. Create World (on the **More** tab) and Edit World have
  an **Add-Ons** button, where you turn each add-on on or off for that world. See
  [Add-ons per world](docs/packs.md#add-ons-per-world).
- **Bedrock behaviour for vanilla** (off by default, on the same screen) lets vanilla mobs act as
  in Bedrock where Bedbug knows a difference. Today that is one thing: a cured zombie villager keeps
  its job.
- `/mcaddon` gives one line per add-on in chat, such as `My Add-On 1.0.4: works, 2 notes`, with a
  **[Details]** link to its Compatibility screen. It needs operator permission (level 2).
- Bedrock commands run through `/bedrock`, for example `/bedrock camera @s set minecraft:free`.
  A command an add-on's script registers is typed by its own name, such as `/vn:menu`.
  See [Commands](docs/commands.md).
- Bedbug's own options, such as the **Paper Doll**, are under **Options > Video Settings**, on the
  **Bedrock Add-Ons** page of Sodium's video settings, and on the Mod Menu screen. See
  [Paper doll](docs/rendering.md#paper-doll).

| | |
| --- | --- |
| ![Bedbugs and lumen moths with their own models and animations](docs/images/mobs.jpg) | ![The Add-Ons screen with the Bedbug Showcase row open](docs/images/addons-screen.jpg) |
| ![The Bedbug Field Guide form that the showcase's script opens](docs/images/form.jpg) | ![An NPC dialogue with a bedbug, opened by the showcase](docs/images/dialogue.jpg) |
| ![The settings the Bedbug Showcase declares](docs/images/pack-settings.jpg) | ![The showcase's items in their own creative tab](docs/images/items.jpg) |

![The player's own view on the left and the showcase's camera preset on the right](docs/images/camera-preset.jpg)

![The showcase's own biome at sunset, with its straw-coloured grass and fog, and one bedbug in it](docs/images/biome.jpg)

![The showcase biome's colour grade, off on the left and on on the right](docs/images/colour-grading.jpg)

## Vibrant Visuals

Bedrock's Vibrant Visuals settings are under **Options > Video Settings** (26 and later), on the
**Vibrant Visuals** page of Sodium's video settings, and on the Mod Menu screen. Set **Graphics
Mode** to **Vibrant Visuals** to turn them on; it is **Classic** by default.

- **Preferences** (Performance, Visuals, Custom) sets the quality settings below the way Bedrock
  does on a fast computer.
- **Shadow Quality**, **Block Light Quality** (Standard, Volumetric Lights, Point Lights),
  **Volumetric Fog Quality** and **Reflections** take Bedrock's levels.
- Without a shader pack Bedbug draws **Colour Grading** with Bedrock's exposure and tone mapping and
  **Sky Scattering**. These parts, **Water** and **PBR Shading** can be turned off one by one under
  **Advanced**.
- Vibrant Visuals needs Bedrock's own files, which Bedbug cannot include because they are Mojang's.
  Without them it looks almost like Java. The first time you start the game with Iris, or choose
  Vibrant Visuals, Bedbug asks whether it may download them from Mojang's public
  [bedrock-samples](https://github.com/Mojang/bedrock-samples) repository on GitHub: the water, sky,
  lighting, colour grading and fog files (about 0.24 MB), and the block materials the Bedbug Vibrant
  shader pack lights the game's own blocks with (one archive of about 170 MB, once). Nothing is
  downloaded until you agree. A screen shows the progress, and you can play while it downloads.
  An add-on's own files replace them.
  **Advanced > Download Default Visuals** and **Download Block Materials** change
  your answer later.
- With [Iris](https://modrinth.com/mod/iris), Bedbug installs the **Bedbug Vibrant** shader pack
  and has Iris use it when you choose Vibrant Visuals. If Iris already uses another pack, Bedbug
  asks first, and **Classic** puts that pack back. Bedbug Vibrant lights the world with Bedrock's
  light and exposure, and adds volumetric fog, sun shadows with light shafts, block lights, water waves and
  caustics, the water itself, PBR on entities and blocks and reflections. The settings that need it are greyed out until Iris uses
  it, and **Use Bedbug Vibrant** switches to it.

| | |
| --- | --- |
| ![Bedbug asking whether it may download Mojang's visual files](docs/images/download-consent.jpg) | ![The progress of the block materials download](docs/images/download-progress.jpg) |

Each picture below shows one scene in both editions. The left half is Bedrock with Vibrant
Visuals. The right half is Java with Bedbug, Iris, Bedrock's downloaded files and every Vibrant
Visuals setting on. Both are taken in a world with the same seed, at the same place, time and camera
angle, so the halves meet in one view. Each edition places its own trees and grass, so those differ.

![A pool reflecting a red and white wall in Bedrock on the left and in Java with Bedbug on the right](docs/images/vv-reflections.jpg)

![Under water in a flooded room with caustics on the floor in Bedrock on the left and in Java with Bedbug on the right](docs/images/vv-water.jpg)

![Copper, gold, diamond and glowing blocks in a low sun in Bedrock on the left and in Java with Bedbug on the right](docs/images/vv-materials.jpg)

To see each effect, turn on the **Vibrant Visuals Tour**, which comes with Bedbug, for a world. Its guide book takes you to
a stage for each effect: sun shadows, the sky, clouds, light shafts, fog, water, reflections,
materials, block lights, a cave exit, rain and snow. The tour works in Bedrock too, so you can
compare the two editions.

The tour changes the world it runs in. It builds stages far from spawn that stay in the world, it loads
chunks there, and it changes the time and the weather. Use it only in a new world that you do not mind
changing. Do not use it in a world that you want to keep as it is. The guide book asks you to confirm
before it builds the first stage in a world.

![The tour's light shafts stage on the left and its guide book menu on the right](docs/images/tour.jpg)

See [Rendering](docs/rendering.md) for what each option draws.

## How much of Bedrock works

The census tools in `tools/census/` compare Mojang's published vocabulary with what Bedbug reads.
The numbers do not depend on which pack is installed.

| Surface | Answered |
| --- | --- |
| Entity components | 100% |
| Entity AI goals | 100% |
| Entity filters | 100% |
| Entity component fields | 90% |
| Molang queries | 100% |
| Molang maths | 100% |
| Block components | 100% |
| Item components | 96% |
| Command names | 97% |
| Command keywords | 97% |
| Game rules | 100% |
| Particle components | 100% |
| Particle component fields | 100% |
| Particle curves and Molang variables | 100% |
| Loot table functions | 100% |
| Loot table conditions | 100% |
| Recipe types | 100% |
| Recipe fields | 100% |
| Trade table fields | 100% |
| Trade item functions | 100% |
| Geometry, animation and controller fields | 98% |
| Pack file kinds | 100% |
| Manifest fields | 81% |
| Vanilla item ids Bedrock writes (less the 109 Java has nothing for) | 100% |
| Vanilla block ids Bedrock writes (less the 302 Java has nothing for) | 100% |
| `@minecraft/server` and the other script modules | 100% |

`/mcaddon entities` and `/mcaddon scripts` name everything in the missing share, so a pack that uses
it is told. `/mcaddon packs full`, `/mcaddon entities full` and `/mcaddon scripts full` (or the same
commands on the server console) print the whole text. Run the censuses for current figures.

## What does not work

- 4 of Bedrock's 29 feature types.
- Worldgen on 1.20.1, and pack dimensions before 26.
- Bedrock's own screens changed through `ui/` files. Forms, the HUD title and hiding HUD pieces work.
- A simulated player in a game test cannot use build mode.
- Education Edition content (chemistry, the material reducer, the camera item). It is out of scope.
- Touch controls, the Bedrock Editor and marketplace commands.
- Vibrant Visuals volumetric fog, sun shadows, light shafts, block lights, water, waves, caustics,
  PBR and reflections need Iris with the Bedbug Vibrant shader pack, which Bedbug installs and selects
  for you. Colour grading and sky scattering work without it. Vibrant Visuals is off until you choose it.

Each detail page lists its own limits.

## Details

- [Servers and LAN](docs/servers.md): the join hand-over, refusals, administration commands
- [Commands and functions](docs/commands.md): `/bedrock`, functions, selectors, camera, HUD, game
  rules
- [Entities](docs/entities.md): components, behaviours, riding, damage, the player definition
- [Items, blocks, recipes, loot and trades](docs/items-and-blocks.md)
- [Rendering, sound and text](docs/rendering.md): models, materials, attachables, particles, UI
- [World generation](docs/worldgen.md): biomes, features, spawning, dimensions, sky lighting
- [Scripts, forms and dialogue](docs/scripts.md): script API, events, debugger, game tests
- [Packs, manifests and settings](docs/packs.md)

## Contributing

Build with Java 25 or newer:

```
./gradlew build
```

Jars land in `versions/<minecraft>/build/libs/`. [AGENTS.md](AGENTS.md) covers the build, the tests
and the conventions.

No textures, sounds, models or text from any pack are in this repository. Bring your own `.mcaddon`.

## How Bedrock's behaviour is learnt

Most of Bedbug follows what Mojang publishes: the JSON schemas, the documentation and the vanilla
packs in `bedrock-samples`, the script API type definitions and Microsoft Learn. Where Mojang
publishes nothing, such as the numbers Vibrant Visuals draws with, the behaviour comes from a
clean room:

1. One AI agent studies a legally owned Bedrock client and writes down how a feature behaves: its
   formulas, constants, units and order of steps, in its own words.
2. Another AI agent, which never sees the client's code, shaders or files, builds Bedbug from that
   written description alone.

No code, shader source or file from Bedrock is in this repository, and nothing in Bedbug bypasses
Bedrock's licence or DRM. Mojang's own files that the tests compare against, such as
`bedrock-samples`, are downloaded at run time and never committed.
