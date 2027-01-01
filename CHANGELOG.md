# Changelog

Each release lists what a player sees change. Internal work (tests, tools, code structure) is named
only where it changes what a player gets.

## v1.15.1

### Fixes
- A client no longer crashes with `"layer" is null` in the light engine. Bedbug spread the light of a
  chunk before the chunk's light data arrived. It now waits for that data. This crash could occur in
  v1.15.0.

### Vibrant Visuals
- With Sky Scattering off and Colour Grading on, the sky round the sun no longer shows a dark disc
  with a stepped edge.
- The edges of sun shafts in water and in the air are smooth. Before, they showed steps of 8 by 8
  pixels.
- A point light, or a block that a pack's `local_lighting.json` gives a colour, lights a face only when
  its light can reach that face through open blocks. A light in the rock no longer colours the walls of
  a cave near it.

## v1.15.0

### Vibrant Visuals
- Under Point Lights, candles, candle cakes and sea pickles light the world as Java does, so a cluster
  of them no longer washes out the blocks beside it. An add-on can still make them point lights.
- When a pack's `local_lighting.json` gives blocks different colours, each colour adds its own light,
  as in Bedrock, and a wall stops it. Before, one named block decided the colour of a face.
- The End flash rises and falls on Bedrock's curve and is as bright as the pack says. It is a third as
  bright only while the ender dragon is alive.
- The sky light on surfaces takes its strength from the whole world's lighting, as in Bedrock. A
  biome's own lighting still sets the darkest it gets.
- Near sunrise and sunset, shadows are cast as if the sun or the moon stands at least 10 degrees over
  the horizon, as in Bedrock.
- In first person, the item in your hand casts no sun shadow, also when an add-on draws it with its own
  model. In third person it still does.
- The fire over the view of a burning player is hidden only where the held item or arm is nearer than
  the fire, as in Bedrock.

### Add-ons
- Particle events start their effects as Bedrock does: an effect bound to an entity stays with it when
  a particle starts it, `particle_with_velocity` takes the event's speed, and an effect's
  `pre_effect_expression` runs on the new effect.
- An effect that is not bound to the entity and names no locator starts where the entity stood a tick
  before, as in Bedrock.
- The Vibrant Visuals Tour's menu lines fit the screen in Java.

### Servers
- A dedicated server writes each installed add-on that its world's list does not name into the list
  as off. To turn one on, stop the server, set its entry to `"on": true` and start the server again.

### Fixes
- Blocks an add-on builds just after a teleport are lit correctly. Part of a structure built while
  its chunk was still arriving could stay dark for good, as the light shafts hall of the Vibrant
  Visuals Tour sometimes did on its east half.

## v1.14.0

### Performance
- Bedbug Vibrant draws about four times as fast. On an RTX 3060 at 1080p a forest at noon went from
  9 to 40 frames a second, a cave from 10 to 27 and the view under water from 4 to 20. The fog in the
  air and under water is worked out once per block of 8 by 8 pixels, as Bedrock does.
- Add-on mobs cost less on the client and the server. With 100 villagers of an add-on that redraws
  them, a frame takes about 20 ms where it took 35 to 41 ms.

### Add-ons
- Animations play at an even pace. Before, a clip moved in uneven steps between frames.
- The Add-Ons list outside a world says "On in new worlds" or "Off in new worlds". A red line at the
  top says when files in the add-ons folder have problems, and leads to them.
- Dropping files to install them says "Ready to install", counts the add-ons on the button and says
  "Update" when every file is an update. A file that cannot install says why.
- An update that holds only part of an installed add-on is refused, so it can no longer remove the
  rest. Two updates with the same file name no longer replace each other, and an update stays whole if
  the game closes while it is put in place.
- Reopen World asks first and lists the add-ons it turns on and off. If the world does not open, Back
  returns to the world list.
- The settings of an add-on that is off in a world are kept. Keep takes back a queued removal.
- The compatibility screen counts "differences from Bedrock", shows "Works" in green and scrolls to
  the details.
- A hunt celebration cheers once per `sound_interval`.
- Another mod's effect with the same name as a Bedrock effect keeps its own name.

### Joining a server
- A server whose add-ons are all off lets a Bedbug player join with no reload.
- A player without Bedbug is told that the server needs it. The reasons a join is refused are
  translated.
