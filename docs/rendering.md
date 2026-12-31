# Rendering, sound and text

## Textures

- PNG and Targa.
- A `pbr` pack's texture sets become labPBR sidecars, which Iris and OptiFine shader packs read.
  Without a shader pack they cost nothing.
- The emissive channel glows with or without a shader pack.
- With **Graphics Mode** on **Vibrant Visuals**, **Advanced > PBR Shading** on and Iris drawing with the
  Bedbug Vibrant shader pack, add-on entities and blocks are lit by their texture sets. Without the
  pack, Java draws them with its own light and render types, and subsurface scattering needs a shader
  pack that reads the maps.
- Bedrock reads a texture's alpha by the material that draws it:
  - A color mask drops only fully clear texels. Bedbug makes every texel with any alpha opaque for
    it.
  - A plain alpha test drops alpha under one half. Bedbug writes a second copy with those texels
    cleared and uses it for such passes.
  - Alpha that Java draws as partly clear is a real fade and stays as the pack wrote it.

## Sound and text

- Each sound definition becomes a sound event. Ogg files with a bad length on the final page are
  repaired. A sound plays at full volume within its `min_distance` and fades out at its
  `max_distance`.
- `.lang` files are read by Bedrock's rules.
- The pack's locale list becomes entries in Java's language screen, with the pack's names. A player
  can pick a language the game does not have.
- Each `font/glyph_<page>.png` joins the default font, so the pack's icons show in text.

## Models and animation

- Geometry, animations, animation controllers and render controllers, with a full Molang evaluator.
- Each pass is drawn as its `.material` asks: alpha tested or blended, culled or not, plain or
  glowing, with the light its controller asks for (`light_color_multiplier`).
- A model larger than its hitbox is culled against its own `visible_bounds`, so wings and tails stay
  drawn.
- `blend_transition` fades one state into the next. `blend_via_shortest_path` turns the short way.
- A blend value in an animate list or a state scales the clip. A value of 0 or less turns it off.
- A clip that does not loop plays once. `q.any_animation_finished` and
  `q.all_animations_finished` read the current state's clips.
- A controller enters its first state on its first frame (runs `on_entry` and plays the clips) and
  checks transitions from the next frame.
- `should_update_effects_offscreen` and `should_update_bones_and_effects_offscreen` keep the
  animation running while nobody looks.
- With several client definitions for one entity, the newest that the pack's engine version reaches
  is used.
- A bone turned `relative_to` the entity is turned in the entity's frame, on pack models and on
  vanilla mobs.
- Sounds and particles from animations, controller states and the entity definition play at the
  bone or locator the pack names. A locator's own `rotation` and `ignore_inherited_scale` are read.
- `q.walk_distance` and `q.modified_distance_moved` come from where the entity stands each tick, so a
  model a pack teleports along with a mob walks.

## Render controller colors

- `color` tints a pass only under a color mask material, such as `entity_alphatest_change_color` or
  a material defining `USE_COLOR_MASK`. Bedrock's shaders read it nowhere else.
- Over a texture with partly clear texels, the pass is drawn untinted and the tint is added in a
  second, blended pass weighted by each texel's alpha. A blended color mask over such a texture is
  tinted whole and reported.
- `overlay_color`, `is_hurt_color` and `on_fire_color` apply to every material that keeps
  `USE_OVERLAY`.
- A hurt or dying entity flashes red unless its controller sets `is_hurt_color` or its material
  removes `USE_OVERLAY`.
- `MASKED_MULTITEXTURE` (the villager outfits) draws the second texture over the first. The mix is
  then alpha tested, so a nearly clear marker texel is dropped as in Bedrock.
- `MULTI_COLOR_TINT` tints a texel with no green by its red in the controller's `color`, and draws
  any other texel as gray at its green.
