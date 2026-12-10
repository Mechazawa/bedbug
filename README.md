# Bedbug

Play Bedrock add-ons in Minecraft Java Edition. Drop a `.mcaddon` onto the game window, or into
`addons/`, and Bedbug loads its entities, items, blocks, scripts and world generation.

## Install

You need Fabric Loader and Fabric API.

1. Put the Bedbug jar in `mods/`.
2. Put your add-ons in `addons/`. `.mcaddon`, `.mcpack` and unpacked pack folders all work.
   You can also drag them onto the game window on the title screen, the world list or an
   **Add-Ons** screen. Bedbug asks first, then installs them without a restart. See
   [Installing by dropping files](docs/packs.md#installing-by-dropping-files).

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

No add-on of your own? Each [release](https://github.com/Mechazawa/bedbug/releases) carries
two to start with: `bedbug-showcase.mcaddon` and `bedbug-test-addon.mcaddon`. Drop one onto the
game window, or put it in `addons/`.
See [Example add-ons](docs/packs.md#example-add-ons).

## Servers and LAN

Install Bedbug on the server and on every client. Put the add-ons in the server's `addons/` only.

A joining client gets the server's add-ons during the join, with no restart, and plays with exactly
those for the visit. Its own add-ons come back when it leaves. A world opened to LAN gives its
add-ons to guests the same way. See [Servers and LAN](docs/servers.md) for limits and server
administration.

## In game

- **Add-Ons**, on the pause menu or on Bedbug's Mod Menu screen, lists the loaded add-ons with
  name, version, authors, description, packs and whether each is active. Each world keeps its own
  list of add-ons (see [Add-ons per world](docs/packs.md#add-ons-per-world)), and an add-on is
  inactive while you visit a server that does not have it. Create World (on the **More** tab) and
  Edit World also have an **Add-Ons** button, where you turn each add-on on or off for that world,
  and **Bedrock behaviour for vanilla** (off by default), which lets vanilla mobs act as in Bedrock.
  - **Settings** opens the add-on's own settings. See [Pack settings](docs/packs.md#pack-settings).
  - **Compatibility** says first whether the add-on works, then what is ignored, grouped by what you
    notice (looks, sounds, behaviour, world, commands). **Show details** lists the raw names. A
    script that did not start or stopped with an error also shows in red on the add-on's row.
- Bedbug's own options are under **Options > Video Settings**. With Sodium, they are on the
  **Bedrock Add-ons** page of Sodium's video settings. From 26.1 they are also on the Mod Menu
  screen.
  - **Paper Doll** (off by default) draws the player at the top left while sneaking, swimming,
    flying, gliding or riding, as Bedrock does. `mcaddon.paperDoll` in `options.txt`.
  - **Vibrant Visuals** (each off by default, 26 and later): **Colour Grading** draws a resource
    pack's colour grading with Bedrock's exposure and tone mapping, **Sky Scattering** paints the overworld sky from its `atmospherics/` and
    `lighting/` files, **Volumetric Fog** draws a fog's `volumetric` air, **Water** tints and dims the
    view under water from its `water/` files (with Fabulous graphics, also the floor under a water
    surface), and **PBR** lights add-on entities by their normal, roughness, metalness and emissive
    maps without a shader pack. With [Iris](https://modrinth.com/mod/iris), Bedbug installs the
    **Bedbug Vibrant** shader pack, which also draws **Sun Shadows** with light shafts, **Point
    Lights** from the blocks that shed light, water seen
    from above with its waves and caustics, PBR on blocks, **Reflections** (Off, Screen space,
    Ray traced) and **Shadow Texels per Block** (4 to 64, 16 by default, for add-ons that state no
    size, or for all with **Override Add-on Shadow Texel Size**). See [Rendering](docs/rendering.md).
- `/mcaddon` gives one line per add-on in chat, such as `Villager News 1.0.4: works, 2 notes`, with a
  **[Details]** link that opens its Compatibility screen. It needs operator permission (level 2).
- `/mcaddon packs full`, `/mcaddon entities full` and `/mcaddon scripts full` (or the same commands on
  the server console) print the whole text: what loaded, and what each pack asked for that Bedbug
  does not do.

Bedrock commands run through `/bedrock`, for example `/bedrock camera @s set minecraft:free`. See
[Commands](docs/commands.md).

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
it is told. Run the censuses for current figures.

## What does not work

- 4 of Bedrock's 29 feature types.
- Worldgen on 1.20.1, and pack dimensions before 26.
- Bedrock's own screens changed through `ui/` files. Forms, the HUD title and hiding HUD pieces work.
- A simulated player in a game test cannot use build mode.
- Education Edition content (chemistry, the material reducer, the camera item). It is out of scope.
- Touch controls, the Bedrock Editor and marketplace commands.
- Vibrant Visuals sun shadows, light shafts, waves, caustics and PBR on blocks need Iris with the
  Bedbug Vibrant shader pack, which Bedbug installs. Without it, water seen from above needs Fabulous
  graphics. Sky scattering, volumetric fog, water and entity PBR work without it. Each is behind an
  option that is off by default.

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