- The allow-cheats setting belongs to one server, so a dedicated server no longer turns cheats off in a
  single player world in the same game.

### Downloads
- Not now and Cancel on the download screen are saved, so the next start does not download without
  asking. Turning Block Materials off stops drawing them.

## v1.13.0

### Joining a server
- Players on another Bedbug version can join a server as long as both use the same join protocol
  (protocol 1 from this release). Each add-on also carries a fingerprint of what it registers. When the
  client would register an add-on differently, it is told which add-on and both versions instead of
  joining with mismatched blocks.
- A client that cannot read an add-on the server hands out is told so. A LAN host whose add-on changed
  on disk since it started turns guests away with a message that says so.

### Add-ons
- A pack's `local_lighting.json` colours its blocks' light, and decides which blocks are point lights.
- A geometry locator's own `rotation` and `ignore_inherited_scale` are read, so particles and items at a
  turned locator face the right way.
- Particle emitters run on Bedrock's first update, loop and rate rules, and stop while the game is paused
  or frozen. Particles laid in an emitter's plane follow the locator or the entity as in Bedrock.
- The dragon's dissolve draws as Bedrock's does.

### Vibrant Visuals
- Point lights have Bedrock's intensity and reach: a torch lights a room the way Bedrock's code
  describes, with soft shadow edges.
- Touching leaves share one face, and glass and ice no longer darken leaf corners, so a tree's crown
  shows as much sky as in Bedrock.
- A sulfur cube casts its shadow from its core only.
- The fog under water with no fog file is Bedrock's own, and the night sky shows Bedrock's stars.
- Rain and snow take block light by Bedrock's steps, lit evenly along each drop.
- The caustics, the sky reflection's strength, the glow of emissive textures per biome and the fire over
  the view follow Bedrock more closely.
- Water under a cover no longer keeps sunlight at the bottom of a deep pool.

## v1.12.1

### Vibrant Visuals
- With Block Light Quality set to Volumetric Lights, the world keeps Java's light. Before, dark
  places came out several times too bright, because the frame was exposed as if the surfaces were
  lit the Bedrock way.

## v1.12.0

### Add-ons
- A refused texture set draws Bedrock's missing texture the right way round, magenta in the top left
  and bottom right. A heightmap written as a hex string is refused like one written as a number.
- A free camera draws far-off players up to three times as far as its fog reaches, at most 216
  blocks, so the reach shrinks under water, in lava and while blinded, as in Bedrock.
- Particle emitters update in Bedrock's order. An emitter that states no lifetime keeps running
  instead of stopping after one second.

### Vibrant Visuals
- Leaf crowns show as few holes as in Bedrock: leaves are drawn from both sides, and far-off leaves
  close up as their textures shrink.
- A leaf corner between two logs or two stone blocks is shaded as in Bedrock, no longer too dark.
- Under Point Lights, glass, ice and other see-through blocks are lit by nearby torches and lanterns,
  and water shows their glint.

## v1.11.0

### Add-ons
- Particles read their emitter's variables as they change, as in Bedrock. An emitter's update now
  runs before its loop starts again, so a loop can set how long the next one lasts.
- A lighting file with any value outside its range is left out whole and reported, as in Bedrock,
  instead of being held inside the range. A sky intensity can be written as keyframes.
- A texture set that gives its heightmap as a number, or names both a heightmap and a normal map,
  draws Bedrock's missing texture and is reported. A block heightmap's slopes stay inside its own
  texture.
- Only Bedrock's free camera, and presets built on it, keep drawing players far away. A preset's
  `player_effects: false` no longer hides night vision and the other effects.

### Vibrant Visuals
- A slime's outer gel no longer casts a sun shadow; its core still does, as in Bedrock.

## v1.10.0

### Add-ons
- Add-on blocks take the tint their material instances name, such as the grass or foliage colour of
  the biome. Before, a tinted add-on block was drawn untinted.
- Blocks that use `alpha_masked_tint` are tinted where their texture asks for it, as in Bedrock.
- A texture set whose heightmap gives edge slopes shows that relief, and a set that names both a
  heightmap and a normal map is refused, as in Bedrock. A grey heightmap reads at its correct height.

