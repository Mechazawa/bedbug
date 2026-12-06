# World generation, spawning and environment

## Biomes

- `minecraft:replace_biomes` is the only way a pack's biome generates, as in Bedrock. It places a
  biome in the overworld, and from Bedrock 1.26.0 in the nether too. It takes the share `amount` of each vanilla biome in `targets`, in patches. A higher
  `noise_frequency_scale` makes smaller patches: at 1 a patch is about 256 blocks across. Where two
  biomes replace the same target, each takes its own patches and the lower roll wins where they meet.
  The land keeps the shape of the biome it replaced.
- A pack biome with no `minecraft:replace_biomes` does not generate, as in Bedrock.
  `minecraft:overworld_generation_rules` and `minecraft:multinoise_generation_rules` are Bedrock's
  older placement and do nothing for a pack's biome in either edition.
- A pack biome never generates in the end. Bedrock's replacements name only the overworld and the
  nether, and its end is one biome.
- A converted biome starts with no carvers, features or spawns. The pack's `feature_rules/` and
  `spawn_rules/` fill it, cave carvers included. A biome with neither generates as bare terrain,
  with no caves.

A pack biome's surface builder paints the columns it replaced, in `minecraft:surface_builder` or the
older `minecraft:surface_parameters` and `minecraft:*_surface` form:

- `overworld`, `frozen_ocean` and `swamp` lay `top_material` on dry ground, `mid_material` under it
  and on shallow sea floors, and `sea_floor_material` on floors deeper than `sea_floor_depth` below
  sea level. A swamp adds puddles down to `max_puddle_depth_below_sea_level`.
- `mesa` lays Java's badlands strata with the pack's top, clay and hard clay materials, and
  `has_forest` adds coarse dirt and grass on high plateaus.
- `capped` lays `floor_materials` and `ceiling_materials` on every floor and ceiling, and
  `beach_material` where the floor meets the sea.
- `foundation_material` replaces the rest of the terrain. Bedrock at the floor and the roof stays.
- `the_end` keeps the plain terrain.

A biome's `minecraft:village_type` lets villages of that style generate in it, `minecraft:humidity`
makes fire burn out sooner (from 26), and a grass tint stated as noise paints the grass with the
swamp's two colour noise.

What the resource pack paints goes into the biome:

- water, sky, grass and foliage colours from `biomes/` and `biomes_client.json`. Dry foliage colour
  from 26.
- the fog colours for air and water from `fogs/`, and from 26 the fog start and end distances, in
  blocks or as a fraction of the render distance
- `minecraft:precipitation` as the biome's ambient particle. The density converts to Java's chance,
  anchored on Mojang's own four biomes.
- `minecraft:ambient_sounds` as the loop, mood and addition
- `minecraft:biome_music` as the track from `sounds/music_definitions.json`

A biome or music definition can name an engine sound. The pack's own `sound_definitions.json` is
checked first. 35 of the 70 engine names have a different Java name and are mapped, for example
`music.game.endboss` to `music.dragon`. All 70 work on 26.2, 69 on 26.1.2 and 68 on 1.20.1 and
1.21.1. A name that does not resolve is reported and the biome keeps the game's sound.

## Features and feature rules

25 of Bedrock's 29 feature types are converted.

- `ore_feature` becomes `minecraft:ore`.
- `weighted_random_feature` becomes `minecraft:random_selector`.
- `geode_feature`, `sculk_patch_feature` and `vegetation_patch_feature` become Java's geode, sculk
  patch and vegetation patch. A geode's `max_radius` limits how far its shell reaches. A sculk
  patch places no catalyst.
- `tree_feature` becomes a Java tree with the trunk and leaves of the same shape: straight, forking,
  fancy, mega, cherry, mangrove (with its roots) and fallen trunks, and blob, fancy, spruce, pine,
  mega pine, jungle, acacia, dark oak, cherry and random spread canopies, and from 26.3 poplar
  trunks and canopies. The tree grows only on a block `may_grow_on` lists, replaces only air and
  what `may_replace` lists, and finds room past what `may_grow_through` lists. `base_block` goes
  under the trunk, and `base_cluster` lays it in patches round the trunk. Trunk, canopy and root
  decorations hang off every open side, and an acacia trunk leans and branches as its
  `trunk_lean` and `branches` say.
