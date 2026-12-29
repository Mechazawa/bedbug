# Bedbug

[![Modrinth](https://img.shields.io/modrinth/dt/bedbug?logo=modrinth&label=Modrinth)](https://modrinth.com/mod/bedbug) [![CurseForge](https://img.shields.io/curseforge/dt/1876063?logo=curseforge&label=CurseForge)](https://www.curseforge.com/minecraft/mc-mods/bedbug) [![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/Mechazawa/bedbug/badge)](https://scorecard.dev/viewer/?uri=github.com/Mechazawa/bedbug) [![OpenSSF Best Practices](https://www.bestpractices.dev/projects/18190/badge)](https://www.bestpractices.dev/projects/18190)

**Bedrock add-ons and Vibrant Visuals, in Java Edition.**

![Bedbugs and lumen moths from the Bedbug Showcase add-on on a quilt under cherry trees at sunset](docs/images/hero.jpg)

Bedbug is a Fabric mod that brings Bedrock Edition to Minecraft Java Edition. Drag a `.mcaddon`
onto the game window and its mobs, items, blocks, scripts and world generation are in your game,
with nothing to convert by hand and no restart. Set **Graphics Mode** to **Vibrant Visuals** and Java draws
Bedrock's light, water, fog, shadows and sky, matched against pictures from Bedrock itself.

Almost all of Bedrock's add-on format works. Each add-on's **Compatibility** screen says what it does not
get. See [How much of Bedrock works](#how-much-of-bedrock-works).

Use it in any modpack, video or server. Bedbug is under the MIT license.

## What Bedbug does

### Bedrock add-ons

- **Mobs** with their own models, animations and render controllers, and the behavior their files
  describe.
- **Items and blocks** with their components, states, models and icons, and the recipes, loot tables
  and trade tables of the pack.
- **Scripts** written for `@minecraft/server`, `@minecraft/server-ui` and the other script modules.
  Bedbug offers every name that Mojang publishes for them.
- **Forms and NPC dialogue** open as screens in the game.
- **World generation**: biomes with their own surface, features, trees, structures, spawn rules and
  dimensions.
- **Particles, sounds, fogs, camera presets and Molang**, the language that packs animate with.

| | |
| --- | --- |
| ![Bedbugs and lumen moths with their own models and animations](docs/images/mobs.jpg) | ![The Bedbug Field Guide form that the showcase's script opens](docs/images/form.jpg) |

### Bedrock's Vibrant Visuals

Vibrant Visuals is a graphics mode next to Java's own, with Bedrock's quality settings. It is
**Classic** by default, so the game looks like Java until you choose it.

- **Volumetric fog**, with light shafts through the air.
- **Water** as Bedrock draws it: how it tints what you see through it, waves, caustics on the floor,
  and sunlight through the water.
- **Sun shadows**, with the shadows of the clouds.
- **PBR materials**: normal maps, metal, roughness and glow, from add-on texture sets, Java resource
  packs and Bedrock's own block materials.
- **Reflections** of the sky and of what is on screen. Bedbug adds a **Ray Traced** level of its own,
  beyond Bedrock's: it traces the blocks round you, so water and metal also reflect what is off screen.
- **Point lights** from torches, candles, lanterns, end rods and sea pickles, with their soul, redstone and copper kinds. **Point Lights+** also
  lets solid blocks cast their shadows.
- **Color grading** with Bedrock's auto exposure and tone mapping.
- Bedrock's **sky scattering**, with its sunsets and glow round the sun.

Color grading and sky scattering work on their own. The other parts need
[Iris](https://modrinth.com/mod/iris): Bedbug installs its own shader pack, **Bedbug Vibrant**, and
has Iris use it when you choose Vibrant Visuals. Bedrock's own visual files are Mojang's, so Bedbug
asks before it downloads them from Mojang's public repository. See
[Vibrant Visuals settings](#vibrant-visuals-settings).

Each picture below shows one scene in both editions. The left half is Bedrock with Vibrant
Visuals. The right half is Java with Bedbug, Iris, Bedrock's downloaded files and every Vibrant
Visuals setting on. Both worlds have the same seed, and each picture has the same place, time and
camera angle. Each edition places its own trees and grass, so those differ.

![A pool reflecting a red and white wall in Bedrock on the left and in Java with Bedbug on the right](docs/images/vv-reflections.jpg)

![Under water in a flooded room with caustics on the floor in Bedrock on the left and in Java with Bedbug on the right](docs/images/vv-water.jpg)

![Copper, gold, diamond and glowing blocks in a low sun in Bedrock on the left and in Java with Bedbug on the right](docs/images/vv-materials.jpg)

### Bedrock behavior

- An add-on's mobs act by Bedrock's rules: AI goals, movement, breeding, taming, riding, trading,
  sensors and events. Where Mojang publishes no rule, Bedbug takes it from the Bedrock client. See
  [How Bedrock's behavior is learned](#how-bedrocks-behavior-is-learned).
- Scripts see the game's own mobs, items and blocks by Bedrock's ids and events. For example, a
  script sees a Java villager as `minecraft:villager_v2`.
- Vanilla mobs keep Java's rules. **Bedrock behavior for vanilla**, off by default, lets them act
  as in Bedrock in each world where you turn it on.

### Bedrock commands

`/bedrock` runs a line in Bedrock's command dialect: `camera`, `fog`, `hud`, `inputpermission`,
`controlscheme`, `aimassist`, `music`, `dialogue`, `structure`, `tickingarea`, `ride`, `summon` and
more. An add-on's functions use the same dialect. A command that an add-on's script registers has
its own name, such as `/vn:menu`. See [Commands](docs/commands.md).

### Servers, worlds and the Add-Ons screen

- **A server gives its add-ons to each player who joins.** The player installs only the mod. A world
  opened to LAN does the same.
- **Each world has its own add-on list**, as in Bedrock. A saved world never takes a new add-on by
  itself.
- **Each add-on has a Compatibility screen.** It says first whether the add-on works, then what
  Bedbug ignores.
- **Two add-ons come with Bedbug**: the Bedbug Showcase and the Vibrant Visuals Tour. See
  [Try it](#try-it).

## Install

You need Fabric Loader and Fabric API. [Iris](https://modrinth.com/mod/iris) is recommended: Vibrant
Visuals uses it for fog, shadows, lights, water, PBR and reflections.

1. Download the Bedbug jar for your Minecraft version from
   [Modrinth](https://modrinth.com/mod/bedbug),
   [CurseForge](https://www.curseforge.com/minecraft/mc-mods/bedbug) or the
   [GitHub releases](https://github.com/Mechazawa/bedbug/releases), and put it in `mods/`.
2. Start the game.
3. Drag your add-ons onto the game window on the title screen, the world list or an **Add-Ons**
   screen. Bedbug shows what each file does, then installs on **Install**, with no restart. See
   [Installing by dropping files](docs/packs.md#installing-by-dropping-files).
4. To play the add-on in a new world, open **Create World**, then the **More** tab, then
   **Add-Ons...**. The add-on is on by default. The two add-ons that come with Bedbug, the Bedbug Showcase and the Vibrant Visuals Tour, are off
   by default. Turn them on in the same place.
5. To play it in a saved world, open the world. Bedbug asks which new add-ons the world uses. Choose
   them, then press **Open World**.

Sodium and Mod Menu are optional. Bedbug's settings are in **Options > Video Settings**.

![The install screen with a card for the dropped Bedbug Showcase add-on](docs/images/install-card.jpg)

To remove an add-on, open **Add-Ons...** beside the search box of the world list, open its row and press
**Remove**. See [Removing an add-on](docs/packs.md#removing-an-add-on).

You can also put add-ons in `addons/` before you start the game. `.mcaddon`, `.mcpack` and unpacked
pack folders all work.

```
.minecraft/
  mods/bedbug-<version>+<minecraft>.jar
  addons/My Add-On.mcaddon
```

Bedbug caches converted packs in `.mcaddon/`. Deleting that folder costs one slower start.

| Minecraft | Java | Iris (tested with) | Status |
| --- | --- | --- | --- |
| 26.4 | 25 | 1.12.4 | Supported |
| 26.3 | 25 | 1.12.3 | Supported |
| 26.2 | 25 | 1.11.4 | Supported |
| 26.1.2 | 25 | 1.11.4 | Supported |
| 1.21.1 | 21 | - | Source only, with no released jar and no new work for now |
| 1.20.1 | 21 | - | Source only, with no released jar and no new work for now |

Each version has its own jar.

### Faster Vibrant Visuals (26.3)

On 26.3, set **Video Settings > Graphics API** to **Prefer Vulkan** and restart the game. If you use Iris,
you need Iris 1.12 or newer for this. 26.4 uses Vulkan already. On 26.2, keep OpenGL if you use Iris.

## Try it

Bedbug comes with two add-ons: the **Bedbug Showcase** and the **Vibrant Visuals Tour**. The first
start puts both in `addons/`. They are off in new worlds: switch them on in **Create World**,
on the **More** tab, with the **Add-Ons...** button. If you delete one, Bedbug does not put it back. Each
[release](https://github.com/Mechazawa/bedbug/releases) also carries them as separate files, with
`bedbug-test-addon.mcaddon`. See [Example add-ons](docs/packs.md#example-add-ons).

- The **Bedbug Showcase** has two mobs, blocks, items, particles, a biome with its own fog and
  color grade, a camera preset, a script that opens a form, and an NPC dialogue.
- The **Vibrant Visuals Tour** gives you a guide book that takes you to a stage for each effect: sun
  shadows, the sky, clouds, light shafts, fog, water, reflections, materials, block lights, a cave
  exit, rain and snow. The tour works in Bedrock too, so you can compare the two editions.

The tour changes the world it runs in. It builds stages far from spawn that stay in the world, it loads
chunks there, and it changes the time and the weather. Use it only in a new world that you do not mind
changing. Do not use it in a world that you want to keep as it is. The guide book asks you to confirm
before it builds the first stage in a world.

![The tour's light shafts stage on the left and its guide book menu on the right](docs/images/tour.jpg)

## Servers and LAN

Install Bedbug on the server and on every client. Put the add-ons in the server's `addons/` only.
A client joins a server whose Bedbug speaks the same join protocol, which releases change only
when what the two exchange changes. The changelog says when.

A joining client gets the server's add-ons during the join, with no restart, and plays with exactly
those for the visit. Its own add-ons come back when it leaves. A world opened to LAN gives its
add-ons to guests the same way. See [Servers and LAN](docs/servers.md) for limits and server
administration.

## In game

- **Add-Ons...**, beside the search box of the world list, in the pause menu or on Bedbug's Mod Menu
  screen, lists the loaded add-ons. Each row has the add-on's own **Settings** and its **Compatibility** screen, which says first whether
  the add-on works, then what is ignored, grouped by what you notice. **Show details** lists the raw
  names. A script that did not start or stopped with an error shows in red on the add-on's row.
- Each world keeps its own list of add-ons. Create World (on the **More** tab), Edit World and the
  pause menu of a single player world have an **Add-Ons...** button, where you turn each add-on on or
  off for that world. In the pause menu, **Reopen World** applies the change at once. See
  [Add-ons per world](docs/packs.md#add-ons-per-world).
- **Bedrock behavior for vanilla** (off by default, on the same screen) lets vanilla mobs act as
  in Bedrock where Bedbug knows a difference. Today that is one thing: a cured zombie villager keeps
  its job.
- `/mcaddon` gives one line per add-on in chat, such as `My Add-On 1.0.4: works, 2 differences`, with a
  **[Details]** link to its Compatibility screen. It needs operator permission (level 2).
- Bedrock commands run through `/bedrock`, for example `/bedrock camera @s set minecraft:free`.
  See [Commands](docs/commands.md).
- Bedbug's own options, such as the **Paper Doll**, are under **Options > Video Settings**, on the
  **Display** page of Sodium's video settings, and on the Mod Menu screen. See
  [Paper doll](docs/rendering.md#paper-doll).

| | |
| --- | --- |
| ![The Add-Ons screen in the pause menu of a world, with the Bedbug Showcase and the Vibrant Visuals Tour on](docs/images/addons-screen.jpg) | ![An NPC dialogue with a bedbug, opened by the showcase](docs/images/dialogue.jpg) |
| ![The settings the Bedbug Showcase declares](docs/images/pack-settings.jpg) | ![The showcase's items in their own creative tab](docs/images/items.jpg) |

![The player's own view on the left and the showcase's camera preset on the right](docs/images/camera-preset.jpg)

![The showcase's own biome at sunset, with its straw-colored grass and fog, and one bedbug in it](docs/images/biome.jpg)

## Vibrant Visuals settings

Bedrock's Vibrant Visuals settings are under **Options > Video Settings** (26 and later), on the
**Vibrant Visuals** page of Sodium's video settings, and on the Mod Menu screen. Set **Graphics
Mode** to **Vibrant Visuals** to turn them on. It is **Classic** by default.

- **Preferences** (Performance, Visuals, Custom) sets the quality settings below the way Bedrock
  does on a fast computer.
- **Shadow Quality**, **Block Light Quality** (Standard, Volumetric Lights, Point Lights, Point Lights+),
  **Volumetric Fog Quality** and **Reflections** take Bedrock's levels.
- Without a shader pack Bedbug draws **Color Grading** with Bedrock's exposure and tone mapping and
  **Sky Scattering**. These parts, **Water** and **PBR Shading** can be turned off one by one under
  **Advanced**.
- With [Iris](https://modrinth.com/mod/iris), Bedbug installs the **Bedbug Vibrant** shader pack
  and has Iris use it when you choose Vibrant Visuals. If Iris already uses another pack, Bedbug
  asks first, and **Classic** puts that pack back. The settings that need Bedbug Vibrant are grayed
  out until Iris uses it, and **Use Bedbug Vibrant** switches to it.
- Vibrant Visuals runs faster with the game's **Graphics API** on **Prefer Vulkan**. On 26.3 this
  needs Iris 1.12 or newer, or no Iris. 26.4 uses Vulkan by default. While the game draws with
  OpenGL, the **Graphics Mode** tooltip says so.

![Candles on an altar between two stone posts, under Point Lights on the left and under Point Lights+ on the right, where the posts shade the walls and the light spills up between them](docs/images/point-lights-plus.jpg)

![The showcase biome's color grade, off on the left and on on the right](docs/images/colour-grading.jpg)

### Bedrock's visual files

Vibrant Visuals needs Bedrock's own files, which Bedbug cannot include because they are Mojang's.
Without them it looks almost like Java. The first time you start the game with Iris, or choose
Vibrant Visuals, Bedbug asks whether it may download them from Mojang's public
[bedrock-samples](https://github.com/Mojang/bedrock-samples) repository on GitHub:

- the water, sky, lighting, color grading and fog files, about 0.24 MB
- the block materials that the Bedbug Vibrant shader pack lights the game's own blocks with, one
  archive of about 170 MB, downloaded once

Nothing is downloaded until you agree. A screen shows the progress, and you can play while it
downloads. An add-on's own files replace Mojang's. **Advanced > Download Default Visuals** and
**Download Block Materials** change your answer later.

| | |
| --- | --- |
| ![Bedbug asking whether it may download Mojang's visual files](docs/images/download-consent.jpg) | ![The progress of the block materials download](docs/images/download-progress.jpg) |

See [Rendering](docs/rendering.md) for what each option draws.

## What does not work

- 4 of Bedrock's 29 feature types.
- Worldgen on 1.20.1, and pack dimensions before 26.
- Bedrock's own screens changed through `ui/` files. Forms, the HUD title and hiding HUD pieces work.
- A simulated player in a game test cannot use build mode.
- Education Edition content (chemistry, the material reducer, the camera item). It is out of scope.
- Touch controls, the Bedrock Editor and marketplace commands.
- Vibrant Visuals volumetric fog, sun shadows, light shafts, block lights, water, waves, caustics,
  PBR and reflections need Iris with the Bedbug Vibrant shader pack, which Bedbug installs and selects
  for you. Color grading and sky scattering work without it. Vibrant Visuals is off until you choose it.

Each detail page lists its own limits.

## Details

- [Servers and LAN](docs/servers.md): the join hand-over, refusals, administration commands
- [Commands and functions](docs/commands.md): `/bedrock`, functions, selectors, camera, HUD, game
  rules
- [Entities](docs/entities.md): components, behaviors, riding, damage, the player definition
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

## How Bedrock's behavior is learned

Most of Bedbug follows what Mojang publishes: the JSON schemas, the documentation and the vanilla
packs in `bedrock-samples`, the script API type definitions and Microsoft Learn. Where Mojang
publishes nothing, such as the numbers Vibrant Visuals draws with, the behavior comes from a
clean room:

1. One AI agent studies a legally owned Bedrock client and writes down how a feature behaves: its
   formulas, constants, units and order of steps, in its own words.
2. Another AI agent, which never sees the client's code, shaders or files, builds Bedbug from that
   written description alone.

No code, shader source or file from Bedrock is in this repository, and nothing in Bedbug bypasses
Bedrock's license or DRM. Mojang's own files that the tests compare against, such as
`bedrock-samples`, are downloaded at run time and never committed.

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

## Verifying a download

Every file on a GitHub release from 1.8.10 on is signed by the release workflow that built it, through
[GitHub artifact attestations](https://docs.github.com/en/actions/concepts/security/artifact-attestations).
A jar from Modrinth or CurseForge is the same file, so the same check works on it. With the
[GitHub CLI](https://cli.github.com/), run the commands below. The examples use Bedbug 1.13.0 for
Minecraft 26.2. Write the version and the file name of your download in their place.

```bash
gh attestation verify bedbug-1.13.0+26.2.jar --repo Mechazawa/bedbug \
  --signer-workflow Mechazawa/bedbug/.github/workflows/release.yml
```

The release also carries `SHA256SUMS`, over every file on it, and a CycloneDX software bill of
materials (SBOM) for each jar, `bedbug-<version>.cdx.json`, which lists the libraries the jar carries.
Check the files you downloaded against the sums, and check the sums file itself:

```bash
sha256sum -c --ignore-missing SHA256SUMS
gh attestation verify SHA256SUMS --repo Mechazawa/bedbug
```

To check that a jar's SBOM was attested for that jar:

```bash
gh attestation verify bedbug-1.13.0+26.2.jar --repo Mechazawa/bedbug \
  --predicate-type https://cyclonedx.org/bom
```

## Rebuild a release

A release jar can be built again from its tag, byte for byte, on any Linux or macOS machine. You
need git, Python 3 and a JDK 25 or newer (the release workflow uses Eclipse Temurin 25, and a local
build with OpenJDK 27 gives the same bytes). Gradle downloads everything else, and checks each
download against `gradle/verification-metadata.xml`. The example rebuilds 1.13.0. Write the version
you want in its place.

```bash
git clone https://github.com/Mechazawa/bedbug.git && cd bedbug
git checkout v1.13.0
./gradlew -Pmod.version=1.13.0 :26.1.2:assemble :26.2:assemble :26.3:assemble :26.4:assemble
cp versions/*/build/libs/*.jar .
gh release download v1.13.0 --repo Mechazawa/bedbug --pattern SHA256SUMS
sha256sum -c --ignore-missing SHA256SUMS
```

`sha256sum` then says OK for each of the four jars. `-Pmod.version` is the tag without its `v`, as
the release workflow passes it.