### Vibrant Visuals
- Copper grates and rails no longer cast sun shadows, as in Bedrock.
- The fog moves toward the distances the fog files state and is then held inside the render
  distance, as in Bedrock.
- The stars fade out once a third of the rain has come in, as in Bedrock.

## v1.9.0

### Joining a server
- While you join a server, the connecting screen shows the server's add-ons as they arrive: how many
  of them and how many megabytes, then the conversion, then the load.
- When an installed add-on blocks a server's copy, the message names the file in `addons/`. When the
  copy came from an earlier join in the same game, it tells you to restart the game.

### The Add-Ons list
- The world list has an Add-Ons button. On the first title screen, a message tells you how many
  problems the add-ons folder has.
- An open add-on row has Remove, with a confirm screen. The add-on goes at the next start, and an
  add-on that Bedbug carries stays removed.
- When a saved world asks about new add-ons, Cancel and Escape go back without opening the world.
- The compatibility report, the load problems and the join messages can be translated.

### Vibrant Visuals
- The End flash lights the ground and the air as the sun does, with shadows, as in Bedrock.
- Rain and snow take the block light at the top of the column they fall on. Stars have Bedrock's
  colour and fade with the dawn and the rain.
- Reflections show the clouds, the stars and the moon. The moon in the sky has Bedrock's size.
- Caustics under water are closer to Bedrock's: the lines are the same in both directions, and they
  slowly grow brighter and darker over the pool.
- Glass, ice and other translucent blocks take sunlight through their back, and torches light thin
  panels from behind. The fog behind glass is correct, and cracks show on glass while you break it.
- The light under water and its fade-in when you dive follow Bedrock's timing.

### Fixes
- Block lights in the air and on surfaces no longer flicker while the camera moves. The shader pack
  now asks Iris for its shadow culling in a form that Iris accepts.
- On Minecraft 26.1.2, Reopen World in the pause menu's Add-Ons list opens the world again. Before,
  it stopped on the loading screen.
- The enchantment glint shows again on Minecraft 26.3 and 26.4 with Bedbug Vibrant.
- On Minecraft 26.4, water takes the colour of its own biome again where biomes meet.
- With Mesa drivers, point lights reach the air and no longer shine through walls.
- Bedbug Vibrant reads its textures with its own filtering everywhere, also where the game had left
  its own behind.

## v1.8.19

### Fixes
- The Minecraft 26.1.2 build starts again. Since v1.8.0 it stopped with an error before the title
  screen.

## v1.8.18

### Fixes
- The Minecraft 26.4 build starts again. From v1.8.10 to v1.8.16 it stopped with an error before the title
  screen.

### Settings
- The Vibrant Visuals option tooltips are shorter and say what you see, whether the look comes from
  Bedrock's own files or from an add-on. Block Light Quality explains each level on its own line.
- "Shadow Texel Size" and "Override Add-on Texels" are now "Blocky Shadow Detail" and "Ignore Add-On
  Shadow Detail". Your saved settings stay as they were.
- Video Settings and the Mod Menu screen group the Vibrant Visuals options under Quality and
  Advanced headings, as Sodium's page does.

## v1.8.16

### Vibrant Visuals
- Sun shadows of small things, such as candles and fences, no longer shift and flicker at their edges
  while the camera moves. The shadow map is now laid out in rings like Bedrock's shadow cascades, each
  fixed to the world grid.
- Shadows more than about 12 blocks away are much sharper, close to Bedrock's. Shadows right beside
  the camera are a little less sharp than before. The larger shadow map costs about 1 ms of GPU time a
  frame.

## v1.8.15

### Vibrant Visuals
- Point lights no longer flicker where many torches or lanterns stand close together. Each part of
  the world now keeps the same 24 nearest lights every frame, as Bedrock does.
- Which lights shine and which walls block them no longer change as you turn the camera.

## v1.8.14

### Vibrant Visuals
- A torch, lantern or other point light behind a wall no longer shows as a soft glow in the fog on
  the near side of the wall. With Volumetric Lights or Point Lights, a light now glows in the air
  only where no block stands between the air and the light, as in Bedrock, and a light far down a
  tunnel still lights the fog around it.

## v1.8.13

