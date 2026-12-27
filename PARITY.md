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

- **The fire box's decided details (84.2).** Corners at 1.0 blocks rather than 0.99, the texture's u
  running left to right as seen from the eye, and the fire hidden where Iris's hand depth band holds
  the hand rather than by a real depth test.

## Open questions for the Bedrock research

- **The caustics (94).** The texture matches most of Bedrock's measures. Still apart: its slow swell
  turns over more weakly half a loop on (envelope correlation -.31 at lag 32 against -.44), and its
  largest bright pieces peak brighter (172 levels against 148).
- **The open ledger rows.** Of 648 rows, 529 are known, 106 partial and 13 unknown. Ten rules Bedbug
  decided itself have no Bedrock reading behind them yet (116.7).

## Differences Java and Iris cannot remove

These stay close approximations. Do not spend time on them unless the platform changes.

- Bedrock shadows a point light with a cube shadow atlas holding the real shapes of opaque and
  alpha tested blocks and of entities (115.3). Bedbug walks a grid of whole solid blocks, in the air
  (88.7) and under Point Lights+, so a slab or a fence stops light as a whole block and cutout blocks
  and entities stop none.
- Iris gives a pack one shadow map, where Bedrock draws up to four cascades.
- The volumetric air is marched per pixel each frame, where Bedrock keeps a volume of depth slices and
  blends it over frames.
- Each edition places its own trees and grass, so a pair over generated land compares trees as well
  as light. Pair 04 is excluded from the gate for that reason.
- Java draws its own cloud mesh.

## Left out on purpose

- Bedrock's ray traced mode, beyond the voxel reflections Bedbug has.
