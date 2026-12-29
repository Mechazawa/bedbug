**Bedrock add-ons and Vibrant Visuals, in Java Edition.**

Bedbug brings Bedrock Edition to Minecraft Java Edition. Drag a `.mcaddon` onto the game window, press **Install**, and its mobs, items, blocks, scripts and world generation are in your game. You do not convert the pack, and you do not restart. Set **Graphics Mode** to **Vibrant Visuals**, and Java draws Bedrock's light, water, fog, shadows and sky, matched against pictures from Bedrock itself.

![Bedbugs and lumen moths from the Bedbug Showcase add-on on a quilt under cherry trees at sunset](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/hero.jpg)

- **Bedrock add-ons**: mobs, items, blocks, scripts, forms, NPC dialogue and world generation.
- **Bedrock's Vibrant Visuals**: volumetric fog, water, sun and cloud shadows, PBR materials, reflections, color grading and sky scattering, as a graphics mode with Bedrock's quality settings.
- **Bedrock behavior**: add-on mobs act by Bedrock's AI goals and rules.
- **Bedrock commands**: `/bedrock camera`, `fog`, `hud`, `structure`, `tickingarea` and more.
- **Servers share their add-ons.** A player who joins gets the server's add-ons during the join.
- **Each world has its own add-on list**, and each add-on has a **Compatibility** screen.
- **Two add-ons come with the mod**: the Bedbug Showcase and the Vibrant Visuals Tour.

## Bedrock's Vibrant Visuals

Vibrant Visuals is a graphics mode next to Java's own. Set **Graphics Mode** to **Vibrant Visuals** in Video Settings, on the Vibrant Visuals page of Sodium's settings, or on the Mod Menu screen. It is **Classic** by default, so the game looks like Java until you choose it.

- **Volumetric fog**, with light shafts through the air.
- **Water** as Bedrock draws it: how it tints what you see through it, waves, caustics on the floor, and sunlight through the water.
- **Sun shadows**, with the shadows of the clouds.
- **PBR materials**: normal maps, metal, roughness and glow, from add-on texture sets, Java resource packs with labPBR maps, and Bedrock's own block materials.
- **Reflections** of the sky and of what is on screen. Bedbug adds a **Ray Traced** level of its own,
  beyond Bedrock's: it traces the blocks round you, so water and metal also reflect what is off screen.
- **Point lights** from torches, candles, lanterns, end rods and sea pickles, with their soul, redstone and copper kinds. **Point Lights+** also lets solid blocks cast their shadows.
- **Color grading** with Bedrock's auto exposure and tone mapping.
- Bedrock's **sky scattering**, with its sunsets and glow round the sun.