### Vibrant Visuals
- Leaves take Bedrock's softer face shade and corner shadow, so the undersides at the edge of a tree's
  crown keep their green at dusk instead of turning grey.

## v1.8.12

### Vibrant Visuals
- Leaf undersides under a tree's canopy take the sky light Bedrock gives them: each corner of a face
  takes the brightest light around it, so they no longer read too dark.
- The water fog eases as Bedrock's does while you are under water, over real time, and starts from
  its first stage as you go under.
- The motes in the water drift smoothly from frame to frame.
- Your own shadow in first person keeps to the box Bedrock casts it from.
- With Point Lights+, the floor under a lantern or a torch is no longer drawn as a dark square.

## v1.8.11

### Add-ons
- Turn add-ons on or off from the pause menu's Add-Ons screen in a world you host. **Reopen World**
  applies the change at once.
- Add-ons that are installed but off in a world stay out of it: `/give`, `/setblock`, `/summon` and
  other commands neither suggest nor accept their items, blocks or mobs.
- Items a script or a command locks stay in your inventory or in their slot, and items marked to be
  kept stay with you when you die. The tour's guide book uses both.
- The Vibrant Visuals Tour's guide book lands at your feet when your inventory is full.
- A script's timed callbacks run on time when another callback is slow, so Villager News no longer
  leaves an invisible wandering trader behind.

### Vibrant Visuals
- The cracks on a block you mine darken it as Bedrock's do, by the crack texture once, over the
  block's own light.
- The fire over your view while you burn is Bedrock's fire box: coloured, see-through, behind your
  arm and the item you hold. Burning mobs glow.
- On Minecraft 26.3, the Vulkan graphics API with Iris 1.12 draws Bedbug Vibrant at 1.5 to 2 times
  the frame rate of OpenGL. Video Settings and the README recommend it there.
- Leads are drawn again with the Bedbug Vibrant shader pack, where only their shadow showed.
- Only the blocks Bedrock makes point lights (torches, candles, lanterns, the end rod, sea pickles,
  soul, redstone and copper lights) are point lights. Brown mushrooms and glowstone no longer light
  their surroundings far too brightly.

### Downloads
- Bedbug is on CurseForge as well as Modrinth.
- Every release carries a signed record of the workflow and commit that built each file, a signed
  list of the libraries inside each jar, and a signed `SHA256SUMS`. The README's "Verifying a
  download" says how to check a jar from any of the three sites.

## v1.8.9

### Vibrant Visuals
- The cracks on a block you mine darken the block in its own light, instead of tinting it an odd
  colour.
- The fire over your view while you burn is coloured and see-through again, where it turned the
  frame black and white.
- New Block Light Quality choice, Point Lights+: torches and other lights cast shadows behind solid
  blocks. Bedrock offers this setting but never picks it on PC, so it is off by default.

### Downloads
- The jar is now called `bedbug-<version>+<minecraft>.jar`.

## v1.8.8

### Vibrant Visuals
- Under water, the light on the floor breaks into short dashes, as in Bedrock, and the water's surface
  seen from below breaks into streaks. Block normal maps from Bedrock's materials now load, so blocks
  and water are no longer drawn flat.
- Light reaches water and mobs sideways through water from an open shaft, so a flooded cave is no
  longer black away from the opening.
- Thin leafy blocks with a subsurface share glow when the sun is behind them.
- Open air has Bedrock's faint haze, which thickens in rain. An add-on's fog takes the haze away past
  its own end, so the sky stays clear under a short add-on fog.
- The sun fades out over its last few degrees above the horizon and the moon takes over, as in
  Bedrock. Clouds cast no shadow at night.
- Clouds stand on Bedrock's grid of 16 blocks and drift at Bedrock's speed.
- Water fog thins with depth and clears after you go under at Bedrock's pace. Fog changes ease in.
- Mirrors and water reflect the real sky below the horizon. Lava and powder snow fog in their own
  colour.
- Rain and snow are lit as in Bedrock, and the specks under water drift in layers on a current.
- Glass, ice and other see-through blocks use their materials and reflect the sky.
- Water blends between biomes over Bedrock's 16 block cells.
- The End has Bedrock's sky, lit by the End flash. Stars show at night.
- Flames and other particles glow by their materials, and an enchanted item's glint is lit like the
  item.