- `structure_template_feature` places a pack's structure, turned by `facing_direction`, at the
  nearest spot within `adjustment_radius` where its `grounded`, `unburied`, `leveled` and
  `block_intersection` constraints hold.
- `growing_plant_feature`, `multiface_feature`, `multipart_block_column_feature` and
  `partially_exposed_blob_feature` place their blocks as the Bedrock wiki describes.
- `fossil_feature` places one of the game's skulls or spines at the position it is given, with
  `ore_block` in its overlay.
- `sequence_feature` places each feature at the same position and stops at the first that fails.
- `conditional_list` places the first entry whose Molang condition holds.
- `search_feature` checks its volume layer by layer and places the feature at every spot it finds,
  once it has found `required_successes` of them.
- `scan_surface` places its feature on the surface of every column of the chunk.
- `single_block_feature` places its block only where `may_replace`, `may_attach_to` and
  `may_not_attach_to` allow, and `randomize_rotation` turns it. Either `enforce_survivability_rules`
  or `enforce_placement_rules` keeps the block off a spot where it cannot stay. With neither, the
  block is placed anyway, as Bedrock does.
- `aggregate_feature` places each feature it lists at the same spot, in order. `early_out` stops it
  at the first failure (`first_failure`) or the first success (`first_success`).
- `scatter_feature` and a feature rule's `distribution` read every field: `iterations`,
  `scatter_chance`, `coordinate_eval_order`, and per axis a value, a Molang expression or a
  distribution (`uniform`, `gaussian`, `inverse_gaussian`, `triangle`, `fixed_grid`,
  `jittered_grid`) with `extent`, `step_size` and `grid_offset`. Expressions can use
  `variable.worldx`, `worldy` and `worldz`, `query.heightmap`, `query.above_top_solid`,
  `query.noise`, `query.has_biome_tag`, `query.has_any_biome_tags` and `query.has_all_biome_tags`.
  A scatter can place another scatter.
- `snap_to_surface_feature` and `surface_relative_threshold_feature` become placement modifiers on
  the feature they wrap.
- `height_difference_filter_feature` places its feature only where the surface within
  `search_radius` blocks north, south, east and west stays inside the `max_allowed_*` differences
  from the position, and somewhere reaches each `min_required_*` difference.
- `cave_carver_feature`, `underwater_cave_carver_feature` and `nether_cave_carver_feature` carve
  tunnels and rooms through the chunk, started there and in every chunk within eight of it. They
  read `fill_with`, `width_modifier`, `skip_carve_chance`, `height_limit`, `y_scale`,
  `horizontal_radius_multiplier`, `vertical_radius_multiplier`, `floor_level` and, underwater,
  `replace_air_with`. They carve only from a feature rule in `pregeneration_pass`, as in Bedrock.
  An overworld cave carves stone, dirt, sand and sandstone and keeps clear of water. An underwater
  cave also carves water and stays below height 63. A nether cave carves netherrack and water
  and leaves sand alone.
- A feature rule becomes a placed feature at its generation step. At world load it is added to each
  biome its filter accepts. Its heights are world heights, as in Bedrock. The filter is checked
  against the surface biome at the corner of each chunk.
- A feature that names a feature which is not converted is left out too.

## Spawn rules

- Each alternative in a rule becomes its own biome spawn entry. Weight, group size and biome tags
  pick the biomes. A pack's biome answers to its pack's tags.
- Brightness, height, difficulty, world age, distance, density, delay, surface, underwater and lava
  markers, and allowed blocks are checked at the spawn spot.
- The rule's population is the mob cap the entity counts against.
- `minecraft:permute_type` draws by weight what each spawn becomes: the entity itself or another
  type, as Bedrock's zombie rule makes zombie villagers. `name<event>` raises that event on it.
- `minecraft:mob_event_filter` spawns only while its `/mobevent` event and `events_enabled` are on.
- `minecraft:player_in_village_filter` keeps a spawn `distance` blocks from a player standing in a
  village, as Bedrock's patrols do.

## Dimensions

From 26, a `dimensions/` file becomes a Java dimension.

- It is a flat generator with one layer of air and the biome the pack names, as Bedrock builds it
  empty. Bedrock builds it empty whatever `generator_type` names, so every generator type converts.
- As in Bedrock, a file without `minecraft:generation`, or one in a format before 1.26.50 without
  `minecraft:dimension_bounds`, makes no dimension. `/mcaddon entities` names such a file among the
  answers.
