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

## The pair gate after groups A to K

Every group above is merged. The pair gate then fails on two pairs, and the next release waits for
them:

- **Pair 17, sunrise (5 to 17).** The top third lost red: Bedrock's large pale pink clouds stand
  where Bedbug now shows fewer, smaller clouds lit a dull grey mauve. Two merged changes meet there:
  the cloud grid (64), which moves where the clouds stand, and the dusk handover (61.4, 61.5), which
  fades the sun over its last five degrees above the horizon and so dims the clouds' light. Taking
  the render distance edge out of the air's fade changed nothing. A Bedrock reading at the pair's
  time should log the directional light's lux and colour and the cloud colour, and say where
  Bedrock's cloud clock stands, so cloud placement can be held equal.
- **Pair 16, rain (20 to 25).** The top third lost red and green (Java less Bedrock -25/-15/+18,
  was -14/-6/+24), while the middle and low thirds came much closer. Likely the same cloud and
  light changes under the rain sky.

Fourteen pairs came closer, among them the add-on fog (32 to 8), the sunset forest (19 to 3), snow
(21 to 5), the aquifer shaft (13 to 5) and the dense fog (12 to 4).

## Owner feedback to look at

- **The block crack has an odd light colour under Vibrant Visuals.** Check how the crack overlay
  (`gbuffers_damagedblock` in Iris) is drawn against Bedrock's, which draws the crack through its
  own pass.
- **Fire on the player draws black and white and opaque.** The burning overlay (Java's fire layer on
  an entity, and the first person fire overlay) loses its alpha and colour in the pack.
- **Torches cast no shadows.** Bedrock on PC draws no point light shadows, so this is parity. If
  added, it is an extra feature behind its own option, off by default.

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