- The shadow quality presets match Bedrock's.

## v1.8.7

### Minecraft versions
- Minecraft 26.4 is supported.

### Vibrant Visuals
- Bloom works as in Bedrock: a glow in six steps, added after the exposure. Bright light now spreads a
  soft glow far across the frame, so a sunset sky looks like Bedrock's.
- Clouds cast shadows on the ground.
- Sun shadows use Bedrock's settings for each distance from the camera, and faces turned toward the sun
  get Bedrock's shadow offset, so shadows sit closer to Bedrock's.
- Under water, small specks drift in the water round you, as in Bedrock.
- The light the camera sees follows a change of light at Bedrock's speed.
- Rain no longer adds Java's own fog over the frame. Rain and snow get Bedrock's distance fog in its
  place, and snow and rain scenes look the same each time.
- An add-on's fog reaches the shader pack every time the game starts. Before, it was used on some
  starts and not on others.
- Water seen from above has Bedrock's colour. It was too blue.
- Lanterns, soul lanterns and copper lanterns glow.
- Each face of a block takes its shade in every light, the sun and point lights included.
- Glowing blocks such as torches and end rods glow as bright as in Bedrock.
- Walls in daylight no longer reflect too much light from the sky.

## v1.8.6

### Vibrant Visuals
- Fog blends the fog settings of 27 places round the camera, as Bedrock does. Fog, water colour and the
  air change gradually across biome borders.
- Rain and snow fog follows one weather weight that eases over a few seconds and counts the weather
  round the camera, not only at the camera's own block. A new world starts with no weather fog.
- The sun lights the world by its colour times its brightness. An orange sun at sunset gives less light
  than before. The dense fog of the pale garden is no longer too bright.
- The fog distances clamp in rain as in Bedrock, and the clouds fade out at Bedrock's distance in rain.
- The water fade-in when the camera goes under water comes from its own fog setting.
- The lighting, the sky and the colour grade blend over the corners of the camera's 16-block cell,
  as Bedrock blends them.

### Other
- New README and gallery pictures, taken with every Vibrant Visuals setting at Ultra.

## v1.8.5

### Vibrant Visuals
- Under water, the sky ambient light takes the colour of the water fog, as in Bedrock.
- When the camera goes under water, the under-water light fades in, and the fog colour blends across
  biomes.

### Fixes
- On Minecraft 26.3, the mod reads the water fog colour correctly. This fixes the failed v1.8.4 build,
  which was not published.

## v1.8.3

### Vibrant Visuals
- Water in shade takes the sky light that spreads through it, so a shaded pool is no longer dark teal.
- Point lights fade out at the edge of Java's light reach, with no hard edge on the floor.

### Add-ons
- Equipment filters (`has_equipment` and the filters like it) read every slot of a group such as
  `armor` or `hand`, and an empty slot counts only where the entity can wear something.
- One reader handles every way Bedrock writes an equipment slot name.

### Other
- Each server keeps its own state, so a world opened after another starts clean.

## v1.8.2

### Performance
- The server tick is about three times faster with add-on mobs (15.5 ms to 5.3 ms in a busy test world).
- The render thread does less work each frame.

## v1.8.1

### Vibrant Visuals
- No bright ring round a high sun.
- Polished metal keeps its colour in a bright highlight.
- A face the sun lights from the edge no longer changes its light with the camera angle.
- Clouds hide the water below them, and ice and glass take Bedrock's light, so they do not glow at night.
- Ray Traced reflections fade into screen-space reflections near the edge of their reach.

### Vibrant Visuals Tour
- The materials scene says which blocks are made for the tour.
- The pergola's lantern hangs from a slat.

## v1.8.0

### Vibrant Visuals
- Vibrant Visuals draws only with the Bedbug Vibrant shader pack (Iris).
- Bedbug can download Mojang's own default visual files and block materials, after the player agrees.
- Water matches Bedrock more closely: the surface, far water, night clouds, and how deep water looks.
- Screen-space reflections continue past nearer objects that hide part of the reflection.

### Add-ons
- The jar carries the Bedbug Showcase and the Vibrant Visuals Tour. Both are off in new worlds.
