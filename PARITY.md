# Vibrant Visuals parity: what is left

This file lists the work that remains before Bedbug Vibrant draws what Bedrock's Vibrant Visuals
draws. Each item names the FINDINGS-RE section it rests on. FINDINGS-RE is the clean room behaviour
spec (see "Learning what Mojang does not publish" in AGENTS.md). It and the research ledger stay on
the development machine and are never committed.

Remove an item when it is merged. Add an item when a pair or a finding shows a new gap.

## How to resume

1. Read this file, then the sections of FINDINGS-RE that an item names.
2. Give each group below to one implementer, in its own worktree, in the order the "After" column
   gives. A group touches the files its row names, so two groups that share files never run at once.
3. Merge each branch with `git merge --no-ff`, run the 26.2 checks (compileJava, compileGametestJava,
   checkstyleMain, checkstyleGametest, test) and push.
4. When every group is merged, run the pair gate (see "Releasing" in AGENTS.md), then tag.

## Implementation groups (FINDINGS-RE sections 53 to 80)

| Group | Topic | Main files | After |
|---|---|---|---|
| A | The fog stack: the fallback air's haze (71.1), the other fog stack rules of 71 | `Volumetric`, `PlayerFog`, `FogDefinition` | none (in progress, branch `fog71`) |
| B | Lighting moments: the dusk handover and the lux fades (61.4, 61.5, 80.4), no cloud shadow at night (59.6), the under-water push filters (61.3) | `LightingDefinition`, `VibrantPack`, `UnderwaterAmbient` | none (done on branch `dusk61`, not merged) |
| C | The sky probe below the horizon, with the sun, clouds and stars, and the BRDF table (67, 72); the sky in a fluid (78) | `sky_reflection.glsl`, `prepare.fsh`, `probe.glsl`, `SkyScattering` | B |
| D | The quality presets and shadows: the pair rig's presets (59.1, 59.7), the fog's cloud edge taps per preset, the cascade box builder (79) | `ShadowQuality`, `VolumetricFogQuality`, `VibrantPreferences`, `shadow.glsl` | none (done on branch `presets59`, not merged; it moves the pair gate's fog to Medium, so the baseline may move) |
| E | The composite and weather: a weather program that lights rain and snow as Bedrock does (63.7), the motes (63, 75) | `composite.fsh`, a new `gbuffers_weather`, `VibrantPack` | B |
| F | The water surface and translucent blocks: water biome cells of 16 blocks, the forward lighting of 54 and 76 | `gbuffers_water.fsh`, `water_biomes.glsl`, `WaterBiomes` | C |
| G | Materials: block materials, particles (70), the G-buffer details of 53, 65 and 66 | `BlockMaterials`, `block_materials.py`, `gbuffer_fragment.glsl`, `gbuffers_particles.fsh` | none (in progress, branch `materials65`) |
| H | The sky programs: the sun, the moon, the stars, the End sky and the End flash (56, 74) | `gbuffers_skytextured.fsh`, `gbuffers_skybasic.fsh`, `EndFlash` | B, E |
| I | The cloud grid and the cloud shadow layer (64) | the cloud renderer mixin, `shadow.glsl` | D |

## Open questions for the Bedrock research

- **Pair 22, an add-on's fog over the desert.** Bedrock keeps its sky teal under the add-on's
  volumetric air, where Bedbug lays the air over the sky (25.1) and greys it. Nothing in 53 to 80
  explains it. A live reading at least ten seconds after arriving should log the fog distances in
  force, the air's albedo and extinction, the height fog scale and bias and the phase asymmetry, and
  if the air is read, the volume behind one sky pixel.
- **Subsurface scattering (52.3).** Whether point lights apply the wrap or the back term, whether the
  light through a block takes the shadow's taps, and whether translucent blocks (ice, glass) read the
  subsurface share.
- **The shadow presets.** FINDINGS does not give Low's volumetric shadow filter scale; Bedbug uses
  Medium's 0.25. The player's own shadow in first person is not cut to Bedrock's first person box,
  so a low sun casts a longer body shadow than in Bedrock.
- **The open ledger rows.** Of 631 rows, 424 are known, 186 partial and 21 unknown. Most partial rows
  are CPU writers whose value rule is known and whose code is not fully read. Ten rules Bedbug
  decided itself still have no Bedrock reading behind them.

## Differences Java and Iris cannot remove

These stay close approximations. Do not spend time on them unless the platform changes.

- Iris gives a pack one shadow map, where Bedrock draws up to four cascades.
- The volumetric air is marched per pixel each frame, where Bedrock keeps a volume of depth slices and
  blends it over frames.
- Each edition places its own trees and grass, so a pair over generated land compares trees as well
  as light. Pair 04 is excluded from the gate for that reason.
- Java draws its own cloud mesh.

## Left out on purpose

- Subsurface scattering for point lights and for translucent blocks, until the research answers the
  questions above.
- Bedrock's ray traced mode, beyond the voxel reflections Bedbug has.