- `minecraft:dimension_bounds` (floor and ceiling) and `minecraft:dimension_height` (floor and
  height) both set its height range.
- A dimension added to an existing world appears the next time the world opens. Removing the pack
  does no harm to the world.

## Sky lighting

From 26, a `lighting/` file (ambient colour, sky intensity, sun and moon orbit offset, colour and
strength per hour) and an `atmospherics/` file (zenith and horizon colour) become a timeline for the
overworld.

- The game's own day, moon and early game timelines stay.
- Sun and moon light fold into Java's one sky light, each measured against the brightest the file
  makes it.
- Only the collection that Bedrock gives every biome with no other becomes the timeline. A lighting
  collection that one biome names is reported. An atmospherics collection that one biome names is
  drawn only by the Sky Scattering option below.
- The End flash's `flash` light comes from the collection the camera's biome names, which is
  `minecraft:end_lighting` in the End. It raises Java's flash in proportion to its lux, Mojang's 3 lux
  being Java's own flash, and tints the sky light with its colour.
- `emissive.desaturation` greys the glowing copy of a texture set's emissive pixels.
- With the Sky Scattering video option on (a Vibrant Visuals option, off by default), the client
  paints the overworld sky the way Bedrock scatters it: zenith and horizon colours, the rayleigh and
  mie strengths, the glare shape and the horizon blend stops, lit by the sun and moon of the lighting
  file. Each biome takes the atmospherics and lighting its client biome names, and the sky blends
  between biomes as the player moves. The sky overhead, the horizon and the glow toward the sun
  become Java's sky, fog and sunrise colours.

## What does not work

- **Four feature types** are reported. `multi_block_feature` places a block with the
  `minecraft:multi_block` trait, which no block has here. `beards_and_shavers`, `rect_layout` and
  `horizontal_tree_decoration_feature` have no published rule for where their blocks go.
- **Parts of trees**: poplars before 26.3, a branch canopy other than the tree's own canopy, the
  lean and branches of an acacia trunk under a roofed or random spread canopy, a decoration stepping
  `away` or listing its sequence as objects, `can_be_submerged`, `log_decoration_feature`, a
  mangrove canopy's hanging blocks, and the proportions Java fixes for each shape.
- **Surface builder parts**: icebergs from `frozen_ocean`, `bryce_pillars` on `mesa`, the
  `noise_gradient` builder, and a `sea_material` other than water or lava.
- **Biome fields with no Java place**: overworld height, `minecraft:mountain_parameters`,
  `minecraft:surface_material_adjustments`, three underwater ambient sounds, water surface
  transparency and the renderer identifiers.
- **Spawn rule conditions**: `minecraft:is_experimental` (Java has no Bedrock experiment toggles)
  and `permute_type`'s `min_guaranteed`. A Bedrock biome tag with no
  Java equivalent, such as `sulfur_caves` or the `spawn_*` nether tags, is reported and left out of
  the filter. `biome_has_tag` for it is false.
- **Dimensions**: a `minecraft:default_biome` naming the
  pack's own biome is reported and the dimension is void, because a client cannot load it.
- **Fog**: a `volumetric` medium other than `air` and `water`, and every `volumetric` block before
  26. The volumetric air is drawn under the Vibrant Visuals volumetric fog option (see
  [Rendering](rendering.md#volumetric-fog)), and the water medium under the water option (see
  [Rendering](rendering.md#water)). The lava, lava resistance, powder snow and weather parts, the water
  part's `transition_fog`, and a distance as a fraction of the render distance, are drawn by the
  client in biomes the pack paints. A fog id no pack defines (Bedrock's `minecraft:fog_*`) keeps Java's fog.
- **Sky**: without the Sky Scattering option, the scattering fields of `atmospherics` do nothing.
  With it on, the sky still turns to Java's own colours in rain. Before 26, `water/` files are
  reported. From 26 their waves and caustics are reported (see [Rendering](rendering.md#water)).
- **Music**: the volume multiplier and the underwater track need 26.
- **Before 26**: lighting and atmosphere files are reported.
- **1.21.1**: dimensions are reported, since a fourth dimension makes a world experimental before 26.
  Fog distances are reported.
- **1.20.1**: nothing under `biomes`, `features`, `feature_rules` or `dimensions` is converted. Each
  is reported, because worldgen from a mod pack makes the world ask on every open whether to load
  it.
