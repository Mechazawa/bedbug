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
| F | The water surface and translucent blocks: water biome cells of 16 blocks, the forward lighting of 54 and 76 | `gbuffers_water.fsh`, `water_biomes.glsl`, `WaterBiomes` | none (in progress, branch `water55`) |
| H | The sky programs: the sun, the moon, the stars, the End sky and the End flash (56, 74) | `gbuffers_skytextured.fsh`, `gbuffers_skybasic.fsh`, `EndFlash` | none (in progress, branch `sky56`) |
| J | The look of water from below: the caustics pattern's cell size and broken shape (Bedbug draws its own caustics texture, fitted to Bedrock's brightness spread only, 19.4), and the surface's streaks seen from below (33.5 to 33.8) | `tools/caustics/build.py`, `textures/misc/caustics.png`, `gbuffers_water.fsh`, `composite.fsh` | none (in progress, branch `caustics19`) |
| K | The air fades where the distance fog has taken over: each step's in-scatter and extinction times (1 - fog factor) (81, 18.1). This is why Bedrock keeps pair 22's sky clear | `composite.fsh` air march, `Volumetric` | none (in progress, branch `airfade81`) |

## Open questions for the Bedrock research

- **Bedrock's fog eases in slowly.** About 1 % a frame, so the hidden game at about one frame a
  second takes minutes to settle (81). A Bedrock pair with an add-on fog has to wait that long before
  it is shot; pair 22's Bedrock picture should be taken again.
- **Subsurface scattering (52.3).** Whether point lights apply the wrap or the back term, whether the
  light through a block takes the shadow's taps, and whether translucent blocks (ice, glass) read the
  subsurface share.
- **The water fog (71.4, 71.8).** The second depth factor `f2` is left out, the water fog does not
  follow its target while in water, entering water does not start from the transition's start colour,
  and the transition clock counts game time where Bedrock counts real time.
- **The sky probe (67).** Clouds and stars are not drawn into the probe, and the moon's core is lit
  evenly because Bedrock's moon texture was not read.
- **The clouds (64.7).** Java's cloud picture matches Bedrock's in its count of cloudy texels and is
  taken as the same picture; it was not compared texel by texel. Java's cloud range option still
  decides how far the clouds reach.
- **Materials (53.6, 53.14, 66.9).** The heightmap strength and the edge map form are not drawn,
  because what words 13 and 15 hold and which texture sets carry the edge flag are open. Which vanilla
  blocks have no texture set is open, so only add-on blocks are lit with world up.
- **Weather (63).** The occlusion map's block light reaching rain and snow is not drawn, and the
  motes' layers move a whole tick at a time with no blend between ticks.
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