Color grading and sky scattering work on their own. The other parts need [Iris](https://www.curseforge.com/minecraft/mc-mods/irisshaders): Bedbug installs its own shader pack, **Bedbug Vibrant**, and has Iris use it when you choose Vibrant Visuals. If Iris already uses a different pack, Bedbug asks first, and **Classic** puts that pack back.

**Preferences** (Performance, Visuals, Custom) sets the quality settings as Bedrock does on a fast computer. **Shadow Quality**, **Block Light Quality**, **Volumetric Fog Quality** and **Reflections** take Bedrock's levels.

![Candles on an altar between two stone posts, under Point Lights on the left and under Point Lights+ on the right, where the posts shade the walls and the light spills up between them](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/point-lights-plus.jpg)

### Bedrock and Java, side by side

Each picture shows one scene in the two editions. The left half is Bedrock with Vibrant Visuals. The right half is Java with Bedbug, Iris, Bedrock's downloaded files and all Vibrant Visuals settings on. The two worlds have the same seed, and each picture has the same place, time and camera angle. Each edition places its own trees and grass, so those are different. The gallery has more pictures.

![A pool reflecting a red and white wall in Bedrock on the left and in Java with Bedbug on the right](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/vv-reflections.jpg)

![Under water in a flooded room with caustics on the floor in Bedrock on the left and in Java with Bedbug on the right](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/vv-water.jpg)

![Copper, gold, diamond and glowing blocks in a low sun in Bedrock on the left and in Java with Bedbug on the right](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/vv-materials.jpg)

### Bedrock's visual files

Vibrant Visuals needs Bedrock's own visual files. These are Mojang's files, so Bedbug cannot include them. Without them, the game looks almost like Java.

The first time you start the game with Iris, or choose Vibrant Visuals, Bedbug asks if it can download them from Mojang's public bedrock-samples repository on GitHub. These are data files (JSON and textures), not code:

- the water, sky, lighting, color grading and fog files, about 0.24 MB
- the block materials that the Bedbug Vibrant shader pack lights the game's blocks with, one archive of about 170 MB, downloaded one time

Bedbug downloads nothing until you agree. A screen shows the progress, and you can play while it downloads. To change your answer later, use **Advanced > Download Default Visuals** and **Download Block Materials**. An add-on's own visual files replace Mojang's.

![Bedbug asking if it can download Mojang's visual files](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/download-consent.jpg)

## Bedrock add-ons

- **Mobs** with their own models, textures and animations, and with the behavior their files describe: AI goals, movement, breeding, taming, riding, trading, sensors and events.
- **Items and blocks** with their components, states, models and icons, plus recipes, loot tables and trade tables.
- **Scripts** written for `@minecraft/server`, `@minecraft/server-ui` and the other script modules. Bedbug offers every name that Mojang publishes for these modules, up to `@minecraft/server` 2.12.
- **Forms and NPC dialogue**, as screens in the game. Packs that lay out the form screen or the HUD title through JSON UI, or hide pieces of the HUD, work too.
- **World generation**: biomes in the overworld and the nether with their own surface, features, trees, structures, spawn rules and dimensions.
- **Particles, sounds, fogs, camera presets and Molang**, the language that Bedrock packs animate and calculate with.

![Bedbugs and lumen moths with their own models and animations](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/mobs.jpg)

![The Bedbug Field Guide form that the showcase add-on's script opens](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/form.jpg)

## Bedrock behavior

- An add-on's mobs act by Bedrock's rules. Where Mojang publishes no rule, Bedbug takes it from the Bedrock client.
- Scripts see the game's own mobs, items and blocks by Bedrock's ids and events. For example, a script sees a Java villager as `minecraft:villager_v2`.
- Vanilla mobs, blocks and items keep Java's rules. A world's Add-Ons screen has **Bedrock behavior for vanilla**, off by default, for players who want Bedrock's rules where Bedbug knows a difference. At this time that is one thing: a cured zombie villager keeps its job.

## Bedrock commands

`/bedrock` runs a line in Bedrock's command dialect: `camera`, `fog`, `hud`, `inputpermission`, `controlscheme`, `aimassist`, `music`, `dialogue`, `structure`, `tickingarea`, `ride`, `summon` and more. An add-on's functions use the same dialect. A command that an add-on's script registers has its own name, such as `/vn:menu`.

![The player's own view on the left and the showcase's camera preset on the right](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/camera-preset.jpg)

## Install

1. Install Fabric Loader and Fabric API, and put the Bedbug jar in `mods/`.
2. We recommend [Iris](https://www.curseforge.com/minecraft/mc-mods/irisshaders). Vibrant Visuals uses it for fog, shadows, block lights, water, PBR and reflections.
3. Start the game.
4. Drag your add-on onto the game window on the title screen or the world list, and press **Install**.
5. To play the add-on in a new world, open **Create World**, then the **More** tab, then **Add-Ons...**. The add-on is on by default. The two add-ons that come with Bedbug are off by default. Turn them on in the same place.
6. To play it in a saved world, open the world. Bedbug asks which new add-ons the world uses. Choose them, then press **Open World**.

![The install screen with a card for the dropped Bedbug Showcase add-on](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/install-card.jpg)

You can also put add-ons in the `addons/` folder of your instance before you start the game. `.mcaddon` files, `.mcpack` files and unpacked pack folders all work.

## Faster Vibrant Visuals (26.3)

On 26.3, set **Video Settings > Graphics API** to **Prefer Vulkan** and restart the game. If you use Iris, you need Iris 1.12 or newer for this. 26.4 uses Vulkan already. On 26.2, keep OpenGL if you use Iris.

## The add-ons that come with Bedbug

The first start puts two add-ons in `addons/`:

- **Bedbug Showcase**: two mobs with their own models and animations, blocks, items, particles, a biome with its own fog and color grade, a camera preset, a script that opens a form, and an NPC dialogue.
- **Vibrant Visuals Tour**: a guide book with a menu of 14 scenes: sun shadows, the sky at noon, at sunset and at night, light shafts, dense fog, water from above and under water, reflections, materials, block lights, a cave exit, rain and snow. The tour builds each scene on a stage of its own, far from spawn. It works in Bedrock too, so you can compare the two editions.

Both are off in new worlds. Turn them on in Create World, on the **More** tab, with the **Add-Ons...** button. If you delete one from `addons/`, Bedbug does not put it back.

**The tour changes the world it runs in.** Its stages stay in the world, it loads chunks, and it changes the time and the weather. Use it only in a new world that you do not mind changing. The guide book asks you to confirm before it builds the first stage.

![The tour's light shafts stage on the left and its guide book menu on the right](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/tour.jpg)

## Servers and LAN

Install Bedbug on the server and on every client. Put the add-ons on the server only. A player who joins gets them during the join, with no restart, and plays with the server's add-ons for that visit. The player's own add-ons come back when the player leaves. A world opened to LAN works the same way.

## In game

- Drag an add-on onto the title screen, the world list or an **Add-Ons** screen. Bedbug shows a card for each file with its icon, name and version, and says what the install does. Then you press **Install** or **Cancel**.
- **Add-Ons...**, beside the search box of the world list, in the pause menu or on Bedbug's Mod Menu screen, lists every loaded add-on with its icon, version, packs and its own settings.
- **Compatibility**, on each add-on, says first whether the add-on works. Then it lists what Bedbug ignores, grouped by what you notice: looks, sounds, behavior, world and commands. A script that did not start, or that stopped with an error, shows in red on the add-on's row.
- `/mcaddon` gives one chat line for each add-on, with a **[Details]** link to its Compatibility screen.
- Each world has its own add-on list. Turn add-ons on or off in Create World, on the **More** tab, in Edit World, or in the pause menu of a single player world. If you turn an add-on off, its blocks, mobs and items go out of that world.
- A saved world never gets a new add-on by itself. The first time it meets one, it asks you.
- Add-on packs stay out of Java's Resource Packs and Data Packs screens.
- Bedbug's own options, such as the **Paper Doll**, are in Video Settings, in Sodium's settings and on the Mod Menu screen.

![The Add-Ons screen in the pause menu of a world, with the Bedbug Showcase and the Vibrant Visuals Tour on](https://raw.githubusercontent.com/Mechazawa/bedbug/master/docs/images/addons-screen.jpg)

## Versions

Minecraft 26.1.2, 26.2, 26.3 and 26.4, with Fabric Loader and Fabric API. Iris is optional.

## Can I use this in a modpack, a video or a server?

Yes. Put Bedbug in any modpack, show it in videos and streams, and run it on any server, public or private. You do not need to ask. Bedbug is under the MIT license.

The add-ons you play with belong to their own authors. Before you put someone else's add-on into a modpack, check its license or ask its author.

## What does not work

- Bedrock features with no counterpart in Java: the Bedrock Editor, the marketplace and touch controls.
- Education Edition content. It is out of scope.
- Packs that change Bedrock's own screens through `ui/` files, such as the inventory, the chest or the pause menu. Forms, the HUD title and hiding HUD pieces work.
- 4 of Bedrock's 29 world generation feature types.
- Volumetric fog, sun shadows, light shafts, block lights, water, waves, caustics, PBR and reflections without Iris. They need the Bedbug Vibrant shader pack.

Some add-ons use a part of Bedrock that Bedbug does not do. The Compatibility screen and `/mcaddon` name each such part for each add-on, so you always know what an add-on does not get.

## How Bedbug learns Bedrock's behavior

Bedbug follows what Mojang publishes. Where Mojang publishes nothing, the behavior comes from a clean room: one AI agent studies a legally owned Bedrock client and writes down how a feature behaves, in its own words. A different agent, which never sees the client's code, shaders or files, builds Bedbug from that description. No code, shader or file from Bedrock is in Bedbug.

## Verifying a download

Each jar is signed by the GitHub workflow that built it, from 1.8.10 on. With the GitHub CLI (`gh`) installed, check the jar you downloaded. The example uses Bedbug 1.13.0 for Minecraft 26.2: write the file name of your download in its place.

```bash
gh attestation verify bedbug-1.13.0+26.2.jar --repo Mechazawa/bedbug --signer-workflow Mechazawa/bedbug/.github/workflows/release.yml
```

The GitHub release of each version also carries `SHA256SUMS` over its files and a CycloneDX software bill of materials for each jar. Check a file against the sums with `sha256sum -c --ignore-missing SHA256SUMS`, and the sums file itself with `gh attestation verify SHA256SUMS --repo Mechazawa/bedbug`.

## Credits and links

Bedbug runs add-on scripts with [GraalJS](https://github.com/oracle/graaljs), which is bundled in the jar under its own license.

- Source code and issue tracker: [github.com/Mechazawa/bedbug](https://github.com/Mechazawa/bedbug)
