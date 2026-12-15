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

## Implementation groups

Groups A to K (FINDINGS-RE sections 53 to 82) are all merged. New groups go in a table here, with
the files each touches and the groups it waits for.

## The pair gate

The gate passes on every pair since each pair stands its clouds where its Bedrock picture had them
(83). Pairs 13 and 14 have no cloud clock: their pictures carry no write time and the fit is
ambiguous, so a cloud there can still move their numbers.

## Owner feedback to look at

- **Leaf undersides at dusk look grey at the edge of a lone tree's crown.** Under a dense canopy Bedbug
  matches Bedrock (85, 86). At a lone oak's crown edge every term of 87 matches in scene light within
  about 10 percent: the split sum, the probe, the sky ambient, the subsurface and the albedo. What
  stays apart is after the scene light: Bedbug's undersides leave the grade at (30, 40, 27) against
  Bedrock's (33, 46, 26), a saturation of 0.33 against 0.43, and Bedbug's frame average is 1.63 where
  Bedrock's is 1.46. A Bedrock reading of the post chain at the texels of 87.2 (the back buffer value,
  the bloom added and the local exposure base at each) decides whether the grade or the bloom greys
  them.
- **The fire box's decided details (84.2).** Corners at 1.0 blocks rather than 0.99, the texture's u
  running left to right as seen from the eye, and the fire hidden where Iris's hand depth band holds
  the hand rather than by a real depth test.
- **Point Lights+ blocks light as whole solid blocks.** Bedrock's point light shadow atlas (FINDINGS-RE
  76.3) is not read for which blocks it draws; Bedbug's walk counts the solid terrain stage only.

## Open questions for the Bedrock research

- **Bedrock's fog eases in slowly.** About 1 % a frame, so the hidden game at about one frame a
  second takes minutes to settle (81). A Bedrock pair with an add-on fog has to wait that long before
  it is shot; pair 22's Bedrock picture should be taken again.
- **Subsurface scattering (52.3).** Whether point lights apply the wrap or the back term, whether the
  light through a block takes the shadow's taps, and whether translucent blocks (ice, glass) read the
  subsurface share.
- **The water fog (71.4, 71.8).** The second depth factor `f2` is left out, as its source was not
  found, and the colour factor `m` the target is multiplied by is not identified.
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
- **Translucent blocks (54.5, 54.7).** Fog and air are laid at the nearest surface, not before the
  translucent blend; a translucent add-on block with no texture set is not lit with world up; which
  translucent blocks are tint masked is not read.
- **The fog easing (81.3).** Whether Bedrock eases the fog and air per frame or per second is open.
- **The caustics (82.5).** The texture matches Bedrock's measures, but Bedrock's dark cells read a
  little cleaner and its dashes a little brighter. Its cell interiors hold fewer exact zeros (.28
  against .37) and more power at the lowest frequencies. The bright run along the ridge needs its
  exact definition from the research side.
- **The End and the stars (74.5, 56.7).** The End's surfaces are not lit by the flash as a directional
  light, and how the star sphere turns and what the star colour is in rain are not read.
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