- `COLOR_SECOND_TEXTURE` (a horse's dyed leather armor) lays the second texture over the first and
  the third over both, tinted by the controller's `color`.
- A pass that writes no color (`DisableColorWrite`, such as the ender dragon's
  `entity_dissolve_layer0`) masks the later passes that test for equal depth (`depthFunc` `Equal`,
  such as `entity_dissolve_layer1`): they are drawn only where the mask kept a texel. This is how a
  dying ender dragon dissolves.
- `materials` gives each bone the material of the last entry that matches it. `*` matches any
  letters, so a villager's hat can be masked and its body not.

## Attachables and held items

- Attachables draw what any entity wears or holds, players and vanilla mobs too, on their own clock.
- A pack can pick between models for one item by its own condition.
- An attachable can write variables into its wearer, and the layer it replaces switches off.
- An item that an armor slot takes, such as a hat with `minecraft:wearable`, uses its attachable
  only while worn. Held in a hand, it is drawn as an item, as in Bedrock.
- A pack's entity wears its equipment where its client definition allows (`enable_attachables`).
  `hide_armor` hides armor slots and keeps hand items.
- A bone with `binding` hangs on the named bone of the wearer, so a shield stays in the hand. Its
  children go with it. `context.item_slot` is the slot, as Mojang's `query.item_slot_to_bone_name`
  bindings expect. On a player or a vanilla mob the bone is the Java model part of the same name,
  and `rightItem` and `leftItem` are on the arms. A hat follows the head.
- A bound root is drawn 24 pixels lower than it is modelled, as in Bedrock. A bound bone below the
  root keeps its offset from its parent's pivot and is not lowered.
- Java does not draw an item that an attachable draws: no item on the head, no armor piece, no
  horse or wolf armor, llama carpet or happy ghast harness, and no item in the hand.
- An item with no attachable is drawn at a `rightItem` or `leftItem` bone, scaled by
  `held_item_scale`, full bright under `held_item_ignores_lighting`, and hidden under
  `hide_held_items`. A model with neither bone draws no item.

## Texture meshes

`texture_meshes` turns each drawn texel into a one pixel deep voxel, like Mojang's bow and crossbow.
Each texel has both broad faces and a side where its neighbour is clear. The mesh uses the entity's
`textures` key and is placed by `local_pivot`, `position`, `rotation` and `scale`.
`use_pixel_depth` sets the layer depth.

## Clips on vanilla mobs

`playanimation` on a Java mob, such as a villager, moves the Java model.

- Each Bedrock bone is matched to a Java model part.
- Where Bedrock hangs the head, arms and legs under `body`, those parts follow the body. A pack that
  hides a villager by scaling its body to 0 hides all of it, with clothes, hat and held item.

## Particles

- The emitter runs at the pack's rate and lifetime, with Bedrock's rules for its first update, its
  loops and its rate. Its shape sets where particles start and which way they go. Emitters stop
  while the game is paused or its ticks are frozen.
- Molang drives motion, size, spin, color gradient and flipbook.
- Collision, the kill plane and block filters work.
- Curves, all four kinds, are evaluated each update into their Molang variable.
- Events fire at creation, expiration, on the timeline, every so many blocks traveled and on
  collision. Each can play a sound, start an effect, evaluate an expression, run a sequence or pick
  one by weight.
- A Bedrock id for a vanilla effect shows the Java effect.
- Facing modes: to the camera on all axes, about the vertical axis, or along the particle's
  direction, stated or taken from velocity above a threshold.
- `emitter_transform_xy`, `_xz` and `_yz` lay the particle in that plane of its emitter. When the
  emitter's `emitter_local_space` has `position` and the effect is on an entity, the plane turns with
  the locator it stands at. With no locator it turns with the entity's body only when
  `emitter_local_space` also has `rotation`.
- An effect's own Molang can ask `query.effect_emitter_count` and `query.effect_particle_count`.
  Asked by an entity, they answer zero, as an entity is no effect.

## Subpacks

You get the highest tier the pack declares, which is what Bedrock picks on a PC. Files in the subpack
replace the pack's files at the same path, and new files join the pack. `/mcaddon packs` names the
subpack that loaded.

## Interface files

A resource pack's `ui/server_form.json`, `ui/hud_screen.json`, and the sidebar and crosshair parts of
`ui/scoreboards.json` and `ui/hud_crosshair_overlay.json`, work as far as packs use them.

- An action or message form that a pack routes to its own layout with a `#visible` binding on the
  title is drawn in that layout.
- Controls: panels, stack panels, grids over the buttons, images, labels and buttons.
- Placement by `size`, `offset` and anchors.
- `@` inheritance, `$variables` and `modifications`.
- Bindings on `#title_text`, `#form_text`, `#form_button_text` and `#form_button_texture`.
- Controls inserted into the HUD's `root_panel` are drawn over the game. They read the last title,
  subtitle and `$actionbar_text`.
- A pack that hides Bedrock's title or action bar for some texts hides Java's for the same texts.
- A pack that hides a piece of Bedrock's HUD hides Java's: the hotbar, the experience bar, the
  hearts, the horse hearts, the armor, the hunger, the air bubbles, the status effects, the paper
  doll, the item name, the crosshair, the boss bars, the scoreboard sidebar, the chat, the vignette,
  the coordinates and the day count. Hiding works through `ignored`, `visible`, an `alpha` of 0,
  bindings, `remove` and `replace` modifications and path keys. Other changes to these pieces, such
  as a new texture or position, are reported.
- A texture the pack ships is drawn. Textures of the Bedrock client are not available.

## Paper doll

Bedbug can draw Bedrock's paper doll: the player, small and turned, at the top left while they
sneak, swim, fly, glide or ride, and for 15 ticks after. The coordinates and day count move below
it. It is off by default, because Java has no paper doll. Turn it on with **Paper Doll** (see the
README).

## Bedrock's default visuals

Bedrock draws Vibrant Visuals with its own water, sky, lighting, color grading and fog files, and
lights its own blocks with its block materials. From 26, Bedbug can download these from Mojang's
public `bedrock-samples` repository on GitHub and keep them in `.mcaddon/`.

- Bedbug asks first: the first time the game starts with Iris, or the first time you choose Vibrant
  Visuals. You can download both, only the small files (about 0.24 MB), or nothing. Nothing is sent
  before you agree.
- The block materials come in one archive of about 170 MB. Bedbug keeps only the block materials and
  converts them into the maps the Bedbug Vibrant shader pack reads.
- A screen shows each download's progress in megabytes, the speed, a percentage and the time left.
  **Play while it downloads** closes it, and toasts then show the progress. **Cancel** stops the
  downloads. **Done** puts the files to use. While **Graphics Mode** is **Classic**, the screen also
  offers **Turn On Vibrant Visuals**. After a failure, the screen says what went wrong, and **Retry
  Downloads** in the Vibrant Visuals options of Video Settings tries again.
- Bedbug checks each file against a list of hashes in the jar. A file that does not match is not kept.
- Later starts use the files in the folder and send no request.
- The files lie under every add-on, as Bedrock's own pack does: an add-on's collection with the same
  name, or its file at the same path, replaces Mojang's.
- From the fog files, the volumetric fog, the water fog and the rain fog are used. Java's own
  distance fog in clear air does not change.
- They change nothing while **Graphics Mode** is **Classic**.
- New block materials take effect at the title screen, or at the next resource reload.
- **Advanced > Download Default Visuals** and **Download Block Materials** turn
  each download on or off. Off sends no request and does not use the files downloaded before.

## Color grading

From 26, a resource pack's color grading is drawn over the world, before the HUD.

- A biome uses the grading its client biome names. A vanilla biome uses the one Bedrock's client
  biome names for it, so `minecraft:default_color_grading` grades the plains, forests and others.
- Other biomes use `color_grading/color_grading.json`.
- The grade blends between biomes as the camera moves.
- `contrast`, `saturation`, `gain`, `offset` and `gamma` per tonal band, and the Kelvin
  `temperature`, use Bedrock's maths.
- A grade naming a tonemapping `operator` also exposes the frame as Bedrock does: an average over
  the brightest fifth of the frame, adapting over time, and a local exposure that keeps dark places
  near bright ones readable. All six operators work, `generic` included. The numbers Mojang does not
  publish (the `generic` curve, the exposure limits and the local exposure settings) were read from
  the Bedrock client.
- A collection that names no operator takes the operator of the whole-world collection, as Bedrock
  tone maps every frame under Vibrant Visuals.
- It is drawn while **Graphics Mode** is **Vibrant Visuals**, as Bedrock grades only in that mode.
  **Advanced > Color Grading** turns it off.

## Water

The water a resource pack describes is drawn by the Bedbug Vibrant shader pack, under water and
from above. Without the pack, Java draws its own water. See the Bedbug Vibrant section for how the
pack draws it.

- A biome uses the water its client biome names with `minecraft:water_identifier`. A vanilla biome
  uses `minecraft:default_water`. Other biomes use `water/water.json`, else `minecraft:default_water`.
- `particle_concentrations` set how the water dims and tints what you see through it. CDOM makes it
  yellow-brown, chlorophyll green, and sediment murky. The numbers are those the Bedrock game uses.
  As in Bedrock, sediment absorbs light but does not make the water scatter more.
- A fog's `volumetric` water medium only sets how much light the water throws forward
  (`henyey_greenstein_g`). The water file sets everything else, as in Bedrock.
- `biome_water_color_contribution` adds a gray haze to the water, as in Bedrock. It does not take the
  biome's water color.
- The water is lit where the light is: by the sun where the sun reaches it, and by the light of each
  place. Water under a hole in a roof glows and the water under the roof stays dark.
- Water seen from above takes the water of the biome where it lies, and blends at biome edges.
- Under water, the view fades toward Bedrock's underwater sky over the distances of the water fog,
  in place of Java's underwater fog.
- It is drawn while **Graphics Mode** is **Vibrant Visuals** and Iris draws with Bedbug Vibrant, as
  Bedrock draws this only in that mode. **Advanced > Water** turns it off.

## Volumetric fog

The `volumetric` block of a resource pack's fog is drawn by the Bedbug Vibrant shader pack, over the
world and before the color grade.

- The fog in force is mixed from what `/fog` pushed and the fogs of the biomes around the camera, as
  Bedrock mixes its fog stack. A place where no fog states air takes Bedrock's own thin haze.
- Only `air` is drawn, and only while the camera is in air. The air lies over the sky and the
  clouds too, so a dense fog hides them.
- `max_density` is per block. Between `max_density_height` and `zero_density_height` the density
  falls in a straight line. Equal heights put the whole density below that height, with a fade over
  the last block. `uniform`, or no heights, makes it the same everywhere.
- `scattering` and `absorption` dim on one channel, their luminance, as Mojang's page says. The
  color of the scattered light is each channel's scattering against its scattering and absorption.
- `henyey_greenstein_g` sets how much light the fog throws forward, from -0.99 to 0.99. A fog that
  states none uses 0.75, as Bedrock does for air.
- The sun, or the moon at night, lights the fog at the strength of Java's sky light. The light from
  the sky around is Bedrock's sky ambient light. A dimension with no sky light has no sun or moon.
- It is drawn while **Graphics Mode** is **Vibrant Visuals** and Iris draws with Bedbug Vibrant, as
  Bedrock draws it only in that mode. **Volumetric Fog Quality** Off turns it off, and its levels
  change how finely the pack draws it.

## Bedbug Vibrant shader pack (Iris)

Some parts of Vibrant Visuals need a shadow map of the sun or a new terrain shader, which Java's
renderer does not have. With [Iris](https://modrinth.com/mod/iris) installed, Bedbug puts a shader
pack named **Bedbug Vibrant** in Iris's `shaderpacks` folder each time the game starts. Setting
**Graphics Mode** to **Vibrant Visuals** has Iris use it. If Iris already uses another pack, Bedbug
asks before it switches, and setting **Graphics Mode** back to **Classic** puts that pack back. The
settings that need Bedbug Vibrant are grayed out while Iris uses another pack or none, and **Use
Bedbug Vibrant** on the settings page switches to it. With **Graphics Mode** at **Classic**, every
other Vibrant Visuals setting is grayed out, since none of them draws anything. If Iris uses another pack while Vibrant
Visuals is chosen, a message says so once each time the game starts. The pack reads the add-ons
that are active, so nothing in it needs to be set by hand.

- With Vibrant Visuals off, it draws the world in Java's own colors.
- **Shadow Quality** lights the world the way Bedrock does under Vibrant Visuals, with the shadows of
  the sun and the moon. Low, Medium, High and Ultra soften a shadow's edge as Bedrock's levels do,
  and Off draws no shadows. Java's clouds shade the ground under them, as Bedrock's do. As in Bedrock, the edge of a shadow steps across a block a texture pixel
  at a time. A pack's `shadows/global.json` sets the size of those steps (`texel_size`) and can ask
  for hard `blocky_shadows`. Where no pack sets a size, **Advanced > Blocky Shadow Detail**
  does: 4, 8, 16, 32 or 64 to a block, 16 by default, as in Bedrock. **Ignore Add-On
  Shadow Detail** makes the option win over a pack's size too. Places the sky does not reach, such as
  caves and closed rooms, get no sun and only the light of their blocks, as in Bedrock. The color
  grade's exposure then makes the frame brighter, as Bedrock's does. With volumetric fog on too, the fog has light shafts: the
  air in shadow does not glow, and fog in a cave takes no light from the sky.
- **PBR** also lights blocks by their texture sets: normal maps, heightmaps, metalness, roughness
  and emissive maps.
- **Block Light Quality** **Point Lights** lights the world from torches, lanterns and end rods, with
  their soul, redstone and copper kinds, the way Bedrock's point lights do: bright and shiny near the
  light and dark between lights, in Bedrock's colors. This list is Bedbug's own, because Bedrock makes
  no point lights until an add-on names them. Candles and sea pickles are not on it. An add-on's
  `local_lighting/local_lighting.json` makes other blocks point lights, or these none, and gives them
  its own colors. A block that the file names also gives its own
  block light that color while Bedbug Vibrant lights the world with Bedrock's light (Sun Shadows,
  PBR or any Block Light Quality but Standard). Other blocks that shed light, such as glowstone, light
  the world as Java does. With volumetric fog on too, the fog glows around each light. **Volumetric
  Lights** lets the fog glow around each light and leaves surfaces lit by Java's block light.
  **Standard** draws neither. **Point Lights+** also lets solid blocks cast shadows from each light,
  which Bedrock draws only at its own Point Lights+ setting. Lights reach 64 blocks across and 32 up
  or down from you.
- **Reflections** set what a surface reflects when sun shadows or PBR light it. **Off** and
  **Low** reflect the sky, as Bedrock's Low does. **Medium**, **High** and **Ultra** also reflect
  what is on screen, the way Bedrock does under Vibrant Visuals: smooth, shiny surfaces and water show the blocks in front of them. Each
  level searches the screen further and blurs the sky with more samples, with Bedrock's numbers.
  **Ray Traced** also reflects blocks that are not on screen, up to 64 blocks across and 32 up or
  down from you, the way Bedrock's ray tracing mode does. Toward that limit it fades into what
  Ultra reflects, so far water shows no edge where the limit crosses it. It reflects blocks as plain
  cubes in the average color of their texture, and no mobs. The reflected sky shows the sun, the moon,
  the stars and the clouds.
- Volumetric fog is drawn by the pack while it is in use, with as many steps as **Volumetric Fog
  Quality** names.
- **Water** draws the water as Bedrock does, from above and from below: how it dims and tints what
  is seen through it, its surface, which reflects the sun, the moon and the sky, and its `waves`. Its
  `caustics` play on what lies under water when sun shadows or PBR are on too. A pack that names no
  caustics `texture` gets a pattern of Bedbug's own, because Bedrock's own texture is not available.
- With any other Iris shader pack, or none, the volumetric fog, water, PBR and the rest of the
  pack's parts are not drawn, because only Bedbug Vibrant draws them. Color grading and sky
  scattering still apply.

## Resource packs and mods with PBR maps

A Java resource pack or mod needs nothing written for Bedbug. Bedbug Vibrant reads the
[labPBR](https://shaderlabs.org/wiki/LabPBR_Material_Standard) `_n` and `_s` maps that Iris loads
beside a texture, so maps made for other labPBR shader packs work. A Bedrock add-on writes texture
sets as [Mojang describes them](https://learn.microsoft.com/en-us/minecraft/creator/documents/vibrantvisuals/pbroverview),
and Bedbug turns them into the same maps. Where Bedbug reads the maps differently from the labPBR
standard:

- `_s` green is read back as Bedrock's metalness: 230 or more is a whole metal, 10 or less none, and
  any value between is a share of a metal (value over 229). labPBR reads 11 to 229 as the reflectance
  of a non-metal, and 230 to 254 as a table of metals. Bedbug has no table: every metal reflects in
  its own color.
- `_s` red is smoothness, read as roughness `(1 - smoothness)^2`. `_s` alpha is emission, 255 being
  none.
- `_s` blue from 65 to 255 is read as Bedrock's subsurface scattering share, as labPBR reads it.
  Porosity (`_s` blue from 1 to 64) and ambient occlusion (`_n` blue) are not read.
- A heightmap in `_n` alpha tilts the surface only near the edge of each texel, where it differs from
  the texel beside it, as Bedrock does. Inside a texel the normal map in `_n` red and green decides.
  Normals are DirectX style, green pointing down the image, as labPBR asks.
- Water uses `water_still_n` and `water_still_s` when no add-on states `waves`. With no `_n` the water
  is flat. With no `_s` it takes the roughness of Bedrock's water.
- Torches, lanterns, end rods and their soul, redstone and copper kinds light the world in Bedrock's
  colors under **Point Lights**. Any other block that sheds light, a mod's lamp included, lights in
  the color of Java's block light.
- A player can have Bedbug download Mojang's own texture sets for vanilla blocks (**Download Block
  Materials**). A resource pack with its own maps for a block wins over them.

## What does not work

- A depth mask pass with no later pass testing for equal depth is left out.
- On 1.20.1 the four direction modes and the three `emitter_transform_` modes face the camera.
- `bone_orientation_matrix` returns a matrix, which is reported. Mojang does not say what its
  members are called.
  A query with several numbers works one member at a time (`q.bone_aabb('leg1a').max.y`). Storing
  the whole value in a variable is reported.
- A `parent_setup` on a player or a vanilla mob is reported. A `binding` to a bone the Java model
  has no part for is reported.
- `filter_lighting` in a render controller is ignored. Mojang does not document what it does.
- `ui/` files that change Bedrock's own screens (inventory, chest, settings, chat, pause menu, start
  screen) are reported. Java draws those screens itself, with widgets that do not match Bedrock's
  controls. Inside drawn layouts, `scroll_view`, toggles, sliders, text
  boxes, `anims`, `font_size` and a modal form's `custom_form` layout are reported.
- `textures/texture_list.json` adds nothing. Paths it lists that the pack does not ship are reported.
- Water `waves` and `caustics` need the Bedbug Vibrant shader pack. Under a surface seen from the air,
  the pack dims only water whose surface is one of the two highest in its column.
- Volumetric fog has light shafts only while Sun Shadows is on, since Java has no shadow map of the
  sun. A volumetric medium other than
  `air` and `water` is reported.
- Before 26, lighting, atmosphere and color grading files are reported.
