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
  about 10 percent, and so does every stage of the post chain at the crown edge texels of 87.5: fed
  Bedrock's own values, Bedbug's local exposure, grade and tone mapper give Bedrock's numbers and its
  back buffer exactly. Read in a frame of 1060 by 689 over the leaves at sky 14.5 to 15, Bedbug's
  scene light (0.068, 0.129, 0.029) is Bedrock's (0.073, 0.127, 0.031) at 709,248, its local exposure
  base -2.75 against -2.49, its bloom (0.037, 0.057, 0.077) against (0.039, 0.059, 0.067) and
  (0.040, 0.057, 0.071), and its saturation into the grade 0.54 against 0.57 and 0.45. Two inputs
  differ a little: the frame average is 1.61 against 1.46, and the bloom's blue stands 8 to 14 percent
  over Bedrock's. Together they take 1 to 2 bytes off. Bedbug's bin means, (30, 39, 26) at sky 14.5
  to 15 and (28, 35, 23) at 14 to 14.5, still stand under Bedrock's (33, 46, 26) and (32, 40, 25),
  whose bin means are brighter and greener than its own crown edge texels. Deciding this needs a
  Bedrock reading of the same bins, not single texels: per sky byte bin of 87.1, the mean scene light
  (3448), local exposure factor, bloom, value into the grade, back buffer and albedo byte over the
  down-facing leaf pixels, and the mean scene light of the sky pixels in the top third and in the rest
  of each frame (Bedbug: (0.77, 1.20, 2.05) and (1.36, 1.80, 2.93) under, (1.16, 1.75, 2.97) and
  (4.69, 3.29, 3.65) from the side).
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
- **Weather (63).** The occlusion map's block light reaching rain and snow is not drawn.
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
  Medium's 0.25. Whether Bedrock also draws the first person player into its cascades is not read.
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
