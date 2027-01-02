# Working on this repository

A Fabric mod that loads Bedrock `.mcaddon` files at runtime, built for six Minecraft versions from
one source tree. Read `README.md` first for what the mod does; this file is about how to change it.

## Commands

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@25   # macOS; Gradle has to run on Java 25 or newer
export JAVA_HOME=/usr/lib/jvm/java-27-openjdk   # the Linux equivalent; the tools read it too

./gradlew build                 # all six versions, plus checkstyle and the tool parse gate
./gradlew check                 # verification only
./gradlew :26.2:compileJava     # one version, for fast iteration
./gradlew :26.2:runGameTest     # the in-game tests, headless, part of check
./gradlew :26.2:runClientGameTest   # the client game tests, in a window, part of check
./gradlew :26.2:runServer       # loads the mod headless
./gradlew :26.2:runClient       # opens a window
```

Jars land in `versions/<minecraft>/build/libs/`. Gradle downloads the JDKs each version needs.

**A dev run carries other mods.** `companionMods()` in the two buildscripts installs Sodium, Iris,
Lithium, Ferrite Core and the rest into every `runClient`, `runServer` and `runGameTest`, so what
starts is a modded game rather than this mod alone. None of them is compiled against and none is in
the jar. `verify.py companions` is the mode that reads their half of the log back.

Running two `:<version>:compileJava` tasks back to back in one shell hits a Loom cache lock and
reports a failure that is not real. Use `./gradlew build`, or one version at a time.

To try a real pack, drop a `.mcaddon` into `versions/<minecraft>/run/addons/`.

## Linting, and why there is no formatter

**Checkstyle**, configured in `config/checkstyle/checkstyle.xml`, running as part of `check`.

**javac fails on every warning** for the 26.x targets: `-Xlint:all,-deprecation,-removal,-classfile`
and `-Werror` on every compile task, set in `gradle/mod.gradle.kts`. `deprecation` and `removal` are
off because Mojang marks internal and game test methods deprecated with no replacement on any
supported version, and `classfile` because Gson's jar names annotations from a library that is not
on the classpath. 1.20.1 and 1.21.1 compile with javac's defaults. Fix a warning at its cause; a
`@SuppressWarnings` needs a comment saying why the code cannot be written without it. Traps:

- A doc comment on a record component, or one left above another member, is a `dangling-doc-comments`
  error. Comment a record component with `//`.
- A resource held only for its scope is a `try` warning unless it is named `_`. `src/main` also
  compiles for Java 21, where `_` is a preview feature, so there close it in a `finally` instead.
- `AddonEntity` and `AddonBlock` are sealed so their constructors may hand out `this` (`this-escape`).
  A class a mixin accessor is cast from cannot be final or sealed; keep its constructor package-private.

**There is deliberately no auto-formatter.** Stonecutter rewrites `src/main/java` in place for
whichever version is active, so a tool that rewrote source would produce different output depending
on which version happened to be active, and the committed form has to stay the 26.2 one.

Two consequences, both already handled in the config:

- **Checkstyle only runs for the checked-out version.** Linting a generated form reports an import
  the 26.x branch needs as unused in the 1.20.1 form, and back again.
- **`UnusedImports` is suppressed for files carrying a whole alternative class body**, listed in
  `config/checkstyle/suppressions.xml`. Checkstyle reads a comment as nothing, so an import only the
  commented branch needs looks unused.

Mixin injectors are named `mcaddon$doThing`, which Mixin requires and the `MethodName` pattern
allows.

## Stonecutter

`settings.gradle.kts` lists the versions. `vcsVersion` names the form committed to git, currently
26.2, so **write source against the newest names** and let the string replacements in
`build.remap.gradle.kts` rename downward.

```java
//? if >=26 {
return level.getOverworldClockTime();
//?} else {
/*return level.getDayTime();
*///?}
```

The closing `*/` is glued to `//?}`. `else if` chains work.

Two traps:

- **`stonecutter.gradle.kts` does not execute its body.** Shared build logic goes in
  `gradle/mod.gradle.kts`, which both buildscripts apply.
- **Switching the active version dirties the tree and switching back does not restore it.** Run
  `git checkout -- src/` afterwards and check `git status` is clean.

A call whose spelling differs between versions belongs in the `platform/` package, one class per
theme: `PlatformCommands` (commands, permissions, the scoreboard), `PlatformWorldgen` (worldgen
data, structures, templates), `PlatformLoot` (recipes, loot, trades, enchantments),
`PlatformRegistries` (building items, blocks, entity types and packs), `PlatformMobs` (entities, mobs
and goals), `PlatformRender` (drawing) and `PlatformClient` (screens, worlds, client resources), with
`Platform` for ids, clocks, chunks and what fits no theme. A `Platform*` method stays a shim: logic
with a version branch in it lives on the type that owns it and carries its own branches
(`PackCommand.ReadLine`, `Painter`, `ChunkHold`, `JigsawSettings`, `JavaGameRules`). A whole class
that differs (the entity renderer, the network channels) carries two bodies instead.

**A branch must not start a line with `?`.** Commented, it reads `/*?`, which Stonecutter takes for
one of its own comments, and the switch fails with "Unclosed scope". Branch whole statements, not
the half of a ternary.

**A branch holding nothing but `//` comment lines loses the slashes in the other form.** Stonecutter
reads such lines as commented code and uncomments them, which leaves bare prose for javac. Keep at
least one line of code in every branch, or put the comment outside the branch.

**Testing a version other than 26.2 means switching to it.** The unit, game and client game tests
run for the active version only, so `./gradlew "Set active project to 26.3"`, run them, and
`./gradlew "Reset active project"` before committing. While switched, the 26.3 branches are the live
code and the 26.2 ones are commented, so an edit made then is written in that form.
`tools/on-version.sh <version> <gradle task>...` does the switch, the tasks and the switch back
(`Reset active project` and `git checkout -- src/`) in one call, and refuses while `src/` holds
uncommitted changes, which the switch back would throw away. Commit first, then check another version
with it.

**What 26.3 moved**, each handled where it is used:

- The GPU API left `com.mojang.blaze3d` for `com.mojang.renderpearl.api`, a pipeline is compiled
  when first used rather than registered, and `PoseStack.mulPose(Quaternionf)` is `rotate`.
- The window and input moved from GLFW to SDL, so key and mouse button numbers are SDL's: the left
  button is 1, not 0. A test presses a button or a key by its `InputConstants` name, never by number.
- A player's swing starts on the server, so the swing event listens in the packet listener's
  punch, use and interact handlers.
- Brewing is a recipe type, and fuel and composting are item components naming entries the
  converter writes.
- A living entity's hurt cooldown is `damageCooldownTime`; `invulnerableTime` is a separate guard.
- `blocksMotion` is the `minecraft:blocks_motion` block tag, the piston reactions carry Bedrock's
  names, colour environment attributes are vectors and a biome's spawns are an environment attribute.
- Cooking recipes must state their time, and `recipe_unlocked` names its recipes under `recipes`.
- A multi-noise source picks a biome only through the `BiomeResolver` its `createResolver` and
  `createResolverForChunk` return, and `getNoiseBiome` takes a `Climate.TargetPoint` rather than a
  sampler. `MultiNoiseBiomeSourceMixin` wraps both resolvers there. Fabric still puts the world seed
  on the `Climate.Sampler` they are given. A mixin's method string is not checked when it compiles,
  so a target 26.3 removed shows only as the game failing to start.
- Java ships the cushions, the poplar wood, the shrubs, the shelf mushroom, the straw bed and the
  wool and concrete slabs and stairs, so none of them is Bedrock's own on 26.3.
- Armour trims left the `armor_trims` atlas for `PalettedTextureManager`: a model submit carries a
  `UvMapping` (a palette texture's slot) rather than a sprite, a trim pattern's `.mcmeta` names its
  base palette, and the palettes moved to `textures/palettes/`.
- Sodium's 26.3 build wraps the whole of `EntityRenderer.shouldRender` and refuses an entity whose
  box lies in no section of its render graph, where its 26.2 build wrapped only the first frustum
  test, so the leash test after it drew a led mob. `SodiumEntityCullingMixin` answers Sodium's
  `isEntityVisible` for what `PlayerCamera.drawsFromAfar` names.

**What 26.4 moved**, each handled where it is used. 26.4 builds against Mojang's full release and
is released like the other 26.x targets. It needs Loom 1.19, which needs Gradle 9.8; Loom 1.19
writes the client game test argument file only inside its own launch, so `gradle/mod.gradle.kts`
asks it to write the file before the sharded launch. Fabric Loader is 0.20.1 there. Sodium's config
API and Iris's API are compiled against their 26.4 builds. No 26.4 build of Terralith exists yet, so
its property is empty. Nothing the mod calls changed between `26.4-rc-1` and the release.

- **Commands are parsed for a `ParseContext`** and run as the source afterwards. Java keeps no
  `CommandDispatcher` once it has built its command set: it converts the tree into a `ParseBox` and
  a `SuggestionBox`. `server.BedrockTree` converts its own tree the same way, keeping the Bedrock
  suggestions, is tied to the command set by `CommandsMixin` as that is built, and hands back
  `ParseResults` whose source is the `ParseContext`, so `PackCommand.ReadLine` carries the real source.
  `PlatformCommands.runJava` runs a line on Java's own tree. `Commands.performCommand` is static and takes
  the source, the parsed line and the text.
- **A node's requirement must be a `PermissionProviderCheck`**, so every `requires` is
  `PlatformCommands.requiring(level)` on all versions.
- **Java's argument builder refuses an argument it cannot send a client.** Brigadier's own types are
  refused through `Commands.argument` (Fabric checks), and 26.4 has its own `StringArgument`,
  `IntegerArgument` and the rest. `/bedrock` takes `StringArgument.greedyString()` and its
  suggestions are a `ServerOnlyCustomSuggestion`. Bedrock's commands are never sent, so they are
  built with `BedrockTree.argument`, which skips the check. The conversion refuses a redirect to a
  node outside the tree, so a Java alias of a command the Bedrock tree replaces (`tp`) leads to the
  Bedrock one, and a Java command leading anywhere else outside the tree is left out.
  `SharedSuggestionProvider` is `SuggestionContext`, `ResourceKeyArgument` is `ResourceArgument`.
- **Block sounds are a registry**: `SoundType` became `BlockSoundSet` keys (`BlockSoundSets`), and a
  state's `getSounds()` answers the key. `BlockSounds.of` answers a key on 26.4.
- **A client is no longer told the scrambled biome seed** (`CommonPlayerSpawnInfo.seed` is gone, and
  biomes are stored per block), so `query.get_level_seed_based_fraction` reads `LevelSeed`, which
  the server sends each player as they join.
- **A client's level can answer `minecraft:plains` under a player just sent to another dimension**,
  with the chunk already counted as loaded, for a few ticks before the dimension's biome arrives.
  A client test that reads the camera's biome waits for the biome it expects
  (`LightingClientGameTest` waits for `minecraft:the_end`).
- **Natural healing is `healNaturally`**, which food, taming and the self-mending mobs call and which
  never calls `heal`, so `LivingEntityMixin` hooks both.
- **Java steps a mob out of water onto a bank only while it jumps**, so `Buoyancy.holdOffTheBank`
  stops any rise against a bank Java's step out would take.
- **A standing mob's body no longer settles to its yaw**, and a mob is made facing a random way, so
  `BehaviourGameTests.spawn` turns its head and body to the way it is placed.
- `LivingEntity.canBeAffected` is final; `AddonEntity` refuses an effect in `addEffect` and
  `forceAddEffect`.
- Loot conditions answer `constantValue` and conditions and functions `validate`. Placements state
  `modifyXzDomain`, which a biome refuses past -16 to 31; a feature rule's scatter states the
  chunk it places in.
- Structure templates are made by reading (`StructureTemplate.load`, static) or capturing
  (`createFromWorld`) and kept with `StructureTemplateManager.store`; `getOrCreate` is gone
  (`PlatformWorldgen.templateOf`, `captured`, `storeTemplate`).
- `Mth.clamp` is gone; every clamp is `Math.clamp`, which throws on bounds given the wrong way round,
  so the clamps whose bounds come from a pack use `min` and `max`.
- Flowing water and lava are the same fluid as the source (`Fluids.FLOWING_*` is gone), a `Slot`
  names its `Section`, the transfer packet carries properties, `DyeColor`'s colours are in
  `CommonColors.TEXTURE_TINT_COLORS`, `WorldGenerationContext` is `VerticalAnchor.Context`,
  `Item.Properties.spawnEgg` is `spawns`, `LookControl` is an interface whose target is
  `getWantedPosition()`, and a `MultiNoiseBiomeSource` resolver is a `NoiseBiomeResolver`.
- `DynamicTexture` is gone. An image made at runtime is `TextureResources.from2dImage` registered
  through `registerProvider` with an `ExternalTextureProvider`, and its owner closes it
  (`client/render/MadeImages`, for every version). A method of a class a server loads must not hand
  a client object where a supertype is taken: verifying the class then loads client classes on a
  dedicated server, and the mod does not start.
- `RenderPipeline` moved back to `com.mojang.blaze3d.pipeline`, and `RenderPipelines` moved to
  `net.minecraft.client.renderer.pipeline`. A render pass takes a `RenderPassLayout`
  (`RenderPassLayouts.COLOR_ONLY`), and `getCompiledPipeline` takes the pass's `activeSubpass()`.
- Entity renderers and particle providers are client registries (`BuiltInClientRegistries`), frozen
  once the client has started. Fabric's `EntityRendererRegistry` is gone
  (`PlatformRender.registerEntityRenderer`). A late add-on writes into them through
  `RegistryEdits.adding`. One provider value cannot be registered under two names.
- `Renderable`, `extractWidgetRenderState` and `extractContents` take only the graphics, and the
  pointer is `graphics.mouseX()`. `Screen.addRenderableOnly` is gone (`PlatformRender.addRenderable`),
  and so is `isHoveredOrFocused`. Fabric's HUD element has no delta. `GridLayoutTab` has no title
  constructor. `extractEntityInInventoryFollowsMouse` moved to `EntityPortraitWidget` and reads the
  pointer only, so the paper doll works out its turns itself.
- `FogRenderer.setupFog` gained a trailing boss-fog boolean, and `Camera.getFluidInCamera` is
  `getFogType`. Colour grading reads the biome of the middle block of each 4 by 4 by 4 cell.
- `ContextualBar.extractBackground` and `extractRenderState` lost `DeltaTracker`,
  `ChatComponent.extractRenderState` lost its two mouse ints, and `blitSprite` takes a
  `GuiPipeline`. `ChunkGenerator.getBaseHeight` is gone; tests use `getFirstFreeHeight`.

## Verifying a change

`tools/checkall.sh` runs all of them in the order that fails fastest, which is what to reach for
before saying a change is done. Every census runs there with `--strict`, so a gap Mojang publishes
fails the run until it is answered or named with the reason Java cannot answer it.

**The suites run on the home cluster too, with no window on any desktop.** The Check workflow
(`.github/workflows/check.yml`) runs two jobs side by side. `client` runs the client game tests on
the `home-k8s` runner scale set: one pod per run on server4, 12 CPUs and 20 GiB, a JDK, Xvfb and
Mesa's software renderers, three runs at once at most. `checks` runs checkstyle, the unit tests, the
server game tests and the censuses on a GitHub-hosted `ubuntu-latest` runner, which the repository
being public makes free. The cluster side is `gitops/infra/arc` in `homelab-gitops`, whose README
holds the limits.

**Every released version's client is started.** A mixin whose target a Minecraft version no longer
has stops that version's client, and often before the title screen. `MixinAuditClientGameTest` calls
Mixin's audit, which loads every class any mixin targets, so it also catches a screen no test opens.
`client-start.yml` runs that one class for each version in `RELEASED` (read from `release.yml`) on
GitHub-hosted runners, under Xvfb and Mesa, on pushes to `ci/**`, on pull requests and as the job
`release.yml` needs before it builds. The unit and server game tests cannot see a client mixin. By
hand, with that version active:
`./gradlew :26.4:runClientGameTest -PclientTests=MixinAuditClientGameTest -PclientShards=1`.

Two more workflows scan the repository, on GitHub-hosted runners. `scorecard.yml` runs OpenSSF Scorecard
weekly and on every push to master, publishes the result to the Scorecard viewer behind the README badge
and uploads the SARIF to code scanning. `codeql.yml` runs CodeQL weekly, on pushes to master and on pull
requests, for Java (`build-mode: none`, so no Loom build runs) and for JavaScript, which covers the
script runtime and the tools. Every action in both is pinned by commit SHA with its tag in a comment.
`check.yml` follows the same rules: a top-level `permissions: contents: read`, pinned actions, checkouts that
keep no credentials, and `gradle/actions/wrapper-validation` before Gradle runs, which checks the committed
`gradle-wrapper.jar`, the one binary in the repository. `.github/dependabot.yml` bumps the action pins
weekly in one pull request and leaves the gradle ecosystem out, since the Minecraft and mod versions are
pinned by hand per target. A new action goes in pinned the same way.

```bash
# Any commit: push it to a branch under ci/. That runs checkstyle, unit, server and client for 26.2.
git push https://github.com/Mechazawa/bedbug.git HEAD:ci/<name>
# Another version or a part of it (the workflow file must be on master for this form):
gh workflow run check.yml -R Mechazawa/bedbug --ref <branch> -f version=26.3 -f suites="server client"
gh run list -R Mechazawa/bedbug -w check.yml -L 3          # the run id
gh run watch <id> -R Mechazawa/bedbug --exit-status       # waits; the run goes on without it
gh run view <id> -R Mechazawa/bedbug --log-failed | tail -50
gh run download <id> -R Mechazawa/bedbug -D scratchpad/<branch>/run-<id>   # reports and game logs
```

A run of the default set takes about 20 minutes once a cluster runner is free: the `checks` job
takes under 4, and the `client` job starts its clients half a minute in (the compile comes from the
build cache) and runs three shards of about 19 minutes each on Mesa's software renderer, about 52
minutes of client test classes in all. The largest is SunShadowsClientGameTest, at about 15, which
holds a shard nearly to itself. Two shards on the same runner take about 25 minutes.
A client test that fails on the cluster and passes on a desktop GPU usually depends on the renderer's
pace or precision. Run it locally on Mesa's software renderer, which reproduces the cluster's results,
by putting `__GLX_VENDOR_LIBRARY_NAME=mesa LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe` in front of
`./gradlew`; the client's log then names `Mesa` as its driver.
Where that still passes and the cluster fails, run the test inside the runner image itself, which
carries the cluster's Mesa (25.2.8) and sets `LIBGL_ALWAYS_SOFTWARE=1`, `SDL_VIDEO_FORCE_EGL=1` and
`ALSOFT_DRIVERS=null`. The worktree is mounted at its own path, so Loom's caches in it stay valid. The
container needs a Gradle home of its own, a copy of `~/.gradle/caches/modules-2`, `~/.gradle/wrapper` and
`~/.gradle/jdks`: one shared with the host's daemons waits forever on their locks. `xvfb-run` waits for
a signal that never comes as another user, so the display is started by hand:

```bash
W=$PWD G=~/.cache/bedbug-ci-gradle    # G: the copied Gradle home
docker run --rm --user $(id -u):$(id -g) -e HOME=/tmp -e GRADLE_USER_HOME=$G -e LP_NUM_THREADS=6 \
  --memory=20g --cpus=12 -v $W:$W -v $G:$G -w $W --entrypoint bash ghcr.io/mechazawa/arc-runner-gl:latest \
  -c 'Xvfb :99 -screen 0 1920x1080x24 -nolisten tcp & sleep 2; DISPLAY=:99 ./gradlew --no-daemon \
      :26.2:runClientGameTest -PclientTests=<Class> -PclientShards=1' > <log> 2>&1
```

`--memory=20g --cpus=12` and `LP_NUM_THREADS=6` are the runner pod's limits and its two clients' share of
its CPUs. A shard's classes, in the order the cluster ran them, are its `output.log`'s `Client game test
started` lines, which `-PclientTests` takes in that order.
`census` runs against the `bedrock-samples` the cache holds, or clones today's when it holds none, so
it can fail on a name Mojang added after the copy in your `scratchpad/`.

`suites` takes `checkstyle`, `unit`, `server`, `client` and `census`; `gradle-args` passes more,
such as `-PclientShard=1/2`. Each job keeps an artifact, `checks-<version>-<attempt>` and
`client-<version>-<attempt>`: `versions/*/build/reports`, the test results, the game test logs, the
client shards' `output.log` and the client test seconds measured from them, any `hang-*.txt`, crash
report or JVM fatal error report (`hs_err_pid*.log`), also when the run failed. A second push to the same branch cancels the run before it. A run ends when the pod does:
nothing is kept on the runner.

What a run keeps between runs: `tools/ci/gradle-cache.sh` copies a snapshot of the Gradle home, the
shared Loom caches and the census material off the runners' cache volume at the start and writes a
new one when the build files changed or the last one is a week old. Task outputs go to a Gradle
remote build cache in the cluster's Garage (`/opt/ci/s3-build-cache.init.gradle.kts` in the runner
image, which changes nothing in the build itself).

**Do not build while a game is running.** A dev client and a dev server read their classes out of
`versions/<version>/build/`, and a build that replaces those underneath a running game gives it a
`NoClassDefFoundError` the moment it next needs one of them. That reads as a failure of whatever was
being checked rather than as what it is. `--quick` stops after the build and the censuses; `--scenes` adds the
in-game scenes, which open a window.

**A worktree that has been built in costs about a gigabyte and a half.** Four versions of Minecraft,
their libraries and their run directories are all per checkout, so a handful of worktrees left
around fills a disk, and everything then fails at once in ways that look like anything but a full
disk. Remove a worktree as soon as its branch is merged: `git worktree remove --force <path>`, or
`rm -rf <worktree>/versions/*/build` to keep the checkout and drop only what a build can make again.

**Run `tools/seed-worktree.sh` once in a new worktree, before its first build.** `wt add` runs it
by itself through `.wt-post-add`; a worktree made any other way runs it by hand. It copies the
Loom downloads and remapped companion jars (`.gradle/loom-cache/{minecraftMaven,remapped_mods,natives}`)
from the main checkout with reflinks where the filesystem has them, which takes a first
`./gradlew assemble` from about 65 seconds to about 16. It is safe on a worktree that already holds a
full copy of the main checkout, and it deletes what such a copy gets wrong: `.gradle/loom-cache/projects`
and `versions/*/build/loom-cache` hold absolute paths to the checkout that made them, and
`versions/*/build/{run,reports}` and `versions/*/run/{saves,world,.mcaddon,logs,crash-reports}` are
worlds and caches of that checkout. Loom writes the first two again on the next build. The worlds and
caches are removed only on the first run in a worktree, which `.gradle/seeded-worktree` records by the
worktree's path, so running it again keeps the worlds the worktree made itself. Build outputs
are not copied, since the Gradle build cache restores them and execution history is keyed by absolute
path. Run it while the main checkout is not building.

These are the checks it runs, and what each one catches:

- **`./gradlew build`** compiles all six versions and runs every test on each of them: the unit
  tests for the checked-out form, and the game tests for all six. The game test task builds
  `tools/testpack` into its own run directory first, so the tests that assert on a loaded add-on have
  one; with no pack each of those succeeds without asserting., which is what catches a call that exists on only
  one of them.
- **`./gradlew :26.2:test`** runs the unit tests in `src/test/java/`, for the checked-out version
  only, for the same reason linting is. They cover what is a function of its input rather than of a
  running game: the Molang evaluator, the Targa and Ogg readers, the command translation, the labPBR
  channel arithmetic, the biome and fog colours, the band of height a dimension states, manifest
  reading and pack order. Anything needing a world belongs in the game tests instead. A test needing
  the registry calls
  `SharedConstants.tryDetectVersion()` and `Bootstrap.bootStrap()` in a `@BeforeAll`, which is
  enough without launching the game.
- **`./gradlew :26.2:runGameTest`** runs the Mojang game tests in
  `src/main/java/at/ioexception/mcaddon/gametest/`, headless, against a real world. The run takes
  one class or one test at a time through Fabric's selector property, which the forked game reads
  from the environment: `JAVA_TOOL_OPTIONS='-Dfabric-api.gametest.filter=mcaddon-gametest:bedrock_command_game_tests_*'`
  in front of `./gradlew :26.2:runGameTest`. A test's id is `mcaddon-gametest:` (the test mod lists the classes, so
  Fabric names them under its id) and its class and method names in snake case, joined by an
  underscore. A one letter word joins the next one: `aScriptReadsAComponent` is
  `a_script_reads_acomponent`. The filter takes one pattern, not a list. `check` depends
  on it, so a failing one fails `./gradlew build`, and it is gated to the checked-out version like
  everything else. What it covers is the half a unit test cannot reach: that `/bedrock playanimation`
  and `/bedrock event entity` still parse and run, that Java's own tree reads none of Bedrock's
  commands or selector arguments and lets a player with no operator level run only what Bedrock allows every player through `/bedrock` (`PlayerCommandGameTests`), that an entity
  event no pack declares is answered instead of thrown, that delivering a tick's data-driven triggers ends, that a script failing inside the
  tick costs the tick rather than the server, and that a converted dimension and its dimension type
  decode through this version's own codecs, whose field lists differ on each of the four.

  **A game test run that stops moving ends itself.** `runGameTest` sets
  `mcaddon.serverHangMinutes` (3, or `-PserverHangMinutes=<n>`), and only then does
  `gametest/ServerHangWatchdog` start. Once no server tick has ended, or no test has finished, for
  that long it writes every thread, locks included, to `hang-<timestamp>.txt` in
  `versions/<version>/build/run/gameTest/`, logs `GAME TEST HANG: <file>` at `ERROR` with the test
  class on a stack, the tests running and the tests waiting to start, logs the server thread (and
  the thread holding what it waits on) so a CI log shows it, and halts with exit code 124.
  `gametest/HangDump` writes the dump for it and for the client's `HangWatchdog`.

  **A test waits for its chunks with no timeout.** Mojang's `GameTestInfo.tick` starts a test only
  once `areEntitiesActuallyLoadedAndTicking` holds for every chunk under it, and counts no tick
  until then. The game test framework forces those chunks with the flag `/forceload` uses, so
  anything letting go of a forced chunk that is not its own leaves the test beside it waiting for
  good while the server ticks on. `/tickingarea` once released its chunks that way, which stopped a
  CI run in a batch with 50 tests left. The areas now hold a ticket of their own
  (`ChunkHold`), and nothing in this mod may call `setChunkForced(..., false)` on a chunk
  it did not force.

  **Hunting a flaky game test.** The whole suite takes about forty seconds, so repeat it. A single
  test runs with `JAVA_TOOL_OPTIONS=-Dfabric-api.gametest.filter='mcaddon-gametest:*<snake_case_name>*'`
  (the id is the class and method in snake case, and the wildcard needs the `mcaddon-gametest:` prefix).
  Adding `-Dfabric-api.gametest.verify=true` runs 400 copies of each match, 100 in each of four
  rotations, at once. A test that reads absolute offsets fails in the three turned copies by
  construction, so read only the unturned ones. Fabric's `@GameTest` allows 20 ticks unless `maxTicks`
  says more.

  Causes found that way:

  - **An entity outside the structure's footprint may not tick.** Fabric's empty structure is 8 by
    8 blocks. A block set past it can lie in a chunk where no entity ticks, and an entity moved
    there keeps whatever state it had, such as being in water. Alone, this fails only when the test
    lands at a chunk edge; in the full suite a neighbour's chunks usually hide it. Keep every entity
    a test reads inside the footprint.
  - **A search for village places reaches the tests beside it.** `move_to_village` takes any bed,
    bell or job site within 32 blocks of the nearest, so a test asserting on its own village builds
    it high enough that no other test's places are in reach. Adding tests moves the grid, so such a
    test can start to fail after an unrelated change.
  - **A flight on the bare structure floor can stop short.** Java's random walks end on no barrier,
    so every spot `avoid_mob_type` picks there lies off the structure, and the partial path to it
    can end against the structure's edge before `max_flee` is reached. About one copy in 130 never
    escaped. A test whose flight has to end lays stone over the structure and starts in its middle.
  - **A flight's search lands on the test floor only now and then.** `DefaultRandomPos.getPosAway`
    keeps a spot only over a block that renders solid, which the barrier floor is not, and its
    default reach of 16 by 7 blocks lands on an 8 by 8 stone floor at the right height in a few
    looks in a hundred. `anEntityFleesOnlyWhatItSeesUnlessToldOtherwise` started its blind rover
    on the bare floor west of a wall three blocks from the edge, and about one copy in 1600 found
    no spot inside 40 ticks. Its rovers state `avoid_target_xz` 3 and `avoid_target_y` 1 and stand
    on stone with room to the west, and every copy then starts its flight within 12 ticks.
  - **The test floor has a hollow under it.** Two blocks under a test's floor is air over solid
    ground, out of the sky and out of reach. A goal picking a random spot by what is around it, such
    as `find_cover` looking for shade three blocks down, picks spots there and walks to the end of a
    partial path. A test of such a goal builds on a floor raised `RAISED` blocks.
  - **A flight on open ground covers a random distance in a set time** (a client game test).
    `DefaultRandomPos.getPosAway` draws a height up to 7 blocks up or down and keeps only a spot on
    ground, so on a flat world many looks find nothing and a kept spot may be one short hop off.
    `GroupGoalClientGameTest` waits for the ember to be 5 blocks off rather than reading it after 40
    ticks, which once found it at 4.6.
  - **A sensor pass runs every ten ticks.** Anything called from `AddonEntity.tick`'s
    `Sensors.INTERVAL_TICKS` block tries at most once in ten ticks, whatever interval the pack
    states. `minecraft:teleport` was there, so a teleport stated for every tick tried four times in
    two seconds and missed all four about one run in sixteen. It now runs every tick on its own timer.
    `minecraft:environment_sensor` and `minecraft:entity_sensor` run every tick
    (`Sensors.everyTick`), as the Bedrock client evaluates them (read from it), and an entity sensor
    subsensor is skipped while its cooldown runs.
  - **An arrow aimed as Java's skeleton aims skims a pig four blocks off.** `performRangedAttack`
    lifts the aim a fifth of a block per block of distance, which at four blocks brings the arrow
    over a pig's back at the height of its top, so the spread decides each shot and about 60 in a
    hundred missed. A test waiting for a hit had one run in hundreds where every arrow of its time
    missed. A test that needs an arrow to land puts the pig two blocks off (`ARROW_REACH`).
  - **A player's attack cooldown starts again when its main hand changes.** `tp:simulated` broke a
    block of dirt and swung at a pig 30 ticks later. When the dirt landed within the player's reach
    it was picked up into the empty hand ten ticks after it dropped, which reset the cooldown about
    five ticks before the swing, and `attackEntity` answered false about one run in a hundred. The
    swing now comes 45 ticks after the break.
  - **A stray blow just before the one a test times takes its health first.** Java's hurt
    cooldown lets a second blow within 10 ticks of the first take only what it deals past the
    first. `aKnockbackRoarSortsWhatItThrowsFromWhatItHurts` timed the roar's strike by the pig's
    first loss of health, and in one CI run of the whole suite something outside the test took
    health from the pig five ticks before the roar struck: the pig still ended three down, and the
    strike read five ticks early (1174 for an end at 1189). A test timing a blow tells it by who
    dealt it (`getLastHurtByMob`), not by the first loss of health. Hitting the pig for one from the
    test five ticks before the strike gives the same reading every time.
  - **A random draw can be right and the test still lose.** `go_home` asks `nextInt(reducedTickDelay(interval))`,
    so an interval of 100000 is a draw of 1 in 50001 every second tick, about 1 failure in 600 runs of a
    160 tick test that asserts the roamer stays put. The test pack's homebody states an interval of a
    billion. `aSlimeTurnComesEverySecond...` spotted a turn by a facing change over 0.01 degrees, and a
    turn within that of zero (1 in 1000 per turn, a few turns a run) read as a missed one, a gap of 40
    ticks. It compares the facing exactly now. Check a test's detection threshold against the random
    range it measures, not only the goal's timing.
  - **A steady rate's first particle comes a tick or two of the clip after its start** (a client
    game test). An effect a clip starts fires in a frame, and a steady rate of ten a second owes its
    first particle on the second client tick after that, which is one to two ticks later depending on
    where in a tick the frame lands. `ParticleClientGameTest` measured `tp:wake`'s rise from its own
    lowest particle against a floor of 1.5 blocks, which the latest phase gives exactly, and failed
    one run in three at 1.4999996. A test measuring how far an emitter followed its locator measures
    from where the effect started: the rise is taken over `tp:wake_loose`, which starts in the same
    frame at the same pose and stays there.
  - **A dropped item on generated land does not stay where it was dropped** (a client game test).
    `TourGuideClientGameTest` filled the inventory of a player standing where a new world from
    Create World put them, and counted the guide books the tour leaves at the feet. The seed is new
    each run, and in one CI run the book left the tour's reach of 8 blocks (a fall, or water carrying
    it), so the tour gave another, as it should. The test stands the player on `Stage` first and counts
    books by the tour's own measure, the distance from the feet. A test that counts dropped items
    stands its player on a floor it built.
  - **A random tick grows a crop under a test.** `aFertilizerUsesItsBlockNoMoreThanItsMostUses` counts
    bone meal by a sweet berry bush's age, and random ticks grew the bush a stage in 8 of 400 copies.
    It runs in `mcaddon:gametest/no_random_ticks`, a test environment setting `random_tick_speed` to
    nothing, which puts it in a batch of its own. A test counting a crop's growth runs there.
  - **Every mock player joins at the world's spawn.** `makeMockServerPlayerInLevel` places the
    player at the level's spawn point, not in the test's structure, so the mock players of every
    test stand together, and what one drops (a death's items, a cursor stack dropped as the player is
    removed) lies beside all the others. `ItemLockGameTests` counted every item within three blocks
    of its player and read two dirt of its neighbours as leaked; it counts only items carrying the
    name its own stick was given. A test counting what its mock player dropped marks what it drops.
  - **A mock player is a real player to every test beside it.** `makeMockServerPlayerInLevel` adds
    the player to the level, so a tempt, a look or a follow reaching past the structure sees the
    players of the tests beside it. A snowball held next door drew `aFloatTemptReachesAndStopsAsFarAsItsPackSays`'s
    drifter away and then calmed it down. Such a test stands high enough that its reach, height
    included, holds no other test's player.
  - **A weather environment puts back the weather it read off the rain level.** Mojang's
    `TestEnvironmentDefinition.Weather` records the weather as its batch starts through
    `isThundering` and `isRaining`, which ask whether the levels are past 0.9 and 0.2, and sets
    that weather again, for 100000 ticks, as the batch ends. The levels follow the weather by a
    hundredth a tick. `KeeperGoalGameTests`' rain tests ended with rain falling, so a thunder batch
    starting straight after read the fading rain as the weather before it and left rain falling
    over every batch after it. `anEntityUnderTheSkyWalksInUnderARoofOnlyAtNightOrInRain` then saw
    rain by day and its brute went in. The batches run in an order that changes every run, so this
    failed about one run in eight. A test that sets rain stops it and sets both levels to nothing
    as it ends, and a test that asks about the weather sets the levels it means beside the weather.
  - **A lucky draw of a random search.** `move_to_water` with a `search_count` of 1 draws about 40
    of the 18513 blocks of its box in two seconds, so one roamer beside one water block found it in
    about one run in five hundred. `aWaterSearchLooksAtItsCountOfBlocksEachTick` watches sixteen and
    lets two find it. The copies Fabric's verify mode lays side by side reach each other's pools, so
    a search test fails there several times as often as in the suite.
  - **A client frame may lack the blocks a test placed** (a client game test). Sodium builds a
    section away from the camera over later frames, within a time budget per frame. Its answer to
    Fabric's `waitForChunksRender` (`isBuildQueueEmpty`) counts only the builds waiting in its
    queue: a section marked for a build and not yet handed out, or one being built, is not counted.
    A test reading a wall 29.5 blocks off through volumetric fog found the sky behind it in two
    of four runs of 26.3's first shard, and in none of 15 runs of the class alone. The test source
    set's `CompleteFrames` is the FREX flawless frames entrypoint (`frex_flawless_frames`) that
    Sodium reads as the client starts. With it Sodium builds every pending section before each
    frame, so a frame after `Worlds.waitForChunks` holds every block the client was sent, and four
    more runs of that shard passed.
  - **A block set in a chunk the server let go of is refused, and the command only logs it**
    (a client game test). `CloudCoverClientGameTest` walks the player east one cloud cell at a time
    until a cloud covers its strips, then sets a barrier at x -12 and teleports the player onto it.
    When the walk went past the render distance the server had unloaded that chunk,
    `setblock` answered `That position is not loaded`, and the player fell from the teleport while
    `VibrantShaders.pixelsAt` turned the view from where the eyes were then, so the frame's
    projection put the point looked at near the top of the frame (pixel 427, 43). Two of three
    runs forced to start the walk 120 blocks out failed so; the third kept the chunk, since the
    server unloads on its own clock. The test now teleports first, waits for the server to hold the
    chunk, sets the barrier, teleports again and waits for the client to stand on it. A test that
    builds somewhere the player has not been loads that place first, and a test that stands the
    player somewhere waits for the client to stand there before it turns the view.
  - **A biome's ambient particles cross a pixel a test reads** (a client game test). `tp:glade`
    states white ash, which Java spawns at random in the air of every glade block within 32 blocks
    of the camera. `VibrantWaterClientGameTest` averages eight frames of one pixel over a glade pool,
    and a flake in one of them turned that frame from 41494e to 8c8592, which lifted the average to
    4a5056: two runs in 57 locally, and two CI runs. A test that reads pixels near a biome
    with ambient particles sets the particles to `MINIMAL` and clears them first, as the capture does.
  - **A water mote crosses a pixel a test reads under water** (a client game test). The motes drift
    for as long as the client runs, so where they stand depends on the classes before, and one adds
    blue to the pixel it covers: `WaterLightClientGameTest` read the dim water under a roof as 1a1b36
    where it is 020316, and failed. A test reading dim water from under it takes the median of a
    square (`VibrantShaders.middle`).
  - **The colour grade exposes each view by its own average** (a client game test). With Sun Shadows,
    PBR or point lights on, every frame Bedbug Vibrant lights is exposed, so two views read one after
    the other are brought toward one brightness. Under the bottom fog's `#44AFF5` the water under a
    roof is lit enough for that: on the cluster's software renderer `WaterLightClientGameTest` read the
    roofed view at 396a75 and the view under the hole at 4f6966. A test comparing the brightness of
    two views holds the exposure across both (`VibrantShaders.heldExposure`).
  - **A client can hold a biome before it draws a frame with it** (a client game test). The fog a
    frame is painted with is read from the biomes round the camera as the frame is drawn, so a wait on
    the client's biomes can end before any frame took them. On the cluster `FogClientGameTest` turned
    the easing on straight after filling `tp:glade` back round the camera, and the fog eased from the
    last frame's mix of the glade and the bottom fog, held at 60 blocks, where it should have eased
    from the glade's 24. A test reading an eased fog first waits for a frame painted with the fog it
    eases from.
  - **Process-wide drift state carries over from earlier classes** (a client game test). `VibrantState`'s
    `MoteDrift` moves for as long as the client runs, so where the water motes' layers stood when
    `WaterMotesClientGameTest` began depended on the classes before it, and a mote is 0.03 blocks wide, so
    how many cross the pixels read varied: 15 changed pixels against a floor of 20 after PackAir and
    WeatherLight. The test calls `VibrantState.restartMotes()` first. A test reading pixels of anything
    that drifts on its own clock starts it from its seed.
  - **Two mods' injectors at one return run in an order that changes from start to start** (a client
    game test). Sodium copies the `FogData` at the return of `FogRenderer.setupFog`, where
    `FogRendererMixin` paints the add-ons' fog, and Iris hands that copy to the shader pack as
    `fogStart` and `fogEnd`. At one priority the two ran in either order, so the copy held the painted
    fog in some starts of the game and Java's in others. `VibrantWaterClientGameTest`'s camera then
    stood near enough to the glade pool that a glade place of its fog layer fogged the frame, and it
    read the glade pool either as 41494e or, hazed, as 4c535a, which is within 20 of the plains pool:
    13 failed runs in 24 locally, and two CI runs. The mixin has priority 900, so it runs first, and the
    test's camera stands where every place of its fog layer and every corner of its cell is plains. A
    reading that comes out in one of two values, the same in every frame of a run, points at state
    fixed for the run, such as the order of injectors, rather than at the frames.

  The run directory is `versions/<minecraft>/build/run/gameTest/`. No pack content is committed, so
  the two tests that need one succeed when none is loaded; dropping a `.mcaddon` into that
  directory's `addons/` gives them something to assert against.

  Fabric's game tests carry Mojang's annotation before 26 and Fabric's own from 26 on. The two
  spellings are one pair of string replacements in `build.remap.gradle.kts`, which is why `@GameTest`
  is written with empty parentheses.

  On 26 an annotated method is already a test instance. Fabric registers each one as a
  `Consumer<GameTestHelper>` in `BuiltInRegistries.TEST_FUNCTION` and puts a
  `FunctionGameTestInstance` straight into the `test_instance` registry as that registry loads,
  behind the `fabric-api.gametest` property. 1.20.1 and 1.21.1 have neither registry and neither
  class, so those two targets run the annotation framework Mojang shipped before 1.21.5.
- **`./gradlew :26.2:runClientGameTest`** runs the client game tests in
  `src/gametest/java/at/ioexception/mcaddon/clientgametest/`, which drive a real client through a
  real world with Fabric's `fabric-client-gametest-api-v1`: they create worlds, run server
  commands, wait on the client's copy of an entity, click a screen's buttons by label and measure
  what the renderer would draw. This is where anything only a player reaches is asserted: a form
  that stays open across a button press, a model standing on its feet at its pack's scale, a goal
  that runs only while its group is on. A picture is not a test; assert on the state that produced
  it. **No test calls the test API's `context.takeScreenshot` while a world is open.** It draws a
  frame of its own, and on 26.1.2 Sodium refuses that frame with `Global terrain uniforms have not
  been updated`, which ends the whole shard. A test that needs the frame's pixels reads them through
  `Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), ...)`, as
  `ColourGradingClientGameTest` does.

  **The drawing side is read back through what it hands the frame.** Four helpers in the same
  source set do that, and a test about drawing goes through one of them rather than through a
  screenshot:

  - `client/render/Submitted` extracts an entity's render state the way the level renderer does,
    submits it to a collector that answers every call and keeps two kinds: each piece of custom
    geometry with the render type it asked for and every vertex it wrote (position from the feet,
    colour, texture point, light, overlay), and each item with the pose it was hung at, its light
    and its tints. The same collector takes an item's own render state, which is how an icon is
    asserted, and the overlay is where a hurt entity's red is read.
  - `client/render/ScriptClock` builds the animator the renderer builds for an entity and moves it
    on a tick at a time, so a bone's pose, a script variable or the passes its render controllers
    pick can be asked for at an exact moment instead of at whatever moment a frame happened to land
    on. Its clips' sounds and particles go nowhere.

  `Submitted` extracts at a partial tick of nothing, which is earlier than the frame before it
  drew. An animator therefore never winds its clock back to a moment it has already passed: a clock
  wound back replays a stretch of every clip on the next frame, so each probe would make the clips
  run faster than the world and a test of anything timed would see it happen early. A frame moves
  an animator to `tickCount + partialTick`: `Animators.of` takes the partial tick and reads the age
  off the entity itself, so no caller can add the partial tick a second time.
  `AnimationClientGameTest.frameClock` draws a frame at a quarter and at three quarters of one
  tick and reads the clock half a tick apart.
  - `clientgametest/Born` and `clientgametest/Heard` write down every pack particle the client adds
    and every sound it is asked to play, through the test mod's own mixins in
    `mcaddon-gametest.mixins.json`. A particle is kept with its velocity and lifetime as it was
    before its first tick, and can be drawn into a recording quad state to read its size, its turn
    and its colour. A sound is recorded as the request rather than the playback, because a test
    client may have no audio device and the engine drops a sound before any listener hears it then.

  `RenderControllerClientGameTest`, `AnimationClientGameTest`, `AttachableClientGameTest`,
  `TextureMeshClientGameTest`, `RelativeRotationClientGameTest`, `CullingClientGameTest`, `ParticleClientGameTest`, `FogClientGameTest`,
  `CameraClientGameTest`, the five camera tests named with the test pack below and `ItemAndBlockClientGameTest` are the drawing side's tests; each class's docblock names the pack
  content it reads and what it asserts. Two things about the machine the tests run on: a window
  hidden by the compositor can stall the render thread inside `glfwSwapBuffers` until the server's
  watchdog ends the run, which reads as a hang in whatever test was running, and a dedicated server
  test fails at once when another game on the same machine holds port 25565. Past about four
  clients at once the desktop starves every one of them, so where `~/.claude/bin/cpu-lock` is
  installed each client `runClientGameTest` starts first waits for one of four slots of its
  `minecraft-client` pool across every checkout on the machine (`-PclientSlots=<n>` changes the
  count, and `cpu-lock --status` shows who holds them and who waits).

  **The suite runs as two clients at once.** `runClientGameTest` replaces Loom's launch with its
  own: it reads the command line off the task and starts one client per shard, each in
  `versions/<version>/build/run/clientGameTest-<k>/`, a copy of `run/clientGameTest/` made once the
  packs, `options.txt` and `config/c2me.toml` are in it, with its own `mcaddon.served` and its
  output in `output.log` there. LWJGL unpacks its native libraries into `lwjgl/` there
  (`org.lwjgl.system.SharedLibraryExtractPath`): in the one directory per user it uses otherwise, two
  clients starting at once on a fresh machine rewrote a library the other was loading, and that client
  died of SIGBUS within seconds. `-PclientShards=<n>` sets the count (2 by default, 1 for a single
  client) and `-PclientShard=<k>/<n>` runs the k-th of n alone, which is how half is run again.
  The build hands each client its classes by simple name in `mcaddon.clientTests`;
  `ClientGameTestRunnerMixin` filters Fabric's runner list by it through `TestShard`, which keeps
  the list's order and wraps each entry so it logs `Client game test started: <class>` as it starts. A failed
  client is reported with its shard, the last class started and the line saying why (a hang, the JVM's
  signal, the crash report's or the test framework's exception, else the first exception after that class
  started), and the task fails when any client does. The classes are shared out longest first, each to the shard
  with the fewest seconds so far, by `gradle/client-game-test-seconds.properties`; a class it does
  not list counts as the average. The file holds the median seconds per class on the Check
  workflow's runner, which `tools/ci/client-test-seconds.py` reads off the start lines of the
  clients' `output.log`: give it artifact directories or `--run <id>` and commit what it writes. A
  26.2 run of the Check workflow writes the file again from its own logs and keeps it in its
  artifact, so a change that moves a class's time is visible there. Each client's heap is 5 GiB (`-PclientHeap=<GiB>`): a JVM given none
  takes a quarter of its container's memory, and three such clients outgrew a 20 GiB runner pod, which
  the kernel then killed mid-run with no log left. A shard of the whole suite measured up to 3.2 GB of
  heap in use, and 3 GB ran out on the runners. A client out of heap ends at once
  (`-XX:+ExitOnOutOfMemoryError`), and the task reports its `Terminating due to
  java.lang.OutOfMemoryError` line. Beside the heap a client holds about 3.5 GB of Mesa's and the JVM's
  native memory, so the task starts no more clients than the memory the build sees holds at the heap
  plus 3.5 GiB each: the cgroup's `memory.max` where it sets one, else the machine's. This caps
  `-PclientShards` too, which is what keeps the Check workflow's three clients to two on a 20 GiB pod,
  and the task logs it when it runs fewer. Mesa's software renderer starts
  a thread per CPU of the machine, not of the container, so each client is given `LP_NUM_THREADS`
  of the CPUs the build's JVM sees divided by the clients started, unless the environment sets it.
  Every dedicated server a test starts takes a free port
  (`Worlds.freePort`), so two clients never ask for the same one.

  **A run that stops ticking ends itself.** `HangWatchdog`, the test source set's `client`
  entrypoint, counts every tick of the client and of any server in the process. Fabric lets the
  client tick only from a test's `waitTick`, so every wait a test makes is progress, and the longest
  wait in these tests is a minute. Once nothing has ticked for three minutes (`-PclientHangMinutes=<n>`
  changes that, fractions allowed), it writes a full thread dump, locked monitors and synchronizers
  included, to `hang-<timestamp>.txt` in that client's `run/clientGameTest-<k>/`, logs
  `CLIENT GAME TEST HANG: <file> during <test class>` at `ERROR` and halts the process with exit code
  124, so the Gradle task fails and gives back its `minecraft-client` slot. The dump's first line is
  that same line, which `tools/checkall.sh` prints after the build, and `verify.py` reports the log
  line as a failure of its own. The clock starts at the first tick, so a game that never finishes
  starting is not caught. The test it names is a `*ClientGameTest` class found on a thread's
  stack, or the last one seen when no thread carries one.

  A client that stops logging with a window the desktop calls not responding and almost no CPU is
  worth a `jstack <pid>` before it is killed. One such stop on 26.1.2 had the render thread parked
  in `IntegratedServer.halt` under Fabric's `deferDisconnect`, the server thread and the test thread
  both parked in Fabric's `ThreadingImpl.enterPhase`, and the test thread inside
  `TestSingleplayerContextImpl.close`: the three wait on each other while a test world closes, and
  no code of this mod is on any of the three stacks.
  The render thread has left Fabric's phaser to run the deferred disconnect, and `IntegratedServer.halt`
  waits for the server thread to run a task, while the server thread, already halted by its owner's
  logout, waits at the phaser for the render thread to arrive: a race inside the API (version 6.0.2 on
  26.2), seen with a server still busy generating chunks. Nothing in this repository's tests or mod
  touches those phases.
  The `gametest` source set works around it with `IntegratedServerHaltMixin`, which redirects the
  `executeBlocking` call in `halt` to run the guest removal in place on the server thread, queue it
  with `execute` otherwise, and drop it once the server has stopped. It is in
  `mcaddon-gametest.mixins.json` only, so the mod jar never carries it. To reproduce the deadlock
  on demand, add a temporary mixin sleeping 300 ms on the render thread at the head of
  `IntegratedServer.halt` (the server thread calls `halt` too, and must not sleep) and close a world:
  without the redirect the first close hangs.

  **A client draws on a display of its own where gamescope is installed.** `clientCommand` starts
  every client (the client game tests and `runCapture`) inside `gamescope --backend headless`, which
  draws on the machine's GPU with no window on the desktop, so a run takes no focus and a hidden
  window cannot stall it. gamescope exits with 0 whatever its client does, so the client's own exit
  code goes through `client.exit` in its run directory. `-PclientHeadless=false` opens the window as before.

  Only the 26.x targets ship that API, so the tests are a source set of their own (`gametest`, with
  its own `fabric.mod.json` listing them) that the two older targets never compile, and `check`
  runs them for the checked-out version only.

  **Test-only data lives in the `gametest` source set, never in `src/main`.** The mod's own data
  pack is offered to every world it is installed in, so a structure, a template pool or a test
  environment shipped there shows in `/place`, `/locate` and `/test` for every player. The test mod,
  `mcaddon-gametest`, declares `"environment": "*"` so the server game tests load its
  `src/gametest/resources/data/mcaddon/` as well. Its `fabric-gametest` entrypoint lists the server
  game test classes, which live in `src/main`: Fabric registers every listed test in any development
  run, `runServer` and `runClient` included, and a test naming an environment only the test mod ships
  stops a run without the test mod at `Missing element ResourceKey[minecraft:test_environment ...]`.
  Its other entrypoints and mixins are client ones. `ReleaseResourcesTest` fails on a main resource
  under `data/` naming `gametest` or `test_environment`. The two older targets have no such source
  set, so their game tests that place these structures have nothing to place. The two 26.x test APIs differ in a few spellings,
  which `Worlds` holds. A world built with the builder's consistent settings opens in survival on
  peaceful, so a test that needs the creative inventory, or a mob reacting to the player, sets the
  game mode and the difficulty itself: Java's target goals ignore a creative player and every player
  on peaceful. A pack's avoid goal does not, because what it flees is its filters' call alone.

  A test that measures an entity standing still freezes the world with `tick freeze` and moves it on
  with `tick step`, because a pack's scripts and goals move entities that `NoAI` leaves alone.

  `-Paddons=<directory>` installs every `.mcaddon` in that directory beside the synthetic one, for
  either game test task, so the same tests can be run against a real pack that may never be
  committed here. Both tasks delete their world before running, because each run of the server
  tests places them somewhere new and a kept world only grows.

  **Test worlds load 5 chunks in every direction.** Fabric forces the client's render distance to 5
  and, whenever a test world opens, puts every option back to what it saw at startup, so a value a
  test sets in code lasts for that world only. The simulation distance, which the integrated server
  reads from the client's options, therefore comes from the `options.txt` that `runClientGameTest`
  writes into its run directory (`simulationDistance:5`); 5 is the lowest the game accepts and a
  lower value is silently replaced by the default of 12. Dedicated servers started through
  `Worlds.server` get `view-distance` and `simulation-distance` 5 in their `server.properties`
  unless a test passes its own. A test that needs more chunks raises the client's options after its
  world has opened.

  What a player does with a pack's items and blocks is driven through the client's own input: the
  use, attack and inventory keys, the view turned onto a block or an entity, and container clicks
  sent the way a screen sends them. `ItemUseClientGameTest` eats, wears, throws and spawns from an
  egg; `BlockClientGameTest` places a block by its placement trait, uses it, stands on it, aims over
  it and mines it, timing the break against the state's hardness and counting what it drops;
  `CreativeTabClientGameTest`, `CraftingClientGameTest`, `TradeClientGameTest`,
  `DialogueClientGameTest` and `RecordClientGameTest` cover the creative tabs, the crafting table,
  furnace and brewing stand, the merchant screen, an NPC's scene and a jukebox. Each starts from
  `Stage`, a stone floor high over the world with the player on it in the game mode the test asks
  for. The client runs on its own clock, so time is counted on the server's (`getTickCount`) or
  from the first tick the client itself reports progress (`getDestroyStage`), never from the key
  press; and a teleport turns the view, so `Stage` waits for the teleport to land before a test
  turns it. A killed mob stays in the crosshair while it dies, so `Stage` discards what it clears
  away, and a widget with no label is pressed with `onPress`, the way `clickScreenButton` presses
  one, because a click placed with the pointer did not always land.

  **The game hands a click to no screen while an overlay is drawn.** Joining a dedicated server
  reloads the resources for the server's add-ons, and the reload's overlay goes on fading over the
  world after the world has opened, so a test that clicks right after the join clicks nothing. Wait
  for `Worlds.overlay` to answer null first, as `PackSettingsClientGameTest.press` does.

  `VillageClientGameTest` makes a normal world with structures, teleports to the nearest village and
  waits for villagers to be standing in it, which is what a player calls a village. Two traps met
  while writing it:

  - **A survival player teleported into the air dies of the fall, and a dead player holds no
    chunk.** The overworld then has nothing loaded, `areEntitiesLoaded` answers false everywhere and
    no entity is found, which reads exactly like entity loading being broken. A world made with
    `setUseConsistentSettings(false)` starts in survival, so put the player in creative or somewhere
    they can stand.
  - **`/locate poi #minecraft:village` finds job sites, not villages.** The tag holds every job
    site, bed and bell, and a barrel is the fisherman's, so it answers with the nearest trial
    chamber or Terralith refinery as readily as a village. `/locate structure #minecraft:village` is
    the question about villages.

  Three more make a world and go somewhere in it. `PackBiomeClientGameTest` and
  `PackFeatureClientGameTest` are described with the test pack below; `PackDimensionClientGameTest`
  asks for the three pack dimensions as levels, flies the player into one and asks every entry the
  test pack wrote into a dynamic registry whether it is stable. What they met:

  - **A biome is three dimensional, so `findClosestBiome3d` finds one at a height rather than on
    the ground.** Asked for a forest, it answered with a point two hundred blocks up over an ocean.
    `PackFeatureClientGameTest` searches for ground whose surface is forest for as far as it counts,
    working the surface out from the generator rather than the chunk.
  - **Java puts a new player anywhere within the spawn radius**, so a search started from the player
    looks at different chunks on every run of one seed. `PackFeatureClientGameTest` searches from the
    middle of the world, and passes over dark forests: their canopy leaves a scatter onto the
    heightmap almost no ground, and runs there counted between two and five torchflowers in 49
    chunks, which is one unlucky run from none.
  - **Fabric registers a biome its modification API changed again, without its pack's name.** A
    biome a feature rule or a spawn rule reached carries no `KnownPack` afterwards, though it stays
    stable, and baking a world's dimensions registers every level stem again the same way. Ask a
    placed feature or a dimension type which pack it came from, not a biome or a level stem.
  - **The client game test task deletes its run directory**, so every run converts the pack afresh.
    A defect that only shows on a cached conversion has to be asserted by `runGameTest`, whose
    `.mcaddon/` survives between runs.

  **Multiplayer is asserted against a dedicated server.** The `Server*ClientGameTest`s call
  `worldBuilder().createServer()` and `connect()`, so the client reaches the server over a real TCP
  connection on which every message is encoded, which a single player world's in-memory connection
  never does. `ServerRegistryClientGameTest` compares every add-on entity type, item, block, sound
  event and biome by number on both sides and sends an item stack and a block state across;
  `ServerEntityClientGameTest` follows a wisp's type, a `client_sync` property, a component group's
  box and drawn size, a wisp settled before the client could see it, and `/bedrock playanimation` on a wisp
  and a villager; `ServerPlayerClientGameTest` adds a second player, `Bystander`, and asserts a form,
  `/camera`, `/camerashake`, `/fog` and a property a script overrides for one player reach the
  player they name and nobody else, that a form's answer counts only from its own player, and that
  the test pack's eight hundred button catalogue arrives whole.

  What the dedicated server runs on: Fabric starts it with `net.minecraft.server.Main` inside the
  client's own process and in the same run directory, so it has the same mods, reads the same
  `addons/` that `installClientTestPack` fills, and writes its world to `world/`, which Fabric
  deletes before each one. Three things follow:

  - **The built-in registries and every static field are one copy shared by both sides.** A
    registry id cannot disagree here and a client reading server state by mistake would pass, so
    assert on what crossed the connection (an entity, a stack, a payload) rather than on statics.
  - **C2ME ends the whole process once a dedicated server shuts down**, which ended the run after
    the first of these tests and still reported success. `runClientGameTest` writes
    `config/c2me.toml` with `fixes.disableLoggingShutdownHook = false` first, which turns that off.
  - **Fabric's client `DISCONNECT` is raised on the network thread** when a remote connection drops.
    Anything a handler clears that the render thread also reads has to be handed to the client
    thread, which is what the first of these tests to disconnect found as a
    `ConcurrentModificationException`; the server's own `DISCONNECT` is handed over the same way.
- **`tools/testpack/build.py`** builds a small add-on to check the mod against, so a clean checkout
  has something to verify itself with. Put it where the game reads packs from:

  ```bash
  python3 tools/testpack/build.py                 # build/testpack/test-addon.mcaddon
  python3 tools/testpack/build.py --version 26.2  # and into versions/26.2/run/addons/
  ```

  Everything it ships is written in this repository rather than taken from anybody's pack: the JSON,
  the `.lang` files and the `.mcfunction` are under `tools/testpack/pack/`, the textures are painted
  by the script, and the two sounds are sine tones. The archive is a build output, so it is the
  sources and the script that are committed.

  It carries one of everything the mod has a reader for, so a reader that stops working shows up as
  a count that dropped: an item icon in each of the three shapes a pack may write it in, a block with
  states and permutations drawn with its own geometry and culling against a named voxel shape, a
  recipe of each kind that converts, two
  entities whose spawn eggs take each of the two forms, an animation firing a sound and a particle
  off its timeline, four `particles/*.json` in the 1.10.0 format, a `fogs/` file whose air and
  water blocks are written differently from each other, a texture set whose emissive
  channel has pixels in it, a glyph page beside the locale list and the locale names a pack declares,
  and a function using the commands and selector arguments that need translating.

  The hands-on client tests use a few things of their own. `tp:berry` is food eaten in 0.8 seconds,
  half Java's default, and `tp:pebble` throws `tp:spark`. `tp:berry` also composts at a chance of
  40, which `SurfaceGameTests` reads back, and `tp:wand` burns for five seconds, which
  `PackGameTests` lights a furnace with. `tp:totem` is a block with a
  `minecraft:placement_direction` trait turned by a `y_rotation_offset`, a use counter driven by
  `minecraft:on_interact`, a script component (`tp:tapped`, registered by the pack's script) that
  tags whoever uses it, half-high boxes a permutation makes whole on the third use, and a loot
  table of its own, against `tp:lamp`, which names none and so drops itself.

  `tp:pouch` holds 48 of Bedrock's 64 by its `minecraft:storage_weight_limit`, `tp:dust` weighs 16
  and `tp:berry` nothing by their `minecraft:storage_weight_modifier`. Java's bundle contents know
  nothing of the bag carrying them, so `BundleItemMixin` hands the bag's limit to the
  `BundleContents.Mutable` it opens through `BagCapacity`, `BundleCapacityMixin` measures against
  it, and `BundleWeightMixin` answers a stated weight; a weight of nothing is answered as 65, more
  than any bag holds, which keeps the item out without a division by nothing. `StorageGameTests`
  clicks a cursor stack onto a fresh pouch and counts what stayed on the cursor. `tp:wand` names a
  level sound event for each moment of `minecraft:swing_sounds`, and the resource pack's
  `individual_event_sounds` gives each a definition of its own. The server plays a hit and a
  critical hit in place of Java's own (`PlayerSwingSoundMixin`); a swing at nothing is known only
  to the client, so `AttackMissMixin` sends the `swing_missed` payload from `startAttack`'s miss
  branch and the server plays the miss for everyone near. `SwingSoundClientGameTest` hears all
  three. An `individual_event_sounds` entry no item names is reported, since in Bedrock it would
  change that moment for every player.

  A third entity, `tp:wisp`, states the numbers whose unit differs between the two editions: a health
  `value` below its `max`, a goal priority that is neither the first nor the last of its goals, an
  anger duration in seconds with an event at the end of it, a teleport cube in blocks beside a
  teleport interval in seconds, and an experience reward written as Molang rather than as a number.
  Its render controller picks its texture the way a pack's style setting does, with
  `v.restless ? {return Texture.restless;}; return Texture.default;` over `tp:settled`. A `return`
  inside a block has to end the whole expression, or every wisp is drawn with the default texture.
  `ServerPlayerClientGameTest` reads the texture back while the script overrides that property.

  The sprite's own texture carries one thing a count cannot see. Its top four rows are written at an
  alpha of three. **What Bedrock does with such a texel depends on the material, not the texture**:
  its entity shader (the legacy `entity.fragment`, and `AlphaTest` against `AlphaTestColorMask` in
  the RenderDragon materials) drops alpha under half under a plain alpha test and keeps anything not
  fully clear under a colour mask, where the alpha is how much of the texel is tinted. Java's cutout
  keeps everything from a tenth. So the conversion writes the texture with those texels raised,
  which the game test `aMarkedTexelIsConvertedOpaque` reads back, and a `_alpha_tested` form beside
  it with them cleared, and `MaterialDefinition.dropsFaintTexels` picks the form per pass. The
  sprite draws with `entity_alphatest` and `tp:shade` draws the same texture with
  `entity_alphatest_change_color`, and `RenderControllerClientGameTest` asserts each pass binds the
  form its material sees. A pack marking a texture with one texel at an alpha of one, which a plain
  alpha test never draws, otherwise shows that texel as a speck floating beside the model.

  The shade's first controller also states a `color` halving red and a blue `overlay_color`. A colour
  mask draws a texel as `mix(rgb, rgb * color, alpha)`, so the marked band takes three parts in 255
  of that colour where the body takes all of it. The conversion writes the texture as painted
  beside it, `_tint_weights`, for any texture holding a partly clear texel, and `AddonModels` draws
  such a pass untinted and then again, blended, from that form in the controller's colour.
  `RenderControllerClientGameTest.colourMask` reads both passes back. The shade's second controller
  draws `tp_unlaid`, the pack's own `entity_alphatest` with `USE_OVERLAY` removed, under the same
  overlay, and the same test asserts that pass takes neither the blue nor the red of a hit. The
  sprite's cap is a colour mask over the same texture, so the sprite draws three passes and the
  cap's colour is read off the third.

  `tp:shade` also collides in a box of nothing, the way a pack's stand-in for a vanilla mob often
  does. Java scales how far it draws a mob by its box, so `AddonEntityRenderer` measures that
  distance by the model's visible box as well, and `CullingClientGameTest` asserts the shade is drawn.

  `tp:vane` is the one entity whose model is built from a texture rather than from boxes. Its only
  bone carries a texture mesh over an eight by eight texture drawing an L, each texel painted a
  colour of its own, placed by a local pivot, a position and a quarter turn and then turned half a
  circle and lifted by its own animation. `TextureMeshClientGameTest` reads every face the renderer
  submits back into the texel it stands for, so a face over a clear texel, a side between two drawn
  ones, a layer of the wrong depth, a mesh left where its bone was not, or a face sampling a texel
  other than its own each fails it by name.

  The behaviour side carries a clip and a controller of its own, which is the same pair of readers
  driving the world rather than a model. The ember's `scripts.animate` names the controller; its
  first state waits on a Molang query, and the state it moves to assigns a variable, raises one of
  the ember's own events, runs a command as the ember and plays a clip whose timeline raises a
  second event. Each of the three kinds of statement leaves a mark a game test asks the world about,
  so a reader that stopped running shows up as an assertion rather than as a count.

  The ember also carries a component group holding one marker, the two events that switch it on and
  off, and a third event whose `has_component` filter asks for that marker. Nearly everything a
  Bedrock pack switches on partway through lives in a group rather than at the top, so three game
  tests ask what a group is worth: that the marker is published while the group is on and cleared
  when it goes, that a filter asking `has_component` sees it, and that the live set is built again
  from what was stored rather than lost with the chunk.

  Five more groups carry the components a group brings that Java holds on the entity: a size, an
  experience reward written the way Mojang writes one, an attack and a knockback resistance beside
  a `minecraft:persistent`, an anger that calms itself down again, and a timer beside an
  environment sensor. Each is switched on by an event of its own and read back through what Java
  does with it, so a reader that went back to asking the definition shows up as a box that never
  shrank, an attribute that never moved or a reaction that never ran. The timer's group is switched
  off partway through its wait and on again after the deadline has gone by, which is the one
  assertion a live read alone does not satisfy.

  Three more carry what an entity takes on rather than what it is. The laden group holds a collision
  box wider and shorter than the one on the entity, an inventory beside the shareables list saying
  what may go in it, an idle sound interval, a dye, a dweller's radius, a leashable refusing to be
  stolen, a ground control, a sittable and a hopper drawing from whatever stands over the entity;
  the primed group holds an explosion, and the warded group
  a damage sensor refusing the blow and raising an event about it. The mortal group's sensor
  refuses only a blow `has_damage` calls `fatal`, which the sensor answers from the damage on its
  way in against the health left, and `aDamageSensorKnowsAFatalBlow` deals a scratch and then a
  killing blow. Read from the Bedrock client, a blow is fatal when the health rounded up (nothing at
  or below nothing) is no more than the damage cut to a whole number, so 3.9 against 3.5 health is
  not (`aDamageSensorWeighsAFatalBlowInWholePoints`). A trigger with `deals_damage` false still runs
  its `on_damage` event. The box is the one that proves a
  group moves the width and the height apart from each other, which no scale can do, and the laden
  group's components are otherwise unrelated so that each assertion names one of them alone.

  Five more carry what the entity was built as. The airborne group holds a navigation and a movement
  that put it in the air, the clinging group a `minecraft:can_climb`, the ghostly group an
  `is_collidable` and a `pushable` that both say no, the shod group a step height beside a preferred
  path and an effect immunity, and the stocked group a trade table of its own naming a second file.
  Java builds the navigator and the move control inside the mob constructor and keeps a field for
  each, reads the step height off an attribute, asks the entity itself whether an effect may land,
  and can only open a trade table's file while the pack is still in hand, so each of the five is
  read back through the thing Java holds rather than through the definition. The sprite carries one
  more, a `minecraft:fire_immune`, because the ember declares that at the top level and an entity
  already immune shows nothing about a group.

  Four more carry what the world does to an entity and what it sounds like. The wintry group holds
  a `minecraft:freezing_immune`, a `minecraft:can_stand_on_powder_snow` and a
  `minecraft:block_movement_slowdown_immunity` naming the cobweb the way Bedrock spells it,
  `minecraft:web`; the thawing group holds a `minecraft:freezing_vulnerable`; the chatty group a
  `minecraft:uses_legacy_ambient_sounds`, whose four idle moments the resource pack's `sounds.json`
  names for the ember, each a sound definition of its own; and the scoopable group a
  `minecraft:bucketable`. Each is read back through what Java does with it: a plain ember beside the
  wintry one is what says the powder snow froze anything at all, a cobweb's slowdown is applied and
  the move after it measured, the shape powder snow hands an entity standing on it is asked for, one
  freezing blow lands on a plain ember and on a thawing one, the idle sound is asked for on the
  ground, in the air, young and under water, and the scoopable ember is scooped into its bucket and
  let out again in the groups it went in with. The laden group also carries a
  `minecraft:leashable_to` beside its `minecraft:leashable`, both stating `unleash_on_removal`, so
  unloading it lets go of both ends of a lead.

  The rest of the ember's groups each carry one field Java has a place for, and `ComponentGameTests`
  reads each back through that place. The gilled group breathes water alone for two seconds and the
  wisp states seven seconds of air at the top level; the wading group prices water, damaging blocks
  and lava, and the finned group is a navigation that swims and never walks; the fertile group breeds
  into pregnancy with a two second rest; the loyal group follows an owner; the hunting and the
  vengeful groups name the wisp's family in their `entity_types`; the watchful group looks for half
  a second, the pottering group strolls one block, the gathering group picks items up at the top
  priority, the peckish group is tempted three blocks across, the springy group jumps at eight
  tenths and the hopping group rests a second between hops; the furious group spreads its anger;
  the turning group transforms after a second; the hoarding group's inventory is private; the
  anchored group is pushed by a preset; the lit group's fuse burns half a second; the remembering
  group's home restricts nothing and the nesting group's does; the lava buoyant group floats on lava
  alone; and the nameable group raises one event for a listed name and another for any other. The
  laden group's lead carries two presets and refuses to be stolen. The plain ember is the other half
  of most of these assertions, which is why it carries none of them: no `minecraft:breathable`, no
  `minecraft:leashable` and no `minecraft:nameable`, so it never drowns, takes no lead and takes no
  name tag. The shod group's preferred path also drops seven blocks, which Java asks the mob for as
  `getMaxFallDistance`.

  `tp:brute` is a plain mob for the fields inside behaviours, and `GoalGameTests` reads each back
  off the world. It hits for one point, is not immune to fire and has no goal at the top level, so
  whatever moves it is the group a test switched on, and a test holding its feet sets its speed to
  nothing so that a pig standing apart from it is reached by the goal and not by a walk. Its groups
  cover the melee fields (a cooldown, a box reach, a reach multiple, the attack and kill events, fire
  passed on), a ranged attack's interval stretched across its range, its potion arrows, its charged burst and
  swing, and its minimum range and sight time (`poisoner`, `burster`, `wary`), the panic causes, force and
  water, an escape from a block, a target and a projectile teleport, three breeding groups (what a
  child inherits, what a certain mutation and a denied variant give it), taming by item and breaking
  in by riding, listed riders, a poisoning attack, the rideable fields, an explosion heeding or
  ignoring the griefing rule and a resistance cap, a potion drunk by its conditions, the shelter
  walks, water looked for, a goal radius, a leap, an area attack's cooldown, a step taken while
  steered, and four flocking groups. Three more flocking groups hold a brute off a wall, between two
  heights and under the surface of a pool, the last two floating with gravity off; a water drag group
  is launched down a channel beside a plain brute; two swimming groups and four flying ones are read
  back through the spot the navigation heads for, the flying ones with a fly navigation of their own;
  a follow group walks towards a pig ten blocks off, a raider group towards a brute whose group makes
  it the captain, and three walk groups to a gold block set into the floor, raising `tp:reached` and
  `tp:stayed`. A walk's `goal_radius` is one block there, because Java's path ends a block short of
  its target and Bedrock's half block is never reached from there. Each event that adds a group is
  named after it. A few traps met
  writing them: the empty structure's floor is not a block Java's random walks may end on, so a test
  needing one lays stone first; light under a new roof takes a few ticks to settle, so a test asking
  `canSeeSky` builds first and waits; the older versions place test structures close enough that a
  flock wider than four blocks takes in the brutes of the next test; and a blast's fire is lit only
  where it broke a block. `GoalSoundClientGameTest` hears the panic and retreat sounds the brute's
  `sounds.json` entry names, which a sound moment no Java question reaches has to be kept for.
  `tp:spark` reflects when struck after a tenth of a second, and its brittle and dull groups are
  removed and stopped when struck instead. `tp:dart` is a slow projectile with no gravity that GoalGameTests
  fires through pigs: plain it stops at the first, `tp:dart_piercing` hits every one and
  `tp:dart_bouncing` bounces off an invulnerable one. `tp:brute_stalking` carries an ocelot attack and
  `tp:brute_pouncing` a pounce whose stuck block is gravel, because a snow layer does not survive on
  the empty structure's barrier floor. `tp:brute_hopping` jumps around its target the way a breeze does. `vaulting` leaps by `target_dist` and from the air, `soothing` hands out an ambient
  effect on a cooldown, `ramming` runs up to a far target, `lunging` rests between aquatic charges and
  `hauling` holds a strength over its `max`. `trampling` stomps and `winding` lands a delayed blow. `touchy` turns on what pushes it, `prickly` hurts without naming itself and `gunning` fires from
  and at its anchors within its view. `choosy` picks its arrow from its shooter's `projectiles`. `mirrored` turns a reflected snowball by its Molang angle. `flitting` teleports every tick in a box eight blocks high, and `aRandomTeleportLandsOnTheGround` asks that every jump ends on the ground and outside any block, the check `LivingEntity.randomTeleport` makes. `skimming` jumps in a box one block high from a floor one block thick, and `aRandomTeleportNeverFallsThroughTheFloorItStandsOn` asks that it stays on that floor: Java's search for ground starts under the block the target lies in, so `Teleporting.jumpTo` lands a target inside a block that stops movement on top of it. Mojang publishes nothing on where the drop starts, so that is decided here. Four more brute groups each blow up one
  way (`submerged`, `gentle`, `switching`, `launching`), read back in `GoalGameTests.aBlast*`. The brute's `tp:brute_roaring` group roars,
  pushing pigs tagged `tp_pushable` and hurting those tagged `tp_hurtable`.
  `tp:brute_milky` drinks milk only while it burns, which `anEntityDrinksThePotionItsConditionsName`
  reads off a weakened brute. `tp:brute_homely` walks in under a roof only at night or in rain, and
  `anEntityUnderTheSkyWalksInUnderARoofOnlyAtNightOrInRain` runs day, night and rain in turn in one
  test because the clock and the weather are shared by tests running at the same time.

  `tp:idler` is a plain mob for the resting and idling goals, and `IdleGoalGameTests` reads each
  group back through a pose or a property: timer flags, sitting, lying down, looking around and
  sitting, napping with its detection box and exceptions, croaking, sniffing, emerging, digging,
  holding ground, looking at the target, playing dead and sneezing. Java ticks a running goal only
  every second tick, so a goal that counts its own `tick` calls runs its waits at double length;
  these goals count on the game clock, and a test that reads a duration off them catches the other
  kind. `tp:cart`, `tp:cart_keeping` and `tp:cart_checking` carry `minecraft:rail_sensor` and
  `SensorGameTests` runs them over a rail powered by a block of redstone beside it, because a powered
  rail set powered by hand is recomputed unpowered. `tp:gazed` carries `minecraft:looked_at` in one
  group per field and `LookedAtGameTests` aims a player or a pig at it; a mock player made with
  `makeMockPlayer` is not in the level's entity list, and a creative one is never a valid target, so
  those tests use `makeMockServerPlayerInLevel` and a pig as the looker whose target is asserted.

  The ember's sensing group carries a `minecraft:damage_sensor` with one trigger per cause, each
  setting the enum property `tp:felt` to the cause it heard: `fall`, `entity_attack`, `projectile`,
  `drowning`, `suffocation` and `contact`, every one but the attack refusing the blow.
  `BehaviourGameTests.aDamageSensorHearsEachCauseByBedrocksName` hurts the ember with the Java
  source for each and with `magic`, which no trigger names and which lands.

  The brute carries five more groups for goals that move it somewhere of its own choosing:
  `tp:brute_stomping` looks for turtle eggs every tick, `tp:brute_exploring` walks five blocks past
  the edge of a village, `tp:brute_village_bound` walks to the nearest village, `tp:brute_hiding`
  runs to a bed when a bell rings and `tp:brute_playing` plays with a pig. `tp:brute_stomping_near`
  searches two blocks for eggs, `tp:brute_grazing` eats hay into dirt, `tp:brute_snacking` eats only
  sweet berries and then waits, `tp:brute_nesting` lays on sand with nothing above it and
  `tp:brute_flower_taking` takes a golem's flower once it is tagged. `tp:brute_admiring` admires
  for a second and neither admires nor barters for five after being hurt, `tp:brute_cheering` and
  `tp:brute_celebrating_survival` celebrate with no raid, and `GoalSoundClientGameTest` hears the
  admiring, cheering and nesting groups' own sound moments. `tp:brute_dressing` puts on a helmet where
  `tp:brute_unarmoured` cannot, and `tp:brute_hunting_alone` celebrates a kill only for the brute
  that made it, cheering at once and then after each wait its `sound_interval` spans. Mojang documents
  an interval of nothing where a pack states none, which would cheer every tick, so decided here: an
  unstated interval waits a second. `tp:brute_sharing` shares with whoever its `entity_types` names, written the way
  older entity files write a filter: an `AND` group over subjects and operators given by number,
  beside a second entry no mob in the test answers, so a list read as all of its entries or a filter
  left wrapped in its entry hands the apple to the nearer cow. `tp:brute_caravanning` forms a
  caravan of at most two behind a leashed pig its `entity_types` admit, so of three brutes beside
  one, two fall in. `tp:brute_seeking_closely` walks to gold with the default `goal_radius` of half
  a block, which Java's own block walk never reaches because its path ends a block short and it
  measures from the middle of the block, so `MoveToMatchingBlockGoal` paths onto the spot and
  measures from the feet. Java's own egg search can be
  replaced by a speed mod with one over a fixed twenty-four blocks, so `StompEggGoal` searches in its
  own `canUse`. `GoalGameTests` builds the
  village each one needs out of a bell or a bed in the empty structure, which Java registers as a
  point of interest the moment the block is set. The brute's `tp:arrived` property is set by its
  `minecraft:entity_spawned` and `minecraft:entity_born` events, which is how
  `GoalGameTests.aBredChildIsBornRatherThanSpawned` tells a bred child from a placed one.
  The ember's `tp:ember_hatchling` grows up in a second and drops a turtle shell piece, and
  `tp:ember_picky` takes wheat worth its whole wait only from a player tagged `tp_feeder`.
  The script tags a cow `tp:cow_load_seen` from `entityLoad`, which `aBredAnimalIsBornToTheScript`
  asks a placed cow and a bred calf not to carry.

  Two more entities are there for what a mob walking about never reaches. One is a projectile with
  hit boxes wider than the box it collides in, which turns `isolated_physics` off the way Mojang's
  own arrows do, so it is moved the way any entity is and a row of cobwebs holds it back; the other
  shoots it, rides rails, remembers what comes
  near it and dies the ender dragon's long death. A third file describes `minecraft:player`, which is
  a definition of an entity the game already has: nothing on it is applied and every component on it
  is named, which is the only way `minecraft:player.hunger` and the five beside it reach
  `/mcaddon entities`. `verify.py` leaves a `minecraft:` definition out of both the identifiers it
  summons and the entity types it counts, for the same reason.

  The sprite's geometry also carries the two bones a Bedrock model says where its hands and its head
  are with, `rightItem` and `helmet`, and its client definition asks for an item in that hand at
  twice the size and lit by nothing around it. Beside it is the visor's attachable, whose root
  bone binds with `q.item_slot_to_bone_name(c.item_slot)`, which is the spelling every binding Mojang
  publishes uses and the one that needs `context.item_slot` answered. `tp:topper` (a hat pivoted at
  28 pixels and modelled on top of a humanoid head) and `tp:baton` (a cube at its pivot) bind the
  same way, and `AttachableClientGameTest` puts them on the player and a husk. `tp:scroll` binds
  `item`, the child of an empty root, with a second cube on `sheet` below it, all about a pivot of
  nothing, the way a pack holds a newspaper: a bone bound below the root keeps its pivot's offset
  from its parent's and is not lowered by the 24 pixels a bound root is, so its cube sits at the
  hand unlifted. The pack also dresses `minecraft:diamond_horse_armor`, so a horse wearing it is
  drawn with that attachable and without Java's armour model, which the same test counts through
  the Java models `Submitted` was handed. It dresses `minecraft:blaze_rod` too, as three half blocks
  in the hand, whose shadow `SunShadowsClientGameTest` reads. The warden shares the sprite's
  geometry and declares neither `enable_attachables` nor a held item scale, so a picture of the two
  side by side is the same model with and without each. The `held` scene is where they are looked at.

  Four of those carry the drawing fields that are only visible in a picture. The sprite's geometry
  declares the extent it is culled against. The ember is drawn through a controller that dims the
  light reaching it and animated by a controller crossing between two states on a blend transition,
  and its scripts block asks to keep running out of view. The sprite is described twice over, the
  second file naming an older engine and a geometry the pack has not got, so a run that picks the
  wrong one of the two draws nothing where the sprite should be. The sprite is also declared young,
  and one of its two controllers picks its body by `query.is_baby` while the other draws a cap
  written to sit on top of the young body, so a query answering the wrong way leaves the cap in the
  air with a gap under it. The sprite's idle clip writes its body's turn and lift as Molang over
  `q.life_time` rather than as keyframes. Its chime clip's timeline sets a variable at two and a half
  seconds, its `ring` controller leaves its first state once that variable holds and writes from
  both `on_exit` and `on_entry`, and the cap's controller halves its green once the second of those
  is set, so the whole chain from a timeline to a render controller reads off one colour. The cap is
  drawn with `entity_alphatest_change_color`, because a controller's `color` tints nothing under any
  material that is not a colour mask. Neither
  of the sprite's controllers states an `is_hurt_color`, so a hurt sprite is drawn with the red
  every Bedrock entity flashes.

  `tp:gaze` is the one entity whose animation turns a bone `relative_to` the entity. Its body leans
  45 degrees forward and its head, a child of the body, is turned 30 degrees about the vertical in
  the entity's frame. `RelativeRotationClientGameTest` reads the head's corners back: carried to
  where the leaning body puts its pivot, standing level and turned 30 degrees. A head turned in its
  parent's frame leans with the body and fails it. The gaze's `wake` controller starts in a state
  whose `on_entry` counts `v.woke`, whose one clip counts `v.stirred` off its timeline at nought
  seconds and which leaves on `1` for a state counting `v.awake`;
  `AnimationClientGameTest` runs it on a `ScriptClock` and reads a wake and a stir and no awakening
  off the first frame and the awakening off the second, which is the client controller entering its
  first state as that frame's one move, the way `ServerAnimator` does a tick's. The gaze's `stride`
  clip turns a cubeless bone 90 degrees under a blend of `q.modified_move_speed`, and its
  `pre_animation` keeps `q.ground_speed`. `AnimationClientGameTest` teleports it a tenth of a block
  each tick, which is how a pack walks a model it draws over a vanilla mob, and reads a walk and two
  blocks a second back: the client is sent no velocity for an entity the server only teleports, so
  `q.ground_speed` is 20 times the length of the entity's last step, all three axes (read from the
  Bedrock client). Its `pre_animation` also keeps `q.modified_distance_moved`, which grows across the
  same walk. Read from the Bedrock client, both walk queries read one walk state per entity of
  position, speed and the speed a tick ago, the shape of Java's `WalkAnimationState`:
  `modified_distance_moved` is `walkAnimation.position(partial)` and `modified_move_speed` is
  `min(1, walkAnimation.speed(partial))`, times 1.5 for a baby. Java moves that state from each
  tick's step on a client (`calculateEntityAnimation`, teleports included), and `AddonEntity.aiStep`
  moves it on the server too, where a behaviour pack's script asks. How Bedrock moves its walk state
  each tick was not found, so Java's rule stands. `q.walk_distance` still reads
  `EntityTravelMixin`'s count of every entity's step at `setOldPosAndRot`, in `moveDist`'s measure,
  because Java counts `moveDist` only inside `Entity.move`.

  `tp:pedlar` is a trader with a trade table, a look at the trading player and a stroll it starts at
  every chance, and no `minecraft:behavior.trade_with_player`.
  `BehaviourGameTests.aTraderWithNoTradingGoalStandsStillWhileTrading` gives it a customer and
  asks that it stands still, then takes the customer away and asks that it walks.

  `tp:mite` is a box of 0.8 by 0.5 scaled by 1.35, so 1.08 blocks wide.
  `BehaviourGameTests.aScaledMobPressedAgainstAWallTakesNoWallDamage` stands three at the middle of
  the blocks beside a wall, each reaching into it, and drives them at it for five seconds. Java's
  collision skips the block a box's leading face is already inside, so without
  `AddonEntity.stepOutOfWalls` they walk into the wall and are hurt `inWall`. `tp:hoverer` is
  Mojang's bee pattern (`minecraft:can_fly`, `navigation.hover`, `movement.hover`, gravity left on
  in `minecraft:physics`) with no goal, and `aHoveringMobLetGoInTheAirStaysThere` lets it go three
  blocks up and asks that it holds its height. Java's hovering move control turns gravity off only
  at the first step it is told to take, so `applyMoveControl` turns it off as hovering starts.

  **An add-on entity ignores Java's distance despawn.** `Mob.checkDespawn` discards a mob whose
  `removeWhenFarAway` answers true as soon as the nearest player is more than 128 blocks off, and a
  game test's mock player counts. With the test grid laid out one way, a mock player in a far test
  despawned `aPounceIntoGravelLeavesItStuck`'s brute part way through, which read as a pounce that
  never came. `AddonEntity.removeWhenFarAway` answers false; `minecraft:despawn` is the only way out.

  `tp:fade` is the particle painted by curves: one of each of the four kinds, read off
  `variable.particle_age`, sets its alpha, its red, its green and its size, and the bezier chain
  carries a `horizontal_range` Bedrock ignores on a chain.

  `tp:prism` exists to be drawn. Its one render controller picks everything about its one pass by
  Molang over the entity: the geometry from `q.is_baby` and an enum property, the texture from an
  array indexed by `q.variant`, the material from `q.had_component_group` between
  `entity_alphatest_change_color` and `entity_alphablend`, the mark bone's visibility from `q.mark_variant`, a
  texture slide and a colour from the variant, an overlay from the mark variant, an `is_hurt_color`
  that replaces the red of a hit and an `on_fire_color`, and one event per group or property
  switches one of those. The colour mask takes the variant's colour and the blended material drops
  it while keeping the mark's overlay, which is what Bedrock's entity shaders do. Its three geometries
  differ in how far the core reaches from the middle, so which one was drawn reads off the vertices
  whichever way it faces. Its skin carries a texture set whose emissive channel glows over the mark,
  so a second, lit pass is drawn for the plain skin and none for the dyed one. Its script runs
  cubeless bones through each timing rule a clip has: a length past its last keyframe, its own
  `anim_time_update`, `hold_on_last_frame`, a blend value in the animate list and another in a
  controller state, a one second crossing out of a state declaring `blend_via_shortest_path` from
  350 degrees to 10, and a state that plays a clip once and moves on once its clips have all
  finished. It enables attachables, hides armour and hides what it holds while its mark variant is
  one, so the visor is never drawn on its head, and in its hand it is drawn as an item.

  `tp:tailor` draws the same two textures in three passes, the way a villager wears its profession
  over the clothes of its biome: through `tp_tailored`, the one material in the pack's own
  `materials/entity.material`, which defines `MASKED_MULTITEXTURE`, through the game's
  `villager_v2_masked`, and through `entity_alphatest`, which binds the first texture alone. Its base
  is blue all over and its outfit is four bands of an opaque red, a clear white, a clear black and a
  faint green, so `RenderControllerClientGameTest` reads red, blue, nothing and blue off the image
  each masked pass binds, and blue four times off the plain one. The third controller states a grey
  `color` that its `entity_alphatest` leaves unread, so that pass is drawn untinted. A fourth
  controller gives the body `entity_alphatest_change_color` and every bone matching `*ARK` the game's
  `villager_v2_masked`, under the same grey: the test reads two passes off it, the colour masked one
  drawing the body alone in grey and the masked one drawing the spark alone and untinted, because
  Bedrock's masked multitexture shader reads no controller colour. A pattern starting with its star
  and written in other capitals than the bone
  is what Mojang's own `*leg` and a pack's careless casing look like.

  `tp:apprentice` draws the tailor's two masked controllers over textures whose last texel is a red
  marker at an alpha of one, which every villager texture of Villager News carries. Bedrock mixes
  the two textures as painted and tests the alpha of the mix, so the marker is dropped; the mix is
  therefore made from each texture's `_tint_weights` form, which keeps the alpha `AlphaMask` raised
  in the texture itself, and `RenderControllerClientGameTest.maskedMarkers` reads the marker back
  clear.

  `tp:perch` is a seat for a villager, written the way a pack learns a Java villager's level. Its
  seat's `rotate_rider_by` writes the rider's `query.trade_tier` and where it sits into temporaries
  and answers a quarter turn for the villager family, with `lock_rider_rotation` at nought; its
  animate list copies the tier into a variable when the place written is its own; and the first state
  of its controller plays a clip tagging the perch `tp_perch_journeyman` for tier two, then leaves on
  `1` for a state tagging it `tp_perch_settled`.
  `BehaviourGameTests.aSeatAsksItsRiderWhatItTradesAndTurnsIt` seats a journeyman farmer on it and
  reads both tags and the villager's facing back. That one test fails when any of these goes: the seat
  asked as the rider every tick before the mount's scripts, the temporaries every server expression
  shares, a Java villager's tier and families, a family list letting the villager on, or the first
  state's clips playing on the tick the controller starts.
  `BehaviourGameTests.aComponentConditionReadsTheTemporariesTheSeatWrote` asks the perch's
  `holds`, the call a component's Molang condition goes through, for the tier its seat wrote into
  `t.perch_tier`: a call site keeping temporaries of its own reads nothing there.

  `tp:bench` lists three seats the way Mojang's boat does: one for a rider alone at its middle,
  turning that rider a quarter, and two for a pair half a block either side along its own X, one
  turning a villager half a circle and one turning its rider a quarter back, each with
  `lock_rider_rotation` at nought. `BehaviourGameTests.eachRiderSitsInItsOwnSeat` seats one villager
  and then a second on a bench facing west and reads where each sits and which way each faces;
  `SeatClientGameTest` rides it as the player and reads the player's facing off its own client,
  which the seat's turn reaches only through the `seat_turn` payload.
  `entity/Seats`, which `AddonEntity.seats()` holds, decides who may get on, picks each rider's
  seat, places it, works out and sends the turns, and faces a rider by them; the entity's riding
  overrides hand over to it. `entity/Steering` answers who drives and how the rider's keys move the
  mount, and `entity/MountJump` its jump key.

  `tp:steed` is a mount its rider steers, with one group holding `minecraft:can_power_jump` over a
  jump strength of 0.9 and another holding a `minecraft:dash_action` with a six second cooldown.
  `MountJumpClientGameTest` rides it on a dedicated server, finds no jump bar while neither group is
  on, holds the jump key for a full charge and reads the height back, then presses it to dash and
  reads the distance, a second press inside the cooldown doing nothing, and `can_dash` going false
  and true again. **A ridden mount moves on its rider's client, not on the server.** From 1.21.2 the
  server never sees a rider's jump key, and `LivingEntity.travelRidden` zeroes any motion the server
  writes while a player steers, so `MountJump` applies the impulse in `tickRidden` on the client that
  heard the key through `PlayerRideableJumping.onPlayerJump`, as Java's horse and camel do. The
  server hears of the jump through the riding jump command (`handleStartJump`), keeps its own count
  of the cooldown and publishes `can_dash` from it. A dash's `horizontal_momentum` is a multiple of
  the mount's movement speed, which is how Mojang's camel, stating 20 over a speed of 0.09, dashes
  about as far as Java's.

  The recipes cover the seven kinds and the fields that decide what each becomes: a furnace recipe
  naming four cookers and an unlock item, a shapeless one tagged for the stonecutter and unlocked by
  a context, a shaped one keyed on an item tag and carrying a `group`, a `priority` and an unlock
  naming both an item and a tag, a smithing transform, a smithing trim, a brewing mix turning one
  potion into another over one of the pack's own items, and a brewing container turning a bottle into
  a splash bottle. The ember's own loot table, its equipment table, a book table and its trade table
  are the other four: between them they use each
  loot function and condition that converts, both entry types, a pool condition and an entry
  condition, a payment with two items to choose between, two tiers with the second behind an
  experience threshold, a trade whose result is enchanted, one whose result is dyed, one selling an
  enchanted book priced by its own result and one selling an explorer map. Each also names something
  this mod reports rather than converts, so a run says both halves of the reporting path still work.
  A second trade table sits beside the first, holding one trade and named by the stocked group
  alone, which is what says both tables were read while the pack was open. A fifth table is the meal
  one, whose two pools each ask `entity_killed` about a different kind of mob: that condition is
  about the moment `minecraft:behavior.eat_mob` rolls a table rather than about a death, so the game
  test writes down what the entity swallowed and reads back which of the two pools fired. A sixth,
  `rubble`, hands out a full stack under `explosion_decay`, which a game test rolls inside a blast
  and outside one.

  The lamp names its sound group in its own `minecraft:sound`, glass, and the pack ships no
  `blocks.json`, so the block sounding like glass says the behaviour pack's component was read. The
  top of its shade names a `glow` material instance, which the lamp's `minecraft:material_instances`
  paints with a texture of its own, and its geometry states how its item is turned in the inventory,
  lifted on a shelf and shown embedded, the last of which Java has no context for.
  `aBlockModelKeepsItsMaterialInstancesAndItsItemDisplay` reads the converted model back. The item
  `tp:tally` names a custom component the way a pack does from 1.21.90, as a key of its own with a
  `step` in its body, which the script registers and answers by tagging whoever used the item with
  that step.

  **`bone_visibility` is applied per state model.** `BlockDefinition.drawsBone` evaluates each
  bone's Molang (or boolean) against the state's values, and `BlockGeometry.elements` leaves out the
  cubes of a bone that comes out false. Mojang does not say whether a hidden bone hides its children
  or how names compare, so here a hidden bone hides its own cubes only and names compare without
  regard to case, as `part_visibility` does on entities. The default model and the block's item take
  each state's first value. `tp:crown` shows its cap only at `tp:uses` 2 and never its rim, and
  `PackGameTests.aBlockGeometryDrawsABoneOnlyInTheStatesItsVisibilityNames` counts the cubes.

  **Bedrock's block geometry is centred on the block.** A full block's cube has the origin
  `[-8, 0, -8]`, where Java's block model runs from 0 to 16, so `BlockGeometry` moves every corner
  and pivot half a block on X and Z. The lamp's geometry is written in Bedrock's frame (its post at
  `[-2, 0, -2]`), and `ItemAndBlockClientGameTest` reads the drawn model's extent back. The same test
  draws `tp:ember_spawn_egg`, which states only two colours: from 1.21.5 Java has no grey egg to
  paint, so `PlatformRegistries.spawnEggTemplate` names `mcaddon:item/template_spawn_egg`, whose two textures
  are drawn for this mod. It also reads the particle texture of the totem, which names `*` and
  `north` and breaks into its `down` face as Bedrock does, and of the lamp, whose
  `minecraft:destruction_particles` names `lamp_on`, and the name of the lamp's item, which from
  1.21.2 is the block's only because `PlatformRegistries.blockItemProperties` asks for the block's key.

  The worldgen side is five biomes, five features and two rules. The overworld biome, `tp:glade`,
  carries the components a Java biome has a field for and three it has none of, so both halves of the
  reporting path run, and a `minecraft:replace_biomes` taking half of the plains, which
  `PackBiomeClientGameTest` finds at the surface of a normal world. It carries no `forest` tag, so the
  bloom rule's torchflowers stay in Java's forests. The two nether biomes, `tp:cinder_wastes` and `tp:soot_fields`, take
  shares of the nether's biomes through `minecraft:replace_biomes` and are the ones a player can
  stand in; each also keeps a `minecraft:multinoise_generation_rules` Bedrock ignores. `tp:smoulder`
  states only that component and `tp:hush` is an end biome, so neither generates, which
  `InactiveAddonClientGameTest` asserts. The features cover
  every kind that converts, and one of them wraps another in a scatter, which is what makes the
  placement chain more than one link. The `mark*` features and `tp:turned_pumpkin` are placed by
  `FeatureGameTests` with `place feature` and read back block by block: a grid walked in the order
  `coordinate_eval_order` names, a uniform spread whose height reads the x it chose, a scatter of
  that grid, three aggregates with each `early_out`, and a single block against each of its
  neighbour rules. One rule hangs
  an ore on every overworld biome and the other hangs flowers on the forests, so a fresh chunk holds
  blocks that can be counted. **The ore places `tp:lamp`, which is the pack's own block**: a run
  where the block registry and the worldgen registry disagree leaves nothing in the ground. The
  flowers are mostly torchflowers, which no feature of the game's places anywhere, and the scatter
  wrapping them states its height as `query.heightmap(variable.worldx, variable.worldz)`, the
  surface query nearly every pack scattering something over the ground writes.
  `PackFeatureClientGameTest` counts the lamps in the chunks round a normal world's spawn, every one
  between the rule's heights, and the torchflowers in a forest, every one in a chunk whose corner
  is forest at the surface.

  The resource pack paints the glade and the cinder wastes, once in each of the two shapes Bedrock
  allows. One has a `biomes/*.client_biome.json` naming a fog of its own; the other is an entry in
  `biomes_client.json` naming a second fog and stating its water half outright, which is what a pack
  written before the split says. Between them the two fog files carry a distance in blocks, a
  distance as a fraction of the render distance, and each of the locations and blocks no Java biome
  has a field for, so the read half and the reported half both run. Nothing about a colour shows in a
  count, so the `fog` scene is where these are looked at and `BiomeColourTest` is where the
  arithmetic is asserted.

  The per-biome file also states what that biome sounds like and what falls through its air, in the
  spellings that put each half of the sound mapping to work. Its ambient loop is the pack's own
  definition, its mood is one of the engine's own names the two editions spell differently, and its
  addition is one they spell the same; an underwater moment is there too, which no Java biome has a
  field for. Its music names an entry in the pack's `sounds/music_definitions.json`, asks for
  underwater music, which reaches the `water` entry beside it, and states a volume multiplier, which
  26 holds and the older versions report. Its precipitation is a white ash density, which is a
  number rather than a count, so `BiomeSoundTest` is what asserts it comes out as Java's own chance.

  The soot fields are the generated biome painted the per-biome way: tints for grass and foliage in
  the behaviour pack, and a water colour, a fog of their own with both halves in blocks, an ash
  density, an ambient loop, mood and addition and a music definition with a volume in the resource
  pack. They carry the tag `soot`, which no biome of the game's does, and `spawn_rules/sprite.json`
  selects on it alone, puts the sprite in the monster population and allows it on crying obsidian.
  `PackBiomeClientGameTest` finds both nether biomes in a normal world, reads every one of those back
  from the client's copy of the biome and its environment attributes, and drives Java's natural
  spawner at an arena cut into the soot fields; a filter answering a pack's own tag against Java's
  biome ids, a sprite built as a creature, or a cinder wastes entry whose water half went missing
  fails there. The same test reads the overworld's sky light, ambient light and sky light factor at
  a late afternoon and finds Java's own, whatever the pack's `minecraft:default_lighting` states.

  `structures/tp/hut.mcstructure` is written by `build.py` with `mcstructure.py`, the little endian
  NBT writer `build_gametests.py` uses too: a stone floor, the pack's lamp and four jack o'lanterns
  written as `minecraft:lit_pumpkin` in the layer above with the rest of that layer left alone, and
  air on top. `functions/hut.mcfunction` places it with `structure load tp:hut ~ ~ ~` and
  `/bedrock scriptevent tp:hut <x> <y> <z>` has the script place it through `world.structureManager`, and
  `StructureGameTests.aPacksStructureLoadsByItsName` reads both copies back on all four versions.

  Four dimension files and one dialogue file are there for the two directories with no count of
  their own. Two of the dimensions state their band of height in each of the spellings Bedrock
  writes it in, `tp:chasm` names the overworld's generator and `tp:mire` states only a height in a
  format before 1.26.50, so the read half and the named half both run. A game test server cannot say whether a dimension became a level, so
  `AddonGameTests.aPackDimensionIsWrittenOrNamed` asks only whether the conversion wrote it or named
  it on the version that runs, and `PackDimensionClientGameTest` takes a player into `tp:grove` on 26
  and reads its band back from the client. The dialogue file holds one scene with a name, text and two
  buttons and one written in rawtext rather than in plain strings, which is the pair
  `DialogueSceneTest` asserts on and the `dialogue` scene photographs.

  The resource pack ships two subpacks of itself, each repainting the sprite in a colour of its own
  and the pack itself painting it in a third, with the higher tier written first so a reader taking
  the last entry rather than the highest tier picks the wrong one. The behaviour pack declares one
  setting of each kind, which is what the three `query.*_pack_setting*` answers and
  `World.getPackSettings` are asserted against; `/bedrock scriptevent tp:pack_settings` tags the
  player with what `getPackSettings` reads (`tp:setting_read_<name>_<value>`) and every
  `packSettingChange` tags them `tp:setting_heard_<name>_<value>`. The resource pack declares a
  label and a toggle written as translation keys of its own `texts/`, a slider and a dropdown, and
  `tp:gazed`'s `pre_animation` copies the three resource settings and the behaviour pack's slider
  into `v.lit`, `v.size`, `v.blue` and `v.heat`, which `PackSettingsClientGameTest` reads through a
  `ScriptClock`. Both manifests also state the fields nothing here
  acts on, a capability among them, so a run says the reporting half of the manifest reader still
  works.

  The book table is the one a game test rolls: it holds a single entry carrying
  `enchant_book_for_trading` and no condition, so the loot function type this mod registers is
  exercised from the converted table through the codec to the enchanted book that comes back.

  The behaviour pack's one script is a two-page handbook, opened by `/bedrock scriptevent tp:handbook`
  run as a player. It is a single 2.x `CustomForm` holding both pages, each page's components shown
  through an `ObservableBoolean` and the title an `ObservableString`, with buttons whose handlers
  turn the page by setting those observables, one handler calling `form.close()` and a
  `closeButton`. A tag on the player names how `show` resolved. The client game test
  `FormClientGameTest`, run by `./gradlew :26.2:runClientGameTest` and part of `check`, opens it,
  turns the page and asserts the same screen now draws the second page and not the first, then
  closes it both ways and reads the tag back: a form whose button press closed the screen, or whose
  observables reached the screen only once, fails there. The same script answers
  `/bedrock scriptevent tp:catalogue` with an `ActionFormData` of eight hundred buttons, whose description
  is longer than the 32767 characters a plain network string carries. `/bedrock scriptevent tp:ledger`
  opens a `CustomForm` of forty lines with a tally and a signing button under them, taller than the
  small window `FormClientGameTest` gives the client: the wheel has to bring the signing button into
  view where a click with the pointer reaches it, and the tally the pack redraws on a press has to
  leave the form scrolled where it was.
  `/bedrock scriptevent tp:hints modal|message|box|custom` opens a form of each generation whose
  controls carry a `tooltip` or a `description` (and a description on each dropdown item). The form
  sends them as the element's `tooltip` and a dropdown's `descriptions`, and `AddonFormScreen` sets
  them as the widget's Java tooltip; `FormClientGameTest` reads the tooltip off the widget. `box` is
  a 2.x `MessageBox` naming three buttons through `button1WithOptions` to `button3WithOptions`. A
  button's `imageDetails.imageSrc` is looked up among the active add-ons like any button icon,
  whichever pack `imagePackId` names, and `MessageBoxOptions.showHorizontalButtons` is not read,
  since the screen lays out one column.

  `animation.tp.wisp.lift` raises the wisp's one bone by four pixels for two seconds, which is what
  `/bedrock playanimation` on an add-on entity is measured by. `/bedrock scriptevent tp:animate_wisp`
  has the script play the lift and then `animation.tp.wisp.hover`, a looping two pixel raise, in one
  named controller, with a stop expression counting frames and the lift as its next state;
  `ServerEntityClientGameTest` reads the hover alone, then the lift, then neither. A clip played
  this way is a `PlayedAnimation`: one controller runs one such clip at a time, a controller of the
  entity's own by that name is held while it runs, and a next state naming no clip of the entity,
  such as `none`, ends it, as the Bedrock Wiki's playanimation page describes.

  The same script watches the game's own villagers the way a pack replacing them does, in Bedrock's
  ids throughout: it compares `typeId` against `minecraft:villager_v2` and `minecraft:xp_orb` as
  each entity spawns, queries the overworld for `minecraft:villager_v2` every tick and spawns a
  sprite it then marks beside each one found, hears `entityHurt` through listeners narrowed to a
  villager and to a zombie, and answers `/bedrock scriptevent tp:villager` with
  `spawnEntity("minecraft:villager_v2")`. Every answer is a tag, which `VanillaNamesClientGameTest`
  reads back after summoning a Java villager and an experience orb: a surface reporting or accepting
  only Java's ids, a listener whose options are ignored, or an `entitySpawn` raised before
  `spawnEntity` has returned each fails there. A villager a player uses is teleported onto its own
  position every tick for two seconds afterwards, which is how a pack holds one still while it
  speaks; from 26 on Java's villager ends its trade on any teleport and Bedrock's does not, so
  `TradeClientGameTest` keeps the screen open through those two seconds and then buys from it.
  A villager taking a job is tagged with the `minecraft:become_*` event that reached the script and
  with the `minecraft:variant`, `minecraft:mark_variant` and `minecraft:skin_id` the script read off
  it then, which is what a pack dressing its own model of a villager does with that event.
  `ScriptGameTests.aVillagerTakingAJobTellsTheScriptWhatItBecame` makes a villager a snowy farmer and
  reads back `become_farmer`, a variant of 1 and a mark variant of 4.
  A villager a spawn egg made of another, which Java makes through `getBreedOffspring` as it does
  a bred one, reaches `entitySpawn` with the cause `Born` and with `minecraft:is_baby` already on
  it, and the script tags it `tp:born_young`; `aVillagerFromASpawnEggIsBornYoung` reads that back.
  Java's egg used on the ground makes an adult, sneaking or not.
  `server.VanillaEvents` raises the other events Mojang's behaviour files raise on the game's mobs, from
  `MobEventsMixin` (`finalizeSpawn` by spawn reason: `spawn_from_village` for a villager made by a
  structure and a naturally spawned cat, `from_wandering_trader` for an event-spawned trader llama; and
  `convertTo`: `entity_transformed` on the new mob), `ShearEventMixin` (`on_sheared`), `RaiderCelebrateMixin`
  and `VillagerCelebrateMixin` (`start_celebrating`). A mob that breeding made is marked in
  `VanillaEvents.bred`, so its `entitySpawn` cause reads `Born`. An add-on entity's event reaches
  `getModifiers()` as the groups it added and removed. `ScriptGameTests` reads each back through tags the
  test pack's script writes.

  `tp:wooly` carries two `minecraft:interact` interactions: a shearing one (`swing`, `hurt_item`,
  `spawn_items`, `play_sounds`, `cooldown`, an event) and one stating `use_item`, and an `on_bred`
  reward in a group; `InteractGameTests` reads each back. `interact_text` and `vibration` are reported.
  A cooldown holds the whole entity, as Bedrock's does. `VanillaLoot` answers a table path no pack ships
  with Java's own table for that mob (`entities/<mob>`, or `shearing/<mob>` for a `_shear` name).
  A Vector3 dynamic property is stored as a `PropertyVector` and handed to a script as a triple.
  A young vanilla mob that grows up raises the event its `minecraft:ageable` names in Mojang's
  entity file, from `AgeableMobMixin`: `minecraft:ageable_grow_up` for all but the rabbit
  (`grow_up`) and the dolphin (`ageable_grow_up`). A pack that draws its own model over a villager
  makes that model young from `minecraft:is_baby` at spawn and grown only on this event.
  `ScriptGameTests.aYoungVanillaMobGrowingUpTellsTheScript` ages a villager and a rabbit through it.

  **A villager's job is also one of its families.** Bedrock's `villager_v2` states a family per
  profession in the component group that profession switches on: a jobless villager is `unskilled`
  and `peasant`, a nitwit `nitwit` and `peasant`, a mason `stone_mason` and `artisan`. A pack such
  as Villager News picks between greeting a trader and refusing a trade by those families, so
  without them every jobless villager answers a click as if it had wares. `BedrockVillager.families`
  holds them and `Families.of` adds them to a villager and a zombie villager (which states the
  profession's family alone). `/bedrock scriptevent tp:families` tags every villager within four
  blocks with each family the script reads, and `ScriptGameTests.aVillagersFamiliesNameItsJob`
  reads them back off a jobless villager, a nitwit, a farmer and a jobless zombie villager.

  **A cured zombie villager keeps its job, in a world that asks for it.** Bedrock's `villager_v2`
  takes the zombie's profession group in `minecraft:entity_transformed`, and the Minecraft Wiki's zombie villager page says a
  Bedrock cured villager keeps its job, while Java's `ResetProfession` takes the job of every
  villager with no job site, no experience and level 1 on its first tick. `MobEventsMixin` calls
  `CuredVillager.mcaddon$cured` on a villager a zombie villager became: an adult keeps its job until
  its brain holds a job site (`CuredVillagerMixin`, saved as `mcaddon:keeps_job`), and
  `ResetProfessionMixin` passes it by until then. A nitwit becomes jobless, since that event names no
  group for one, and a baby takes Java's reset, since the event gives a baby no job either. Every
  cured villager takes the zombie villager's biome, which 26.1.2 alone replaces with the biome it
  stands in.
  The same event and the zombie villager's own copy the skin across, so the add-on state holds a
  villager's and a zombie villager's `skin_id`: `EntityPropertySync.seed` rolls it from the UUID the
  entity first arrives with and `EntityPropertySync.passSkin` gives the converted entity the old one.
  The roll happens only while a pack of the active set names `skin_id` in a script, an entity file, a
  render controller or an animation (`AddonSet.names`, followed on every activation through
  `EntityPropertySync.follow`), because a face nobody reads would be stored per villager and sent to
  every client. `aVillagerHasAFaceOnlyWhileAPackReadsIt` spawns one villager with an empty set
  followed and one with the active set.
  `ScriptGameTests.aCuredZombieVillagerKeepsItsJob` cures a snowy farmer and a nitwit and reads both
  back. All of this is behind the world's Bedrock behaviour for vanilla setting (see "Bedrock
  behaviour for vanilla" below): with it off `MobEventsMixin` never calls `mcaddon$cured`, so
  nothing is kept and a cure is Java's own. `aCuredZombieVillagerKeepsItsJob` turns it on around the
  cure and `aCureWithoutBedrockBehaviourForVanillaIsJavas` cures with it off.

  **A pack's `sounds.json` entry for a mob of the game's own decides what it sounds like.** Villager
  News keys `villager`, `villager_v2` and `wandering_trader` with every moment at a volume of
  nothing, which silences them in Bedrock. `AddonSounds.readVoices` reads every active pack's
  entries, and `EntityVoiceMixin` asks `AddonSounds.voiceOf` at the head of
  `Entity.playSound(SoundEvent, float, float)`, which every mob voice goes through on both sides. A
  Java sound is matched to Bedrock's moment by the last part of its id (`entity.villager.trade` is
  `haggle`, `no` and `yes` are `haggle.no` and `haggle.yes`). A moment with an empty sound or a
  volume of nothing is silent, one naming a sound Java has plays that instead, and one the entry
  leaves out keeps Java's own. The test pack's `villager_v2` entry silences the idle and hurt sounds
  and plays `tp:villager.refuse` for `haggle.no`, which `VanillaVoiceClientGameTest` hears.

  Every command line in the pack that runs while the game is going is written so Java's parser
  refuses it as it stands. On `/bedrock scriptevent tp:commands` the script runs, as whatever sent it, a
  selector asking with `hasitem` about the main hand and about everything carried, a selector naming
  `villager_v2`, `function tp/relay` by its path alone (which calls `tp/relayed` the same way inside
  the file) and `sendshowstoreoffer`, which needs Mojang's marketplace and so is never translated. The
  ember's `tp:ember_command` event tags it through a Bedrock radius and asks for `sendshowstoreoffer`
  as well, and its controller's command tags it
  through a Bedrock radius. `CommandGameTests` reads each of those back as a tag, and finds
  `sendshowstoreoffer` among what `/mcaddon scripts` and `/mcaddon entities` say cannot be translated rather
  than among what did not parse. No function file of the pack carries `sendshowstoreoffer`, because a function
  line is reported as the pack loads, which would answer the event's assertion before the event ran. The dialogue's first button runs `xp 1L`, and `/bedrock scriptevent tp:stock_up` gives the
  player `tp:dust` unless `hasitem` finds one on them; `PackCommandClientGameTest` presses the button
  and asks for the dust twice, and reads back one level gained and one dust carried.

  `functions/tp/gap.mcfunction` tags whoever runs it on either side of a `project` line,
  which belongs to Bedrock's editor and is never translated, so `CommandGameTests` can say the file loaded and both tags landed.
  `functions/tp/unrun.mcfunction` is run by nothing, and its `hud @s hide touch_controls` line, a piece no
  Java client draws, has to be among what `/mcaddon entities` names all the same: that is the
  report `Functions.untranslatable` makes of every function line as the pack loads. The same class
  types `/bedrock` itself: an `execute` chain selecting embers by `hasitem` and running a Bedrock
  `event` behind its `run`, embers selected by `has_property` on a value, on its opposite and on a
  property never declared, players selected by `haspermission` once `/bedrock inputpermission` has
  taken one's camera and mount away (the minecart refuses that one and takes the other, and the
  script hears the change through `playerInputPermissionCategoryChange`), a function named by its
  Bedrock path from Java's own `execute`, and the line a player who is no operator may not run. The
  client game tests ship two functions of a Java data pack of their own under
  `src/gametest/resources/data/mcaddon_gametest/`, whose `bedrock camera` and `bedrock
  playanimation` lines `CameraClientGameTest` and `JavaModelPoseClientGameTest` measure, and
  `ParticleClientGameTest` has the player type `/bedrock particle` and has Java's own `/particle`
  make the one particle Java makes of any type.

  `BedrockCommandGameTests` runs the Bedrock forms of commands whose Java namesake has no word for
  them, each through `/bedrock` and read back off the world, with vanilla entities so that every one
  asserts with no pack installed. `/ride` seats a group only when the whole of it fits a boat, fills
  the boat to its two seats, empties it, brings it to its rider and summons a rider and a ride under
  each of the three ride rules; `/summon` turns what it makes to a rotation, a point and an entity,
  takes a name written before the position, and raises a spawn event the ember answers;
  `/replaceitem` saddles a horse and arms it through `slot.equippable`, and `keep` leaves its armour
  alone and fills an armour stand's empty head; `/structure` saves a region of six different blocks
  to memory and to disk, deletes the disk copy, and loads the region mirrored both ways, turned a
  quarter, without its blocks, at no integrity, into water with and without waterlogging, and a
  layer at a time, each checked block by block where Bedrock puts it; `/tickingarea` holds a
  rectangle's and a circle's chunks, marks and unmarks one to preload, keeps a chunk two areas
  cover until both are removed, the second by a position inside it, and leaves the chunk the game
  test forced for itself forced; and `/schedule on_area_loaded` holds the test pack's
  `tp/loaded`, which counts its runs on a scoreboard, until a ticking area loads the far chunk it
  waits for. `place featurerule` puts the test pack's ore rule into stone the test lays far from
  every other test, and `place jigsaw` places the mod's own one piece pool,
  `mcaddon:gametest/fence`, into water with its jigsaw kept and its fence dry, and again with both
  words the other way. That pool and its template ship in `src/gametest/resources/data/mcaddon/`, the
  template under both `structure/` and `structures/` because 1.20.1 reads the plural; the template
  is a 248 byte NBT file written by hand, a jigsaw named `mcaddon:start` beside an oak fence.
  `place structure` is tested against `mcaddon:gametest/post`, a jigsaw structure (start height 150)
  over a pool of one piece, a template like the fence plus an armor stand. One test per word
  (`ignoreStartHeight`, `keepJigsaws`, `includeEntities`, the liquid setting) reads the blocks and the
  armor stand back, and one asks that an igloo refuses the words. `JigsawSettings.placeStructure` runs the
  structure's own pool through `JigsawPlacement.addPieces` with the fields it reads through
  `JigsawStructureAccessor`, because `Structure.generate` takes no override. `includeEntities` false
  discards the entities that were not in the area before the pieces were placed, since a piece always
  spawns its template's entities. `BedrockTree.MERGED_FORMS` merges Java's short `place structure`
  lines into the node `Structures` registers. `save query`, `setmaxplayers`, `packstack` and `permission` are typed by the
  console after `/bedrock` and read back through what the console is told, because a line run the
  way a pack runs one has a function's authority and each of these asks for more.
  `PermissionGameTests` sets a mock server player to `visitor` and to `member` through `/bedrock
  permission set` and reads back whether a door opened, a chest's menu opened, a block was placed
  and one broken, and a pig lost health. `server.Visitors` holds the visitors in the add-on state
  and refuses their clicks through Fabric's interaction callbacks and `ALLOW_DAMAGE`, registered
  before `WorldEvents` so a script hears none of them; `VisitorMenuMixin` refuses a container
  entity's and a mount's inventory, which open with no click on a block. Everything refused is the
  wiki's list of the player permissions Bedrock's visitor preset has off. `/gametest
  create` lays out the test pack's `tp:hut_stands`, `pos` finds its area, `runthis` runs it there,
  and `runsetuntilfail` runs `tp:fails_the_second_time`, which the test pack's script registers to
  pass once and fail after, until its second round. `/mobevent` holds back the dragon the End's
  fight makes where it finds none, through the event and through `events_enabled`; the test asks
  the fight to look for its dragon itself, through reflection on its private `findOrCreateDragon`,
  because a fight only looks once a player has stood in the End long enough for its arena to load,
  and reads the dragon back from the fight's own record, because a dragon made that moment is not
  yet among the entities its level hands out.

  **A Bedrock line a pack runs has a function's authority, and a command asking for more refuses
  it as an unknown command.** `PackCommand.run` lowers its source to the level Java runs a function
  at, and the Bedrock tree asks each command for its Bedrock level plus one, so `place featurerule`,
  Bedrock's words after a jigsaw's position, `save`, `setmaxplayers` and `permission` parse only for
  an operator typing `/bedrock`. `/bedrock` itself needs no level, so every command registered into
  the Bedrock tree states its own `PlatformCommands.requiring` (Any 0, GameDirectors 1, Admin 2, Host 3,
  Owner 4, from Bedrock's command metadata), and a node with no `requires` is open to every player.
  Java's commands held in the tree keep their own requirements. `/mcaddon` asks GameDirectors. Java's own `place` forms keep the level Java asks for them. A test of one of
  those types it through Java's own tree instead of through `BedrockLines`.

  **`allow-cheats` refuses only what a player types.** `server.Cheats`, on the server's session,
  holds the switch and `CommandsMixin` asks it at the head of `Commands.performCommand`, where a typed command
  still carries the source that typed it; a command whose source is a player is refused unless
  Bedrock's command metadata marks it `requires_cheats` false (the line after `/bedrock` is judged by
  the Bedrock command it names, and a script's custom command by its `cheatsRequired`). Which origins
  keep running was measured on Bedrock Dedicated Server 1.26.52 with cheats off: the console, a
  repeating command block, `tick.json`, a scheduled function, a script's `runCommand`, an animation
  controller's command and an entity event's `queue_command` all ran a cheat command. Bedrock refuses
  some game rules with cheats off (`commands.gamerule.type.nocheatsenabled`) without publishing
  which, so `gamerule` is left to run. `changesettingAllowCheatsStopsWhatAPlayerTypes` in
  `BedrockCommandGameTests` asserts both halves, and `anotherServersCheatsStayOnWhileThisOneTurnsThemOff`
  that a second server in the process keeps its own switch.

  `MusicClientGameTest` plays the test pack's chime through `/bedrock music` and reads back the
  track the client plays: music heard everywhere, looping when asked, turned down by `music volume`,
  queued behind a track that plays once and not behind one that loops, and gone after `music
  stop`. A server tells a client what only it acts on through `Channels.sendInstruction`, one payload
  carrying a kind and a body, which `McAddonClient` hands to the class the kind names.

  **`/bedrock wsserver` (and `connect`) is held by the client.** Bedrock opens the WebSocket from
  the game the player runs, so it reaches what that machine reaches and outlives the world.
  `server.WebSockets` only sends the player's client the address, and only for a line the player
  typed: the `/bedrock` command's executor calls `WebSockets.connectTyped`, which accepts a line
  when `BedrockTree`'s line reader is told `topLevel` (frame depth 0, so not a function line), the
  Java input begins `bedrock ` (so not `execute ... run bedrock`) and the entity is a player. The
  Bedrock tree's own `wsserver`/`connect` always refuse, which covers `PackCommand` (scripts,
  events, timelines, dialogue, functions, WebSocket-run lines), a Bedrock `execute` and the
  console. `client.WebSocketLink` holds a
  `java.net.http.WebSocket` and speaks the JSON protocol. A subscription set and each
  `commandRequest` go back to the server through `Channels.sendRequest`, the one client-to-server
  payload beside a form's answer; a line runs through `PackCommand.said` as the player with the
  player's own authority, and its answer carries Bedrock's status code: 0, `-2147483648` for a line
  that did not parse and `-2147352576` for one that failed. A failure is told from a success by
  the red `CommandSourceStack.sendFailure` wraps it in, since both reach a source through one method.
  `PlayerMessage` (from `ServerPlayerChatMixin`, one call per receiving player), `BlockBroken` and
  `BlockPlaced` (`BlockItemMixin`) are raised; their bodies follow what `socket-be` records Bedrock
  sending, and a field nothing records the values of (a player's `color`, `destructionMethod`, an
  enchantment's `name`) is left out. The other events, `PlayerTravelled`, `ItemUsed` and the rest,
  are not raised: their numbering (travel methods, use methods, Bedrock's numeric entity and biome
  ids) and when each fires are known only from a few observations. Encryption is the ECDH and
  AES-256-CFB8 exchange behind `ws:encrypt`; the old `enableencryption` command form and the
  `cfb` mode are refused. `WebSocketClientGameTest` runs `WebSocketPeer`, an RFC 6455 server on a
  plain socket bound to 127.0.0.1, and asserts the answers, the world change, the three events, an
  encrypted round trip and `closewebsocket`.

  `CameraFadeClientGameTest` reads a fade back as the last rectangle the heads-up display filled
  across the whole screen, which the test source set's `GuiGraphicsExtractorMixin` writes into
  `Drawn` beside every line of text drawn, and a field of view off the camera a frame was drawn with.

  `BedrockRulesClientGameTest` reads `showcoordinates` and `showdaysplayed` back as the lines the
  heads-up display drew, `showtags` as the lines a pickaxe's `can_break` writes into its tooltip and
  `showrecipemessages` as the recipe toast the client is or is not showing; `BedrockCommandGameTests`
  covers the server's two, `recipesunlock` through an advancement's reward and `respawnblocksexplode`
  through a bed used in the nether and a charged anchor used in the overworld.

  Bedrock's border block is `block.BorderBlock`, registered as `mcaddon:border_block` before any
  pack is read and reached from `minecraft:border_block` through `BedrockBlockNames.BUILT_HERE`.
  `BorderCollisionMixin` cuts an entity's movement at the head of `Entity.collide`, before Lithium's
  own redirect inside it, against the columns `BorderColumns` holds per loaded chunk; the
  `LevelChunk.setBlockState` mixin and the client's chunk load event forget a chunk's columns. A
  unit test's bootstrapped registry has no such block, so `IdCensus` answers it from the name alone.
  `BorderGameTests` stops a pig five blocks over the block from two sides; `BorderClientGameTest`
  walks the player into the column over a block under the floor and reads the dust `BorderDust` adds
  going up and down, and none once `showbordereffect` is off.

  `PacketLimitClientGameTest` starts a dedicated server with `enable-packet-rate-limiter=true`,
  writes `packetlimitconfig.json` into the run directory, sends bursts of commands that each add one
  to a score, and reads the score back: a bucket of three that never drains lets three through, a
  looser file nobody reloaded changes nothing, and `/bedrock reloadpacketlimitconfig` lets the next
  burst through whole. `server.PacketLimits` holds the file as read, `BedrockPacketIds` the Java
  packets each Bedrock id stands for, and `ConnectionPacketLimitMixin` drops a packet on the network
  thread before any listener sees it. The switch is read off the dedicated server's own
  `server.properties` through `SettingsAccessor`, so a single player world never limits anything.

  One client game test at a time: `-PclientTests=<A>,<B>` runs only the classes it names, shared
  out between the clients as usual (`-PclientShards=1` for one client).

  `HudClientGameTest` hides and resets pieces of the heads-up display on a dedicated server, one
  piece at a time, all of them, and through the script's `tp:hud_hide` and `tp:hud_reset` probes.
  A piece is watched through the sprite Java draws it with, which a mixin of the test source set,
  `GuiGraphicsExtractorMixin`, counts into `Drawn`: a hidden piece's sprite stops being drawn while
  another piece's goes on. The bystander's display is hidden first and has to leave the client's
  alone, and nothing the client is told may reach the bystander. The paper doll is this mod's own
  layer, `client.render.PaperDoll`, drawn through `Painter.entity` with the inventory's
  own helper for a mob that follows the pointer, so the mixin counts it at `GuiGraphicsExtractor.entity`:
  the test puts the player in a boat with `/ride` and finds no doll while the option is as the game
  started, presses the doll's button in the video settings on, hides and resets the doll, reads it
  gone once the player has left the boat for longer than the 15 ticks it stays, and presses the
  button off again, reading `options.txt` after each press. The option is `PaperDoll.OPTION`, off by
  default because Java draws no doll and nothing in a pack asks for it. `/hud` only hides it. `VideoSettingsScreenMixin` adds it to the Preferences group (to the one list
  the screen has before 26), and `OptionsMixin` saves and loads it through the operation that
  processes Java's first option, because `Options.FieldAccess` is package private. `InputPermissionClientGameTest`
  holds the forward key and moves the mouse the way a player would, and reads back that the player
  neither walked nor turned while `/bedrock inputpermission` had taken the input away, and did both
  once it was given back. `ControlSchemeClientGameTest` drives each control scheme the same way and
  reads where the player stands and faces: the right key turning the player in place under
  `player_relative`, the mouse turning a follow orbit camera and not the player, the test pack's
  `tp:steered` (a free camera looking west whose preset names `camera_relative`) walking the player
  west whichever way they faced, and the pointer of `camera_relative_strafe` under a camera looking
  straight down turning the player toward it. The script's `tp:control_scheme <scheme>` probe calls
  `Player.setControlScheme` and tags the player with `getControlScheme()` or with the refusal.

  Four more things name the game's own items and blocks by Bedrock's ids, each of which Java's
  parser refuses as written and refuses whole: `loot_tables/names.json` drops `golden_rail`,
  `muttonRaw` and `wool` with a data value of fourteen, `recipes/lantern_from_rail.json` crafts a
  `lit_pumpkin` out of a `golden_rail`, `functions/names.mcfunction` gives `record_13` and places a
  `golden_rail` and a `wool` written with `["color"="red"]`, and `/bedrock scriptevent tp:names <x> <y> <z>`
  has the script read a powered rail's `typeId` and place a `BlockPermutation` resolved from
  `minecraft:lit_pumpkin`. `NamesGameTests` reads each back as the Java item or block, and every
  one of the four fails when the mapping is taken out.

  Beside the handbook the script answers probes, each a script event `ScriptGameTests` runs as a
  mock player and each answered by tagging that player with what the script read back: one pushes
  and pops the pack's fog on the player's fog stack, one clones a row of blocks through a filter and
  then moves it, one asks a volume for its nearest and farthest positions, and one asks a block what
  a note block plays off it and stores a value in the block's own store. Two more shake the
  player's camera and stop it, which only a client can show, so `CameraShakeClientGameTest` reads
  the shake back off the client. The script also refuses to let anything tagged `tp:untameable` be
  tamed, tags whatever a player tamed, and tags a player crouching and standing up again. It hears an iron sword being picked up by any entity, through both pickup events and an `itemFilter`, and refuses a diamond one; `aMobPickingAnItemUpIsHeardThroughTheItemFilter` hands three husks a sword each. A player's pickup is raised around `Inventory.add` in `ItemEntity.playerTouch` and a mob's around `Mob.pickUpItem` in `Mob.aiStep`, so the after event names what was taken. It counts
  each first spawn in the player's `tp:visits` dynamic property, which `WorldClientGameTest` reads
  back as two after leaving the world and opening it again. Fabric raises the join before the level
  or the player list holds the player, so `ServerHooks.playerJoined` hands the player to
  `ScriptBridge.remember` first, or every read and write a pack makes in `playerSpawn` is lost.
  `tp:override` overrides the nearest wisp's `tp:settled` to false for the player who sent it, which
  a wisp settled a second after arriving is not, and tags that player when an override of a property
  the wisp never declared is refused; `tp:override_clear` clears the override again. `tp:config` tags the player with two variables and a
  secret `config/` hands the pack, which `ScriptGameTests` writes, reads again with
  `bedrock reloadconfig` from the console and asserts on, and `tp:operator` makes the player an
  operator and unmakes it twice each. `tp:board` asks an empty Java boat for its
  `minecraft:rideable` and seats a sprite through it, the way a pack dressing the game's villagers
  moves its own model into the boat a villager boarded; `BoatSeatClientGameTest` reads the sprite
  back in the boat's seat on the client. Bedrock's boat, minecart, ravager, spider, cave spider,
  skeleton horse and camel husk carry that component outside every group, so the script finds it on
  the Java mob with nobody aboard (`ScriptBridge.ALWAYS_RIDEABLE`); any other vanilla mob has it only
  while something rides it.

  `cameras/presets/` holds the presets. `tp:overlook` is a free camera at 0.5 120 0.5 turned to a
  pitch of 20 and a yaw of 45 that hears from the player, and also states `player_effects` and
  `extend_player_rendering` true; `tp:overlook_east` inherits from it and states only its x and its
  yaw, so a chain walked wrongly leaves the camera at another height, pitch or listener. `tp:distant`
  inherits from it and states both false. `tp:shaded` is a third person camera stating
  `player_effects` false, and `tp:aloft` a fixed boom a hundred blocks over the player looking down.
  `CameraPresetClientGameTest` reads those back off the client's camera and its sound engine's
  listener, through `/camera` and through three script events (`tp:camera`, `tp:camera_default` and
  `tp:camera_clear`) calling `Camera.setCamera`, `Camera.setDefaultCamera` and `Camera.clear`, and
  `AddonGameTests.aCameraPresetsReadFieldsAreNotNamed` asks that none of the read fields is among
  what `/mcaddon entities` names. A function translates a preset or a
  spline in a pack's own namespace unread, because the functions are converted before the cameras
  are read; the command looks the name up as it runs.

  **What of the player a camera draws.** Read from the Bedrock client 1.26.65.1 (FINDINGS-RE
  section 102.3): every camera tied to the player draws the world through the player's effects, such
  as night vision and blindness, and `minecraft:free` does not. A preset stating `"player_effects": true`
  turns them on, and one stating false does nothing, so no preset takes them away from a camera tied to
  the player (`CameraView.playerEffects`). Java reads those effects off the player wherever it draws
  them (the lightmap, the fog, the sky, the nausea warp and a shader mod's uniforms), so
  `PlayerEffectsMixin` answers `hasEffect` and `getEffect` of the local player with nothing for night
  vision, blindness, darkness, nausea and conduit power while the camera hides them. `ClientTickMixin`
  marks the client's game tick, where the real answer stands, so blindness still stops a sprint. The
  effect list on the heads-up display reads the effects whole. Java draws no fire, water or in-block
  overlay on a camera away from the eyes, which matches what Mojang's camera command introduction says
  of a free camera.

  **A free camera draws the players from afar** (FINDINGS-RE section 102.1 and 102.2, read from the
  Bedrock client 1.26.65.1). `extend_player_rendering` is a component of Bedrock's own camera
  definitions, which only `minecraft:free` carries, and no field of a preset, so a preset stating it
  changes nothing and it is not reported. A preset has the extension when its chain ends at
  `minecraft:free`, attached or not. Under it Bedrock draws every player of the camera's dimension no
  further than `3 min(R, 72)` blocks from the camera, with the root vehicle of its stack, every rider
  of that stack, and what a member of the stack leads with that mob's own stack. R is where the
  camera's fog ends in blocks (FINDINGS-RE section 108), no further than the render distance: 72 in
  clear air, less under water, a few blocks in lava or powder snow and 5 under blindness.
  `FogRendererMixin` hands the end of each frame's fog, painted or Java's own, to
  `PlayerFog.drawnTo`; before 26 nothing reports it and R is the render distance held to 72.
  `ClientSession.current().camera.drawsFromAfar` answers for `EntityRenderDistanceMixin` and
  `SodiumEntityCullingMixin`; the frustum still decides. Bedrock keeps such a player only past
  `R - 10` blocks, because its own gather already takes every actor within R of the camera. Decided
  here, as Java's own distance rule stands in for that gather and leaves a pig undrawn past about 58
  blocks: the players are drawn from no distance up to `3 min(R, 72)`. Which entities the server sends
  stays Java's choice around each player. `CameraPresetClientGameTest.effects` reads night vision and
  blindness off the frame's lightmap and fog, each after a camera that draws the other way, and `afar`
  reads the player and a leashed pig off the models the frame drew from a free camera 100 and 240
  blocks up (216 blocks in clear air), from one 100 blocks up whose frame has blindness, and from
  `tp:aloft`.

  **A position and a turn stated for a preset stay with it.** Mojang's camera command introduction
  ("Persistence of Camera State") says a player keeps the `pos` and `rot` a `/camera set` stated
  until `default` or a rejoin, through a `clear` too. `PlayerCameras` keeps them per player and per
  preset as a `CameraRequest`, and `CameraRequest.over` fills a later request's gaps from it. Decided
  here, since Mojang's example names only `pos`: the position and the turn are kept apart, a
  `facing` is a turn and replaces a kept rotation, a script's `setCamera` keeps them as the command
  does and `setDefaultCamera` is `default`, and an orbit camera keeps its `rot`, which turns the
  player again each time it is set. The offsets are not kept. `CameraPresetClientGameTest.kept`
  reads them back.

  `aim_assist/` holds the preset `tp:aim` and the categories `tp:cow_first` and `tp:pig_first`. An
  empty hand takes `tp:cow_first`, which gives a cow ten times the priority of anything else, and
  the preset leaves sheep out. `cameras/presets/aimed.json` is `tp:aimed`, a third person camera whose
  `aim_assist` names `tp:aim`. `AimAssistClientGameTest` floats a pig 20 degrees to one side of where
  the player faces, a cow 40 degrees to the other and a sheep straight ahead out of reach, and reads
  `PlayerAimAssist.target()` and the client's own `crosshairPickEntity` back under the default
  preset, `tp:aim`, `clear`, first person and `tp:aimed`.

  The rest of the presets and `camera/splines/sweep.json` are there for the cameras that move on
  their own, and five client game tests read each one back off the client's camera, all of them on
  `Stage` with the player at 0.5 120 0.5 looking south:

  - `OrbitCameraClientGameTest`: `minecraft:follow_orbit`, `rot` turning the player, `view_offset`
    and `entity_offset`, `minecraft:control_scheme_camera`, and `tp:orbit` (a radius of six and both
    offsets), set by `/camera` and by `tp:camera_orbit`'s `Camera.setCamera` with a view offset of its
    own. An orbit circles the middle of the box, so the expected place is worked out from the
    client's own player. A wall behind the player pulls the camera in to the wall's face. Mojang
    publishes nothing on what stops an orbit camera, so `CameraPlacement.pulledIn` is Java's own
    `Camera.getMaxZoom`: eight rays from the corners of a box a fifth of a block wide round the point
    circled (the entity's middle plus `entity_offset`), cast to where the camera would stand, view
    offset included, the nearest hit deciding.
  - `BoomCameraClientGameTest`: `tp:boom` (a radius of four and a starting turn of 45 and 30), a
    fixed boom that keeps the player's turn as it was set, `rot` over the preset's turn,
    `tp:boom_aligned` turning the player to the camera's yaw, and `tp:camera_boom`'s two offsets.
  - `AttachedCameraClientGameTest`: `attach_to_entity` on an armour stand, an orbit circling it,
    `detach_from_entity`, `tp:camera_attach`'s `Camera.attachToEntity` at the stand's feet, and a
    player refused.
  - `TargetCameraClientGameTest`: `target_entity` with and without `target_center_offset`,
    `remove_target`, a first person camera refused, `tp:watch` held to ten degrees round and ten
    above the horizon, `tp:lookout` following nothing past five blocks, `tp:slow` seen partway round
    at thirty degrees a second, `tp:snap` on the target at once, and `tp:camera_target`'s
    `targetEntity`.
  - `SplineCameraClientGameTest`: `play_spline tp:sweep` seen on its first leg and held at its end,
    rolled 40 degrees, `tp:camera_spline`'s Catmull-Rom curve through four points, and a missing
    spline and a third person camera refused.

  **A spline's roll turns the view the frame is drawn with.** Java's camera holds a pitch and a yaw,
  so `CameraMixin.mcaddon$placeAt` turns the camera's quaternion and its up and left vectors about
  the forward one after the game's own `setRotation`. The view matrix, the particles and the name
  tags all read that quaternion. From 26 the view is placed before `Camera.update` builds the cull
  frustum, so the frustum is built from the rolled view. Picking a block or an entity goes from the
  player and does not move. Mojang publishes no sign for the roll. Here a positive roll tilts the top
  of the view to its right, as an aircraft's does, and `Cameras.roll` reads it off the frame's view
  matrix.
**Fog media are drawn from the fog file on the client.** Java has no environment attribute for lava
or powder snow fog, so `FogRendererMixin` (26 and later) asks `PlayerFog.paint` after `setupFog`.
`paint` blends every medium down Bedrock's fog stack (below) and applies `lava` (`lava_resistance`
while the camera entity has fire resistance, `lava` when that block is absent), `powder_snow`, or,
`weather` mixed over the air by the weather weight (`WeatherWeights.atCamera`). While the Bedbug Vibrant
pack draws, that is Bedrock's weight, which counts the 27 places round the camera and never asks the
camera's own block, so a dry camera block among rain still takes the weather fog (FINDINGS-RE 47.4).
Without the pack the weight stands in as the rain level where rain or snow falls on the camera's
block under the open sky. `FogClientGameTest.media` reads each back off the frame's `FogData`. The open air keeps the
colour the game's environment attributes blended unless a pushed fog states one, and its distances
are the stack's after the weather mix, followed and then held inside the render distance as Bedrock
holds them (read from the Bedrock client 1.26.65.1, `PlayerFog.held`): the start at no more than
`R - clamp((R - 40) / 2, 4, 96)` (224 blocks at R 320) and the end at no more than `R`, where Bedrock's
end limit is R in its normal case. A fog file with no `air` block, as most of Mojang's own are, is
still read.

**Bedrock's fog stack and its biome layer** (`PlayerFog.layered`, read from the Bedrock client
1.26.65.1). The biome layer is 27 places round the camera's block: (0, 0), (±12, 0), (0, ±12) and
(±8, ±8) across, each at the camera's height and three blocks under and over it, each counting a
27th. For one setting a place takes the first fog stating it among the pushed `/fog`, the place's
biome fog and the bottom of the stack, and the setting is the mean over the places: a fog stating
nothing passes its share down. The settings are the fog distances of each medium (start, end, type and
colour together), the water block's `transition_fog`, the volumetric density, the coefficients and
the asymmetry, each alone: a water block stating no transition takes one from a layer under it, as
Bedrock resolves the transition by a getter of its own (FINDINGS-RE 47.4). The biome fog of a place is
an add-on's (`AddonFogs.forBiome`), else the one Mojang's own client biome names (`BiomeFogs`), which 39
of them name `minecraft:fog_default`. The bottom is a definition the Bedrock client 1.26.65.1 builds in
its code, `FogDefinition.FALLBACK` (FINDINGS-RE 117.1), which states every medium: air `#ABD2FF` from
0.92 to 1 of the render distance, weather `#666666` from 0.23 to 0.7 of it, water `#44AFF5` from 0 to 15
blocks, lava `#991A00` from 0 to 0.64 blocks, lava resistance from 2 to 4 and powder snow `#9FBBC8`
from 0 to 2, a zero `transition_fog` that clears at once, and the volumetric air, weather and water of
"The air in force". So no setting falls past it and no place is left out of a mean; a pack's
`minecraft:fog_default` changes only the biomes naming it. Decided here, so a world no add-on fogs
keeps Java's own fog: a medium is painted only while the pushed fog or an add-on's fog at one of the
places states it, or in weather while the Bedbug Vibrant pack draws (below). This kernel differs from
the lighting's.

**A pack's water fog is drawn by the client, clearing through its `transition_fog`.** Read from the
Bedrock client 1.26.65.1 (FINDINGS-RE 71.3, `FogDefinition.Transition`): the share of the way cleared
runs in a straight line from nothing to `mid_percent` at `mid_seconds` and on to the whole way at
`max_seconds`, and is never under `min_percent`, colour and distances alike. A `mid_seconds` of
nothing runs straight to whole over `max_seconds`, and a negative one, or one not under
`max_seconds`, clears at once. The clock counts real time from nothing on the first frame in water,
adding each drawn frame's seconds after it (`PlayerFog.secondsUnderWater`), as Bedrock's does, and
starts again each time the camera goes under. A field left out takes the value all 79 of
Mojang's water fogs state (0.25, 5, 0.6, 30): a quarter of the way until 2.08 seconds, then 0.12 a
second to 0.6 at five. Java's own clearing is skipped wherever a pack's water block is drawn, because
a water block with no transition is drawn at once in Bedrock. `transition_fog` on any other medium
means nothing in Bedrock and is not read. The water fog colour `UnderwaterAmbient` takes is mixed from
the same transition (`PlayerFog.waterColour`).

**The drawn water fog follows its target in real time** (`FollowedFog`, read from the Bedrock client
1.26.65.1, FINDINGS-RE 71.4): colour, start and end move `1 - 0.3^dt` of the way each drawn frame,
`dt` the frame's seconds of real time, about 1.2 a second. On a frame where the camera's medium
changed the fog is set at once: going under, it starts where the transition starts, and coming out it
takes the air's fog. Bedbug Vibrant fogs everything under water by the distances the last frame was
drawn with (`PlayerFog.shownWater`). `FogClientGameTest.transition` freezes the game's ticks, puts the
camera under `tp:fog_glade`'s water and reads the fog 40 client ticks later: with the game time standing
still the frames counted about two seconds, and the fog ended at 5.96 blocks, where following the
transition from its start gives 5.92 and the transition alone 9.01.

**The water fog shrinks with depth and has its own end limit** (`PlayerFog.water`, read from the
Bedrock client 1.26.65.1, FINDINGS-RE 71.5 and 71.8). Its distances, the transition's included, keep
`1 - d / 60` of themselves, `d` being how far the eye's block lies under the height the camera went
in at (or the sea, where that lies higher), whole for no depth and a third from 40 blocks down
(`PlayerFog.depthShare`). The followed fog is then held inside `E = R - clamp(R / 2, 48, 160) + 36`
(196 blocks at a render distance of 320) as the air is held inside `R`, its start at no more than
`E - clamp((E - 40) / 2, 4, 96)`. `FogClientGameTest.depth` reads the fog in a column of water, at its
top and thirty blocks down.

**The open air's fog follows its target a hundredth of the way each drawn frame** (`FollowedFog`,
read from the Bedrock client 1.26.65.1, FINDINGS-RE 71.4), colour and distances, and takes it at once
on the first frame in a medium. Lava and powder snow take their fog at once. **The render distance
hold is put on the followed fog, the air's and the water's alike** (`FollowedFog`, FINDINGS-RE 96.2):
what is followed is the distances as the fog stack states them, 294.4 blocks for a start of 0.92 at a
render distance of 320, and each frame draws that held, so a fog leaving a short one reaches the 224
block limit on the curve toward 294.4. Decided here for the water, whose order was not measured
apart. Decided here: a frame
where Bedbug paints no fog on one side (the game's own fog stands) takes the target at once. The
client game tests and the capture run with `-Dmcaddon.easeFog=false`, which takes every fog setting at
once and ends a water fog's transition as the camera goes under, so a number read straight after a
change is the target; `PlayerFog.easing` turns it back on, which `FogClientGameTest.eases` does to
read the easing as 0.99 to the power of a whole number of frames.

- **`tools/testpack/build_modules.py`** builds a second add-on, whose script imports every
  `@minecraft/*` module the mod provides and calls one thing from each. Its sources are a manifest
  and one script under `tools/testpack/modules/`.

  ```bash
  python3 tools/testpack/build_modules.py --version 26.2
  ```

  It prints a `MODULEPROBE` line per answer, so a run carrying all of them says every module
  resolved. A missing module or a missing named export shows up instead as the pack's script
  failing to load, with no `MODULEPROBE` line at all.
- **`tools/testpack/build_gametests.py`** builds a third add-on, which registers two
  `@minecraft/server-gametest` tests and ships the `.mcstructure` both of them build. Its sources
  are a manifest and one script under `tools/testpack/gametests/`; the structure is written by the
  script, in Bedrock's own little endian NBT, so no file here came out of the game.

  ```bash
  python3 tools/testpack/build_gametests.py --version 26.2
  ```

  Started from the server console, `bedrock gametest run probe:floor_is_stone` has to answer
  `passed` and `bedrock gametest run probe:diamond_is_missing` has to answer with the message the
  assertion raised. A
  test only advances while the server ticks, so a server left empty past its
  `pause-when-empty-seconds` reaches no verdict at all; set it to `0` to work at that pace by hand.
  `verify.py` runs its tests well inside the default minute.
- **`tools/testpack/build_blockprobe.py`** builds a fourth add-on, which asks a script everything the
  block half of `@minecraft/server` offers and prints a `BLOCKPROBE` line per answer. Its sources are
  a manifest, one script and one block under `tools/testpack/blockprobe/`.

  ```bash
  python3 tools/testpack/build_blockprobe.py --version 26.2
  ```

  The block it ships names a custom component, which the script registers as the world starts up, so
  `BLOCKPROBE customComponentPlaced=bp:scripted` in a run is the whole path answering: the pack
  registered a component, a block of its own named it, and placing that block reached the pack again.
- **`tools/showcase/build.py`** builds the Bedbug Showcase, the add-on the store page's pictures are
  taken of. It is written to look good rather than to cover a reader: two mobs with their own
  geometry, animations and render controllers, a quilt block, a toadstool drawn from its own
  geometry, four items, two particles, a biome with a fog and a colour grade, a free camera preset,
  an NPC dialogue scene (`bb:picnic`, which `/dialogue open` shows over a bedbug),
  a script whose `/scriptevent bb:guide` opens an action form and whose `bb:swarm` reads the world's
  pack settings, and settings in both manifests. `icons.py` and `skins.py` paint every texture, and `pack_icon.py` draws the pack icon on a 32 by 32
  grid. The test packs' icons are badges drawn by `tools/testpack/pack_icons.py`.
  Nothing checks it, so it is not a place for a test to assert against.

  ```bash
  python3 tools/showcase/build.py --version 26.2
  ```

  The lumen moth states `has_gravity` false, so a moth summoned in the air hangs where it is put.
- **`tools/vvtour/build.py`** builds the Bedbug Vibrant Visuals Tour, an add-on that shows every
  Vibrant Visuals effect on a stage of its own, in a fresh world of any seed, in Bedrock and in Java,
  so the two can be compared. It is a release asset.

  ```bash
  python3 tools/vvtour/build.py --version 26.3 --check     # into addons/, every block checked
  python3 tools/vvtour/build.py --capture-scenes build/vvtour/scenes.txt
  python3 tools/capture/capture.py --version 26.3 --addon build/vvtour/bedbug-vibrant-visuals-tour.mcaddon \
      --scene-file build/vvtour/scenes.txt --out build/vvtour-capture
  ```

  - `stages.py` writes one function per stage, `fill` and `setblock` lines only, in Bedrock's
    spelling and relative to the stage's origin (the first air block over its floor), each `fill`
    under Bedrock's 32768 blocks. `--check` reads every block name and state against
    `metadata/vanilladata_modules/mojang-blocks.json` in `scratchpad/bedrock`. The table in
    `build.py` places the stages 512 blocks apart from 12000 12000 at a floor of 150, and writes the
    scenes into `scripts/scenes.js` with a digest of each stage's function.
  - The script (`pack/behaviour/scripts/main.js`) teleports the player, waits until
    `Dimension.isChunkLoaded` holds for the four corners of the stage, runs the function with
    `execute positioned` once per digest (a world dynamic property), and then sets the time, the
    weather and the scene's fog with `/fog push`. It holds the day and weather cycles while anybody
    tours and puts them back on Leave the tour.
  - Rain and snow need a biome, and neither edition can set one without `fillbiome`, so the script
    probes candidate spots with a ticking area and `Dimension.getBiome` once per world and keeps the
    first wet or cold one. `/scriptevent vvtour:go <scene> [x z]` skips the probe, which is how the
    capture's scene file puts them in a biome its `anchor biome` line found.
  - The pack ships no whole-world sky, light, grade or water file, because in Bedrock one replaces
    Mojang's look. Java shows Bedrock's look only with the default visuals downloaded, so a capture
    that shows what a player sees passes `--bedrock-defaults` to `capture.py` (or `bedrock_pair.py
    java`), which agrees to both downloads before the world opens, with the files staged as the client
    game tests stage them.
  - The guide book is `vvtour:guide`, kept with `ItemLockMode.inventory` and `keepOnDeath`, and given
    as the player spawns and again every five seconds to a player who has none. A player whose
    inventory has no room gets it at their feet (`Dimension.spawnItem`, unlocked, since a book on the
    ground cannot be locked to an inventory), and no other while one lies within 8 blocks.
    `TourGuideClientGameTest` reads the book in a world Create World made with the tour On, in an
    older world whose list then turns it on, and at the feet of a player with a full inventory.
  - The tour changes its world, so both manifests start their description with a warning, and the
    menu asks once per world (`vvtour:agreed`, a world dynamic property) before the first scene;
    `/scriptevent vvtour:go` skips the question, which is how the capture reaches its scenes.
  - Two things Bedrock 1.26.65 needs that Bedbug does not: the resource pack declares the `pbr`
    capability, or Bedrock turns Vibrant Visuals off while the pack is active, and every block
    names `minecraft:geometry.full_block`, or Bedrock never reads its material instances and draws
    the missing tile. `MessageFormData` answers `button1` as selection 0.
  - The tour carries the bundled add-on's header uuids, so `verify.py run` finds it off in a new
    world. Write `versions/<version>/run/world/data/mcaddon-addons.json` naming the resource
    pack's uuid on, or the script never starts there.
- **`tools/verify/verify.py`** does those game runs without a human watching the log. It starts the
  game, reads the output back for the failures that only appear at runtime, writes
  `build/verify/verdict.json` and a log per run under `build/verify/`, and exits non-zero when
  anything failed. It ends the game on a deadline it keeps itself, because a `stop` typed during
  startup is discarded. It kills only the games it started, matched on `fabric.dli.env=server` or
  `fabric.dli.env=client` so the two halves cannot end each other, holds `scratchpad/verify.lock`
  for the whole run so two of them cannot collide on the port or the world, and refuses to start
  beside a game somebody else is already running.

  ```bash
  export JAVA_HOME=/opt/homebrew/opt/openjdk@25
  python3 tools/verify/verify.py all                     # conversion, server, client and join per version
  python3 tools/verify/verify.py run --version 26.2      # a server, one version
  python3 tools/verify/verify.py client --version 1.21.1 # a client, one version
  python3 tools/verify/verify.py join --version 26.2     # a client connected to a server
  python3 tools/verify/verify.py join --bare --version 26.2      # a second client with no add-ons takes the server's
  python3 tools/verify/verify.py join --other --reshaped --version 26.2   # other versions, and a refused one
  python3 tools/verify/verify.py join --slow --version 1.20.1    # a login longer than every timer on it
  python3 tools/verify/verify.py lan --version 26.2      # a world opened to LAN, a second client joins it
  python3 tools/verify/verify.py lan --dormant --version 26.2   # the host also holds a dormant add-on
  python3 tools/verify/verify.py convert --source <extracted pack directory>   # no game
  python3 tools/verify/verify.py companions --version 26.2  # a server and a client beside other mods
  python3 tools/verify/verify.py companions --bare --version 26.2  # the same, as a client taking the server's add-ons
  ```

  A green `run` proves the mod started, every mixin applied, the packs converted and registered, the
  server reached `Done (`, and no pack script hit a missing `@minecraft/server` member while the
  pack's own entities were summoned and killed. It also types `bedrock gametest runall`, which is why the
  probe pack ships one test written to pass and one written to fail: a run has to report both, so a
  run where every test silently never started fails the same way as one where a test broke. It
  proves nothing about rendering.

  **A dynamic registry entry is safe from any pack that names itself.** What decides it is the pack
  the entry was read from rather than the registry it went into.
  `ResourceManagerRegistryLoadTask.REGISTRATION_INFO_CACHE`, `RegistryDataLoader` before 26, reads
  the pack's `KnownPack`: `optional.map(KnownPack::isVanilla).map(ignored -> stable())
  .orElse(experimental())`, so any `KnownPack` at all gives `Lifecycle.stable()` and the namespace
  does not have to be `minecraft`. With none, the entry is experimental, the lifecycle
  `LevelStorageSource.getLevelDataAndDimensions` folds into the level data is experimental with it,
  and a client puts a screen in front of the world asking whether to load it at all. The game works
  that out again on every open and keeps no record of having been answered, so it is a question the
  player gets every time rather than one they can settle once.

  **Read it off the log line, not off the world failing to open.** `PrimaryLevelDataMixin` opens such
  a world anyway in a development environment and says so at `ERROR`, naming a pack with no
  `KnownPack`. So the check in both directions is that line: a run that should be stable has to not
  carry it, and a run that should be experimental has to carry it. A missing
  `Starting integrated minecraft server` line proves only that the world did not open, which a hang
  or a crash gives just as readily.

  Three kinds of pack, measured on 26.2 with a client and the mod's own line read back:

  - **A mod's own `data/`** (this mod's, or the test mod's `src/gametest/resources/data/mcaddon/`)
    is safe. Fabric gives every mod pack a `KnownPack`, so a `jukebox_song`, a `test_instance` and a `test_environment` shipped there all
    leave the world stable.
  - **A converted add-on pack** is safe too, because `PlatformRegistries.directoryPack` gives it a name of its
    own: `KnownPack("mcaddon", <the manifest header uuid>, <the pack version> + "+" + <the first
    eight hex digits of the archive's sha256> + "+" + McAddon.VERSION)`, the digest left out for a
    pack read from a directory. The uuid is what two installations of one add-on share; the version
    separates two releases, the digest two copies of one release with other bytes (the game refuses
    a join outright when two offered packs share one `KnownPack`), and the mod's version is there
    because the bytes in a converted pack are a function of the converter as much as of the pack.
    Built with that `KnownPack` taken out again, one converted `jukebox_song` is enough to make the
    world experimental.
  - **A data pack in the world's own `datapacks/`** is not. One `test_instance` plus one
    `test_environment` written there marks a world exactly as one `jukebox_song` from an unnamed pack
    does, which is what `tools/scene/scene.py` would hit if a scene ever wrote one.

  **A dimension a pack adds becomes a level, and only a real server shows it.**
  `WorldDimensions.bake` unions the keys of the `dimension` registry the data packs loaded with the
  ones the world was saved with, so a converted `dimension` entry is a level the next time that
  world opens, on a dedicated server and in a single player world alike.

  **The same method decides whether that world is experimental, and the test changed at 26.** From
  26 it is `keys.containsAll(BUILTIN_ORDER)`, so a world holding the three dimensions the game ships
  stays stable however many a pack adds. Before that it is `list.size() == VANILLA_DIMENSION_COUNT`,
  so a fourth dimension makes the world experimental whatever pack it came from and whatever
  `KnownPack` that pack carries. `PlatformWorldgen.convertsDimensions` therefore writes a pack's dimensions
  from 26 on and reports them below it, and `verify.py run` asks only the 26 versions for a level.
  A dedicated server is unaffected either way, because it never asks the question, so a red 1.21.1
  client beside a green 1.21.1 server is what this looks like rather than a fault in the pack.

  A game test server proves
  nothing about this: `GameTestServer` bakes its own dimensions against
  `new MappedRegistry<>(Registries.LEVEL_STEM, Lifecycle.stable()).freeze()`, an empty registry, so
  every add-on's dimension is dropped there whatever the pack holds. `verify.py run` types
  `execute in <dimension>`, which the parser refuses outright when there is no such level, and reads
  the line it would have printed back.

  **A dedicated server never asks.** The screen is `WorldOpenFlows`, which is client code. A server
  loaded the same experimental pack, started, ran the console script and stopped with nothing said
  about it, so this is a thing a player meets and a server operator does not.

  **A `dimension` entry naming the same pack's own biome loads on a server and not on a client.**
  Measured on 26.2 with one converted `dimension/overworld.json` whose biome list held the pack's own
  `worldgen/biome` entry beside the game's. The dedicated server read it, the biome generated and its
  ore placed; a client opening a single player world logged `Failed to parse minecraft:overworld from
  pack mcaddon/tp` and stopped on the screen saying the selected data packs prevented the world from
  loading. The same pack, the same file, the same version. `dimension` and `dimension_type` are
  loaded as a set of their own after the worldgen registries rather than with them, and the two
  world loads drive that second load from different places; which of the two answers a reference to a
  pack's own entry differently, and why, is not established here. What follows for a pack either way
  is that a `dimension` entry must not name one.

  **A world that was once opened experimental stays experimental after the cause is gone.** Measured
  while chasing the above: with the offending entry removed from the converted output and the jar
  rebuilt, `verify.py client --version 1.21.1` still reported the world as experimental, and the same
  check passed the moment `versions/1.21.1/run/saves` and `versions/1.21.1/run/world` were deleted and
  the world made again. So a fix is not disproved by a run that still fails; delete both directories
  first and only then believe the verdict. The same holds for the join check, whose client takes its
  world from the server's.

  **An either codec reports the last branch's error and swallows the first.** That is what made the
  above read as the wrong thing entirely. `MultiNoiseBiomeSource`'s codec is
  `Codec.mapEither(<the explicit list>, <the preset name>)`, so a list that failed to decode is
  reported as `No key preset in MapLike[{"type":"minecraft:multi_noise","biomes":[...]}]`, with the
  whole list printed after it. The list in that message is the input the *first* branch was given,
  not something the second branch objected to, so the message reads as the explicit form being
  refused outright when the explicit form is accepted on all four versions. Decode the suspect JSON
  against the inner codec by hand before believing the message: `Climate.ParameterPoint.CODEC` and
  `BiomeSource.CODEC` under a `RegistryOps` over `VanillaRegistries.createLookup()` both parse in a
  unit test, and that is how the failure was narrowed to the one entry whose reference went
  unresolved.

  **What a name costs a server that has one.** `RegistrySynchronization.packRegistry` leaves an
  entry's content out of what it sends when the client acknowledged that entry's `KnownPack`, and
  sends the whole of it encoded otherwise; the entry's id goes over either way. A client acknowledges
  only what its own repository holds, and `PackRepositoryMixin` puts this mod's converted packs in
  that repository, so a client with the same add-on installed reads the entry out of its own copy and
  a client without one is sent everything. Getting the version string wrong therefore costs a bigger
  packet rather than a client short of content.

  Loot tables, recipes, advancements, tags and functions are safe from any of these, because none of
  them is a registry the world's lifecycle is read from.

  The built-in registries are a different thing again, and this mod does write into them at startup,
  which is where its entity types, items, blocks and its own loot condition type go. Fabric keeps
  those unfrozen until mod initialisation has run, and nothing about them makes a world experimental.

  A green `client` proves what the server half cannot reach: every mixin applied on the drawing side,
  every model a pack's items and blocks name loaded, every texture those models name was stitched,
  and the mod reported a client definition for more than zero add-on entities. It takes a world from
  the dedicated server's own when the saves directory is empty, so a fresh checkout needs nobody to
  make one by hand, and then waits for that world's own server to start rather than for a fixed time.
  Waiting for the world rather than for the drawing is what tells a client that loaded from one
  stopped on a screen asking the player a question: everything about models and textures has already
  happened by the time such a screen is up. `1.21.1` also loads Mod Menu, Sodium and Iris, so it takes
  noticeably longer than the other two.

  **A checkout no client has ever opened a world in fails this check whatever the mod does.** The
  world is copied fresh from the dedicated server's own on every run, a client half of it has never
  been through, and the client then stops before starting a server for it. `run`, `convert` and
  `./gradlew build` are unaffected, and the same commit passes the client check in a checkout that
  has one. A worktree is always such a checkout on its first run, which has cost three separate
  passes time spent doubting a change that was fine. Before reading a red client as a fault of the
  change under test, run it in the main checkout.

  Failing in either: `ERROR`, `Caused by`, a crash report, a mixin apply failure, `Registry loading
  errors:` and `Failed to parse <id> from pack`, which are named apart from the rest because a
  registry entry a data pack could not decode stops a client on a screen asking the player to fix
  their packs and a run with nobody at the keyboard would otherwise wait that screen out, `Script error:`,
  `Failed to load function`, `Multi threaded access requested by thread`, `Could not initialize
  class`, `StackOverflowError`, `Unable to load model`, `Missing textures in model`, a Java compile
  error and a Gradle build failure. The last two model checks are logged at `WARN`, which is why they
  went unread for so long. Filtered as normal in a dev environment: `No data fixer registered for`,
  the Realms authorisation failure, `Failed to retrieve profile key pair`, and Sodium force-disabling
  the mixins Iris replaces.

  A green `join` proves what neither half alone can: a client entered a *dedicated server's* world.
  It starts the server, waits for `Done (`, launches a client with `--quickPlayMultiplayer
  127.0.0.1:<port>`, and then reads three things back, none of which a client that merely launched
  can produce:

  - The server wrote `logged in with entity id` and `<name> joined the game`, which it writes only
    after a client finished logging in and spawned into the level.
  - `list` typed into the server console answered with somebody on it, so the client was still
    standing there and not already gone.
  - A message typed into the server console came back out of the *client's* log. Only the server can
    send it and only a client in that server's world prints it, so this is the whole round trip. The
    text is unique per run, which is what stops a line left in an older log passing for this one.

  It also types `give @a <an item the packs declare>` and fails when the server refuses it, and it
  fails when the two halves report different numbers of entity types, items or blocks, because the
  registry sync insists those agree and a bare disconnect reason does not say which registry broke.

  `-PjoinServer=<host>:<port>` in `gradle/mod.gradle.kts` is what passes the address, next to the
  `-PquickPlay=<world>` the single player half uses. The server is given `online-mode=false` and
  `enforce-secure-profile=false`, because a dev client has a made-up name and no session and is
  refused before any of this mod's code is reached otherwise.

  **The second client and the sync modes.** `./gradlew :<version>:runJoinClient` is a second dev
  client with run directory `versions/<version>/run/join-client/`, its own `addons/` and
  `.mcaddon/`, and the JVM property `-Dmcaddon.role=guest`, which is what `running` and `kill` tell
  it from the first client by. `-PjoinServer` and `-PquickPlay` reach both clients. `-Pserved=<dir>`
  gives a dedicated server the `mcaddon.served` property, so it also hands out every archive in
  that directory. The harness only waits on, and ends, clients that belong to its own checkout, so
  other worktrees' game tests do not block it; servers are counted across all checkouts because
  they share the ports.

  - `join` is the original check, the first client sharing the server's add-ons.
  - `join --bare` empties the second client's directory and expects `Downloading N add-ons`,
    `Received N add-ons from the server.` and `Activated the server's add-on set of N add-ons.`,
    the item and chat round trip, N archives under `join-client/.mcaddon/received`, and, after the
    harness stops the server under the client, `Restored the installed add-on set.`.
  - `join --other` gives the second client the server's archives with the manifest version raised
    (a same-shape copy that gets replaced) plus the `sv` add-on the server lacks (which stays
    installed and goes dormant). `join --reshaped` gives it a copy whose `tp:lamp` has one more
    `tp:level` value, and expects `The server's copy of <add-on> cannot replace yours without a
    restart.` and no world.
  - `join --slow` is `--bare` with the `-PslowJoin=<seconds>` property, which the join client
    reads as `mcaddon.slowJoin` in a development run and waits for between holding every archive
    and activating them. It waits 75 seconds, past the 600-tick login timer and the 30 second read
    timeout before 1.21 and past the server's minute without a message, so the client reaches the
    world only while the login heartbeat, `ServerLoginTimerMixin` and `Outgoing`'s waiting on an
    activating client all work. It reads the login's length off the two logs' timestamps, from the
    client's `Connecting to` to the server's login line, and fails on `Took too long to log in`,
    `Timed out`, `ReadTimeoutException` and `stopped making progress`. Measured on 1.20.1 with each
    part taken out, it fails each time. With no heartbeat the server ends the login with `Timed out`
    30 seconds after the last piece. With no mixin it ends it with `Took too long to log in` 31
    seconds after the client connected. With the minute counted from the last acknowledgement
    whatever the client was doing, it ends it with `stopped making progress` 60 seconds after the
    download. With all three in place the login took 80 seconds.
  - `lan` runs the first client with a saved world as host. A development-only handler,
    `client/LanRequests`, answers a `lan.request` file in the host's run directory: each line is a
    console command for the integrated server, and `publish` opens the world to the LAN through
    `PlatformClient.publishServer`, which also turns authentication off because a dev guest has no
    session, then writes the port to `lan.port`; `open <world>` opens a saved world while none is
    open. The host is made creative and the world peaceful before anybody joins, because a zombie
    kills a survival host at night and a dead player holds no chunks. The guest is the second
    client. The host's log must hold no `Received`, `Downloading`, `Activated` or `Restored` line
    while it hosts. `--dormant` has the host client join a dedicated server serving an add-on the
    host has not installed, leave, and only then open its world with `open`, all in one process,
    because a dormant add-on is one the process registered: a host started afresh holds none. The
    guest is then offered it as an inactive entry. `all` runs both. Before 26 `LanRequests` waits
    for the resource reload's overlay to go before it acts: the leave's reload is still showing it
    when the harness asks for `open`, and a world opened under it waits for it inside
    `Minecraft.doWorldLoad`, which it never leaves.
  - A fresh game directory has no `options.txt`, and the game then opens its accessibility
    onboarding screen instead of the quick play it was told to run, so a client in a new worktree
    sat on the title screen until the deadline. `play` writes `onboardAccessibility:false` first.

  A green `convert` proves the output under `versions/<version>/run/.mcaddon/converted/` holds one
  texture per texture the pack ships, one sound event per definition, and an `_n` and `_s` sidecar
  per texture set that asks for one. A stale cache shows up here as a count that moved.

  It reads what a game wrote rather than converting anything itself, which is why `all` runs it last.
  A pack is converted again as soon as anything in it changes, so `convert` on its own after an edit
  reports on the conversion before that edit until a game has opened the pack.

  With no `.mcaddon` in `versions/<version>/run/addons/`, every mode reports that there was nothing
  to test and still passes.

  A green `companions` proves this mod behaves beside the mods a player is likely to have. It runs
  the same server and the same client, and reads three more things out of each log:

  - Every mod the version's `gradle.properties` pins for this side really loaded. A mod whose own
    manifest says it draws is left out of a server run by Fabric with nothing written about it, so
    `COMPANION_IDS` in `verify.py` states which side each one belongs to and a run asks only for
    the mods that side was ever going to load.
  - No injector lost its target. Mixin logs that at `WARN`, so the error check never sees it, and an
    injector that found nothing is a feature switched off in silence. One naming this mod's own
    configuration fails the run. One naming a neighbour fails it too, unless the whole target class
    is absent, which is what a mod's optional integration with a mod nobody installed looks like.
  - Fabric resolved the set at all. `Mod resolution failed` means the run proved nothing about
    anybody.

  `companions --bare` runs `join --bare` instead of the server and the client, and reads the same
  three things out of the join server's and the second client's logs. That client registers the
  server's blocks, items and entity types after the freeze while every companion is loaded, so a
  companion holding an array sized at startup from the block state list fails it on the first frame
  after the join.

  The mods themselves are `companionMods()` in `build.remap.gradle.kts` and `build.named.gradle.kts`,
  each pinned by exact version in `versions/<version>/gradle.properties` and installed only for a dev
  run. They are chosen for overlap with what this mod touches: Sodium, Iris and Indium replace the
  renderers, Lithium rewrites the entity, explosion, piston and chest paths this mod injects into,
  Ferrite Core repacks the block state storage, Entity Texture Features and Entity Model Features
  both extend the living entity renderer this mod adds a layer to, C2ME moves chunk loading onto
  other threads, and Lithostitched and Terralith write dynamic registry entries from packs of their
  own. A version with no build of one leaves the property empty.

  **The two remapped targets carry fewer of them.** Loom remaps a mod for 1.20.1 and 1.21.1 and
  drops the libraries that mod ships inside itself, so C2ME, Lithostitched and Terralith do not
  start there and their properties are empty. 26.1.2, 26.2 and 26.3 need no remapping and carry the
  whole set, so run `companions` against 26.2 to exercise all of them.

  **What the companions cost.** A 26.2 dev client loads 95 mods with the whole set and a 1.21.1 one
  loads 63 with the ones that work there, against the handful Fabric API alone brings. The
  extra mods are downloaded once and cached. Terralith replaces overworld generation, so the first
  world a version makes takes longer than a vanilla one and every later run opens the world it left.
  Nothing about the jar changes: none of them is compiled against.

  **`PrimaryLevelDataMixin` masks this.** It reports an experimental world and opens it anyway in a
  development environment, so a companion writing a dynamic registry entry from a pack with no
  `KnownPack` shows up as its `ERROR` line rather than as a screen. Read the line; do not read a
  world that opened as proof the entry was stable.

  **A world the dedicated server made is one a client stops in front of.** `check_client` copies one
  out of `versions/<version>/run/world` when `saves/` is empty, and that `level.dat` carries
  `WasModded`, which is a second question `PrimaryLevelDataMixin` does not answer. Such a run reports
  `the world never opened` whatever else is installed: a 1.21.1 client with every companion property
  blanked, 57 mods in the game, stops at the same point as one with all of them. Read that line as
  the world rather than as the mods.

- **`tools/scene/scene.py`** runs a scene inside the game with nobody at the keyboard. `verify.py`
  types into a server console, which reaches everything a server can be asked and nothing a player
  does; the models, the attachables, the forms and every script path carrying a player only run once
  somebody is in a world.

  ```bash
  python3 tools/scene/scene.py --version 26.2            # every scene
  python3 tools/scene/scene.py --version 26.2 --scene entities
  python3 tools/scene/scene.py --version 26.2 --version 1.21.1   # both at once
  ```

  **The versions run at the same time and the scenes of one version run in turn**, because a version's
  scenes share one saved world. Each version's client is told not to pause when it loses the focus,
  because only one window has it and a paused game draws its menu instead of the world. A picture is
  asked for by writing `screenshot.request` into the version's run directory, which a development
  client watches for: it hides the heads-up display, saves a screenshot and deletes the file. No
  window has to be brought to the front and no key sent, so the versions are photographed at once.

  A scene is a list of commands and the lines that have to appear afterwards. The commands are
  written into a datapack in the world's own `datapacks/`, in a function tagged `minecraft:load`, so
  the game runs them itself as the world opens. Nothing is typed and no window has to be focused. A
  picture of the window is kept beside the log, and the datapack is removed again afterwards.

  It takes a world from the dedicated server's own when `versions/<version>/run/saves/` is empty, so
  `verify.py run` once is all the setup there is, and it reads the entity and item names to place out
  of the archives in `addons/` themselves, so a checkout with no add-on still runs and simply places
  nothing. Reading them out of the mod's own cache instead places whatever an earlier run left there.
  **Only commands every supported version spells the same way belong in a scene**: 26 renamed the
  game rules, and one command that will not parse takes the whole function with it, which is what a
  name no longer in any pack is. Each scene asks the world how much of what it placed is standing
  there and says so, so a picture of an empty stage cannot pass.

  The `items` scene stands one armour stand per add-on item and puts the item on its head, which is
  what draws an item icon, its tint and its model in the world. The heads-up display is off while
  the picture is taken, so an item in a hotbar or in a hand would not be in it.

  The `held` scene stands one copy of every entity the packs declare, puts the first item in each
  one's main hand and puts the first item any attachable is described for on each one's head. Only
  a model carrying a `rightItem` bone draws the first and only one whose definition enables
  attachables draws the second, so the row is what says which entities do. The items an attachable
  belongs to are read out of the archive's own `attachables/` rather than named here, for the same
  reason the entity and item lists are.

  The `fog` scene paints the stage with the first biome a pack declares and floods half of it, so one
  frame holds the fog colour a pack's `fogs` file puts over the distance and the water colour its
  biome tints the pool with. Every scene starts by putting the stage's biome back, because
  `fillbiome` is what the world keeps rather than what a scene builds. 1.20.1 registers no biome from
  a pack, so the scene fills the pool there and names no biome: a command naming one would not parse
  and would take the whole function with it, and the picture that comes back is what the game paints
  when a pack's colours have nowhere to go.

  The `dialogue` scene opens an NPC conversation on a pack's own entity, which is the one place a
  scene photographs a screen rather than a world. A single player game pauses behind a screen and a
  scheduled function in a paused game never runs, so the scene asks everything it has to ask first
  and opens the screen in its last line.

- **`tools/scene/zoom.py`** cuts a piece out of a scene's picture and scales it up without smearing
  the pixels, for looking at one subject rather than the whole window.

  ```bash
  python3 tools/scene/zoom.py build/scene/26.2-items.png --slice 2/11
  python3 tools/scene/zoom.py build/scene/26.2-items.png --box 340 380 560 470 --out /tmp/one.png
  ```

- **`tools/capture/capture.py`** photographs the Vibrant Visuals scenes, an off and an on picture
  of each option in a scene lit and graded by Mojang's own files, and is the gate for a rendering
  release (see "Releasing"). The tests assert the numbers a change was written against, and a
  picture shows what they never asked about: a sky gone white, a sun gone orange.

  ```bash
  bash tools/census/fetch.sh                              # bedrock-samples, once
  python3 tools/capture/capture.py --against <last capture> --fetch-references
  python3 tools/capture/capture.py --only 02,09           # the scenes with those tags
  python3 tools/capture/capture.py --measure-only --against <dir>
  ```

  It copies the test pack into `build/capture/<version>/work/`, puts Mojang's `atmospherics/`,
  `lighting/`, `color_grading/`, `water/` and biome fog files from `scratchpad/bedrock` in it (each
  entry with one key added, so `MojangCopy` does not leave it to Java), writes client biome files
  naming them for the Java biomes the scenes stand in, and makes labPBR `_s` maps of the copper and
  tuff blocks from Mojang's `_mers` maps. Nothing of Mojang's is committed, and neither are the Bedrock
  pictures, which `--fetch-references` downloads from the Minecraft Wiki into
  `scratchpad/capture-references/`. The scenes are `tools/capture/scenes.py`; scene B of each
  feature is framed to match the Bedrock picture `REFERENCES` in `capture.py` names for its tag.
  `--references <dir>` reads them from a directory instead, by the wiki file name or as
  `<nn>-<feature>-bedrock[-<variant>].<ext>`, whatever the number, the way the capture rig's
  `reference/` names them. `means.md` then lists each scene B picture less its Bedrock picture,
  region by region. `--addons <dir>` installs the add-ons in that directory in place of the capture
  pack (an empty directory shows a game with no add-on), and `--mod-resources <zip>` has the capture
  mod carry a resource pack's assets, such as labPBR maps. A scene's `also` line takes
  `block_light:<quality>` for a Block Light Quality.

  **The lighting terms, one picture each.** A scene's `toggle debug` takes its picture and then one
  more per term `client/render/VibrantDebug` names, `<scene>-debug-<term>.png`, with `--ungraded`
  beside each. The term stands in place of every pixel the deferred pass lit, handed on as the grade
  reads a lit pixel with no fog or air over it, so the `.ungraded` file reads it in lux, or as a plain
  number for a term that is one: `sky` (the sky light from 0 to 1, the probe weight, and on a texel
  with a subsurface share its face, 1 down, 2 up, 3 west, 4 east, 5 north, 6 south), `ambient`,
  `direct` (the sun on a white texel, the subsurface light included), `specular`, `albedo`,
  `subsurface` (how much sun the shadows let through, how much comes through from behind, the share),
  `probe` and `split` (`F0 A + B`, `A`, `B`). Every other pixel reads nothing. `motes` is no lighting term
  and the capture takes no picture of it (see the motes under Bedbug Vibrant). The term is `StateSlot.DEBUG_TERM` of
  the pack's state; a development run starts with `-Dmcaddon.debugTerm=<term>`, and no other run
  draws one. `LeafDuskClientGameTest` reads the terms off a leaf's underside at 12400.

  The pictures are taken by `CaptureClientGameTest` in the `gametest` source set, which is in no
  entry point list of the test mod. `./gradlew :<version>:runCapture`, which the script starts,
  launches one client in `run/capture/` the way the client game tests launch theirs, with the
  capture's add-on in place of the test pack and `work/mod/` added through `fabric.addMods`: that
  mod names the class as its `fabric-client-gametest` entry point and carries the `_s` maps. So the
  client game test suite never runs it and the mod jar never carries it. The class reads each
  picture through `Screenshot.takeScreenshot` of the main target, as `ColourGradingClientGameTest`
  does. Scenes marked `iris` are drawn by the Bedbug Vibrant pack, so Iris has to be among the
  companion mods; Terralith is left out, so the biomes are vanilla. Only that pack draws the water, so
  every water scene inside it (16 and 36) is marked `iris`.

  The pictures and `means.md` (the mean colour of the whole frame and of its top, middle and low
  rows) land in `build/capture/<version>/`; `--against` writes `against.md` with each region's
  change and marks a channel moving more than `--threshold` (3). A move is a question, not a
  failure: read the picture. The run takes one `minecraft-client` slot and about twenty minutes.

  **Two captures of one commit match within 3 per channel in every region, except the lit water and
  cave scenes.** Measured over three captures of one commit in one world, 72 of 89 pictures match
  within 1 and every picture but those below within 3. The pictures in `TWO_LOOKS` in `capture.py`
  (16 B, 16g, 16p, 36, 09 B and 09g with the option on, 09p) come out in one of two looks per run,
  up to 10 apart, and `against.md` marks a move within that as `two looks` rather than `MOVED`. All
  of a run's copies of such a scene take the same look, with the scene's blocks, the client's sky
  and block light, the game and day time, the sun angle, the camera, every environment attribute,
  the lightmap's inputs, the fog the frame is drawn with, the block atlas layout and Sodium's
  translucency sorting all measured the same in both looks, and with colour grading off, mipmaps
  off or the sections rebuilt before the picture. The cause is not found.

  The test holds still everything else that moved between runs:

  - **The world is saved.** Java does not place a world's features in the same order on every run,
    so two worlds made from one seed differ in their trees. The first capture makes the world, stands
    at every scene until the client holds each chunk in view, and keeps an untouched copy as `world/`
    beside the pictures. `--against` takes that capture's world and `--world <dir>` names one, so a
    release is compared in the world of the capture it is compared with.
  - **The client is told its render distance** (`Options.broadcastOptions`). The server sends a
    player the chunks of the distance the client last sent, and Fabric starts the client at 5, so
    without it a scene saw five chunks whatever it asked for.
  - **Nothing in the world moves.** Random ticks and every spawner are off, every entity the setup
    did not summon is discarded before the clock stops, and `place` runs with the overworld's random
    seeded from the command line, so a `place feature` grows the same tree.
  - **Every clock is set.** Once the clock stops, the game time moves forward to a multiple of the
    clouds' round, more than a round ahead, plus the scene's `cloudclock` (0 unless a pair names one;
    the capture fails a scene whose client shows another residue): the clouds stand in one place, and a pack's water fog
    is drawn cleared, since `-Dmcaddon.easeFog=false` ends its `transition_fog` at once. The test mod's
    `IrisTimerMixin` holds Iris's `frameTimeCounter` at 10 seconds (the shader pack's waves and
    caustics) while `VibrantShaders.pinnedSeconds` names a time, which VibrantWaterClientGameTest
    also uses so a slow software renderer reads the same waves, Java's water vision is full (its water fog), and the test mod's `LightmapFlickerMixin`
    holds the random walk Java's block light flickers by at nothing.
  - **The weather is settled.** Bedrock's weather weight (`WeatherWeights`) takes seconds to follow
    the weather, so a scene after a rainy one would carry its rain; each scene starts it at its own
    weather (`WeatherWeights.settle`).
  - **The light settles.** After the setup the test waits until neither the server's nor the
    client's light engine has had work for two seconds, then draws 200 frames before the first
    picture, which the shader pack's shadow map fills over.
  - **The exposure starts afresh.** `GradePass` adapts by wall clock time and starts its average
    again after a pause of over a second, so the test thread waits 1.2 seconds, while the client draws
    nothing, before the frame it photographs. Particles are minimal and cleared first.

- **`tools/capture/bedrock_pair.py`** takes the same scene in Bedrock with Vibrant Visuals and in
  Java with Bedbug, so the drawing can be tuned against a real pair rather than a wiki picture. The
  scenes are `tools/capture/pairs.py`: fixed coordinates in a world made from one seed (since 1.18
  both editions shape the land from a seed alike; trees and grass are placed apart and differ), a
  camera given as a spectator's feet, a time, a weather, and setup commands both editions spell
  alike. Scene 00 stands two white pillars 20 blocks apart and 20 ahead, and `compare` reads each
  edition's vertical field of view off them, which is what `--bedrock-fov` is set from.

  ```bash
  python3 tools/capture/bedrock_pair.py java --only 04      # capture.py with --scene-file, seed 12345
  python3 tools/capture/bedrock_pair.py prepare             # Bedrock's world and options.txt
  ~/Games/bedrock/BedrockOnLinux-3.0.0-x86_64.AppImage play --hidden &
  ~/Games/bedrock/BedrockOnLinux-3.0.0-x86_64.AppImage inject --wait ~/.local/share/bedrock-mcp/bedrock_mcp.dll
  python3 tools/capture/bedrock_pair.py shoot --only 04   # opens the newest world (--menu), then shoots
  ~/Games/bedrock/BedrockOnLinux-3.0.0-x86_64.AppImage instances close <id from instances list>
  python3 tools/capture/bedrock_pair.py restore
  python3 tools/capture/bedrock_pair.py compare             # means.md and side/<scene>.png
  ```

  Output goes to `scratchpad/pairs/<date>/`: `java/`, `bedrock/`, `side/` (Java left) and
  `means.md` (each region's mean in both editions and Java less Bedrock). **Bedrock's pictures are
  Mojang's game output and stay in the scratchpad; never commit one.** The Java half is
  `capture.py --scene-file`, so it needs what a capture needs. The Bedrock half needs the owner's
  BedrockOnLinux install and BedrockMCP v0.0.2 (`~/.local/share/bedrock-mcp/bedrock_mcp.dll`,
  SHA-256 `6c786fe3c62593890e3383579bfa64b4da3a64dfa0b7aaf42caf188b7a7a5cb8`, with a `config.json`
  holding an `auth_token`). The launcher commands are typed by hand, in the form above, because
  those are the forms the owner allowed. `prepare` refuses to run beside a running Bedrock, writes
  the world `minecraftWorlds/bedbug-pairs` from another world's `level.dat` with the seed, creative,
  cheats and a still world, and sets Vibrant Visuals (`pairs.BEDROCK_VIBRANT`) and the camera
  settings in `options.txt`, keeping the original for `restore`. **Bedrock places its trees anew in
  every world made from one seed**, so the first `restore` keeps the world in
  `scratchpad/pairs/bedrock-world/` and every later `prepare` copies that world in place of making
  one, with the pair functions written again. Either way `prepare` sets the world's `LastPlayed` to
  now, since the game lists worlds by it and `--menu` opens the first one. A `prepare` that finds no kept world but a
  `bedbug-pairs` world in the game keeps that one first. Delete that folder only to start a new world, and then
  shoot every pair again: a Bedrock picture from another world compares other trees.
  **An add-on pair** names a folder of `tools/capture/pair_addons.py` (`Pair.addon`), each holding one
  folder per pack written here; `fogpair/` gives the vanilla desert the fog `fogpair:dust` (air from 8
  to 96 blocks, which applies in clear weather, and a volumetric air block) through a client biome
  file naming the desert's own other collections, and pair 22 stands in it. Both halves install the
  add-on for its pairs alone. `prepare` copies its packs into the world as `pairaddon_*` and lists them
  in `world_resource_packs.json` and `world_behavior_packs.json`; every `prepare` clears those first,
  so a kept world never carries an add-on into a plain run. A Bedrock run takes pairs of one add-on or
  of none: with no `--only` it takes the plain pairs, and an add-on pair is prepared and shot by
  naming it (`--only 22`). `java` shoots the plain pairs with `--addons`, then each add-on's pairs in
  a run of their own into `java-<addon>/`, whose pictures it moves into `java/`. `capture.py` turns
  every installed add-on on in a given world's add-on list, since a saved world asks the player
  before it takes a new add-on. The DLL presses keys, clicks and
  reads pictures from the Direct3D 12 back buffer without the window having the focus; a click
  registers only through its `feed` method. `shoot` opens the world with `--menu` (`MENU`): the title
  screen, then a click on Play and one on the first world card's name, at points of the 1060 by 689
  window; on 1.26.65 the tab key sequence runs into the People panel instead. Escape on the title
  screen opens "Do you want to exit Minecraft?", so the `title` step reads the back buffer first
  (`screen_of`: the grey Social and Dressing Room buttons, or that question's black message box),
  clicks Cancel on the question and presses Escape only over any other screen. A click or key that
  leaves the window unchanged is tried three times, and the run then stops naming its
  `bedrock/menu-<n>.png`. `--menu ""` shoots a world already open. A line typed into the chat runs
  as a command only when it starts with `/`, and a command closes the chat screen; a plain message
  leaves the screen open, and no key the DLL sends closes it then, so `chat` clicks the field
  (`CHAT_FIELD`, a point above the hotbar; the typed text is dropped until the field has been clicked),
  clears the key that opened it, types, and stops the run when the window's bottom strip shows no change
  after the chat opens or after the line is typed (`strip_changed`; the click point and the check are
  untested against a running Bedrock). Typed setups lost a line now and then (scene 06 lost three of its
  coloured pillars once), so a scene's setup is not typed: `prepare` writes the behaviour pack
  `bedbug_pairs` into the world (listed in `world_behavior_packs.json`) with one function per pair,
  `pairs/<tag>`, holding its setup, camera, time and weather (`Pair.bedrock_commands`, each fill cut
  under Bedrock's 32768 blocks), and `pairs/rules` with the game rules. `shoot` types `/tp` to the
  camera, waits for the land, then `/function pairs/<tag>`. **Each picture records where Bedrock's
  clouds stood**: `shoot` writes the client ticks since the world opened (the seconds since the last
  `--menu` step, times 20) into `bedrock/clocks.json`, and `java` (and `pair_gate.py`, from the folder
  of the picture it compares with) stands Java's clouds at that clock, else at the pair's own
  `cloud_clock`, which is fitted on the gate's baseline picture (FINDINGS-RE 83.2). A shot with
  `--menu ""` records no clock. **The rain and snow pairs (16, 18) are shot
  last**, `shoot` ordering the chosen pairs so any with weather come after the clear ones: Bedrock's
  weather weight lingers for minutes after the weather is cleared and the next pair would carry it. When
  shooting them alone or in another run, wait five minutes after them before the next pair. Still look at each Bedrock picture. `drive picture <file>`,
  `drive key <name>`, `drive click <x> <y>` and `drive chat <line>` act on the running game one
  step at a time. The hidden
  window is 1060 by 689, so `compare` cuts Bedrock's picture to Java's 16:9 about its middle. Tell
  the owner before a Bedrock run: it loads the GPU and plays on the owner's account.
  `java --java-dir <name>` and `compare --java-dir <name>` keep a second Java build's pictures
  apart (`side-<name>/`, `means-<name>.md`); run `java` from that build's worktree, with
  `--out` naming the same folder and `--world` a copy of the first run's world, so the trees match.
  `java --ungraded` (and `capture.py --ungraded`) also writes each frame as the colour grade reads it,
  beside its picture as `<picture>.ungraded`: the scene light in Bedrock's lux, which is what a
  RenderDoc capture of Bedrock gives as scene units (the pre-exposed value over the pre-exposure).
  `tools/capture/ungraded.py <file> --at <across>,<down>` prints the region means and single pixels,
  so a pair can be compared before the post chain as well as after it.
  `java` installs the capture pack by default, which is the test pack with Mojang's files: its ore and
  flower rules change the world and its `shadows/global.json` draws blocky shadows at 32 texels where
  Bedrock's default is 16. `--addons <dir>` and `--mod-resources <zip>` pass through to `capture.py` to
  shoot the Java half with the add-ons a player has instead. Bedrock 1.26.65 has no `fillbiome`
  ("Unknown command") and its `fill ... replace <block>` left spruce logs and leaves standing, so a
  scene that needs a biome stands where the biome grows (Bedrock's `/locate biome minecraft:<id>`
  finds it) and builds only with plain `fill` and `setblock`. When the title screen has no People
  panel, the escape `MENU` starts with opens "Do you want to exit Minecraft?" and a later key quits
  the game; `--menu` with the two clicks alone opens the world then.
- **`tools/screenshots/shoot.py`** takes every picture of the README and the Modrinth gallery
  from a fresh run, so they can be taken again after a change to the look.

  ```bash
  bash tools/census/fetch.sh                       # bedrock-samples, for the staged Mojang files
  python3 tools/screenshots/shoot.py               # game, pairs and compose
  python3 tools/screenshots/shoot.py compose --docs   # and copy them into docs/images/
  ```

  `game` runs `ScreenshotsClientGameTest` through `runCapture -PcaptureTest=ScreenshotsClientGameTest`,
  with the Vibrant Visuals Tour installed: it says yes to both downloads (the build staged the files),
  drops `tools/showcase`'s archive (`-PcaptureDrop`) onto the Add-Ons screen and installs it, and in a
  world with every Vibrant Visuals part on lays the showcase's picnic on the flattest open plains it
  finds, with cherry trees grown on the ground round it, then photographs it, the screens, the
  tour, and a closed room high over the world lit only by torches on an altar between two posts, under
  Block Light Quality Point Lights and Point Lights+. The Point Lights+ frame keeps the Point Lights
  frame's exposure (`VibrantShaders.heldExposure`, through `GradePassExposureMixin`), the client drops
  torch smoke (`VibrantShaders.smokeless`, through `ParticleEngineMixin`), and the ticks are frozen
  between the frames, so only the setting differs. A shadow keeps the block light ambient, which
  follows the brightest light and falls with the square of its level, while point lights add up and
  scale with their emission: three blocks from one lantern its point light is about as strong as the
  ambient, so a shadow of a lantern keeps about half of the light. `game --only <groups>` (`-PcaptureOnly`)
  takes only the groups named (`scenes`, `screens`, `downloads`, `items`, `meadow`, `tour`,
  `point-lights`), which is how one picture is taken again in a few minutes. The progress screen is staged by setting `MojangDownload.MATERIALS`' progress by reflection,
  because a staged download finishes at once. A chunk's own heightmap answers its top block where the
  level's answers the air over it, and `#minecraft:dirt` holds no grass block. `pairs` is
  `bedrock_pair.py java --addons <empty> --bedrock-defaults` for the pairs `shoot.PAIRS` names, all at
  once, since `capture.py` deletes the pictures of an earlier run: a game holding no add-on, with
  Bedrock's own files in use, which is what a player with Vibrant Visuals sees. `compose` writes
  `build/screenshots/images/`: JPEG files of at most 400 KB, and each pair, the colour grade, the
  tour and the point lights as two whole frames side by side, labelled. Only pairs built by their own setup lines are
  shown, since generated land and trees differ between the editions. **The pair pictures are the only
  Bedrock pictures the repository may hold, and only under `docs/images/`.** The Bedrock half is the
  newest `scratchpad/pairs/<date>/bedrock/` holding every pair, or `--bedrock <dir>`. Each batch of
  pictures is reviewed by the `screenshot-critic` agent before it is published.
- **`tools/census/script.py`** says how much of the published script API this mod offers, which is
  the one measurement `/mcaddon scripts` cannot make. That report names what a *loaded pack* asked
  for and did not get, so a pack that never opens a form says nothing about forms, and a surface no
  installed add-on touches reads as complete. The census compares against Mojang's own type
  definitions instead, so the answer does not depend on which add-on is installed.

  ```bash
  python3 tools/census/script.py          # a line per module, implemented of published
  python3 tools/census/script.py --list   # and the name of everything missing
  ```

  It measures against material that is not committed, because it is Mojang's rather than ours:
  `bedrock-samples` and the published `@minecraft/*` packages, under `scratchpad/`. Run
  `bash tools/census/fetch.sh` to get them, or just run `tools/checkall.sh`, which fetches what is
  absent and leaves what is there alone.

  **A missing top level name is the serious kind.** A module is linked before any of it runs, so a
  pack importing one name the module does not export loses its whole script rather than the line
  that used it. A missing member costs only the call. Keep the first number at zero: add the name and
  report it through `unsupported(...)` when there is nothing behind it.

- **`./gradlew :26.2:runServer`** for the same check by hand: grep the log for `Bedrock Add-ons`,
  `Done (`, `ERROR` and `Caused by`. Mixin failures fail the server, so a clean start proves
  registration, conversion and mixins applied.
- **`tools/census/fields.py`** counts the fields inside each entity component rather than the
  components themselves, which is the gap every other measure here leaves. A component whose name is
  handled and whose body is never opened reads as implemented and does nothing; so does one whose
  field is read in the wrong unit.

  ```bash
  python3 tools/census/fields.py                        # the table and the gated gaps
  python3 tools/census/fields.py --strict               # non-zero while a gated field has no reader
  python3 tools/census/fields.py --min-declarations 1   # and the whole tail below the gate
  python3 tools/census/fields.py --component minecraft:teleport
  ```

  The published side is the field list in Mojang's own JSON schemas under
  `metadata/json_schemas/server/entity` in `scratchpad/bedrock/bedrock-samples`, together with how
  many of Mojang's own entities declare each field, which is what says whether a gap matters: a
  field a hundred entities declare is worth more than ten with one each. The mod's side is the field
  names that reach a `has`, a `get` or one of the JSON helpers inside the reader that names the
  component, following the helpers that reader calls and the type its body is handed to. That side
  is an upper bound, so a field the census calls unread is one no reader mentions anywhere.

  `--strict` fails on a field eight or more of Mojang's entities declare that has neither a reader
  nor a reason in the `REASONS` table at the top of the script. A reason states what Java holds
  instead, so "Java's look goal picks how long it looks" closes `look_time` and nothing else. The
  tail below the gate is counted in the same line and listed by `--min-declarations 1`, because a
  field one entity declares is a reading list rather than a regression.

  Three defects this found, none of which any count of component names could see: `minecraft:health`
  read `value` as the ceiling so a mob could never be healed past what it spawned with;
  `minecraft:angry` was read as a flag, so an entity was angry for life and its `calm_event` never
  ran; and the goals ran in the order their components happened to be written in, because nothing
  read the `priority` all sixty-eight `behavior.look_at_player` declarations carry.

  **A reason is a claim about Java, and it is checked against Java.** Read the class it names in the
  game jar before believing it: of the reasons this table once carried, most named something Java
  does let an entity set, a protected method, an overridable getter or a price on the mob. Checking
  them turned up defects a reason had been covering: `breed_cooldown` was read as how long the mood
  lasts; `avoid_water` was overwritten by the price `minecraft:preferred_path` sets and
  `can_pass_doors` was read as `can_open_doors`; `base_buoyancy` was read under a name no schema has;
  `can_be_stolen` was read as whether the entity takes a lead at all; an empty `minecraft:home` held
  the entity to sixteen blocks where Bedrock restricts nothing; `nearest_attackable_target` fell back
  to hunting players for any family no Java class stands for; and the anger a reason said already
  spread spread nowhere. A default a pack leaves out is the same kind of claim: Bedrock turns at
  thirty degrees a tick, breeds only what is tamed and avoids no damaging block unless told to.

  **Naming a class credits its fields only when the class is built from a component.** A class
whose one constructor is private and empty, such as `Goals`, holds helpers, and its helpers are
followed by name instead. Credited by name, `Goals` once lent `control_flags` and the range ends to
some 150 components that read none of them.

**The census sees a method only by its modifier.** A reader written as a package-private method
  with no `public`, `private`, `static` or `final` in front of it is not found, so the fields it reads
  are credited to nothing and a field read there can fail `--strict`. Give such a method a modifier.
  A constructor with a modifier is a reader like any method. A field read by walking an enum's
  `values()`, whose constants are written `NAME("field", ...)`, counts as read, which is how
  `PlayerDefinition.Action` names the `minecraft:exhaustion_values` prices.

  **A table of factories keyed by component name counts as a switch.** Each `entry("minecraft:...",
  ...)` of a `Map<String, ...Factory> NAME = Map.ofEntries(...)` is read as an arm, a method
  reference in it (`SleepGoal::new`, `StrollGoal::walking`) as the call it stands for, and what the
  method looking a name up (`NAME.get(`) reads before the lookup counts for every entry, as the text
  before a switch's first arm does. `GoalFactories.GOALS` and `TARGETS` are read this way.

  With no `scratchpad/bedrock/bedrock-samples` checkout it reports that there is nothing to measure
  and passes, the way the rest of the harness does with no add-on present.
- **`tools/molang/MolangCheck.java`** parses every expression a real pack contains and checks the
  answers that can be worked out by hand. Molang fails silently by design, so zero throws is not the
  measurement; the assertions are.

  ```bash
  gson=$(find ~/.gradle/caches -name 'gson-2*.jar' | head -1)   # the parser reads JSON expressions too
  javac -cp "$gson" -d /tmp/molang/out $(find src/main/java/at/ioexception/mcaddon/bedrock/molang -name '*.java') \
    tools/molang/MolangCheck.java
  java -cp "/tmp/molang/out:$gson" MolangCheck <expressions.txt>
  ```

- **`tools/preview/render.py`** bakes a geometry with the same conversion the mod uses and paints a
  front and a side view to a PNG, so model work can be checked without launching the game. It reads
  a resource pack directly: geometries from `models/**/*.json` in both the 1.12 and the 1.8 shape,
  and a texture from the `.png` or the `.tga` at the path a pack names.

  ```bash
  python3 tools/preview/render.py --assets "<pack>/Villager News 1.0 Add-On RP" \
    --geometry geometry.oreville_vn.-754165646 --texture textures/oreville/vn/dix \
    --out /tmp/villager.png --size 512
  ```

  Pass a geometry name it does not have and it lists the ones it does.
- **`/mcaddon packs full`** and **`/mcaddon scripts full`** (or the same without `full` on the
  console) report what loaded and what a pack asked for that is not implemented.
- **`tools/census/components.py`** measures the other direction. The in-game reports only see what a
  loaded pack happened to ask for, so they can say nothing about a feature no pack used. This reads
  the vocabulary Mojang publishes and the names this mod acts on, and prints coverage per surface
  plus every missing name. No pack, no game.

  ```bash
  git clone --depth 1 https://github.com/Mojang/bedrock-samples scratchpad/bedrock/bedrock-samples
  python3 tools/census/components.py            # prints the table and the gaps
  python3 tools/census/components.py --strict   # exits non-zero while a gap has no decision
  ```

  The published side comes from `metadata/` in that checkout: the entity component schemas and the
  entity docs, the engine's Molang query and function lists, the block component schema together
  with the block docs, and the item component schemas. The block docs are read beside the schema
  because Mojang leaves `minecraft:custom_components` out of the schema and names it only in the
  documentation. The block components are read from both schema folders, `block/` up to 1.26.50
  and `block_components/` from 1.26.60. With `metadata/` absent it falls back to the component names the vanilla behaviour pack's
  own entities use, which is a lower bound rather than the vocabulary. `scratchpad/` is gitignored,
  so the checkout is never committed.

  **Three things Mojang's own material hides, each closed by how it is read.** Half of the vanilla
  entity and item files carry a `//` comment or a comma before a closing brace, which `json` refuses,
  so they are read through `lenient` in `mojang.py`, the one tolerant reader every census uses.
  `Entity component definitions.json` is the master property list and leaves three of Mojang's own component schemas
  out of it, so a `minecraft_*.json` schema file no other schema points at with `$ref` counts as a
  component in its own right; one another schema does point at is a piece of some component's body
  and does not. And Mojang publishes every `query.` name and no list at all of the `context.` ones,
  so `AddonQueries.CONTEXT` declares which of that switch's own case labels belong to the second
  namespace and the query surface leaves them out.

  The mod's side is read out of the source: the `IMPLEMENTED` declarations in `AddonEntities`,
  `AddonItems` and `AddonBlocks`, the `entry("...")` keys of the goal tables in `GoalFactories`, and
  the `case "..."` labels in `EntityEvents.applyComponent`, `Filter.evaluate`, `EntityQueries.query`
  and `MolangMath.call`. A name added to one of those tables or switches counts the moment it is
  added. `EntityQueries.query` hands
  the names it does not know on to `queryMotionAndState` and `queryEquipmentAndTimers`, which the
  census reads too: the JVM never compiles a method past 8000 bytes of bytecode, so one switch over
  every query ran in the interpreter. Keep each of the three under that size (`javap -c`).

  The run ends with the lists worth reading. **Names in the source that the published vocabulary
  does not contain are stale or misspelt**, and that list means nothing else, so it is empty while
  the source is right. A spelling read on purpose because packs older than the current schemas ship
  it goes in a `LEGACY` declaration beside `IMPLEMENTED`, which the census subtracts and then lists
  under its own heading, so a tolerance stays visible without standing in the alarm. Such a
  declaration may only carry a name `IMPLEMENTED` also carries and no published schema has; one that
  is published today or read by nothing is named in a list of its own. Names an `IMPLEMENTED`
  declaration carries with no reader of their own are either a component Java does for every mob
  anyway, which is why the declaration names it, or a coverage claim nothing backs; each
  declaration's docblock says which it allows.

  **A gap with a decision is listed apart from one without.** `AddonItems.BEDROCK_ONLY` and
  `AddonBlocks.BEDROCK_ONLY` name the item and block components Java has nothing to answer with, each with its reason in the docblock. They still
  count against the percentage and are still reported as a pack declares them, and `--strict` fails
  only on a missing name no such declaration carries, or on a declared name that has since been
  implemented or stopped being published.
- **`tools/census/model.py`** does the same for the drawing side: geometry, animations, animation
  controllers, render controllers and client entity definitions. Mojang publishes a JSON schema per
  behaviour pack component and none for any of these, so this measures against the files instead.
  The resource pack in `bedrock-samples` is Mojang's own and carries every shape the engine accepts,
  for every vanilla entity.

  ```bash
  bash tools/census/fetch.sh
  python3 tools/census/model.py            # the table, then what is dropped and what is stale
  python3 tools/census/model.py --strict   # exits non-zero while a dropped field goes unreported
  ```

  The published side is one counter per kind of declaration: how many geometries, bones, cubes,
  faces, animations, keyframes, controller states, render controllers and client entities carry each
  field. The mod's side is the field names one named reader method takes out of a JSON object, found
  by reading the `has`, `get` and helper calls in that method's body, so a field starts counting the
  moment a reader names it.

  Missing fields are listed with how many published declarations use each. That number is what makes
  a gap worth ranking: `animation_length` is absent from 337 of 436 vanilla animations, and a reader
  defaulting it to zero holds every one of them on its first frame.

  Anything the census reports as dropped either has a reader now or is named below under what is
  read and what is not. A dropped field a reader names in one of its `UNREAD` constants is reported as
  a pack declares it and is marked `(reported)`; `--strict` fails on the rest. A field read that the published files never declare is a reader being more
  tolerant than vanilla, which is fine, or a misspelling, which is not.

### What the drawing readers do not read

Every standing drop is reported through `GapReport.unsupported` at the reader that drops it, so
what the census calls missing is what `/mcaddon entities` names. The field names sit in a constant
beside the reader rather than inside it, because the census reads a reader's own string literals to
decide what it acts on and a reported field is still a dropped one.

- **`rebuild_animation_matrices`** is declared by 14 of Mojang's render controllers and Mojang
  documents it nowhere. They are the bogged's and the stray's body and clothes, the player's cape,
  six persona passes, the two villager job level passes and the old zombie villager,
  whose one controller draws its one geometry. So the flag is not tied to a pass over another
  geometry. The name asks for the bone matrices to be worked out again for the pass.
  `BedrockModelRenderer` poses every pass from `animator.poseOf` as it walks it, so each pass is
  built that way whether or not it declares the flag. What Bedrock does for a pass leaving it out
  is not published, so the field stays reported.
- **`filter_lighting`** is declared by nine render controllers and Mojang documents it nowhere, in
  the schemas, the doc modules, `Entities.html`, the Bedrock wiki or the legacy and RenderDragon
  material and shader sources. Every one of the nine is a flat or thrown thing:
  an arrow, an egg, a fireball, both potions, a leash knot, an item sprite, an experience bottle and
  a fireworks rocket. What it does to a pass is not established from the published material, so
  nothing is done with it rather than something guessed at.
- **Part of `item_display_transforms`.** A block geometry's transforms become its Java model's
  `display`, Bedrock's `shelf` becoming Java's `on_shelf` from 26. The `embedded` context, the two
  pivots and `fit_to_frame` are reported in `BlockGeometry.display`, because Java has no context for
  an embedded visual, turns and scales a model about its middle, and never fits an item to its frame.
- **A rotation element written as an object naming one axis** (`[{"y": "180 - this"}, ...]`).
  Mojang's schema allows the shape and publishes nothing on what it means; the squid writes `y`,
  `x` and `y` in turn, which may be three turns applied in order. The clip is reported as
  `animation rotation written per axis` and left out. `BedrockAssets.readSection` reads each entry
  of a file on its own, so the clips after it still load.
- **`parent_setup`** is reported for a wearer Java draws with a model of its own, which has no
  variables to write into. **`binding`** on such a wearer finds the part `JavaModelParts` answers
  to the bone, with `rightItem` and `leftItem` seven pixels down each arm as Mojang's humanoid
  geometry puts them, and is reported only for a bone with no part.

**A bound model is drawn in the bone's own frame, its pivots left where the pack wrote them.**
Bedrock makes the bound bone's pivot the model's origin less 24 pixels (Mojang's spyglass is
moved to 27 pixels up to scope at the eye, and wiki.bedrock.dev's attachable guide counters the
same 24), and Java's model origin is already 24 pixels up. `AttachableLayer` is added as
`LivingEntityRenderer`'s constructor returns, before any subclass adds its layers, so it runs
first and clears the head item, armour and hand items of each slot it draws from the render state
the later layers read.

**An item worn in an armour slot draws no attachable while it is in a hand.** `Attachables.on`
passes over a hand slot whose item `getEquipmentSlotForItem` puts in an armour slot, so Java draws
it as an item. Nothing Mojang publishes states this rule. It is decided from what Bedrock does with
attachables that name no slot: Mojang's helmet attachables, and the custom helmet in the Bedrock
wiki's custom armour guide, carry no `item` condition and no slot test, and Bedrock draws a held
diamond helmet flat. A Villager News hat binds its root to `head` by name and is not drawn on the
head while held. An item no armour slot takes, such as the trident, the spyglass or `tp:baton`,
draws its attachable in the hand. `AttachableClientGameTest` holds `tp:topper` and `tp:visor`.

**Of several attachables for one item, one whose `item` condition holds wins.** Mojang ships
`diamond_helmet.json`, naming no condition, beside `diamond_helmet.player.json`, asking
`query.owner_identifier == 'minecraft:player'`, and publishes no rule for the pair. `Attachables.choose`
takes the first whose condition holds and else the first naming the item with no condition, whatever
order the files were read in. Only the chosen one's animator is moved on; the others are asked their
condition through `Animators.standing`. The test pack's `golden_helmet` pair is read back by
`AttachableClientGameTest`.

Seven fields are read outside the renderer itself, which is where to look for them:

- **`visible_bounds_width`, `visible_bounds_height` and `visible_bounds_offset`** are the box Bedrock
  culls a model against. `EntityRenderer.shouldRender` carries the same spelling on all four
  versions, so `AddonEntityRenderer` asks the frustum about the geometry's own extent as well as
  about the box the server gave the entity, and a model wider or taller than its hitbox stays drawn
  while part of it is on the screen.
- **`min_engine_version`** on a client entity says which of several definitions of one identifier is
  parsed, which `BedrockAssets.readDescribed` decides against the engine version the pack's own
  manifest names. A pack every one of whose definitions is too new still gets the first, because an
  entity nothing draws is worse than one drawn from a definition written later.
- **`enable_attachables` and `hide_armor`** gate `Attachables.on`. An entity a pack described wears
  what it has equipped only where its own definition says it may; one Java draws with a model of its
  own carries no such definition and always wears it.
- **`held_item_scale`, `held_item_ignores_lighting` and `hide_held_items`** size, light and hide the
  item an entity holds that no attachable draws for it, in `HeldItems.on`. The bone it hangs off is
  `rightitem` or `leftitem`, which is what `query.item_slot_to_bone_name` answers and what forty of
  Mojang's own entity geometries carry; `BedrockModelRenderer.anchorOf` finds it in the posed model,
  matching the name without regard to case because Bedrock does. A model carrying neither bone draws
  no item, which is Bedrock's answer too.
- **`light_color_multiplier`** multiplies the light reaching a pass, in `AddonModels.Pass.light`.
  Java carries the two light channels as levels packed in an integer, so the multiplier moves both
  and stops at the brightest level there is.
- **`should_update_effects_offscreen` and `should_update_bones_and_effects_offscreen`** keep an
  entity's animation script running while nobody can see it, which `Animators.tickOffscreen` does off
  the client tick. One pass advances the clips, fires their effects and poses the bones, so an entity
  asking only for its effects has its bones posed as well. An entity a frame drew since the last
  client tick is passed over there, since the frames already move its clock, so its script runs
  once a frame as Bedrock runs it, and not once more each tick.

`texture_meshes` is baked beside a bone's cubes, in `GeometryBaker.bakeTextureMesh`: a voxel per
texel the texture draws, both broad faces of each and a side wherever the texel beside it is clear,
every face sampling its own texel, which is `ItemModelGenerator`'s shape cut per texel so a material
without an alpha test still draws only the texels. Mojang documents the fields and not the frame, so
the frame is Blockbench's, the one tool that imports, previews and exports a texture mesh. The
texture lies flat with its columns along X, its rows along Z and its layer running down, against
Bedrock's Y; `scale` stretches it and `local_pivot` is then taken off in those units; `rotation`
turns it the way a cube with the same rotation turns; and `position` puts the pivot at X and Z
measured in the model and at Y measured down from the bone's pivot. Mojang's own declarations agree
with the axes as far as they can be checked without a Bedrock client: the crossbow's turn lays its
diagonal sprite along its holder's arm, pointing the way the arm reaches, and the bow's lays its
arrow along an axis of the hand bone, though that axis is the hand's Z, which faces down rather than
forward once the arm is raised to draw. A texel is the geometry's `texture_width` over the image's
width across, so a geometry declaring its texture's own size draws a texel a model unit wide, and
`use_pixel_depth` set false makes the layer as deep as a texel is wide rather than one unit. The mesh
names its texture by the client definition's `textures` key, not by a path, so `AddonModels` bakes a
geometry once per definition and reads the mask out of the converted image through
`ConvertedPack.textureFile`. A block geometry carrying one is reported, since a block model is built
from elements.

**A controller's `color` is read only under a colour mask.** Bedrock's entity shaders (the
RenderDragon `Actor`, `ActorMultiTexture` and `ActorTint` materials, reconstructed in
veka0/mcbe-shader-codebase) multiply a texture by `ChangeColor` only where the material compiles
with `CHANGE_COLOR` on, which is what `USE_COLOR_MASK` in a `.material` selects: the texel is mixed
toward itself times the colour by its own alpha, and its alpha is multiplied by the colour's.
`OverlayColor`, which `overlay_color`, `is_hurt_color` and `on_fire_color` feed, is laid over in
every one of them; the legacy `entity.fragment` laid it only under `USE_OVERLAY`, and Microsoft's
material documentation still lists that define, so `MaterialDefinition.laysOverlay` leaves the
overlay off a material removing it, as `entity_beam_additive`, `entity_dissolve_layer1` and
`item_in_hand_multicolor_tint` do. Every vanilla render controller stating a `color` names a material that reads
it: `player_spectator`, `warden_bioluminescent_layer` and `horse_leather_armor`.
`MaterialDefinition.readsControllerColour` names the game's own materials defining
`USE_COLOR_MASK`, read off the game's `entity.material`.

**A `MULTI_COLOR_TINT` pass is drawn as two.** The `CHANGE_COLOR__MULTI` branch of the same shaders,
and Microsoft's material page, draw a texel as `mix(r * ChangeColor, g * MultiplicativeTintColor,
ceil(g))` and keep its alpha; the alpha test drops only a fully clear texel. `bedrock.model.MultiColourTint`
splits the texture as painted into its texels with no green, as grey at their red, and the rest, as
grey at their green, and `AddonModels` draws the first in the controller's `color` with its alpha
left out and the second white, each from an image registered at runtime. No render controller field
sets `MultiplicativeTintColor` and Mojang publishes no value for an entity, so it is taken as white,
which leaves the green texels as painted in grey. `tp:dyer` draws `entity_alphatest_multicolor_tint`
over four bands, and `RenderControllerClientGameTest.channelTint` reads both images and both colours.

**A `COLOR_SECOND_TEXTURE` pass is drawn as two.** `ActorMultiTexture` with that define lays the
second texture over the first by the second's alpha, draws the third instead wherever its alpha is
over `ActorFPEpsilon`, as `mix(third, third * ChangeColor, third.a)`, and keeps the first texture's
alpha; its alpha tested form drops a texel only where that alpha is under half and the second
texture is clear. `bedrock.model.ColouredThirdTexture` composes the three untinted and writes the
third, weighted by its alpha, as a second image, which `AddonModels` lays over the first blended in
the controller's `color`, the way a colour mask's `_tint_weights` pass is laid. A texture the
controller does not name is read as clear. `ActorFPEpsilon` is 1e-5 (read from the Bedrock client
1.26.65.1, FINDINGS-RE 125.8), under one step of an eight bit alpha, so the third texture shows
wherever its alpha is not nothing. This is the game's
`horse_leather_armor`, whose third texture is the dyed armour. `tp:charger` draws it over a coat,
markings and armour, and `RenderControllerClientGameTest.colouredThirdTexture` reads both images,
both colours and the blending back.

**A mask pass masks the passes after it that test for equal depth.** Microsoft's material page lists
`stencilRef`, `depthStencilFaceName` and the other stencil keys as deprecated and ignored, and no vanilla
material in `scratchpad/bedrock-legacy-materials/` uses them. The mask pass is `DisableColorWrite` in the
game's `entity.material`, which the game uses once: its ender dragon's `entity_dissolve_layer0`
(`TINTED_ALPHA_TEST`) draws the `exploding` texture into the depth buffer, and `entity_dissolve_layer1`
(`depthFunc` `Equal`) then draws the dragon only where that pass kept a texel. Vibrant Visuals writes the
mask pass's colour too (FINDINGS-RE 117.10), which shows where the later pass drops a texel the mask
kept. `TINTED_ALPHA_TEST` drops a texel whose alpha times `OverlayColor.a` is under half (`Actor`
fragment shaders, `TintedAlphaTestEnabled`), and the dragon's prepass controller fades that alpha through
`is_hurt_color` from over one (1.63 in 117.10's frame), so the alpha is read unbounded
(`ControllerColour.unboundedAlpha`). Java has the same effect for its own dragon:
`RenderTypes.entityCutoutDissolve(texture, mask)` drops a texel where the mask's alpha is over the
vertex colour's. `AddonModels.masked` folds a mask pass into each later pass whose material
`testsEqualDepth`, which then binds the mask texture with its alpha inverted and a vertex alpha of
255 less the first step of 255 at or over the alpha the mask keeps (`MaterialDefinition.keptAlpha`),
so the two tests keep the same texels. While Bedbug Vibrant draws, the mask pass is drawn too, its own
texture dissolved by itself and tinted by its overlay, one submit order ahead of the others
(`AddonModels.Pass.order`), so the later pass lies over it at equal depth. Without the pack it draws no
colour, as Bedrock's classic renderer does. Decided here, as Mojang publishes nothing on them: the overlay
alpha is that of the group `overlaid` lays last (`on_fire_color` while burning, else `is_hurt_color`
while hurt or dying, else `overlay_color`) and nothing where none applies, so such a mask keeps no
texel; the later pass takes its own geometry and bone visibility for the mask's; with no pack a mask with
no later pass testing against it, which would only hide what is behind it, is left out; and a pass
testing for equal depth with no mask before it is drawn as Java's usual depth test. A material
named with a variant, `entity_dissolve_layer0.skinning`, is the game's material before the dot.
`tp:wane` draws the dragon's pair. `RenderControllerClientGameTest.depthMask` reads the folded pass, its
inverted mask, its render type and its vertex alpha back with no pack, and `DissolveClientGameTest` reads
the mask's colour and the skin over it off the frame under Bedbug Vibrant.
`scratchpad/bedrock-legacy-materials/` and `scratchpad/mcbe-shader-codebase-veka0/` hold the copies
this was read from.
`MaterialDefinition.GAME_ALPHA_TESTED` names the game's materials written as `entity_alphatest` with
nothing added (`villager_v2`, `wandering_trader` and the rest), read off the same `entity.material`
copies, so a pass naming one drops faint texels as `entity_alphatest` does.

**A `color_grading/` file grades the frame through a pass of this mod's own, from 26, and only when
the player turns on `VibrantVisuals.COLOUR_GRADING`.** That is the graphics mode Vibrant Visuals with Colour Grading on, Classic by default because Bedrock
grades only under Vibrant Visuals. With it off `ColourGrading.at` returns no grade, so `GradePass` skips the
copy and the draw, unless Bedbug Vibrant lights the world (below).

**A frame Bedbug Vibrant lights with Bedrock's light is always exposed.** Bedrock exposes and tone
maps every frame under Vibrant Visuals, and its measured ambient terms are made for that: a room lit
only by block light comes out about seven times darker than Java before the exposure. So while
`VibrantPack.drawsBedrockLight` holds (Iris draws with Bedbug Vibrant itself, not any shader pack, and
Sun Shadows, PBR, or a Block Light Quality that lights surfaces, as the pack's `bedrockLight()`
decides), `ColourGrading.at` hands `GradePass` at least
`ColourGrading.EXPOSED`: no grade, `generic` and the auto and local exposure. Decided here: a pack's
grade (its bands, temperature and operator) stays behind the Colour Grading option, since the option
is the player's choice and the exposure only repairs the light they turned on; `generic` is the
operator there because it gives a bright Java frame back unchanged. With the option on, a grade naming
no operator, and a biome with no grade, take `generic` and the exposure under that light too. PBR with
no shader pack shades add-on entities only, so it exposes nothing: lifting Java's own caves is not
asked for. Volumetric Lights alone scatters point lights in the air and leaves every surface in Java's
light, so it exposes nothing either; `PointLightsClientGameTest` reads a dark room's floor under it at
the brightness Standard gives. `SunShadowsClientGameTest` reads a block lit closed room with Colour Grading off at no less
than half of Java's linear light. `VibrantShaders.pixelAt` reads an exposed frame whose exposure starts
afresh at the one the adaptation ends at: the exposure adapts by wall clock time and a client test
ticks at the machine's pace, so a pixel read once it changed by a step or less over five ticks
stopped up to five steps short, on CI one run in a few. `VibrantShaders.exposeAfresh` clears
`GradePass`'s last exposure time through `GradePassAccessor`, which takes the branch a pause of over
a second takes, without the pause. It reads the pixel again five ticks later and afresh until the
two agree. `VibrantShaders.pixelsAt` reads many points from one such frame, each at the pixel the
frame's projection (`SkyPass`'s matrices, through `SkyPassAccessor`) puts it on. A wait counted in
client ticks alone, with nothing read off the frames, goes through `UndrawnTicks`, which leaves the
frames out (`UndrawnTicksMixin`): on Mesa's software renderer a frame takes far longer than a tick. A test of a torch's light sets
`VibrantShaders.steadyLight`, which holds Java's block light flicker still (`LightmapFlickerMixin`):
the flicker moves a wall a torch lights by up to three steps from one tick to the next.
`GameRendererGradeMixin` runs `client/render/GradePass` once the world and the hand are drawn, just
before Java submits its screen effects (the fire on a burning player, the block in the face, a totem's
activation), from 26 on. Iris runs the pack's final pass at the end of `LevelRenderer`'s render, and Java
draws its screen effects after it with its own shaders, straight into the main target. Laid over the
frame Bedbug Vibrant hands the grade (`encodeFrame`, with an exponent in alpha), a burning player's
fire turned the whole frame black and white. The screen effects keep Java's look, blended over the
graded frame, neither relit nor graded. **The fire over the view is Bedrock's fire box under Bedbug
Vibrant**, read from the Bedrock client 1.26.65.1 (FINDINGS-RE 84.2 and 117.4): a box locked to the
camera, four walls of a square turned 45 degrees about the vertical, its corners 0.98995 blocks from
the eye (0.7 sqrt 2), from 1.2 blocks under the eye to 0.2 over it, each carrying the fire texture once,
seen through the hand's projection of 70 degrees, so the top edge lies on row 245 in the middle and 138
at the sides of a frame 1060 by 689. Both walls ahead carry the texture's left column at the corner
straight ahead, so the left one is mirrored. A texel under half alpha is dropped and the rest laid over
the graded frame at 0.9 opacity, unlit, ungraded and unbloomed, behind the held item and arm.
`client/render/FireOverlay` draws it in place of Java's two quads (`ScreenEffectFireMixin`, from 26.2),
from one screen covering triangle through `fire_overlay.glsl`, which finds each pixel's point on the two
walls ahead, the only faces the projection reaches. Bedrock tests the box against the depth of the held
item and arm (84.2), so the fire is hidden where the hand is nearer the eye than the box's wall at that
pixel. Iris draws the hand into the main target's depth through a projection of its own (a near plane
of 0.05 blocks, its reversed depth scaled by an eighth and moved up by 0.4375), and Java clears that
depth before its own hand, so `GameRendererHandDepthMixin` copies it first. `FireOverlay` hands the
shader that projection's depth as `a + b / d` at a distance `d` straight ahead, and the shader takes `d`
back out of the copied depth and compares it with the wall's. A depth under the hand's band (the world,
or nothing drawn) gives no hand. Decided here: the world's depth is not tested, as Java draws it through
another projection, and the hand keeps the bob Iris draws it with. Java holds a block about as far off
as the wall at the bottom right of the view or further, so the fire lies over most of a held block, and
a drawn bow stands nearer, so it hides the fire. Without Bedbug Vibrant Java's fire stays. **The fire on a burning entity glows** (FINDINGS-RE 84.3):
Bedrock draws it as an actor in the G-buffer with no texture set, alpha tested at half, emissive one
and roughness one. `FlameMarkMixin` gives its vertex colour an alpha of 254 while the pack draws, and
`gbuffer_fragment.glsl` writes such a texel fully emissive and rough, which the deferred pass lights
and lets glow with PBR off too. `FireClientGameTest` matches the fire over a white and a blue wall
against every frame of `fire_1` laid on the box, reads each fire pixel as its texel at 0.9 opacity
over the graded wall and no fire over the top edge, reads how far off the hand stands at each pixel
through `HandDepth` (a pass of the test mod writes the copied depth's bits into a colour texture, since
the game copies no depth texture to a buffer), finds the fire over a held block of stone beyond the wall
and none over a drawn bow nearer than it, and reads a burning pig's fire in a dark room past 40 lux.
Before 26 the grade still runs after `renderLevel`. The pass copies the main target's colour aside and draws one triangle back over it through
`assets/mcaddon/shaders/post/colour_grade.fsh`, a pipeline registered with `RenderPipelines.register`
as the client starts so the shader manager compiles it with the game's own. `PlatformRender.screenPipeline`,
`screenPass` and `drawScreenTriangle` hold what 26.1.2 and 26.2 spell differently. Before 26 the pass
draws nothing and the conversion names every grading file. The arithmetic is Bedrock's
`ColorPostProcessing` fragment shader (veka0/mcbe-shader-codebase) with the average luminance at its
fixed 0.18, and `bedrock.grading.GradeUniforms.grade` is the same arithmetic
in Java, which `ColourGradeTest` checks against numbers worked out by hand. What the published
material contradicts or leaves out:

- **Which way `color_temperature` turns.** A higher `color_temperature` cools and a higher
  `white_balance` warms. The shader holds both cone ratios: type 0 is D65 over the temperature's
  white (a higher temperature warmer) and any other type the reverse (`ColorPostProcess.Fragment.glsl`
  lines 177 to 199). Mojang's doc module lists `white_balance` first, Mojang's 1.21.90 changelog says
  "Lower temperature values will cause the scene to appear more red" under `color_temperature` and
  more blue under `white_balance`, its 1.21.120 changelog fixed "the white balance mode to become
  inverted", and the vanilla pack grades its hot biomes at 4000 K and its ice spikes at 11000 K under
  `color_temperature`. Only the prose of Microsoft Learn's colour grading page says otherwise. A file
  naming no type is `white_balance` (Learn's default). Bedrock's own pictures agree when the scattering is worked through Mojang's files: the desert sunset
  (`Desert_sunset_VV.png` on the Minecraft Wiki) is the scattering's salmon glow and blue zenith
  turned orange and teal by a 4400 K grade read that way, and would be violet and deep blue read the
  other way; the ice spikes picture's sky is blue, which Mojang's pale ice spikes sky (209, 229, 255)
  only becomes under the cooling reading, its warm clouds and glow being the low sun.
  `ColourGradeTest.aColourTemperatureAboveDaylightCoolsTheFrame` holds both types.
- **6500 K tints white.** The temperature's white is Krystek's Planckian locus, which at 6500 K is
  not D65, and the shader's `LIN_2_LMS` and `LMS_2_LIN` are rounded to three digits and are not each
  other's inverse, so white comes out (1.044, 0.983, 1.036) under `color_temperature` and (0.956,
  1.016, 0.965) under `white_balance`, as in Bedrock (static analysis of the 1.26.65.1 client found
  the same constants). Read from the Bedrock client 1.26.65.1: the type is an enum whose
  `white_balance` is 0 and `color_temperature` 1, and a temperature block is off, at 6500 K and of
  type `white_balance` where the file leaves those out. `ColourGrade.temperatureMatrix` uses those matrices as they stand, and
  `ColourGradeTest.whiteTakesTheShadersTintAtEachTemperature` holds white at 4000, 6500 and 11000 K.
- `shadowsMax` and `highlightsMin` are factors of the average luminance (`ColorPostProcess` lines
  265 and 266, and Learn). Read from the Bedrock client 1.26.65.1, the engine starts both at 1
  (`ColorGrading_Misc.y` and `.z`), so a missing one is 1, the average itself.
- The contrast pivot is the uniform `ColorGrading_Misc.x` times the average luminance
  (`ColorPostProcess` line 462). Read from the Bedrock client 1.26.65.1, the engine sets it to 1
  and no file changes it, so the pivot is the average. `client/render/ColourGrading` decides which collection a biome takes,
with `VANILLA` carrying Bedrock's own client biomes' naming onto Java's biome ids, and blends the
grade over `BiomeCorners`, as Bedrock does: every row by weight, except the white balance, whose
temperature is blended in kelvin (per type, a grade whose temperature is off counting as no white
balance) and the matrix built from the blend (`GradeUniforms.Blend`). `ColourGradingClientGameTest` reads a
wall's pixel out of the main target in plains and again in `tp:glade` and asks that the second is
the first through `tp:glade_grade`. It reads through `Screenshot.takeScreenshot` rather than the
test API's `takeScreenshot`, which draws a frame of its own that Sodium refuses on 26.1.2 (`Global
terrain uniforms have not been updated`). A blend of one grade alone hands back that grade, because
the weighted sum divided back out is not the same floats and the pass would never be skipped.

**Under water the red of a frame rests on the grade's temperature.** Seen through Mojang's default
water, a wall holds about a thirtieth as much red as blue in scene light, and the grade's contrast of
1.15 about the average and saturation of 1.05 leave its red at a few hundredths of the average. A
temperature of 6500 K keeps it there; Mojang's `coolish_color_grading` (9000 K) takes 0.045 of the
green off the red first, and the saturation then takes the red to nothing. Pair 16a stands where
Java's map puts a flower forest (`default_color_grading`) beside windswept hills (`coolish`). Under
Java's fog colour weights the camera took 46 % of the coolish grade and the frame stood at
-17/-7/+8 against Bedrock's; graded over the corners of its cell, as Bedrock grades it, it stands at
-5/-6/+1.

**A grade naming a tone mapper exposes and tone maps the frame as Bedrock's post chain does.**
`bedrock.grading.ToneMapper` holds the shader's six operators by the number its switch gives each:
`reinhard` 0, `reinhard_luma` 1 (the extended curve per channel), `reinhard_luminance` 2 (the
extended curve on the luminance), `hable` 3, `aces` 4 and `generic` 5, Lottes's 2016 curve over the
brightest channel with the other channels kept in ratio to it and run toward white near the top.
Bedrock's order (`ColorPostProcess`): grade the scene light about the frame's adapted average, expose
it by `0.18 / clamp(average) * compensation`, tone map with a white point of
`max(white, min_white_point)`, then gamma. **A tone mapped frame leaves with the plain power of the
gamma**, `pow(c, 1 / 2.2)`, where a frame with no tone mapper takes the sRGB curve: `ColorPostProcess`
hands out `pow(c, 1 / (gamma Misc.w))` while `ColorGrading_Misc2.x` is set, which the engine sets to 1
(read from the Bedrock client 1.26.65.1). It lifts the darkest pixels over the sRGB curve, and the
Bedrock pairs show it: the closed stone room's darkest pixels stand at 9 where the sRGB curve gave 2.
With no tone mapper the shader skips the exposure too, and
so does `GradePass`: such a grade is applied to Java's linear light about the fixed 0.18, as before.

**A tone mapped grade adds Bedrock's bloom after its local exposure.** Read from a RenderDoc capture
of the 1.26.65.1 client (FINDINGS-RE section 48.4): the bloom is a dual filter pyramid of six levels,
the first at half the frame (530 by 344 down to 16 by 10 at 1060 by 689). The way down
(`bloom_down.glsl`, the first level from the frame through `bloom_from_frame.glsl`) takes half the
light at a texel's middle and an eighth of each of four diagonal taps three texels of the level read
off. The way up (`bloom_up.glsl`) adds to each level but the last the level below it through the up
filter: 0.166 of four diagonal taps a texel of the lower level off and 0.083 of four diagonal taps two
texels off, with no tap at the middle. `colour_grade.glsl` reads level one through the up filter once more and adds
`EngineValues.BLOOM_INTENSITY`, 0.02, of it to the scene light after `ApplyLocalExposure`, so the bloom
takes none of the local exposure. There is no threshold, and a flat field gains
`0.02 (0.996 + ... + 0.996^6)`, 11.8 %. The local exposure reads the same pyramid before its way up:
its bilateral grid is built from the second level and its Gaussian blurs the fourth (below).
`GradePass` draws in the order of Bedrock's post chain: the average (Bedrock's histogram and average
in one pass), the way down, the grid, the Gaussian, the way up, the grid's filter, then the grade.
Section 51.1 settles the taps: every offset is per axis and in texels of the level read (the larger
for the way down, the smaller for the way up), the weights are exactly 0.5, 0.125, 0.166 and 0.083, and
the samplers are bilinear, clamped to the edge, which `bloomAt` does by clamping each of its four
texels. A level keeps each texel as three
mantissas over a shared exponent in alpha, which holds dark and bright scene light in sixteen bits a
channel and in the eight 26.1.2 offers, and is read only through `texelFetch`.
`bedrock.grading.BloomPyramid` is the same arithmetic in Java, which `AutoExposureClientGameTest` and
`ColourGradingClientGameTest` read the bloom at the middle pixel through (`GradeUniforms.grade` with a
bloom). Measured on the Bedrock pairs with no add-on and Mojang's own files (Java less Bedrock, whole
frame, against the quarter frame bloom before it): 02 went from +3/+1/+0 to +5/+3/+3, 03 from -6/-5/-3
to -1/-1/+0, 12 from -5/-4/-5 to -3/-2/-3 and 17 from +2/+0/+0 to +5/+2/+2.

Every number the engine sets and no pack states is in `bedrock.grading.EngineValues`, the one place
to change them, read off the 1.26.65.1 client by static analysis (`scratchpad/bedrock-re/FINDINGS-RE.md`
of the main checkout: the render settings constructor and the functions filling the post chain's
uniforms). `generic` is Lottes's curve with a contrast of 1, a mid in of 0.3 shown at 0.18 and a top
of 500, from which the engine works out `b` 0.997265 and `c` 1.36752, a crosstalk of 25 and a cross
saturation of 8; the Escheridia shader pack's public guess had `c` 1.1152 and a cross saturation of 1.
The histogram is `average_luminance.json`'s, plain log2 luminance from -3 across 20, the 80 to 100
percent quantiles, adaptation 1, 1 and 1 per second, the light rate while the average rises and the
dark one while it falls. `tone_mapping.json`'s `min_luminance` -3 and `max_luminance` 4 are stops
over 0.125, so the average is held to 0.015625 and 2; `exposure_compensation` 0 is stops, a factor of
one; `f_stop` 19 puts the white point the other operators read at `0.18 * 2^19`, floored by
`min_white_point` 1. The contrast pivot and the band edges are the average itself.

`GradePass` runs `exposure.glsl` first, into one texel of its own: 64 by 36 samples of the frame,
each the scene light below, binned as Bedrock's `BuildHistogram` bins, sky pixels included and a
luminance under 0.00095 left out, each counting `floor(256 exp(-25 d^2)) / 256`, `d` its distance from
the middle with each axis running 0 to 1, so nothing past 0.471 from the middle counts (`CenterWeight`
25, read from the Bedrock client 1.26.65.1, `EngineValues.HISTOGRAM_CENTRE_WEIGHT`), averaged over the
brightest fifth of the weight as `CalculateAverage` does, and moved from the last
frame's average toward it in stops by `1 - exp(-seconds)`. The average is stored as 24 bits of its
log2 (`post_chain.glsl`), two texels swapped every frame, and a pause of over a second starts it
afresh. A frame's move under half a stored step is lost, so the precision decides how close a fast
client comes to the target: at a thousand frames a second 24 bits stop within a thousandth of a stop
of it, where sixteen bits stop up to a quarter of a stop short. `bedrock.grading.AutoExposure` is the
same arithmetic in Java.

**Java's frame is what `generic` shows of a scene exposed at Bedrock's top clamp.** Bedrock's frame
holds scene light, and Java's holds light already in range. Decided here, the scene light of a pixel
is `generic`'s inverse of its linear light over the exposure of an average of 16,
`AutoExposure.REFERENCE` (0.09). A frame whose brightest fifth shows at or over 0.116, what
`generic` makes of the middle grey, has its average at the top clamp, so it is exposed back at the
reference and keeps Java's brightness, the grade aside. A darker frame is brought up until its
brightest fifth shows at 0.116, by up to the seven stops the clamps span. The evidence is Bedrock's
own screenshots (`vv-shots2/reference/` of the capture rig, the brightest fifth's log average shown on
screen): its dim places stand at that level, 0.129 under water looking at Snell's window and 0.147 in
a cave lit through a shaft, its daylight frames over it (0.30 to 0.75), and its darkest (a trial
chamber at 0.056, an aquifer at 0.070) under it, as frames at the bottom clamp. A compensation that
put the auto exposed level near the daylight frames (two and a half stops) would bring every dim Java
frame up to 0.4 and more, past Bedrock's caves. Measured on the capture rig's trial chamber under Point Lights, Sun
Shadows and PBR with Iris (a closed room lit by five copper bulbs), the frame went from (3, 4, 4) to
(25, 30, 31) over the whole frame, against Bedrock's trial chambers screenshot at (32, 37, 31). The other operators map the same scene light against
the `f_stop` white point, so `reinhard` and `hable` map a daylight frame differently from `generic`,
which gives it back.

**What Bedbug Vibrant lit is handed to the grade as Bedrock's lux.** The pack lights in linear light
where a lux is `SURFACE_PER_LUX` (0.0251), and read back through `generic`'s inverse at the reference
that light came out at about 0.4 of Bedrock's lux in a dark frame. Where Bedrock's average sits at the
histogram's floor of 2^-3 (a closed room lit by the ambient floor, a forest at midnight) nothing
exposes that back, and the Bedrock pairs' closed room (scene 10) showed at 7 against Bedrock's 23.
So while the grade reads the frame as a scene (`StateSlot.GRADE_READS_SCENE`, `ColourGrading.current().toneMaps()`)
`composite2.fsh` hands every pixel with geometry on as `generic` of its light over `SURFACE_PER_LUX`
times the reference exposure (`GENERIC_CURVE`, `GENERIC_CROSS_SATURATION` and `REFERENCE_EXPOSURE`), which the grade's inverse reads back as exactly
that light in lux. The sky stays Java's colour, and a pixel Java's fog took is mixed back toward its
unscaled colour by the fog's share, so the fog meets the sky as before. With the scene in lux the
directional light is the lighting file's lux too (`LightingDefinition.brightness`): by day the sun's
lux over 100 of Java's whole noon light, Java's own luminance where the file states no sun
illuminance. Measured against the pairs (Java less Bedrock, whole frame): scene 10 went from -16 to
-7, 05 from -14 to -9, 02 stayed within 3, 03 within 5, and 04b went from -3 to +8.

**Java's frame is read at most as bright as 0.8 in linear light, and a pixel `generic` cannot show
keeps its own colour.** Java draws its daytime sky with blue at full (`#79a6ff` in a forest). There
`generic` is so flat that the inverse read the sky as about 230 times the middle grey, and its crosstalk
ran the sky's red and green into the blue, since near its top `generic` shows nothing that
saturated. Any grade lifting the sky a little then pushed it past the curve's `hdrMax` and the frame
clipped to white, and even a grade changing nothing turned the sky (121, 166, 255) into (80, 80, 254).
Decided here: `ToneMapper.GENERIC_TOP` (0.8, `GENERIC_TOP` in `post_chain.glsl`) is the brightest
channel the inverse reads, which puts that sky at a scene luminance of 23, Mojang's own noon sky's log
average of 24; and after the tone mapper each channel is multiplied by `ToneMapper.beyondGeneric`, the
pixel over what `generic` shows of the scene light it was read as. That is one for any pixel `generic`
can show at or under the top, so every other pixel is graded as before, and a grade changing nothing
leaves every pixel as Java drew it. Measured with Mojang's grading, lighting and atmospherics files and
Sky Scattering off (sky region means): the forest at 3000 graded went from (255, 255, 255) to
(154, 186, 255) against (156, 190, 255) ungraded, and its ground from (88, 128, 65) to (71, 106, 52), as
the sky no longer pulls the local exposure's average up; the cherry grove at noon went from
(252, 251, 252) to (128, 167, 251), against Bedrock's graded noon sky at (141, 165, 227).
`ColourGradeTest.aGradeChangingNothingLeavesJavasNoonSkyAlone` and the desert sky of
`ColourGradingClientGameTest`, which the test pack grades with `generic`, hold it.

**Light past that top passes as a value above one.** Bedrock's HDR frame carries the sun's disc and
the sun's glints on water at hundreds to thousands of scene units into the bloom, the local exposure
and the tone mapper (FINDINGS-RE section 30), where Java's frame stops at one. Decided here: a frame
value above one, which Java's own frame never holds, is that many times the exposed scene light white
at `GENERIC_TOP` is read as over `ToneMapper.PAST_TOP` (1.01; `topExposed`, and `genericTopExposed` and
`PAST_TOP` in `post_chain.glsl`), colour kept, and `beyondGeneric` gives it nothing back, as it is scene
light already. Bedbug Vibrant hands every pixel on through `genericHandedOn` (`sceneShown` in
`composite2.fsh`, the sky through `skyOf` in `atmosphere.glsl`, the sun in `gbuffers_skytextured.fsh`):
`generic` of its light up to the top, and past it that light over the top times `PAST_TOP`. **The top
is never handed on as exactly one.** One is Java's own white, which `beyondGeneric` draws a quarter
brighter in linear light than the top, and the pack's sixteen bit target rounds any value within about
a two thousandth of one to exactly one. Handed on as one, light just past the top came back as that
white: a dotted circle one pixel wide round a high sun, wherever the air the sun lit crossed the top,
its pixels about 22 levels over the ones beside them. `SunRingClientGameTest` reads it through
`tp:glare`. **Java's own sky stops at one.** Where the sky scattering paints nothing, Bedbug Vibrant
draws Java's sky, and Java adds its sun with its glow, the moon, the stars and the sunrise band over
it. Over Java's noon sky, whose blue is one, the glow went past one, which the grade read as light past
the top, so the glow drew without the colour `beyondGeneric` gives Java's sky back: a darker disc round
the sun with the stepped edge of the glow's 32 texels. `composite2.fsh` stops such a sky pixel at one,
as Java's own eight bit frame does, and `SunRingClientGameTest` reads that sky with the sky scattering
and the air off. A lit surface is never cut at one before it is handed on: `deferred.fsh` and the indirect
specular in `composite2.fsh` keep light past one in the sixteen bit target. Cut per channel, the sun's
highlight on a smooth yellow metal showed red and green equal, a flat pale yellow, where Bedrock's HDR
frame keeps the metal's hue; `MetalHighlightClientGameTest` reads it on `tp:brass`. The sky is handed on
the same way, so the glow round the sun keeps its light past the top
where `generic` alone stopped it there. `encodeFrame` takes powers of two up to 2^15 for it, and the
grade's copy of the frame (`frame_decode.glsl`) and its bloom are sixteen bit floats. 26.1.2 has no
such format, so there the light stops at the top. `AutoExposureTest.aValueAboveOneIsThatManyTimesTheTop`
and `theTopHandedOnEitherWayReadsAsTheSameLight` hold it.

**A tone mapped grade lays Bedrock's local exposure over the scene light first.** Bedrock's PC
deferred configuration sets `local_exposure` true, and its `ApplyLocalExposure` moves each pixel's log
luminance to `average + 0.75 (base - average) + (L - base)`, `base` being its surroundings: the
bilateral grid of the frame's log luminance mixed with a Gaussian blur of it, 0.6 to 0.4. Static
analysis of the 1.26.65.1 client (`LOCAL-EXPOSURE.md` beside `FINDINGS-RE.md`) gives the numbers:
`LocalExposureParams` (0.75, 1, 0.4), `LuminanceRangeParams` log2 -10 to 20, a grid of 32 slices
over cells of 32 texels of the bloom pyramid's second level, filtered per slice by a Gaussian of
radius 6 cells and sigma 3, and a Gaussian of radius 12 and sigma 6 texels on the pyramid's fourth
level. No pack sets any of them. The RenderDoc capture (FINDINGS-RE section 48.4) shows the levels:
the second is 265 by 172 and the fourth 66 by 43 at 1060 by 689, each read before the bloom's way up
adds into it, and a texel at x of the second level lies in cell `int(cells (x + 0.5) / width)`.
Decided here: a cell is 128 pixels of the frame (8 cells across at 1060, as in the capture), the grid
is built by gathering each cell's texels rather than by Bedrock's atomic scatter, and kept in sixteen
bits a value; the frame is not pre-exposed, so the pre-exposure Bedrock subtracts is nothing.
`GradePass` draws `local_grid.glsl` and `local_blur.glsl` between the bloom's way down and way up,
`local_filter.glsl` after the way up, and `colour_grade.glsl` applies it. Read
from the Bedrock client 1.26.65.1 (FINDINGS-RE section 29.1): the Gaussian is read bilinear at the
pixel's own place and the grid trilinear, so `local_exposure_apply.glsl` unpacks the blur's four
nearest texels before it mixes them, since a filter over the packed bytes mixes the high and the low
byte apart.
`bedrock.grading.LocalExposure` is the same arithmetic in Java, which `AutoExposureClientGameTest`
and `ColourGradingClientGameTest` read the surroundings of the middle pixel through. A dark cave
under a bright shaft keeps a quarter of its stops below the average less. Measured on the capture
rig's lush cave lit through a shaft with every option on, the frame's mean went from (51, 46, 37) to
(62, 56, 46), against (59, 55, 56) in Bedrock's picture of light falling into a lush cave (the
Minecraft Wiki's "Light falling into lush cave"); the walls far from the shaft stay darker than
Bedrock's, whose cave has wider openings.

**A collection naming no operator takes the whole world collection's.** Bedrock tone maps every
frame under Vibrant Visuals, and Mojang names an operator only in its `default_color_grading`; its
thirteen biome collections name none. With no whole world collection, or one naming none, the grade
is untone mapped as before.

`AutoExposureClientGameTest` stands the player in a closed room of smooth stone lit by a light block
of level 5, in `tp:glade` (`generic`), and reads the middle pixel back as the glade's grade of Java's
pixel at the average `AutoExposureClientGameTest.average` takes of Java's frame, under the top
clamp, which is brighter than the same grade at the reference. `ColourGradingClientGameTest`
reads the glade and `tp:soot_fields` (`hable`) at noon, where the frame's average is over the top
clamp. A tone mapper does not blend: a frame between two biomes takes the one with the most weight.

`blend_transition` is acted on as well: a state declaring one is crossed out of rather than left, its
clips staying at a falling weight while the state it moved to comes up. `blend_via_shortest_path`
rides on that crossing: a bone's rotation is the weighted sum of every clip reaching it, so 350 and
10 degrees at equal weight otherwise leave the bone at 180, and a state declaring the flag has each
later angle turned to within half a circle of the first one before it is weighed. The state being
left decides it for both sides of a crossing, the way its `blend_transition` decides how long the
crossing takes, so the answer does not depend on which clip is summed first.

The expression beside a name in an animate list or a controller state is a blend value, not a
condition: Mojang writes `{"walk": "query.modified_move_speed"}` so a slow mob only half walks. A
value at or below zero leaves the clip off. A clip that does not loop, asked for by either list,
plays once and stays finished while it is asked for, and `q.any_animation_finished` and
`q.all_animations_finished` answer for the clips of the controller's current state, a looping clip
counting once it has come round the first time. An effect a clip fires at a locator is born where
the drawn model carries that locator, through its bone's pose.

Clips are applied in the order the script asks for them on that frame: the animate list in its
order, a controller's clips where the controller stands in it. A clip started on its own, by
`/bedrock playanimation` or a script, comes after those, oldest first; Mojang publishes no order for
it. A clip declaring `override_previous_animation` puts each bone it names back to rest before it
adds its own pose, so it replaces what the clips before it did to those bones.

**A clip played on a mob Java draws moves Java's model of it.** `/bedrock playanimation` on a vanilla
villager names the bones of Bedrock's own villager geometry, so `JavaModelPoses` runs the clip on an
animator of its own and `JavaModelParts` finds each bone among the model's parts: the same name
compared without case or underscores first, then the short `ALIASES` table for what Bedrock numbers
and Java names (`leg0` to `leg7`, a cat's `backLegL`, the villagers' `helmet` and `brim`), then
`root` for the model's root. The pose goes on after the model's own `setupAnim` and comes off once
that draw is done, because one model draws every entity of its kind. From 1.21.9 the body is posed
again where it is finally drawn, so `ModelFeatureRendererMixin` lays the clip on there and
`LivingEntityRendererMixin` lays it on for the layers; before that `render` does both in one call.
A bone with no part is reported once per kind of entity. Nothing is stored on the server, so a
player who starts watching later sees whatever the pack plays next, as on an add-on entity.
`JavaModelPoseClientGameTest` reads the posed parts back.
Every model a layer submits goes through the same `ModelFeatureRenderer.prepareModel`, a villager's
clothes model without the hat included, so the clip reaches all of them there.
`JavaModelPoseClientGameTest` also reads what the real frame draws: the test source set's
`ModelDrawMixin` hands each model `prepareModel` is about to draw for an entity `Submitted.watch`
names to `Submitted`, and a dressed villager scaled to nothing has to leave nothing but a point
from any of them, and its held emerald a scale of nothing. With Villager News and every companion
mod installed, a copy of a played world showed every vanilla villager in view drawn that way; the
dressed figure Villager News draws in a villager's place is its own entity wearing the villager's
profession textures.
A bone a clip turns `relative_to` the entity has its part's turn kept in the entity's frame once
every other part, and the body carrying it, has moved: `JavaModelParts.keepEntityFrame` takes the
turn of the parts above it back off, the way `BedrockModelRenderer.poseBone` does for a pack's own
model.

**Bedrock's hierarchy is not Java's.** Bedrock's model of most humanoid mobs hangs the head, the
arms and the legs off `body`, where Java's model draws them beside it, so a pack hiding a vanilla
villager by scaling `body` to nothing left its arms and legs standing in Java. For the mobs
`JavaModelPoses.BODY_CARRIES_EVERYTHING` names, read from Mojang's own geometry, `JavaModelParts.carryWith`
moves every part outside the body by what the clips did to the body, about the body's Java pivot.
Mojang's geometry is not committed, so that list is the one place this knowledge lives.
- **`tools/census/commands.py`** does the same for the command dialect. A `.mcfunction` is the one
  part of a pack Java refuses by halves, one bad line costing the whole file, so knowing which
  commands survive translation matters more here than anywhere else.

  ```bash
  bash tools/census/fetch.sh
  python3 tools/census/commands.py            # prints the table and the gaps
  python3 tools/census/commands.py --strict   # exits non-zero while a gap has no decision
  ```

  The published side is `metadata/command_modules/mojang-commands.json`. Three surfaces come out of
  it. The **names** are every command it lists with the aliases folded in, because a function may
  write either spelling. The **keywords** are the words that pick one form of a command over
  another, `music play` against `music stop`: the file writes each as an enum, and an enum of at
  most sixteen values is grammar while a longer one is an open vocabulary of blocks, items or
  biomes. The **game rules** are the two rule enums, which matter because Bedrock writes a rule name
  in lower case and Java's parser is case sensitive.

  The mod's side is read out of `Functions.java`: the `SHARED_WITH_JAVA` and `RENAMED` declarations,
  which say Java's own parser reads the line, the `REGISTERED_HERE` names, which this mod builds a
  command for, and the `case "..."` labels of `Functions.rewrite`. Everything else is dropped and
  named, and the report ends with the check for that: a published command that is missing and is not
  in `BEDROCK_ONLY`, a keyword in neither that nor `BEDROCK_ONLY_KEYWORDS`, or a game rule outside
  `RULES_BEDROCK_ONLY` would be a gap nobody decided on, and that is what `--strict` fails on.
  The game rule declarations (`RULES_*`, and the keys of `DEFAULTS` for the rules held here) are in
  `server/BedrockRules.java`. `RULES_JAVA_FOLDS` names a Bedrock rule whose limit Java keeps under another Bedrock rule's name.

  **What the keyword number counts.** Every published keyword goes into one of three groups, and
  the first two are what the percentage is of:

  - **passed through**: the whole line reaches Java, because the command is shared or renamed, or
    the rewrite names the front of the line and leaves the rest alone. `TAIL_REACHES_JAVA` declares
    the second kind. Such a keyword is answered by Java's own parser with no literal for it anywhere
    in the translation, which is why it has to be declared rather than measured.
  - **rewritten**: the source spells the literal and decides what to do with it.
  - **dropped**: the command is named in `BEDROCK_ONLY`, so the keyword goes with it, or
    `BEDROCK_ONLY_KEYWORDS` names this one form of a command that otherwise translates. A keyword in
    that declaration never counts as covered, whatever literals the source happens to carry, which
    is what keeps a form the translator reports from reading as one it handles.

  Two things the number still does not say. A keyword matches on the literal alone rather than on
  the literal under that command, so a word two commands share counts for both. And the metadata
  writes a boolean argument as an enum of `true` and `false`, which puts a value in a surface that
  is otherwise grammar; both halves of the count carry it.

  The keyword figure is read against the newest supported version, which is the form committed to
  git. A form `Platform` answers for on 26 and not before, such as the slot body armour sits in,
  counts here and is dropped and reported on the version that has no such thing.

  The command metadata names no selector arguments at all, so those are listed from the source
  instead, as rewritten or passed through. `hasitem`, `haspermission` and `has_property` count as
  rewritten: each is answered by a tag `server.SelectorTags` puts on the entities that answer it.
- **`tools/census/particles.py`** measures the effects a pack describes itself.

  ```bash
  bash tools/census/fetch.sh
  python3 tools/census/particles.py            # prints the table and the gaps
  python3 tools/census/particles.py --strict   # exits non-zero while anything is missing
  ```

  The published side is the particle schemas under `metadata/json_schemas/client/particles/`, the
  particle documentation and the vanilla resource pack's own effects. Four surfaces: the
  **components** the effect schema lists together with every one the vanilla effects declare, the
  **fields** those component schemas carry read as one flat vocabulary, the four **curve types** the
  documentation names, and the **Molang variables** the documentation says the particle system
  answers by itself.

  The mod's side is the string literals under `bedrock/particle/` and `client/render/`, plus the
  prefix `AddonEmitters.randomise` builds the four random variables from. A component this mod does
  not read is reported through `GapReport.unsupported` as the effect is read, so the two halves
  agree: what the census calls missing is what a pack is told about in game.
- **`tools/census/data.py`** is the same measurement for the three vocabularies a behaviour pack
  writes as files of their own: loot tables, recipes and trade tables. It reads the mod's side out
  of the Java source through `javasource.py`, as every census does.

  ```bash
  python3 tools/census/data.py            # prints the table and the gaps
  python3 tools/census/data.py --strict   # exits non-zero while anything is missing
  ```

  The published side is the vanilla behaviour pack itself: every `function` and `condition` name its
  loot tables use, every `minecraft:recipe_*` key its recipes carry and every field inside each of
  them, and every level and field its `trading/*.json` write, widened by the recipe documentation
  module and the `Trade*` JSON schemas under `metadata/`. Several of Mojang's own files carry `//`
  comments and a trailing comma, which `json` refuses, so the reader strips both; a census that
  skipped those files would report a smaller vocabulary than the one Mojang ships.

  The mod's side is the `case "..."` labels in `LootTableDefinition.function`,
  `LootTableDefinition.condition` and `TradeTable.applyFunction`, and the `CONVERTED` and `HANDLES`
  declarations in `RecipeDefinition` and `TradeTable`. A field name is qualified by the level that
  carries it, so `shaped.key.tag` and `trade.max_uses` say which of the two `tag` fields and which
  `max_uses` is meant. The run ends by naming any declared field whose own literal appears nowhere
  else in the source, which is a claim with no reader behind it.
- **`tools/census/packfiles.py`** measures the file kinds themselves. Every other census here is
  about the vocabulary inside a file kind the mod already reads, and none of them can see a whole
  directory an add-on ships that nothing opens, because a directory nobody reads asks no questions.

  ```bash
  python3 tools/census/packfiles.py            # the table, then what is reported and what is silent
  python3 tools/census/packfiles.py --strict   # exits non-zero while a pack kind goes unnamed
  ```

  The published side is Mojang's own pack pair, widened by the material in the same checkout naming a
  kind that pair happens not to ship. The mod's side is the `READ` set and the `UNREAD` map in
  `pack/PackFiles.java`. `UNREAD` gives each kind no reader opens the reason Java has no place for
  it, and `PackFiles.report` names the kind and that reason against the pack that shipped it, so a
  kind cannot be declared unread without a reason. `textures/texture_list.json` is read by
  `pack/TextureList.java`, which names every listed path the pack ships no `.png` or `.tga` for; the
  test pack's list names `tp`'s `wand` and a `vanished_wand` it lacks, and
  `AddonGameTests.aTextureListNamesWhatItListsAndThePackLacks` asserts only the second is named.

  **The silent column is the one that has to stay at zero.** A kind in `UNREAD` is reported to the
  author; a kind in neither is a directory the mod passes over without a word. The
  run also names any path declared as read whose own literal appears in no other source file, which
  is a coverage claim with no reader behind it.
- **`tools/census/manifest.py`** measures the one file every pack has and no other census looks
  inside. `packfiles.py` counts `manifest.json` as a kind that is opened and says nothing about what
  is in it.

  ```bash
  python3 tools/census/manifest.py            # the table, then what is reported and what is silent
  python3 tools/census/manifest.py --strict   # exits non-zero while a manifest field goes unnamed
  ```

  The published side is Mojang's own schema set for the manifest, `Manifest.json` and the documents
  it points at with `$ref`, under `metadata/json_schemas/client_server/packaging/`. A field is named
  by the level carrying it, so `header.name` and `subpack.name` are two names rather than one. Both
  dependency shapes are one level and the four setting shapes are another, because a pack writes
  each pair in one array and the reader tells them apart by the fields themselves.

  The mod's side is `pack/PackManifest.java`. What it **reads** is found by the object each call is
  given, `Json.text(header, "name", ...)` and `header.get("name")` being the two shapes every read
  there is written in, so the census cannot credit `header.description` for a module's. What it
  **reports** is the `<LEVEL>_DROPPED` declarations, which is what `PackManifest.report` names
  against the pack that stated one, and `SUBPACK_LEGACY` is the older spelling read on purpose.

  **The silent column has to stay at zero here as well**, for the same reason it does in
  `packfiles.py`. Two more checks end the run. A field named here that the schemas do not carry is
  stale, unless a `LEGACY` declaration claims it. And a record component nothing outside the reader
  ever asks for is a field parsed and then ignored, which is as silent as one never parsed; string
  literals are blanked before that search so a field name spelt in the reader cannot stand in for
  its value being used.

  A slider's `min`, `max` and `step` and a dropdown's `options` are read by `PackManifest.Setting.tryFrom`,
  which brings the shipped default inside them; `PackOrder.sort` names a non-`optional` script API
  dependency `ScriptHost.provides` lacks. The test pack's `tp:ember_overdriven` and `tp:ember_drift`
  settings ship defaults outside their controls so `aPacksOwnSettingsReadBackAtTheirDeclaredValues`
  can read the correction back.

  The count behind each dropped field has two halves. **Vanilla** is Mojang's own pack pair, which
  writes a thin manifest and says little. **Installed** is every manifest in the add-ons under
  `versions/*/run/addons/`, one copy of each, which is where a real pack's habits show: a worktree
  no game has run in has none of those directories, counts nothing and still passes, and `--addons`
  points the count at a checkout that has them.
- **`tools/census/declaration.py`** lists every read of an entity component that ignores which
  component groups are on, and fails on one that has no reason. Every other census is satisfied by a
  component's name being read somewhere, so a component read off the top level of a definition while
  Mojang writes it inside a group counts as answered and answers nothing.

  ```bash
  python3 tools/census/declaration.py            # every narrow read, then what has no reason
  python3 tools/census/declaration.py --strict   # non-zero while one has no reason, or a reason no read
  ```

  Bedrock puts a component in a group whenever it is something the entity becomes rather than
  something it is: `minecraft:is_saddled` arrives with the saddle and `minecraft:ageable` with being
  young. Of the thirty-five vanilla entities that age, one writes `minecraft:ageable` at the top
  level, so a reader asking the definition answers for almost no published pack.

  A narrow read is a call of `EntityComponents.topLevel`, a `new EntityComponents(...)` (an entity
  with no group on), or `.components()`, `.componentGroups()` or `.families()` on an entity
  definition in a file naming `ServerEntityDefinition` or `AddonEntity`. Each is keyed by its file
  and the member it sits in, which the census finds by the member's modifier, against `ALLOWED` at
  the top of the script, where every entry states why that read has to ignore the groups. A read
  elsewhere of the same component counts for nothing. `registry/`, `convert/` and the definition
  records under `bedrock/` are left out, since they run before any entity exists. An entry whose
  read is gone fails `--strict` too, so the list cannot outlive the code.
- **`tools/census/ids.py`** counts the nouns rather than the vocabulary: which of the item and block
  ids Bedrock's own material writes resolve to a Java one. A pack names vanilla things by Bedrock's
  ids, a few hundred of which are not Java's, and one that resolves to nothing costs a whole loot
  table, recipe or function.

  ```bash
  bash tools/census/fetch.sh
  python3 tools/census/ids.py            # the table, then every unanswered id and where it is written
  python3 tools/census/ids.py --own      # and the ids declared Bedrock's own
  python3 tools/census/ids.py --strict   # exits non-zero while an id is unanswered
  ```

  The published side is the vanilla data modules under `metadata/vanilladata_modules` in
  `bedrock-samples`, every id its behaviour pack writes in a loot table, recipe, trade table, entity,
  spawn rule, biome, block, item, feature or feature rule (by the keys that name an item or a block,
  less anything the same material uses as an item tag), and the `@minecraft/vanilla-data` 1.20.0
  tables `fetch.sh` puts in `scratchpad/mcapi`, which still carry the family ids (`wool`, `log`,
  `stone_block_slab`) packs of that time write. The mod's side is the mapping itself rather than a
  reading of its source: `./gradlew :<version>:idCensus` runs every id through `BedrockItemNames`
  and `BedrockBlockNames` on the unit tests' classpath, because which Java spelling answers depends
  on the registry of the version that runs it.

  An id is answered, Bedrock's own, or unanswered. **Bedrock's own** is what
  `BedrockBlockNames.bedrockOnly` and `BedrockItemNames.bedrockOnly` declare Java has nothing for:
  the education edition's chemistry and hardened glass, the building permission blocks, Bedrock's
  technical blocks, the experiments Java has not shipped, an item frame (an entity in Java), and
  an item Java keeps none of. **The unanswered column has to stay at zero.**

  Measured on 26.2 against bedrock-samples, over 1979 item ids and 1711 block ids written there:
  1632 items and 1166 blocks resolved as written, and with the mapping 1869 items and 1408 blocks
  resolve, the 109 and 302 left being Bedrock's own and none unanswered. Every one of them was checked
  against the 26.2 and 26.3 registries and language files: only `frosted_ice` has a Java name, as a
  block, and Java keeps no item for it. The 26.3 additions are already answered under `>=26.3`.
  Bedrock 1.26.70 adds the calcite, packed ice and snow brick families, brittle ice, icicles, ice
  crystals, chiseled soulshale, the ice ball, the frostbite spawn egg and the flurry disc, which 26.4
  ships under the same names, so they are Bedrock's own only below `>=26.4`.

**A trade table path naming one of Mojang's own tables, which no pack ships, borrows Java's offers.**
`TradeTable.read` maps `trading/economy_trades/wandering_trader_trades.json` to the wandering trader
and every profession table, under `trading/economy_trades/` and the older `trading/`, to Java's
villager of that profession (`TradeTable.PROFESSIONS`: `stone_mason` is Java's `mason`,
`leather_worker` its `leatherworker`, `tool_smith` and `weapon_smith` its `toolsmith` and
`weaponsmith`). `TradeTable.Borrowed.offers` makes a Java mob at one level and copies what it offers,
so no Mojang data is committed. Such a table has Java's five levels as its tiers, at 0, 10, 70, 150
and 250 experience, which is what Bedrock's economy tables state. The older tables count their tiers 0 to 4 or state
nothing, and Mojang documents no experience for them, so they take the same five. `Trader.lendTiers` adds a level's
offers as the trader reaches it and keeps those already on the counter. An add-on entity's trading
state is `entity/Trader`, which the entity holds and hands Java's `Merchant` calls to. A trader's
offers with their uses, trade experience and cure gossip (`Trader.saved`), beside the entity's spent
`single_use` keys, timer deadline and drying count (`Sensors.writeTo`) and inventory, are filed in `AddonState.trading` under its uuid by
`AddonEntity.saveTrading` and read back by `restoreTrading` from `restoreGroups`. An entity that
does not trade files the same entry while it has spent keys, a timer or drying count or slots, which is the only place they
are saved (`PackerGameTests.anInventoryAndSpentTriggersSurviveBeingReadBackWithoutATradeTable`). `minecraft:spawn_entity` `should_leash` leashes the spawned mob to the producer.
A trade item's `filters` are asked of the trader, as subject `self`, when `TradeItem.offeredBy` builds
the offer, which is when Bedrock's fisherman picks the boat of its biome and its cartographer drops a
map the dimension has no use for. A choice entry states its own filters or takes its side's. A failed
payment leaves its alternative off the counter and a failed result leaves the whole trade off; the
filters are not asked again later. `ember_trades.json` carries one of each, and
`BehaviourGameTests.aTradeItemsFiltersDecideWhetherItIsOnOffer` reads both back by tag.
`tp:hawker` in the test pack names the wandering trader's path, and its `tp:hawker_mason` group the
mason's; `BehaviourGameTests` covers them.

## Projectile and hit box details

- Whether an entity is a projectile is decided as it is made, from its top level then, because Java's
  mob physics and goals step aside for it from the start. Every field is read from the live
  `minecraft:projectile` as it is needed, so a group restating the component, as Mojang's arrow
  does, changes the shot. `Families.of` answers an add-on entity's live `minecraft:type_family`, which
  a `filter` on `impact_damage` and every `is_family` test read.

- `spawn_aoe_cloud` (`entity/CloudOnHit`) spawns Java's `AreaEffectCloud`. Mojang's schema gives `duration` in seconds and `reapplication_delay` in ticks, a `potion` of -1 meaning the projectile's own `potion_effect`, and defaults of 0 for radius and `reapplication_delay`. Its `radius_on_use` default is documented as -1 meaning "unchanged", which contradicts vanilla's -0.5 as a shrink, so the value is the radius change per application and an absent one is 0. The cloud starts at once (wait time 0) and shrinks to nothing over its duration as Java's lingering cloud does. `AreaEffectCloudAccessor` sets the reapplication delay and, for `affect_owner` false, parks the owner in the cloud's `victims` map with a tick that never comes.
- `potion_effect` with `splash_range` (default 4) splashes the potion at the impact with Java's splash share: 1 less distance over range, whole for the entity hit directly.
- `custom_hit_test` boxes are centred on `pivot` (default `[0, 1, 0]`, X and Z from the entity's middle) with `width` and `height` defaulting to 1; Mojang publishes no schema for it, the defaults and the centre are read from the vanilla entities (a 1.75 tall box with pivot y 1). Java has one uniform `getPickRadius`, so the radius is the furthest any box reaches past the collision box in any direction.
- `minecraft:behavior.drink_milk` waits `cooldown_seconds` (default 5) after each drink.
- `rail_sensor` `tick_command_block_on_activate` and `_on_deactivate` stay reported. In Bedrock they only mean something on `minecraft:command_block_minecart`, whose command lives in the entity's own data and cannot be written by a pack; Java's `MinecartCommandBlock` runs its command on a powered rail by itself.

## Air and water goals

`tp:drifter` carries one group per field of these goals and `DriftGoalGameTests` reads each back.
Mojang publishes the fields and not the rules behind them, so these are decided here:

- `minecraft:behavior.swim_wander` `look_ahead` (default 5) is how far the way to a spot must be
  clear before the wander sets off: `StrollGoal.openAhead` casts a ray across the ground plane at
  the middle of the entity's height towards the spot, and a spot whose ray meets a block within
  `look_ahead` is passed over for another, ten a chance. Mojang says only "distance to look ahead
  for obstacle avoidance"; checking the heading rather than the path is decided here, since the
  wander's path goes round obstacles by itself. `GoalGameTests.aSwimWanderSetsOffOnlyWhereItsLookAheadIsOpen`
  holds three brutes in a channel three blocks wide. The game test floor under a pool is air, so a
  pool a test builds needs a stone floor, or the entity sinks out of it.
- `minecraft:behavior.float_wander` is `FloatWanderGoal`. It picks a spot the way Java's ghast
  does, anywhere in the box `xz_dist` and `y_dist` give, and tries 64. `navigate_around_surface`
  prefers a spot with a block that is neither air nor liquid within `surface_xz_dist` along X or Z
  or `surface_y_dist` along Y, the six rays Java's happy ghast checks, and takes the first other
  spot when none turns up. `additional_collision_buffer` asks for one block of room round the box,
  as Java's careful ghast control does. Without `allow_navigating_through_liquids` the straight line
  to the spot may cross no liquid. `must_reach` asks the navigator for a path, at most eight a pick.
- `minecraft:behavior.float_tempt` steers the move control at a random point between the entity and
  the player's eyes, which is Java's `TemptGoal.ForNonPathfinders` for the happy ghast.
- `minecraft:behavior.random_fly` under `can_land_on_trees` lands where Java's parrot does, on a
  log or leaves three blocks across and six up or down. `avoid_damage_blocks` passes over a spot
  Java's walk evaluator calls fire, damaging, either of those beside it, or lava.
- `minecraft:behavior.random_breach` leaps on a one in `interval` chance towards a water surface up
  to `xz_dist` across, fast enough across to come down there after about fifteen ticks of air.
- `minecraft:behavior.swim_with_entity` (`SwimWithEntityGoal`) closes in at `speed_multiplier` past
  `catch_up_threshold`, at its own pace past `stop_distance`, holds still inside it, and within
  `match_direction_threshold` swims the way the other faces at `catch_up_multiplier`. With no
  `entity_types` it follows players, as Java's dolphin does.
- `minecraft:behavior.jump_to_block` counts a walk's length in path nodes and asks for at most
  sixteen walks an attempt. `cooldown_range` counts from every attempt. A jump flies in
  `Pose.LONG_JUMPING`, whose box `AddonEntity.getDefaultDimensions` scales by `scale_factor`.
- `minecraft:movement.glide` is `GlideMoveControl`, Java's phantom control with the pack's
  `start_speed` and `speed_when_turning` (Java's own are Bedrock phantom's 0.1 and 0.2).
- `minecraft:behavior.circle_around_anchor` anchors over its target at `height_above_target_range`
  each time the target changes, as Java's phantom does over the player it attacks.
- `minecraft:behavior.slime_random_direction` turns after `min_change_direction_time` and a whole
  number of seconds up to `add_random_time_range`, by up to `turn_range` degrees in all.

Two things met writing the tests: `GameTestHelper.relativePos` turns an unturned test's position half
a circle on 26.2, so the tests subtract `absolutePos(BlockPos.ZERO)`; and a navigator's
`getTargetPos` moves whenever a path is asked for, so a goal that tests paths is read through
`getPath().getTarget()`.

## Avoiding mobs

`minecraft:behavior.avoid_mob_type` is `entity/AvoidMobsGoal`, read back by `RoverGameTests`.
Mojang's `max_flee` is how far the entity must be before it stops fleeing, so the run holds until
then: an entity that arrives and finds no spot further off stays put, still fleeing, and looks again
on the next check. The goal ticks every tick, so `sound_interval` is counted exactly; ticked every
second tick, an 11 tick interval came out at 12. The flight tests lay stone over the structure first,
because no spot a flight picks lies on the barrier floor, and a flight over it heads off the
structure on paths that end at once, so it stopped and started again at random.

## Pack dimensions

Measured on Bedrock Dedicated Server 1.26.52 with `execute in` and `testforblock` inside a ticking
area. Mojang's schemas and Microsoft Learn's void generation page name only `void` as a
`generator_type`; the server builds a pack's own dimension empty whatever the field names
(`overworld`, `flat`, `nether`, `the_end` and a made-up name all gave air from -64 to 62), and logs
nothing. So `DimensionDefinition` ignores the field and every dimension becomes Java's flat
generator with one layer of air. The same server makes no dimension of a file without
`minecraft:generation` (in both formats), nor of one written in a format before 1.26.50 without
`minecraft:dimension_bounds` (a `minecraft:dimension_height` alone does not count there), and logs
nothing either. Those files are left out and listed with the answers through
`GapReport.unloaded`. The probe scripts are in `scratchpad/edu-camera/run_dims.py`; the server
binary is not committed.

## Molang evaluation

Read from the Bedrock client, which parses an expression into a tree, folds its constant parts as it
loads and runs the rest:

- **Every number is a 32-bit float.** `MolangValue` rounds every number it holds to float, so each
  operator, function and query answer is rounded at each step, `0.1 + 0.2 == 0.3` is true and a
  counter stops growing past 2^24. The arithmetic itself runs in doubles and is then rounded, which
  for `+`, `-`, `*`, `/` and `sqrt` gives the float answer exactly.
- **Constant parts are folded as the expression loads** (`MolangExpression.Constant`). A divisor
  known then becomes a multiplication by its inverse, or by zero where it is under 1.1920929e-7, so
  `x / 0` is 0. A divisor worked out as the expression runs divides as floats do: `1 / v.zero` is an
  infinity and `0 / v.zero` is NaN, and both flow on. NaN is true in a condition.
- **A variable that holds no value ends the evaluation.** Reading a `v.` or `t.` variable that was
  never set stops the whole expression, which answers 0; what ran before the read keeps its
  assignments and nothing after it runs. `MolangParser.reportMissingVariablesTo` hears the name, which
  `McAddon` lists among the answers as Bedrock logs a content error. Inside the left side of `??` the
  miss takes the right side instead. A read through `->` of a variable the other entity does not hold
  or does not publish answers 0 and the evaluation goes on. A member missing from a variable that is
  set still reads as zero, which the Bedrock client was not read for. A pack (the test pack included)
  sets a counter in `scripts.initialize` or reads it through `??`.
- **`loop(count, {body})`** evaluates its count once and runs while what is left of it is above
  zero, so 2.5 runs three passes and a count of 0, below 0 or NaN none. The body has to be a brace
  block, or the expression does not load. Nothing in the Bedrock client's loop caps the passes;
  Mojang's documentation names 1024 and where that is enforced was not found, so `LOOP_LIMIT` is a
  guard of 65536 passes rather than Bedrock's number.
- **The math functions** (`MolangMath`) follow the client: `round` rounds half away from zero, `sign`
  answers 1 for 0, -0 and NaN, `acos` and `asin` take an input within 1.0005 of one as one, `clamp`
  answers `hi` when x is above it and else `max(x, lo)`, `random_integer` sorts its bounds and
  `die_roll` and `die_roll_integer` floor theirs (the second sums whole draws). `lerp`, `lerprotate`,
  `inverse_lerp` (no guard for equal ends), `hermite_blend` and every easing leave their progress
  unclamped; the circ easings guard the square root of a negative. Where the expo and elastic easings
  meet their ends was not read, so they keep Penner's ends.
- **`==` and `!=`** compare two numbers as floats, two strings exactly and with case, and two entity
  references by entity. A number against a string, and a struct or an array against anything, is
  unequal.

## Molang structs

A `MolangValue` is a number, a string or a struct of lowercase members, and it is never changed in
place, so `v.a = v.b` copies the whole struct by sharing it. `v.x.t.x = 1` rebuilds `v.x` with the
member set, making a struct of any step that held a number, which is how a pack declares one
(`v.pose = 0; v.pose.t = 0; v.pose.t.x = 0;`). A missing member of a variable that is set reads as
zero and a struct read as a number is zero, as Mojang's Molang documentation says of errors. A query is asked by its own name and
answers a struct whole; the parser reads the member a pack names after the name or after the call
off it, so `v.c = q.spellcolor; return v.c.r;` works.

`query.bone_orientation_trs(bone)` answers `BoneOrientation.ofDrawn` of the bone's matrix in the
queryable geometry, posed by `BedrockModelRenderer.anchorOf` the way the frame draws it, read back
into the pack's own frame: `.t` is the posed pivot in pixels from the feet, `.r` the whole turn in
degrees as `rotationZYX` decomposes it, `.s` the scales multiplied down the chain. Mojang publishes
the member names and nothing on how the matrix is composed, so `.t` is the pivot rather than the
translation column of a pivot-about matrix; Villager News reads it as a place in the model, dividing
by sixteen and turning it by the body's yaw. A bone the geometry lacks, and every bone on a server,
answers the identity, as documented. `bone_orientation_matrix` stays reported: no member names for
the matrix are published. Searched for them: `metadata/doc_modules/molang.json`,
`metadata/molang_modules/mojang-molang-queries.json` (return type `matrix`, the type `bone_aabb` and
`bone_origin` also carry) and `documentation/Molang.html` in bedrock-samples; the query's page, its
form in `MicrosoftDocs/minecraft-creator` and `Mojang/bedrock-schemas`, the 1.20.60 changelog and
the Molang syntax guide on learn.microsoft.com; the Bedrock wiki's Molang pages; and a GitHub code
search for the name, whose only other implementation leaves it out too. Each gives the description
and nothing on the members.

A second search found no layout either, and some evidence that there is none to read. The
LeviLamina headers (LiteLDev/LeviLamina, `src/mc/util/`), which are generated from Bedrock
Dedicated Server's symbols, hold the answer as a `MolangMatrix`, a bare `float[4][4]` that is its
own alternative of `MolangScriptArg`'s variant. Every struct the engine builds is a
`MolangMemberArray` made from one of thirteen `MolangStruct_*` shapes, `TRS` and `XYZ` among them,
and no shape is a matrix. `ExpressionOp` has no operator that indexes one. Whether `.` on a
`MolangMatrix` reads anything is not settled, since the client code that would show it is not
published. Bedrock Dedicated Server 1.26.66.1 carries only the description and the error
`query.bone_orientation_matrix not valid to call on the server`. Also searched, with nothing on the
members: a GitHub code search for the name in JSON and JavaScript (no pack or template calls it,
and Mojang's resource pack does not use it), Blockbench, molangjs, Wintersky, the Bedrock wiki
repository and GeyserOptionalPack (none name the query), the old bedrock.dev documentation back to
1.17.0.2 (where it was experimental), and the Molang implementations in acacia-rs,
bedrock-crustaceans/molang, MiEx, perlin, eyelib and ingot, which leave it out or return nothing.
elifian/chaoslib answers `m00` to `m33`, `row0` to `row3` and `column0` to `column3`, names it
chose itself. The copies are in `scratchpad/bone-orientation-matrix/`.
`AnimationClientGameTest.orientation` reads `tp:gaze`'s `v.head_pose` and
`BoneOrientationTest` the frame arithmetic.

**`queryable_geometry`** names the `geometry` key every bone query answers from
(`ClientEntityDefinition.queryableGeometry`), whatever the render controllers draw. Mojang publishes
the field in no schema and no document beyond the phrase "the queryable geometry of the mob", so a
definition naming none, or naming a key it lacks, answers from `default`, else from the first entry.
`tp:gaze` names `geometry.tp.gaze_tall`, a geometry it never draws whose head pivots four pixels
higher, so `AnimationClientGameTest.orientation` reads a pivot the drawn model has not got.

## Molang entity references

A `MolangValue` may also hold an entity (`MolangValue.Reference`) or an array of them, which a
variable, a temporary, a struct member or a context holds like any other value. `left->right`
evaluates `right` against `left`'s `scope()`, and answers zero without evaluating it when `left`
refers to no entity or to one that is gone; an assignment on the right writes into that scope, which
is what Mojang's `v.pigpig->v.test.a.b.c = 1.23` examples need. A reference to an entity that is gone
is false and `??` falls through on it. `for_each(t.x, array, {...})` binds each entity that is still
there in turn. `break` and `continue` end the pass of the innermost `loop` or `for_each`; outside
one they leave the expression malformed, which answers zero, as Bedrock's content error does. A
loop answers zero itself. `q.combine_entities` keeps each entity once, ordered by identity as the
Bedrock client sorts them (`Reference.identity`, Java's entity id, which like Bedrock's runtime id
grows with each entity a level adds), so a pack cannot rely on the order. `q.count` counts an array as
its elements and anything else as one.

`bedrock.entity.EntityReference` is the reference to a Java entity, and the side reading it decides
the scope. A client reads `Animators.rootOf`'s animator through `published()`, so only the variables
its client definition names `public` are seen, as Mojang's syntax guide says. A server reads the
entity's `ServerAnimator`, or `AddonEntity.scope()`'s scope of queries alone when it runs no script.
A behaviour pack has no `public` setting, so every variable of a server script is readable. Anything
with no script of its own on that side gets `EntityReference.questions`, a scope that answers its
queries and holds no variables. An attachable's `c.owning_entity` is a reference to the entity
wearing it, so a wearer Java draws with a model of its own answers its queries through it as well.

Which queries answer an entity: Mojang's query list (`mojang-molang-queries.json`) types one query
as an array of entities, `combine_entities`, and none as a single entity. `query.get_nearby_entities`
and `get_nearby_entities_except_self`, which Mojang's Molang documentation still writes in its `->`
and `for_each` examples, are not in the Bedrock client (read from it: none of its 390 query names), so
neither is answered. Bedrock fails to load an expression naming a query it does not know. Bedbug
answers 0 for any query it lacks, because it cannot tell a query Bedrock lacks from one Bedbug has not
implemented yet. `q.get_ride`, `q.target` and `context.player` appear in no Mojang material and are
not answered. `context.other` is the item repairing another in an item's `repair_amount`, which
`item.Repairable` answers.
`BehaviourGameTests.anEntityReadsThePropertiesOfTheEntitiesNearItThroughAnArrow` puts two wisps and
`tp:herald` itself into the herald's variables, since nothing in Bedrock hands a behaviour pack an
entity, and the herald adds up `tp:settled` over the wisps through `->` inside `for_each` and counts
them through `combine_entities`; `MolangTest` runs Mojang's struct examples against stub entities.

## Facts a filter and a query share

A filter test and the Molang query of the same name ask one fact, so neither reader works it out
itself. `bedrock.entity.EntityFacts` holds an entity and its properties (the server's on a server,
the copy it sent on a client) and answers `is_moving`, `is_sitting`, `is_sleeping`, `is_baby`,
`has_target` and every property read as a flag. A biome tag is `BiomeMatch.Tag.carriedBy`, which the
worldgen scatter's `has_biome_tag` asks too, and the moon is `Platform.moonPhase`, Java's
`MOON_PHASE` environment attribute from 26. The shared names that are one Java call on both sides
(`is_riding`, `is_sneaking`, `is_sprinting`, `is_leashed`) call it directly, and `has_property`
asks the property map. `EntityFactGameTests` reads each both ways. Mojang publishes one line per
name, so these are decided here:

- `is_moving`, `is_sitting` and `is_sleeping` read status flags the server sets and sends in the
  Bedrock client (MOVING, SITTING and SLEEPING), so each query answers what the server last said.
  The rule that sets the moving flag was not found in the client, so this one is decided here:
  `is_moving` is a step of more than a thousandth of a block, in any direction, between the last
  two times the level had the entity remember where it stood (`Travelled.mcaddon$lastStep`). Inside
  a tick that is the tick before, and a teleported entity moves as a walking one does.
- The filters `speed`, `horizontal_speed` and `vertical_speed` are that same last step, times twenty
  ticks a second: its length, its length across the ground, and its height with its sign. Mojang
  says only "in meters per second".
- `is_sitting` is the sitting pose, a tamed animal's sitting flag, or a fox's or a panda's.
  `is_sleeping` is lying in a bed or the sleeping pose a nap or a pet's rest puts the entity in.
- `q.is_laying` ("laying on a block", behind Bedrock's gametest experiment) is lying on the block
  Java keeps as the sleeper's position (`LivingEntity.isSleeping`), which a client is sent too.
  `q.is_laying_down` is the sleeping pose alone.
- `has_target` is the mob's target on a server. Java sends a client none, so `AddonEntity` publishes
  `has_target` as it changes and as its groups settle, and a client reads that.
- The world tags `overworld`, `nether` and `the_end` ask Java's `is_overworld`, `is_nether` and
  `is_end` biome tags; a name Java spells a biome tag with asks that tag; the rest are read as a
  biome filter reads them.

## Spawn rule conditions

`SpawnRuleDefinition.Condition` answers every condition Java's natural spawner asks at a spot, in
`AddonEntity.checkSpawnRules`. `SpawnRuleGameTests` asks `tp:idler`'s rule, whose four conditions
stand on four kinds of command block and whose biome filter matches no biome. Mojang publishes the
fields with one line each and the Bedrock wiki adds nothing, so these are decided here:

- `minecraft:permute_type` is drawn once for each entity the spawner places, so a herd can mix.
  An entry with no `entity_type` keeps the entity. A drawn type is created, finalised as a natural
  spawn and added at the spot, and the entity the spawner tried is refused. `name<event>` raises
  that event in place of `minecraft:spawn_event`. `min_guaranteed` is reported: no vanilla rule
  states it, and Java's spawner keeps no herd to count against.
- `minecraft:mob_event_filter` holds while `MobEvents.isOn` its event. An event `/mobevent` does not
  know is on while `events_enabled` is.
- `minecraft:player_in_village_filter` follows the Minecraft Wiki's patrol page, which says
  Bedrock's patrols spawn more than 48 blocks off while the player is in a village. The spot is
  refused within `distance` of any player for whom `ServerLevel.isCloseToVillage` holds at one
  section plus `village_border_tolerance` (default 10) in sections, rounded up. Java's village is
  the sections around claimed beds, bells and job sites.
- `minecraft:is_experimental` stays reported. It has no published fields, and Java has no Bedrock
  experiment toggle to ask.

## Pack biomes in the overworld and the nether

Bedrock places a pack's biome only through `minecraft:replace_biomes`, so that is what is read, and
a biome without it is not generated or reported. Sources: the Bedrock wiki's biome page calls it
"the only way to make a custom biome generate" and says `minecraft:overworld_generation_rules` and
`minecraft:multinoise_generation_rules` do "nothing for custom biomes" (its page before September
2026 already said custom biomes cannot generate through the multinoise rules, since 1.16.210, and
that the End "does not allow for either adding new biomes or removing the default one"). Mojang's
1.26.0 schema and `doc_modules/biomes.json` let a replacement name only `minecraft:overworld` or
`minecraft:nether`, so a pack biome never generates in the end; Bedrock's end is one biome with
nothing to replace. A nether biome's tags and multinoise rules therefore place nothing, and neither
the nether's parameter list nor the end's highlands take a pack biome. `BiomeReplacement` reads an entry;
`BiomeReplacements` keeps every entry by its Java target and resolves them per biome source;
`MultiNoiseBiomeSourceMixin` swaps the biome `getNoiseBiome` chose (from 26.3, the biome the
source's resolvers chose) and adds the replacements to
`collectPossibleBiomes`, which Java's feature placement and structure checks read. Every multi-noise
source is changed, so a datapack's explicit overworld list (Terralith's) is replaced into too.

Decided where Mojang publishes nothing:

- **The noise is cellular.** The world is cut into square cells of `256 / noise_frequency_scale`
  blocks, each with one jittered point and one roll from 0 to 1 hashed from the world seed (Fabric's
  `MultiNoiseSamplerHooks.fabric_getSeed`), the biome's id and the entry's index. A column takes the
  roll of its nearest point and is replaced when the roll is under `amount`, so `amount` is the share
  of the target's area replaced. 256 blocks at a scale of 1 is about the width of one of Java's
  biomes. The index is in the seed because Mojang says inserting an entry ahead of others changes
  the world.
- **The lower roll wins** where two replacements of one target both take a column, as the Bedrock
  wiki says.
- **A replacement is two dimensional.** It takes every height of the column where the target was
  chosen, so a cave biome under a replaced plains stays a cave biome.
- **Targets are Bedrock's names** (`NameMap.BIOMES`), with a namespace stripped. An overworld entry
  ignores Bedrock's five nether biomes and a nether entry takes only those. A name Java does not
  generate, such as a `_hills` variant, replaces nothing, as Bedrock no longer generates those either.
- **The pack biome is found through its target's registry** (`HolderReferenceAccessor` reads the
  owner of the target's holder). An add-on outside the active set offers no data pack, so its biome is
  not in that registry and it replaces nothing; a world's add-on list switches it with the rest.

`BiomeReplacementTest` holds the share and the patch size, `PackBiomeClientGameTest.glade` the
generated surface, and `InactiveAddonClientGameTest` the possible biomes with the add-on on and off.

**A pack biome's surface builder is a surface rule laid ahead of the dimension's own.**
`SurfaceBuilder` reads `minecraft:surface_builder` and the older `minecraft:surface_parameters` and
`minecraft:*_surface` components, and `NoiseGeneratorSettingsMixin` wraps `surfaceRule()` (from 26.3
`materialRule()`) in `PackSurfaces.around`, a sequence of one rule per pack biome and then the
dimension's. Each rule asks for its biome by holder, so `PackSurfaces` builds them against the biome
registry of the server `SERVER_STARTING` names, once per original rule. Mojang publishes the fields
with a line each and the Bedrock wiki adds little, so these are decided here:

- **Bedrock's overworld builder is Java's pre-1.18 layering**, whose constant 7 is Bedrock's default
  `sea_floor_depth`: `top_material` on a floor that is dry or at most one block under sea level,
  `mid_material` on a floor under water down to `sea_floor_depth` below sea level and under any floor
  above that line as deep as Java's surface depth, and `sea_floor_material` on a floor deeper. The
  layers are laid only above Java's preliminary surface, as Java's own are.
- **`foundation_material` replaces the dimension's default block** at every height, deepslate and ore
  veins included, and only when it names another block, so a foundation of stone leaves Java's
  deepslate where it is. Every layer stays above the five bedrock layers at the floor and below the
  five under the top, because the wiki says Bedrock places its bedrock whatever the builder says.
- **`capped`** lays `floor_materials` from the floor down and `ceiling_materials` from the ceiling up,
  one block each, at any height. `beach_material` takes the floor from two blocks under sea level to
  one over it, the band Java's nether lays gravel and soul sand in round its lava sea.
- **`swamp`** lays water on a floor from `max_puddle_depth_below_sea_level` below sea level to the sea
  where Java's swamp noise is above nothing. Mojang's swamp states 1 and its mangrove swamp 3, the two
  heights Java's swamp and mangrove swamp rules use.
- **`mesa`** is Java's badlands rule with `top_material`, `hard_clay_material` (Java's terracotta
  bands) and `clay_material` (Java's white terracotta) in their places, and `has_forest` adds Java's
  wooded badlands top. The coloured strata are Java's `bandlands`.
- **`the_end`** paints nothing: the replaced columns keep the dimension's default block near the
  surface.
- **Reported:** `frozen_ocean`'s icebergs and `mesa`'s `bryce_pillars` (Java draws both in
  `SurfaceSystem` for its own biome keys alone), `noise_gradient`, and a `sea_material` other than
  water or lava, since a surface rule changes no fluid.

`PackBiomeClientGameTest` reads the glade's podzol over coarse dirt and the cinder wastes' soul soil
floors, nether wart ceilings and blackstone foundation back from a generated world.

**Three more biome fields reach the Java biome**, each through the field Java holds for the same
thing:

- `minecraft:map_tints` grass `{"type": "noise"}` is Java's `swamp` grass colour modifier. Mojang's
  swamps are the only vanilla biomes stating it, and Java's swamp modifier is its two colour noise.
  The wiki says map tints colour only map items; this mod already paints a stated grass tint onto
  the biome's grass, so the noise is read the same way.
- `minecraft:humidity` is the environment attribute `minecraft:gameplay/increased_fire_burnout`,
  from 26. Bedrock says a humid biome lowers the chance and rate of fire spreading, and Java's
  attribute makes fire burn out sooner in the biomes Java calls humid. Before 26 it is reported.
- `minecraft:village_type` adds the biome to the `has_structure/village_*` tag of the same style
  (`default` is plains, `ice` is snowy), written into the converted data pack. A biome stating none
  has no villages, as the wiki says of Bedrock.

`tp:smoulder`, which never generates, states all three, and
`PackGameTests.aBiomesGrassNoiseHumidityAndVillageTypeReachTheJavaBiome` reads them back.

## Bedrock features

A pack's `features/` become configured features and its `feature_rules/` placed features, in
`convert/Worldgen`. Where Java has no type with the same fields, the feature is one of this mod's
own, in `worldgen/`: `mcaddon:scatter`, `mcaddon:aggregate`, `mcaddon:single_block` and
`mcaddon:structure_template`, and the
placement modifier `mcaddon:scatter` that a feature rule's `distribution` becomes. From 26.3 each
record is a Java `Feature`; before, it is the configuration of `BedrockFeatures.Placing`. Every
feature gets a placed feature under its own name, so another can name it, and one naming a feature
that does not convert, or itself through a loop, is left out: an unresolved reference would stop
the whole data pack loading.

`bedrock.behaviour.Scatter` is both scatters. Mojang publishes the fields and not the arithmetic,
so these are decided here, from the Bedrock wiki's feature page where it says anything:

- A coordinate is an offset from the position the feature is given, and a feature rule is given
  its chunk's corner at height 0, so a rule's heights are world heights. Java gives a placed
  feature the bottom of the world, which `ScatterPlacement` moves to 0.
- A rule's biome filter is asked once per chunk, of the biome at the surface over the chunk's
  corner, before the scatter. Asked at each position the scatter reaches, a rule placed from height
  0, as the test pack's bloom rule is, met Java's cave biomes under a forest and placed nothing.
- `uniform`, `gaussian`, `inverse_gaussian` and `triangle` leave the upper bound out; the grids
  include it (the wiki says both). `gaussian` is a normal spread a sixth of the range wide about
  the middle, kept inside the range; `inverse_gaussian` folds that onto the two ends; `triangle`
  is the mean of two uniform draws.
- A grid steps one cell per iteration. The first grid axis in `coordinate_eval_order` steps every
  iteration and each later one when the earlier have come round (the wiki's example).
- `scatter_chance` written as a number or an expression is a percentage.
- `query.heightmap` reads Java's `MOTION_BLOCKING_NO_LEAVES`, as the entity query does, and
  `query.above_top_solid` reads `OCEAN_FLOOR`.
- `has_biome_tag`, `has_any_biome_tags` and `has_all_biome_tags` read a tag the way a rule's biome
  filter does (`BiomeMatch.Tag`). With no coordinates they ask the biome at the position the scatter
  has reached; `has_biome_tag(tag, x, z)` asks the surface of that column and `(tag, x, y, z)` that
  block. Mojang says only "the current placement or given position". `tp:mark_by_biome` and
  `FeatureGameTests.aScatterCountsItsIterationsFromTheBiomesTags` cover all three.

`SingleBlockFeature` decides these where nothing is published: no `may_replace` replaces anything
(Mojang's documentation says the block can be placed anywhere); `min_sides_must_attach` defaults to
1 and counts only the four sides, capped at how many are listed, while `top` and `bottom` must
always match; `auto_rotate` defaults to true and then tries the side lists in all four turns; and
both `enforce_*` flags ask `canSurvive`, because Java folds a block's placement and survival rules
into that one call. An aggregate places its list in order, as the wiki says, though Mojang's page
promises no order.

**A composite feature is built before the placeable set is worked out.** A feature naming others is
placeable only when its own configuration builds, as well as everything it names. A placed feature
naming a configured feature that was never written stops the whole data pack loading.

Where a Java feature takes the same fields, the feature becomes that one: `geode_feature` is
`minecraft:geode`, `sculk_patch_feature` is `minecraft:sculk_patch` and `vegetation_patch_feature`
is `minecraft:vegetation_patch` (`minecraft:waterlogged_vegetation_patch` under `waterlogged`). What
was decided where Mojang publishes nothing:

- **Geode.** Java has no radius, so `max_radius` bounds the distance field either way
  (`min_gen_offset` and `max_gen_offset`). Java requires an inner placement, so a geode listing none
  gets its filler and a placement chance of nothing. The blocks a geode cannot replace and the ones
  that stop it are Java's tags.
- **Sculk patch.** `cursor_count` is Java's `charge_count` and `charge_amount` its
  `amount_per_charge`. It places no catalyst. `can_place_sculk_patch_on` is reported, since Java's
  spreader decides that by its own tag.
- **Vegetation patch.** Java takes the replaceable blocks as a block tag, so the conversion writes
  `<namespace>:mcaddon_replaceable/<feature>` beside it, each entry not required, because a pack's
  own block is not registered yet when the tag is written. `horizontal_radius` is Java's `xz_radius`:
  both give a square of that radius with the edge columns one further out left to
  `extra_edge_column_chance`, corners never, as the Bedrock wiki describes.
  `extra_deep_block_chance` is Java's `extra_bottom_block_chance`.

The rest are features of this mod's own in `worldgen/`:

- **`sequence_feature`** is `AggregateFeature` with `sequence` set: every feature at the one
  position, stopping at the first failure, succeeding only when all did. Mojang says each feature
  starts where the one before ended, and the Bedrock wiki says Bedrock places them all at the same
  position. Java features hand back no end position, so the wiki's behaviour is the one built.
- **`conditional_list`** asks each entry's `condition` against Bedrock's `world_gen` Molang at the
  position (`Scatter.environment`). An entry with no condition holds. `early_out_scheme` defaults
  to `condition_success`, which places the first entry that holds and succeeds; `placement_success`
  goes on to the next entry that holds while a placement fails.
- **`search_feature`** sweeps the volume layer by layer along `search_axis`, `min` and `max` both
  included, the first of x and y that is not the axis stepping fastest (the wiki's order). An axis
  written without a sign (`"y"`) is the positive one. Whether the feature would succeed at a
  position is learnt by placing it into `DryRunLevel`, a proxy of the level that keeps block writes
  in an overlay, with a random seeded per position; the real placement reuses each seed. The search
  stops once `required_successes` positions answered yes and places at all of them.
- **`scan_surface`** places its feature at the first air above the highest block that is not air
  (`WORLD_SURFACE`) of every column of the chunk holding the position.
- **`growing_plant_feature`** follows the wiki: the height counts from the origin, blocks in the way
  before the first air are skipped and still count, the first block that is not air ends the
  column, and the last block placed is a head. `allow_water` lets the first spot be still water,
  and such a spot with no air above it holds the head alone. `age` sets an `age` property of the
  head that has that value, and is left out otherwise.
- **`multiface_feature`** places at the origin, then for as long as `chance_of_spreading` comes up
  at a random spot in the cube of `search_range` round the origin, until one fails. A spot holds air
  or still water and touches, by a face the feature allows, a block `can_place_on` lists, or a block
  with a sturdy face there when it lists none. A Java multiface block (glow lichen) is given every
  allowed face it touches. The wiki reports Bedrock placing at most two whatever the chance; the
  documented spread is the one built.
- **`multipart_block_column_feature`** takes the spots that hold air or a replaceable block, from
  the origin up to the drawn height, so a blocked column is shorter and still ends in its tip. A
  missing `frustum_block` is the tip, a missing `middle_block` the frustum and a missing `base_block`
  the middle. `may_place_on` is asked of the block behind the origin.
- **`partially_exposed_blob_feature`** puts its block in place of each solid block in the cube of
  `placement_radius_around_floor` round the origin whose neighbours are all solid but the one past
  `exposed_face` (default `up`), each at its chance. It is Java's underwater magma without the
  floor search, since a Bedrock feature rule states the position.
- **`fossil_feature`** places one of Java's eight `fossil/` templates, the shapes both editions
  share, turned at random, centred on the origin with its floor at the origin's height. Java's own
  fossil feature buries itself under the surface, where Bedrock leaves the height to the feature
  rule. It refuses a spot where more than `max_empty_corners` of its box's corners are air or a
  liquid, keeps nine in ten bones, and lays the `_coal` overlay at one in ten with the coal turned
  into `ore_block`.
- **`height_difference_filter_feature`** is the placement modifier `HeightDifferencePlacement`.
  Mojang says the filter checks the surface in each cardinal direction within `search_radius`
  against every condition, relative to the placement position, and publishes no more. Decided here:
  the surface is the heightmap `query.heightmap` reads (`MOTION_BLOCKING_NO_LEAVES`), columns 1 to
  `search_radius` away count, a column above the position rises and one below it drops, every
  column must stay inside each `max_allowed_*` and some column must reach each `min_required_*`.
  Mojang's own example, a dripstone cluster "close to wall on flat ground" asking a rise of 10 and
  a drop of at most 2, reads only that way: a rise of 10 in every column would describe a pit.
  `aHeightDifferenceFilterAsksTheColumnsAroundIt` builds a floor, a pillar and a hole.
- **The cave carvers** are `CaveCarverFeature`, a feature placed in `RAW_GENERATION` that carves the
  chunk holding its position. Java's own carvers run from a biome's carver list and differ between
  26.2 and 26.3: from 26.3 a carver only marks positions and the generator's aquifer decides every
  carved block. Neither carries `fill_with` or `width_modifier`, and a feature of this mod's own
  carries both on every version. The tunnel walk is the classic one Java's `CaveWorldCarver` still
  uses, whose fields (`y_scale`, the two radius multipliers, `floor_level`) Bedrock's carvers name
  too. Each run walks the tunnels started in the 17 by 17 chunks round it, each from a random seeded
  by `setLargeFeatureSeed(world seed + salt, x, z)` as Java seeds a carver, so neighbouring chunks
  carve the same tunnel. The salt is the hash of the feature's id. Decided where Mojang publishes
  nothing:
  - `skip_carve_chance` N starts caves in a chunk at one in N, as old Java's `nextInt(7) != 0` skip
    did. Read the other way, Mojang's example of 15 would start caves in 14 chunks of 15, several
    times Java's densest carver. It is 15 when absent, Mojang's example.
  - `width_modifier` is added to the horizontal radius of every room and tunnel piece and leaves the
    vertical radius alone (the Bedrock wiki). It is evaluated once per cave at its start, with the
    scatter's Molang.
  - `height_limit` is the highest block carved and the top of the start heights, which run from 8
    above the floor of the world. An underwater cave also stays under Bedrock's sea level of 63.
  - `fill_with` is air by default and water underwater. Every carved block becomes it, with no lava
    level. `replace_air_with` turns air a tunnel passes through into that block. The Bedrock wiki
    found it doing nothing in Bedrock, and Mojang's docs describe it, so it is read.
  - The stripped blocks are the wiki's: stone, dirt, gravel, sand and sandstone for a cave, water as
    well underwater, and for a nether cave the same less sand and sandstone, plus the nether's
    stone, soils and water. An overworld cave skips any piece whose box holds water.
  - Only a feature rule in `pregeneration_pass` places a carver. A rule in another pass is reported
    and dropped, and a composite feature naming a carver is not built. The rule's distribution is
    kept, so the carver runs where and as often as the scatter lands.
  `aCaveCarverCarvesItsChunkWithWhatItFillsWith` carves three chunks 6144 blocks from the tests.
  `tp:carve_rule` names `mooshroom_island`, so it reaches Java's mushroom fields alone. A tag no
  biome carries is left out of a filter, which then matches every biome, the pack's own included,
  and a pack biome a rule reaches loses its `KnownPack` (`PackDimensionClientGameTest` asks for one
  that keeps it).
- **A feature rule whose placed feature was not written is attached to no biome.** Fabric's
  `addFeature` throws on a key the registries lack, which stopped the server starting.
- **Reported:** `multi_block_feature` (no block here has `minecraft:multi_block`),
  `beards_and_shavers` (its raggedness fields are described only as "Y Delta for BAS"),
  `rect_layout` (no layout rule for `feature_areas` and `ratio_of_empty_space`) and
  `horizontal_tree_decoration_feature` (Mojang says only that it places a block facing a random
  horizontal way, and not whether at the position or beside a log there, nor which state takes the
  direction).

A game test places through the server level, which updates the neighbours' shapes on every write,
where world generation does not. A flower placed on gold beside another flower breaks the first, so
the vegetation patch test grows gold blocks.

### Trees

`convert/Trees` turns a `minecraft:tree_feature` into Java's `minecraft:tree` (or `minecraft:fallen_tree`
for a `fallen_trunk`), held by `worldgen/TreeFeature` (`mcaddon:tree`), which places it only when the
block under the origin is one `may_grow_on` names. Java's tree asks nothing about its ground, and with
no `may_grow_on` nothing is asked. Mojang publishes the fields and none of the shapes, and ships no
vanilla tree feature in bedrock-samples. The rules below come from reading Java's placers against the
tree features Bedrock shipped before 1.20.30 (copies in `scratchpad/tree-feature-refs/`, with
df-mc/dragonfly's reimplementation of them), each vanilla Bedrock tree mapping to Java's own tree of
that kind:

- **Ranges leave `range_max` out**, as Bedrock's oak states 4 to 7 and grows 4 to 6 logs, and a
  `trunk_height` interval adds 0 up to one less than itself. A cherry counts both with the upper end
  included, which is what makes Bedrock's cherry Java's.
- **Trunks:** `trunk` is the straight trunk (`height_modifier` added to its spread), `fancy_trunk`
  the fancy trunk with its base two lower (Java grows a fancy tree two taller than its height),
  `mega_trunk` the giant trunk, or the mega jungle trunk when it states `branches`, `cherry_trunk`
  the cherry trunk (`tree_type_weights` as `branch_count` 1, 2 and 3), `mangrove_trunk` the upwards
  branching trunk with the same fields renamed. An `acacia_trunk` is the forking trunk, the dark oak
  trunk under a `roofed_canopy` and the bending trunk under a `random_spread_canopy`, which is how
  Bedrock's savanna, roofed and azalea trees use it.
- **Canopies:** `canopy` is the blob foliage. A Bedrock layer at `o` is `min_width + trunc(max/2) -
  trunc(o/2)` wide when the slope rises 2 per 1 it runs (the defaults, with `min_width` 1), which is
  Java's blob at radius `min_width + 1 + max/2`, offset `max` and height `max - min`. A
  `variation_chance` is the chance a layer's corner is left out, from the lowest layer up; Java's is
  an even chance, and certain on the layer over the trunk. `fancy_canopy` is the fancy foliage at one
  less radius and an offset of its height, `spruce_canopy` the spruce foliage (`max_radius`,
  `upper_offset` and `lower_offset` as radius, offset and trunk height), `pine_canopy` the pine
  foliage at offset 0, `mega_pine_canopy` the mega pine foliage, `mega_canopy` the jungle foliage one
  layer lower, `acacia_canopy` the acacia foliage at one less radius on the forking trunk (whose top
  attachment Java widens by one), `roofed_canopy` the dark oak foliage at `outer_radius - 2`,
  `cherry_canopy` the cherry foliage and `random_spread_canopy` and `mangrove_canopy` the random
  spread foliage with `leaf_blocks` as a weighted provider. A trunk with no canopy grows no leaves.
- `mangrove_roots` is the mangrove root placer, with Java's mangrove's skew chance of 0.2, which
  Bedrock states nothing for.
- `base_block` is the below trunk provider: the first entry, unless the ground is already one of them,
  so grass turns to dirt and coarse dirt stays. A tree stating none leaves its ground alone.
- **`may_replace` and `may_grow_through`.** Java asks one rule of every block, air or
  `#replaceable_by_trees`, when it measures the trunk's room (`getMaxFreeTreeHeight`) and when it
  places a log or a leaf (`validTreePos`). While a pack tree grows, `TreeRoomMixin` asks
  `TreeFeature.frees`: air is always free, `may_replace` replaces Java's rule where stated, and while
  the room is measured a block `may_grow_through` lists is free too. So a listed block in the way
  lets the tree grow and stays where it is. Mojang says nothing beyond the field names; every vanilla
  tree lists its ground blocks under `may_grow_through` and dragonfly reads it the same way, as the
  room check. The fallen tree reads `may_replace` through the same call.
- **Decorations** are `worldgen/TreeDecoration` (`mcaddon:decoration`), a Java tree decorator: off
  every side of a log, leaf or root that holds air, at `decoration_chance` (a percentage; certain
  where unstated), a run of blocks stepping `down`, `up` or `out` from that side, stopping at the
  first block that is not air. `decoration_blocks_sequence` gives one block per step; otherwise
  `decoration_block` repeats `num_steps` times, once where unstated. A block with a face property is
  turned to face what it hangs from, as Java's vines are. `away` and object entries of the sequence
  are reported: Mojang names neither. A fallen trunk's decoration is a log decorator of Java's
  fallen tree.
- **`base_cluster`** is `worldgen/BaseCluster` (`mcaddon:base_cluster`), Java's alter ground
  decorator with Bedrock's fields: a patch of `cluster_radius` with its corners cut at each corner of
  the trunk and one for each of `num_clusters` draws landing on the edge of the eight by eight
  square, each column searched from two above the foot to three below for the first block
  `may_replace` names (grass or dirt where it names none), laying the first `base_block`. Java runs
  its decorator once per lowest log; this runs once per tree from the trunk's corner, as dragonfly
  does. Unstated fields take the mega spruce's 5 and 2.
- **The acacia lean** under an acacia canopy (or none) is `worldgen/LeaningTrunkPlacer`
  (`mcaddon:leaning_trunk_placer`), Java's forking trunk with the pack's numbers: the lean starts
  `lean_height` logs below the top and takes `lean_steps` steps, and the branch leaves
  `branch_position` logs below the lean at `branch_chance` for `branch_length` steps. Bedrock's
  savanna states exactly Java's fixed numbers, which is what the reading rests on. Without
  `allow_diagonal_growth` each step also lays a log beside the last before it rises, so the lean is
  joined face to face; Mojang says only that true makes diagonal branches. A trunk stating no
  `branches` grows none. Unstated lean fields take Java's 1 to 4 and 1 to 3.
- **`branch_canopy`** is reported only where it is not the tree's own canopy, since Java hangs that
  one off every branch.
- **Poplars (26.3)**: `poplar_trunk` is Java's poplar trunk placer (`remaining_trunk_height_above_branches`
  and `amount_of_foliage_support_branches` as its two fields, unstated ones Java's 4 and 1 to 4) and
  `poplar_canopy` its foliage placer, the `radius` list as a weighted list, `height` with its upper
  end included and `side_hole_chance` read as a percentage. Java's own poplar states Bedrock's
  numbers (dragonfly's copy of Bedrock's poplar agrees). A `branch_block` is reported, since Java
  draws the logs through the canopy from the trunk block. Before 26.3 the tree stays unconverted.
- Reported where read: an acacia trunk's lean and branches under a roofed or random spread canopy,
  `can_be_submerged`, `log_decoration_feature`, a mangrove canopy's hanging blocks, and any
  proportion stated other than the one Java fixes (a fancy trunk's scale, slope, density and
  altitudes, a mega jungle trunk's branch length, slope, spacing and altitude, a mega pine canopy's
  `radius_step_modifier`, a roofed canopy's height and inner radius, a plain canopy's slope and corner
  chances). A height or radius past Java's limits leaves the tree unconverted.

`TreeFeatureGameTests` reads each back block by block: the decorations off `tp:tree_vined`, the
replace rules of `tp:tree_through`, the patches of `tp:tree_clustered`, the lean of `tp:tree_leaning`
and the support logs of `tp:tree_poplar` (26.3) and the vines off `tp:tree_fallen_vined`'s log.

### Structure templates

`minecraft:structure_template_feature` is `worldgen/StructureTemplateFeature`
(`mcaddon:structure_template`). It looks `structure_name` up in the world's template manager as it
places, because `PackStructures` fills that manager only once the server has started, and places
the template there with Java's `placeInWorld`. Every field is read. Decided where Mojang publishes
nothing, from the Bedrock wiki's feature page where it says anything:

- The search is lateral only, as the wiki says: every offset within `adjustment_radius` across the
  ground, nearest first, offsets at the same distance in the order of a walk along x and then z from
  the most negative corner. The facing is picked once, before the search.
- A facing turns clockwise about the origin corner, south being no turn (the wiki's table).
  `rotate_around_center` turns about the cell at half the size along x and z, which lands on the
  position the feature is given. `ground_level` lowers the structure so that layer lands on that
  height.
- `block_intersection` asks every block of the structure, air included and structure void left out,
  whether the block there now matches the list; `only_check_intersection_for_motion_blocking_blocks`
  asks only those that block motion. A feature with no `block_intersection` replaces anything.
- `grounded` asks every block of the ground layer that is not air whether the block under it is air
  or a liquid block (the wiki's air, water and lava). `unburied` asks every block of the top layer
  that is not air whether the block over it is air.
- `leveled` samples the middle of each side of the footprint, at the lower cell for an even length.
  A sample holds where some height within `max_steepness` of the ground level has a solid block
  under a block that is not solid.
- The structure is placed without waterlogging (the wiki's warning) and only inside the feature's
  chunk and the ring of chunks around it, as Java's fossil does. Cells outside that box are neither
  checked nor placed. A name no pack ships is listed with `GapReport.undeclared` as `structure
  <id>`.

`tools/testpack/build.py` writes `structures/tp/post.mcstructure`, a three by two floor with a
block of its own at each corner, and the `tp:post_*` features place it.
`StructureFeatureGameTests` reads each corner back: at the origin, turned, moved by the search,
refused by each constraint, on level ground and sunk by `ground_level`.

## The form screen

`client/screen/AddonFormScreen` draws every script form and NPC scene no pack lays out. Decided
here from Bedrock's own screens (`server_form.json`'s `long_form` and `custom_form`, the Bedrock
wiki's form pictures and the Minecraft Wiki's NPC page):

- The panel is framed like Java's `popup/background` sprite, drawn with fills (`Panels.framed`, which
  the add-on cards share): the title centred in a header band, the column scrolling in a darker
  well, the scroll bar inside the panel.
- An `ActionFormData` button naming an icon is moved right by a square the button's height, as
  Bedrock's `dynamic_button` puts its image beside the button. `resource/FormIcon` resolves the path:
  an image an active add-on ships (`AddonSet.texture`), else for `textures/items/<name>` and
  `textures/blocks/<name>` the game's item or block `<name>` names through `AddonItems.named` and
  `AddonBlocks.named`, drawn as its item icon. The script reports a web address and a path neither
  resolves (`ScriptBridge.formIconShown`); the square stays empty for both. Bedrock's other texture
  names (`textures/ui/`, an item texture named apart from its item) are not mapped.
- A `submit` element is drawn after every other element, and a `custom_form` naming none gets one
  labelled `mcaddon.form.submit`. Any other form with no button gets `gui.done`. A toggle reads
  `options.generic_value` over `options.on` or `options.off`. A text field's name stands on a line
  over it, as Bedrock labels one.
- A button whose text holds a newline is a line taller for each line, its first line drawn as a
  label and the lines under it dimmer, as Bedrock's `long_form` draws a button's second line. Every
  line is cut to the button's width.
- A scene's description carries the NPC's entity id as `npc` (`Dialogues.show`); the screen draws a
  living NPC in a portrait box left of the column through `Painter.entity`.

`FormClientGameTest.seeTheIcons` reads the icons back through the test source set's
`GuiGraphicsExtractorMixin` (`blit` of a whole texture and `item`) and the panel, window and title
bounds through `AddonFormScreen.panel()` and `window()`. `DialogueClientGameTest` counts the portrait
among the mobs drawn.

## JSON UI

`bedrock/ui/` reads a resource pack's `ui/` files and lays out what packs do with them to a server's
forms and to the heads-up display's title and action bar; `client/screen/PackUi` holds the active
set's definitions. `UiDefinitions` merges definitions key by key (a pack's same-named control lays
its keys over the lower one, `controls` and `bindings` are replaced whole, `modifications` edit them
in place) and settles `$variables`; `UiExpression` evaluates binding expressions; `UiLayout` places
controls by `size`, `offset` and anchors, with stack panels, grids and collection factories.
`ServerFormUi` and `HudUi` are what a form and the display hand that layout as bindings, collections
and factories, both pure, so they read the same on every version.

- **Mojang's UI files are not shipped**, so a definition resting on one of Bedrock's controls has no
  base. Three stand-ins answer for it in `UiDefinitions.standIn`: `server_form.long_form_panel` is
  this mod's own form screen (`UiControl.VANILLA_FORM`), `common_dialogs.main_panel_no_buttons` a
  225 by 200 panel showing its `$child_control`, and any `common.*button` or `common_buttons.*` a Java
  button labelled with its `$button_text`. Anything else is drawn from what the pack wrote and named.
- **`long_form` is Bedrock's until a pack states its `controls` or `type`.** A pack only adding
  bindings to it keeps this mod's form, hidden where those bindings say so; `ServerFormUi.made`
  builds that stand-in.
- **The form kind comes from the script.** `minecraft_server_ui.js` gives each form class a static
  `serverForm` (`long_form` or `custom_form`) and the description carries it as `kind`; `body()` is
  its own element type so `#form_text` can be told from a label. A data driven `CustomForm` has none
  and is never laid out from a pack.
- **The title and action bar are taken as they arrive.** `HudTextMixin` hands each `setTitle`,
  `setSubtitle` and `setOverlayMessage` to `client/render/PackHudText`, which drops Java's own when a
  pack hides Bedrock's for that text. It is a mixin of its own beside `HudMixin`, and the pack's
  controls are drawn by a layer added through `Painter.drawOverHud`.
- **What is not drawn is reported by file or control** through `UiDefinitions.gaps`, called from
  `PackFiles.report`: a file changing a screen outside `server_form` and `hud` (followed through every
  name they mention), an undrawn control type, `anims`, a font size and a `custom_form` layout.

`JsonUiClientGameTest` opens the test pack's `tp:tiles` form under a routed title and reads the
panel, the grid cells, the icon and the heading back off the screen, presses a tile with the pointer
and reads the selection back as a tag, then opens the same form under a plain title and finds Java's
buttons. It sends a `tp_banner:` title and a `tp_tally:` action bar and reads the pack's labels, their
places and Java's own hidden title and action bar back, then a plain one of each. The pack side is
`tools/testpack/pack/resources/ui/`.

**A pack hides a piece of the display Java draws, and nothing else of it is followed.** Counted over
the `ui/` files of about a hundred public packs on GitHub, `hud_screen.json` is the file packs change
most, then `settings_screen`, `inventory_screen`, `pause_screen`, `start_screen`, `play_screen`,
`chest_screen`, `chat_screen`, `server_form` and `scoreboards`. Inside `hud_screen` they restyle or
hide the item name, the sidebar, the hotbar, the title and action bar, the boss bars, the chat and the
paper doll, mostly through `"ignored": true`, `"visible": false`, an `alpha` of nothing, a `remove`
modification and keys naming a control by its path (`root_panel/chat_stack/chat_panel`).
`bedrock/ui/HudPiece` names each piece Java draws with the chain of Bedrock's own entries from a
control a pack can name down to it, read off the desktop layout of Mojang's `hud_screen.json`,
`scoreboards.json` and `hud_crosshair_overlay.json` in bedrock-samples. `HudUi.hides(piece)` walks
each chain: an entry a pack removed, replaced or left out of a restated `controls` list
(`UiDefinitions.entry`), or one that its definition, its path key or the entry itself makes ignored,
not visible or of an alpha of nothing (bindings included, so a title can hide it), hides the piece.
Decided here: a piece Bedrock reaches by several entries (the two horse heart and air bubble
renderers, the full and empty experience bar) is hidden only when all of them are, because Java
draws it as one thing; the touch and pocket layouts are not followed. `PackHudText.hides` caches the
answer per title state; the session's `PlayerHud.hides` asks it beside `/hud`, and `HudMixin` asks it for the boss
bars, the sidebar, the vignette and the chat, which stays drawn while the chat screen is open because
Bedrock's chat screen is a screen of its own. `PlayerRules` leaves out the coordinates and the day
count a pack hides. Any other change to a piece's own definition (a texture, a shadow, an offset) is
reported by `UiDefinitions.gaps`, because Java draws the piece with its own sprites.

The other screens stay reported. Java draws its inventory, chest, pause, title, settings and chat
screens with widget classes of their own, laid out by code, whose widgets do not stand for the
controls of Bedrock's screens: a re-layout or a hidden control there names a Bedrock control Java has
no counterpart for, or one whose position Java computes. A title-keyed chest layout (a pack switching
`chest_screen` by a word in the container's name) would also need Java's slots moved to where the
pack's grids put them, which was seen in one of nine sampled chest files.

`HudPieceTest` reads every technique back from in-memory packs, and `PackHudPiecesClientGameTest`
sets the title the test pack's `hud_screen.json`, `scoreboards.json` and `hud_crosshair_overlay.json`
hide the hearts, the hotbar, the crosshair, the boss bars, the chat, the sidebar and the coordinates
for, and reads each back through its sprite, through `HudPieceDrawMixin` counting the overlays the
display hands its boss bars, chat and sidebar to, and through the coordinates' line of text.

**A data value on an id with no variants is ignored.** `DataValues.ignoresData` is true for a vanilla
id that is not in `FAMILIES` and not in `READS_DATA`. Mojang's own files write one on `piston`,
`dispenser` and `mangrove_planks` in recipes and on `birch_log:2` in the wandering trader's table,
and each means that item, so recipes, trades and loot entries keep the item and report nothing. The
ids in `READS_DATA` carry a variant Java keeps inside the stack or not at all. Mojang publishes no
list of which ids read their value; the list is decided here from the item texture arrays and the
aux values the vanilla recipes and trades write.

**A variant Java keeps in a component is `bedrock.behaviour.ItemVariant`.** The potion, splash
potion, lingering potion, arrow, tipped arrow, suspicious stew and goat horn read their value as a
component. Sources, saved in `scratchpad/potion-values/`: the Minecraft Wiki's Bedrock potion
metadata table (`Potion`), the arrow table (`Arrow`), `Suspicious_Stew` and `Spawn_Egg` (the alias
ids `spawn_egg / N`). Decided here:

- A potion's data value is a Java potion id (`POTIONS`), so `minecraft:potion:5` is night vision
  and `:8` is long invisibility, which is the eight minute potion Mojang's wandering trader sells.
  The wiki's table is the numbering; 2 (long mundane) has no Java potion and stays reported. 36
  (decay) is built as forty seconds of wither, the wiki's duration, in `custom_effects`, because
  Java has no wither potion. The arrow and tipped arrow tables are the potion's plus one, so
  `arrow` with a value of 1 to 47 is a tipped arrow of potion `value - 1`. 48 and 49 (freezing)
  have no Java potion and stay reported.
- Data value zero is the water bottle. Bedrock reads a potion with no value as zero, so a loot
  entry naming a potion with no `set_potion` or data function gets the water bottle too, and so
  does a `give`, a trade item and a recipe result. `clear` with no value is any value and names no
  variant.
- A stew's value is the numbering `set_stew_effect` ids already use (`STEW_EFFECTS`); the component
  holds the duration in ticks. A goat horn's value 0 to 7 is Java's instruments in their listed
  order (ponder, sing, seek, feel, admire, call, yearn, dream); the wiki lists no Bedrock number
  for them, so the order is the sound index of Bedrock's translation keys.
- A spawn egg is a `DataValues` family instead: Java has one item per mob, so the value is the
  numeric entity id of the wiki's alias table. The generic egg (0), `agent`, `npc` and any egg the
  running version lacks have no Java item and stay reported.
- Where the result is a stack the variant is applied: a loot function (`set_potion`,
  `set_random_potion` for a range of potions, `set_components` for decay, `set_instrument` with the
  listed instruments), a trade item and `random_aux_value` in a trade, a recipe result
  (`RecipeDefinition.resultComponents`) and a command's item argument (`give`, `replaceitem`,
  `clear`). An ingredient is written as Fabric's `fabric:components` ingredient (the base item plus
  the variant's components), so a value on a recipe ingredient matches only that potion, arrow, stew
  or horn: `RecipeDefinition` keeps it as `<item>[<components json>]` in the ingredient string
  (`itemId` and `ingredientComponents` split it) and `JavaRecipes.ingredient` writes it. Java's
  own brewing recipes match components only on the input bottle and Bedrock's brewing parts carry
  no data value, so nothing there needs one. Fabric's ingredient matches a component by equality, so
  a stack with extra custom effects still matches a plain potion's value. `hasitem` with a potion,
  arrow, stew or horn value matches the stacks whose components equal the variant's (`HasItem.variant`);
  data 0 on a potion is the water bottle, and no data is any stack of the item. A range of tipped
  arrows and the maps (`map` and `emptymap` values are world ids and locator kinds with no
  component) and the long mundane potion (2, no such Java potion) stay reported, in a `hasitem` as a
  refused argument. A script's `ItemStack` has no data value to read.

## Bedrock item tags and vanilla textures

`convert/BedrockItemTags` answers a pack's `minecraft:sign`, `is_axe`, `is_food` and the other vanilla Bedrock item tags through the Java tag or item property that is the same set. Script `hasTag` and `getTags` (which report Bedrock's names for covered sets), `has_equipment_tag`, Molang's item tag queries and recipe `tag` keys all go through it. A tag with no entry is asked of Java as written, so a pack's own tag works. Mojang publishes no list of the vanilla item tags, so the table is built from the tags Bedrock's own behaviour pack and script bindings use; a missing tag is a one line addition. `ItemTagGameTests` and the `tp:item_tags` probe assert it.

`client/render/VanillaTextures` maps a Bedrock vanilla texture path a pack names without shipping (the signs) to the game's own. Bedrock's sign texture is 64 by 32 in the layout Java's `textures/entity/signs/<wood>.png` had up to 26.1.2. From 26.2 Java ships only `textures/block/<wood>_sign.png`, 32 by 32, which the block models `template_sign_rot_*` and `template_wall_sign` sample at two texels per model unit. `VanillaTextures.SIGN_FACES` copies each face out of it into a 64 by 32 `DynamicTexture`, `mcaddon:textures/vanilla/sign/<wood>`, made once per `AddonModels`; checked against 26.1.2's entity textures, every texel matches except the post's two ends, which the block model draws only at the bottom. A hanging sign still maps to the block texture. `tp:placard` and `RenderControllerClientGameTest.vanillaSignTexture` assert the board front and the post.

## Lighting and atmospherics leave Java's light alone

Microsoft Learn's lighting page calls `lighting/` one of the files that "define lighting in Vibrant
Visuals", and the atmospherics are Vibrant Visuals' sky. Bedrock's classic renderer reads neither,
and neither changes gameplay there. So nothing from either file reaches Java's environment
attributes: no timeline is written for the overworld, Java's light map, sky colours, sun angle and
`gameplay/sky_light_level` stay Java's, and a frame with every Vibrant Visuals option off is Java's
own. The files reach only the Vibrant Visuals parts that read them directly (`SkyScattering`, the
emissive desaturation) and the End flash.

The sun's colour reaches only the directional light of the Vibrant Visuals parts, never Java's sky
light colour. Those parts (volumetric air, water, Bedbug Vibrant) light with Java's sky light at its
own luminance in the hue of the lighting file's sun, or its moon at night (see "Java's sky light
takes the hue of the sun or the moon" under Bedbug Vibrant). The `ambient` and `sky` blocks set the
ambient light of the PBR pipeline and Bedbug Vibrant ("Vibrant Visuals: PBR"), and nothing of Java's
own light map. Every one of these comes from the lighting collections of the biomes around the camera,
blended (see "Vibrant Visuals: the lighting around the camera").
`PackBiomeClientGameTest`'s lighting check (the test pack's orange afternoon sun, white 0.03 lux
ambient and 0.8 sky intensity, read at 10600) and `PackGameTests.aPackSkyLeavesTheOverworldsDayAlone`
hold it.

## Vibrant Visuals: the lighting around the camera

The sun, the moon, the `ambient` block and `sky.intensity` that light the surfaces, the air, the
water and the clouds come from the lighting collection each biome around the camera names
(`minecraft:lighting_identifier`), else `minecraft:default_lighting`, else Mojang's sky intensity and
ambient floor with a white sun and no moon (`SkyScattering.Atmospheres.lighting`). Mojang's biomes name
thirteen collections; `minecraft:pale_garden_lighting` gives the sun 5 lux at noon against the 100 of
`minecraft:default_lighting`, so a pale garden is lit by a twentieth of the sun and its sky ambient
falls with it, and the auto exposure lifts the frame back. `CameraSkyLight.lighting` takes each
biome's `LightingDefinition.Moment` (the directional light's hue and luminance, the sky ambient's
strength and the ambient floor) and blends them (`LightingDefinition.Moment.Blend`): every number by
its weight, the colours channel by channel, as stored. The weights are `client/render/BiomeCorners`,
read from the Bedrock client 1.26.65.1 (FINDINGS-RE section 39): the eight corners of the
world-aligned cell of 16 blocks a side holding the camera, each corner's biome the one stored at its
block (its height included), weighed trilinearly by where the camera stands in the cell, with no
easing in time. The lattice does not move with the camera, so a blend reaches at most one cell into
the next biome. The colour grading and the sky scattering take the same corners. Bedrock's sky
ambient colour does not blend: it is the camera block's biome's (section 27). The air does not take
these corners: it is blended down the fog stack over its 27-place biome layer (`PlayerFog.air`). The sky
intensity and the emissive desaturation blend over the same corners, as Bedrock sums both per biome
while its per-biome lighting is on (FINDINGS-RE 116.4.4 and 116.4.5; `BiomeBlendingParameters.x` is 1
in every PC log). The ambient illuminance in the sky ambient's strength does not blend (FINDINGS-RE
124.7): Bedrock adds one value outside the biome blend, the whole-world collection's
`ambient.illuminance` (Mojang's 0.02), so a biome's own collection changes only the ambient floor. That
the term is one unblended value is read with high confidence; that it comes from
`minecraft:default_lighting` is medium confidence, as the code that fills it was not found, and the End
uploads 0.02 there while its `end_lighting` states 0.125. `CameraSkyLight.lighting` hands it to every
corner's `LightingDefinition.at`. The glowing copy the conversion writes keeps the whole-world collection's
desaturation. `LightingClientGameTest` stands in `tp:glade`, whose `tp:glade_lighting` states a 60 lux
sun, a sky intensity of 0.6, no desaturation and no ambient block, and reads all three back, with a sky
ambient strength that takes the whole-world collection's 0.03 lux ambient and a floor of the glade's own
0.02.

## The End flash and emissive desaturation

`directional_lights.flash` in a `lighting/` file is the light of the End flash (Microsoft's lighting
customisation page: "the flash section, which contains properties for the End light flash"). Java's flash
raises the lightmap's sky light factor by its intensity, a third of it under a boss's world fog, in the
dimension's sky light colour, #ac60cd in the End (`LightmapRenderStateExtractor.extract`).
`EndFlashLightMixin` hands that raise to `client/render/EndFlash.light`, which reads the flash of the
lighting collection the camera's biome names: the client biome's `minecraft:lighting_identifier`, Java's
five End biomes taking `minecraft:end_lighting` as Bedrock's one End biome does, anything else
`minecraft:default_lighting`. Decided here: with no stated flash the End takes a 3 lux flash of Java's
End sky light colour, Java's own (`Flash.JAVA`), which leaves Java's lightmap as it is and lights Bedbug
Vibrant's End surfaces. Read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 74.2 to 74.5 and
124), the flash is the directional light: its colour as the file's bytes over 255, undecoded, from a
direction above the horizon held for the flash, its lux the file's `flash.illuminance` times
`min(1, height / sin 5 degrees)` times the waveform `G(p)` (`LightingDefinition.Flash.waveform`, 124.3):
`1 - (8p - 1)^2` up to a fifth of the way through, which peaks at 1 an eighth of the way, then
`0.64 - 0.7155417613676878 sqrt(p - 0.2)`, which is nothing at the end. Bedrock keeps a third of that
light only while the ender dragon is alive in the End (124.5), so Mojang's own 3 lux `end_lighting`
peaks at 3 lux, and at 1 lux during a dragon fight (`Flash.light`). Java's boss world fog
(`PlatformRender.bossWorldFog`) stands for the dragon being alive, as Bedrock's same test also turns on
its dragon fight fog. The player's Hide Lightning Flashes option gives no flash light, as Bedrock's hide
option does. Bedrock reads the waveform once a game tick with no step between ticks, and so does Bedbug
(`EndSky.progress` reads Java's intensity of the tick). Decided here: Java's flash keeps its own timing
(an interval of 30 seconds, 5 to 19 seconds long) and its direction, and Bedrock's waveform is laid over
that time (`EndSky.progress` reads how far through the flash Java's sine is), because the flash's sound
and Java's own lightmap raise follow Java's clock. Bedrock's own clock (124.2) is not drawn: under
Vibrant Visuals a flash lasts 8 to 16 seconds and the wait after it 10 to 20 seconds, drawn evenly and
counted in game ticks, and a world starts in a flash of 1 to 5 seconds. Java's raise of the lightmap
stands for the flash Mojang's 3 lux throw: Java takes a third of its raise under a boss's world fog, the
same share Bedrock keeps of the light during a dragon fight, so a flash raises the factor by Java's raise
times its lux over 3 in both cases, and the sky light colour becomes the attribute's colour and the
flash's weighed by how much of the factor each gives. Bedrock's sky ambient `w` follows the flash too
(`0.25 (G' + A)`, unfaded, `G'` the flash's light with the same third under the dragon and `A` the
ambient illuminance of "Vibrant Visuals: the lighting around the camera"), which is not drawn: Java's
End has no sky light for the ambient to reach. A collection that states only a flash is not reported as
one a biome names. `LightingClientGameTest` extracts a lightmap at the start of a tick during a flash
and reads the test pack's 6 lux green flash back, and `LightingDefinitionTest` holds the waveform, the
third and the fade.

**Under Bedbug Vibrant the flash is the End's directional light** (FINDINGS-RE 92.4, read from the
Bedrock client 1.26.65.1): Bedrock lights End surfaces with the flash as it lights the overworld with the
sun, through the same deferred shading and its cascaded shadows from the flash's direction, and its air
scatters the flash. `DirectionalLightSkyLightHeuristicToggles` is off in the End, so no sky light cuts
it. In `Level.END`, `EndSky.writeFlash` writes the flash (`EndSky.flash`: its colour, its lux over 100 and the
direction Java's flash stands in) as the directional light, nothing between flashes, and `StateSlot.END_FLASH_LIGHT`
(`endFlashLight()`), under which `sunReach`, `sunThrough` and `sunLightAt` take no sky light into
account, as does the water's `waterSkyGate`, and the air scatters it whatever the camera's sky light.
`shaders.properties` sets Iris's `endFlashShadows`, which in the End turns the shadow map and
`shadowLightPosition` to Java's flash direction, the same one `EndSky.flash` gives. While the pack draws
with Bedrock's light, `EndFlash.light` takes Java's raise back off the lightmap, which then lights only
what the pack does not relight. A flash lower than 10 degrees casts its shadows from 10 degrees, as
every shadow light does (see "The shadow" under Bedbug Vibrant). `EndSkyClientGameTest` reads a
white concrete floor under the flash held at its peak, 60 degrees up, with no dragon alive: in the open
it gains the albedo times the flash colour times its whole 6 lux times the cosine over pi, and in the
shadow a stone slab casts from the flash's side it gains nothing.

`emissive.desaturation` of the whole-world collection is written into the glowing copy of every
texture set the pack converts (`TextureSet.emissiveLayer`): each glowing texel mixed that far toward
its own luminance in linear light, the term Bedrock's forward PBR shaders apply to an emissive pixel
(`EmissiveMultiplierAndDesaturationAndCloudPCFAndContribution.y`). A collection one biome names keeps
being reported, desaturation included. `LightingClientGameTest` reads `tp:lamp`'s lit texture and its
glowing copy back. Bedbug Vibrant applies the same
mix to its emission in the shader (see "Vibrant Visuals: PBR"), as Bedrock's `DoDeferredShading`
does before its `EmissiveMultiplier` of 64 pi lux. The emissive share is the texture set's MER emissive byte over 255, which `TextureSet.specular`
writes into the `_s` alpha unchanged (FINDINGS-RE 51.4).

## Hidden from Java's pack screens

`PackSelectionModelMixin` filters packs whose id starts with `mcaddon/` out of the streams `getSelected` and `getUnselected` return, so the Resource Packs and Data Packs screens list none of them. The model's own lists keep them, and they are required packs, so Done leaves them selected. `PackSelectionClientGameTest` asserts both screens.

## A chunk built on before the client lights it

The client switches a chunk's light on from a queue (`ClientLevel.pollLightUpdates`) that it works
through a share at a time, so after a teleport far away a chunk's light can go on several ticks after
its blocks arrived. The light engine drops a check in a column whose light is off, and a section that
first holds a block then starts with no light. The server sends light updates only for a chunk on the
edge of what a player tracks (`ChunkHolder.broadcastChanges` asks `getPlayers(pos, true)`, and a chunk
still waiting to be sent counts as untracked), so a chunk whose neighbours have all arrived keeps that
light for good: the tour once drew half its light shafts hall at sky light 0, the edge on a chunk line.
`UnlitBlockCheckMixin` keeps such a check, and `ClientLevelUnlitChecksMixin` checks the block again
and spreads the light sources of the chunk and of the loaded chunks round it once all their light is on
(`UnlitBlockChecks`). It waits for the neighbours because a chunk whose light goes on fills its open
sky without spreading it, so a chunk lit before its neighbour stayed too dark along their shared edge.
`UnlitChunkLightClientGameTest` holds the queue (`LightQueue.held`) to make the order certain.

## Graphics API: Vulkan

26.2 added Java's Graphics API option (`preferredGraphicsBackend` in `options.txt`: `default`, `opengl`
or `vulkan`; **Video Settings > Graphics API**). Its Default tries OpenGL first on 26.2 and 26.3 and
Vulkan first on 26.4; 26.1.2 has no Vulkan. A launch argument `--graphicsBackend <value>` overrides
the option, and Fabric's client game tests put the option back to Default, so `-PgraphicsApi=vulkan`
(or `opengl`) passes that argument to every client `runClientGameTest` and `runCapture` start. The
log line `Using graphics backend Vulkan` says which one drew.

Bedbug draws on Vulkan unchanged: its passes use only the game's GPU API and no OpenGL call, and on
26.2 without Iris the colour grading, auto exposure and sky scattering client tests pass on Vulkan.
Iris 1.12 (26.3 and 26.4) has a Vulkan backend of its own (`net.irisshaders.iris.vulkan`) and loads
Bedbug Vibrant there with no error. Iris before 1.12 (1.11.4 for 26.2, 1.11.7 for 26.3) calls OpenGL
as the renderer starts, and the JVM aborts ("No context is current") before the title screen, so
`VibrantPack.irisRunsOnVulkan` asks for Iris's Vulkan classes before the tooltip recommends Vulkan. The
game sets the option back to Default on the start after one that failed on Vulkan.

Measured on 26.3, RTX 3060, gamescope headless at 1920 by 1080: VibrantPack,
ColourGrading, SkyScattering, SunShadows, VibrantWater, PointLights, Reflections, PackAir, CaveLight,
AutoExposure, BlockPbr, Cloud, WaterVolume and RayTracedEdge client tests all pass under
`-PgraphicsApi=vulkan`. A spectator over a normal world at noon, render distance 10, with every
Vibrant Visuals part at Ultra but Reflections: Bedbug Vibrant drew a median of 53 and 50 frames a
second on OpenGL and 81 and 108 on Vulkan, two runs each, alternating, with no other game client on
the machine (other agents' builds still used the CPU). Without a shader pack both backends drew 600
to 2000 frames a second, which the CPU decides and which varied too much between runs to compare.
A frame rate is read as 30 one-second samples of `Minecraft.getFps()` under `cpu-lock --`, with
`inactivityFpsLimit` set to Minimized: a test client gets no input, so Java's default drops it to 30
frames a second after a minute.

`GraphicsMode.describe` adds `options.mcaddon.graphicsMode.tooltip.vulkan` while
`PlatformRender.drawsWithOpenGlBesideVulkan` and `VibrantPack.irisRunsOnVulkan` hold, which
`SettingsClientGameTest` reads against Iris's version. The README and the Modrinth page recommend
Vulkan on 26.3.

## Client options

`PaperDoll.OPTION` and the Vibrant Visuals options are reachable three ways from 26, and only the paper doll on 1.20.1 and 1.21.1: Java's Video Settings (`VideoSettingsScreenMixin`, the paper doll among the preferences and the Vibrant Visuals options under a heading of their own), the Mod Menu screen (`client/integration/ModMenuIntegration` opens `client/screen/AddonOptionsScreen`) and two pages of Sodium's video settings, which replace Java's screen (`client/integration/SodiumIntegration`: "Display" with the paper doll, "Vibrant Visuals" with the rest; Mod Menu's screen is titled "Bedbug" and heads the paper doll "Display" too). Sodium reads that class from a `sodium:config_api_user` key under `entrypoints` (not under `custom`) in `fabric.mod.json`. Both entrypoints are written by the `settings_entrypoints` token in `gradle/mod.gradle.kts` for 26 and later only, and both classes are wrapped in a `//? if >=26` block. Sodium and Mod Menu are `compileOnly`, so the jar does not need either.

**The Vibrant Visuals options are Bedrock's own video settings**, read off the Minecraft Wiki's Settings page (a copy is `scratchpad/vv-settings/wiki-settings.wikitext` of the main checkout) and Bedrock's renderer preset files (`scratchpad/vv-research/engine-lighting/sources/renderer-1.26.23.1/`). `client/render/VibrantOptions.GROUPS` lists them in order, each a `Row` naming its option, its saved name (`mcaddon.<name>` in `options.txt`, through `OptionsMixin`), its default and its `PackNeed`; the three screens and the save all walk that list, each screen heading the Quality and Advanced groups, so a new option is one more row and two lines in `en_us.json`. A choice option is an enum implementing `OptionChoice`, whose values are labelled by `options.mcaddon.choice.<name>`. A switch of the mod's own is `OptionChoice.toggle`, which reads On or Off where Java's own switch reads ON or OFF, so one list holds one case.

| Setting | Values | What it changes in Bedbug | Source |
| --- | --- | --- | --- |
| Graphics Mode (`GraphicsMode`) | Classic, Vibrant Visuals | Classic draws nothing of Vibrant Visuals; `VibrantVisuals.on()` asks it first | Bedrock's graphics mode; Simple and Fancy are Classic, Ray Traced is left out |
| Preferences (`VibrantPreferences`) | Performance, Visuals, Custom | Performance sets shadows Ultra, volumetric fog Medium and reflections High, Visuals every quality to Ultra; a quality set to anything else makes it Custom, and one set back onto a preset's values makes it that preset (`follow`) | Performance is PC tier 3's Performance, the preset Bedrock 1.26.65.1 ran on the owner's machine (FINDINGS-RE section 59.1); Bedrock ranks the device, which Java cannot |
| Shadow Quality (`ShadowQuality`) | Off, Low, Medium, High, Ultra | the cascades read by view depth, each with its bias, slope bias and filter taps (`StateSlot.CASCADES`), and the cloud shadow's edge | `cascade_range`, `cascade_bias`, `cascade_slope_bias`, `cascade_pcf_width` (capped at 9 as Bedrock's shader is) and `cloud_shadow_pcf_width` of `shadow_configuration.pc.*.json`; Off is Bedbug's own |
| Block Light Quality (`BlockLightQuality`) | Standard, Volumetric Lights, Point Lights, Point Lights+ | point lights in the air only, in the air and on surfaces, or also shaded by opaque blocks on surfaces (`StateSlot.BLOCK_LIGHT_QUALITY`) | the wiki's Block Light Quality; Point Lights+ is Bedbug's own drawing of Bedrock's point light shadows, which Bedrock's PC presets never choose; Point Lights++ is left out |
| Volumetric Fog Quality (`VolumetricFogQuality`) | Off, Low, Medium, High, Ultra | Off draws no air; the pack's march takes depth slices 32, 64, 48, 96 (`AIR_SLICES`), and the air's cloud shadow edge takes `shadow_pcf_scale` 0.125, 0.25, 0.5 and 1 of the cloud filter's width (`AIR_CLOUD_EDGE`) | `depth_slices` and `shadow_pcf_scale` of `volumetric_fog_configuration.pc.*.json` (FINDINGS-RE sections 59.7 and 89.1); tile size left out |
| Reflections (`Reflections`) | Off, Low, Medium, High, Ultra, Ray Traced | Low the probe alone; Medium to Ultra the screen space march at 300/15, 400/20, 800/40 steps and halvings; probe samples 16, 32, 64, 64 (`REFLECTIONS`, `MARCH_STEPS` to `PROBE_SAMPLES`) | `reflection_configuration.pc.*.json`; Ray Traced is Bedbug's own, with Ultra's numbers; `ssr_scale` left out |
| Advanced (`VibrantPart`, `ShadowTexels`) | Colour Grading, Sky Scattering, Water, PBR Shading (on by default); Blocky Shadow Detail, Ignore Add-On Shadow Detail | what Bedrock always draws in the mode, each one Bedbug lets a player turn off; Volumetric Fog, Water and PBR Shading are drawn by the Bedbug Vibrant pack alone | Bedbug's own |
| Download Default Visuals, Download Block Materials (`MojangDownload`) | On, Off (off until the player agrees) | fetch Mojang's own water, sky, lighting, grading and fog files and lay them under the add-ons, and Mojang's block texture sets as labPBR maps (see "Vibrant Visuals: Bedrock's default visuals"); Off sends no request and uses no cached file | Bedbug's own; Bedrock always has its own files |

Left out, as Bedbug cannot honour them: Cloud range (Bedbug draws no clouds of its own), Bloom intensity (the bloom pass is Bedrock's at its PC strength of 1), Upscaling mode and Resolution (no upscaler), and Display brightness, Framerate Limit and Render Distance, which Java's own options cover.

**Greyed out where it shows nothing.** `PackNeed.VIBRANT_PACK` marks what only the Bedbug Vibrant shader pack draws (Shadow Quality, Block Light Quality, Volumetric Fog Quality, Reflections, Water, PBR Shading and the two shadow texel options). While Iris draws with another pack or none, its button is inactive on every Java options screen (`OptionButtonMixin`, at the return of `OptionInstance.createButton`) and on Sodium's page (an enabled provider depending on `ConfigState.UPDATE_ON_REBUILD`, which Sodium asks again each time its screen opens), and its tooltip starts with what is missing: Iris, or choosing Bedbug Vibrant. Without Iris, Graphics Mode's tooltip says what works without it: the colour grading and the sky scattering. `VibrantVisuals.on()` of a pack-only part holds only while the pack draws. `PackNeed.VIBRANT_MODE` marks the rest but Graphics Mode, and every need but `NONE` also needs Graphics Mode at Vibrant Visuals, so with Classic chosen everything else is greyed out and its tooltip names Graphics Mode first; `GraphicsMode` refreshes an open options screen as it changes, and Sodium asks the page's own pending Graphics Mode. Use Bedbug Vibrant stands under Graphics Mode and Preferences, since it acts on the mode chosen there, and Retry Downloads ends the Advanced group. On Java's screens a grey line over the Quality heading (`PackNeed.missingForGroup`) says what greys the quality settings out while Graphics Mode is Vibrant Visuals and the pack does not draw: Iris, or the pack and the button above. `VibrantOptions.refreshScreen` builds the screen again when that line, Use Bedbug Vibrant or Retry Downloads should come or go. Sodium's page has no place for such a line, so there the tooltips say it. On Sodium's page Use Bedbug Vibrant is a box to tick, because Sodium labels an external button "Open". Retry Downloads is an external button there, since it opens the download screen, and it stays at the end of Advanced, greyed out while nothing has failed.

**Choosing Vibrant Visuals chooses the pack** (`IrisPackSwitch`, through `IrisIntegration`, the only class naming Iris). With Iris drawing no pack it switches at once; with another pack it asks on a `ConfirmScreen` (Use Bedbug Vibrant, Keep My Pack). What Iris drew with before is kept in `config/mcaddon-shader-pack.txt`, and Classic puts it back while Iris still draws with Bedbug Vibrant. The options screens offer **Use Bedbug Vibrant** while Iris draws with another pack or none, and once a game a toast says so in a world while Vibrant Visuals is chosen. `ShaderPackSwitchClientGameTest` drives all of it with an empty pack of its own.

**Old `options.txt` files** held one switch per part (`mcaddon.sunShadows`, `mcaddon.volumetricFog`, `mcaddon.pointLights`, and `mcaddon.reflections` as `screen_space`). `LegacyVibrantOptions.migrate`, at the return of `Options.dataFix`, turns them into today's settings: a part that was on chooses Vibrant Visuals, Sun Shadows, Volumetric Fog and Screen space become Ultra (what they drew at), and a file that turned no part on stays Classic and keeps none of its old Vibrant Visuals settings, so every quality takes today's default.

**The client game tests start in Vibrant Visuals with every part off**, from the `options.txt` `prepareClientRun` writes, because choosing the mode in game switches Iris to the pack. A test turns one part on through `VibrantParts.set`, which sets the quality options to Ultra. `SettingsClientGameTest` presses the Mod Menu screen's buttons, reads which are greyed out, and asks Sodium's `ConfigManager.CONFIG` for every option and its enabled state; it fails when either `fabric.mod.json` key is missing.

## Add-ons handed over at join

A client joining a server that runs this mod plays with exactly the server's add-ons for that
visit. `docs/servers.md` says what a player sees; this is how it is built.

**The built-in registries only grow.** Nothing an add-on registered is ever removed and no raw id
moves. `registry.RegistryEdits.adding` opens the five registries an add-on writes into (sound event,
particle type, entity type, block, item) after the freeze and freezes them again as
`MappedRegistry.freeze` would: the intrusive holder map comes back and goes, and from 26 the
component lookup is rebuilt and every holder's tags are bound. A registry that did not grow is
closed without either, because the client game tests' server reads those from other threads at the
same moment. The registries stay frozen to every other thread throughout: `MappedRegistryWriteMixin`
lets only the thread inside `adding` past `validateWrite`. A client builds a `RegistryAccess` on
the network thread as a login finishes (`ClientRegistryLayer.createRegistryAccess`), which calls
`freeze` on every built-in registry, and a registry it found open threw "Tags already present
before freezing". A transfer meets exactly that: the leave's activation runs on the render thread
while the new connection logs in. `RegistryGameTests.aRegistryBeingAddedToStaysFrozenToOtherThreads`
holds it. `registry.AddonRegistry.ensureRegistered` runs the writers inside it, and startup goes
through it too.

**What answers is the active set.** `registry.ActiveAddons` holds the installed set and the active
one, each a `resource.AddonSet` (the packs, their conversions and their function names). The active
set is what the pack repository is offered, what the creative tabs list, and what music, fogs,
camera presets, dialogue scenes and, from 1.21, brewing are read from. From 26.3 brewing, an item's
burn time and its composting chance are files in the converted data pack (`minecraft:brewing`
recipes and `context_int_provider` entries the item's components name), so they follow the active
set by the pack being offered and change on the reload an activation runs. An add-on registered and not
active is dormant: its entries stay registered with their last definitions and nothing offers it.
Spawn rules, feature rules and biome replacements are registered once for the installed
set and asked as each world loads whether their add-on is active, as the next paragraphs say.
Before 26 the model bakery asks for a model for every registered item and block, so
`ModelBakeryMixin` and `BlockStateModelLoaderMixin` leave out what `ActiveAddons.isDormant` names;
the miss would otherwise be logged as `Unable to load model` on every reload after a visit.

**A dormant id is unknown to every command.** `AddonRegistry` keeps the entity types, blocks, items
and particle types an add-on registered, and `ActiveAddons.isDormant(registry, id)` names those the
active set does not declare. The game reads every command argument naming one of them (`give`,
`setblock`, `fill`, `summon`, `clear`, `item`, `particle`, block and item predicates, and a Bedrock
line, which `/bedrock` reads against the same build context) through a registry lookup it filters
by its enabled features. `DormantLookupMixin` filters that lookup once more at the return of
`HolderLookup.RegistryLookup.filterFeatures` (`ActiveAddons.withoutDormant`), so a dormant id is
neither suggested nor accepted and is refused with the game's own unknown item, block or entity
error, on a server and on a client alike, on every 26.x version. The filter asks each element as it
is read, so a lookup built once follows every later activation. Structure templates load through
the same kind of lookup, so a dormant block in one places as air. Java's summon suggestions and the
natural spawner ask `EntityType.canSummon`, which `DormantSummonMixin` answers false for a dormant
type, and Bedrock's summon and ride (`Summons.spawn`) refuse one as unknown. A dormant add-on's
script commands, functions, recipes, loot, trades and tags need nothing of their own: its script
never starts and its data pack is not offered. `/mcaddon report` still names every loaded add-on,
since its report says whether the add-on is on in this world.
`ActiveAddonsGameTests.aDormantAddOnsIdsAreNeitherSuggestedNorAccepted` and
`InactiveAddonClientGameTest` read both halves back.

**What a world runs follows the active set.** `ActiveAddons.isActive(namespace)` gates the spawn
rule and feature rule selectors, which Fabric asks again as each server is constructed
(`MinecraftServerMixin` calls `BiomeModificationImpl.finalizeWorldGen`). The feature rule gate is
required, because `addFeature` throws on a placed feature the world's registries lack. The server's
scripts (`ServerSession.start`), the pack structures and the script gametest structure search read
`ActiveAddons.active()`. `/mcaddon packs` and the resource pack listing of `ServerAdmin` stay on the
installed set, since they describe what a server holds and can hand out. `ActiveAddons.isActive(set)`
compares converted roots, so a resolved subset equals the active set whichever object carries it.
No pack biome is handed to Fabric's nether or end lists, which Fabric would hold for the life of
the process and resolve as every world builds its nether and end, failing with `Unbound values in
registry ... worldgen/biome` for a dormant add-on. A replacement finds its biome through the
world's own registry and so places nothing for an add-on outside the active set. An add-on item's component naming an entry of the add-on's data pack is built so
it is left off when the entry is missing: from 26 every component is built again on each data
load, and a lookup that throws ends the load. `PlatformRegistries.jukeboxPlayable` is the one such component
today. `InactiveAddonClientGameTest` opens a world with the test pack inactive and finds none of
its biomes, no script and no ore, then the same world settings with it active and finds all three.

**A world plays the add-ons its list turns on.** `state.WorldAddonList` is
`<world>/data/mcaddon-addons.json`; an installed add-on it does not name is off.
`ServerPacksSourceMixin` runs at the head of `ServerPacksSource.createPackRepository(LevelStorageAccess)`,
which a dedicated server (the world `level-name` names), a single player world and a world being
created all call before their data packs load. It takes `WorldAddonList.open`: the world's own list,
else `client.WorldAddons.takePending()` (the list Create World chose), else
`WorldAddonList.defaults` of a fallback (every add-on on as `ConvertedPack.onInNewWorlds` says),
the fallback being the installed set for a world that has `level.dat` and the active set for one
being created. The list is written back once it names an add-on or turns Bedrock behaviour for
vanilla on, so a game with none installed writes no file into a world nobody chose anything for, and `ActiveAddons.open` activates `list.resolve(installed)`
when it differs from the active set, and keeps the list as `ActiveAddons.world()`. Only a dedicated
server (or a client path that skips `openWorld`) reaches the defaults fallback for a saved world,
because nobody there can answer a question: a client asks first, as the next paragraph says.
A dedicated server also hands `open` its installed set as `named`, and a world's own list takes
every add-on of it the list does not name as an off entry (`naming`) before it is written back, so
an operator turns a newly installed add-on on by setting its `on` in the file, with no screen to ask
in. Carried add-ons are named the same way. A client passes `AddonSet.EMPTY`: writing those entries
there would answer `withNewcomers` for the player, and Re-Create, Edit World and the in-world list
read no difference, since all of them read the list through `naming` and warn only on `plays`.

**A saved world never takes a new add-on by itself.** Bedrock adds no pack to an existing world
unless the player does. `AddonSession.holdOpen` reads the world's list (an empty one where the file
is missing) and asks `WorldAddonList.withNewcomers(installed)`: when an installed add-on is unnamed,
it opens `AddonsScreen.forFirstOpen` over the list with those add-ons off and a note that the world
has not used them, and returns true so the open waits. Open World writes the list and runs
the open again, which then finds every add-on named and goes on as below. Cancel and Escape write
nothing and go back to the world list. **Turn All On** turns on the add-ons that are on in new
worlds and leaves the ones Bedbug carries off, and a row the world's saved list does not name carries
no dimension warning, since the world never had that dimension. Create World keeps its
own choice, since a new world never goes through `openWorld`. `FirstOpenAddonsClientGameTest`
deletes a world's list, opens it through `openWorld`, turns the test add-on on with the pointer and
reads the world and the file back, then opens it again through the test API, which would wait
forever on the screen if it asked twice.

A client has to reload its resources before a saved world loads, so `WorldOpenFlowsMixin` cancels
`WorldOpenFlows.openWorld` while the world's set is not the active one, or while `AddonSession`'s
`settled` chain is still busy, and `AddonSession.holdOpen` activates the set on that chain, reloads
and calls `openWorld` again. A join's activation and a world's never overlap that way, and the
hook then finds the set active and changes nothing. A world opened right after one is left (Reopen
World) activates its own set and reloads once: the leave the disconnect noted is dropped in favour of
the world's set, as `holdOpen` plays a set either way. `holdOpen` sets `visiting`, so the play
connection's disconnect, which Fabric raises for a single player world too, puts the installed set
back through the same `leave`. `ServedArchives` hands an installed add-on the active set leaves out
as not active, which is the dormant path, so a LAN host serves its world's set and a dedicated
server its world's; a development archive from `mcaddon.served` is active unless the world's list
names one of its pack uuids off. The pause menu's Add-Ons screen reads On or Off off the active set,
so in a world it shows the world's choice.

**A world removes the content of an add-on its list turns off.** `registry.RemovedAddons` is built
per server at `SERVER_STARTING` from `ActiveAddons.world()` against the installed set: the blocks,
entity types and items (block items and spawn eggs among them) the off add-ons declare and no on
add-on declares, leaving out `minecraft:` ids. Nothing is built when the list turns nothing off, so
a server playing every add-on pays nothing. The chunk and entity load events only queue (a chunk
only when a section's palette may hold a removed block or it has a container); `END_SERVER_TICK`
sets the blocks to air with `UPDATE_CLIENTS`, discards the entities and removed dropped stacks, and
empties the items out of containers, player inventories, ender chests, equipment, item frames and
`DataComponents.CONTAINER` contents. A load event runs while the chunk or entity is still being
added, which is why the work waits for the tick. A client's visit to another server and a server
handing an add-on out as inactive never build one, because the set comes from the list the server
opened its own world with. Bedrock turns a block whose definition it lacks into its `unknown` block
in some cases; Java has none, so the block becomes air.

`RemovedAddonsClientGameTest` places `tp:lamp`, an idler and `tp:dust` in the player's inventory,
ender chest, a chest and on the ground, each beside something of the game's own, writes `tp` off,
reopens and finds none of the first and all of the second.

**Bedrock behaviour for vanilla.** `WorldAddonList.bedrockForVanilla`, written as
`bedrock_for_vanilla` in the same file and off unless the list says so, lets the game's own mobs act
as in Bedrock where no add-on asks for it. The server reads it from `ActiveAddons.world()`, so a
dedicated server takes it from its world's file. Create World and Edit World switch it in the
Add-Ons screen. **Any change this mod makes to vanilla gameplay that no add-on asked for goes behind
this setting.** Today it holds the cured villager's job and biome.

**Create World and Edit World switch the list.** `CreateWorldMoreTabMixin` puts an Add-Ons button
under Data Packs, which opens `AddonsScreen.forNewWorld`: every installed add-on on, or the choice
`client.WorldAddons.chosen()` already holds. Done hands a changed list to `WorldAddons.choose`, which
keeps it pending for `ServerPacksSourceMixin`, plays its set through `AddonSession.play` (activate,
`visiting`, reload) and then has the screen load its data packs again through
`CreateWorldScreenMixin`'s invokers (`getDataPackSelectionSettings`, then `reload` on that
repository, then `tryApplyNewDataPacks`). Create World builds the new world from the data packs it
loaded as it opened, so without that second load the world gets the whole set's recipes, biomes and
dimensions. `popScreen` (Cancel, or a failed creation) calls `WorldAddons.cancel`, which forgets the
choice and runs `AddonSession.leave`; a world that was created puts the installed set back through
the same leave when its connection ends. Re-Create goes through `WorldListEntryMixin`, which holds
`recreateWorld` behind `AddonSession.holdOpen` the way a saved world's open is held, so the source
world's set is active and the resources reloaded before `recreateWorldData` loads its data packs;
`createFromExisting` then takes `ActiveAddons.world()`, the list that load just opened, as the
pending choice. Re-Create asks nothing about add-ons the source list does not name and writes nothing
into the source world: those stay off, and Create World's Add-Ons screen turns them on. Only a
source world with no list at all is asked about first, as opening it would be, and the list chosen there
is written into it. `EditWorldScreenMixin` adds an Add-Ons button above Save and Cancel, which opens
`AddonsScreen.forWorld`: the world's list with every installed add-on it does not name added as off
(`WorldAddonList.naming`), each switch written into the world's file at once, nothing activated, which
a yellow line over the rows says, since Edit World's own Cancel does not undo a switch. A
row whose add-on the world played, is off there and whose converted pack holds a dimension
(`ConvertedPack.addsDimension`) carries a warning that the world may not open while a player is in
that dimension. A world that never played the add-on holds nothing of it, so its row warns of
nothing, the first-open list's newcomers included.

`CreateWorldAddonsClientGameTest` switches `tp` off in Create World, finds the screen's data packs
reloaded without its recipes, creates the world and finds the server without them and the world's
list with `tp` off; then Re-Creates that world and finds `tp` inactive, the client's resources
without it and the source list chosen; then cancels and finds the installed set back.
`EditWorldAddonsClientGameTest` empties a saved world's list, finds `tp` Off with the dimension
warning, switches it on and off again, reads each switch back from the file and finds the active set
unchanged.

`WorldAddonsClientGameTest` creates a world, reads back a list with every installed add-on on,
writes `tp` off, opens it again and finds `tp` inactive, `tp:dust` dormant, `mcaddon/tp` selected
by neither the server's data packs nor the client's resource packs, the script's first spawn count
standing still and the Add-Ons row reading Off, then writes it on again and finds all of it back.
`AddonSyncClientGameTest` sets the pending list with `sw` off before a dedicated server starts and
finds `sw` served as not active, registered on the client and not active there. Fabric's dedicated
test server writes `level.dat` itself and never calls the hook on the client, so the pending list is
taken by the server.

**A client joins a server of the same protocol number, whatever either's version.** The manifest
carries `McAddon.PROTOCOL` beside `McAddon.VERSION`, and `AddonManifest.refusal` compares the
numbers; when they differ the refusal (`mcaddon.join.version`) names both versions. **Raise
`McAddon.PROTOCOL` with any change to** the format of a payload on `SyncChannels`, `LoginChannels` or
`Channels`, the kinds or the bodies of what `Channels.sendInstruction` and `sendRequest` carry, or
conversion output that reaches a registry or a value the server syncs (a block state, an item
component, an entity type, a sound event, a particle type), because each side converts the server's
archives with its own converter. Fabric's registry sync names an id one side lacks and disconnects,
but it rebuilds block state ids from each side's own blocks and compares no state count, so a block
with one more state on one side shifts every state id after it with nothing said. A change that
stays on one side (a client's drawing, its exposure, a server's gameplay rule) leaves the number
alone. A build from before the number writes no `protocol`, which reads as 0 and matches nothing,
and reads `modVersion` where it always stood, so either side of such a pair refuses with both
versions named. Decided here: the number is one integer for the whole mod, with no range of
accepted numbers, and a release says in `CHANGELOG.md` when it raises it.

**A client compares what each archive syncs before it registers or plays anything.** Each manifest
entry carries `registry`, `AddonRegistry.syncedDigest` of the archive's packs as the server's build
reads them: a sha256 over every object's `Shape.synced`, sorted by kind and identifier. That is a
block's Java properties, each with the Bedrock values its indices stand for, in order, and whether
it is waterlogged, an item's components and an entity type's population and size.
`AddonSession.activate` reads each archive itself (for a set already active at once, else after the
converting status has drawn), logs what reading it found, refuses an archive it could not read
(`mcaddon.join.unread`), and `AddonManifest.Entry.builtOtherwise` refuses a digest of its own that
differs (`mcaddon.join.registry`, naming the add-on and both versions). A host whose installed
add-on changed on disk after it started (an archive's bytes, or a folder whose zipped copy no
longer syncs what was registered from it) turns every guest away (`ServedArchives.changed`,
`mcaddon.join.host_changed`). So a converter change that moves a block state refuses the join even when nobody raised
the protocol. `Shape.built`, which `conflict` compares, also holds what only one side uses (a
block's textures and appearance), so it is left out of the digest. A new kind of object a client
and a server must agree on adds its own `synced`. `ShapeDigestTest` holds the digest to a value
worked out apart from the code, and `ForeignBuildClientGameTest` has a server describe its archives
as another build (`ServedDigestMixin`).

**A same-id copy is checked before anything is registered.** `AddonRegistry.conflict` compares the
shape every registered object was built from (an entity type's population and size, a block's whole
definition, an item's whole component map) against another set's, and names the add-on whose copy
would have to be built again. A block is never rebound, which is why its whole definition is its
shape.

**The transfer.** `sync.AddonManifest` names each archive by the sha256 of its bytes;
`sync.ServedArchives` copies them into `.mcaddon/served/` the first time a client needs one, forgets
the manifest as a server starts, and lists every archive registered in the process that the server
did not install as not active, which is what a LAN host visited servers for. `sync.Outgoing` and
`sync.Incoming` are the two ends of one transfer whatever carries it: from 1.21
`server.AddonSyncTask`, a configuration task added before Fabric's registry sync, with
`network.SyncChannels`; on 1.20.1 `server.AddonSyncLogin`, login queries with a heartbeat every five
seconds and `ServerLoginTimerMixin` holding the login timer, with `network.LoginChannels`. The
client side is `client.AddonSession`. Archives arrive in `.mcaddon/received/` (`pack.ReceivedArchives`),
unpack into `.mcaddon/extracted/<sha256>/` and convert into a directory ending in the first eight
digits of the digest.

**The connecting screen says what a join is doing** (`AddonSession.status`, through
`ConnectScreenInvoker`): the download from `Incoming.Link.progress`, then "Converting add-ons" and
"Loading add-ons". Conversion stops the client thread, so it starts `TICKS_TO_DRAW` client ticks
after its line is set, which lets a frame draw it. 1.20.1's login link reports no progress.

**The log lines `verify.py` reads stay as they are:** `Received N add-ons from the server.`,
`Activated the server's add-on set of N add-ons.`, `Restored the installed add-on set.` and the
refusal `The server's copy of <add-on> cannot replace yours without a restart.`

Traps met building it:

- **A task queued for the client thread from a disconnect can be thrown away.** The client drops
  its pending tasks as a play connection ends (`Minecraft.disconnect` calls `dropAllTasks` before
  anything else), and Fabric raises the disconnect event before that, so a leave handed over with
  `execute` or `schedule` never ran. The leave is
  a flag the client's own tick takes instead, and an enter takes any leave still owed first. The
  tick takes it only once the client holds no connection: a leave taken between the network
  thread's event and `Minecraft.disconnect` starts a resource reload whose stages are dropped with
  the other tasks, and that reload never finishes. What a server set for the client's player lives
  in the `ClientSession` the play connection carries (see "Per-connection state on the client"), so a
  closed connection takes it along, and `ClientSession.follow` gives back the player's own camera on
  the next tick or join, whichever comes first. The owners not yet moved there are cleared by
  `McAddonClient.forgetConnection` from the same event and again as each connection joins.
  `ConnectionStateClientGameTest` holds all of it.
- **Every client game test joining a dedicated server is handed the served add-on.** The server and
  the client share one process, so the add-on is registered from the first such test on, and a test
  cannot ask whether it was registered before the join; it asks whether the server installed it.
  The client game test task builds it from `tools/testpack/served` into
  `run/clientGameTest/addons-served/`, copies it into each client's run directory and names that
  copy in the `mcaddon.served` property,
  which `ServedArchives` reads in a development run only.
- **The client game test harness does not tick the client between tests**, so a leave owed by one
  test runs as the next one connects, while that test's server configures it.
- **`Outgoing` tells its link how a transfer ended only once its lock is let go.** Ending a
  connection from the network thread waits on the server thread (`executeBlocking`), and the server
  thread takes that lock every tick in `expire`, so a refusal told under it froze the server until
  the watchdog ended it. `AddonSyncRefusalClientGameTest` met it on 26.1.2; `OutgoingTest` holds it.
- **A refusal ends the connection on the server thread.** `ServerCommonPacketListenerImpl.disconnect`
  waits for the server thread (`executeBlocking`), and a client game test's server ticks only in
  step with the test, so a server closed right after the client read the refusal never ran that task
  and the network thread waited for good. Every server in the process binds through one shared group
  of network threads, so a later server whose listener landed on the stuck thread never finished
  starting: `ServerTrustClientGameTest` timed out in `DedicatedServerImplUtil.start`. `AddonSyncTask`
  hands the disconnect to the server thread with `execute`, which never waits.
- **A refusal's reason reaches the screen only because `ConnectionReasonMixin` stores it first.**
  The client handles the server's disconnect packet on the network thread, and Java's
  `Connection.disconnect` closes the channel and only then stores the reason. A client tick in
  between sees the closed channel, finds no reason and shows "Connection Lost. Disconnected". With
  Villager News installed this showed in one full client run of three. The test source set's
  `ConnectionCloseMixin` holds the network thread a second in that window while
  `SlowClose.during` runs, which `AddonSyncRefusalClientGameTest` does around its refused join.
- **A configuration that changes nothing must not reload.** A join whose active entries are the
  active set and whose other entries this client registered already, by archive digest, answers at
  once, with no conversion. A join that only registers dormant add-ons and leaves the active set as
  it is registers them and reloads nothing, and its leave reloads nothing either.
- **A server hands out every add-on it registered, the ones its world turns off included.**
  Fabric's registry sync names every entry the server registered, so a client lacking one is turned
  away, and the inactive entries are how a client gets those entries to keep dormant. A release
  server registers the Showcase and the Tour it carries, so its manifest always lists them, and
  `CarriedAddonsJoinClientGameTest` holds that such a join activates nothing. Decided here against
  leaving them unregistered on a dedicated server: the registries are built before the world's list
  is read, and a client carrying them already registers nothing for them.
- **A client without this mod is always refused**, with `mcaddon.join.needs_mod`, also by a server
  with no add-ons. `mcaddon:border_block` is registered in every process, so Fabric's registry sync
  of the 26 releases turns such a client away whatever the server holds, and would otherwise say
  only that Fabric API is missing.
- **A megabyte is a million bytes** on every screen: the join's sizes and limits (`AddonManifest`,
  256 MB an archive, 1000 MB a join, 512 MB kept free) and the downloads' (`DownloadProgress`).
- **The server's minute without a message counts only while archives are on their way.** A client
  holding every archive it asked for converts, activates and reloads, which sends nothing for as
  long as a large set takes. `Outgoing` waits on it then, the ten minute limit still holds, and a
  client that stops answering is dropped by the connection's read timeout, which the login's
  heartbeat and the configuration phase's keep-alive hold off for one that answers.

Tests: `RegistryGameTests` (adding after the freeze, on all four versions), `ActiveAddonsGameTests`
(an empty set and back), `ShapeGameTests` (copies that do and do not conflict),
`ServedArchivesGameTests` (a registered archive handed out dormant), `AddonSyncClientGameTest` (a
join, a leave and a second join against a dedicated server), and the unit tests `AddonManifestTest`,
`ReceivedArchivesTest`, `ArchivesTest` and `FunctionNamesTest`. Three more client game tests point
the server at another set through `clientgametest/Served`, which sets `mcaddon.served` to one of
the directories `installServedPack` writes beside `addons-served` and has the server prepare its
manifest again: `addons-reshaped` holds a later release of `sv` whose crate has a fourth state, and
`addons-other` the same content as the add-on `sw`.

- `AddonSyncRefusalClientGameTest` joins once to register `sv`, then joins a server handing out the
  reshaped copy and expects the disconnect screen naming the add-on, no world, and the installed set
  active. It fails without `AddonRegistry.conflict` in `AddonSession.activate`.
- `AddonSyncReloadClientGameTest` closes the connection from the server while the join's reload is
  on the screen, then again with the client in the world, and expects the installed set back both
  times. The second close fails when the leave is queued with `PlatformClient.schedule` from the
  disconnect event: the client drops its queued tasks as a play connection ends
  (`Minecraft.disconnect` calls `dropAllTasks` first), so the leave never runs.
- `AddonSyncTransferClientGameTest` has the server hand out `sw` instead of `sv` and `/transfer`
  the client back to itself, which to the client is a second server with another set. It records
  every activation through `ActiveAddons.onActivate` and expects the installed set once and then the
  second set. It fails when the play phase's disconnect does not end the visit. A server needs
  `accepts-transfers=true` (that spelling) in its properties to take a transfer.

## The add-on screen and pack settings

`client/screen/AddonsScreen` lists the installed and the active add-ons (`AddonEntry`, one per
`ConvertedPack`, active when the active set holds its converted directory). `AddonsScreen.of(parent)`
is the way in from the pause menu and Mod Menu, and `forNewWorld` and `forWorld` put an On/Off switch
over each row for Create World and Edit World; `AddonOptionsScreen`, Mod Menu's config screen,
opens from a button of its own; `register` puts the button on the pause menu through Fabric's `ScreenEvents`, in the
row of the lowest button, which it moves down a row. The three screens extend `ColumnScreen`, a
heading, a `ScrollingColumn` and a Done button that goes back to the parent. `register` also puts the
button beside the world list's search box, where a resize lays the list out again with its widgets
kept and Fabric raises `AFTER_INIT` again, so the button is moved and not added twice, and shows one
toast on the first title screen of a start when `ActiveAddons.installed()` has problems.
Outside a world, and on a server the client does not host, `of` shows the rows without switches: on a
server they read what the server plays and a line says so, and elsewhere a line over them says add-ons
are switched in Create World or Edit World. No Bedrock wording for that was found, so the lines are
this mod's own.

**Remove** is in an open row outside a world. It queues the entry (`PendingUpdates.remove`, a marker in
`.mcaddon/removing/`) with every entry of `PendingUpdates.removal`: one holding a pack of an entry
already taken, or a file of one kind of pack that the other kind links to through its manifest
dependencies and that nothing staying depends on. It drops an update waiting for one of them, and the
confirm screen names the other add-ons that go. The row then says it is removed at the next start and
offers **Keep** in Remove's place, which takes the markers of the same entries away again
(`PendingUpdates.keep`); a dropped update stays dropped. Each marker holds a JSON array of the
entries it was queued with, since `removal` is not symmetric (a file holding both kinds of pack takes
a separate half with it, and that half does not take the file), so Keep takes back the entries its
marker names and every entry whose marker names it. A marker holding nothing takes back what
`removal` gives now. A marker that cannot be written or taken
away is a toast. `PackDiscovery.scan` applies the markers before `BundledAddons.install`, moving the
entries to `.mcaddon/replaced/`. The entry is not moved while the game runs, because a pack folder is
read where it is and `ServedArchives` copies an installed archive from `addons/` for a joining client.

**In a single player world the client hosts, the pause menu's list switches that world's list.** `of`
reads the world's `WorldAddonList` (every installed add-on named, unnamed ones off) and writes each
switch into it at once, as Edit World does. Nothing is activated while the world runs, because the
registries and the data packs a world plays are chosen as it opens, so a yellow note over the rows
says a switch applies the next time the world opens. The rows are compared with `ActiveAddons.world()`,
the list the running world opened with: a row turned off that the world plays carries the removal
warning, and a row off whose pack holds a dimension the dimension warning. Beside Done is **Reopen
World**, active while the written list differs from the one the world opened with. It asks first on a
`ConfirmScreen` naming the add-ons the switches turn on and off and the Bedrock behavior for vanilla
where it changed, since leaving a world is not undone with Cancel. Decided here: it
reopens through the existing session machinery and nothing else. `PlatformClient.leaveWorld` saves and
leaves the world as the pause menu's own button does (`Minecraft.disconnectFromWorld`, which waits
for the integrated server to stop), and `PlatformClient.openWorld` opens the folder through the world
list's path, where `WorldOpenFlowsMixin` and `AddonSession.holdOpen` drop the leave the disconnect
noted, activate the list's set on the `settled` chain, reload the resources once and open the world.
Java's screens refusing a world (failed data packs, a backup question, an older version) only run the
`onCancel` `PlatformClient.openWorld` is given, so Reopen World's puts the installed set back and opens the
world list. A LAN guest is disconnected with the host, as with any leave.
`ReopenRefusedClientGameTest` reopens a world carrying a data pack whose biome does not decode,
counts one activation on the way to Java's failure screen, and presses Back onto the world list
with the installed set active. `InWorldAddonsClientGameTest` turns the
Vibrant Visuals Tour on from the pause menu of a world that names it off, reads the list written and
the tour still inactive, turns the test add-on off and on again reading the warning, presses Reopen
World, reads the question naming the tour, cancels it and stays in the world, then confirms and finds
the tour active and its guide book in the inventory. It saves the screen to
`inworld-screenshots/` in its run directory. The other client tests of these screens (Edit World,
Create World, the first-open list, the report and the settings) save theirs to `screen-pictures/`
through `ScreenPictures.save`, each at the window's GUI scale and at scale 1, as a large window lays
them out, for a person to look over.

Each add-on is one `AddonRow` widget: the pack's `pack.png` (a `DynamicTexture` per converted root,
loaded when first needed and released in `removed()`, with the game's `unknown_pack.png` as the
fallback), name and version over one truncated description line, a state label or an On/Off switch,
and two `IconButton`s laid over the row's right edge (gear for `PackSettingsScreen`, disabled with a
tooltip when no pack has settings; info for `AddonReportScreen`). With no switch the label is On or
Off on a server the client does not host, and outside a world On in new worlds or Off in new worlds
(`ConvertedPack.onInNewWorlds`), on a black label at the end of the description line, green for on
and grey for off, so it does not read as part of the description, and the name keeps its version, since a bare On or Off there named the set the title
screen holds and gave the player nothing to switch. A click on the row body, which a closed row's
tooltip offers, opens it to the full descriptions, the authors and a `Contains:` line naming the
kinds of pack; the screen keeps which roots are open and rebuilds, so the column learns the new
height. Each pack with its version and its modules with theirs are the first lines of the
Compatibility screen's Show details (`AddonEntry.packLines`), which a report a server sent has none of.
**A screen hands a click only to the first of its children under the pointer** (`getChildAt` in
`ContainerEventHandler.mouseClicked`), and the row is added before the buttons over it, so
`AddonRow.isMouseOver` answers false over their corner; otherwise the row takes their clicks. A test
presses these buttons with the pointer (`AddonRows.turn` and `click`), because `onPress` passes this
by. Java's Edit World fills a window 240 high with 6 pixels to spare, so `EditWorldScreenMixin`
shrinks the gap over Save and Cancel to nothing to make room for its button, and
`EditWorldAddonsClientGameTest` asks that every widget stays on the screen. The row
draws through `Painter.paint`, and the gear and info pictures are this mod's own
`textures/gui/*.png`, since Java ships no gear. The version-specific widget API is written for 26
and later only. `AddonReportScreen` shows a `report.Compatibility`; see "The compatibility report".

Under the rows, in every mode, is a framed `Card` with the drop hint and the Open the Add-Ons Folder
button, and a red one listing what `PackSet.problems()` holds for the addons folder: a heading, the
folder in grey through `McAddonPaths.shown` (the home folder as `~`), then a paragraph per problem
(`Card.Line.apart`, a little room before it), the name of the `addons/` entry it starts with in bold.
While there are problems, an `AlertLink` at the top of the list counts them and a click scrolls the
column to that card, which a small window shows only after scrolling. `ColumnScreen.wrap` breaks a line at a space or after a `/`, so a path
breaks between folders; a `Card` line in one style is wrapped that way, and a line mixing styles by
the game's splitter. The rows come first so a small window shows them without scrolling; the
first-open list puts its note and **Turn All On** over them. Every list with switches puts Bedrock
behaviour for vanilla between the rows and the install card.
A row Edit World or the in-world list turned off from the list the world plays carries a red line saying its
content is removed the next time the world opens (`RemovedAddons`). A row draws its warnings on a dark
band with a bar in each warning's colour, the advice over the rows is a `Card` of its own, and
`ColumnScreen` lays a dark band behind the whole column, so red, yellow and grey read over the bright
sky of a world behind the pause menu. An open row draws its details
where its summary line stood. The line naming Edit World is left out on a server the client does not
host. `PackIcons` loads and releases the pack icons of a screen.

`pack/PackSettings` holds the declared settings of the active set and three layers of values over
them: `WORLD` on a server, `TOLD` (what the server sent) and `CHOSEN` (the player's resource pack
choices) on a client. The statics are shared by both sides in one process, so each side needs
layers of its own. `PackManifest.Setting.with` brings any value inside its control, so
a value read from a file or a request is clamped the way a default is. `EntityQueries` asks
`PackSettings.onClient` on a client entity and `WORLD` on a server one; `World.getPackSettings`
reads `WORLD`. `server/WorldPackSettings` keeps `WORLD` in the `packSettings` section of
`AddonState`, takes a change through the `pack_settings` request only from an operator or the
single player host, raises `packSettingChange` and sends every player the values and whether they
may change them. `client/PlayerPackSettings` keeps `CHOSEN` in
`config/mcaddon-pack-settings.json` and redraws an open `PackSettingsScreen` when the server
answers; the screen asks again as it opens, so an operator made or unmade since the join is seen.
The screen reads and sets each value through the add-on's own declaration (`PackSettings.of(Setting)`
and `set(Setting, value)`), so a player's resource pack settings of an add-on that is not active
change and are kept for when it plays. Its world settings are greyed out with a line saying so while
the world does not play it, since the server refuses a setting no active pack declares. A world's
slider dragged with the pointer asks the server once, as it is let go.
`AddonListChoicesClientGameTest` changes a resource pack toggle of the Showcase on the title screen.

`PackSettingsClientGameTest` reaches the screen from the pause menu, moves every control with the
pointer (the wheel first brings it into the column's window), reads the world's values back through
the test pack's script and the player's through the client's Molang, and on a dedicated server
finds the world's controls greyed out for a player who is no operator and a request sent by hand
refused. While three other client game tests ran on the same desktop, its dedicated server half
stopped in four of its first runs with the render thread in `glfwSwapBuffers` until the server's
watchdog ended the run, and every later run of the same code passed: that is the compositor stall
described under the client game tests, which only a dedicated server's watchdog turns into a
failure.

## Installing a dropped add-on

Files dropped onto an `AddonsScreen` (every mode), the title screen or the world list
(`ScreenFileDropMixin`, at the head of `Screen.onFilesDrop`) go to `client/AddonInstall.drop`.
Decided with a second opinion between installing from the menus only and installing anywhere with
registration held back while a world is open; the second was taken, because a refused drop in the
pause menu throws away what the player asked for and buys nothing.

- **Read first, then ask.** `resource/DroppedAddon.read` runs on a thread of its own behind Java's
  `ProgressScreen`: each entry is read with `PackDiscovery.read`, under the name it will have in
  `addons/`, and given a verdict. `McAddonPaths.free` adds ` (2)` where an entry, or another file of
  the same drop, holds the name: before an archive's extension, and after a folder's whole name.
  `AddonDropScreen.confirm` lists each add-on, its packs, the verdict and its warnings, with Install
  and Cancel. Install names how many add-ons it installs or stages (`Install 1 Add-On`), reads Update
  when each of them is an update, and with none it is greyed out and the question says none of the
  files can be installed. A copy the drop leaves out names the version of the newer copy that
  installs. A card whose message names the file leaves out the title line, which would repeat it. Java's own screen asks before it reads; this one reads first so the question can say
  what each file does.
- **Verdicts.** `NEW` installs. `AFTER_RESTART` is a new add-on `AddonRegistry.conflict` finds
  redefining a registered object, copied into `addons/` only. `.mcworld`, `.mctemplate`, a file of
  any other kind and an archive with no pack are refused. A script module this mod lacks and a pack
  dependency neither installed, waiting nor among the drop's add-ons that install are warnings,
  because startup loads such a pack from `addons/` with the same problems reported. A refused add-on
  installs nothing, so its packs answer no dependency (`DroppedAddon.warned`).
- **What a drop is compared with is the files.** `pack/HeldAddons` reads every entry of `addons/`
  and every update waiting in `.mcaddon/pending/`, by their manifests, so an add-on copied in during
  this run counts at once (one installed in an open world, or one waiting for a restart). An entry
  queued for removal does not count. A dropped add-on sharing a header uuid with an entry is refused
  when it holds the same files (`Archives.contentSha256`: an archive's bytes, or a folder's paths and
  bytes) or a lower version of a shared pack, and checked the same way against a waiting update
  (`mcaddon.drop.refused.waiting`). Otherwise it is an `UPDATE`, a same version with other bytes
  included, since authors change packs without raising the version.
- **An update takes the place of every entry holding one of its packs**, and so it must hold every
  pack of those entries, and of a waiting update it supersedes, alone or with the other add-ons of
  the same drop. Decided here: one that
  does not is refused (`mcaddon.drop.refused.partial`). An entry is a file, so a resource pack
  `.mcpack` updating an installed `.mcaddon` would otherwise take its behaviour pack away, and placed
  beside it, startup's `newestCopies` ignores the whole older entry. An add-on installed as two
  `.mcpack` files and updated by one `.mcaddon` loses both files.
- **Of two copies of one add-on in a drop the newer is read**, the first of two of one version, and
  the other is refused as dropped twice, whatever order the files came in. Each add-on is weighed
  whole against the copies kept before it that share a pack with it (`DroppedAddon.twice`): it takes
  their place when it holds a higher version of a shared pack and a lower one of none, and is refused
  otherwise, so a copy higher in one pack and lower in another leaves the first kept. A copy refused for a
  reason of its own (older, partial) leaves the question, so the verdicts are worked out again until
  none changes: a whole update dropped beside a newer partial one installs.
- **An update never swaps live.** A block is never rebound, spawn and feature rules are Fabric biome
  modifications that would be added twice, and scripts keep the old copy. `pack/PendingUpdates`
  stages the updates of one drop together: each in a numbered folder beside a `.replaces` note, a JSON
  array naming the entries it replaces, so two updates of one file name never meet, all in one
  numbered folder of `.mcaddon/pending/`, and
  `PackDiscovery.scan` puts them in place, oldest first, before reading `addons/`, keeping the old
  entries in `.mcaddon/replaced/`. An entry an earlier update of the same start put in place is never
  retired by a later one. An update lying in `pending/` itself with a `<name>.replaces` note beside it,
  holding one name, is read too, and so is a numbered folder holding one update and its note. Staging
  supersedes every waiting update holding a pack of the same add-on, so the later of two drops goes
  in alone and each of its updates sharing a pack with a superseded one replaces that one's entries
  too. The staging is built in `.mcaddon/staging/` with a `.supersedes` note naming the updates it
  supersedes, and moved into `pending/` in one atomic move. Until that move every earlier update
  waits whole and none of the new ones does; from it on the superseded ones no longer count, and they
  and the note are deleted after it, or by the next `PendingUpdates.apply` where the game stopped in
  between. So a drop splitting one waiting update into two files is all queued or not at all. `apply`
  clears `staging/` and, once every update is in place, whatever else `pending/` holds.
- **Install.** `AddonInstall.install` stages the drop's updates in one `PendingUpdates.stage`, copies
  each other add-on (`DroppedAddon.install`), reads the new ones
  again from their copies and converts them with `AddonPacks.convertBeside`, whose function names
  cover the installed add-ons as well, sorted by `PackOrder` among the installed packs. A conversion
  that throws removes the copies. The packs are then handed to `AddonSession.install`.
- **Registration waits for no world.** A single player world's server reads the built-in registries
  from its own thread, so `AddonSession.install` queues the set and registers it on the `settled`
  chain only while the client holds no connection and no integrated server (the client tick, and the
  head of `holdOpen` and `play`, start it). `ActiveAddons.add` grows the installed set and plays it
  where the installed set is the one answering, else only registers it; the session then adds the
  add-on's feature and spawn rules and reports its function lines, and reloads the resources when it
  was played.
- **Per world.** Outside a world the outcome screen waits for the registration and reload. In a world
  it says the add-on loads once the world is left and offers **Turn on in this world**, which writes
  the world's list (read only as a world opens). Until it registers, the world's Add-Ons screen lists
  it (`AddonSession.waiting`) with a switch writing the same list. Its settings are greyed out until
  it registers, because `PackSettings` declares only the active set's settings. `AddonsScreen.installed` names a new add-on in the
  list being chosen: on in Create World, which plays every installed add-on, off in Edit World and
  the first-open list.
- **Servers.** A client connected to a server it does not host is refused at the drop
  (`mcaddon.drop.on_server`); its active set is the server's.
- **The screen.** `AddonDropScreen` puts each file in a `Card`: the add-on's `pack_icon.png`
  (`DroppedAddon.icon`, the resource pack's first), its title, a grey line naming its packs, and the
  verdict or outcome in `DroppedAddon.Verdict.colour()`: green installs, yellow waits for a restart,
  red is refused. An outcome's verdict is `AddonInstall.Result.became`, which is `REFUSED` where the
  install failed. A card is red for a refusal, and **Turn on in this world** sits in the card of the
  add-on it turns on, which leaves the card once pressed, the outcome line then saying to reopen the
  world. Where every add-on installed is an update, the heading, the question and the button say
  Update in place of Install. `AddonDropClientGameTest` reads the colours back through `Card.colourOf`.

**What could not be loaded is one sentence per file.** `PackDiscovery.read` never throws: a file
that is no archive Java can read, an archive or folder with no `manifest.json`, a `.mcworld`, a
`.mctemplate`, a world template inside an archive, an unreadable manifest and a missing pack or
script module each add a plain sentence to the problems, naming the file, and the log gets the cause
at `WARN` without a stack trace. `McAddon` logs every problem at `WARN`. `AddonsScreen` lists the
installed set's problems at the top, under the path of `addons/` and an **Open the Add-Ons Folder**
button (`Util.getPlatform().openPath`). `PackDiscovery.newestCopies` keeps one copy of an add-on per
header uuid at startup: the higher version, or the first by name of two of one version, and names
the other as ignored, so two copies never load under one namespace. A dropped newer version is an
`UPDATE` and replaces the older file at the next start. `PackDiscoveryTest` holds the copies.

`AddonDropClientGameTest` drops the second test add-on (built into
`run/clientGameTest/addons-dropped/` by `installClientTestPack`), a text file, an archive holding
nothing, a Bedrock world and a copy of the test add-on in a world, installs, turns it on, leaves and
reopens the world. It then drops a raised version of the test add-on and a second copy of the add-on
just installed on the title screen's list, and reads the broken web page and world that
`installClientTestPack` puts in `addons/` named there. It saves the screens it reads to
`drop-screenshots/` in its run directory. It puts the installed set back at the end, leaving the
second add-on registered and dormant, as a server visit does. `PendingUpdatesTest` holds the swap at
startup.

## Add-ons Bedbug carries

The jar carries the Bedbug Showcase and the Vibrant Visuals Tour. `bundleAddons` in
`gradle/mod.gradle.kts` runs `tools/showcase/build.py` and `tools/vvtour/build.py` into
`build/generated/bundled/mcaddon/bundled/` with an `index.txt`, and `processResources` takes that
folder. Both builders write a zip with fixed timestamps, so the digest changes only when the content
does. The release workflow still attaches both archives as separate downloads.

`pack/BundledAddons.install` runs at the head of `PackDiscovery.scan`, before `PendingUpdates.apply`.
It copies the archives out of the jar into `.mcaddon/bundled/` and reads their header uuids and
version from the zip without unpacking it. `config/mcaddon-bundled.json` records, per carried
archive, the entry of `addons/` it went to, its digest and its version. The record is outside
`.mcaddon/` because that folder is documented as safe to delete.

- No record: the archive is copied into `addons/`, unless an entry there already carries one of its
  header uuids (the player installed a release download), which is taken as the installed copy.
- A record whose entry is there, where the jar's digest differs and its version is the same or
  higher: the jar's copy is staged with `PendingUpdates.stage` to replace the entry, and the `apply`
  right after swaps it, as a dropped update is swapped at the next start.
- The record holds what the mod put there. An entry whose bytes differ from the record, or another
  entry holding the add-on where the recorded one is gone, is the player's own copy (a release
  download, dropped as an update): only a jar of a higher version than that copy replaces it, and
  the record keeps the mod's digest so the copy is told apart again next start. A waiting update of
  the add-on the player dropped, of the jar's version or higher, is not replaced either, and neither
  is an entry or a waiting update holding a pack the jar's copy does not, which replacing would take
  away. A folder the player installed is replaced by the archive under the folder's name with
  `.mcaddon` added, which the record then names.
- A record whose entry is gone with no other entry holding the add-on: the player deleted it.
  Nothing is done, ever.

A development run installs nothing unless `-Pbundled` (`-Dmcaddon.bundled=true`) asks for it, so
`verify.py` and the test runs count only the add-ons they put in place. The uuids are read in every
run.

**Off in new worlds is a property of the add-on.** `ConvertedPack.onInNewWorlds` is false for an
add-on whose header uuid the jar carries, whoever put the file in `addons/`. Chosen over a flag in
the install record because the record only knows what the mod copied. Three places read it:

- `WorldAddonList.defaults` (Create World's Add-Ons screen, and the fallback of
  `ServerPacksSourceMixin`, so a dedicated server's new or list-less world names them off).
- `WorldAddonList.withNewcomers` counts only add-ons that are on in new worlds, so a saved world
  is never held for the first-open screen because of them. Unnamed, they are off.
- `ActiveAddons.home`: what a client plays outside a world, the installed set less these add-ons.
  Create World loads its data packs from the active set as it opens, so a home set that matches what
  a new world plays lets it open with no reload. Holding `openFresh` until the defaults were active
  would cost a reload each time Create World opens. A saved world or a Create World choice that turns
  one on activates it through `holdOpen` or `WorldAddons.choose`, as any other set. `home()` is the
  installed set object itself while nothing is off, so `active() == installed()` checks still hold
  in the tests. `ActiveAddons.install` registers every installed add-on and then activates the home
  set, so playing one later registers nothing after the freeze, and a first start with only the two
  carried add-ons reloads nothing extra. `AddonWorldgen.register` reads the installed set for the same
  reason. `ActiveAddons.add` answers whether the active set changed, which it does not for one of
  these add-ons.

Such an add-on is registered and dormant for as long as nothing plays it, so from 26
`DormantBlockModelMixin` leaves out `ModelManager`'s "Missing model for variant" warning for a
dormant block's states, which every resource reload would log otherwise.

On a join, a server's world list has them off, so it serves them as inactive and the client keeps
its own copies dormant, with no activation and no reload (see "A configuration that changes nothing
must not reload").

`BundledAddonsTest` runs the install logic across simulated starts: the first start, a deleted copy,
a newer or a rebuilt copy, an older copy and a copy the player installed. `WorldAddonListTest`
holds the defaults and the newcomers. `BundledAddonsClientGameTest` runs `BundledAddons.install`
against the client's real `addons/`, registers the two add-ons the way a dropped add-on is
registered, and reads back that an older world opens unchanged with no question, that Create World
lists both Off and plays the Showcase once it is switched On, and that the world made has the
Showcase on and the Tour off. A real restart cannot happen inside a client game test, which is why
the restart cases are unit tests.

## Script developer tools

`/bedrock script` is `server.ScriptCommand`, over three classes in `script/`:

- **`ScriptDebugger`** speaks the protocol of Mojang's VS Code extension (github.com/Mojang/minecraft-debugger,
  `src/protocol-events.ts` and `src/session.ts`). `DebugConnection` frames it: eight hex digits of
  length, a newline, one line of JSON counted with its newline. Minecraft sends a `ProtocolEvent`
  (version 11, one plugin per script module uuid), the extension answers `protocol`, sets its
  breakpoints and sends `resume`; DAP requests arrive as `{"type":"request","request":{...}}` and
  are answered as `{"type":"response","request_seq":...,"body":...}`. A script is named by its path
  inside its pack's `scripts/` folder, which is what the extension's `generatedSourceRoot` produces.
  The answers come from Truffle's `com.oracle.truffle.api.debug`, which ships in `truffle-api`.
- **`ScriptProfiler`** is Truffle's `CPUSampler` from `org.graalvm.tools:profiler-tool`, written out
  as a Chrome `.cpuprofile` with the `$vscode.locations` the extension's capture handler reads.
- **`ScriptDiagnostics`** builds one `StatEvent2` per tick, sent live to an attached extension and
  written one per line under a `{"encoding":"utf8"}` header by a capture: the `.mcstats` replay
  format of the extension's `src/stats/replay-stats-provider.ts`.

Traps:

- **A suspended Truffle frame may only be read on the thread it stopped on.** The server thread
  stays inside the suspend callback and answers the requests the socket thread queues; the socket
  thread only answers what needs no frame. A closed socket lets the thread go.
- **An attach holds the scripts until the extension's `resume`**, as Bedrock does, through
  `ScriptDebugger.awaitConfiguration` in `ScriptHost.enter`. So does a breakpoint, so a client of
  the debugger in a test runs on a thread of its own.
- **The entry script is evaluated as a file-named source** (`Source.newBuilder("js", File)` with its
  content), so its URI is the same `file:///<uuid>/scripts/...` its imports get from the guest file
  system. Giving a literal source a `uri` instead broke the relative imports of the entry.

`ScriptToolGameTests` asserts all three: a profile naming `weighTheProbe` in `weigh.js` with as
many samples as its hit count and time deltas inside its span (the sampler's hit times are wall
clock milliseconds), a capture of one `StatEvent2` a tick under its header, and a socket client
that stops on the marked line of the test pack's `scripts/weigh.js` and reads the stack. Bedrock's command metadata lists no `watchdog` form, so
there is no `exportstats` to answer.

## Sentinel: spells, sounds, anger, suspicion and drying

`tp:sentinel` (and `tp:sentinel_stoic`, whose `anger_level` keeps its targets) carries one component
group per field in `tools/testpack/pack/behaviour/entities/sentinel.json`. `SentinelGameTests` reads
the world side and `SentinelSoundClientGameTest` hears the sounds. Where Mojang publishes nothing, this
is what was decided:

- **A sound a goal or a component names is a moment of the entity's own `sounds.json` entry**, played
  through `AddonEntity.makeNoise`. `sonic_boom`'s `charge_sound` and `attack_sound` default to nothing,
  so a boom naming neither is silent. `eat_mob_sound` plays as the mob is swallowed. `aggro_sound` plays
  as a defence starts and then about once every three seconds while it lasts ("occasionally" has no
  number).
- **`anger_level`**: the first `on_increase_sounds` entry whose Molang `condition` holds plays after a
  provocation is counted, and an entry with no condition always holds. When the count falls from the
  threshold to just under it and `remove_targets_below_angry_threshold` is true (the default), the
  entity drops its target.
- **A spell lasts `cast_duration`** (or until its last step is due when it states none) and a step
  later than that is never cast. `send_event` sends its event to the target, not to the caster. A
  `summon_entity` step places `num_entities_spawned` entities one `delay_per_summon` apart, on a
  circle of radius `size` or a line of length `size` towards the target. `summon_cap` counts entities of
  that type within `summon_cap_radius` of the caster, a radius of nothing counting 128 blocks.
  `entity_lifespan` ends a summoned entity through `AddonEntity.expire`. A spell's `weight` defaults to 0
  and `min_activation_range` to 1, as the schema says.
- **`behavior.sniff`** raises the anger count for every player inside `suspicion_radius_horizontal`
  and `suspicion_radius_vertical` when the sniff ends. **`behavior.dig`** delays its start while a
  vibration (`vibration_is_disturbance`) or a newly suspicious place (`suspicion_is_disturbance`)
  lies within `idle_time`.
- **`game_event_movement_tracking`** reads `emit_move` and `emit_swim` (default true) and `emit_flap`
  (default false) from the live component.
- **`annotation.break_door`** gives `break_time` (default 12 seconds) and `min_difficulty` (default
  `hard`) to the break door goal beside it in the same group or at the top. Java's own goal never takes
  under 240 ticks, so `DoorBreakingGoal` asks for the time itself.
- **`drying_out_timer`** counts out of water and rain, `total_time` defaults to 0, and a splash water
  bottle landing within Java's splash reach (`ProjectileMixin`) takes `water_bottle_refill_time` off
  the count. `recover_after_dried_out_event` fires on a refill or on rejoining water after the entity
  had dried out.
- **`burns_in_daylight`** is protected by an item in `protection_slot` (default `slot.armor.head`).
  `slot.armor.body` is Java's body slot from 1.21.
- Server game tests cannot hear sounds. A daylight burn is not asserted in a game test because the
  clock is shared with `anEntityUnderTheSkyWalksInUnderARoofOnlyAtNightOrInRain`; the test reads
  which slot protects instead.

## Connection rule sides

`enabled_directions` names the side of the block a fence, wall or pane reaches it on (Mojang does
not say which frame; this reading is decided here). `FenceConnectionMixin` answers it in
`connectsTo`, which gets the direction from the fence to the neighbour. `BarsConnectionMixin`
redirects the neighbour's `isFaceSturdy(side)` call inside a pane's `getStateForPlacement` and
`updateShape`, the only place a pane knows the side. `tp:pillar` carries the rule and
`aConnectionRuleNamesTheSidesNeighboursReach` reads fence, bars and wall back.

`only_fences` is answered in the same two places, with the fence, wall or pane asking as
`Connections.admits` the asker. Mojang's documentation says it admits every vanilla fence but the
nether brick one, which is Java's `minecraft:wooden_fences` tag; a wall and a pane are refused.
`tp:paling` carries it and `aConnectionRuleForFencesAdmitsOnlyWoodenFences` reads it back.

## Stair support

`minecraft:support` `stair` is `BlockComponents.Support.STAIR`, the support shape of a Java stair:
a half block slab and a quarter raised on one side. Mojang documents only the name. Decided here:
the quarter stands on the side `minecraft:cardinal_direction` names, as a Java stair placed by a
player facing that way stands; `minecraft:vertical_half` `top` turns it upside down; a block with
neither trait is raised to the north and stands on its slab. The shape answers Java's
`getBlockSupportShape`, so it decides what rests on each face and leaves the collision box alone.
`tp:step` carries it and `aStairSupportFollowsItsDirectionAndHalf` reads every face of its eight
states back.

## Block tints

A material instance's `tint_method` is `bedrock.behaviour.MaterialTint`, read once per load into
`BlockDefinition.faceTints` and each permutation's `tints`, which `tintsFor` lays over face by face as
the textures are. The converter gives every face of a tinted instance a Java `tintindex`, the method's
place in `MaterialTint.Method`, and writes a plain cube with a tint as its own element under
`minecraft:block/block`, since `cube` and `cube_all` carry no tint index. On the client
`PlatformRender.registerBlockTints` (26 and later) gives each block `AddonBlocks.tinted()` names one list of
Java's `BlockTintSource`s in that order, through Fabric's `BlockColorRegistry`, and the block's item
model names Java's defaults as its `tints`. A name Mojang does not list is reported. Decided here,
since Mojang says only that the methods read the biome's rain and temperature: `grass` is Java's
`BlockTintSources.grass()` (the biome blend of grass colours), `default_foliage` `foliage()`,
`dry_foliage` `dryFoliage()`, `water` `water()`, and `birch_foliage` and `evergreen_foliage` Java's
constant birch and spruce leaf colours, as Java tints those leaves. The item takes the grass block
item's grass tint (temperature 0.5, downfall 1) and constants for the rest: the three foliage
colours, Java's dry foliage default `#5c3c32` and the default water colour `#3f76e4`.

**`alpha_masked_tint` is Bedrock's tint mask** (FINDINGS-RE 53.3 and 95.4): `mix(t, t x tint, t.a)`
times the shade, at an alpha of one. It holds only with a format version of 1.21.120 or later, a
`tint_method` other than `none` and `render_method` `opaque`, as Mojang's block documentation and the
engine ask; otherwise the face is tinted whole. Decided here, since Java draws a face from one texture
and takes its layer from that texture's transparency: the face becomes two, as Java's grass block
side is (`AlphaMaskedTint`). An untinted `_tint_base`, the texture made opaque, and over it in a
copy of the element a tinted `_tint_mask`, the texture with its alpha cut at half, both with the
texture's `_n` and animation. Java and Sodium alone therefore draw the tint where the alpha is at
least half and the plain texture elsewhere. The mask's `_s` keeps the texture's own red, green and
alpha and writes the texture's alpha into its blue as `1 + round(63 a)`, the range labPBR reads as
porosity, so the mask gives up the texture's subsurface share. On an add-on block only (see "Marks only
an add-on carries"), `gbuffer_fragment.glsl` reads that blue at the texel itself (`texelFetch` at
level 0) and, for any blue from 1 to 64, writes
`t x mix(occlusion, tint, a)` at an alpha of one, which is Bedrock's mix with the terrain's occlusion
(`occlusion` from `gbuffer_vertex.glsl`) kept apart from the biome colour. A mask on a texture the
pack does not ship is reported and the face tinted whole. `AlphaMaskedTintClientGameTest` reads
`tp:sod` (clear, half alpha and opaque columns under a grass tint) in plains, and
`AlphaMaskedTintTest` the conditions and the copies. A holding permutation that states
`minecraft:material_instances` replaces the tints whole, as it replaces the instances
(`BlockDefinition.tintsFor`). A block item in the hand takes no mark, so it is drawn as Java draws it.

## Marks only an add-on carries

Bedbug writes two marks into the labPBR sidecars of an add-on's textures: a heightmap's edge form
as an `_n` blue under 255 (`TextureSet.normals`) and a tint mask as an `_s` blue from 1 to 64
(`AlphaMaskedTint`). A labPBR resource pack writes the same channels for the game's own blocks with
ambient occlusion and porosity, which hold any value, so no value in them is free. The pack reads the
marks only on an add-on block's terrain: `VibrantPack.follow` names every add-on block as
`block.10200` in the pack's `block.properties` (`ADDON_BLOCK` in `common.glsl`). Iris reads that file
only as it loads the pack, and a world opened later reuses the load, so when the list grows (a joined
server's add-ons, a dropped add-on) while Iris has the pack chosen, with a world open or not, it has
Iris load the pack again. A failed write is logged and tried again on the next activation. Decided here:
an entity's sidecars carry no mark the pack reads, because Iris (1.11.4) draws every submit under the
`entityId` of the entity that made it, so a vanilla item or armour piece an add-on entity wears would
read as the add-on's. The conversion therefore writes a heightmap as edge slopes only for a texture
`terrain_texture.json` names, and as labPBR heights (alpha over a flat normal) for any other, such as an
entity's, which the pack reads as heights; a block item in the hand takes no mark. `LabPbrPackClientGameTest` lays a resource pack with ambient
occlusion in its `_n` and porosity in its `_s` over the game's blocks and finds them drawn as without,
and `AddonMarkReloadClientGameTest` joins a server serving an add-on with the pack chosen and finds the
add-on's block among the ids Iris draws the world with.

## Block tags

A block's tags are its `minecraft:tags` list and every `tag:<name>` component, the form packs wrote
before that list; Mojang's schemas name only the list, and the Bedrock wiki's block tag page shows
the component. Both become Java block tags in the converted data pack, a bare name under
`minecraft:`, so a descriptor's `q.any_tag`, the block tag queries and a filter ask Java's tag.
`PackGameTests.aBlocksTagComponentsAreItsTags` reads `tp:pillar`'s two back.

## Vibrations, enchanting, climbing and neighbour changes

`minecraft:vibration_properties`, `minecraft:enchantment_power_transmitter` and
`minecraft:climbable` `can_climb` add the block to the Java tag that decides the same thing
(`occludes_vibration_signals`, `dampens_vibrations`, `enchantment_power_transmitter`, `climbable`),
written with its other tags. Java holds a sneaking player on every climbable block but scaffolding;
`ClimbHoldMixin` lets a player slide down a pack's block unless its `minecraft:climbable` sets
`can_hold_position_while_sneaking`, which Mojang defaults to false. `minecraft:neighbor_change`
runs a custom component's `onNeighborChanged` from `AddonBlock.updateShape`, the call Java makes on
a block when the state of the neighbour on one side changes, for the sides `neighbor_directions`
names (`all`, the default, is every side). Mojang does not say whether a neighbour update that
changes no state counts; here it does not. `minecraft:jukebox_playlist_source` is
`AddonBlocks.BEDROCK_ONLY`: Java's jukebox plays one disc. `tp:rime` carries all five and
`BlockComponentGameTests` reads them back.

## Recipe unlock context, priority and symmetry

Mojang's recipes write four unlock contexts: `AlwaysUnlocked`, `PlayerInWater`, `PlayerHasManyItems`
and `None`, and publish no rule for any of them. `RecipeDefinition.UnlockContext` gives each the
criterion Java's own recipe advancements use for the same recipes: the boats' `minecraft:enter_block`
on water (`blocks` from 26.3, `block` before) and the chest's `minecraft:inventory_changed` with ten
occupied slots. `None` is on Mojang's suspicious stews and writes no advancement, so the recipe crafts
and never enters the book. Any other context is reported.
`PackGameTests.aRecipeUnlockedByAGameEventWaitsForThatEvent` triggers each criterion.

`AlwaysUnlocked` adds a `minecraft:tick` criterion to the recipe's unlock advancement, which grants
the recipe on a player's first tick. Mojang publishes nothing on `priority`: the rule used is that a
lower number wins and a missing one is 0. The converter writes each recipe stating a priority other
than 0, or `assume_symmetry` false, to `mcaddon_recipe_rules.json` in the converted root, and
`RecipeRules` reads those of the active set. `RecipePriorityMixin` stable-sorts
`RecipeMap.getRecipesFor` (the one call every version's recipe lookup goes through) by priority, so
only recipes that already match are reordered.

`assume_symmetry` defaults to true, as Mojang's shaped recipe page says. Java's
`ShapedRecipePattern.matches` tries a pattern's mirror image first unless the pattern is
symmetrical, and holds no switch for it, so `RecipeRules.collect` finds the patterns of the recipes
stating false as the server starts and after every data reload, and `ShapedRecipeMirrorMixin`
refuses the mirrored try for those. The pattern is the place, because `RecipeManager.getRecipeFor`
asks a player's last recipe directly and passes `getRecipesFor` by. `tp:zig` and `tp:zag` are the
documentation's own pair, and `aRecipeNotAssumingSymmetryMatchesOnlyItsOwnHand` crafts both.

## Armour trims

**A Bedrock add-on cannot add a trim pattern or a trim material.** Bedrock's armour render
controllers draw `variable.trim_path`, which the engine fills from its own pattern and material
lists, and the item schemas carry no trim field. Mojang's answer in the Bedrock wiki's
blocks and items Q&A (`docs/meta/blocks-items-qna.md`, "Custom Armour Trims") is that expanding trims
is not on the roadmap. MCPE-171938 shows a pack's own template item trimming nothing. So the
converter writes no `trim_pattern` or `trim_material` entry, and a trim recipe whose template is the
pack's own item is left out and reported.

What a pack can do, and what each becomes:

- `JavaRecipes.smithingTrims`: from 26 a Java trim recipe names its pattern. A template
  `minecraft:<pattern>_armor_trim_smithing_template` gives that pattern, and the template tag
  `minecraft:trim_templates` (Mojang's own `smithing_armor_trim` names it) gives one recipe per
  pattern `PlatformLoot.trimPatterns()` ships, `<id>_<pattern>`. Java 26 has no `trim_templates` item tag.
- `writeItemTags` writes a Bedrock tag under the Java name `BedrockItemTags.javaName` gives, so a
  pack item tagged `minecraft:trimmable_armors` is in Java's `trimmable_armor` and takes the game's
  own trim recipes. Every other renamed tag (`minecraft:is_meat`, `minecraft:boat`) follows.
- `Textures.vanillaTrim`: a resource pack repainting a trim under `textures/trims/` is copied to
  Java's path in `assets/minecraft/` beside the pack's own copy. `<p>.png` is
  `trims/entity/humanoid/<p>`, `<p>_leggings.png` is `trims/entity/humanoid_leggings/<p>`, and
  `color_palettes/` and `items/` keep their names. The images are the same sizes and the same
  palette key in both editions, so before 26.3 the `armor_trims` atlas recolours the pack's pattern
  per material. From 26.3 there is no trim atlas: `PalettedTextureManager` colours a pattern through
  the palette its `.mcmeta` names and draws it from a slot of a palette texture. The palettes live
  under `textures/palettes/` (`trim_base`, `trim/<material>`), and a pattern copied there gets a
  `.mcmeta` naming `trim_base`, because a texture's metadata comes from the pack holding it.

`TrimGameTests` reads the tag and the expanded recipe back; `TrimClientGameTest` watches an armour
stand in a coast and iron trim and reads what its helmet was drawn over (`Submitted.mappings`, kept
from the frame's model submits): the coast and iron sprite before 26.3, and from 26.3 the paletted
slot of the coast pattern in iron's palette, with the pack's pattern and its `.mcmeta` read back.

## Walking goals

`tp:roamer` carries one group per walking field and `RoamGoalGameTests` reads each back. What Mojang
publishes nothing on, decided here:

- `move_towards_target` `within_radius` is how near the target must be for the walk to start, as in
  Java's goal: Mojang's iron golem states 32, the number Java's golem passes.
- `search_count` on `move_to_water`, `move_to_land` and `move_to_liquid` is that many random blocks
  of the search box for every tick since the last look (at most two), the first match taken. A count
  of nothing scans the whole box for the nearest, on Java's own interval; `tp:brute_parched` states
  it so its test is not left to chance. `move_to_liquid` starts only on the ground and out of every
  liquid, and its `material_type` is `any`, `water` or `lava` in any case.
- A walk to a block stops once inside its `goal_radius`. `target_selection_method` `random` picks
  evenly among every match in range. `target_block_filters` and `go_home`'s trigger filters ask about
  a block through the subject `block` (`Filter.Context.aboutBlock`), where `is_block` and
  `is_waterlogged` are answered.
- `move_to_random_block` picks a block evenly in a disc of `block_distance` at the entity's height and
  walks a 10 block leg at a time towards one further off. `move_to_village` walks to a bed, bell or job
  site picked evenly among those within 32 blocks of the nearest.
- `go_home` walks to `Home.position`, which `minecraft:home` saves as the `home_position`
  value where the entity stands as the component arrives. It starts at one in `interval` per goal
  check, plans again within `calculate_new_path_radius` of a path that falls short and raises
  `on_failed` when the new path ends where the last did. A trigger aimed at the block is reported.
- `move_around_target` puts "behind" on the way the target faces, evenly within the spread, and stays
  put inside the band.
- `follow_mob` with no `filters` leaves out players, squid, fish, tadpoles, dolphins and its own
  kind, picks evenly among the `preferred_actor_type` in range where there is one, and under
  `use_home_position_restriction` leaves out anything outside Java's home radius.
- `find_cover` starts for any entity under the open sky by day, burning or not, and takes any spot
  it can stand on that the sky cannot see; Java's walk out of the sun asks for fire and for a monster's
  liking of the dark, which an add-on entity has none of. It and `move_through_village`'s
  `only_at_night` tell day from night by the clock, as the shelter goals do.
- `flee_sun` is the same walk with no cooldown (`FindCoverGoal`). Mojang says only that it runs
  from direct sunlight to shade, and every vanilla entity declaring it also burns in daylight, so
  nothing says whether it waits for the fire. It starts unburnt and whatever the mob wears on its
  head. The Minecraft Wiki's skeleton, zombie and drowned pages say nothing Bedrock-specific about
  either: skeletons "seek out shelter during the day" and drowned on land by day "seek out nearby
  water or shade", with no fire or helmet named. A helmet is named only as stopping the burn, and
  only the Legacy Console Edition waited for the fire.

- `blocks_to_avoid` on any `minecraft:navigation.*` closes a node to the pathfinder where a listed
  block fills a cell of the mob's box there or is the block it would stand on. Mojang says only that
  the pathfinder avoids them; standing on the block counts so that the breeze's trapdoors and the
  goat's powder snow are both kept off. Java's level caches one path type per block for every mob,
  so `AvoidedBlockMixin` asks the list where the walk and swim evaluators work a type out for one
  mob, and `aPathNeverStepsOnABlockItsNavigationAvoids` reads it back. A mob needs to have landed
  for a ground navigator to plan at all, so the test lets its roamers fall first.

- A test of a random choice fails by construction when every draw goes the other way, so it
  takes enough draws to make that one run in tens of thousands.
  `aRandomBlockWalkTakesAnyMatchingBlockInRange` had eight roamers, one failed run in 256. It has
  sixteen and reads the walk each planned (`getPath().getTarget()`) rather than where it stands,
  so a crowd blocking the far block counts nothing against it.

**The game test world is dark.** `isBrightOutside` answered false there at a clock of 25020, so a test
about the day runs in the mod's own `mcaddon:gametest/daytime` environment, a `clock_time` of 1000,
and a goal asks the clock. The environment puts those tests in a batch of their own: a test in the
default batches that sets night, such as the sleep tests, otherwise turned the sky dark under them.
So every test that changes the clock or the weather runs in an environment that gives it a batch of
its own: `shelter` (the walk in under a roof), `sleep` (the three `NapperGameTests` that take turns
through `setupTicks`), `sleep_query` (`aSleepingMobReportsItIsSleeping`), `clear_sky` (the two rain
workers, also in turn) and `thunder`. `shelter`, `sleep` and `sleep_query` are a `clock_time` of 1000, which sets the
clock back as the batch ends and leaves the weather alone.

**The game test world has more than one biome.** On 26.3 the rain tests stood in a desert, where no
rain falls, so a test whose answer depends on the biome runs `fillbiome` over its area first.

**An experience orb may hold several.** Java merges a new orb into one of the same value whose id
matches its own modulo 40, so a test summing orbs reads `AbacusGameTests.experienceIn`, which counts
each orb's merged count as well.

**A sleeping player needs a bed.** `LivingEntity.tick` wakes a sleeper whose bed is gone, so a test
that calls `startSleeping` places one first (`NapperGameTests.bed`).
## Carrying blocks, laying, working and giving

`tp:keeper` carries one goal per group and `KeeperGoalGameTests` reads each back off the world.

- `minecraft:behavior.place_block` with `randomly_placeable_blocks` places a weighted draw among the
  entries whose `filter` the entity passes, in the entry's states, and needs nothing carried; with
  none it places the carried block, limited by `placeable_carried_blocks`. Mojang's copper golem
  turns into its statue this way. A filter's `block` subject is not answered, so an entry filter is
  asked of the entity alone.
- `minecraft:behavior.lay_egg`: Mojang publishes no rule for what "the default lay-egg animation"
  is, and the turtle's own clip reads `q.is_laying_egg` from the pack. Here it is Java's turtle
  digging: every five ticks while laying, the ground under the entity breaks into its particles
  and sound and the entity raises `ENTITY_ACTION`, which a sculk sensor hears. With
  `allow_laying_from_below` the entity also counts as arrived within the goal radius of the target
  block's middle, and walks to the target block itself where the spot above it cannot be reached.
- `minecraft:behavior.work` and `work_composter` count `active_time` and `goal_cooldown` in ticks,
  as Mojang's schema says (the villager's 250 is a twelve second shift). A shift of no ticks still
  arrives and raises `on_arrival`. Rain counts where it falls on the station. A worker that may not
  work in rain does not start while it falls there, and stops once it does unless no more of its
  shift is left than `work_in_rain_tolerance`. The cooldown starts as the goal stops and runs
  alongside the goal's own wait between station searches. The rain tests run in the mod's own
  `mcaddon:gametest/clear_sky` test environment, which puts them in a batch of their own, so the
  rain they set reaches no other test, and fill their area with plains.
- `minecraft:behavior.work_composter` visits the composter every `use_block_min` to `use_block_max`
  ticks (100 and 200), counted from arrival, up to `block_interaction_max` visits. Mojang publishes no
  rule for a visit, so it follows Java's `WorkAtComposter`: a ready composter is emptied first
  (`can_empty_composter`), then, below level 7 (`can_fill_composter`), wheat and beetroot seeds from the
  entity's `minecraft:inventory` go in, per kind only what is held beyond `min_item_count`, at most
  `items_per_use_max` a visit. Mojang's description says "excess seeds", which is why only those two
  items count. A visit with nothing to do still counts and raises `on_use_block`. An entity with no
  inventory fills nothing. `speed_multiplier` defaults to 0.5 for both work goals.
- A worker makes the work sound of Java's villager whose profession takes the station as its job
  site, every `sound_delay_min` to `sound_delay_max` ticks while it stands at the station. Mojang's
  villager files name no work sound, so this sound is decided here, and a `sound_delay_max` of
  nothing, the default, makes none.
- `throw_sound` on the two giving goals is a moment of the entity's `sounds.json` entry, `charge`
  where the pack names none, made as the item leaves the entity's hand.
- The sound tests hear through a player of their own, joined over a connection whose far end is a
  queue, and count only the sounds made within two blocks of their keeper, because the tests of a
  batch stand side by side.

## Searching, digging and garden raids

`minecraft:behavior.random_search_and_dig` is `entity/SearchAndDigGoal`. Mojang publishes the
fields and one-line descriptions. The rest is decided here:

- A spot is a place to stand whose ground is a target block, with no collision where the entity
  stands and a path that reaches it. It is drawn up to `find_valid_position_retries` times per look,
  within `search_range_xz` blocks either way and `search_range_y` up or down. Java's sniffer searches
  with `LandRandomPos.getPos(sniffer, 10, 7)`, the same numbers as Bedrock's defaults, so the ranges
  are read the way Java reads those.
- `on_searching_start` is raised when a spot is found and the walk begins. Arrival within
  `goal_radius` starts the dig and raises `on_digging_start`. The item is rolled
  `spawn_item_after_seconds` into the dig (no later than its end) and dropped `spawn_item_pos_offset`
  blocks ahead along the body's yaw. `on_item_found` is raised only when the table handed out an item.
- The search fails when the spot's ground stops being a target block or the path is lost. The dig
  fails when its ground stops being a target block. Either also fails when another goal takes over.
  `cooldown_range` starts when the goal ends, whatever the outcome.
- `target_dig_position_offset` (default 2.25) is the distance ahead of the entity's feet, along its
  body yaw, whose ground block is the one dug. It is asked every dig tick, so the dig fails when
  that ground is not a target block. The search still draws spots by their own ground. The test
  pack's groups state 0 where a test wants the dig at the entity's feet.

`minecraft:behavior.raid_garden` eats one crop per visit, `initial_eat_delay` seconds after
arriving. It looks for the next crop `eat_delay` seconds later. After `max_to_eat` crops (no limit
when 0 or less) it waits `full_delay` seconds. It walks into the crop's own block, as Bedrock's rabbit
does. Java's walk stops one block over the block it found, which for a crop is out of the goal
radius. Java searches from `blockPosition()`, which on farmland is the farmland, so `tp:digger`'s raid
groups state a `search_height` of 2 to see a crop at the feet.

`minecraft:behavior.inspect_bookshelf` looks at `search_count` places a tick (every place when 0) in
the order Java's `MoveToBlockGoal` tries them, and carries on from where it stopped on the next tick.

`DigGoalGameTests` covers all three with `tp:digger`, on a floor at height 12 that no other block
searching test reaches.

## Copies of Mojang's own entries

A pack that ships Mojang's `sounds.json`, attachables, fogs or player definition to change one entry
must not change the game's own mobs, armour, fog or hunger with the rest. `bedrock.MojangCopy` holds
a fingerprint of every version of each entry Mojang published in `bedrock-samples` (its history
starts at 1.19.30, September 2022), and an entry whose fingerprint is Mojang's is left to Java and
named under the answers of `/mcaddon entities`. A changed entry applies whole.

- **The table** is `src/main/resources/mcaddon/mojang_copies.tsv`, a line per kind and id with the
  fingerprints after it, written by `python3 tools/mojang/fingerprints.py`. Mojang's files are not
  committed, only the hashes. The script clones `bedrock-samples` with no blobs into
  `scratchpad/bedrock/bedrock-samples-history` and fetches only the files it reads (`--history`
  points it at another clone). Run it again when Mojang publishes a version. 428 ids, 879
  fingerprints as of 1.26.70.
- **A fingerprint** is the first 16 hex digits of the SHA-256 of the value's canonical form: keys
  sorted, numbers as the shortest plain decimal (`1.0` is `1`, `-0` is `0`), strings quoted with
  only `\` and `"` escaped. `MojangCopy.canonical` and the script's `canonical` must agree;
  `MojangCopyTest.aValueIsHashedAsTheGeneratorHashesIt` holds a value the script hashed, and
  `everyEntryOfMojangsCurrentFilesIsInTheTable` hashes the checked-out Mojang files through the
  mod's own reader when `scratchpad/bedrock/bedrock-samples` is there.
- **What is judged, per kind:**
  - `entity_sounds`: one mob's whole entry in `sounds.json` `entity_sounds.entities`, keyed as
    written. Only `AddonSounds.readVoices` (the voices of the game's own mobs) leaves copies out;
    a pack's own entity reads its entry as before. The `defaults` block is not part of it.
  - `attachable`: a file's whole `minecraft:attachable` body, by identifier. A copy is not read, so
    Java draws its own armour and held item for that item.
  - `player`: each field of the six components `PlayerDefinition` reads, as `<component> <field>`.
    Judged per field because Mojang's copy states every field and a pack usually changes one price;
    a field equal to Mojang's stays Java's, even where Java's own value differs from Mojang's (the
    exhaustion cap of 20 against Java's 40). Mojang publishes no rule for this; Bedrock reads the
    copy as its own file, so a field that matches changes nothing there.
  - `fog` and `biome_fog`: a vanilla biome (a client biome named without a namespace or under
    `minecraft:`) keeps Java's fog when both its entry's `fog_identifier` and the fog file it names
    are Mojang's for that biome. The fog file itself stays readable by `/fog`. A bare biome name in
    `biomes_client.json` is the game's own biome, as `collectionsNamed` already read it.
  - `lighting` and `atmospherics`: a file's whole settings body, by identifier. A copy is not read,
    so it paints no sky scattering and throws no End flash.
- **Tests** mark an entry written here as Mojang's with `MojangCopy.<kind>.markForTest`, because no
  test pack file may be Mojang's: `MojangCopyTest` (sounds, attachables, fog, lighting and
  atmospherics), `PlayerDefinitionTest.aFieldCopiedFromMojangsPlayerIsLeftToJava` and
  `MojangCopyGameTests`, which marks the test pack's `villager_v2` entry and reads the villager's
  voice back.

## Learning what Mojang does not publish

Where Mojang publishes nothing, behaviour is learnt in a clean room, as the README says: one agent
studies the owner's Bedrock client and writes a behaviour spec in its own words (formulas, constants,
units, order of steps) into `scratchpad/bedrock-re/FINDINGS-RE.md`, keeping raw material only under
`scratchpad/bedrock-re/raw/`. A different agent implements from that spec alone and never opens
`raw/`, disassembly or Bedrock's shader source; it asks the first agent through the parent session
when the spec is unclear. Neither side commits anything taken from the client. A rule implemented
this way names its source as read from the Bedrock client, with the client version.

## Releasing

A pushed `v*` tag runs `.github/workflows/release.yml`, which builds the jars, makes the GitHub release and then runs `tools/release/modrinth.py` to publish each jar to Modrinth and `tools/release/curseforge.py` to upload each jar to CurseForge (project 1876063, `bedbug`).
**Write the version's section of `CHANGELOG.md` before tagging.** The release takes its notes from that section (`tools/release/changelog.py`), on GitHub, on Modrinth and on CurseForge as the version's changelog, and the release fails when the section is missing. Write what a player sees change, grouped under headings, and leave out tests, tools and code structure unless they change what a player gets.
**`RELEASED` at the top of `release.yml` is the switch for which Minecraft versions a release builds, tests and publishes.** The `client-start` job starts a client of each of them and nothing is published when one fails. A new Minecraft version stays out of it while only release candidates exist; once Mojang releases it, set `deps.minecraft` to the release in its `gradle.properties`, add it to `RELEASED` and to the switched test steps of `release.yml`, and add it to the README and the Modrinth text. `modrinth.py` also skips any jar whose `deps.minecraft` names a snapshot, pre-release or release candidate, since Modrinth lists no game version for one.
**A release that touches rendering, lighting, colour grading, the sky, water or the shader pack is
tagged only after a capture.** Run `tools/capture/capture.py --against <the last release's capture>
--fetch-references` on 26.2, look at every picture, read the moves `against.md` marks, and tag only
when they look right. Keep the capture directory of each such release to compare the next one with.
**Run the pair gate as the step before tagging a rendering release, beside the capture.**
`python3 tools/capture/pair_gate.py --world scratchpad/release-capture/<last release>/world` shoots the
Java half of every pair that has a Bedrock picture under `scratchpad/pairs/*/bedrock/` in a copy of that
world, with no add-on and Mojang's own files, which takes about 45 minutes. An add-on pair (pair 22,
the fog pair add-on's own desert fog) is shot in a run of its own with its add-on installed, so the plain
pairs still show a game with no add-on. It compares each frame with the
Bedrock picture the baseline was measured against, found by the SHA-256 the baseline keeps with the pair
(the newest picture for a pair the baseline does not name), because pictures are copied between pair
folders and a copy of an older, differently framed picture is often the newest file. It compares each
frame with that picture, cut to Java's shape as `bedrock_pair.py compare` cuts it, and then compares each
pair's largest region difference with `tools/capture/pair_baseline.json` (Java less Bedrock per region and
channel, numbers only). It prints each pair as closer, same, further or FAILED and exits non-zero when one
grew by more than `--limit` (4) since the baseline, or stands more than `--drift` (6) over the best it has
reached against the same Bedrock picture. The baseline keeps that best (`best`) through every
`--update-baseline`, so steps of 2 or 3 a release that each pass add up to a failure; a new Bedrock
picture for a pair starts its best again. A pair that moved away from Bedrock on purpose, or one with a new Bedrock
picture, is accepted by running it again with `--update-baseline` (add `--only` to rewrite some pairs) and
committing the file. `--skip-shoot --out <run>` compares frames already shot. Pair 04 (`EXCLUDED` in
`pair_gate.py`) is shot for looking at and held to no number, because each edition places its own trees and
the frame measures trees, not light; pair 00-fov stays gated so a field of view change fails. Every pair
draws Java at Block Light Quality Standard (no point lights), since Bedrock on PC draws none at any setting;
pair 20p, which differed from 20 only by point lights, is gone.
Every pair draws Java at the qualities Bedrock's pictures were taken at, PC tier 3's Performance preset
(shadows Ultra, volumetric fog Medium, reflections High; FINDINGS-RE section 59.1), through
`pairs.JAVA_VIBRANT`.
Where the owner's Bedrock is at hand, also take the pairs with `tools/capture/bedrock_pair.py` (see its entry above) and look at
`side/`: a move toward Bedrock in `means.md` is what a rendering change is for.
The repository secret `MODRINTH_TOKEN` must hold a Modrinth token with the read-project, read-version, create-version and write-version scopes. The read scopes are needed while the project is a draft. `--dry-run` prints the requests without a token. The write-project scope is optional: with it, the release also syncs the project page.
**A release build fails while Modrinth's Maven answers 500.** Gradle resolves every companion mod from `api.modrinth.com/maven`, so an outage there fails the release before anything is published, naming a `.pom` it could not GET. Wait until that URL answers 200 several times in a row (it can come back in bursts) and rerun the failed job with `gh run rerun <id> --failed`; the tag stays.

**The store pages follow `docs/modrinth.md` and `docs/images/`.** Bedbug is on Modrinth (`bedbug`) and on CurseForge (project 1876063, Mods, MIT, Fabric API required and Iris optional as default relations, source `Mechazawa/bedbug` on GitHub). A release uploads the jars to both.

`tools/release/modrinth_page.py` syncs the Modrinth page. It sets the description to `docs/modrinth.md`. It makes the gallery match `docs/images/`: first the pictures the description links, in their order, then the others in the order of `CAPTIONS` in the script, with `hero.jpg` featured. It compares the bytes of each file with the raw file of each gallery entry, deletes the entries that match no file and then uploads the pictures that are not there, since Modrinth refuses an upload to a full gallery. The title and description of each picture are in `CAPTIONS` in the script, so a new picture needs an entry there. It changes no other field. Run it by hand with `MODRINTH_TOKEN` or `MODRINTH_PAT` (scope write-project) after a change to the description or to a picture. `--dry-run` reads the live page and prints the writes; a project that is not public needs the token for that. The last step of `release.yml` runs it, and logs a notice when the token has no write-project scope.

CurseForge publishes no API for the description or the gallery, so update that page by hand in the browser. Its description is `docs/curseforge.md` as Markdown in the editor's Markdown mode: the text of `docs/modrinth.md` with Iris linked on CurseForge, no download link to another site and the source link at the bottom, as CurseForge's moderation policy asks. Change both files together. Keep the gallery images in the same order as on Modrinth. CurseForge's media dialog opens a native file picker; overriding `HTMLInputElement.prototype.click` in the page catches the file input it makes, whose `files` can then be set to images fetched from `raw.githubusercontent.com`. The dialog takes several files at once and adds them at the end of the gallery in the order given. To delete a picture, send `mouseover` to its `.gallery-item-container` from a script, which shows its buttons, click its second button (the bin) and then the OK button of the dialog that opens; a card's checkbox does not change the page's selection when clicked from a script. The gallery also has a Reorder gallery button.
The repository secret `CURSEFORGE_TOKEN` holds a CurseForge API token from https://authors.curseforge.com/account/api-tokens. While it is not set, the CurseForge step logs a notice and uploads nothing, and the release goes on. `curseforge.py` looks up the game version ids by name at run time (the Minecraft version, Fabric, the `deps.java` Java version and both environments) and stops when CurseForge lists no entry for a Minecraft version yet; that version's upload then waits until CurseForge adds it. The upload API cannot list a project's files, so a rerun uploads every jar again. Its `--dry-run` sends nothing and prints placeholder ids beside the names they stand for.
**What a release carries and how it is signed.** The workflow gathers the jars, the three add-ons,
one CycloneDX SBOM per jar (`bedbug-<mod version>+<minecraft>.cdx.json`) and `SHA256SUMS` over all
of them into `dist/release/`, before anything is uploaded:

- `actions/attest-build-provenance` signs one SLSA build provenance attestation naming every file
  there, `SHA256SUMS` and the SBOMs included, so `gh attestation verify <file> --repo
  Mechazawa/bedbug` checks any one of them.
- `actions/attest` attests each jar's SBOM for that jar, one step per Minecraft version, each
  running only while its version is in `RELEASED`. A version added to `RELEASED` gets a step of its
  own beside the test steps; `gh attestation verify <jar> --predicate-type https://cyclonedx.org/bom`
  checks it.
- The SBOM is the CycloneDX Gradle plugin's `cyclonedxDirectBom` in `build.named.gradle.kts`, over
  Loom's resolvable `includeInternal` configuration: the libraries nested in the jar (GraalJS, ICU and
  the rest of `graalArtifacts`), and nothing the player installs. `failOnUnresolvedDependencies`
  fails the build where the document would leave one out.
- The job holds `contents: write`, `id-token: write` and `attestations: write`; the workflow's default
  is `contents: read`. Every action is pinned by commit SHA with its tag in a comment.

**Immutable releases are on for the repository** (`gh api repos/Mechazawa/bedbug/immutable-releases`
answers `enabled`, and `gh api -X PUT` on the same path turns them on). A published release takes no
new or changed asset and its tag cannot move, so the workflow makes the release as a draft with every
asset, then publishes it (`gh release create --draft`, then `gh release edit --draft=false`), as
GitHub's immutable releases page asks. A rerun finishes a draft an earlier run left and leaves a
published release alone. A release that went out wrong is fixed by a new version, never by editing
its assets. The README's "Verifying a download" and the same section of `docs/modrinth.md` and
`docs/curseforge.md` hold the commands a player runs.

**A release jar is reproducible.** One commit gives byte-identical jars for 26.1.2, 26.2, 26.3 and
26.4 whatever the checkout path, the umask, the Gradle home, the time, the JDK (Temurin 25 on CI and
OpenJDK 27 on Arch give the same bytes) and the Python and zlib versions: v1.8.9 built on Arch matched
all four jars of the CI release. What holds it there:

- `gradle/mod.gradle.kts` sets every `AbstractArchiveTask` to no file dates, a fixed entry order and
  fixed modes (644 for files, 755 for folders). Gradle 9 and Loom default to most of this already.
- The add-on archives the jar carries are written by `tools/testpack/build.py`'s `write_addon` with a
  fixed date and mode and sorted entries, and `bundleAddons` writes a fixed `index.txt`.
- Nothing in `fabric.mod.json` or `MANIFEST.MF` names a date, a path or a host: the manifest holds
  only tool versions, which the build files pin.
- `-Pmod.version` is the one input a release adds; a rebuild passes the same value.

The `reproducible` job of the Check workflow (suite `reproducible`, on by default) builds 26.2 from two
checkouts at different paths, the second with umask 077 and no daemon, both without the build cache,
and fails when the jars differ. A change that adds a date, a path, a random value or an unordered walk
to what goes into the jar fails there. To find what differs between two jars, `diffoscope` (in the
Arch and Debian archives) names the entry and the bytes; without it, `unzip -Z -T` lists the entries
with their dates and modes, and `cmp` of each entry after `unzip -d` finds the one that moved. The
README's "Rebuild a release" holds the commands a reader runs against a release's `SHA256SUMS`.

**Every dependency Gradle downloads is checked against `gradle/verification-metadata.xml`**, by sha256,
POM and module files included: the plugins, the libraries and companion mods of all six versions,
checkstyle, the CycloneDX plugin, the S3 build cache plugin the cluster runners' init script
(`/opt/ci/s3-build-cache.init.gradle.kts` in `homelab-gitops`) adds and the dependency graph plugin
the Dependency submission workflow adds. A download that matches no entry
fails the build with `Dependency verification failed` and names the artifact. Loom downloads Minecraft's
client and server jars itself and checks each against the SHA-1 Mojang's version manifest gives, and the artifacts Loom writes into its local repositories (`net.minecraft`
merged jars, `loom` mappings, `remapped.*` mods) are made on the machine and named in
`<trusted-artifacts>`. After any change to a dependency, a plugin, a `deps.*` property or the init
script, write the entries again and commit the file with the change:

```bash
cp ~/Projects/personal/homelab-gitops/images/arc-runner-gl/s3-build-cache.init.gradle.kts scratchpad/
rm -rf .gradle build versions/*/build
export GRADLE_USER_HOME=$PWD/scratchpad/gradle-home-fresh
./gradlew --no-build-cache --write-verification-metadata sha256 \
  $(for v in 26.1.2 26.2 26.3 26.4; do echo :$v:assemble :$v:cyclonedxDirectBom; done) \
  :26.2:checkstyleMain :26.2:checkstyleGametest :26.2:checkstyleTest :26.2:test :26.2:runGameTest
./gradlew --init-script scratchpad/s3-build-cache.init.gradle.kts --write-verification-metadata sha256 help
./gradlew --init-script scratchpad/dependency-graph.init.gradle --write-verification-metadata sha256 help
```

`scratchpad/dependency-graph.init.gradle` stands in for the init script `gradle/actions/dependency-submission`
applies in the Dependency submission workflow; its version is the action's default, 1.5.1 in
`gradle-actions.github-dependency-graph-gradle-plugin-apply.groovy` of the pinned action. When
Dependabot moves that action and the workflow then fails verification, write the new version here:

```groovy
initscript {
  repositories { maven { url = 'https://plugins.gradle.org/m2' } }
  dependencies { classpath 'org.gradle:github-dependency-graph-gradle-plugin:1.5.1' }
}
```

**Write them from empty caches**, as above: Loom resolves some artifacts only while its caches lack
what they make (the intermediary mappings of 1.20.1 and 1.21.1 among them), so a run in a seeded
checkout or a warm Gradle home leaves out what a CI runner then downloads and refuses. Delete
`scratchpad/gradle-home-fresh` afterwards. Gradle resolves every resolvable configuration of every project for this, so the dev runs' companion
mods and the game tests' classpaths are covered without running them, and it keeps the existing entries
and the trust rules. It adds entries and never removes them: to drop what no build uses any longer,
delete the `<components>` entries and write them again. Read the diff before committing; a changed
sum for a version already listed means the repository served other bytes, which is worth stopping for.
`--dependency-verification lenient` runs a build that reports failures without stopping.


## Primitive shapes

`world.primitiveShapesManager` adds `TextPrimitive`s, the one shape `@minecraft/server` 2.9.0 and
2.10.0 publish. The script side (`minecraft_server.js`) keeps each shape's fields and hands the whole
description to `script/surface/Shapes` (`bridge.shapes`) whenever one changes. `Shapes` counts
durations down and, at the end of every script tick, sends each player the shapes that player may
see as one `primitive_shapes` instruction (`bedrock/shape/ShownText`), only when the set differs
from the last one sent. A shape is for a player when `hiddenFrom` does not name them, `visibleTo`
names them or is empty while `defaultVisibleToAll` is true (the default), its dimension is none or
theirs and the entity it is attached to stands in their level. Text is built
per player through `script/RawMessage`, so a `translate` is read in the client's language and a `*`
score is the reader's. `client/render/PlayerShapes` draws the set from Fabric's
`LevelRenderEvents.COLLECT_SUBMITS`. `ShapesClientGameTest` reads it back through
`Submitted.shapes()` and the bystander's queue.

Mojang publishes the members and not these, so they are decided here:

- `maxShapes` is 1000. `addText` raises `PrimitiveShapeError` when the world holds that many, and
  when the shape is already added. A shape whose time ran out may be added again.
- `lineGapHeight` is in font pixels, the unit the text is laid out in, so it grows with `scale` as
  the text does. The plate covers the gaps.
- A shape is drawn the way Java draws a name tag: full brightness, a font pixel 0.025 blocks at a
  `scale` of 1, centred on its location, the lines of the text stacked and centred, and a plate one
  font pixel wider than the text all round. The default plate is Java's name tag plate, black at a
  quarter alpha. The default `color` is opaque white.
- `depthTest` false draws in Java's see-through text mode; true draws the text with polygon offset
  and the plate tested against depth.
- `useRotation` false faces the camera. True turns the text by yaw about Y, then pitch about X, then
  roll about Z, in degrees, with yaw 0 facing south and positive pitch tilting it down, as an entity's
  angles do. Seen from behind it is drawn turned half a circle so it reads the right way round;
  `backfaceVisible` and `textBackfaceVisible` false leave out the plate or the text from that side.
- With `maximumRenderDistance` unset a shape is drawn out to the client's render distance.
- Setting `timeLeft` starts the count down again from that many seconds, and `totalTimeLeft` is
  then that number. Undefined takes the duration away.
- `scale` outside -1000 to 1000 and a negative `maximumRenderDistance` raise
  `PropertyOutOfBoundsError`. `setText` raises `RawMessageError` for anything but a string or an
  object. No length limit is published, so none is applied.
- An attached shape's location is the offset from the entity's feet. While that entity is not in a
  player's level the shape is not sent to that player.

## Server sound definitions

A behaviour pack's `sounds/sound_definitions.json` holds `minecraft:server_sound_definitions`, an
array Mojang's beta schemas (`metadata/json_schemas/server/sound/beta/`) and the Bedrock wiki's
"Server Sound Definitions" page describe. It shares only its name with the resource pack's index.
`bedrock.behaviour.ServerSoundDefinition` reads it for every behaviour pack as the scripts start,
keyed by `sound_event_name` in lower case (the wiki says the name matches without case), a later
pack replacing an earlier one. `script.surface.Sounds` plays a script's sounds and hands the
definitions to `world.soundDefinitionRegistry`. Decided where nothing is published:

- **Only a definition gives a sound a length.** Mojang's `duration_info` is "server-authoritative
  duration metadata" and the wiki says without it the game does not know when the sound ends, so no
  Ogg file is measured. Vanilla ships no server definitions and a definition must name a namespaced
  event, so Java's own sounds carry none either, and a dedicated server needs no client assets.
- **The clock lives in the script runtime.** `SoundClock` in `minecraft_server.js` counts a
  `game_time` length in server ticks, twenty to the second, so it stops while the server stops, and a
  `real_time` length on the wall clock. `getPlaybackPosition` stops at the length.
- **`broadcast_range` replaces Java's reach** for a sound a dimension plays: every player in the
  dimension within that distance across (height left out) and no more chunks away than the server's
  view distance hears it. Without one, Java's own reach (`SoundEvent.getRange`) decides, as
  `Level.playSound` does.
- **`soundCompleted` fires only for a length that ran out**, on the first script tick at or past it
  (`completeSounds`), as Microsoft's page for the event says ("a sound thats declared duration
  elapsed"). A stopped sound raises nothing and its `isActive` is false from the stop on.
- **`stop` reaches the players the sound was sent to.** Each play hands back their ids. A client
  running this mod stops that one sound (see "Sound instance controls"). Any other client is sent
  Java's stop packet for the event under `SoundSource.NEUTRAL`, which is what a script's sounds play
  under. Java's client stops by name and source, so every copy of the event on that client stops,
  also one another instance played.
- **A filter** (`getDefinitions`) asks every field it states. A list holds when one of its words is
  among the definition's, without case. A length bound refuses a definition stating no length.

`ScriptGameTests.aScriptReadsTheServerSoundDefinitions`, `aSoundWithADurationRunsOutOnTheServerClock`,
`aStoppedSoundStopsOnItsClientsAndNeverCompletes` and `aBroadcastSoundCarriesOnlyAsFarAsItsDefinitionSays`
read the test pack's three definitions back. `KeeperGoalGameTests.Listener` records the stop packets
a player is sent.

## World clocks

`script/surface/Clocks` (`bridge.clocks`) holds every clock a script sees: Java's own, one per
entry of the `minecraft:world_clock` registry (`minecraft:overworld`, `minecraft:the_end`), and the
clocks a script registers. Bedrock's command metadata lists only `minecraft:overworld`. A name with
no namespace is read in `minecraft:`. Before 26 Java has no clocks, and every clock member is
reported. Mojang publishes the members and their one line each, so these are decided here:

- **Java's clocks are Java's.** `time` is Java's total ticks, held to the int32 range, and setting
  it, pausing it or moving it to a marker goes through Java's `ServerClockManager`, so the day cycle
  follows. Their markers are the ones Java's timelines declare for them, `minecraft:noon` and the
  rest, with the markers a script adds kept beside them.
- **A script's clock is this mod's own.** Java's clock registry is frozen data, so a registered
  clock is kept in `Clocks` and moves one tick on every server tick while it is not paused. Its time
  and whether it is paused are saved in the `worldClocks` section of `AddonState`, and a clock
  registered again in a later run starts from them. Markers are not saved: the registration states
  them on every start, and a marker added later lasts until the server stops.
- **What raises an event.** A change of time raises `worldClockOnTimeModified` and then
  `worldClockOnTimeMarker` for each marker that happens exactly at the new time. A clock set past a
  marker does not pass it. A tick raises `worldClockOnTimeMarker` for each time the clock passes a
  marker, a repeating marker once per repeat. A change to the time the clock already shows raises
  nothing. Every change Java makes to its own clocks outside its tick goes through
  `ServerClockManager.modifyClock`, which `ServerClockManagerMixin` hands to `Clocks.javaChanged`, so
  `/time set`, a script, waking from sleep and a game test environment are heard alike. The after
  events are raised at the script tick, at the end of the server tick.
- **Moving to a marker.** `set` puts the clock at the marker's `time`. `skipTo` puts it at the
  marker's next time after the clock's own, or at the marker's `time` when the marker does not
  happen again inside the clock's range. `rewindTo` puts it at the marker's last time at or before
  the clock's own, and throws `WorldClockRewindError` when the marker has not happened yet. A
  `period` of nothing happens once.
- **The restart.** A clock at 2147483647 that would move on asks `worldClockOnRestart` first.
  `cancel` holds it there for that tick, and it asks again on the next. `newTime` is truncated and
  held to the clock's range, and the restart is a change of time. On one of Java's clocks the
  restart sets Java's clock.
- **Names.** A clock and a marker name is `namespace:path` of letters, digits, `_`, `.` and `-`,
  the path also `/`. `registerClock` refuses a bad name, a `minecraft:` name, a name already in use
  and a bad marker with `WorldClockRegistrationError`, and refuses outside the startup event with
  `WorldClockInvalidRegistryError`. `addTimeMarker` refuses a bad, a repeated or a `minecraft:`
  name and a time or period outside 0 to 2147483647 with `WorldClockAddTimeMarkerError`. A
  `minecraft:` marker cannot be removed. `WorldClockReloadNewWorldClockError` and
  `WorldClockReloadTimeMarkerError` are never thrown, because this mod does not run the scripts
  again on `/reload`.

`WorldClockGameTests` reads the test pack's `tp:tide`, `tp:dial` and `tp:brink`
(`tools/testpack/pack/behaviour/scripts/clock.js`) and the overworld's clock, the last in the
`mcaddon:gametest/world_clock` environment, a batch of its own.

## Sound instance controls

`SoundInstance.fade`, `pause`, `resume`, `seekTo`, `setPitch` and `setVolume` act on one playing
sound. Java's sound packet names no instance, so `script.surface.Sounds` sends a client running this
mod each script sound as a `script_sound` instruction carrying the instance's id, and each control
as another instruction naming that id. `client.PlayerSounds` plays the sound as a `ScriptSound`, a
tickable sound the engine reads the volume and pitch of every tick, and pauses, resumes and moves its
OpenAL source on the sound thread through `SoundEngineAccessor`. A client without this mod gets
Java's own sound packet and hears no control but a stop. Mojang publishes the bounds and nothing
more, so these are decided here:

- **A value outside a control's bounds throws `ArgumentOutOfBoundsError`**, with the bounds the
  bindings state and the index of the argument. `seekTo` past a sound's declared duration names that
  duration as its upper bound. `fade` has no upper bound on either argument.
- **The multipliers apply to the variant's own volume and pitch**, drawn once as the variant is
  picked. `playSound`'s `volume` and `pitch` are the first multipliers. Java's engine holds a gain at
  full volume, so a volume over the variant's full loudness sounds no louder; the range is the one
  the sound started with. The pitch is not held to Java's half to double (`SoundEngineMixin`).
- **A fade is a straight line** of the volume multiplier from where it stands to the target, over
  the seconds given, counted in client ticks, which a script pause does not stop. `setVolume` ends a
  fade, and a later fade starts from where the last one reached.
- **A pause holds the server clock** of a sound with a declared duration, so a paused sound cannot
  raise `soundCompleted` until it resumes and runs out. `seekTo` moves that clock to the second
  given. A control on a stopped sound sends nothing; a stopped sound stays stopped.
- **A seek on the client** sets the source's `AL_SEC_OFFSET` once its buffer is attached. A second
  past the end of the file stops the sound, as it has played out. A streamed sound
  (`"stream": true`) does not seek, because its source holds only the next few seconds of the file.
- **The end of a game pause** unpauses every sound, and the next client tick pauses again any sound
  the script paused.

`SoundInstanceGameTests` reads the bounds, the paused clock and the moved clock back through the
test pack's `sounds.js`. `SoundInstanceClientGameTest` plays `tp:hum`, a four second tone, and reads
the gain, the pitch, the state and the offset of its OpenAL source after each control.

## Script and entity details worth knowing

- Every callback `system.run`, `runTimeout` and `runInterval` queued runs once it is due, in insertion order, however long the others took. Microsoft Learn's `System` page gives a time slice to `runJob` alone ("The generator will be given a time slice each tick"), so the slice (`ScriptBridge.JOB_SLICE_NANOS`, 5 ms for every pack's jobs together) starts after the runs and counts the jobs only. A slice shared with the runs let an every-tick interval registered at startup take it each tick, and every timeout queued after it never ran: Villager News removes the vanilla wandering trader it replaces two ticks later through `runTimeout`, and in a busy village world the trader stayed, hidden by the pack's scale-0 animation and drinking milk out loud. `ScriptGameTests.aTimeoutRunsOnItsTickBehindASlowInterval` queues a timeout behind an interval that runs 8 ms. A test sequence of `@minecraft/server-gametest` is pumped every tick in the same way.
- A script reads an add-on entity's components from the live set, the top level and the groups that are on, as Bedrock does: `EntityMembers.packComponent` answers `EntityComponents.live` and `packComponents` answers `EntityComponents.names`, so `EntityInventoryComponent.containerType` and every `DeclaredComponent` field follow a group. `Containers.ofEntity` hands a script the entity's own slots (`Stock.slots`), siphoned or not. `ScriptGameTests.aScriptReadsAComponentAGroupBrought` holds it.
- `minecraft:out_of_control` is one of the markers, so every path that changes the live set (an event, a chunk load, a bucket) publishes it through `publishMarkers`. `BehaviourGameTests.anEntityLetOutOfABucketIsStillOutOfControl` holds it.

- An entity removed for good (killed or discarded, never a player) is forgotten from `AddonState` at the end of the tick it went in, unless an entity with its uuid is in a level again by then, so a converted mob still reads the store of the one it was. A game test that stands in for a chunk unload calls `remove(RemovalReason.UNLOADED_TO_CHUNK)`, not `discard()`. As the server starts, an entity whose stored properties are all flags `AddonEntity.republishes` names is dropped, since loading writes them again; a world played with a pack that spawns and removes entities all day once held a million such entries, 225 MB, which took tens of seconds to write on every save and on leaving the world.
- `minecraft:entity_spawned` runs once per entity: `AddonState.firstAnnouncement` records it, and `ServerHooks.announce` raises it from the load event.
- The sensors are `entity/Sensors`, an object each add-on entity holds (`sensors()`): it runs them every `Sensors.INTERVAL_TICKS` and keeps their state (subsensor cooldowns, timer and scheduler deadlines, the drying count and the spent `single_use` keys). A subsensor's cooldown starts when it fires, not when it looks and finds nothing.
- What the sensors keep across a save was measured on Bedrock Dedicated Server 1.26.52 with a pack of 30 second sensors, saved 15 seconds in by a restart and by a chunk unloaded through `tickingarea`. A `minecraft:timer` deadline is level game time: it fired 16 seconds after a restart, and one that ran out while its chunk was unloaded fired as the chunk loaded. The `minecraft:drying_out_timer` count is kept and counts only while loaded. A fired timer that does not loop stays fired. An `entity_sensor` subsensor's cooldown and the `minecraft:angry` duration start over. So `Sensors.writeTo` files the timer deadline (`timer_due`, game time) and the drying count (`dry_ticks`); the cooldowns and `Angry`'s calm deadline count the entity's age and are not filed. The scheduler was not measured.
- `weather_at_position` reads `Level.precipitationAt`, which needs sky above the entity. A game test places its entity above the test box, whose ceiling shelters everything inside it.
- A sound definition's `min_distance` is the OpenAL reference distance of the source it plays on. Java's channel sets the linear distance model with a reference distance of 0 and the attenuation distance as the greatest, so `SoundEngineMixin` sets the reference after Java's setup: full volume within `min_distance`, a linear fade to the greatest distance, which is the Bedrock wiki's reading ("the distance from the sound source after which sound volume is attenuated", default 0). Mojang publishes nothing on a `min_distance` at or past the greatest distance; the wiki says such a sound stays at full volume as far as it carries, so the reference is held 1/16 block inside it, because the unclamped linear model turns the fade round past that point. `AddonSounds.readRanges` reads the values from the active packs' `sound_definitions.json` as a set activates. `SoundRangeClientGameTest` reads the source back.
- A `sounds.json` moment states its own `volume` and `pitch` (`EntitySounds.momentVolume`, `momentPitch`). An empty `sound` silences the moment for add-on entities too.
- Bedrock effect ids differ from Java's in `NameMap.EFFECTS`; `PlatformMobs.addEffect`, `hasEffect` and `removeEffect` translate, and a script sees Bedrock's id.
- A script's `playSound` resolves a name through `BedrockSoundNames.played`: the id as written, then the pack's own definitions, then Bedrock's name (`mob.x.y` falls back to `entity.x.y`). While several add-ons ship a script the bridge has no namespace, so the pack's own definitions are skipped.
- The census scripts need `scratchpad/bedrock` in the worktree and run without `python -I`, because they import each other.
- A script's `addRider` asks only the vehicle (`Rides.hasRoom`) and then seats the rider by force, as `/ride` does. Java's own boarding refuses a rider for three seconds after it last got off, and Villager News takes each new villager off its vehicle, seats it on an entity of its own and puts it back in one tick. `ScriptGameTests.aScriptMovesAPigFromOneMinecartToAnotherAtOnce` holds it.
- A script's `teleport` of a rider onto the spot where it already is keeps it seated and only turns it; Java's teleport always ends a ride. Mojang publishes nothing on a rider's script teleport. Villager News holds a speaking villager still by teleporting it onto its own position every tick, also while it sits in a minecart, and its minecart chatter needs the villager to stay in. A teleport anywhere else still ends the ride, as Bedrock's `/tp` does. `ScriptGameTests.aScriptHoldingARiderInPlaceLeavesItSeated` holds it.

## Script errors

Every error class `@minecraft/server` publishes with data carries it: a `reason`, a book error's
`pageIndex`, an invalid entity error's `id` and `type`, an invalid item stack error's `itemType`.
Where the bridge throws them:

- **An entity that has gone.** The members Mojang's type definitions mark as throwing
  `InvalidEntityError` (56 on `Entity`, 5 on `Player`) are wrapped by `throwsWhenGone`, which asks
  `entityExists` first: the entity is in no loaded level and in no pending spawn. A dead mob still
  lying there exists. `isValid` keeps its own answer, which also asks whether the entity is alive.
  The entity's type is kept from when its wrapper was made, so the error names it once it has gone.
  Fabric's unload event fires after the level has dropped the entity from its index, so
  `ScriptBridge.whileLeaving` holds it while `beforeEvents.entityRemove` runs, when Bedrock still
  counts it valid.
- **A book.** The limits are the ones Mojang's documentation states: 256 characters a page (a raw
  message counted as its JSON), 50 pages, 16 characters of title. `setPageContent` and `insertPage`
  past the end fill the gap with empty pages, as documented; `removePage` past the end does nothing.
- **Names.** A custom command, a command enum, a block or item custom component and a script event
  id need a namespace, and may not use `minecraft` (`NamespaceNameError`). The aim assist ids need a
  namespace only, since Mojang names none disallowed there.
- **The command registry.** `AlreadyRegistered` for a name registered twice, `EnumDependencyMissing`
  for an `Enum` parameter whose name no enum registered before it carries, and `RegistryInvalid`
  outside the startup event. `NamespaceMismatch` and `ParameterLimit` are never thrown: Mojang
  publishes no parameter limit, and every pack shares one copy of the module, so a registration
  cannot be told apart by add-on there.
- `ContainerRulesError`, `CustomComponentNameError` and `InvalidItemStackError` are built with their
  data and thrown nowhere, since nothing behind them exists here: container rules are not read, and
  an item stack is never invalid.

`ScriptGameTests.anErrorCarriesWhatBedrockPutsOnIt` reads each back through `tp:errors`.

## Simulated players

`Test.spawnSimulatedPlayer` joins a `ServerPlayer` through a connection whose far end is an
`EmbeddedChannel`, the way Mojang's mock players join, and `script/surface/SimulatedPlayers` drives
it once per script tick. A server player moves only on its client's word, so the tick sets the inputs
a client would send (`xxa`, `zza`, jumping, sprinting) and calls `doTick`, which runs Java's own player
movement over them. Mojang publishes the members and their one line each. Decided here:

- `speed` scales the walking input, so 1 is a walking pace. `move` walks along the test's axes and
  `moveRelative` along the player's facing until `stopMoving`; `moveToLocation` and `moveToBlock`
  walk a straight line and stop within a quarter block.
- `breakBlock` starts breaking and sends the finish once the block's destroy progress over the ticks
  spent reaches one, as a client does. "Solid" is `isSolidRender`.
- `useItem` puts a copy of the stack in the main hand for the use and puts the hand back, which is
  what "does not consume the item" asks.
- A look with no duration is `Instant`. `Continuous` follows the target every tick and `UntilMove`
  until the next move order.
- `swim` sprints while in water, which is when Java swims. `chat` broadcasts the line as the
  player's chat.
- The players leave when the test settles and when the scripts stop.
- `navigate*` plans with Java's `GroundPathNavigation` on a throwaway `PathfinderMob` that is never
  added to the level, sized to the standing player and given a follow range of the target's distance
  plus 16 blocks, so the search may go round an obstacle. The doors stay shut to it. The player faces
  along the path, passes a node within Java's waypoint distance for its width, jumps to a node above
  its step height and ends the walk on `PathNavigation.doStuckDetection`'s rule, which for a player
  at its usual movement speed is under a quarter block of progress in 100 ticks. A location or a block is reached within a
  quarter block across. `navigateToEntity` plans with a reach of one block, stands still within one
  block of the entity, plans again once the entity has moved a block from the path's target, and
  only ends on another order. `navigateToLocations` plans each leg as the last one ends. A player
  off the ground plans nothing, as the documentation says. `getPath` lists the path's nodes as
  block locations relative to the test, as every other location of the class is.
  `ScriptGameTests.aSimulatedPlayerNavigatesRoundAWall` runs the test pack's `tp:navigating`.
- `startBuild` and `stopBuild` stay reported: Java has nothing like Bedrock's build mode.

`ScriptGameTests.aSimulatedPlayerDoesWhatItsTestAsks` runs the test pack's `tp:simulated`.

## Crafting, the cursor and the recipe components

`server/MenuEvents` raises `playerCraftRecipe`, `playerCursorItemGrab` and `playerCursorItemRelease`
from the server's handling of a click (`MenuClickMixin` on `AbstractContainerMenu.clicked` and the
shift click loop in `doClick`, `CraftTakeMixin` on the `onTake` of a result). `server/RecipeMenu` is
an open menu that crafts by recipe, and `script/surface/Recipes` answers the two block components
through it. `CraftGameTests` clicks menus as a mock player and reads `craft.js`'s tags back. Mojang
publishes one line per member, so these are decided here:

- **A recipe is crafted** in the player's own two by two grid, a crafting table, a stonecutter and a
  smithing table, the menus that craft by a recipe type a pack can write. A furnace's output is
  smelted by the block, a trade is not a recipe, and Java's loom, cartography table, grindstone and
  anvil have no recipes, so taking from those raises nothing. The crafter crafts with no player.
- **One event per craft.** A click, a hotbar key and a drop key on the result each take one craft.
  A shift click crafts again for every step of Java's loop, so it raises one event per result, each
  carrying one craft's stack, and puts nothing on the cursor. `block` is the table, the stonecutter
  (Bedrock's `minecraft:stonecutter_block`) or the smithing table, and undefined for the grid. An
  event with no block passes no `blockFilter`.
- **The cursor is compared across one click.** The same item grown on the cursor is a grab of the
  difference and the same item shrunk a release of it, so a right click taking half a stack grabs
  that half and one putting down a single item releases one. Any other change releases what the
  cursor held and grabs what it holds now, so a swap of the cursor and a slot is a release and then
  a grab. A drag over several slots is one release of what it laid down. A click outside the menu
  drops the stack into the world, which is no container, and raises nothing; neither do a shift
  click, a hotbar key or a menu closed with an item on the cursor. A crafted result taken onto the
  cursor is a craft and then a grab. A cursor whose stack changed only its contents, as a bundle
  does, raises nothing.
- **The creative inventory screen raises none of these.** Java's client runs it and tells the
  server only which slots it set. A creative player in any other menu is heard as anyone is.
- The three events are delivered once the tick is done, as Bedrock delivers an after event.
- **`minecraft:recipe_crafting`** is carried by a crafting table, a stonecutter and a smithing
  table. `players` is everyone with that block's menu open, and a `RecipeCraftingContext` is one
  player's open menu there, named by its container id, so it is invalid once that menu closes and a
  menu opened again is a new context. The grid has no block, so it has no context. The input slots
  are the grid's nine, the stonecutter's one and the smithing table's three, in the menu's order.
  `validRecipes` is every recipe a stonecutter offers for its input, and the one recipe Java would
  craft from a crafting table's or a smithing table's inputs. `setSelectedRecipe` picks a
  stonecutter's recipe as its button does; at the other two it accepts that one recipe and changes
  nothing. Any other id throws `InvalidRecipeError`, a member of an invalid context `EngineError`.
- **`minecraft:recipe_processing`** is the crafter's: nine input slots, `getOutputItem` is what the
  crafter would make from its inputs when powered, and a slot holding an item cannot be disabled,
  as in Java's crafter screen, so `setInputSlotEnabled(slot, false)` leaves it enabled.

## Script events Java has no moment for

- **`entityUpgrade`** names a data driven upgrade. Mojang's entity schema lists an `upgrades` key
  beside `components` and `events` as "Dynamic value" and nothing more, no vanilla entity writes one,
  and no other published material describes it, so nothing can raise it.
- **`playerEmote`** names a persona emote. Java has no emotes.
- **`playerInputModeChange`.** A Java client has a keyboard and a mouse only. The 26.2 and 26.3
  client jars have no touchscreen option and no controller input, so the mode never changes and
  `InputInfo.lastInputModeUsed` answers `KeyboardAndMouse`
  (`ScriptGameTests.aPlayersInputModeIsTheKeyboardAndMouse`).

## Named block ticks and neighbour changes

`Block.scheduleNamedTick` is `script/surface/NamedTicks`, which the bridge holds as `namedTicks`.
Every pack's script shares one copy of the module, so the pack that scheduled a tick is the header
uuid of the innermost stack frame under a pack's folder (`callingPack` in `minecraft_server.js`), and
the pack that registered a block custom component is read the same way as it registers. Mojang gives
the limits (a name of at most 31 characters, a delay of at least 1) and nothing else. Decided here,
after Java's own scheduled block ticks:

- A tick belongs to the block that stood at its position when it was scheduled. A change of that
  block's state keeps it. Once another block stands there the tick is forgotten.
- The delay counts down once a server tick while the block's chunk ticks blocks and the level's
  ticks run, so it waits while the chunk is unloaded and under `/tick freeze`. What is left of each
  tick is kept in the `namedTicks` section of `AddonState`, so a restart keeps it.
- A tick of delay `d` fires `d` server ticks after the tick it was scheduled in, at the start of the
  script tick, before `system.run` callbacks. Ticks due together fire in the order they were
  scheduled, whatever their block or name.
- A tick is spent whatever the block makes of it. A block whose custom components answer no
  `onNamedTick`, and a block of the game's own, count the tick and raise nothing.
- `getAllScheduledNamedTicks` lists the calling pack's ticks with the ticks left,
  `getScheduledNamedTickCount` counts every pack's, and `hasScheduledNamedTick` and
  `removeScheduledNamedTicks` see every pack's ticks of that name.
- `isMine()` is true when the pack that registered the component is the pack that scheduled the tick.
- A name past 31 characters raises `Error`. A delay under 1 raises `ArgumentOutOfBoundsError`, which
  is what Bedrock raises for an argument outside its stated range.

`onNeighborChanged` is fed by `block/NeighbourChanges`. `NeighbourChangeMixin` sees every
`LevelChunk.setBlockState` on the server thread that sets a different state, and notes it for each
add-on block beside it whose `minecraft:neighbor_change` names the side the change is on and which
carries a custom component. Setting the same state again is no change. The changes are delivered at
the start of the next script tick, which is the end of the server tick they happened in, as one event
per block with one `NeighborChange` per side in the order the sides first changed, the state before
the first change and after the last. A side that ends where it began is still listed. A change a
script makes during its own tick is delivered with the next tick. An event is raised only when an
add-on block stands at the position at delivery. `BlockScriptGameTests` reads all of it back through
the test pack's `blocks.js`.

`minecraft:vibration_properties` puts a block in Java's `dampens_vibrations` and
`occludes_vibration_signals` tags at conversion, and `BlockVibrationPropertiesComponent` answers from
those tags for any block, so the game's wool answers as well. A block in neither tag has no such
component. `Dimension.spawnXp` is Java's `ExperienceOrb.award`, which splits the amount into orbs
the way a mob's reward is split, and an amount outside 1 to 12000 raises `ArgumentOutOfBoundsError`.
`minecraft:is_tamed` is on a Java mob while it has an owner (`PlatformMobs.ownerOf`: a tame
`TamableAnimal`, and from 26 any `OwnableEntity`, so a horse too) and on an add-on entity while its
live set carries it. `tamedToPlayer` names that owner when it is a player.

## A block's store carried on an item

`ItemBlockDynamicPropertiesComponent` (`minecraft:block_actor_dynamic_properties`, the name Mojang's
bindings map it to) is on a stack whose item places a block that keeps a store (`placesStore` in
`Items.describe`). Its values live in the stack's custom data under `mcaddon_block_properties`, beside
the stack's own dynamic properties, and `AddonBlock.setPlacedBy` writes them into the placed block's
store. Mojang publishes only the three members. Decided here: breaking the block forgets its store as
before and drops an item carrying nothing, and a stack carrying values stacks only with stacks
carrying the same, which is Java's custom data rule.
`ScriptGameTests.aBlockPlacedFromAnItemKeepsTheStoreTheItemCarried` reads it back.

## Locator bar waypoints

`script/surface/Waypoints` holds every waypoint a script made and each player's locator bar. A
waypoint is tracked on the client under a UUID of its own through `ClientboundTrackedWaypointPacket`
as a position waypoint, sent only to the players whose bar holds it. `ScriptHost.tick` calls
`Waypoints.send` after the scripts' tick: for each player it works out what that player sees of each
waypoint on their bar and sends a track, an update or an untrack for what changed. A new connection
for the same player (a rejoin) is sent everything again. Java's own player waypoints and the
`locatorBar` game rule are left alone. A script's waypoints are sent whatever the rule says, since Bedrock's `playerWaypoints` rule covers only the player waypoints.

Each of Bedrock's four `WaypointTexture`s is a waypoint style of this mod's own
(`assets/mcaddon/waypoint_style/<name>.json`, one sprite each under
`textures/gui/sprites/hud/locator_bar_dot/`, painted here, white so the colour tints them). Java picks
a style's sprite by distance on the client, so the selector is evaluated on the server instead: the
first bound in list order whose `lowerBound` the distance is past and whose `upperBound` it is not past
picks the style, and a distance no bound holds hides the waypoint. Decided here where Mojang publishes
nothing:

- `maxCount` is 64.
- A waypoint shows only to a player in the same dimension as it.
- A waypoint with no `color` sends Java no colour, so the client colours it from its id, as Java does
  for players.
- A selector is refused (`InvalidWaypointTextureSelectorError`) with more than 16 bounds, a bound
  below 0, or an `upperBound` under its `lowerBound`.
- `remove()` makes the waypoint invalid for good, as `InvalidWaypointError`'s documentation says, so
  it cannot be added again.
- The entity rules hide an entity waypoint while the entity is sneaking (`isShiftKeyDown`),
  invisible or dead. `showHidden` false hides a player whose `waypoint_transmit_range` is 0, which is
  what Java's carved pumpkin and mob heads do through `Waypoint.WAYPOINT_TRANSMIT_RANGE_HIDE_MODIFIER`.
- Every pack shares one bridge, so every pack sees and changes every waypoint on a bar.

A `CustomTexture` names a picture in a resource pack, which Java's styles cannot carry: a style
names sprites of the GUI atlas, which is stitched from the game's own resources, and a script can
name any path at any moment. So the server looks the path up in the active add-ons
(`AddonSet.texture`) and sends a style no file defines, `bedrock.hud.WaypointPicture`'s
`mcaddon:pack_texture/<width>/<height>/<namespace>/<path>`, with the shares in thousandths and the
converted image's resource id. `LocatorBarPictureMixin` wraps the dot's `blitSprite` inside
`LocatorBar`'s waypoint lambda (`lambda$extractRenderState$1`, `LocatorBarRenderer` on 26.1.2) and
draws such a waypoint's image with `blit` instead; every other style goes to Java's own call, so
nothing changes unless a pack's script names a picture. The bound's distances are kept exactly,
because the server picks the bound per player before the style is sent, and the style's own near
and far distances are never read. Decided here where Mojang publishes nothing:

- `iconWidth` and `iconHeight` are shares of the dot's 9 pixels, a share of 1 being the size of a
  close dot, which is how Geyser's waypoint mapping reads its own `[1, 1]` size. The picture stands
  in the middle of the dot's square, and a share rounding to no pixel draws nothing.
- The picture is tinted by the waypoint's `color` and drawn as painted when it states none. Java
  colours an uncoloured dot from its id, which would tint a picture at random.
- A path is looked up with or without its extension, among the active add-ons in order. A path no
  active add-on ships (a vanilla Bedrock texture, or a typo) is drawn with Java's `minecraft:default`
  style and reported as `WaypointTextureBounds.texture (CustomTexture naming an image no add-on
  ships)`.
- A `CustomTexture` with no string `path`, or a share outside 0 to 1, is refused with
  `InvalidWaypointTextureSelectorError`, as the bounds Mojang's types state.

`WaypointPictureClientGameTest` runs the test pack's `tp:waypoint_picture` probe and reads the
locator bar back through the test source set's `GuiGraphicsExtractorMixin`, which counts tinted
sprites and records the size each texture `blit` is drawn at.

`ScriptGameTests.aScriptsWaypointsReachOnlyTheBarTheyWereAddedTo` joins two players over connections
whose far ends are queues and applies each waypoint packet to a `TrackedWaypointManager` of its own,
the way a client does, while the test pack's `tp:waypoint` probe adds, moves, recolours and disables
waypoints.

## Points of interest

`Dimension.poiManager.blocks` is `script/surface/Pois` over the level's `PoiManager`, so a script
claims and frees the same tickets a villager and an add-on dweller (`entity/Dwelling`) claim. The
filters are worked out on the script side into the type names they admit, and the queries cross with
those names. Mojang publishes the members and their one line each, and names no Bedrock point of
interest type in any file of bedrock-samples, the bindings or the wiki. Decided here:

- **The types are Java's.** A `PoiBlockType` is a `PoiType` by its registry name
  (`minecraft:meeting` for a bell, `minecraft:librarian` for a lectern, `minecraft:home` for a bed).
  `id` is its raw id in `BuiltInRegistries.POINT_OF_INTEREST_TYPE`, which stays the same for as long
  as the game runs. `tickets` is `maxTickets` and `usableRange` is `validRange`.
- **`hasTag` asks Java's `poi_type` tags**, written with or without `#` and with `minecraft:` where
  no namespace is given, so `village` and `minecraft:acquirable_job_site` both answer.
- **Distances run from the centre as given to the place's block coordinates**, which `position`
  reports. `getInRange`, `getInRangeSorted` and `take` hold a place whose squared distance is at most
  the radius squared. `getInRangeSorted` is described once as a square and once as a three
  dimensional distance; it is read as `getInRange` sorted. `getInSquare` holds a place no further
  than the radius from the centre along each of the three axes.
- **`take` claims the nearest place with a free ticket**, which Mojang's line leaves open.
  `release` frees one claimed ticket and answers false where no place or no claim is.
- **`Full` is a place with no free ticket**, which Java's own `IS_OCCUPIED` is not (any claimed).
- **`addTemporary` lasts until the chunk unloads.** Mojang says the place is "replaced when chunk is
  reloaded". The place is remembered, and as its chunk unloads, or as the server stops, the block
  becomes again what its own state makes it: no place for air, a librarian's job site for a lectern.
  A place already there of another type is replaced, its claims with it. A name, an id or a type
  no `PoiType` carries adds nothing, since the bindings name no error for it.

`PoiGameTests` reads every query back through the test pack's `scripts/poi.js`, a hundred blocks
over its test so no village of another test is in reach, and asks Java's `PoiManager` whether the
script's claim and release reached it.

## Random look around

`minecraft:behavior.random_look_around` is `entity/LookAroundGoal`, read from the Bedrock client.
Mojang's schema gives `look_time` 20 to 40 and the angles -180 to 180, its doc module 2 to 4 seconds
and -30 to 30, and both call `look_time` seconds. The client takes the schema's defaults and reads
`look_time` in ticks with no change of unit: the look lasts the low end plus a random whole number
under the span, so 20 to 39 ticks with the defaults, and exactly the low end when the high end is not
above it. The goal starts when a random number in 0 to 1 is below `probability` (0.02), the bearing
is the body's facing as the look starts plus a share of the angle window, positive to the right, and
the goal goes on while the time left is 0 or more. With the defaults that is Java's own goal. The goal
holds `move` and `look`, as Java's does. The look stays at eye height.
`IdleGoalGameTests.aRandomLookKeepsToItsWindowForItsTime` reads `tp:idler_glancing`, a look of 60
ticks, back.

## Sleep, sit, mingle and avoid block goals

`tp:napper` (`NapperGameTests`) carries one group per field.

- `minecraft:behavior.sleep` is `SleepGoal`, a selector goal, so its `priority` orders it against others. Mojang's documentation says it moves mobs that own a bed in a village to it and sleeps them there, so an entity with no bed does not sleep. A bed is a Java bed registered as a home point of interest (what a Java villager claims), the nearest free one within 48 blocks; the goal walks there at `speed_multiplier` and sleeps through `LivingEntity.startSleeping`, which occupies the bed and wakes the entity when it goes. No bed, no path or a walk longer than 30 seconds (decided here, nothing is published) is a failed attempt, after which `timeout_cooldown` (default 8) holds the goal back. It holds MOVE and LOOK but not JUMP, because Java disables the JUMP flag of a mob in a boat and a rider that may sleep (`can_sleep_while_riding`) must still start it. A test that needs a sleeper places a bed with `NapperGameTests.bed`, with block flag 2 because a bed half placed with neighbour updates removes itself.
- `minecraft:behavior.drink_milk` is `DrinkMilkGoal`. It holds the controls `control_flags` names (none by default, so by default its `priority` orders nothing, as for every Bedrock goal with no flags) and the drink is over in the tick it starts. The drink clears every effect, helpful ones included, as milk does in both editions (the Minecraft Wiki's milk bucket page; Mojang's docs say nothing on it). Mojang's wandering trader, and Villager News's own trader, drink invisibility while they flee and milk once the filters see them invisible by day, so milk that left helpful effects kept every trader that had once fled invisible for good. `GoalGameTests.milkClearsTheInvisibilityItWasDrunkFor` reads `tp:brute_milky_unseen` back.
- `minecraft:behavior.mingle` is `MingleGoal`. Mojang publishes no search distance, so the partner is the nearest living entity of `mingle_partner_type` within 16 blocks. It walks to `mingle_distance`, faces the partner for `duration` seconds, then waits `cooldown_time`.
- `continue_sitting_on_reload` is stored as the value `is_looking_and_sitting`, written when the goal starts and cleared when it stops. A goal that finds it set on its first check sits again when the flag is true and clears it otherwise.
- `avoid_block` `target_selection_method` is `nearest` (default) or `random`, as Mojang's entity docs say.
- The world clock is shared by every game test, so the sleep tests hold the time on each tick of their own window, and the three that do start one after another through `setupTicks`.
## Carrying and dropping items

`minecraft:behavior.transport_items` is `entity/TransportItemsGoal` and
`minecraft:behavior.drop_item_for` is `entity/DropItemForGoal`. `ItemGoalGameTests` reads every
field back through `tp:porter`, which carries out of barrels into chests, and `tp:offerer`, which
leaves `loot_tables/entities/gift.json` for a pig.

Java's copper golem runs `TransportItemsBetweenContainers`, a brain behaviour with the copper
golem's numbers fixed in it (16 a stack, 10 containers, 7 seconds of rest, nearest only), so the
goal is written here after it. Decided where Mojang publishes nothing, mostly as Java's golem does:
what a container holds is learnt only on arriving at it; a container that gave nothing or took
nothing is visited, and the goal rests for `idle_cooldown` and forgets its visits once it has
visited `max_visited_containers` or finds nothing left to look at; a stack is taken whole up to
`max_stack_size` from the first slot holding one, and put down by filling matching stacks and
empty slots in slot order; `initial_cooldown` counts from the goal's first check. `interaction_time` (3
seconds) is waited out at the container, counted on the game clock from arrival, before anything is
taken or left. The goal starts only on the ground, because Java plans no path
from the air and the first container would read as out of reach. A path ends a block short of the
spot beside the container, so the last of the way is stepped straight in both goals.

For `drop_item_for`: `time_of_day_range` is on the schema's own clock, where noon is 0 and dawn
0.75 (the cat's 0.75 to 0.8 is its morning), and a range whose low end is above its high end runs
through noon. `target_range` is a box round the entity, and a goal with no `entity_types` leaves
nothing for anybody. The spot is the standing place within
`search_range` across and `search_height` up or down of the target whose distance across the
ground is nearest `offering_distance`, the one nearer the entity on a tie, and the target's own
column counts. A spot further than `minimum_teleport_distance` is teleported to, at
`teleport_offset` over it, once per run, so an offset larger than the distance cannot loop. On arrival
`on_drop_attempt` is raised, the drop rolled at `drop_item_chance`, and the gift thrown along the
look at the target, whose height is capped at `max_head_look_at_height` over the entity's feet. A
goal naming no `loot_table` drops what the entity holds. `search_count` draws that many random
places in the search box a tick (for every tick since the last look, at most two) and takes the
first standing place; 0, the default, checks every place in one tick and picks the best.

## Particle emitters

`client/render/AddonEmitters` runs an effect's emitter and `AddonParticleProvider` makes each particle.
`ParticleClientGameTest` reads each rule back through `clientgametest/Born`.

- A particle has no Molang variables of its own (read from the Bedrock client 1.26.65.1, FINDINGS-RE
  section 101). It shares its emitter's map (`AddonEmitters.scope`), so it reads what the emitter's
  expressions set as it stands when the particle's expression runs, and a `v.` assignment in a
  particle expression changes the variable for the emitter and every sibling. Before each of its
  expressions a particle writes its own built-ins into that map (`AddonParticle.Own.write`):
  `particle_age` held to 0 to its lifetime, `particle_lifetime` and `particle_random_1` to `4`,
  rolled once as it is made, and the curves read off them. They stay in the map afterwards, holding
  the last particle's values, which is what an emitter expression reading them sees.
  `creation_expression` runs once per emitter, as it is made. A particle's tick writes its built-ins
  at its age before the step, runs its `per_update_expression`, moves, ages, raises its timeline and
  then asks whether it has expired, in the same order; its size, colour and `per_render_expression`
  are read once a tick after that. A particle made by no emitter has a map of its own.
- **An emitter moves on once a client tick by a twentieth of a second, on the ticks Java's particles
  move** (not while the game is paused or the level's ticks are frozen, which `ParticleClientGameTest.frozen`
  reads). Read from the Bedrock client
  1.26.65.1 (FINDINGS-RE 115.7): Bedrock updates its emitters once a drawn frame by the frame's wall
  clock seconds, held to 0.1, and drops paused time. Decided here: Java moves its particles a tick at a
  time and draws a particle made between two ticks first on the next, so a frame's update would place
  nothing sooner, and a clock of game ticks keeps an effect the same at every frame rate and in a test.
  Bedrock's frame rate artefacts follow from that: at 20 updates a second a steady rate under 20 a second
  makes nothing on its first update, where Bedrock at 60 frames a second makes nothing under 60.
- **An emitter's first update is the update after it is made.** A new emitter, also one an emitter's
  event makes, waits for the next update (115.7). As it is made the first loop starts (its times, the
  four emitter randoms, an age of nothing), then the `pre_effect_script`, then `creation_expression`, so
  the first loop's times read nothing `creation_expression` sets, and no emitter built-in is written
  before the first update. The creation event is raised on the first update after its particles (`tp:heralded`).
  Java's particle engine moves a particle first on the tick after it is made, where Bedrock moves a
  newborn once in the update that made it.
- An emitter runs in loops. `emitter_lifetime_once` has one loop, and an
  `emitter_lifetime_expression` or no lifetime component one loop for its whole life, with an active
  time of 1,000,000 seconds. `active_time` and `sleep_time` are evaluated once as each loop starts,
  `v.emitter_age` counts from the loop's start and `v.emitter_lifetime` is the loop's `active_time`.
  The timeline fires on every loop. An emitter's update runs in Bedrock's order (FINDINGS-RE 109 and
  115.7): it ages and writes `emitter_age`, `emitter_lifetime` and `entity_scale`; its lifetime decides
  whether it is active; its `per_update_expression` runs; a loop that is due starts, which evaluates
  its times, rolls the four emitter randoms again and resets the age last; its lifetime decides whether
  it is over, raising the expiration event; and it makes particles if it is active and either not over
  or on its first update. So `activation_expression` reads what the last update's
  `per_update_expression` set and `expiration_expression` what this update's did. An emitter with no
  expression is active up to and including its `active_time`, and on its first update whatever that
  time is. A loop is due once the age is at or past `active_time` plus `sleep_time`, so with no sleep
  the update on which the age reaches the active time is still active and the one that passes it makes
  nothing. `tp:relooped`, `tp:toggled`, `tp:expiring`, `tp:momentary`, `tp:lapped`, `tp:endless`,
  `tp:paced` and `tp:primed` read the order back.
- **The rates** (115.7). An instant rate makes `num_particles`, held to 1000, on each loop's first
  spawning update. A steady rate gathers the seconds of every spawning update in one sum that no loop
  start resets, makes `floor(sum x spawn_rate)` particles and keeps the sum modulo `1 / spawn_rate`, in
  floats. `max_particles`, held to 1000, is read on each loop's first spawning update and caps the
  emitter's particles alive at once; `spawn_rate` is read then and again after every update that made
  particles, so a rate that rises while nothing is made waits for the next particle (`tp:sluggish`).
  The provider hands each particle it makes to `AddonEmitters.adopt`, which keeps it in the emitter's
  `alive` list.
- A collision's `enabled` is evaluated each tick before the particle moves, and its
  `collision_radius` sizes the particle whether or not it collides at birth.
- An animation's or a controller state's `pre_effect_script` runs in the effect's emitter as it
  is made, after the first loop's start and before `creation_expression`. An emitter an entity's
  animation started answers that entity's queries, which is what Mojang's own scripts read
  (`query.surface_particle_color`).
- An effect an animation starts at a locator stands where the drawn model puts that locator at each
  tick, so it rises and turns with the bone. With `bind_to_actor` false it is left in the world where
  the locator was as it started and outlives the entity; with no such locator it starts where the
  entity stood at its last tick (`xo`, `yo`, `zo`), read from the Bedrock client 1.26.65.1
  (FINDINGS-RE 123.3), and a bound effect at no locator stands where the entity is now.
  `ParticleClientGameTest.leftBehind` starts both on a gaze the server moves half a block a tick. A bound emitter follows the entity whatever
  its `emitter_local_space` says (FINDINGS-RE 123.3). Bedrock adds an offset in blocks to a bound
  emitter's place, in world axes and not turned by the yaw, and ignores it when the entity has the
  named locator; it is nothing for every effect an animation or an event binds, and only a server's
  spawn particle message naming an entity gives one, which Java has no counterpart for, so a bound
  `Anchor` carries no such offset (123.2).
- **What an event starts**, read from the Bedrock client 1.26.65.1 (FINDINGS-RE 123.4,
  `AddonEmitters.show`). An emitter's events are raised at its place and velocity of that tick. A
  particle's are raised at the emitter's place and velocity where the emitter is bound to an entity
  and its `emitter_local_space` names `position` or `rotation`, and at the particle's own otherwise.
  `particle` and `particle_with_velocity` make one particle at the event's place, the second moving
  at the event's velocity, through one emitter of that effect the raising emitter keeps per effect
  name, made the first time and never advanced (`Running.children`), so a variable one event's
  `pre_effect_expression` sets is there for the next. `emitter` starts an effect at the event's place
  in world axes, bound to nothing. `emitter_bound` raised through an emitter bound to an entity,
  whether the emitter or one of its particles raised it, binds the new effect to the same entity and
  locator, so it follows them after the raising emitter is gone; raised through an emitter bound to
  nothing it is an `emitter`. A `pre_effect_expression` runs on the new effect's emitter, never on
  the raising one. Then the event's sound plays at its place, its `expression` runs on the raising
  emitter's variables and its `log` is written. Decided here: a bound child answers the entity's
  queries, as the effect it was raised from does. `ParticleClientGameTest.raised` reads `tp:sire`
  and `tp:drift` on the flare, and `flare` reads `tp:heir` after the flare moved.
- `emitter_local_space` applies only to an emitter bound to an entity, as Mojang says. `position`
  keeps each particle's place relative to the emitter's anchor as it moves (`AddonParticle.carry`),
  `rotation` also turns the particle and its velocity about the anchor by however far the entity's
  body turned since the last tick, and `velocity` adds the anchor's movement over its last tick to a
  new particle's velocity. Mojang calls `rotation` without `position` invalid, so it is ignored. The
  turn read is the body's yaw, which the model is drawn with; a locator's own orientation and the
  emitter's shape are not turned with the bone, since Mojang publishes no rule for either.
- **An emitter's velocity spreads a locator's movement over the ticks between two poses**
  (`AddonEmitters.Anchor.velocitySince`). A locator is read off the pose the last frame drew, at
  `EntityAnimator.posedAt`, and that frame lands at a different moment of each tick unless the frame
  rate is a multiple of 20. Java falls to 30 frames a second after a minute with no input
  (`FramerateLimitTracker`), where the last frames before two ticks lie a third and two thirds of a
  tick apart in turn, and an emitter making a particle every second tick handed every one of them a
  third of the locator's speed. The entity's own step counts once a tick, and a tick with no new pose
  counts the offset's change as one tick's. `ParticleClientGameTest`'s flare draws at 30 frames a
  second for that reason.
- A controller state's `particle_effects` end as the state is left, as Mojang's particle
  documentation says: `EffectSink.particle` hands back what ends the emitter and the controller's
  `ControllerState` runs it on the transition. Mojang does not say what an ended emitter does, so it
  raises its expiration event like any emitter that runs out, and the particles it made live out
  their own lifetimes. An animation timeline's effects are fire and forget and are never ended.
- A collision event's `min_speed` is at least two blocks a second, its default, as Mojang documents.
  `events` may be one event or a list.
- Java's `Particle.move` stops a particle for good once a block stops its fall exactly, which is
  how a particle lying on the ground lands. A particle with a collision component clears that flag
  (`ParticleCollisionAccessor`) before each move, so it slides and bounces on. Mojang says
  `collision_drag` slows the particle "by this amount in blocks/sec when in contact", which is read
  as a deceleration: every tick on the ground takes a twentieth of `collision_drag` blocks a second
  off the speed along the ground, down to nothing, as Blockbench's Wintersky does.
  `coefficient_of_restitution` sends a landing particle back up at that share of the speed it came
  down at; a horizontal collision stops that axis, as Java's move does.

- The three `emitter_transform_*` modes lay the quad in that plane of the emitter's transform
  (`AddonParticle.lay`), read from the Bedrock client 1.26.65.1 (FINDINGS-RE 117.5): `xy` along the
  transform's X and Y, `xz` along X and -Z and `yz` along -Z and Y, the face towards the positive
  third axis, the roll turning the quad about its own normal. The transform (`Space.frame`) is the
  world's unless the emitter's `emitter_local_space` has `position` and the effect is bound to an
  entity. Then it is the whole orientation of the locator the emitter stands at, the bone's posed
  turn times the entity's model turn, whatever `rotation` says (`Anchor.atLocator` takes Java's
  model space flip back off it and cuts each axis to unit length, so no scale turns it,
  `LocatorAnchorTest`); with no locator, it is the entity's model turn, 180 degrees less
  its body yaw about the vertical, the yaw taken as nothing unless `rotation` is set, so `position`
  alone turns the frame half a circle. The yaw is a mob's body yaw and any other entity's own yaw,
  each taken the short way round between its last two ticks at the frame's partial tick (read from
  the Bedrock client 1.26.65.1, FINDINGS-RE 123.1; `ParticleClientGameTest.mobless` turns a
  minecart). Decided here: a locator's orientation is the one the anchor had at the particle's last
  tick. A locator written as an object (format 1.16 and later)
  states its own `rotation`, which `BedrockModelRenderer.locatorOf` applies after its offset as a
  bone's rotation is applied after its pivot, and `ignore_inherited_scale`, which keeps the places
  and turns of the bones above it and drops their scale; Mojang publishes neither rule, so both are
  decided here. `ParticleClientGameTest.planes` reads the three planes back from a camera looking
  away from every axis, and `turned` reads the turned flare's `tp:tether_plane_body` (facing the
  flare's back), `tp:tether_plane_still` (facing north), `tp:tether_plane` at the `tip` locator of a
  bone the flare's clip turns 90 degrees about X (facing up) and `tp:tether_plane_vane` at the
  `vane` locator of that bone, which the geometry turns 90 degrees about Y (facing the flare's
  right).
- `query.effect_emitter_count` and `query.effect_particle_count` count the running emitters and the
  live particles of the effect whose own Molang asks, as Mojang's query list says ("the callee's
  particle effect type"). An emitter answers them before it hands a query to its entity, and its
  particles ask through it. A particle outlives its emitter and still counts. Asked by an entity,
  which belongs to no effect, both answer zero; Mojang publishes nothing on that case.
  `ParticleClientGameTest.census` reads `tp:census`'s tint, which its counts set.

## Molang in entity components and events

`tp:abacus` carries the Molang a behaviour pack writes into components and events, and
`AbacusGameTests` reads each back.

- `minecraft:heartbeat` `interval` is read from the live set and answered with the entity's own
  queries at each beat; the next beat is that many seconds later.
- `minecraft:experience_reward` is answered with the entity's own queries and
  `query.last_hit_by_player` laid over them. `on_bred` answers that query true, as a breeding is a
  player's doing; Mojang publishes nothing on it.
- A property value a pack writes (`default`, an event's `set_property`) goes through
  `ServerEntityDefinition.Property.value`: a string is Molang unless it is one of an enum's values,
  as the Bedrock wiki says. The answer takes the type (an `int` drops its fraction) and is clamped
  to the range. An enum answer it does not hold, or no value at all, is its first value; Mojang
  publishes nothing on either. A default is answered once, as the entity is first seen.
- `bedrock.behaviour.Descriptor` is a block or item descriptor in each of Mojang's shapes: a bare
  name, `name` (or an item's `item`) with a block's `states`, or `tags`, Molang that
  `query.all_tags` and `query.any_tag` answer. A block's tags are Java's block tags under the name
  the pack wrote; an item's go through `BedrockItemTags`. `Goals.blocks` stands a tag test for every
  block passing it when the goal is built. A `minecraft:digger` rule is built on each data load
  from 26, against the tags that load brings. A pack block's `tag:` components are its tags, and a
  `navigation.*` `blocks_to_avoid` list is a list of descriptors.
- `minecraft:repairable` `repair_amount` is answered by `item.Repairable` for the item being
  repaired (`query.max_durability`, `query.remaining_durability`), with `context.other` the item
  repairing it. `AnvilRepairMixin` uses it for a material in place of Java's quarter, and
  `AnvilRepairMixin` and `RepairItemRecipeMixin` for a second copy of the item in place of that
  copy's own durability. Mojang publishes no rule for combining, so Java's bonus of 12 in a hundred
  at the anvil and 5 in the grid stays on top, as both editions' wikis describe. `RepairGameTests`
  reads `tp:file` back. Which items repair at all is the entries' descriptors, names and tag tests
  alike, which `AnvilRepairMixin` asks in place of Java's `Repairable` component. A second copy of
  the item still takes Java's combining branch: Mojang's own items list themselves, and in that
  branch the copy's entry amount and the anvil's bonus are both applied. The first entry naming an
  item decides its amount, and one stating none keeps Java's quarter.
  `anItemNamedByATagRepairsAtTheAnvil` repairs a file with a plank through
  `q.any_tag('minecraft:planks')`.

## Gaps per add-on

Every gap is counted against the pack that asked for it. `pack/GapReport` holds the counts
(`unsupported`, `declined`, `undeclared`, `unknownBone`, `unloaded`, `mojangCopy`) and each
`BedrockPack` owns one (`gaps()`). `ConvertedPack.gaps()` adds up an add-on's packs, and
`ActiveAddons.gaps()` adds up every loaded add-on and `GapReport.SHARED`. `/mcaddon entities` prints
the sum first, in the old shape, then each add-on under its name, then `Not tied to one add-on:`.

A reader that holds no pack writes into `GapReport.current()`, which is the report whose scope this
thread is in, else `SHARED`. A scope is opened with `report.during(...)`, and these open one:

- `BedrockPack.parsed`, so every memoised reader counts against its pack.
- `PackConverter.convert`, against the add-on's resource pack, and each registration loop
  (`AddonEntities`, `AddonItems`, `AddonBlocks`, `AddonBrewing`, `AddonWorldgen`, `AddonFogs`) per pack.
- `AddonEntity.tick`, `hurtServer` and `mobInteract`, building a merchant's offers, and
  `EntityEvents.trigger`, against the pack that declared the entity (`AddonEntityType.gapsOf(type)`).
- `BlockEvents.run`, against the report the block events were built under. `DurabilitySensor` keeps
  its item's report the same way.

A site that holds its pack writes to `pack.gaps()` directly (`PackFiles`, `TextureList`,
`WaterSettings`, `PackStructures`, `AddonSounds`, `AddonModels`, `AddonEffects`), and an entity's
commands, an animation's commands and a dialogue scene's commands are run with their pack's report as
the `CommandReport`.

No reader takes a callback to report through. A resolver whose callers name what it could not read
under labels of their own hands it back instead: `BedrockBlockNames.state` keeps each state no Java
property answers in `Resolved.unread`, `McStructure.gaps()` lists what a structure holds that Java
cannot build, and `UiDefinitions.gaps()` what a pack's JSON UI asks that is not drawn. `AddonBlocks.stateOf` names the unread states in `GapReport.current()` unlabelled.

These stay in `SHARED`, because nothing ties them to one add-on: a line typed after `/bedrock` and a
`bedrock` line in a function file (`BedrockTree` reads it with no namespace), a function a ticking area
schedule runs, a bone a clip played on one of the game's own mobs names (`JavaModelPoses`), an
attachable's binding to a bone the wearer lacks (counted once by name), a structure a feature names and
no pack ships, a query a client entity asks while it is drawn, and anything a test builds by hand.

**Scripts are counted per pack too.** Every pack's script shares one copy of each module, so
`ScriptCoverage` reads the calling pack off the script stack: it evaluates `new Error().stack` in the
running context and takes the innermost frame under a pack's header uuid, the folder `ScriptHost`
loads that pack's scripts into. With one scripted pack every script gap is that pack's. A gap no frame
leads to is listed under `Not tied to one pack's script:`. `/mcaddon scripts` prints the sum, then
each pack.

`AddonGameTests.eachGapIsCountedAgainstTheAddOnThatAskedForIt` loads `tools/testpack/second/` (built by
`build_second.py`, installed beside the test pack for the server game tests only) and reads the test
pack's, the second add-on's and the second script's gaps back, each under its own add-on only.

## The compatibility report

`report/Compatibility` is what a player is told about one add-on: a `Verdict`, the problems that
decided it, a `Notice` per kind of difference from Bedrock with how many different gap names it stands for, and the raw
`/mcaddon` lines behind Show details. `Compatibility.of(addon)` builds it from `ConvertedPack.gaps()`
and, where the world runs in this process, `ScriptCoverage.notes(pack)`. It is built again each time
it is asked for, because gaps and script errors grow while the add-on runs. `AddonReportScreen`
draws it: a card with the verdict, the count of differences in grey, `Contents.sentence()` and the
problems, then a bold heading per group with its notes as a list (the counts stay in the text form).
Show details is a button as wide as the column, and showing the details scrolls the column so that the
button stands at its top (`ColumnScreen.rebuildScrolledTo`), since the lines open below the part in
view. `AddonRow` shows a verdict worse than "works" in red under the name, `/mcaddon` gives it as
one chat line per add-on, and the game's start logs `logLine()` once per add-on at `INFO`; the old
register goes to `DEBUG`.

**A sentence a player reads is a key of `en_us.json`, carried as `util.LangText`** (the key and what
fills it). `component()` translates it, with the English as the fallback, so a player without the
mod reads English; `english()` is for the log, the console and tests. The report crosses the network as
these keys, and so do the problems of `PackSet` and the reasons a join is refused. The English comes from
the mod's `en_us.json` on every side, so no sentence is written in Java. A client that refuses a server
sends the English, and `ConnectionReasonMixin` swaps it for the translation when the server ends the
connection with it (`sync.JoinRefusal`), which works against a server of any version. The translated
reason stands under a yellow line, "Bedbug could not join this server.", because Java titles the
screen "Connection Lost", which reads as a network fault. The `details`
lines, `/mcaddon packs|entities|scripts` and the log stay English.

**What a gap name means to a player is `report/NoteKind`.** Gap names are written at about eighty
places, so `NoteKind.of` reads a name by its first words, the first matching rule deciding, into a
group (Looks, Sounds, Behaviour, World, Commands, Other), whether a player can notice it, and a plain
sentence. Sounds are matched before Looks and Behaviour, so a biome's or an item's sound field is a
sound. A kind with no sentence of its own reads the group's sentence, and the group's "other" sentence
(`Some other sounds are silent or play differently.`) where the group also holds a kind with a sentence
of its own, so a group never says one thing twice. A name no rule matches is a counted note in Other; `NoteKindTest` lists the test pack's names
and fails when one falls through, so a new gap name gets a rule. Not noticed, and never counted: a
manifest field, `interact_button`, `hud touch_controls`, `project` and a `texture_list.json` entry
with no image, none of which has any effect in Java. The answers (`GapReport.answers()`) and what no
one add-on can be held to (`GapReport.SHARED`, `ScriptCoverage.unattributed()`) are never counted
against an add-on; the second is not on its screen at all, since any add-on may have caused it.

**The verdict** (`Verdict.Facts.verdict()`, decided with a Fable agent; `VerdictTest` holds it) is the
worst fact, and the sentence names that fact alone:

- **Off in this world** while the add-on is not active in the world this process has open.
  `Compatibility.of` takes the set that world plays, or null with no world open (the add-on lists on
  the title screen, Create World and Edit World, and the start's log line), where no add-on is off.
- **Does not work: its script did not start** when its script did not start and it adds no
  entity, item or block of its own.
- **Mostly works: its script did not start** when it does add some, and **Mostly works: its script
  stopped N times with an error** for errors while it ran. A refused `permissions.json` is one reason
  a script did not start, named in the problem line.
- **Works.** in green, and after it in grey **N small differences from Bedrock.** for N counted notes,
  **N differences from Bedrock.** past ten (`Verdict.differences`, `differencesSentence`). Every
  screen, chat line and log line calls the count differences. A count never makes the verdict worse:
  thirty fields Java draws its own way can all be cosmetic.
  A command that did not parse is a note too, since each line runs on its own and the rest of its
  function still runs.
- **Works.** with nothing counted. A pack whose `min_engine_version` is newer than
  `PackManifest.KNOWN_ENGINE` (1.26.70, the newest bedrock-samples this mod follows; a hotfix such
  as 1.26.71 is not newer) adds a problem line and turns a green "Works." yellow (`Level.CAUTION`, sent over the network as
  `NOTES`, the name every build of protocol 1 reads),
  never worse.

A script's facts reach `ScriptCoverage` from `ScriptHost.load` (`didNotStart`), from `enter`'s catch
and from `ScriptBridge.reportError` (`failed`). An error is held against the pack whose folder the
first path of its own stack names, else the running script's caller.

**`/mcaddon` in chat.** A player is given one line per add-on (`McAddonCommand.summary()`): its name,
the verdict's few words in its colour, the count of differences in grey (`Verdict.chat()`, such as
"works, 4 differences") and a `[Details]` link running `/mcaddon report <namespace>`
(the pack uuid where two loaded add-ons share a namespace), then a red line per archive that did not
load. `packs`, `entities` and `scripts` give a player the same summary and print their whole old text
to the console, a command block or a function, and to anybody with `full`; `verify.py` and the game
tests read that text. `/mcaddon report` sends a client with this mod the report as the
`compatibility` instruction, built on the server, where the add-on's script runs, and trimmed under a
network string's length; any other source is given the report as text. `CompatibilityGameTests` and
`CompatibilityClientGameTest` hold both halves. The Add-Ons screen's report on a server the client
does not host is built in the client, which never ran the script, so for an add-on with a script it
adds a grey line naming `/mcaddon report` as where the script's state is known.

**What the start logs.** One `Loaded <name> <version>: N entities, N items, N blocks, N sounds, a
script, N differences; see the Add-Ons screen.` per add-on (`a script` only where it ships one; `verify.py`
reads both halves), one `Registered from add-ons: N entity types, N items, N
blocks, N sound events.` from `AddonRegistry.ensureRegistered` naming what each call added to the
registries, which `verify.py` reads for its counts,
and a `WARN` per archive that did not load. The pack list, the gap register, the per-registry counts
and the script register at server stop are at `DEBUG`.

## Per-server state

**What one server holds in memory is a field of `server.ServerSession`.** The `MinecraftServer`
object carries its session (`MinecraftServerSessionMixin`), and `ServerSession.of` reaches it from
the server, a player, a command source, a level or an entity, the last two answering null on a
client. A session is made with its server and gone with it, so nothing has to be cleared as a
server stops, a world opened after another starts with none of its state, and a dedicated server and
a client in one process (the client game tests) share none.

- **The saved `AddonState` and the `ScriptHost` are the session's** (`state()`, `scripts()`), loaded
  and started by `ServerSession.start` as the server has started and the scripts stopped by
  `stopScripts` as it stops, so both are null before. `ServerSession.stateOf(entity)` and
  `scriptsOf(level)` answer null for what a client holds: a client never reads a server's state,
  even the integrated server's in the same process. `EntityEvents.trigger` and `Filter.Context` find
  the state through the entity they are about, so a caller passes none.

- **An owner of per-server state is an instance, and the session holds the one instance.**
  `PlayerHuds` keeps its map in a private field and its behaviour in instance methods. What needs no
  state stays static on the same class: a `registerCommand`, a `KIND`, a name table.
- **A caller names the session**: `ServerSession.of(player).huds.hide(player, elements)`. No static
  method forwards to the instance. A mixin and a command get the server from the player, the level
  or the command source they already hold, so nothing is passed through for the session's sake.
- **Per-player state is a map by UUID inside its owner**, and `ServerSession.left(player)` forgets
  the player in each as the connection ends. There is no object per player, because Java replaces
  the `ServerPlayer` on a respawn while this state lasts for the connection.
- **What is the same for every server in the process stays static**: the built-in registries and
  the `Addon*` maps written beside them, the installed and the active add-on set
  (`ActiveAddons`), the gap reports, and a cache of a pure function (`PackCommand`'s translations).
- **An owner that reads a section of the saved `AddonState`** is made empty with the session and
  filled by its `load` as the server starts (`ServerSession.start`), keeping the state it was given
  to save its section into.
- **An owner that still holds per-server state in a static** keeps its `load` and `forget` calls in
  `ServerHooks` and `ServerSession.start` until it is moved. New per-server state goes into the
  session. Those left: `CustomCommands.declared` (its `rebuilt` runs in a command registration
  callback, which names no server), `SelectorTags.OPEN` (finished by every server's tick),
  `ScriptDebugger.current`, `ScriptProfiler`'s running sampler, `ScriptDiagnostics`' capture,
  `ScriptBridge.PENDING`, `VanillaEvents.BRED`, `WorldPackSettings` (which writes
  `PackSettings.WORLD`), `RemovedAddons.BY_SERVER`, `PackSurfaces`' running rules,
  `PacketLimits`' active file and `ServedArchives`.

Decided against, with the reason:

- **A map by server in each owner**, as `RemovedAddons.BY_SERVER` is. Each owner then needs its own
  map, its own start hook and its own stop hook, and a forgotten stop hook is a leak nobody sees.
  With the session deleted, that lifecycle comes back once per owner.
- **One static map from server to session.** It needs a stop hook to drop the entry. A field on the
  server object needs none.
- **A session that knows nothing of its contents** (owners stored by class). The explicit fields are
  the list of what a server holds, readable in one place, and the `server` package already names
  every owner.

## Per-connection state on the client

**What one server told the client about its player is a field of `client.ClientSession`.** The play
connection (`ClientPacketListener`) carries its session (`ClientPacketListenerSessionMixin`), so a
new connection starts with none of what the last one set, and no `clear()` can leave a field
behind. It follows `ServerSession`'s shape: the owners are instances, the fields of the session
list them, and a caller names the session (`ClientSession.current().camera.apply(...)`).

- **`ClientSession.current()` is never null.** With no connection open it answers a session no
  connection carries, which holds the defaults: the title screen hides no piece of the display and
  hears from the camera it was handed. An instruction is handed only to a session a connection
  carries (`connected()`), so one arriving after its connection closed changes nothing.
- **Owners in one session reach each other through their constructors**: the camera holds its
  session's `PlayerControl` and the control its `PlayerFov`. The steering is handed the camera's
  placement by `KeyboardInputMixin`.
- **What a connection changed outside its session is given back by `ClientSession.follow`**, which
  ends the last session once the open connection is another or none. Today that is the player's own
  camera type, which a camera order replaces in `options`. It runs on the client's own thread as a
  connection joins and on every client tick, because the task a close queues on the network thread
  can be dropped and the client game tests do not tick between connections.
- **What outlives a connection on purpose is not in the session**: the trusted server keys
  (`TrustedServers`'s file), the player's own pack settings (`PlayerPackSettings`'s file and
  `PackSettings.CHOSEN`), and `WebSocketLink`, since Bedrock's WebSocket is the game's and outlives
  the world (it sends its subscriptions again to each server joined).
- **Render state that follows the frame or the level stays static**: the followed fog, the eased air
  and the water's clock of `PlayerFog` start afresh with a new `ClientLevel`, which a new connection
  always brings.

In the session: the camera (`PlayerCamera`), the control scheme (`PlayerControl`), the field of view
(`PlayerFov`), the fade (`PlayerFade`), the hidden display pieces (`PlayerHud`), the input taken away
(`PlayerInput`), the Bedrock rules the client draws by (`PlayerRules`) and the pushed fog. Still
static, cleared by `McAddonClient.forgetConnection` and to move next: `Animators`, `JavaModelPoses`,
`EntityProperties`, `PlayerAimAssist`, `PlayerMusic`, `PlayerSounds`, `PackHudText`, `PlayerShapes`,
`AddonEmitters`, the connection half of `TrustedServers` (the key a server presented) and of
`PlayerPackSettings` (`PackSettings.TOLD` and whether the player may change the world's values).
`PlayerMusic` stops its track as it is cleared, which a session's end then has to do. The level-keyed
caches `CameraSkyLight`, `WeatherWeights`, `UnderwaterLight`, `WaterBiomes`, `WaterLight`, `ProbeSky`
and `SkyScattering`'s cache are to be checked for keying on the `ClientLevel` instance.

## What is kept between calls on hot paths

These answers are asked for every frame or every tick by every add-on entity, so each is worked out
once and kept, keyed by everything it follows:

- **A bound emitter's anchor** (`AddonEffects.BoundAnchor`) is worked out again only once the entity
  ticked, moved or turned or its animator posed again (`EntityAnimator.poses()`), so the particles of
  one emitter share one resolve of the entity's render passes and one pose of the locator a tick.
- **A texture's id** (`AddonModels.identifierOf`) is kept per converted path, one map per pack.
- **A script's entity query** is parsed once per query text (`ScriptBridge.query`). The bridge lives
  as long as the server's scripts, and the map is emptied once it holds 256 texts, since a query
  with a moving point is new text each tick.
- **The Bedrock identifier of a type of the game's own** is kept per `EntityType`
  (`AddonEntities.identifierOf`); a type an add-on declares answers from its definition each time.
- **A villager's and a zombie villager's families** are kept by type and profession
  (`Families.VILLAGERS`), which is all they follow, so a villager taking a job reads its new job's
  families at once with nothing to clear. An add-on entity's families stay on its live set
  (`EntityComponents.families`), which a group change builds again.

## Conventions

**No add-on content is committed.** No textures, sounds, models or text from any pack. Real packs
live outside the repository and `addons/` is gitignored. What `tools/testpack/` holds is written
here from nothing, which is why it may be committed. Keep that line.

**Bedrock names survive.** A pack's own namespace becomes the Java namespace, sanitised to what a
resource location accepts, so `vn:reporter` stays `vn:reporter`. Nothing is renamed into a mod
namespace, and nothing is flattened to a basename: two packs may use the same file name.

**An entity's components are read from its live set.** The live set is the definition's top level
plus the component groups that are on, and `AddonEntity.components()` answers from it: `live`,
`has`, `text`, `number`, `flag`, `list`, `names` and `families`. A group restating a component
replaces the top level's body whole, as Mojang's arrow restates every `minecraft:projectile` field
per way it is fired. `topLevel` is the exception, and `tools/census/declaration.py` fails on any use
of it, or of the definition's own maps, that its allow list does not give a reason for. Only
`AddonEntity` changes the set: `changeGroups` (an event; it applies what the added groups bring
through `EntityEvents.applyComponent`, then works out what depends on the whole set),
`restoreGroups` (a load, from the stored `group.*` properties, keeping the saved attributes and
trades), the bucket's `takeGroups`, and `mirrorGroups` on a client, which only resizes. A component
that does something once, as `minecraft:absorption` and `minecraft:default_look_angle` do, acts as
the entity arrives and again in `applyComponent` as a group brings it. `LiveGroupGameTests` holds
the reads that once saw the top level alone.

**A component more than one reader asks is a record.** `RideableComponent`, `InventoryComponent`,
`EquippableComponent` and `AngryComponent` hold every field their readers use with its default, from
`tryFrom(EntityComponents)` (null where the live set carries none) or `tryFrom(JsonObject)` for one
body, and carry the behaviour that needs only the component, such as `InventoryComponent.slots`.
`EntityComponents.typed` builds a record once and keeps it until a group goes on or off, so a record
reads nothing but the live set. A record's `tryFrom` names the component and reads its fields
directly, which is what the field census credits. A component one class alone reads may stay on `Json`
in that class, as `minecraft:projectile` does in `Projectiles`.

**`AddonEntity` hands each concern to an object it holds.** Java's overrides and the tick stay on
the entity and pass the work in one line to the object that owns the concern's state: `Seats` (who
rides and where), `Steering` and `MountJump` (driving), `Leash`, `Combat` (a blow's follow-up and
`minecraft:shooter`), `Motion` (the movement components applied each tick), `Death`,
`Surroundings` (what the entity does to the blocks and mobs around it), `Interactions` (a player's
click), `Notices` (events noticed by comparing with the last tick), `Sensors`, `Trader`, `Stock`,
`Home`, `Taming`, `Breeding` and the rest. An override whose Java answer is the fallback hands that
answer to the object (`steering.driver(super.getControllingPassenger())`) or tests a nullable
answer (`seats.dismountOnTop()`). A new component's behaviour goes on the object of its concern; the
objects live in `entity/` beside the entity and reach it through package-private members, so none
of them is a static helper over the entity's data.

**Nothing global holds one pack's data.** Every geometry, animation and controller map belongs to the
pack it came from, because two add-ons can name a geometry the same thing.

**What a pack states about an item or an entity type is one record.** `registry.AddonItem` and
`registry.AddonEntityType` hold everything kept beside the registered item or type, rebuilt whole as
a set binds it, and `AddonItem.tryFrom(item)` and `AddonEntityType.tryFrom(type)` answer null for the
game's own. `AddonEntity.kind()` is an entity's record. A new item component or entity fact is a field
on the record, never a map of its own in `AddonItems` or `AddonEntities`.

**A pack's failures are reported, not swallowed.** An unimplemented script member, a sound file that
is missing, a command that does not parse: each is counted and shown, never thrown and never
silently dropped.

**A pack is parsed once per load, so each gap is counted once.** Most readers report what a pack
asks for and does not get as they parse. The converter, the registries, the conflict check, every
activation and the client all read the same `BedrockPack`, so a reader that more than one of them
calls parses through `BedrockPack.parsed(kind, parse)`, which keeps the first result for the life of
that pack object and hands it to every later caller. Those readers are the item, recipe, block,
biome, feature, feature rule, entity and spawn rule definitions, the item catalog, each trade table
by its path, `blocks.json`, the particles, `sounds.json`'s entity entries, `BedrockAssets` (both
halves) and the lighting and atmosphere collections. A memoised result is unmodifiable, because the
callers share it. A pack read again from disk is a new `BedrockPack` and a new load, which counts its
gaps again. `EntitySounds.readChanged` asks `MojangCopy` on each call, so a test marking an entry as
Mojang's still sees the mark. A reader that only the conversion calls (loot tables, dimensions,
textures) parses once anyway and keeps nothing. `AddonGameTests.aLoadCountsEachGapOnce` loads a copy
of the test pack twice, converting and then cached, and registers it again, counting the
`minecraft:connection` trait `tp:pillar` carries, which is reported.

**Every number a pack writes is read through `Json.number`.** Bedrock reads a pack leniently: a
numeric string and a boolean are numbers, and a list or a `range_min`/`range_max` object where one
number is asked for gives its first entry or its middle. A value that is none of those falls back
to the field's default and is named among the pack's answers, as Bedrock logs a content error and
takes the default. Nothing keeps a copy of that reading of its own. JSON no pack wrote (what this
mod saved or encoded, a script's arguments, a client's form answer) is read through
`Json.numberWithoutReport`, the same reading with no report, since a value there is no pack's to
answer for.

**A unit is named where a number crosses.** Bedrock counts in seconds, blocks a second and whole
blocks; Java counts in ticks, blocks a tick and, inside a model, sixteenths. Both sides of every one
of those is a plain decimal, so a conversion that is missing or applied once too often costs no error
and no warning: it reads as a number the pack could have written. `bedrock.behaviour.BedrockUnits`
holds the crossings that more than one reader needs, and its unit tests are the measurement. What to
check when reading a component for the first time:

- **A field whose name says a unit may not carry it.** `seconds_to_destroy` is a hardness, and
  `damage_per_tick` is the damage of one hit rather than a rate. Mojang's own numbers settle it: every
  vanilla entity writes four against lava, and four is what lava takes off each time it lands.
- **An acceleration crosses twice**, once for the distance and once for the time, so a particle's
  gravity of 9.8 blocks a second each second is 0.0245 blocks a tick each tick.
- **A chance stated per tick, asked once per interval, fires a fraction as often.** The sensors run
  every ten ticks, so what carries over is the chance of at least one success across the ten.
- **A default a pack leaves out is where a wrong value hides**, because nothing in any pack ever
  disagrees with it. The doc modules under `metadata/doc_modules/` carry Mojang's own default and
  type per field, which is what to read it against.

**Java's command tree stays Java's, and every Bedrock line goes through `/bedrock`.** The only
commands this mod adds to Java's tree are `/bedrock`, `/mcaddon` and the commands a pack's script
declares; it adds no option to Java's selector and changes no command Java has, so a Java data
pack's line means what it means without this mod. A script's command is the one exception to
`/bedrock` being the way in, because Bedrock's players type it as `/vn:menu`: `script.CustomCommands`
puts it into Java's tree under its namespaced name, which no command of Java's has, at the level
`PlatformCommands.requiring` maps its `permissionLevel` to and under the same `allow-cheats` rule
(`Cheats.declare` on the server's session). A name another mod's command already holds stays that mod's, and the script's
command is named among its pack's gaps and reached through `/bedrock` alone. The commands live as
long as the scripts that declared them: `CustomCommands.rebuilt` puts them into each command set the
game builds again on a data pack reload (the Bedrock tree too), and `forget` drops them as the server
stops. From 26.4 the command set already built when the scripts start holds no dispatcher, so the
command is converted alone through `ParseBox.fromFullTree` and `SuggestionBox.fromFullTree` and its
node hung under the root of each (`CommandBoxAccessor`), and every player is sent the new tree. A Bedrock command Java has not got is registered in the tree `server.BedrockTree` builds,
which holds Java's own commands beside them and an `execute` whose `run` looks there too, and
`/bedrock <line>` is the one way in, for an operator and for a Java data pack's function alike.

`server.PackCommand` is the interpreter behind it. `Functions.line` translates the line as the
add-on that wrote it, so a bare function name reaches that add-on's function through
`FunctionNames`, the caller's first; `server.SelectorTags` answers each `hasitem`, `haspermission`
and `has_property` with a tag that names the run and comes off when it ends; and the line is read
against the Bedrock tree. A converted function file holds `bedrock <the line>` for every line, with
a bare call another add-on also ships written as the id its own add-on reaches, and from 1.20.3
`/bedrock` queues the line onto the execution that is running it, so the command limit, a
function's depth and `execute store` hold across it.

**A function line is translated twice, once to report it.** `Functions.untranslatable` translates
every line of every add-on's functions as the mod starts, writes nothing and hands what each line
cannot do to the behaviour pack's `GapReport`, which `/mcaddon entities` prints. It runs
in `McAddon.onInitialize` after the entities, items and blocks are registered rather than inside the
conversion, for two reasons: a conversion that is cached never runs again, and a line naming a pack's
own item would read as naming one Java has not got before that item is in the registry. A line that
runs is reported again each time it runs, so the count beside a name is the lines plus the runs.

**What a player sees and may do is the client's own.** `/hud` and `/inputpermission` keep their
state per player on the server, in `server.PlayerHuds` and `server.PlayerInputs`, and send it to that
player's client alone as an instruction (`Channels.sendInstruction`, under each class's `KIND`)
holding a bitmask of `bedrock.hud.HudElement` or `bedrock.input.InputPermission`,
whose constants carry the numbers a script names them by. The client acts on it: `HudMixin` leaves a
hidden piece undrawn, `KeyboardInputMixin` lets go of a key whose input was taken away and
`MouseHandlerMixin` keeps the player facing the same way. Mounting and dismounting are decided by the
server, so `MountPermissionMixin` and `DismountPermissionMixin` refuse those there. `HudMixin` carries
three bodies: `Gui` up to 26.1.2 and `Hud` from 26.2 hold the same `extract*` methods from 26, and
before 26 the armour, the hunger and the air bubbles are drawn inline in `renderPlayerHealth` (the
air bubbles alone on 1.21.1), so the drawing calls inside Mojang's own profiler section of that name
are what is skipped there. A script's `ScreenDisplay` and `Player.inputPermissions` reach the same two
classes, so a command and a script never disagree about one player.

`/controlscheme`, a camera preset's `control_scheme` and `Player.setControlScheme` go through
`server.PlayerControlSchemes`, which keeps the chosen `bedrock.input.ControlScheme` per player and
works out the one in force against the camera `server.PlayerCameras` holds: the chosen scheme where
the camera allows it, else the preset's own, else the locked one, which is Java's. A camera change
works it out again, and the client is sent it as an instruction whenever it changes.
`client.PlayerControl` acts on it from `KeyboardInputMixin`, which hands it each tick's movement, and
`MouseHandlerMixin`, which hands it each mouse turn; under the schemes that turn the camera the
camera keeps a turn of its own, which the session's `PlayerCamera.apply` puts in place of the player's. Mojang's
table of the schemes each camera allows leaves out `minecraft:control_scheme_camera`, which allows
all five here, and publishes no rate for the side keys' turn under `player_relative`, which is half
a circle a second here. A script, an entity event, a timeline, a dialogue scene and a block hand their lines to
`PackCommand` directly, which runs each to its end in an execution context of its own with the
authority of a function, because the server's context runs a line queued during another command
only once that command is done. A new path that runs a pack's commands takes the issuing add-on's
namespace and a `CommandReport`, never a dispatcher directly, and a new Bedrock command goes into
`BedrockCommands`, never into Java's tree.

**Aim assist is picked on the client.** `server.PlayerAimAssists` keeps what `/aimassist` and a
script set, and sends the player an `AimAssistTargeting` (the settings, the preset and every category
it names, as `AddonAimAssist.targeting` resolves them) under `Channels.sendInstruction`, again whenever
the player's camera preset changes, because a camera preset's `aim_assist` overrides the command's
while it is set. `client.PlayerAimAssist` picks the target at the start of each client tick, and
`AimAssistPickMixin` lays it over every pick after it (`Minecraft.pick` from 26, `GameRenderer.pick`
before), where it becomes the hit result only within the player's reach. Ids are kept as
`identifierOf` reports them on both sides, so a preset naming either edition's spelling matches.
What Mojang does not publish, decided here: the cone reaches its X and Y angle either side of the way
the player faces, not across its whole width; a candidate is scored at the middle of its box; a
priority of 0 or below leaves a target out; a hand with no `hand_settings`, and an item with no
setting and no `default_item_settings`, use `minecraft:default`, which like `minecraft:aim_assist_default`
gives everything a priority of 1 and leaves nothing out; a target out of reach is marked but never
acted on. Before 26 the reticle is placed with the player's own field of view, which leaves out what
sprinting does to it.

**A server's identity is a key the client remembers.** `server.ServerIdentity` takes
`keys/server_identity_key.pem` in the game directory as the session's P-384 key when the server
starts, or generates one and keeps it in memory, and sends the public half to every joining client as
the `server_identity` instruction, but only while the running key is the saved one (`saved`, set as
the file is read or written by `serveridentity save` and cleared by `delete`). A generated key would
have every returning player asked to trust the server again after each restart, and Bedrock's own
documentation names that cost of a generated key. Bedrock's own server documentation says this much and no more: the
key identifies the server to clients, a generated key makes players re-accept server trust, and the
server validates the key at start. It does not say what a server does with a key that fails that
check, so a bad file is logged at `ERROR` and a generated key used. It publishes no wording for the
client's question either, so `client.TrustedServers` asks in plain words of its own (the
`mcaddon.server_trust.*` keys in `en_us.json`), keeps the trusted keys by the address the player
typed in `mcaddon_trusted_servers.json` in the game directory, and asks once the world is up with no
other screen open. Each server holds its key on its session (`ServerSession.identity()`), so a
dedicated server and a client's own world in one process present keys of their own. `ServerTrustClientGameTest` starts three servers on
one port with `Worlds.server(context, port)`, because every other server test takes a free port and
so a new address, which a client trusts without asking: one with no saved key that the client keeps
nothing of, one with the saved key it keeps, and one whose new key is asked about only once saved.

**A goal's waits are not counted in `tick()` calls.** The selector runs `canUse`, `canContinueToUse` and a running goal's `tick` only every second tick, unless the goal's `requiresUpdateEveryTick` is true. A wait a pack states in seconds is counted against `tickCount` or the game clock, or the goal asks for every tick when it also steers each one. `aGrazerEatsWhenItsTimeUntilEatIsUp` reads the first.

**A Java loot table's functions and conditions are written through `JavaLoot`.** 26.3 names both
types under `type`, holds functions under `modifier` and takes one `condition`, where older versions
use `function`, `condition`, `functions` and `conditions`. A table holding the other version's keys
loads with no error and with its functions and conditions dropped, so nothing else spells them.

**A gap and an answer are counted apart.** A command the game read and then declined, a selector that
matched nothing, a structure holding a chest this cannot fill: those are listed after the verdict
line rather than among the gaps, because counting them would make a pack asking an ordinary question
read as a pack this mod cannot serve. `/mcaddon scripts` still says everything was implemented.
A name a pack uses and none of its files declares is an answer too: an event the entity does not
declare (`EntityEvents.trigger`) and an effect name its client entity does not map (`AddonEffects`)
do nothing in Bedrock past a content log error, so `GapReport.undeclared` lists them apart. A
bone a clip played on one of the game's own mobs names that Java's model has no part for goes to
`GapReport.unknownBone`, worded as unchecked, because Bedrock's geometry of its own mobs is not
shipped and the bone may be Bedrock's (the villager's `held_item`) or the pack's own.

**Comments state a present truth about the code.** No edit narration, no "now" or "previously", no
pointers to files a reader cannot open, no restating the signature.

**Prose that leaves the repository stands on its own.** Commit messages, the README and code comments
are read by people who know nothing about how the change came about.

## Layout

```
settings.gradle.kts          Version list and vcsVersion
stonecutter.gradle.kts       Controller. Its body does NOT execute.
build.remap.gradle.kts       Obfuscated targets (1.20.1, 1.21.1) and the string replacements
build.named.gradle.kts       The 26.x targets, which Mojang ships unobfuscated
gradle/mod.gradle.kts        Shared build logic: toolchain, GraalJS bundling, checkstyle, checkTools
config/checkstyle/           Lint rules and the Stonecutter suppressions

tools/testpack/              The four add-ons the harness checks against, and the scripts building them
tools/verify/verify.py       End to end harness: drives a dev server and checks a conversion
tools/preview/render.py      Offline model renderer
tools/molang/MolangCheck.java  Molang conformance harness
tools/census/components.py   Coverage of Bedrock's published vocabulary, no pack and no game
tools/census/fields.py       The fields inside each entity component, against the ones read
tools/census/model.py        Coverage of the fields the geometry and animation readers act on
tools/census/commands.py     Coverage of Bedrock's published command dialect
tools/census/particles.py    Coverage of Bedrock's published particle format
tools/census/data.py         The same, for loot tables, recipes and trade tables
tools/census/packfiles.py    Coverage of the file kinds a pack may ship, against the ones read
tools/census/manifest.py     Coverage of the fields a manifest may carry, against the ones read
tools/census/declaration.py  Where a pack declares a component, against where the mod reads it
tools/census/ids.py          Which item and block ids Bedrock writes resolve to a Java one
tools/checkall.sh            Every check, in the order that fails fastest
tools/census/script.py       How much of the published script API this mod offers
tools/census/mojang.py       The bedrock-samples paths and the reader of Mojang's lenient JSON
tools/census/javasource.py   The Java source read for literals, switch labels and method bodies
tools/scene/scene.py         Scenes run inside the game, with nobody at the keyboard
tools/scene/zoom.py          One piece of a scene's picture, scaled up to look at
tools/capture/capture.py     Vibrant Visuals pictures before a rendering release, and what moved
tools/capture/bedrock_pair.py  The same scenes in Bedrock and in Java, side by side
tools/screenshots/shoot.py   The README and Modrinth pictures, taken again from a fresh run
tools/vvtour/build.py        The Vibrant Visuals Tour add-on, a stage per effect
tools/mojang/fingerprints.py The fingerprints of Mojang's own entries a pack may copy unchanged

src/main/java/at/ioexception/mcaddon/
  pack/                      Discovery, manifests, dependency order
  convert/                   Runtime conversion: Targa, Ogg repair, sounds, text, models, functions
  resource/                  The converted packs and how the game is told about them
  registry/                  Sounds, entities, items, blocks, spawns, worldgen and the creative tab,
                             what is registered and what is active
  sync/                      The add-on hand-over at join: the manifest, what a server serves and
                             both ends of a transfer
  bedrock/camera/            What `/camera` and `/camerashake` set, the presets and splines a pack adds, and the
                             easing curves they name
  bedrock/fog/               A pack's `fogs/` settings, as far as Java's one fog can carry them
  bedrock/hud/               The pieces of the heads-up display `/hud` names
  bedrock/input/             The kinds of player input `/inputpermission` names
  bedrock/molang/            Molang parser, evaluator, maths. Trig is in degrees.
  bedrock/model/             Geometry parsing, baking, render controllers
  bedrock/animation/         Animations, channels, player, controllers
  bedrock/entity/            Entity definitions, the animator that runs them, the query answers
  bedrock/behaviour/         Entities, items, blocks, recipes, loot, trading, spawn rules, filters,
                             and BedrockUnits, where a Bedrock quantity crosses into a Java one
  script/                    GraalJS host, the bridge, pack-declared commands, coverage
  structure/                 Bedrock `.mcstructure` reading, whose NBT is little endian
  worldgen/                  The feature types and the placement modifier Java has none of
  entity/                    The one mob class every add-on entity uses, and what it holds:
                             its trader, its seats and its sensors
  block/                     The block class that carries a pack's own states
  server/                    Server lifecycle, `/bedrock` and the tree it reads a line against,
                             entity events, property sync, and the NPC dialogue an
                             add-on's own screen is opened from
  gametest/                  The Mojang game tests, listed in the test mod's fabric-gametest entrypoint
  client/render/             Renderer, attachable layer, pass resolution, what only a client answers
  client/screen/             The screen a Bedrock form becomes, the add-on list and pack settings
  mixin/                     Pack repository source, the attachable layer, the camera and the fog
  platform/                  Every call whose spelling differs across versions, one class per theme
  network/Channels.java      Payloads, in both the 1.21+ and the older form

src/main/resources/assets/mcaddon/script/
  minecraft_server.js        The @minecraft/server surface, in JavaScript
  minecraft_server_ui.js     The @minecraft/server-ui surface
  minecraft_common.js        The @minecraft/common error types and shapes
  minecraft_math.js          The @minecraft/math vectors, arithmetic only
  minecraft_vanilla_data.js  The @minecraft/vanilla-data tables, read from the registries
  minecraft_server_gametest.js  The @minecraft/server-gametest surface: registrations, the Test
                                object, the sequence and the runner the server tick drives
  minecraft_server_admin.js  The @minecraft/server-admin surface: `config/` variables and secrets,
                             `dedicatedServer`, operators
```

**Every pack's script shares one copy of each module**, so `minecraft_server_admin.js` tells which
pack called by the first frame of the stack whose file sits under a pack's header uuid, which is
the folder `ScriptHost.load` puts a pack's scripts in. `script.ScriptConfig` maps that header uuid
to the script module uuid naming the pack's folder under `config/`. A game test server answers
`isDedicatedServer()` with true, so `dedicatedServer` is decided by the server's class instead.

`ScriptHost.MODULES` maps an import specifier to one of these files. A module is linked before any
of it runs, so a specifier a pack imports that is not in that map, or a named export missing from
one that is, ends that pack's whole script rather than the line that asked for it. Add the name
even when the mod cannot act on what the module offers.

A pack's `dependencies` entry for a script module is matched by `module_name` alone
(`ScriptHost.provides`), so a pack asking for any version of a module loads against the one surface
this mod offers. That surface follows the newest published packages, `@minecraft/server` 2.12.0
and `@minecraft/server-ui` 2.4.0 as `tools/census/fetch.sh --refresh` last fetched them; the
module test pack (`tools/testpack/modules/`) asks for those versions.

**An entity type crosses the bridge under its Bedrock id.** `AddonEntities.identifierOf` is what
the surface reports (`typeId`, `EntityTypes`, event payloads, families) and `AddonEntities.typeOf`
is what it accepts (spawns, queries, filters), with `BedrockEntityNames` holding the vanilla ids
the two editions spell differently in both directions. Compare two names through `identifierOf`,
never the raw registry key, or `minecraft:villager` and `minecraft:villager_v2` read as two types.

**So does a damage cause.** `bedrock.behaviour.DamageCause` holds Bedrock's causes against the
Java damage types that are the same harm, in both directions, for the types the running version's
`DamageTypes` declares. A cause Java has no type for is dealt as its stand-in and hears what the
stand-in hears. Every place a pack names a cause asks it, and nothing compares a cause against
`DamageSource.getMsgId()`, which is a death message key several types share: `campfire` and
`in_fire` are both `inFire`. The field census reads `name(plain, "text"` as a field read, so a
constant's Java types are listed before its flags.

**An equipment slot is read through `bedrock.behaviour.BedrockSlot`, in the vocabulary of the
place that names it.** Bedrock spells a slot four ways, and `BedrockSlot.tryFrom(written,
vocabularies...)` is the one reader of all of them:

- `COMMAND`: `slot.weapon.mainhand`, `slot.weapon.offhand`, `slot.armor.head`, `chest`, `legs`,
  `feet` and `body`, the command metadata's `EntityEquipmentSlot` and the `EquipmentSlot` JSON schema
  (`json_schemas/server/common/1.20.50/`). Entity and item components, `hasitem` and the Molang
  queries documented as taking `replaceitem`'s names use it. `slot.armor.torso` is the chest there:
  the documentation of `minecraft:entity_armor_equipment_slot_mapping` names it as the default before
  1.21.10, and no other published file writes it.
- `ITEM_SLOT`: `main_hand`, `off_hand`, `head`, `chest`, `legs` and `feet`, what `context.item_slot`
  answers and the Molang hand queries take (`doc_modules/molang.json`, and the vanilla attachables).
  Mojang documents each Molang query with one of the two vocabularies and says of neither that it
  refuses the other, so every Molang slot argument takes both.
- `FILTER`: `main_hand`, `head`, `torso`, `leg`, `feet` and `body`, the single slots among the
  `domain` options `doc_modules/entities.json` lists for `has_equipment`. There is no off hand there.
  `any`, `armor`, `hand`, `interaction_hand` and `inventory` name several slots, which
  `EquipmentDomain` reads (below).
- `SCRIPT`: `Mainhand`, `Offhand`, `Head`, `Chest`, `Legs`, `Feet` and `Body`, the script API's
  `EquipmentSlot`.

Decided where Mojang publishes nothing: a name is compared without regard to case in every
vocabulary. A name its vocabularies lack is no slot, and is listed among the pack's answers
(`GapReport.undeclared`, as `slot <name>`), since Bedrock logs a content error for a value outside
an enum. One of `replaceitem`'s names for a place holding several items (`slot.hotbar`) is no slot
and is not listed. The reader then does what it does with no slot: a filter test answers false, a Molang query
answers 0 or an empty name, a script call returns nothing, `protection_slot` is the head and the mapped second
equippable slot is the chest. `minecraft:wearable` requires its `slot` in Mojang's schema, so a
wearable naming none, or an unknown one, is an item worn nowhere.
The body slot has no `context.item_slot` name and no bone, since no published geometry binds to it.

**A filter's `domain` is read through `bedrock.behaviour.EquipmentDomain`, one slot or several.**
`EquipmentDomain.tryFrom(domain).stacks(entity, hand)` answers every slot of the domain, and
`has_equipment`, `has_equipment_tag`, `has_damaged_equipment`, `has_item_with_component`,
`actor_has_item_with_enchantment_in_slot`, `all_slots_empty` and `any_slot_empty` all ask it.
Mojang's filter documentation (`doc_modules/entities.json`) lists the options with no description,
so the groups are decided from the vanilla behaviour pack's own filters:

- `armor` is the head, torso, leg and feet slots and the body slot. Mojang's wolf asks
  `has_equipment` and `has_damaged_equipment` for `wolf_armor` under `armor`, and wolf armour is in
  the body slot.
- `hand` is the main hand and the off hand. Mojang lists `main_hand` beside it as a single slot, so
  `hand` is more than that one.
- `inventory` is what the entity carries. For a player that is the 36 slots of the inventory, the
  hotbar included, and not what is worn. For an add-on entity it is its `minecraft:inventory` slots
  (`Stock.slots`). For a Java mob it is its own container (`InventoryCarrier`, or a `Container`
  entity) and the saddle and body slots: Mojang's horse, camel and nautilus ask `inventory` for
  their `saddle`, its horse for `minecraft:horse_armor` and its llama for its `carpet`, which Java
  keeps in those two slots. So a horse's armour answers `armor` and `inventory` both. A Java
  horse's chest is not read, since Java gives no access to it that every version shares.
- `any`, the default, is the hands, the armour and the inventory. No vanilla filter relies on it.
- `interaction_hand` is used by no vanilla filter. Decided here: it is the hand a player is using
  on the entity, which `Filter.Context.ofInteraction` carries for `minecraft:interact` and
  `minecraft:healable`, and the main hand in every other context. While an interaction is asked
  about, that one hand is also the interacting player's `hand` and the hand share of its `any`,
  because Java asks about an interaction once per hand and the interaction then swings, damages
  and uses up that hand's item. Mojang's interactions ask `hand` of `other`, and a Bedrock player's
  off hand takes few items. The entity that is used keeps both hands.

A test over several slots holds when one slot passes it: one slot holds the named item, the tagged
item, or the named item damaged (the item and the damage in the same slot). An operator of `!=`,
`not` or `<>` turns the whole answer round, so it asks that no slot of the domain holds the item.
Mojang's horse asks `inventory` `not` `saddle` before it takes a saddle and its zombie asks
`armor` `not` `minecraft:leather_tier`, and neither means anything read as "some slot holds
something else". An empty `value` of `has_equipment` names an empty slot, so over several slots it
asks for one that is empty, as `any_slot_empty` does. Mojang publishes nothing on an empty value,
and this keeps one rule for every value. `all_slots_empty` is true of a domain with no slot on
that entity, such as the inventory of a mob that has none, and `any_slot_empty` false.

**A slot counts only where the entity can wear something in it**, for every one of those tests, so
a zombie in full armour has no empty armour slot and a wolf with no armour has one. A slot holding
an item always counts. An empty one counts when `PlatformRegistries.wearsIn` holds: Java's
`LivingEntity.canUseSlot`, and for the body and the saddle slot also some registered item whose
`Equippable` component names that slot with an allow list holding the entity's type.
`canUseSlot` alone does not decide it, since Java answers true for every slot of a zombie and
leaves the body and saddle slots to the item (`wolf_armor` allows wolves, horse armour
`#can_wear_horse_armor`, a saddle `#can_equip_saddle`). An add-on entity's body or saddle slot
also counts when a `minecraft:equippable` slot of its live set takes an item Java puts there.
Before 26 every slot counts. The item scan reads every registered item, so a server keeps its
answer per entity type in `ServerSession.wearableSlots`, worked out the first time a type is asked
about and forgotten at `END_DATA_PACK_RELOAD`, since item components and entity type tags come
with the server's data. An entity in a level with no server is answered by the scan itself.

`has_same_equipment_in_slot_as` is the exception: Mojang documents that it "only
supports specified slots", so under a domain naming several, its default `any` included, it
answers false and the domain is listed among the pack's answers (`GapReport.undeclared`).
`EquipmentDomainGameTests` reads each domain back off a zombie, a wolf, a horse, a villager, a
player and `tp:packer`.

**So does an item and a block, everywhere a pack names one.** `AddonItems.named` and
`AddonBlocks.named` (or `AddonBlocks.stateOf`, where Bedrock's states pick the block) are what a
name from a pack becomes, and `AddonItems.identifierOf` and `AddonBlocks.identifierOf` are what the
game's own item or block state is reported and compared as. `BedrockItemNames` and
`BedrockBlockNames` hold the spellings in both directions, with `DataValues` for the families a data
value or a named state picks a member of. A Bedrock id may be a Java block in a state of its own, so
the way back starts from a `BlockState`: a lit furnace reports itself as `minecraft:lit_furnace`. A
command line is translated through `BedrockBlockNames.Resolved.command`, which writes only the
properties the pack named, because a test for a block asks about those and no others.

**Every name map reads `x` and `minecraft:x` alike, and leaves another namespace alone.** The maps
are `convert/NameMap` (`EFFECTS` and `BIOMES`, a table each way), and `BedrockEntityNames`,
`BedrockItemNames`, `BedrockBlockNames`, `BedrockSoundNames` and `BedrockParticles` where a name
needs rules or a registry lookup past a table. Each takes the bare path through `Names.vanilla`, so
no caller strips a namespace before asking. A split Bedrock identifier becomes a registry id through
`Names.Identifier.registryId`.

## Attribute ceilings

`max` on `minecraft:movement`, `minecraft:follow_range` and `minecraft:knockback_resistance` is the
most the attribute comes to on that entity, which is what Microsoft's component pages say ("Maximum
movement speed this entity can have", "The entity will not pursue targets beyond this range",
"Maximum potential knockback resistance for this entity"). Java's ceiling is
fixed per attribute, so `AddonEntity.getAttributeValue` takes the lower of Java's value and the live
component's `max`, modifiers and effects included. A component stating no `max` caps nothing. Every
vanilla declaration states a `max` equal to its `value`, so a pack sees the ceiling only once a
modifier or an effect lifts the value. The three `BehaviourGameTests.a*CeilingHolds*Down` tests lift `tp:capped` past it.

## Attributes a group states

`minecraft:health`, `minecraft:movement`, `minecraft:follow_range`, `minecraft:knockback_resistance`,
`minecraft:luck`, `minecraft:flying_speed` and `minecraft:horse.jump_strength` set their attribute's
base value from the live component, in `StatedAttributes.refresh`. Mojang writes
`minecraft:health` into 15 groups, `minecraft:movement` into 38 and `minecraft:knockback_resistance`
into 17 (a baby's speed, a tamed wolf's health). `minecraft:attack` and the three medium speeds are
read live elsewhere. Mojang publishes nothing on what a group leaving does, so this is decided here:

- The attribute is set only when the live component body changes, so a value breeding inherited
  stays until a group brings or takes the component. An entity read back from storage keeps its
  saved attributes and only records what it carries.
- With no group stating the component, the attribute takes the type's value: the top level's, or
  the attribute's default where the top level states none (16 for the follow range, 0.42 for the
  jump, 0 for luck and knockback resistance).
- The health ceiling is `max`, else `value`. A group bringing `minecraft:health` sets the health to
  its `value`, as the tamed wolf's group takes it from 8 to 40, which is what Java's taming does
  too. Any other change of the ceiling only keeps the health under it.

`BehaviourGameTests.aGroups*HoldsWhileTheGroupDoes` switch `tp:ember_stated` on and off.

## Census reasons: misc

- `minecraft:area_attack` `death_message_override` deals the blow through `entity.WordedDamageSource`,
  a `DamageSource` whose `getLocalizedDeathMessage` answers the pack's key. Mojang publishes no
  arguments for the key, so it takes Bedrock's death message order: the victim, then the killer when
  the blow names one. `DeathMessageGameTests` reads the key off a pig's `CombatTracker`.
- `minecraft:area_attack` `cause` is the damage type the blow is dealt as. Mojang's documentation
  names `none` for a cause that is invalid, and is read here as `none` for a missing one too, since
  every vanilla declaration states one. Whether the blow names the attacker is
  `use_self_as_damage_source` alone, whatever the cause. `tp:scorcher` deals fire.

## Census reasons: nav

`entity/WalkingNavigation` is the ground navigator of every add-on entity that walks. Its evaluator
is Java's `WalkNodeEvaluator` with three refusals and one price laid over the nodes Java places;
`blocks_to_avoid` is answered by `AvoidedBlockMixin` on every evaluator, as described above.
`tp:wayfarer` carries one group per field and `PathingGameTests` reads each back off a planned path.
Mojang publishes the fields and one line each, so these rules are decided here:

- `avoid_portals` refuses a node whose own block or the block under it is in Java's
  `minecraft:portals` tag.
- `can_jump` false plans no step up a block: the evaluator is given a jump size of nothing.
- `is_amphibious` false refuses a node on the bottom with water over its head, for a mob that does
  not float. A mob already in water may still plan through such nodes, so it can walk out.
- `using_door_annotation` is in no schema or document. All 43 vanilla entities writing it write
  true. It is read as: true, the default, lets a carried `minecraft:annotation.open_door` or
  `annotation.break_door` open the path through a closed wooden door; false leaves doors to
  `can_open_doors` and `can_break_doors`. Mojang's vindicator states the break door annotation and
  no `can_break_doors`, so without this its break door goal never found a door on its path.
- `can_path_from_air` (default false, as documented) lets `minecraft:navigation.fly` and `hover`
  plan from the air through `Pathing.AirNavigation`; without it they plan only on the ground or in
  a liquid. Every vanilla fly and hover entity states it true. `navigation.float` keeps Java's
  flying navigator, which plans from anywhere.
- `minecraft:preferred_path` prices a node at its ground block's cost (`default_block_cost` for a
  block in no list) plus `jump_cost` for a step up, and the node costs the larger of that and Java's
  own price for its kind of ground. Java gives a node one price whichever neighbour reaches it, so a
  node first reached by a step up keeps the jump cost for that search.

Java's search stops at a walked distance of the follow range and counts a node's walk from the last
neighbour that looked at it, so a priced search can fall short where an unpriced one reaches.
`aJumpCostSendsAWalkRoundARidge` gives its wayfarer a follow range of 64 for that reason.

## Census reasons: physics

`tp:bobber` carries one group per field of `minecraft:physics`, `minecraft:buoyant`,
`minecraft:behavior.float`, `minecraft:movement.sway` and `minecraft:breathable`, and `tp:shoaler`
one per new `minecraft:flocking` field. `PhysicsGameTests` reads each back. Java moves a mob only
while its AI runs (`LivingEntity.aiStep` calls `travel` behind `isEffectiveAi`), so these tests turn
the AI on, and the test structure may be turned, so a test measures along the way between two of its
own blocks (`along`).

- `has_gravity` false is answered by `AddonEntity.isNoGravity`, so it is never written into the
  entity's saved `NoGravity`. `has_collision` false sets `noPhysics`. Mojang's fish declare gravity
  off and still fall when out of water; that is their own class in Bedrock, and a pack entity
  without one floats, which is what the Bedrock wiki's dummy entities rely on.
  `push_towards_closest_space` calls `Entity.moveTowardsClosestSpace` while the box is inside a
  block, as Java's item does.
- `minecraft:buoyant` is `entity/Buoyancy`. Mojang publishes no arithmetic, so: each tick in a named
  liquid lifts by `base_buoyancy` times 0.03; `bobbing` lets gravity pull the entity back once it is
  out; `none` stops the lift once its eyes are out, so it holds at the surface; `waves` (the default)
  bobs and, at `big_wave_probability` a tick, adds `big_wave_speed` times the lift; `apply_gravity`
  false takes gravity away while afloat; `can_auto_step_from_liquid` false undoes Java's 0.3 step
  out onto a bank (`LivingEntity.jumpOutOfFluid`, which every Java mob takes); and
  `drag_down_on_buoyancy_removed` is taken off the vertical speed, in blocks a tick, as the
  component leaves an entity afloat.
- `minecraft:behavior.float` is `StayAfloatGoal`. It holds the controls `control_flags` names, none
  by default as the schema says, so a rider controlling the vehicle does not stop it the way Java's
  JUMP flag would. With `sink_with_passengers` it makes no stroke while it carries anyone.
  Passengers are put off once the head has been under water for longer than
  `time_under_water_to_dismount_passengers`, at once by default, as the documentation says.
- `minecraft:movement.sway` is `SwayMoveControl`: Java's smooth swimming, pushed across the way to
  its target by `sway_amplitude` blocks a tick at the peak of a sine whose phase moves
  `sway_frequency` radians a tick. Mojang publishes no formula.
- `low_flock_limit`: a flock that with the entity numbers fewer does not steer it.
  `use_center_of_mass` false (the default) pulls towards the nearest flockmate; true towards the
  middle of the flock.
- `totalSupply` and `suffocateTime` are spellings Microsoft Learn still lists beside `total_supply`
  and `suffocate_time`, and Mojang's allay writes them, so `totalSupply` is read.
  `generates_bubbles` (default true) lets one bubble rise from the eyes every ten ticks while they
  are under water; Mojang publishes no rate.
- `suffocate_time` stays unread. The Minecraft Wiki's damage page names one drowning rate and no
  edition difference: a hit of 2 when the air reaches -20, then back to 0, a mob's first hit sixteen
  seconds under water. Every vanilla mob writes 0 and the player -1, and 0 read as the floor of the
  air count in seconds or in ticks would hit a pig at fifteen seconds and then every tick, so the
  value sets no rate a pack sees and Java's `shouldTakeDrowningDamage` stands.

## Census reasons: trade

`tp:haggler` (`HagglerGameTests`), `tp:packer` (`PackerGameTests`), `tp:foal` (`FoalGameTests`) and
`tp:settler` (`SettlerGameTests`) carry the fields below, one group each. Decided where Mojang
publishes nothing:

- **A trade table's `display_name` is a key of the pack's text**, as Mojang's `entity.villager.armor`
  is, so the trading screen's title is `Component.translatable` of it. With both trade components
  on, `minecraft:trade_table` is the one traded by and titles the screen.
- **`behavior.trade_interest`** holds up the results of the offers whose cost is the item the
  customer holds, in table order, turning to the next every `carried_item_switch_time`, and puts the
  ware away once the customer has held nothing it buys for `remove_item_time`.
- **`persist_trades`** keeps the offers whole, uses included, through a transformation into an
  entity with no table, and that entity hands them on until one with a table trades by them.
  **`convert_trades_economy`** gives an `economy_trade_table` its fresh offers, and each takes the
  result components (enchantments, custom data) of the old offer with the same cost and result
  items; uses are not carried.
- **A cure is the transformation a player started.** The player who raised the event adding the
  transformation's group cured the trader, delayed or not. `cured_discount` adds Bedrock's minor and
  major gossip for that player, capped at `max_cured_discount`; both default to `[-25, -20]`, which
  are Java's own cure gossip and ceilings (`GossipType` `MINOR_POSITIVE` and `MAJOR_POSITIVE`). The
  price is Java's `Villager.updateSpecialPrices`: a reputation of minor plus five times major moves
  each offer by the reputation times its price multiplier, for that player only, until the screen
  closes. The gossip decays as Java's does (see `## Census gap: cure-decay`).
  `aCuredTraderPricesByItsOwnDiscountAndCap` cures into `tp:haggler_cured_frugally`, whose values
  differ from the defaults, so a default standing in for either field changes the price. `use_legacy_price_formula` and the nearby cure fields are not read.
- **`container_type`** opens Java's chest grid in whole rows (at most six) over the slots, the cells
  past the last slot shut: `container`, `minecart_chest`, `chest_boat`, `hopper` and
  `minecart_hopper` on any use, `horse` only to a crouching player, `inventory` never. Java's horse,
  hopper and minecart menus belong to their own entity classes. A player riding a `horse` one opens
  it with the inventory key as well, as the next section says.
- **`can_be_siphoned_from`** decides the entity's class at registration: a type any of whose
  inventories may be siphoned is built as `SiphonedEntity`, a Java `Container`, because Java's hopper
  and Lithium's both find entity containers by class. Its slots face a hopper only while the live
  inventory says so, both ways, as Bedrock's chest minecart does; otherwise it is a container of no
  slots, which also stops a hopper under it picking up dropped items.
- **`additional_slots_per_strength`** with `minecraft:strength` gives that many slots per point of
  strength, at most `inventory_size`.
- **`blend_attributes`** false turns off the blending `parent_centric_attribute_blending` asks for.
- **`minecraft:dweller`** is `entity/Dwelling`. An `inhabitant` (the role Mojang's villager has and
  the Bedrock wiki says claims a bed and a bell) that `can_find_poi` takes a ticket on the nearest
  free bed, bell and job site within 48 blocks, Java's `AcquirePoi` range, every
  `update_interval_base` plus up to `update_interval_variant` ticks (60 and 40 where unstated, as
  every vanilla dweller writes them), and gives them back when it dies or is discarded. The entity
  keeps its tickets in `entity/PoiClaims`, which it holds as it holds its `Trader`. The other
  roles claim nothing. What each counts for is under `## Census gap: dweller-roles`.
  `preferred_profession` narrows the job site to that Java profession's (`stone_mason` is `mason`,
  the other names lose their underscores). `SleepGoal` and `WorkGoal` go
  to the claimed bed and job site first.

## Panic

`minecraft:behavior.panic` is `entity/PanickingGoal`, read from the Bedrock client. An empty
`damage_sources` list is the client's own eighteen causes (`DEFAULT_CAUSES`). The goal starts when
the entity was hurt in the last 40 ticks (Java forgets its last damage source after as long) and
either a living attacker dealt the blow, which `ignore_mob_damage` refuses and the cause list is not
asked about, or the blow's cause is listed. `force` skips that question. It goes on while the entity
still counts as hurt or its path is not finished, picking a new spot each time it arrives.
`GoalGameTests.aLivingAttackersBlowStartsAPanicWhateverItsCausesList` hits `tp:brute_jumpy`, which
lists only falling, with a pig.

## Census reasons: goals

`tp:rover` carries one group per field and `RoverGameTests` reads each back.

- `minecraft:behavior.mount_pathing` is `MountPathingGoal`, on the mount. Java moves a mob-ridden
  mount only through a goal of the rider's that walks (`Mob.getNavigation` hands the rider the
  mount's navigator), and `Mob.updateControlFlags` switches the mount's own moving goals off, so a
  rider with a target and no walking goal of its own left the mount standing. The goal holds the
  controls `control_flags` names (none by default), walks to the controlling rider's target at the
  mount's `speed_multiplier`, sets that speed every tick ahead of the rider's goals, and stops inside
  `target_dist`. Mojang publishes nothing on `track_target` false beyond the one line, so such a
  walk goes to where the target stood as it began and ends there.
- `minecraft:home` `home_block_list`: Mojang documents that the home restriction is removed once no
  listed block stands at the home position. Here the home restricts the entity only while a listed
  block stands at `Home.position()`, the block the entity's feet were in as the component arrived,
  asked as the component arrives and on every sensor pass, so a broken block lets go within ten
  ticks and one put back holds the entity again. An entity spawned in the open has no listed block
  at its home and is not held, which is what a bee summoned away from a hive is.
- `minecraft:behavior.avoid_mob_type` is `AvoidMobsGoal`, which takes only the spot finding from
  Java's `AvoidEntityGoal`. Without `ignore_visibility` a candidate has to be in line of sight. The
  flight lasts until the entity is `max_flee` blocks from what it fled, planning a new spot within
  `avoid_target_xz` and `avoid_target_y` each time it arrives, and runs at the sprint speed inside
  `sprint_distance`. `remove_target` clears the target as the flight starts, `avoid_mob_sound` is
  made then and every `sound_interval` seconds (the schema's unit), and `on_escape_event` is raised
  when the flight ends at `max_flee`, its `target` naming the fleeing entity (`self`) or what it fled.
  Mojang documents `probability_per_strength` only as a chance to stop avoiding "based on that
  entity's strength". Decided here, after Java's wolf, which flees a stronger llama more often: a
  candidate carrying `minecraft:strength` (a pack's own, or a Java llama's `getStrength`) is fled at
  `probability_per_strength` times its strength, rolled each time the goal looks, and one carrying
  none is always fled.
- `minecraft:behavior.tempt` `tempt_sound` is made as the entity is tempted and every
  `sound_interval` seconds while it stays so. Mojang's documentation says ticks, but its strider
  states 2 to 5, a sound several times a second in ticks, where its cat's 0 to 100 reads as seconds
  too. The Bedrock client reads seconds (read from it). Its `within_radius` of nothing or less is 16
  blocks and an unset or negative `stop_distance` 1.5, as the client takes them
  (`ComponentGameTests.temptationWithNoStatedReachReachesSixteenBlocks`).
- `minecraft:behavior.follow_owner` `ignore_vibration` false holds the follower back for 600 ticks
  after it hears a note block play within 16 blocks (`Disturbances.sinceNoteBlock`, fed from
  `ServerLevelGameEventMixin` by `GameEvent.NOTE_BLOCK_PLAY`). Mojang does not say what vibration
  counts. The allay is the one vanilla entity stating false, and Java's allay listens for note
  blocks alone, over 16 blocks, and keeps a liked note block for 600 ticks (`AllayAi.hearNoteblock`).
  A movement vibration would hold an allay back whenever its owner walked.
- `minecraft:behavior.drink_potion` is `DrinkPotionGoal`, Java's wandering trader's `UseItemGoal`
  shape: the potion is put in the main hand and used for its use duration, its effects land through
  `LivingEntity.completeUsingItem`, and what the hand held before comes back. `speed_modifier` is
  added to the movement speed while drinking (`PlatformMobs.drinkingSlowdown`), as Java's witch adds
  -0.25 while it drinks, and Mojang's witch states the same -0.25. The goal holds only the controls
  `control_flags` names, as `drink_milk` does. A per tick `chance` is weighed over the two ticks the
  selector waits between asks.
- `minecraft:shooter` `magic` stops a ranged attack while the entity is drinking, as Java's witch
  throws nothing while `isDrinkingPotion`.
- `minecraft:behavior.sleep` `sleep_collider_width`, `sleep_collider_height` and `sleep_y_offset`
  shape the box while the entity sleeps. `LivingEntity.getDimensions` is final and answers the
  sleeping pose with a fixed fifth of a block, so `AddonEntity` overrides `Entity.makeBoundingBox`.
  Mojang does not say what the offset is measured from. Here it is the floor of the bed's block,
  because Java places a sleeper 0.6875 above that floor and Mojang's villager states 0.6 with a
  height of 0.3, which then rests on the mattress.

## Census gap: ride-inventory

The inventory key of a player riding an add-on mount opens the mount's slots (`StockMenu`) while its
live `minecraft:inventory` has `container_type` `horse`, and the player's own inventory otherwise.
Java decides this on both sides by the vehicle's class (`HasCustomInventoryScreen`): the client's
`MultiPlayerGameMode.isServerControlledInventory` sends `OPEN_INVENTORY` instead of opening
`InventoryScreen`, and `ServerGamePacketListenerImpl.handlePlayerCommand` opens the vehicle's screen.
Mojang states the horse inventory inside the tamed group (`horse_tamed`, `donkey_tamed`,
`llama_tamed`, `camel_adult`), so a class chosen at registration would answer for an untamed mount
too. `RiderInventoryKeyMixin` answers the client's question with `Stock.opensToRider`, read off
the groups the server mirrors to it, and `RiderInventoryMixin` opens the slots on the server through
`openToRider`. Mojang's docs and the Bedrock wiki say only that `horse` is a container type; the
Minecraft Wiki's horse page says a player opens a horse's inventory by riding it and pressing the
inventory key, or by crouching and using it. Nothing published says what the key does on a mount
with no horse inventory, so it opens the player's own, which is what Java does on any vehicle that
has no screen. `restrict_to_owner` is not read on this path, as on the crouching one.
`RiderInventoryClientGameTest` rides `tp:saddler` with no inventory, a horse one and a chest one and
reads which screen the key opened.

## Census gap: cure-decay

`entity/CureGossip` holds a cured trader's gossip per player and decays it by Java's rule, read off
26.2's `Villager.maybeDecayGossip` and `GossipContainer`: once the game time (not the time of day)
is a day of 24000 ticks past the last decay, each value shrinks by its `GossipType.decayPerDay`, one
for minor positive and none for major positive, and a value under two is forgotten. A pack writes
Bedrock's values as negative discounts, so the size shrinks and the sign stays. Mojang's
`cured_discount` documentation says the pair is the minor and major positive gossip and says
nothing on decay, and the Minecraft Wiki gives no Bedrock rule of its own, so Java's rule stands.
The clock starts at the cure, which lands on the entity the transformation just made, as Java's
cured villager starts its clock on its first tick; a saved trader with no clock starts one on its
next tick without decaying. The last decay is saved as `cure_decayed` beside `cured` in the trader's
`AddonState.trading` entry. `CureDecayGameTests` puts that time a day back and reads the entry in
again on each of thirty ticks, and the curer's bread goes from two emeralds to three.

## Census gap: dweller-roles

`tp:townsfolk` carries a `defender` and a `passive` group and `DwellerRoleGameTests` reads each back.
Mojang documents the four roles by name only. Its own files decide the rest:

- **`defender`** is the role of the iron golem a village made (only Mojang's `minecraft:village_created`
  group carries the dweller), and Bedrock lets a village make a golem only while it holds fewer
  than its villagers call for. Java's villager wants no golem while `GolemSensor` has seen one, so
  `GolemSensorMixin` counts a defender among what the villager sees as a golem.
- **`passive`** is the cat's role, and Bedrock caps a village's cats by its beds. Java's
  `CatSpawner.spawnInVillage` adds a cat while fewer than five stand within 48 blocks across and 8
  up or down, and `CatSpawnerMixin` counts the passive dwellers in the same box among them.
- **`hostile`** is the role of a raid's raiders. Java's `Raid` holds only `Raider`, so it changes
  nothing here. The reason is in `REASONS` in `tools/census/fields.py`.

## Census gap: avoid-entries

Each `entity_types` entry of `minecraft:behavior.avoid_mob_type` is a mob descriptor
(`MobDescriptor.json`), and `AvoidMobsGoal.Entry` reads all of its fields: `max_dist`, `max_flee`,
`max_height`, `walk_speed_multiplier`, `sprint_speed_multiplier`, `must_see`,
`must_see_forget_duration`, `check_if_outnumbered`, `cooldown`, `reevaluate_description` and
`priority`. A flight runs on the entry that chose what is fled. `ShirkerGameTests` reads each back
through `tp:shirker`. Mojang publishes the fields and not how they meet the goal's own, so:

- **Reach.** The goal's schema gives its `max_dist` a default of 3 and the descriptor's a default of
  16. No vanilla entity relies on the 3: of the 28 that declare the goal, every entry but three
  states its own `max_dist`, and of those three the phantom and the wandering trader state one at the
  top (16 and 6). A cap of 3 at the top would hold every vanilla mob to 3 blocks, which their
  entries of 6 to 24 contradict. So an entry's field comes from the entry, then from the same field
  at the top, then from the descriptor's default of 16; the goal's 3 is never used. The same chain
  holds for `max_flee` and the two speeds.
- **Sight.** An entry stating `must_see` decides for itself; one stating none sees through walls
  only under the goal's `ignore_visibility`. `must_see_forget_duration` ends a flight from something
  out of sight that long, and only under an entry stating `must_see` true, as the descriptor says.
- **`check_if_outnumbered`** flees only while more entities within the entry's reach answer its
  filters than there are of the entity's own type there, itself included, which is Java's
  `piglinsOutnumberHoglins` and `hoglinsOutnumberPiglins` rule.
- **`cooldown`** counts from the end of a flight the entry chose, and holds that entry alone.
- **`priority`** orders entries the way a goal priority does: the lowest wins, then the nearest
  candidate. **`max_height`** below nothing leaves the height unbounded.
- **`reevaluate_description`** ends a flight once what is fled stops answering the entry's filters.

## Vibrant Visuals: the active set's settings

The Vibrant Visuals passes read what the add-ons give them from `client/render/VibrantSettings`, an
immutable record built once from the active set each time one becomes active
(`ActiveAddons.onActivate` in `McAddonClient.follow`), and never from `ActiveAddons` itself. It holds
the grade of each biome (`ColourGrading.Grades`), the water of each biome and the caustics
(`WaterMedia.Waters`), the atmospherics and lighting collections (`SkyScattering.Atmospheres`), the End
flashes (`EndFlash.Flashes`) and the shadow style (`bedrock.ShadowStyle`). Each part reads its files
and answers its questions itself; a pass asks `VibrantSettings.active()` and reads one record for the
whole frame. A new kind of Vibrant Visuals file is one more part there. The readers still go through
`BedrockPack.parsed` and `MojangCopy`, so the gaps are counted once per pack as before.

## Vibrant Visuals: Bedrock's default visuals

Bedrock draws Vibrant Visuals from its own resource pack's `atmospherics/`, `lighting/`,
`color_grading/`, `water/` and `fogs/` files and the client biome files naming them, and lights its
own blocks with the texture sets in `textures/blocks/`. Nothing of Mojang's may ship in the jar or
the repository, so a client downloads them from Mojang's public `bedrock-samples` on GitHub, once the
player agrees (`client.download`):

- **Asked first.** `DownloadConsent` asks once, on the first title screen with Iris installed or when
  Vibrant Visuals is first chosen, with `client/screen/DownloadConsentScreen`: the mod's framed panel
  (`Panels.framed`) with a line on why and one on where from, the two downloads with their sizes
  right-aligned and what each holds in grey under it, and three answers that say what they get:
  Download all (170 MB), Visual files only
  (0.24 MB) and Not now (Escape). The answer is recorded before the next screen opens, since the
  title screen's hook would otherwise ask again. `config/mcaddon-downloads.json` records that it was asked; the answer is the two
  options, "Download Default Visuals" and "Download Block Materials", in the
  advanced group, off by default. Turning one on later asks again for that download alone. Nothing is
  sent while an option is off, not even a check of the remote.
- **Progress.** `MojangDownload` is one constant per download, holding its option, its
  `DownloadProgress` and its thread. Progress counts bytes, with the speed smoothed over three
  seconds (sampled at most every quarter second, so the speed and the time left show once one sample
  is taken), as `42.1 of 170.0 MB, 8.3 MB/s, 24 %, 15 s left`. Agreeing opens
  `client/screen/DownloadProgressScreen`, a row per download with its name, a bar and that line, and
  Play while it downloads and Cancel; once all are done it says Done and its Done button puts the
  files to use (the block materials reload the resources then). While Graphics Mode is Classic it also
  offers Turn On Vibrant Visuals, which does what Done does and chooses the mode; without Iris a line
  says Vibrant Visuals needs it for most effects. A failure is named in red, with Retry
  and Not now, and a grey line over the buttons says that Not now keeps the download on and the next
  start tries again (`MojangDownload.start` at `CLIENT_STARTED`). Cancel turns the options off and saves `options.txt`; a file is written whole or not at
  all. Escape on a finished download does what Done does. Turning a download off interrupts its
  thread, and turning it on again starts a new one at once: a thread that `running` no longer names
  stops at its next check and changes nothing. Turning one download on always asks, also while the
  other runs. The toast at the end says whether what was fetched is in use yet: the visual files only
  in Vibrant Visuals, the block materials once the resources reload. Asking again while
  a download runs, from the settings or the title screen, opens that screen. Toasts show the same
  line only while the screen is not open, and the option's tooltip shows it too. **Retry Downloads**
  in the Vibrant Visuals options appears after a failure; on Sodium's page it is a button that is
  greyed out while nothing has failed. A failure reaches the player as a sentence
  (`resource.DownloadFailure.describe`: connection, HTTP status, checksum, disk, archive, else "see
  the log"), naming GitHub for its hosts and any other source by its host, and the log as a `WARN`
  with the exception. An open options screen is built again when Use Bedbug Vibrant or Retry
  Downloads should come or go (`VibrantOptions.refreshScreen`). Success is one `INFO` line. The
  User-Agent is `Bedbug/<version>` and nothing else of the player is sent.
- **The default visuals.** `src/main/resources/mcaddon/default_visuals.tsv` names the commit and, per
  file, its path, SHA-256 and size. `python3 tools/mojang/default_visuals.py` writes it from
  `scratchpad/bedrock/bedrock-samples` at the tag of the engine version followed
  (`PackManifest.KNOWN_ENGINE`; v1.26.70.3 now). One GET per file the cache lacks, six at once, to
  `raw.githubusercontent.com/Mojang/bedrock-samples/<commit>/<path>`: 221 files, 0.24 MB, under a
  second on a fast line. A file whose bytes differ from the list is refused. Each file is written
  beside its place and moved in. Cache: `<game dir>/.mcaddon/default-visuals/<commit>/resource_pack/`.
  Once held, the client thread reads the settings again, so a world already open takes them at once.
- **The block materials.** One GET of `codeload.github.com/Mojang/bedrock-samples/zip/<commit>`, about
  170 MB, read as a stream: only the entries `block_materials.tsv` lists are hashed and written, the
  rest is never stored. They are converted into labPBR `_n` and `_s` maps under Java's block texture
  names (`resource.BlockMaterials`), and offered as the lowest resource pack, under every add-on
  (`AddonPacks.lowestResources`), which records the pack it last offered. While the resources hold
  another pack than the option asks for (a new one, or one turned off), a resource reload is made on
  the title screen with nothing loading; in a world the change enters with the next reload the game
  makes or with Done on the progress screen. Turning the option off reloads at once wherever the
  player is, so "Off" means not used.
- **When.** At `CLIENT_STARTED`, for each option that is on. A dedicated server never downloads:
  nothing on a server reads these files.
- **Tests.** A development run reads `-Dmcaddon.downloadSource=<url>` in place of GitHub, serving files
  under `raw/<commit>/` and archives under `zip/<commit>`. `DownloadConsentClientGameTest` runs a
  server on 127.0.0.1 there, serving the staged files and the staged block materials as one archive,
  and asserts that Not now sends nothing, that Download opens the progress screen counting megabytes,
  and that it ends with Done for both, and that Turn On Vibrant Visuals chooses the mode and puts the
  block materials into the resources. It saves
  `screenshots/download-consent`, `download-progress` and `download-done` in its run directory.

**How they enter.** `VibrantSettings.of(packs, folder)` puts `ConvertedPack.mojangs(folder, packs)`
first, under the add-ons, the way Bedrock stacks its own pack under every pack:

- An add-on's entry of the same identifier replaces Mojang's, as every reader keeps the last pack's.
- An add-on's file at the same path hides Mojang's (`BedrockPack.mojangs`, whose `list` leaves such a
  file out), so an add-on's `water/water.json` or `color_grading/color_grading.json` still decides the
  whole world's water or grade.
- The pack is `mojangsOwn`, so the atmospherics and lighting readers read its entries rather than leave
  them to Java as a copy (`MojangCopy`).
- Mojang's client biomes name the game's biomes by Bedrock's ids; `ClientBiomeDefinition.collectionsNamed`
  reads a `minecraft:` biome through `NameMap.BIOMES`, which is also what an add-on naming
  `minecraft:ice_plains_spikes` means.
- Fogs enter as the biome fog of a biome no add-on gives a fog (`BiomeFogs`, "Bedrock's fog stack and
  its biome layer"). `AddonFogs` and the server are left alone, and Java's distance fog stays while no
  add-on's fog states a medium, but in weather under the Bedbug Vibrant pack, since Java's own rain fog
  is kept out of those frames.
- `VibrantSettings` keeps the settings with and without the layer, and `active()` answers the one
  without while the graphics mode is Classic, so Classic draws as without the download (the End flash
  included, which reads the settings in either mode).

The client game tests start with both options off and the question recorded as asked
(`prepareClientRun`), so every other test draws only the test pack. `stageDefaultVisuals` copies the listed files out of a local `bedrock-samples`
checkout into each client's cache, where `BedrockDefaultsClientGameTest` agrees to them in a
world with every add-on off and reads plains' water and grade back. With no checkout, or another
release in it, the test logs that it asserts nothing.

## Vibrant Visuals: Bedrock's block materials

Bedrock ships a texture set for most vanilla blocks (`resource_pack/textures/blocks/**/*.texture_set.json`
and the `_mers`/`_mer`, `_normal` and `_heightmap` images it names). Java ships none, so a client
downloads them (`MojangDownload.MATERIALS`, see above) and writes labPBR maps under Java's block
texture names (`resource.BlockMaterials`).

- **What.** `src/main/resources/mcaddon/block_materials.tsv` names the `bedrock-samples` commit, the
  approximate size of its codeload archive, a `file` line (path, SHA-256, size) per set file and per
  map it names (never the colour layer: Java draws its own), and a `set` line per set naming the Java
  block texture its maps go under, or `->`. `python3 tools/mojang/block_materials.py` writes it from
  `scratchpad/bedrock/bedrock-samples` at the followed tag and the 26.2 client jar. Pairing goes by the
  tool's `OVERRIDES`, then the same file name, then the same name without underscores, then votes from
  `blocks.json` and `terrain_texture.json` against Java's blockstates and models. Of 1315 sets, 1079
  pair with a Java texture.
- **Bedrock's own.** `block_materials_bedrock_only.tsv` declares every `->` set with a reason (newer,
  entity, bedrock_block, not_drawn, variant). `BlockMaterialsListTest` fails on a set naming a texture
  Java 26.2 does not ship and on a `->` set nobody declared; the tool prints any it finds. A block Java
  adds later (26.3 and 26.4 ship some of the "newer" ones) is paired once the list is written against
  that version.
- **How.** One GET of `https://codeload.github.com/Mojang/bedrock-samples/zip/<commit>`, read as a
  stream; only listed entries whose SHA-256 matches are written, each moved in whole. Codeload sends no
  length, so progress is counted against the listed archive size. Measured: 169 MB in about 13 s on a
  fast line, and 1.7 s to read the archive from disk.
- **Where.** `<cache>/block-materials/<commit>/resource_pack/...`, and the converted pack in
  `<cache>/block-materials/<commit>/pack/assets/minecraft/textures/block/<name>_n.png` and `_s.png`,
  written once per converter version (`PackOutput` marker). A map is drawn at the size of Java's own
  texture (`PlatformClient.gameResource`, the game's own pack and no other). An animated Java texture (taller
  than wide) gets maps only when every map of its set stacks as many frames the same way, and each map
  then carries a copy of the Java texture's `.mcmeta`, which Iris reads beside a map to animate it
  (`BlockMaterials.JavaTexture`): the lanterns, whose Bedrock maps stack three frames as Java's colour
  does, glow by their emissive channel, and water's normal map stacks Java's 32 frames. Lava, fire,
  prismarine, the sea lantern, magma and the command blocks, whose frames differ, get none.
  **Iris loads no block normal map at all when every `_n` in the block atlas is animated**: its upload
  of the normal atlas makes a buffer of the still sprites (`PBRAtlasTexture.uploadInitialContents`,
  Iris 1.11.4) and fails on an empty one with "Buffer source must not be empty", and every block then
  draws flat. Mojang's sets give normal maps only to water and lava, so the pack then also gives the
  first still texture it writes a flat `_n`. Without it the underside of water seen from below takes
  no tilt and mirrors the pool whole, where Bedrock's breaks into texel row streaks (33.5).
- **Particles.** Mojang's `resource_pack/textures/particle/` holds texture sets too, and Bedrock's alpha
  tested particles read their MERS from them (FINDINGS-RE sections 70.2 and 70.3, read from the Bedrock
  client 1.26.65.1), so Mojang's flame tile emits. `block_materials.py` pairs each region of a set's
  colour image (every 8 by 8 tile of `particles.png`, every square frame along the longer axis of another
  set, and the whole image) with the Java 26.2 particle texture whose RGBA pixels equal it exactly, and
  writes a `particle` line per pair. Where one Java texture equals several regions, its family (the name
  without a trailing `_<n>`) decides: the sheet row or set holding most of the family's members wins, and
  inside it the region whose column is the family's first column plus n, so identical images such as
  `spark_5` and `spark_7` keep their own columns. `convert` crops the set's maps to the region and writes
  `_s` and `_n` maps under `textures/particle/<java>` at the Java texture's size. A set's colour image is
  not downloaded, so its maps are read as the colour image's size.

## Vibrant Visuals: what the passes share

Every full screen pass of the mod (`SkyPass` and the `GradePass` steps) draws through a `client/render/ScreenPipeline`, which builds its pipeline from
`shaders/post/<shader>` (`_spirv` from 26.3) and holds the version branches of setting the pipeline
and binding textures. Each pass writes its own uniform block, whose rows are its own data.

The arithmetic more than one shader needs lives once in `shaders/include/`: `transfer.glsl` (the sRGB
transfer, `bedrock.Srgb` in Java, and the 2.2 power, `SurfaceLight.linear`) and `view_ray.glsl` (a
pixel's view position from its depth) are drawn with by the mod's passes too. `volume.glsl` (the
Henyey-Greenstein phase, `Volumetric.henyeyGreenstein`, and the air's depth slices and density ramp),
`surface.glsl`, `sky_reflection.glsl` and the water includes are read by the Bedbug Vibrant pack
alone and live here so its Java arithmetic and its shaders share one source. `VibrantPackFiles.SHARED`
copies them into the pack's `lib/`. An include cannot include another in both pipelines' syntax
(`#moj_import` or `#include <...>` in the mod, `#include "/lib/..."` in Iris), so each shader includes
what its includes need, first, and a file's header names what it needs.

## Vibrant Visuals: water

Only the Bedbug Vibrant shader pack draws the water, so `VibrantVisuals.WATER` holds only while it
draws, and without it the Water option is greyed out (`PackNeed.VIBRANT_PACK`). The pack reads the
water around the camera from its state image (`WaterMedia.around`, `WaterFrame`), the water of each
place from `WaterBiomes`, and the light in every block around the camera from `WaterLight`; see the
Bedbug Vibrant section for how it draws it.

Decided where Mojang publishes nothing:

- **Concentrations to coefficients** (`bedrock.water.WaterSettings.optics`), read from the Bedrock
  client (1.26.65.1): each concentration term is a table of 101 knots over its documented range
  (chlorophyll 0 to 10, CDOM 4 to 15, sediment 0 to 300, mg per litre), read linearly between knots,
  and the knots follow closed forms. Absorption per block is pure water (0.30197, 0.04553, 0.003),
  plus (0.020961, 0.0358017, 0.21087) `chl^0.65`, plus (0.0308574, 0.125062, 0.419751) `(cdom - 4.0345)`
  (the first knot is nothing, so CDOM under 4 absorbs nothing and rises linearly to 4.11), plus
  (0.00172998, 0.00536965, 0.0146605) per mg of sediment. Scattering is pure water (0.00707, 0.01554,
  0.03815), plus (0.254873, 0.3033, 0.37274) `chl^0.62`, plus the sediment table
  (0.0179221, 0.0259612, 0.0399566) per mg, which Bedrock reads with the chlorophyll value: sediment
  never scatters, and chlorophyll scatters a little more. That defect is matched. A value outside
  Mojang's documented range is clamped as it is read (the client takes its fatal error path for a
  chlorophyll index past its table). A concentration a file leaves out is the client's default:
  chlorophyll 0.5, CDOM 0.5, sediment 1.
- **`biome_water_color_contribution`** `p` adds `p` to every channel's scattering and
  `p (1 / max(0.1, C) - 1)` to its absorption in the client, and its water file loaders leave `C` at
  nothing, so the absorption gains `9 p`: a grey medium of albedo 0.1 (`WaterSettings.UNSET_COLOUR`).
  The biome's water colour does not reach the water. No Mojang water file states a contribution.
- **Two inputs, as Bedrock's shaders take them** (`WaterOptics`): the extinction `a + b` per channel
  dims the scene over `min(scene distance, R) - min(surface distance, R) + shift`, `R` the render
  distance and `shift` Bedrock's `water_extinction_distance_shift`, 0 in its deferred lighting
  configuration (`WATER_EXTINCTION_SHIFT` in `water_light.glsl`). The
  volume's albedo is `b / (a + b)` per channel, nothing where that sum is under 1.19e-7, and its one
  channel extinction is the Rec. 709 luminance of `a + b`.
- **With the eye in water nothing is dimmed per channel.** Read from the Bedrock client 1.26.65.1
  (FINDINGS-RE section 21.5): the WaterExtinction pass runs, but a floor's caustic lines keep their
  red over the sand from near to fifteen blocks off, where `exp(-0.309 d)` would leave a hundredth of
  it. So what is seen from within the water is dimmed by the volume's grey transmittance
  (`waterTransmittedWithin`) and takes its colour from the light the volume scatters. Through a
  water surface from the air the per-channel extinction stays (`waterTransmitted`).
- **The volume counts its water by view depth**, as `VolumeScattering` steps through its depth
  slices and as the air already does: the grey transmittance and the in-scatter of a ray take the
  view depth the ray covers, and the places sampled lie along the ray. Read off the 06n capture
  (FINDINGS-RE sections 21.11 and 33.5): the volume's transmittance at two surface pixels near the
  top of the frame, 0.669 at 4.39 blocks of ray and 0.574 at 5.64, is about the volume extinction of
  0.112 over the view depth, and well under it over the ray. Counted along the ray, water seen 35
  degrees off the middle of the frame takes a fifth more water than Bedrock gives it, and pair 06n
  comes out +8 to +12 too blue. The per-channel extinction seen through a surface from above still
  counts the blocks of ray. `WaterVolumeClientGameTest` reads a black wall a block off under water
  straight ahead and 45 degrees to the side, which differ by a quarter counted along the ray.
- **The water is lit where the light is** (`water_light.glsl`, `WaterFrame.Light`), as Bedrock's
  `PopulateVolume` lights each cell of its volume and `VolumeScattering` walks a ray through the
  cells (sections 2 and 4 of `engine-lighting/volumetrics/volumetrics.md` in `scratchpad/vv-research/`
  of the main checkout): each stretch of the ray scatters `albedo (sun phase visibility + ambient)`
  times `1 - exp(-volumeExtinction ds)`, dimmed by the water before it. The ray is walked in 32 steps
  spaced as Bedrock spaces its depth slices (`exp(4t)`) over the distance in water, each sample placed
  by a four by four ordered offset. The sun is the sun, or the moon while the sun is down
  (`SurfaceLight.lightDirection`), at `SurfaceLight.DIRECT` of pi times Java's sky light colour and
  factor, the radiance a sun of Bedrock's lux stands for here (`WaterMedia.light`), with the
  Henyey-Greenstein phase of the fog's water `henyey_greenstein_g`, clamped to 0.99 either way as the
  client clamps it, and 0.6 where no fog states one, as Mojang's own fogs do not (read from the
  Bedrock client 1.26.65.1, FINDINGS-RE section 21.9: the engine's water lane of `HenyeyGreensteinG`;
  a fog's water medium sets it whether or not it states a density, `PlayerFog.asymmetry`). The
  ambient light is
  Bedrock's, read from the Bedrock client 1.26.65.1 (FINDINGS-RE section 18.1): `Sky.rgb Sky.w s /
  (4 pi)` lux, the engine's blue sky ambient colour (0.473, 0.656, 1) at the strength the deferred
  pass takes, `s` the camera's own sky light over 16, linearly, and no block light, which Bedrock on PC
  gives its volume none of (`SurfaceLight.Ambient.scattered` times `SurfaceLight.DIRECT`, `WaterFrame.Light.ambient`,
  `StateSlot.WATER_AMBIENT` of the pack's state). The colour is that of the moment, which the camera in water
  changes (below). In the open at noon that is (0.022, 0.031, 0.047) here, against the
  0.2 of the sun's phase, so lit water scatters mostly the sun's light. It once took Java's light map
  at each place, a grey light three times as strong, which turned open water a deep saturated blue
  against Bedrock's paired pictures.
  `client/render/WaterLight` holds Java's light in every block of five sections a side around the
  camera, an image `mcaddon:dynamic/water_light` addressed by world position modulo 80 with each
  layer of one height a tile: the sky light raised as `UnderwaterLight.sky` raises it, the block
  light, and whether the block stops light (`getLightDampening` 15). It says where the sun reaches.
  A section is read again when it comes into reach, when a block in it changes
  (`ClientLevelWaterMixin`, on `setSectionDirtyWithNeighbors` and `setSectionRangeDirty`), and when
  the client's light engine changes its light (`ClientChunkCacheWaterMixin`, on
  `ClientChunkCache.onLightUpdate`, which marks the section for meshing through the level renderer
  and not through `ClientLevel`). Without the last the image kept the light from before a block
  change, and `waterSunTrace` lit water under a new roof as if it stood in the open. Each of the three
  marks the sections around the changed one too, since a level in water comes from paths across
  sections and the client tick reads the image before the frame runs the light engine.
  Decided here, since Java has no shadow map: **the sun reaches a place found by walking the blocks
  toward the sun** (`waterSunTrace`), up to 32 blocks: a block that stops light shades it, a block
  whose sky light is 15, which Java gives only a block open to the sky straight above, lights it, and
  a block not loaded lets it through. A place whose block has no sky light takes no sun, as Bedrock's
  `DirectionalLightSkyLightHeuristicToggles` keeps the sun out of a cell of no sky light.
  A block outside the 80 the image holds is not known, so it lets the sun through: the image's
  lowest block is `StateSlot.WATER_LIGHT_CORNER` (`waterLightCorner`), and without that test water past the five
  sections read the light of the block 80 off, which left blocky patches of no sun in a far river.
  `WaterLightClientGameTest` reads a flooded room through a hole in its roof and the same view turned
  under the roof, and a far pool one of whose halves lies 80 blocks from a block of stone.
- **Mojang's `minecraft:default_water` is pure water** (no particles, no biome colour), and every
  Bedrock biome names it, so its colour is the pure water coefficients alone: extinction 0.309, 0.061
  and 0.041 per block, an albedo of 0.023, 0.254 and 0.927 and a volume extinction of 0.112, a bright
  blue with a strong green share.
- **A fog's water medium** sets only the water's `henyey_greenstein_g`. The client reads the water's
  extinction always, and its albedo and volume extinction per biome while it blends biomes (its PC
  default), from the water file; a fog's water medium feeds a global volume used only with biome
  blending off, which is not drawn here. A biome no water file reaches takes
  `minecraft:default_water`, and where no pack states that either but a fog states a water medium,
  the water is Mojang's default water as it states it, pure water (`WaterSettings.PURE`).
- **Which water a biome holds** (`WaterMedia`): `minecraft:water_identifier`, else
  `minecraft:default_water` for Java's own biomes (every Bedrock biome names it), else
  `water/water.json`, else `minecraft:default_water`. Nothing is drawn when no pack states a water file or a fog water medium.
- **The water is blended by where it lies** (`WaterOptics.around`). Microsoft Learn's biome
  customization page says water blends by the location of what is drawn, while lighting and grading
  blend by the camera, and Mojang's 1.21.120 notes say water ignores vertical biome blending. Read
  from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 55.6, 55.7 and 71.6): Bedrock's water
  shaders read a map of 32 by 32 cells of 16 blocks, centred on the corner of that lattice nearest the
  camera (`16 round(eye / 16)` across), a place past the map taking its edge cell. A place reads the
  cell it lies in and the cells one further along x and z, and mixes every number bilinearly by how
  far it lies into its cell, across only, so a cell's water is whole at its lowest corner: the
  extinction, the albedo (each biome's own, its water colour included), the volume's extinction and
  the waves' numbers, the octave count truncated after the mix. Decided here: a cell whose biome
  holds no water is left out with the others sharing its weight, since Bedrock has no biome without
  water; the cell one further along at the map's edge is held to the map, as Bedrock's is not; and
  how Bedrock fills a cell is not read, so a cell's biome is the one at the top (`MOTION_BLOCKING`)
  of its lowest corner column, where its water is whole: the corner block's own biome from 26.4,
  which keeps a biome per block, and its four block cell's before. The water the camera is in takes the cells
  around the camera, each at the camera's height. A water surface seen from the air takes the cells
  around its own place (`gbuffers_water` and `composite` in the Bedbug Vibrant pack):
  `client/render/WaterBiomes` keeps Bedrock's two inputs as images, the map and a table of each
  index's water and waves, with the map's centre in `StateSlot.WATER_BIOMES_ORIGIN`, and `water_biomes.glsl`
  (copied into the pack's `lib/`) mixes them as `WaterOptics.around` does. A cell is read again as its
  chunk loads, as a block in it changes and as the server sends its biomes again
  (`ChunkBiomesWaterMixin`, for `/fillbiome`), and the whole map as its centre moves. The table is
  written again for every tick the pack draws, since a pushed fog changes every biome's water. A
  surface's waves are its own place's (`wavesAt`); whether there are waves at all is the camera's
  water's. Under water the view runs through many places, so it keeps the camera's water. The sun
  reaches each place as the shadow map or `waterSunTrace` finds. A test that compares the water of
  two biomes fills the corners of the cells it reads, whose tops may lie far below a stage built
  over the world: `VibrantWaterClientGameTest` stands posts of stone there.
- **What lies under water takes the sky light Bedrock leaves in water** (`UnderwaterLight`), while
  the option is on. Java takes a level of sky light off for every block of water light passes
  through, as Bedrock's light engine does since 1.21.130 (the Minecraft Wiki's water history), but
  Bedrock's frame does not show it. Read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections
  21.8 and 52.4): a sand floor under six blocks of open water keeps full sky light, and in the
  flooded room of pairs 21 and 21s (stone roof, water 12 blocks deep, an open shaft through the
  roof) the floor under the shaft is 15, the floor and walls beside it are 15 less their distance
  across from the shaft's footprint at every height (14 a block off, 5.5 ten blocks off), with no
  term for depth. So a block of water takes the brightest of the sky light of the first block above
  its run of water and, along any path through water, the sky light of a block that does not stop
  light (`getLightDampening` under 15) less a level a block of the path, as sky light spreads through
  air. Every block and fluid face Java and Sodium mesh takes its light through
  `LightCoordsUtil.getLightCoords` (`LevelRenderer` on 26.1.2); `UnderwaterLightMixin` raises the
  sky light of a position in water there, and `UnderwaterEntityLightMixin` raises an entity's where
  `getPackedLightCoords` reads `getSkyLightLevel`, ahead of Entity Texture Features, which cancels
  at the return with a light of its own worked out from the value it is handed (a lift at the return
  was lost in most runs). The levels are worked out in the client level, because Sodium's
  copy of a section reaches only two blocks past it, a section at a time
  (`UnderwaterLight.Field`), and kept until a block or the light in the section or one beside it
  changes (`ClientLevelWaterMixin`, `ClientChunkCacheWaterMixin`); a section whose water took a level
  from a path is meshed again when a section beside it changes. A section whose water all stands at
  14 or more under its run needs no path; any other reads a box reaching `14 - least level` blocks
  past it and spreads through it highest level first, as Java's light engine does. Measured on 26.2
  in `AquiferLightClientGameTest`'s room: about 2.5 ms a section on a mesh thread for a box reaching
  14 blocks, and 0.1 to 0.3 microseconds more a lookup than Java's own. Block light stays as Java
  spreads it, and water in a sealed cave takes nothing. Switching the option meshes every section again. The
  Bedbug Vibrant pack reads the same vertex light. Decided here: the lift applies whether or not a
  pack states any water and under any shader pack. `WaterLight` holds the same levels, which say
  where the sun reaches. `AquiferLightClientGameTest` reads the floor, a wall and a pig in such a
  room, and the floor again once the shaft is closed.
- **The camera's sky level in water is the same level** (`UnderwaterLight.spread`,
  `CameraSkyLight.level`), which the volume's ambient light and the surfaces' eased camera sky light
  take. Under a stone roof beside an open shaft Java's own level is nothing, which left the volume no
  ambient light, so the shaded water away from the beam showed only the teal under-water fog where
  Bedrock's is the blue of the water's albedo times the sky's colour under water (pairs 21 and 21s).
  With the spread, the camera of pair 21 stands at level 5 and the shaded water's hue is 207 to 218
  against Bedrock's 200 to 213 (179 to 185 before); its blue stands up to 30 steps over Bedrock's
  (Java less Bedrock: 21 -7/-4/+16, 21s -7/-8/+6, from -1/-1/-22 and -4/-11/-38). The faces' levels
  are Bedrock's (FINDINGS-RE 52.4), and the dim walls reading brighter in Java are the volume in front
  of them. `WaterShadeClientGameTest` reads water in shade near a shaft and far from it.

## Vibrant Visuals: sky scattering

`client/render/SkyScattering` draws Java's sky from Bedrock's sky scattering while the player has
`VibrantVisuals.SKY_SCATTERING` on. `client/render/SkyPass` draws the term in every direction the
frame looks, one screen triangle through `shaders/include/sky_scattering.glsl`, laid over the sky
disc as soon as Java has drawn it (`SkyRendererScatteringMixin`: at the tail of `renderSkyDisc`, and
from 26.3 into the sky's own render pass, its uniforms written before that pass opens) and before
the sun, moon and stars. `GameRendererSkyMixin` hands it the frame's projection and view rotation.
Java's disc is one colour fogged toward one fog colour, which put the fog colour over the whole low
sky and could draw no glow around the sun; Bedrock's deferred pass works the term out per pixel
(`DoDeferredShading`, the sky's pixels at depth 1 take the fog term in full). A shader pack draws its
own sky, so the pass draws nothing under one; the Bedbug Vibrant pack draws the same term in
`gbuffers_skybasic` from the rows `SkyScattering.writeSky` writes into its state image at `StateSlot.SKY`, through
the one function both include (`skyShown` in `sky_scattering.glsl`). `EnvironmentAttributeProbeMixin` also hands
`SkyScattering` `SKY_COLOR`, `FOG_COLOR` and `SUNRISE_SUNSET_COLOR` as the client's attribute probe
(the camera's, the only one there is) gives them out, so the option off changes nothing. The arithmetic is `AtmosphereDefinition.Sky.scatter`, Bedrock's
deferred shading sky term
(`DoDeferredShading.Fragment.glsl` in veka0/mcbe-shader-codebase): the shader's `FogSkyBlend` is
`horizon_blend_stops` in the order Mojang's doc module lists it (`min`, `start`, `mie_start`,
`max`), `AtmosphericScattering` is rayleigh, sun mie, moon mie and glare shape, and `SunColor` and
`MoonColor` are the lighting file's orbital colours with their illuminance in lux. `SkyScatteringTest`
works three directions through by hand. Decided where nothing is published:

- **The sun and the moon stand where Java draws them**, from `SUN_ANGLE` and `MOON_ANGLE`, with the
  orbit tilted south by `orbital_offset_degrees`. A stated sun or moon illuminance lights the sky
  in full while its light is above the horizon and fades to nothing as the height of its direction
  falls to -0.5, `clamp((y + 0.5) / 0.5)` (read from the Bedrock client 1.26.65.1, FINDINGS-RE 61.5:
  `SunColor.w` and `MoonColor.w`). A lighting file with no sun illuminance lights the sky fully while
  the sun stands over a tenth above the horizon and fades to nothing a tenth below; no moon
  illuminance is no moon light.
- **The sky is exposed by its own average, as Bedrock's auto exposure exposes the frame, and shown
  through `generic`.** Bedrock's frame darkens with the sky at dusk and its auto exposure brings it
  back up; Java's terrain keeps its own light, so the frame's exposure (see the colour grading
  notes) leaves a dusk frame alone and the sky is exposed on its own: `0.18 / average` times the
  compensation, the average being the sky's log average luminance straight up and at the four
  horizons (`AtmosphereDefinition.Sky.exposure`, of the blended settings at each moment), held to
  Bedrock's top clamp of 2 and to no less than 1, so a sky lit by less (Mojang's sun sets through 1
  lux and its moon gives 0.4) darkens toward night as Java's does. Bedrock's bottom clamp is 0.015625,
  but its exposure lifts the whole frame; here the sky alone would light over dark ground. The
  scattering's unit, a lux of the lighting file's sun times its terms, is taken as Bedrock's
  luminance unit, and with the clamps the engine applies (`FINDINGS-RE.md`) that needs no factor of
  its own: Mojang's noon sky (log average 24, over the clamp, so an exposure of 0.09) comes out at
  (132, 165, 215) 35 degrees up before any grade, against Bedrock's noon screenshot at (128, 158, 226)
  low and (141, 165, 227) high. A sky whose average is between 1 and 2 is brought up by at most a stop,
  so a dusk sky stays darker than at noon. The exposed light goes through `generic` with the numbers
  in `EngineValues`, so a glow far brighter than the sky keeps its hue and fades into it over a wide
  band, where scaling it down whole cut it off near the sun. With the colour grading option on the
  grade takes this light back through `generic`'s inverse, so it is mapped once. **A frame the grade
  tone maps takes the sky at the reference exposure** (`AutoExposure.REFERENCE`, the first sky
  row's fourth channel, `SkyScattering.writeSky`), as it takes every lit pixel: Bedrock's sky is one more pixel of the scene
  its auto exposure exposes, so a dusk or night sky stays as dark against the clouds and the ground
  as in Bedrock and the grade's exposure lifts them together. At noon the two exposures are the same.
- **The colours as Bedrock uploads them**, read from the Bedrock client 1.26.65.1: a sky colour
  (`sky_zenith_color`, `sky_horizon_color`) is its bytes over 255 to the power 2.2, and the sun's and
  the moon's colour are their bytes over 255, not decoded.
- **The keys are read at the sun's turn** (`Keyframes.at`), read from the Bedrock client 1.26.65.1:
  a renderer file's time of day is the fraction of a turn the sun has made since noon, the clock's
  fraction eased toward a cosine by a third, the angle the sun is placed at, not the clock. At tick
  11700 that is 0.2026, not 0.2375, so Mojang's desert sun gives 35 lux, not 20, its zenith is still
  the day's teal and its mie glow is small.
- **Which directions:** `SKY_COLOR` is straight up. `FOG_COLOR` is the horizon the camera faces
  (south when it looks straight up or down), the colour Bedrock's distance fog takes in the middle of
  the frame; the Iris pack fogs with it too. `SUNRISE_SUNSET_COLOR` is the horizon below the sun
  along Java's east-west line, at an alpha of the mie lobe's share of its luminance. While `SkyPass`
  draws, that alpha is nothing, since the pass draws the glow and Java's band would lay it a second
  time; under the Bedbug Vibrant pack Java's band fades by the share the term paints, and under
  another shader pack it stands for the glow. With no mie term there is no band.
- **Defaults** for a field a file leaves out (`AtmosphereDefinition.DEFAULTS`): stops 0, 0.5, 0.75
  and 0.25, rayleigh 10, both mie strengths and the glare shape 0. Neither Learn, the doc module nor
  the renderer files state a default. A collection with neither colour
  is not drawn; one with a single colour uses it for both.
- **Per biome:** a biome takes the collections its client biome names (`atmosphere_identifier`,
  `lighting_identifier`), else `minecraft:default_atmospherics` and `minecraft:default_lighting`. A
  biome whose atmospherics no pack ships keeps Java's colours, and one whose lighting no pack ships
  takes the whole-world lighting, else the fallback sun. The settings themselves are blended over
  the corners of the camera's cell (`BiomeCorners`, `AtmosphereDefinition.Sky.Blend`: colours,
  stops, terms, light colours and illuminances by weight, light directions by weight and then
  scaled to length one), as Bedrock blends its atmospherics and lighting (FINDINGS-RE section 39),
  and the exposure is worked out from the blend.
- **Weather turns the sky grey** (`AtmosphereDefinition.Sky.weathered`, read from the Bedrock client
  1.26.65.1, FINDINGS-RE sections 26 and 32): while it rains the zenith and the horizon are both
  replaced, whole, by one grey, `rain_sky_color` (103) of Bedrock's `atmospheric_weather.json` mixed
  toward its thunder sky (51) by 0.75 of the thunder level, in bytes, decoded by the 2.2 power like any
  sky colour. Bedrock switches it off between two one-second readings as the rain level reaches
  nothing; here it is on while Java's rain level is above nothing. The term is then scattered as in
  clear weather, so a rain sky at noon is a neutral grey, and the lavender of Bedrock's snowy pictures
  is its colour grading. The sun's and the moon's colour go toward the zenith colour of the moment as
  bytes over 255 (the grey while it rains, the atmospherics' zenith once it stops) by the weather's
  weather weight, their lux staying. **The weather weight** (`WeatherWeights`, read from the Bedrock
  client 1.26.65.1) is one value every weather rule takes: the light's lux and colour, the sun's and
  the moon's tint, the clouds' reach and the fog distances' mix. Each game tick it moves a hundredth
  of the way to its target, a time constant of about five seconds. The target is a fifth of the rain
  level for each of the fog stack's 27 biome layer places (see "Bedrock's fog stack and its biome
  layer") whose biome has precipitation, rain and snow alike, held to one: five such places at full
  rain make the whole weight, and a camera among dry biomes (desert, savanna, badlands) gets no weather
  light, tint or fog while it rains elsewhere. Java's own client steps the rain level by a hundredth a
  tick, as Bedrock does. Only that tick writes the weight, so a new level starts it at nothing and it
climbs to its target (FINDINGS-RE 47.4); `WeatherWeights.settle` puts it at its target for a capture
that must not wait. The weight stands
  still while the game is paused. `sky_transition_speed` sets nothing: the client copies it with the
  rest of `atmospheric_weather.json` and reads it nowhere (FINDINGS-RE 41.2). `SkyPass` is laid over Java's disc at the
  share of the blend a collection paints, in weather too. `SkyScatteringTest` holds the grey and the
  colours.
- **Only a dimension with Java's overworld skybox** is painted by this term. The End's sky is its
  own ("Vibrant Visuals: the End sky"). Bedrock's underground fog colour, its
  `AtmosphericScatteringToggles` and the Nether atmospherics are not drawn.
- `pow(0, 0)` in the glare is taken as 1 (a glare shape of 0 is the sphere the wiki describes), and
  GLSL's smoothstep with its edges the wrong way round is taken as the turned-over curve, which is
  what the wiki describes for a `start` or `mie_start` under `min`.

`SkyScatteringClientGameTest` reads the probe's colours back at noon in plains and in `tp:glade`, the
noon zenith's brightness and a low sun's zenith and glow at 11850 against Bedrock's, and the sky
overhead off the frame in the morning with the option on and off (off, the disc is fogged toward the
frame's fog colour by 16 blocks over the sky's fog end, as `sky.fsh` does). It reads the frame twelve
degrees over the northern horizon at noon and two degrees up toward and away from the sun at 11850
and asks each pixel to be the scattering in that direction: Java's disc drew the low noon sky in the
fog colour, (121, 154, 202) where the scattering paints (82, 125, 182).

Measured against real Bedrock pairs of the same seed, place, time and camera
(`tools/capture/bedrock_pair.py`, Bedrock 1.26.65.1 with Vibrant Visuals against Bedbug Vibrant with
every part on, Mojang's lighting, atmospherics and grading files), Java less Bedrock by region
(top, middle and low thirds): the cherry grove at noon went from -38/-16/+5, -7/+1/+7 and -13/-10/-7
to +19/+24/+15, +11/+13/+9 and -4/-2/-1. Its clear sky matches within about 5; the rest is the clouds,
which the pair rig draws now and which come out brighter and whiter than Bedrock's lavender (192, 212,
255) against (172, 183, 235) under the noon sun, with the image based term, the clouds' own distance
fog and the colours of the cloud mesh's faces still left out. The desert at 11700 went from
-59/-66/-59, -28/-42/-37 and -13/-14/+0 to +0/-3/-3, -8/-10/-5 and +2/-9/-5: its sky is now Bedrock's
bright teal over a small glow, its clouds peach and its sand warm. The forest seen over the canopy
at 2500 went from -14/-2/+14, +9/+17/+34 and +2/+6/+21 to -1/+2/+8, +6/+7/+10 and -2/-2/-2, the air
included. Two captures of one commit with clouds on match exactly. Bedrock blooms the sun, which
Java does not, so the sun's surroundings stay paler in Bedrock.

## Vibrant Visuals: the End sky

Read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 74.1 and 67.9), Bedrock's End draws one
sky cube and no sun, moon, stars, clouds or flash quad. Its colour is `max(G, S)` times the End sky
texture, decoded by the 2.2 power: `S` the overworld's sky term (`skyRadiance`) with the End flash as
its sun and no moon, so a flash lights the sky through the rayleigh term, and `G` the zenith colour
mixed toward the horizon colour by the rayleigh term's height (`MinimumSkyLuminance` is 1). The air is
laid over it as over any sky pixel. While Sky Scattering is on, Bedbug Vibrant draws it in the End from
the atmospherics the camera's biome names (`EndSky.around`), Java's five End biomes naming
`minecraft:end_atmospherics` as Bedrock's one End biome does; with none shipped, Java's End sky stays.
Decided here:

- **Bedbug lays the texture itself.** Iris draws Java's End sky cube with no program of the pack (its
  vertices carry a colour `gbuffers_skytextured` takes none of), and the cube writes depth. So
  `EndSkyMixin` leaves the cube and Java's flash quad undrawn while the pack draws this sky, and
  `deferred.fsh` draws every sky pixel from the pixel's direction, reading the texture where Java's cube
  lays it (`lib/end_sky.glsl`, the custom texture `endSkyTexture`).
- **The fog share is whole.** Bedrock fogs the cube toward this colour by a share its faces, 2000
  blocks out, always reach, so the colour is drawn whole.
- **The biome is the camera's**, with no blend, since Bedrock's End is one biome.

`EndSkyClientGameTest` reads the zenith in scene light, between flashes and with the flash held at
Java's brightest 60 degrees up, through the test pack's End atmospherics and lighting. Java's
dragon fight lays a boss fog under which Java draws no sky pass, so the test stands off the main island.

## Vibrant Visuals: the stars

Read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 56.4, 56.6, 92.3 and 97), a star is its
alpha, 178 to 254 out of 255 per star, times `StarsColor`, added to the sky with no texture and no
in-scatter, and dimmed by the air's transmittance like the sky behind it. `bedrock.StarsColour` is
`StarsColor`: `0.5 s^2`, `s = clamp((0.25 - 2 cos a) clamp(1 - 3 L, 0, 1), 0, 1)`, `a` the sun's angle
and `L` the rain level at the partial tick. Thunder takes no part. At midnight the stars are whole
while `L` is at most 5/27 and gone from 1/3. Bedrock draws no stars while `StarsColor` is nothing.
`VibrantState.frame` writes it into `StateSlot.STARS_COLOUR` each drawn frame in a dimension with the overworld's
sky. While the sky scattering paints the sky, `gbuffers_skybasic` draws Java's stars that way and
discards them at nothing. **The stars are Bedrock's field** while Bedbug Vibrant draws (FINDINGS-RE
117.3, `bedrock.StarField`): Java's old star algorithm fed by MT19937 seeded 10842, each draw a 32 bit
output over 2^32; of 1500 tries, a point in the cube from -1 to 1 and a half width of `0.15 + 0.1 u`,
kept where the point's squared length lies between 0.01 and 1, then the kept star's alpha
`floor(255 (0.7 + 0.3 u))` and its turn `2 pi u`, which keeps 748 stars. `SkyStarsMixin` builds a
second star buffer with Java's own `buildStars`, its `nextFloat` and `nextDouble` answered from
`StarField.Draws` (the turn passes the alpha draw by), and `renderStars` draws it in place of Java's
while `VibrantPack.drawing()`; Java's field stands otherwise. Each star's alpha reaches
`gbuffers_skybasic.vsh` as the texel of its index in `starAlphas` (`ProbeSky.STAR_ALPHAS`), four
vertices a star. Java turns the stars by its `STAR_ANGLE`, which vanilla keys as its `SUN_ANGLE`, as
Bedrock turns its sphere by the sun's angle (92.3). Java draws its stars whenever its own star
brightness is over nothing, which holds whenever `StarsColor` does. Java adds a star onto the sky
already drawn, so the program hands on the sky with the star less the sky alone.
`MidnightClientGameTest` finds the stars of a frame in scene light at midnight, under two rain levels
and at 13000, reads the middle one between the faintest and the brightest star, finds a star pixel at
the middle of nearly every star of Bedrock's field in view, and finds none at a rain level of 0.4.

## Vibrant Visuals: the sun's disc

While the sky scattering paints the sky, Bedbug Vibrant draws the sun as Bedrock does under Vibrant
Visuals (`gbuffers_skytextured`), read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 25.2,
29.2, 30.1 and 30.3):

- **The quad** is half as wide as a quarter of its distance, so its 8 by 8 core spans 7.15 degrees.
  Java's is three tenths (`SkyRenderer`'s `SUN_SIZE` of 30 at 100), so the vertex shader scales the quad
  about its axis by 0.25 / 0.3.
- **The texture** is the core of a 32 by 32 texture, point sampled, in square rings: the outer ring
  (255, 213, 73), the second (255, 255, 170), the middle four by four (255, 255, 215), clear outside.
  The rings are drawn from those colours in the shader; Java's own sun texture, whose glow ramp texels
  were drawn as nine pixel steps round the sun, is not read.
- **Its light** is the texel decoded by the 2.2 power times the lighting's sun colour and illuminance
  (the directional light's own, `SunMoonColor`) times one and the emissive multiplier of 25, added to
  the sky. At noon that is about 2600 scene units, 80 times a white block facing the sun. It reaches the
  grade as light past the top (`genericTopExposed`), exposed as the sky under it is, so the histogram,
  the bloom and the local exposure see it whole, as Bedrock's do.
- **No halo is drawn.** The glow round Bedrock's sun is the grade's 2 % bloom and the local exposure
  spreading a disc a hundred times brighter than the sky; at Mojang's desert sunset the HDR sky round
  the disc is flat.
- Bedrock dims the disc by the air volume's transmittance toward it. Bedbug's air is not laid over sky
  pixels, so the disc is not dimmed here.

**The moon is Java's own tile of tonight's phase, drawn at Bedrock's size** (`gbuffers_skytextured`),
read from the Bedrock client 1.26.65.1 (FINDINGS-RE section 92.2). Bedrock's `moon_phases.png` is 4 by
2 tiles of 32 by 32, each an 8 by 8 disc in a halo, picked by `day mod 8`; Java's
`textures/environment/celestial/moon/<phase>.png` are the same tiles one to a file, in the same phase
order, so Java's texture is read (`ProbeSky` copies tonight's into `probeMoon` for the probe). The quad
covers the whole tile, halo included, at a sixth of its distance either side (18.92 degrees, the disc
4.77), where Java's is a fifth, so the vertex shader scales it about the way to the moon by
(56 / 336) / 0.2. A texel is point sampled, decoded by the 2.2 power and lit by the lighting's moon
colour and illuminance times one and its emissive multiplier of 10, added to the sky's light. Java's
own mapping of the tile onto the quad is kept. `SkyProbeClientGameTest` reads the disc reaching 2.1
degrees from its middle and not 2.7, and a mirror under a cloud showing the cloud's colour.

## Vibrant Visuals: volumetric fog

`bedrock/fog/Volumetric` reads a fog file's `volumetric` block per medium: a `Density`, a
`Coefficients` and a Henyey-Greenstein `g`, each keyed by the medium's name. `volume(medium)` puts
the three together as a `Volume`, or answers null where Bedrock would draw nothing. The block travels
with a pushed fog in `FogDefinition.encode`. A fog file with only a `volumetric` block is read.

Only the Bedbug Vibrant shader pack draws the air (its `composite` program, see the Bedbug Vibrant
section), so `VibrantVisuals.VOLUMETRIC_FOG` holds only while it draws and without it the Volumetric Fog
Quality option is greyed out (`PackNeed.VIBRANT_PACK`). `Volumetric.Volume.shade` and
`CameraSkyLight.airAmbient` are the pack's closed integral and ambient light in Java, which the
state image carries and `PackAirClientGameTest` and `CaveLightClientGameTest` read the frame against.

Decided where Mojang publishes nothing, read against Bedrock's `PopulateVolume`, `VolumeScattering`
and `DeferredShading` shaders and Mojang's volumetric fog page:

- **The air in force** is blended down the fog stack (`PlayerFog.air`, `Volumetric.Volume.layered`),
  read from the Bedrock client 1.26.65.1: the density, the scattering, the absorption and the
  asymmetry are each the mean over the biome layer's 27 places, and the albedo and the extinction are
  worked out from the means. A place whose fogs state no air takes the bottom of the stack's air
  (`Volume.FALLBACK_AIR`, FINDINGS-RE 71.1): a density of 0.05, both heights at 500, a grey
  scattering of 0.02, no absorption and an asymmetry of 0.75, a haze of 0.001 a block that hides
  about a fifth of the sky over the volume's reach. The heights are blended by the same shares as the
  rest, the fallback's 500 included. At pair 19's pale garden (15 places of the pale garden, stating
  320, and 12 stating no air) that gives Bedrock's uploaded albedo (0.674, 0.805, 0.805), extinction
  0.02266, g 0.5 and zero density height 400 (`VolumetricTest`). A file's heights are held to -64 and
  320. Decided here, as the client's handling of `uniform` in the blend was not read: a place stating
  a `uniform` density is left out of the heights' mean, and the blend is uniform only where every place
  is. In air the density record is the air's mixed toward the weather's by the weather weight
  (`WeatherWeights`): the weather's is blended down the stack from each fog's `weather` density, the
  bottom's being 0.2 under both heights at 500. The client uploads 0.004 a block in full rain with the
  air's albedo; decided here, that is the weather's density under the air's coefficients, as the
  client's split of the two was not read. The volume reads the camera view's sky ambient, the camera
  block's sky colour (`CameraSkyLight.airAmbient`). Bedrock's volume takes this one air for the whole
  frame. It is drawn only while the camera is in air. Other media are reported
  (`fog volumetric <medium>`); water is its own part.
- **The drawn air follows the air in force a hundredth of the way each drawn frame**
  (`PlayerFog.frame`, `PlayerFog.easedAir`, read from the Bedrock client 1.26.65.1, FINDINGS-RE 71.2):
  the density record, the scattering, the absorption and the asymmetry each on their own, about 3
  seconds at 30 frames a second and 100 at one. It takes the air in force at once in a new level, when
  the camera goes into or out of a fluid and while the volumetric fog is off. The state image takes
  it as it stands at each client tick. `-Dmcaddon.easeFog=false` takes it at once (see the water fog
  paragraphs), and `PackAirClientGameTest` turns the easing on to read it.
- **Densities are per block.** As read from the Bedrock client 1.26.65.1, a medium's extinction
  per block is the Rec. 709 luminance of `max_density (scattering + absorption)`, one channel, and its albedo is
  `scattering_c / (scattering_c + absorption_c)` per channel, nothing where that sum is under
  1.19e-7, so a coloured scattering colours the light. That the density is per block is not stated;
  `PopulateVolume` measures its cells in world distances, which fits it.
- **The height ramp** is the client's `HeightFogScaleBias`: the share of `max_density` is
  `clamp((zero_density_height - y) / max(1, zero_density_height - max_density_height), 0, 1)`, on
  the extinction and the scattering. Equal heights (Mojang's own files state 320 for both), or a zero
  density height under the max density height, ramp over the one block under
  `zero_density_height`. `uniform`, or no heights, is the same density everywhere. Missing
  `max_density` is nothing. The asymmetry `henyey_greenstein_g` is clamped to 0.99 either way.
- **The distance fog takes the air away.** Bedrock's `PopulateVolume` multiplies each froxel's
  in-scatter and extinction by `1 - f`, `f` the distance fog factor at the froxel's distance from the
  camera (read from the Bedrock client 1.26.65.1, FINDINGS-RE sections 18.1 and 81.2), so no air lies
  past the fog's end: pair 22's add-on fog, ending 96 blocks off, leaves about two thirds of the sky
  behind the air where 244.75 blocks of it would leave a tenth. The composite's march scales each
  step's extinction by `1 - f` at the step's sample point, which scales its in-scatter alike, with `f`
  the fog the composite lays over the terrain (`distanceFog`, `Volumetric.DistanceFade`): the fog
  Bedbug painted (`StateSlot.PAINTED_FOG`), else Iris's copy of Java's fog unless it is Java's default
  of 0 to 1024 blocks, and the edge of the render distance, whichever is thicker. Decided here: the
  edge, a ramp over the last tenth of the render distance (4 to 64 blocks) measured by the larger of
  the distance across the ground and the height, stands for Bedrock's default distance fog, which
  ends at the render distance too (FINDINGS-RE 18.1: 0.75 to 1 of a render distance of 384 blocks).
  The fade is a straight ramp in distance, so the closed integral below stays exact between its
  kinks. `VolumetricTest.theDistanceFogTakesTheAirAwayPastItsEnd` and `PackAirClientGameTest` hold it.
- **The integral is closed** where nothing casts a shadow. With no shadows the light scattered toward the eye is the same at
  every point of a ray, so a pixel is `colour * T + albedo * (phase * directional + ambient) * (1 - T)`,
  `T` being `exp(-extinction * the density summed along the ray)`, and the density sum along a
  straight ray through the ramp, each block weighed by what the distance fog leaves of it, is worked
  out exactly. This is what Bedrock's froxel march converges
  to, without its depth slices. The ray ends where Bedrock's volume does: its 96 slices run from
  0.025 to 250 blocks of view depth (`near_plane`, `far_plane` and `depth_slices` of its renderer's
  `volumetric_fog_configuration.pc.ultra.json`), and a pixel past the centre of the last slice reads
  that slice, so the air reaches 244.75 blocks along the view axis (`Volumetric.Volume.REACH`).
  `VolumetricTest.theAirEndsAtTheLastDepthSliceOfBedrocksVolume` holds it. As read from the Bedrock
  client 1.26.65.1, `VolumeScattering` steps by view depth rather than by the length of the ray, from
  the centre of a slice half a slice before the first, about 0.07 blocks behind the eye
  (`Volumetric.Volume.START`), so the air a pixel looks through is counted the same way here. Nothing
  else keeps near objects clear: there is no near fade. **The air lies over the sky and the clouds
  too.** Bedrock's deferred pass shades every pixel, the sky's included, and lays the volume over a
  sky pixel from its last slice, and over a cloud at the cloud's own depth, which nearly always lies
  past it; the sun, the moon and the stars are dimmed by the same transmittance and take none of the
  air's light (read from the Bedrock client 1.26.65.1, FINDINGS-RE section 25). So a pale garden,
  whose air lets through `exp(-11)` of the light over the volume's reach, hides its sky, its sun and
  its clouds behind the air's own light, and a thin air such as the mega taiga's (0.002 a block) lays
  a faint haze over a clear sky. The sky takes only the air the distance fog leaves along its ray, so
  under a short fog it keeps most of its own colour (FINDINGS-RE 81.2).
- **The light is Java's.** The directional light is the sun, or the moon while the sun is below the
  horizon, placed as `SkyRenderer` places it from `SUN_ANGLE` and `MOON_ANGLE`, at a radiance of pi
  times Java's sky light colour and factor: a white surface facing it is then lit to the sky light's
  own brightness. A dimension with no sky light has none, and the air takes no sun while the camera
  has no sky light, as the client's `DirectionalLightSkyLightHeuristicToggles` decides. The ambient
  light is the client's `PopulateVolume` term on PC, read from the Bedrock client 1.26.65.1
  (`SurfaceLight.Ambient.scattered`): the engine's sky ambient colour (0.4733, 0.6559, 1) times
  `0.25 x sky.intensity x (directional lux + ambient lux)`, times the camera's sky light over 16 for
  every cell, times `1/(4 pi)`. In units where a white surface lit by the 100 lux noon sun alone is
  one, the unit of the directional term, that is (0.0277, 0.0384, 0.0586) at noon in the open: a
  faint blue beside the sun's phase term, which outweighs it 3.6 to 1 in red and 1.5 to 1 in blue
  looking level under a noon sun through Mojang's mega taiga air. The directional lux follows Java's
  sky light, `SUN_LUX` times its luminance, as the sun here does. The block light share needs sky
  samples Bedrock on PC does not take, and `volumetric_fog_min_ambient_value` is nothing. Read as the
  sky's whole radiance, the ambient was about sixteen times this and as blue as the sky, and laid a
  blue veil over a forest a few blocks off (capture scene 04 B). The phase is Henyey-Greenstein with
  Bedrock's `1/(4 pi)`, against the cosine between the view ray and the way to the light. Air stating
  no `g` takes 0.75 (`Volumetric.AIR_G`), which Bedrock's `HenyeyGreensteinG` holds for air in every
  log read from the client, a dry world included (FINDINGS-RE 21.9); the pack reads the same value.
- **The air is integrated in linear light**, as Bedrock's volume is before its tone mapper: the frame
  is decoded by the 2.2 power Bedrock decodes a texture by. On Java's frame values a little light
  scattered over a dark wall added a fraction of what it adds in Bedrock.
- **Light shafts** need Sun Shadows, since Bedrock multiplies the directional term by a cascaded
  shadow volume and Java has no shadow map of the sun. With Sun Shadows off every part of the fog is
  lit; with it on, Java's clouds shade the air too. The pack scatters its point lights in the volume
  when Block Light Quality asks for it.

## Vibrant Visuals: PBR

Only the Bedbug Vibrant shader pack shades a surface by its texture set, so `VibrantVisuals.PBR`
holds only while it draws and without it the PBR Shading option is greyed out
(`PackNeed.VIBRANT_PACK`). An add-on entity and a block draw with Java's own render types otherwise.
The pack reads the maps from the conversion's labPBR sidecars (`<texture>_n` and `<texture>_s`),
which Iris loads. `bedrock/pbr/SurfaceLight` is `surface.glsl`'s arithmetic in Java, which
`SurfaceLightTest` checks by hand and the client tests read the frame against.

Decided where Mojang publishes nothing, and where Java has no counterpart:

- **The terms are Bedrock's**, read off `ActorForwardPBR`'s directional light, the same BRDF its
  deferred and point light shading use: GGX, Smith-Schlick with `k = a / 2`, Schlick's Fresnel term,
  a roughness of at least 0.05 squared into `a`, and a reflectance of 0.04 mixed toward the albedo by
  the metalness. A texture is decoded with a gamma of 2.2, Bedrock's `pow` path, and the light is
  written into Java's frame by the sRGB transfer, which is how Java's screen and the colour grade
  read it; there is no tone mapping.
- **The sun is Java's.** It comes from Java's sun angle at the camera (the `SUN_ANGLE` attribute)
  the way Java draws the sun, `(-sin a, cos a, 0)`, and from the moon, opposite it, once the sun is
  below the horizon. Its light is 0.8 (`SURFACE_DIRECT`) of the light map at the texel's sky light
  and no block light, which stands for Bedrock's 100 lux noon sun (`SURFACE_SUN_LUX`). Bedrock's diffuse
  term carries `1/pi` and so does its GGX distribution; the diffuse term here carries none, so the
  specular term is multiplied by pi to keep Bedrock's proportion between the two. No shadows: the
  sun lights a texel by its sky light alone.
- **One lux of Bedrock's ambient light is `0.8 pi / 100` (`SURFACE_PER_LUX`, `SurfaceLight.PER_LUX`,
  about 0.02513) here.** The sun's 100 lux give a face turned to it `100 / pi` times its albedo in
  Bedrock and 0.8 of Java's light map here, and Bedrock's ambient term carries no `1/pi`. Since the sun
  here follows Java's light map, the directional light's lux in the ambient terms is 100 times the
  luminance of the light map at full sky light, so the sky ambient falls with Java's day and night as
  the sun does. This keeps the ambient light in the same proportion to the sun as in Bedrock.
- **The diffuse ambient is `ActorForwardPBR`'s, read from the Bedrock client 1.26.65.1**
  (`surface_ambient`, `SurfaceLight.Ambient.diffuse`), in lux:
  `albedo (1 - m) max(B 5.625 + Sky.rgb Sky.w mix(s^5, s^3, c), floor)`. `Sky.rgb` is the classic sky colour of the biome temperature `T` at the camera
  (`SurfaceLight.Ambient.skyColour`): `k = clamp(T / 3, -1, 1)` and the colour of hue `0.62222 - 0.05 k`,
  saturation `0.5 + 0.1 k` and full value, (0.473333, 0.655918, 1) in the plains. A biome whose
  client biome states `minecraft:sky_color` takes that colour instead, its bytes over 255, as
  Bedrock's pale garden takes its #b9b9b9 (`SkyScattering.Atmospheres.skyColour`, read from the
  Bedrock client 1.26.65.1, FINDINGS-RE section 32.4). `T` is the
  temperature of the camera's block, with no blend: the biome's own, lowered from 17 blocks over the
  sea up by 0.00125 a block with a per-column noise, which is Java's height-adjusted temperature
  (`BiomeTemperatureAccessor`), so shaded snow high on a mountain takes a bluer, paler sky (read from
  the Bedrock client 1.26.65.1, FINDINGS-RE section 27). `LightingClientGameTest` reads the colour at
  the stage's height. `Sky.w` is 0.25 times the lighting's `sky.intensity` times the sum of the sun's
  and the moon's lux the file states at the time, each faded below the horizon by its own height as the
  sky term fades it, and the whole-world ambient lux, unblended (`LightingDefinition.Moment.skyStrength`,
  FINDINGS-RE 124.7), whatever the
  directional light is and in rain alike: at 12500 the sun's 20.0647 lux, the moon's 0.4 faded to
  0.336347 and the 0.02 lux ambient give 5.10525 (FINDINGS-RE 61.5). Both were read from the Bedrock
  client 1.26.65.1.
  **Under water Bedrock puts one other colour in `Sky.rgb`'s place for the whole frame**, which every
  surface's ambient and the water's volume take, keeping `Sky.w` (read from the Bedrock client
  1.26.65.1, FINDINGS-RE sections 21.8, 35, 36 and 37). It tints the floor of a pool: the light
  between the caustic lines, which has no sun, is this colour. With `C` the water `fog_color` of the
  fog in force at the camera, its bytes over 255, and `V` its brightest channel, it is
  `C b (1 - w) + C / V w` (`SurfaceLight.Ambient.underWater`): `b = 0.5 + 0.5 f / (4 - 3 f)` at
  `f = max(s - D, k) / 15` (`underWaterBrightness`), `w = 0.55 max(s, 2) / 15`, times `(12 - D) / 13`
  where `D` is over 1 (`underWaterPush`). `s` and `k` are the sky light (as `UnderwaterLight.spread`
  leaves it) and the block light of the eye's block, and `D` is the sky darkening,
  `floor(11 (1 - clamp(2 cos(2 pi kappa) + 0.5, 0, 1)))` at the sun's turn `kappa`
  (`SurfaceLight.Ambient.skyDarkening`). Both steps keep the ratio of the channels, so the colour
  always has the fog colour's hue; the water file, the air's colour and the eye's depth take no part.
  A black fog colour gives black, `C / V` being nothing where `V` is, while a colour of almost nothing
  is still pushed to full brightness in its own hue. The fog colour in force (`PlayerFog.waterColour`)
  is the water block blended down the fog stack in bytes (see "Bedrock's fog stack and its biome
  layer"): at pair 16a Bedrock's colour was 21 27ths of the flower forest's and 6 of the extreme
  hills' to a thousandth (FINDINGS-RE 38.2). A place where no fog states a water block takes the
  bottom of the stack's `#44AFF5` (FINDINGS-RE 117.1). Decided here: weather changes nothing, since its
  effect on `D` was not reproducible in Bedrock.
  The colour is eased by `UnderwaterAmbient`, which `UnderwaterSky` moves on each client tick and
  each drawn frame (`GameRendererFrameMixin`, at the head of `renderLevel`). Read from the Bedrock
  client 1.26.65.1 (FINDINGS-RE sections 61.3, 71.4 and 90). `b` is the camera's brightness: each
  game tick it moves a tenth of the way to its target, from nothing. With the eye in water, lava or
  powder snow the target is the `b` of the eye's light above; in the air it is 1, and in the End `b`
  is 1 at once. The fog colour times `b` is what the colour follows: set at once on the first tick in
  water, where the fog colour is the transition's start colour, then `1 - 0.3^t` of the way over `t`
  seconds of drawn frames while the eye stays in water, and held in the air. `w` follows its target
  through two filters in series each drawn frame, with no regard to the frame time, as Bedrock's
  does: the first moves 0.1 of its gap to the target, the second 0.167446 of its gap to the first.
  Its target is the one the last client tick took, and holds in the air. The pack's state image takes
  the colour as it stands at each tick. The colour is shown times `min(1, 0.2 + 0.48 x)`, `x` being
  Bedrock's water vision timer: it gains 0.05 a tick in water up to 10 and loses 0.5 a tick out of
  water, and entering does not reset it. From a dry start the colour is whole after 34 ticks, and a
  dip that follows a short time out of water starts part of the way up. The ramp counts ticks, so a
  game running slow stretches it. Decided here: `b` is taken at its newest tick value, where Bedrock
  draws between its last two ticks.
  Still open in pair 21s (the
  aquifer under a shaft, eye at sky level 5), whose frame stands about 8 under Bedrock's in every
  channel: the water's ambient in-scatter there is Bedrock's (`Sky.rgb Sky.w s / (4 pi)` at the
  camera's raw level, 0.3125, with no per-cell sky samples, as read from the Bedrock client), and the
  shaft's beam matches within 6 %, but the stone walls and the floor show 0.4 to 0.7 of Bedrock's scene
  light in green and almost none of its red, and Bedbug's histogram average is 0.438 against Bedrock's
  0.399, an exposure 9 % lower. The surfaces' sky levels in that room were not read, so neither is
  changed. Out of the water the colour is the air's at once (`CameraSkyLight.ambient`,
  while the Water part is on). `s` is the
  texel's sky light from 0 to 1. `c` is the camera's sky light over 16 as Bedrock eases it,
  `client/render/CameraSkyLight`, moved toward the level at the camera by `1 - exp(-1.10 t)`
  over `t` seconds once per client tick (FINDINGS-RE 49.2: real time, the same at 164 and 30 frames a
  second), 15/16 under the open sky; it starts at the camera's level in each new
  level, where Bedrock's start is not known. `B` is, in the Bedbug Vibrant pack, Bedrock's curve of the block level `u`
  the face's corners blend (`surface_block_light`, read live from the Bedrock client 1.26.65.1):
  `b = u^2` and `(b, b (0.64 + 0.36 b), b (0.6 b^2 + 0.4))`, white at full light and orange at low
  levels. 5.625 is Bedrock's 0.05 times 112.5. The
  floor is the lighting's `ambient` colour, its bytes over 255 and not decoded, times its
  illuminance (Mojang's white at 0.02 lux). `LightingDefinition` reads `ambient` (keyframed like the
  sun) and `sky.intensity` (a number or keyframes) from every collection, a file stating neither
  keeping Mojang's, and the biomes around the camera blend them.
- **Bedrock clamps nothing in a lighting file** (read from the Bedrock client 1.26.65.1, FINDINGS-RE
  section 100). A collection stating `sky.intensity` outside 0.1 to 1, `ambient.illuminance` outside
  0 to 5, `emissive.desaturation` outside 0 to 1, a sun or moon illuminance outside 0 to 110000 or an
  `orbital_offset_degrees` outside 0 to 359.99, in any keyframe, ends included and compared as floats,
  is dropped whole, so the collection of the same identifier in the layer below applies
  (`LightingDefinition.Range`). It is named among the pack's answers with Bedrock's message. The End
  flash and the colours have no range. Decided here: a ranged field takes a JSON number, or keyframes
  of numbers where the field allows them, and anything else (a numeric string included) drops the
  collection too.
- **The ambient specular** is `ActorForwardPBR`'s, read from the Bedrock client 1.26.65.1: the
  split sum `F0 A + B` (`splitSum`) times the sky probe at the reflected direction, blurred at the
  level `1 - (1 - r)^2` and weighed by `skyReflectionWeight`, or, where brighter, the light a metal
  throws back: in lux the floor mixed toward the block light's specular share `B 5.625 0.1` by that
  share's luminance, times the metalness (`surface_environment`, `SurfaceLight.Ambient.local`, which
  the Bedbug Vibrant pack's indirect specular takes too). The probe is Java's sky colour fogged toward
  its fog colour, as the shader pack's is, until a sky probe is drawn. Bedrock's documentation says
  the sky intensity scales the sky's specular light as well, and so it does here: the probe's
  weight carries it (`skyReflectionWeight`, see Reflections).
- **Emission** adds the albedo mixed toward its Rec. 709 luminance by `emissive.desaturation` of the
  lighting around the camera, times the emissive channel, times 64 pi lux (`SurfaceLight.EMISSIVE_LUX`):
  the emissive term of Bedrock's `DoDeferredShading`, whose `EmissiveMultiplier` is
  `4 pi b^2 m^2` with `b` 4 and `emissive_brightness_multiplier` `m` 1 (read from the Bedrock client
  1.26.65.1, FINDINGS-RE 116.4.4). `CameraSkyLight.lighting` blends the value over the biome corners
  as the rest of the lighting around the camera. Bedbug Vibrant reads it from
  `StateSlot.EMISSIVE_DESATURATION` (`emissiveDesaturation()` in `state.glsl`). `surface_emission` and
  `SurfaceLight.emission` are the same arithmetic as `TextureSet.desaturated`. A pack naming
  none states 0. `BlockPbrClientGameTest` reads what the emitting `tp:glow` shows over the same block with no emission,
  `tp:dull`, under the shader pack, because the pack's reflections and ambient terms are not modelled
  there and cancel in the difference.
- **A normal map's green channel points down the image**, toward increasing v, as Bedrock's heightmap
  path implies: its bitangent is `cross(normal, tangent)` with the image's rows running down, and the
  slope it works out from a heightmap points downhill in that frame. Mojang's texture set page does
  not state the convention. The tangent frame comes from screen derivatives of the position and the
  texture point, because Java's entity vertex carries no tangent. `BlockPbrClientGameTest`'s
  `tp:tilt` paints its tilt with green low, so the other convention fails its test.
- **A heightmap slopes a texel only within a twelfth of a texel of each edge**, at a depth of 0.25 and
  a strength of one, which is what Bedrock's gather-based heightmap path does. Read from the Bedrock
  client 1.26.65.1 (FINDINGS-RE sections 53.6, 98 and 106): Bedrock keeps no heightmap pixels. Its
  loader turns the heightmap into the edge form, each texel the slopes at its top, right, bottom and
  left edges, each slope `s` the texel's height less its neighbour's across that edge (heights 0 to 1),
  stored as `trunc((s / 2 + 0.5) x 255)`, the neighbour across the image's own border taken from its
  other side, so a sprite never reads the sprite beside it. The shader reads each slope as `2c - 1`
  within a twelfth of a texel of its edge (the top and left taken negative), flat under 0.005. So a
  heightmap of one height is flat whatever its colour: (255, 128, 0) becomes 127 at every edge.
  `TextureSet.normals` writes the same slopes into the `_n` of a block texture an add-on's
  `terrain_texture.json` names: left, right, bottom and top in red, green, blue and alpha, the bottom
  held at 254 or under; any other texture keeps its heights in alpha over a flat normal, read as a labPBR
  heightmap (`PackGameTests.anEntityTexturesHeightmapIsWrittenAsHeights` reads the test pack's
  `textures/entity/terrace`); `surface_normal` reads a texel whose blue is
  under 255 that way on an add-on block only, since every normal map Bedbug writes carries a blue of 255
  and a labPBR resource pack's `_n` holds ambient occlusion in blue (see "Marks only an add-on
  carries"). Decided here: the bottom slope of a step of 255 reads as 0.992. A heightmap's height is its
  red channel alone over 255, so a ramp in green, blue or alpha is flat (read from the Bedrock client
  1.26.65.1, FINDINGS-RE 112). A grey PNG is read by its stored bytes
  (`TextureSet.withGreyKept`), since Java's `getRGB` maps a grey image through a linear grey colour
  space. `BlockPbrClientGameTest` reads `tp:ridge`, whose heightmap steps the whole height at every edge
  of every texel, under 0.92 of `tp:level`'s light at noon, and `tp:dyed`, a heightmap of (255, 128, 0),
  within 3 percent of it.
- **A texture set Bedrock's schema refuses draws the missing texture.** Read from the Bedrock client
  1.26.65.1 (FINDINGS-RE 106.3 and 111): a set whose heightmap is not an image's name (a number, an array, a
  hex string) or
  that names both `heightmap` and `normal` is refused whole, its colour included. The block draws four
  8 by 8 quadrants, magenta (252, 0, 255) top left and bottom right and black in the other two, the
  reverse of Java's own missing texture, with a record of no maps, so the face keeps its
  own normal at a roughness of one. `TextureSet.tryFrom` answers such a set as `refused`, names it among
  the pack's answers with Bedrock's content error, and the conversion writes `TextureSet.missingTexture`
  in place of the texture with no `_n`, `_s` or glow, which Iris's defaults read as that surface.
  `PackGameTests.aRefusedTextureSetDrawsTheMissingTextureWithNoMaps` reads the test pack's `numeric` and
  `twofold` back, and `BlockPbrClientGameTest` finds their top faces magenta and black, magenta in the
  north west.
- **Subsurface scattering is Bedrock's**, read from the Bedrock client 1.26.65.1 (FINDINGS-RE section
  52.3), in the deferred pass of the Bedbug Vibrant pack under PBR (`surface_direct`,
  `SurfaceLight.Scattering`). The share s is the texture set's MERS alpha, which `TextureSet` writes into
  `_s` blue as `65 + 190 s` and `gbuffer_fragment.glsl` reads back (blue under 65 is none) into
  `colortex4`'s green. Bedrock keeps the metalness and s in one G-buffer byte, the larger winning and s a
  tie, so a texel keeps one of them. With `NL` the signed cosine to the light, `w` 0.307 and
  `D = (1 + w)^2`, the diffuse cosine is `shadow mix(max(NL, 0), max((NL + w) / D, 0), s)` under
  `1 - F`, plus `T s max((w - NL) / D, 0)` under neither. The engine's contribution and falloff scale
  are 1; no pack sets them. `T` (`sunThrough` in `shadow.glsl`) is read off Iris's one map
  (`shadowtex1`, hardware filtering off) at the receiver's light depth after the snap and the normal
  offset with no bias: per texel of a bilinear gather `1 - smoothstep(0, 1, t)`, t the occluder's
  thickness in blocks (`4 / |shadowProjection[2][2]|` a unit of map depth), at the shadow's own tap
  positions over the taps of the first cascade whose box holds the point (`shadowCascade`). Under
  blocky shadows that is one gather, still mixed over its four texels where the shadow compares one
  (FINDINGS-RE 91.2). It is 1 outside the map and without Sun Shadows, takes no fade and
  no cloud shade, and both terms are 0 where the sky light is nothing. A scattering texel takes no
  face test in `sunReach`, as the wrap reaches past edge-on and Bedrock lets the shadow map decide.
  **Point lights take the same wrap and back term** (FINDINGS-RE 91.1, `pointLit`), the back term
  outside `1 - F` as the sun's, under every Block Light Quality that lights surfaces. Bedrock reads its
  transmission `Tp` off the light's cube shadow atlas. Decided here, as Bedbug has none: under Point
  Lights+ `Tp` is the voxel walk (`pointLightReaches`) from a twentieth of a block inside the face,
  which leaves the texel's own block out. A block of the grid stops light whole and is a block thick,
  which `1 - smoothstep(t)` takes to nothing, so `Tp` is 1 or 0. Under Point Lights, which shades
  nothing, `Tp` is 1. The block light gate of the front measures the side the face looks out on;
  gated that way, a torch two blocks behind a veil gave its east face a tenth of the light from
  behind, where Java's light reached that face round the panel two levels short. Decided here, so a
  light does not pass a wall under Point Lights: the back term takes the face's block light against
  the point half a block behind the face, with a slack of four levels (`BACK_SLACK`), whole from four
  levels short of a straight line through the texel and nothing from five; behind a wall Java's light
  reaches the face far shorter or not at all. The air has no
  scattering term (91.1). **Translucent blocks scatter too** (91.3, below).
  `SubsurfaceClientGameTest` reads `tp:veil` (a panel two pixels thick scattering all it takes) and
  `tp:cloth` (none) lit from behind by the afternoon sun, against `SurfaceLight`, and under a stone roof
  that lets nothing through; `tp:frost` and `tp:glaze` (whole blended cubes of the veil's green at half
  alpha with a `light_dampening` of nothing, as glass, scattering all and none) the same way, against
  what the glaze's west face takes from the sun;
  and the veil and the cloth in a closed room with two torches behind them under Point Lights, against
  `SurfaceLight.pointLight`, under Standard, where they read alike, and under Point Lights again with a
  wall of stone between the torches and the panels, where they read alike too.
- **Blended and emissive materials and masked passes keep Java's render types**, as Bedrock's
  deferred pass draws only opaque and alpha tested geometry.
- **A combined layer may be written as values** (`[m, e, r]`, `[m, e, r, s]`, `#RRGGBB`,
  `#AARRGGBB`), which Mojang's texture set page allows; `TextureSet` makes a one texel image of it,
  which every map reader already scales.

**Blocks are shaded only by the Bedbug Vibrant shader pack** (see its section). Without Iris a
pack block's textures are stitched into Java's block atlas and drawn by the terrain shader, which
with Sodium installed is Sodium's own program. Neither vertex format carries a normal, the face shade
and ambient occlusion are already in the vertex colour, and neither program can be handed extra
samplers or a light direction without replacing it. Block texture sets keep their labPBR sidecars,
which Iris loads, and their glowing copy.

## Vibrant Visuals: Bedbug Vibrant (Iris)

`client/render/VibrantPack` answers whether Iris is installed and draws with the pack, and has Iris
load the pack again when its block names change. `VibrantPackFiles` copies the shader pack in
`src/main/resources/shaderpack/` into `shaderpacks/Bedbug Vibrant/` of the game directory as the
client starts, when Iris is installed, replacing its `shaders/` folder and leaving Iris's own
`Bedbug Vibrant.txt` beside it alone, and writes its `block.properties` again whenever the active
add-ons name other blocks. The player picks it in Iris's shader pack screen. Iris is `compileOnly` like Sodium:
`client/integration/IrisIntegration` is the only class naming Iris, loaded only while Iris is.
`-PwithoutMods=iris,sodium` leaves companion mods out of a dev run, which is how the suite runs
without Iris.

**The programs are static; the data is an image.** `VibrantState.STATE`
(`mcaddon:dynamic/vibrant_state`) is one row of `StateSlot.COUNT` texels, each holding a float as
its four bytes in memory order (`setPixelABGR` of `Float.floatToRawIntBits`), written every client
tick. The pack names it as an Iris custom texture by resource location (`customTexture.vibrantState`
in `shaders.properties`), which Iris looks up in the texture manager on every bind, so an image
uploaded again is read on the next frame. `shaders/lib/state.glsl` decodes a slot with `texelFetch`
and `uintBitsToFloat`. `StateSlot.PARTS` holds one bit per `VibrantVisuals` constant, in declaration order.
`client/render/VibrantState` writes it from a list of `StateRows`, each a `writeState` method on the
class that owns what its slots hold (`PlayerFog`, `CameraSkyLight`, `CloudGrid`, `EndSky`,
`SkyScattering`, `WaterMedia` and the rest), in a fixed order, the options' and the ambient rows
whether or not a world is open and the others only in a world. A slot no row writes in a tick holds
nothing. A new shader input is a `StateSlot` constant and a row beside the code it comes from.

**`StateSlot` is the layout, and Java is the source of every number the shaders share with it.**
Each `StateSlot` constant is a run of floats, laid out in declaration order, and Java writes it with
`StateSlot.X.put(state, values)`, which refuses values of another width. The pack reads a slot only
by its name: `lib/slots.glsl` holds `SLOT_<name>` and the mote layout, and `state.glsl` includes it
and names an accessor for each. `ShaderLayoutTest` writes `slots.glsl` from `StateSlot`, writes each
constant in its `SHARED` list (a GLSL `const` line in a shared include or a pack file, ending in a
comment naming its Java source) from the Java value, and fails on a shader reading a slot by number
or naming a `SLOT_` no constant declares. A file it had to write again fails the run, so the next
run passes once the written file is committed. The constants stay in place in their own files,
because a shared include is read by two preprocessors (`#moj_import` and Iris's `#include`) and
cannot include another file. A new slot or shared number goes into `StateSlot` or `SHARED`, never
by hand into GLSL.

**Java's light map is read between its texels.** The pack lights a pixel from Java's light map at the
light coordinate its face's corners blend (`lightmapAt` in `lib/common.glsl`), interpolated by hand
between the map's sixteen levels, as Java's own terrain shader reads it. Read at its nearest texel,
the block share stepped a whole level at a time, and the steps followed the diamond contours of a
light's spread: the rounded plateaus round the glow berries on the floor and ceiling of capture scene
09 B. Bedrock's block term is the block light its G-buffer interpolates (FINDINGS-RE.md section 11),
so it varies smoothly across a face. `CaveLightClientGameTest` reads a far wall lit by a light block:
no pixel differs by more than 6 percent from the next, where the nearest read stepped 10 percent.

**The frame reaches the colour grade in more than eight bits.** The pack lights a cave by Bedrock's
fifth power of the sky level, so a cave's frame holds channel values of 5 to 30, and the grade's auto
exposure then raises it by up to seven stops. Handed over as eight bits of sRGB, each step between two
of those values became a step of up to 16 percent in the graded frame, in bands along the light's
contours. Bedrock keeps its frame in floating point until it tone maps. So `colortex0` is `RGBA16F`,
and while colour grading is on the pack's `final` writes the frame through `encodeFrame`
(`transfer.glsl`): the colour times the power of two that lifts its brightest channel into the top
half of eight bits, the power in alpha. `GradePass` copies the frame aside through
`frame_decode.glsl` into sixteen bits a channel, read back with `decodeFrame`, before any of its
passes reads it, and draws even a grade that leaves the frame alone, so the encoding never reaches
the screen. `VibrantState.encodesFrames` is `StateSlot.FRAME_ENCODED` of the state the pack draws with now, set while
the grade exposes the frame (colour grading on, or `VibrantPack.drawsBedrockLight`), and the pack in
use is Bedbug Vibrant. 26.1.2 has no sixteen bit format to read
it back into, so there `FRAME_ENCODED` stays nothing and the bands stay. `CaveLightClientGameTest` reads a gray concrete floor down a
graded dark cave: no pixel differs by more than 6 percent from the next, where the eight bit hand-over
made steps of 16 percent.
On 26.1.2 a test reading the frame through `UngradedFrame` gets those eight bits, stopped at one. A
test, or the part of one, that reads light past one or a share of light under a step of eight bits
returns there through `VibrantShaders.SCENE_LIGHT_PAST_ONE`, which is false before 26.2, with the
reason beside it.

**Vibrant Visuals needs this pack.** The volumetric fog, the water, PBR, sun shadows, reflections
and block lights are drawn only while Iris draws with it (`VibrantPack.drawing`); with another shader
pack or none, the parts that need it draw nothing. The colour grade, its auto exposure and tone mapping, and the sky scattering
still apply, as they work on the final frame Iris hands the main target and on Java's sky colours.

**The programs.** Every world program writes the colour Java draws to `colortex0`, so a pixel the
later passes leave alone looks as in Java. `oldLighting = false` takes Java's face shade out of the
vertex colour, and `lib/gbuffer_fragment.glsl` puts it back on that colour (1 up, 0.5 down, 0.8 north
and south, 0.6 east and west, mixed by the normal's squared parts), and on the albedo it also writes,
as Bedrock's G-buffer albedo carries it. `gbuffers_textured_lit` (the fallback of terrain, entities, the hand and particles) is
`LIT`: it writes the albedo with a lit flag in `colortex1`, the face normal (octahedral) and the
light coordinates in `colortex2`, the normal its texture set maps and the metalness and roughness in
`colortex3`, and the emissive share in `colortex4`. `deferred` relights a flagged pixel with
`surface.glsl`'s `surface_direct`, the direct term of `SurfaceLight`, which the install
copies into `shaders/lib/` with the other shared includes (`VibrantPackFiles.SHARED`) so there is one
source, and an ambient term of its own (below).
`gbuffers_basic` (a lead, the block outline) and `gbuffers_textured` (spider eyes, the beacon beam)
are not `LIT`: they keep Java's colour, `gbuffers_basic` taking Java's light map as Java's lead does,
and write nothing to `colortex1` in their own blend, which clears the flag under an opaque pixel. A
flag left from the surface behind had the deferred pass light that surface in the pixel's place, so a
lead showed only its shadow. `UnlitDrawingClientGameTest` reads a lead between a fence and a pig in
front of a wall with Sun Shadows on, and a wandering trader made invisible and visible again.
`composite` lays Java's fog over everything (Iris leaves fog to the pack: the environmental distances
spherical, the render distance cylindrical, as `fog.glsl`), then the volumetric air. The environmental
fog at Java's defaults, 0 to 1024 blocks, which every biome no pack fogs gets, is left out: Bedrock
fogs such a biome from 0.92 of the render distance (Mojang's `default_fog_setting`), which the render
fog covers, and Java's added a hundredth of the daytime fog colour every ten blocks, which the exposure
lifted into a blue haze over every closed room and cave (`DarkRoomClientGameTest` reads a stone room's
floor near and six blocks off). Java's rain fog never reaches a frame the pack draws
(`AtmosphericRainFogMixin`): in rain or snow Java moves its atmospheric fog to start 160 blocks behind
the eye and end 256 nearer, by a share it eases toward the rain level only while the camera's sky light
is over 8, and Bedrock has no such fog. Where that share stood when a picture was taken changed from
run to run, so snow pair 18 came out with a fog of about 0.7 lux over every near surface in most runs
and without it in others. **The fog's colour is the sky's in the pixel's direction** wherever
the sky scattering paints the sky: Bedrock's deferred pass, its clouds and its weather fog toward the
scattering term, and under Vibrant Visuals a fog file's `fog_color` reaches no pass, only its
distances (read from the Bedrock client 1.26.65.1, FINDINGS-RE sections 25 and 26.4). So a far
mountain fades into the sky behind it, and the rain's fog is the rain sky's grey, where it was the
fog file's weather colour. The fog's distances in weather are `PlayerFog`'s, the air's and the
weather's fractions mixed, while the Bedbug Vibrant pack draws by the weather weight
(`WeatherWeights`), which lags the rain by seconds, as Bedrock's does; else by the rain level. A
place whose fog states no `weather` block takes the bottom of the stack's, 0.23 to 0.7 of the render
distance, as Bedrock's fog stack falls through a layer that leaves a setting out: Mojang's ice plains
fog states only water, and Bedrock fogs its snowfall by those distances (read from the Bedrock client
1.26.65.1, FINDINGS-RE sections 26.1 and 117.1). The start is then held at no more than
`R - clamp((R - 40) / 2, 4, 96)` (`PlayerFog.held`). **These distances reach the pack through its
state image** (`PlayerFog.painted`, `StateSlot.PAINTED_FOG`, `paintedFogDistances()` in `state.glsl`):
Iris hands a pack its own copy of the game's fog, which `PlayerFog.paint` does not reach, and in rain
that copy holds Java's default of 0 to 1024 blocks, so a pack reading it drew no rain fog at all (pair
16 went from 20 to 29 in the pair gate, FINDINGS-RE section 52.1). `composite` reads the painted
distances wherever Bedbug painted a fog (an add-on's air, the weather mix, lava or powder snow), and
Iris's copy, with its 0 to 1024 default left out, only where it painted none. `RainFogClientGameTest`
reads two black walls in `tp:glade`'s rain, 20 and 44 blocks off. A far pixel the
fog took is handed to the grade as the sky it fades into, with the air over it as over the sky, and
its lit share takes the air in its own light first (`composite2.fsh`).

**The lit frame is handed on in sRGB.** The deferred and composite passes and the clouds write
`encodeSrgb` of their linear light, and read the frame back with `decodeSrgb`, because the colour
grade, the water code and the screen read the frame as sRGB. A texture's albedo is still decoded by
the 2.2 power, Bedrock's `pow` path. Handed on with the 2.2 power, a pixel lit at 0.0001 was read back
as 0.0012, where the sRGB curve is a straight line near black, and the Bedrock pairs' closed stone room
(scene 10) was drawn at twice Bedrock's brightness. The sky is Java's
colour fogged toward the horizon by distance (`gbuffers_skybasic`).

Decided where Mojang publishes nothing, read against `DeferredShading`, `PopulateVolume` and
`VolumeScattering` in veka0/mcbe-shader-codebase:

- **Sun Shadows** turns Bedrock's lighting on for lit pixels: `surface.glsl`'s `surface_direct` with
  the geometry normal and a rough dielectric (metalness 0, roughness 1), scaled by the shadow, plus
  the ambient light. A face turned from the light is wholly in shadow. With it off and PBR off a
  pixel keeps Java's colour.
- **A face the sun lies along counts as turned toward it** (`FACE_EDGE_ON` in `deferred.fsh`).
  Java's sun moves in the plane across east and west, so every face looking north or south lies
  exactly in its plane in the afternoon, and the face normal read back from its 16 bit octahedral
  encoding in view axes gives the cosine either sign by up to 5e-5, depending on how the camera is
  turned. Tested against nothing, such a face took the sun on the sides its normal map turns toward
  it from one view and no sun from a view a few degrees away. Bedrock's `DoDeferredShading` tests
  no face at all: it lights the mapped normal and moves the shadow point along it, so its shadow
  map alone decides. A face within 1e-3 of edge-on therefore goes to the shadow map.
  `EdgeOnSunClientGameTest` reads `tp:relief`, a sandstone cut in diamonds whose sides its normal
  map tilts 45 degrees east and west, at 10500 from 22 views ten degrees apart: lit, the share by
  which the west sides outshine the east sides rises steadily from 1.10 to 1.32 along each arc; with
  the face tested against nothing it fell to between 0.89 and 1.09 in 9 of the 22 views, jumps of up
  to 0.27.
- **The sun reaches no pixel whose sky light is nothing**, as Bedrock's
  `DirectionalLightSkyLightHeuristicToggles` decides in `DeferredShading`, whatever the shadow map
  says, the level read as the floor of sixteen times its coordinate so a level of nothing is never
  rounded up. Under Sun Shadows the sun's light is the light map at full sky light wherever the shadow map
  lets it through, as Bedrock's sun has one illuminance. With PBR alone it is the light map at the
  texel's sky light, the only measure of how open a place is without a shadow map. In the End the
  directional light is the End flash, which neither rule cuts (see "The End flash and emissive
  desaturation").
- **The ambient light is Bedrock's deferred one, read from the Bedrock client 1.26.65.1**, the same
  `surface_ambient` of the PBR section (see "Vibrant Visuals: PBR" for the terms and the lux to
  linear light mapping): `max(B 5.625 + Sky.rgb Sky.w mix(s^5, s^3, c), floor)` lux times
  `SURFACE_PER_LUX`, so a cave darkens fast away from its openings while the camera is in it and less
  fast while the camera stands in the open. The sky intensity, the eased camera sky light `c` and the
  floor reach the pack as `StateSlot.SKY_STRENGTH`, `CAMERA_SKY` and `AMBIENT_FLOOR` (`skyIntensity()`, `cameraSky()`, `ambientFloor()`).
  `B` is Java's block light less the light Java's map holds where no light reaches (bluish, and far
  from black), so a place no light reaches falls to the floor. Removing it everywhere keeps the block
  share continuous where a light's reach ends. Bedrock takes 5.625 lux of a full block light, against
  the 25 its noon sky gives, so a room lit only by blocks is far darker than Java draws it, as
  Bedrock draws it before its exposure lifts the frame; Bedrock on PC draws no point lights.
- **The albedo carries Java's shade of the face** (`javaShade`), multiplied into the texture's colour
  before it is decoded, so the sun, the ambient light, the point lights and the emission all take it.
  Read from the Bedrock client 1.26.65.1: Bedrock's G-buffer albedo is the texture times a vertex
  colour holding the classic shade (1 up, 0.5 down, 0.8 on Z, 0.6 on X) and the ambient occlusion,
  applied before the 2.2 decode, and every lit term multiplies that albedo. **A leaf takes the shade
  and the occlusion to the power 0.8** (FINDINGS-RE 87.7): Bedrock's mesher writes an opaque block's
  colour as `floor(tint x shade x ao)` and a leaf's as `floor(tint x (shade x ao)^0.8)`, the tint
  linear, so an unoccluded leaf down face is 0.569 of its tint where a stone one is 0.5. The pack asks
  Iris for `separateAo`, so a terrain vertex carries its occlusion in its colour's alpha, apart from the
  tint; `gbuffer_vertex.glsl`, `gbuffers_water.vsh` and `shadow.vsh` fold it back into the colour on
  every terrain stage (by `renderStage`) and set the alpha to one, and a leaf's vertex (`block.properties`
  id 10002) carries `(shade x ao)^-0.2` on top, so the fragment's `javaShade` leaves it at
  `(shade x ao)^0.8`, per vertex as Bedrock's mesher bakes it. Decided here, since 87.7 reads one oak:
  every Java leaves block takes the rule (oak, spruce, birch, jungle, acacia, dark oak, mangrove,
  cherry, pale oak, azalea, flowering azalea and the three poplars), a pack's own block does not, and
  the power applies to Java's own occlusion, whose steps are not Bedrock's 1, 0.8, 0.6, 0.4 and 0.2. The
  byte `floor` is left out. `LeafShadeClientGameTest` reads a ceiling half of leaves and half of
  stone with the pack and without it, and finds the leaves 0.5^-0.2 times as bright against the stone
  and no stone pixel brighter, which an occlusion left out of the colour would make it. `CaveLightClientGameTest` reads a wall at one sky light beside one at another, with
  the camera in the cave, at the ratio `SurfaceLight.Ambient.diffuse` gives. The level is the one the
  face's corners blend, read continuously as Bedrock's G-buffer keeps the interpolated light map
  coordinate; read as a whole level it stepped at every block's edge, which the steep power turned
  into rings round every opening. The same test reads a quarter of a block either side of a face's
  middle at the blended levels' ratio.
- **A face's corner takes the sky light Bedrock's mesher gives it** (`CornerSkyLight`,
  `SodiumCornerLightMixin`), while Bedbug Vibrant draws. Read from the Bedrock client 1.26.65.1
  (FINDINGS-RE sections 86.1 and 86.2): both editions store sky light by one rule (a leaf takes a level
  off going down and sideways), and Bedrock's mesher gives each corner the highest of the face's own
  block and the four blocks round the corner in the layer the face looks into, where Java's and
  Sodium's smooth lighting take the mean of the four. Sodium meshes the terrain whenever Iris draws, so
  the mixin wraps its corner blend (`AoFaceData.calculateCornerBrightness`). Under one layer of leaves
  an inner underside reads the leaf's 14, where the mean gives the air's 13; under a natural oak
  canopy the undersides' mean rose from 13.0 to 13.6, against Bedrock's 13.5. The pack reads the
  coordinate in Bedrock's unit: Iris hands it as `(16 level + 8) / 256`, `lightLevel` takes it back to
  `level / 15`, and the sky reflection weighs `16 level / 15`, Bedrock's `byte x 16 / 255`. Decided
  here: block light keeps Java's mean, since section 86 reads only the sky. Switching the shader pack
  meshes the terrain again, which applies or drops the rule. `LeafUndersideLightClientGameTest` reads
  Sodium's corners of an inner and an edge leaf under such a layer.
- **A leaf face's corner takes the occlusion Bedrock's mesher gives it** (`LeafOcclusion`,
  `SodiumLeafOcclusionMixin`), while Bedbug Vibrant draws. Read from the Bedrock client 1.26.65.1
  (FINDINGS-RE 113.3): a corner counts four blocks of the layer the face looks into (the block in front
  of the face, the two side blocks touching the corner and the diagonal block), each that counts taking
  0.2 off, and the diagonal is always read. Java's and Sodium's smooth lighting count the same four
  with the same step, but where both side blocks are view blocking they read a side block in place of
  the diagonal. Leaves are never view blocking, so a crown of leaves is lit the same either way; a
  corner between two logs or two stone blocks with air on the diagonal takes 0.6 where Java gives 0.4.
  A leaf, a log and stone count one step, and glass, ice and a bottom slab count nothing (114.4).
  Java counts every block of a full collision shape save glass (`TransparentBlock`), ice among them,
  so a block of full collision that does not render solid counts only when it is a leaf
  (`LeafOcclusion.counts`). Decided here for the blocks 114 did not read: every other such block
  (slime, a spawner) counts nothing, and a block Java does not count (a top slab, a stair) counts
  nothing. The mixin reads Sodium's `faces` local by type. `LeafOcclusionClientGameTest` reads
  Sodium's corners of a lone leaf over air, a leaf beside it, a leaf on the diagonal, two logs, two
  stone blocks, a slab, glass and ice, and a stone block's corners, which keep Java's rule.
- **Two touching leaves keep one face between them while Bedbug Vibrant draws** (`LeafPairs`,
  `SodiumLeafPairsMixin`, FINDINGS-RE 113.4 and 114.4, read from the Bedrock client 1.26.65.1): of an
  x pair the +x face of the leaf with the lower x, of a z pair the +z face of the leaf with the lower
  z, and of a y pair the -y face of the upper leaf, any kinds of leaves. It is drawn only while each
  leaf has a neighbour that leaves a face open, glass and ice counting as open and stone as closed, so
  a leaf with no such neighbour draws no face at all and no face is drawn toward it. The quad is drawn
  from both sides (below) and keeps its own vertex colour, its front block counting one occlusion
  step. Java draws both faces of every pair. The mixin answers Sodium's `shouldDrawSide` for a leaf
  facing a leaf. Decided here for the blocks 114 did not read: a neighbour leaves a face open when it
  is no leaf and its face toward the leaf does not occlude the whole face, so a slab, a fence and
  water are open. `LeafPairsClientGameTest` counts the faces Sodium meshes for each leaf (the test
  source set's `SodiumMeshedLeafMixin` hands them to `Meshed`) in pairs along x, z and y, an oak and a
  birch pair, a cube of eight leaves (36 faces, Java 48), a leaf beside glass, and a pair whose second
  leaf glass or stone closes in. Measured on 26.2 in a dark forest of seed 12345 at render distance 5: 76,000
  leaf faces meshed against Java's 237,000, and Sodium's mesh time per section the same within the
  noise of six rounds (medians 2.6 and 2.9 ms).
- **A lone oak's crown edge at dusk takes Bedrock's terms** (FINDINGS-RE section 87, the same scene:
  forest foliage, a trunk of six on two dirt blocks, 12400, Mojang's default visuals and block
  materials). Over the down-facing leaf texels at sky 14 to 15, in the grade's scene light: `F0 A + B`
  0.027 to 0.040, the blurred probe within 10 percent of Bedrock's face means at mips 0, 6 and 7, the
  sky ambient (2.64, 3.61, 5.51) lux, the diffuse exactly `albedo x surface_ambient` plus the sun,
  leaves at a subsurface share of 0.69 with up to (2.4, 1.3, 0.3) lux through an edge leaf, and a
  linear albedo green of 0.024. The median specular over diffuse is 0.39 to 0.44 looking up from
  under the edge (Bedrock 0.23 to 0.44) and 0.57 to 0.69 from the side (Bedrock 0.43 to 0.54). Read
  with a plains tint the albedo is yellower (red over green 0.72 against 0.51 in the forest), which
  is Java's plains foliage colour.
  Read per sky bin of 87.1 through `VibrantDebug` (pair 87u, under the west edge), every term of the
  down faces stands close to Bedrock's, the largest differences being about 10 percent (the probe
  weight in the lowest bin, the specular over diffuse in three bins, the scene light's red): the
  probe weight 0.21, 0.36, 0.49 and 0.50 (Bedrock 0.19, 0.37, 0.49, 0.50), the irradiance (1.88,
  2.52, 3.86) up to (3.58, 4.05, 5.50) lux (Bedrock 87.7: (1.93, 2.52, 3.79) up to (3.53, 3.99,
  5.41)), the sun and subsurface light 0.03 up to (1.00, 0.54, 0.12) and the share of texels whose
  red irradiance passes their green 0.12 in the top bin (Bedrock 0.12), the median specular over
  diffuse 0.25, 0.35, 0.39 and 0.30 (Bedrock 0.23, 0.36, 0.44, 0.27), and the scene light (0.035,
  0.082, 0.018) in the lowest bin (Bedrock 87.6: (0.032, 0.077, 0.018)). The top bin's albedo stands
  under Bedrock's (green bytes 53 against 56, scene green 0.171 against 0.194). A third of the
  crown's leaf pixels in that view are west faces lit by the low sun, (45, 56, 33) after the grade
  against (31, 42, 24) for the down faces, and they are what makes the whole crown warmer than its
  undersides; FINDINGS-RE holds no Bedrock values for them.
  The post chain treats them as Bedrock's does (87.5): fed Bedrock's own scene light, grid, Gaussian,
  bloom and average at a crown edge texel, the local exposure, the grade and `generic` give Bedrock's
  factor, graded value and back buffer to the byte.
- **The block atlas's mip levels take Bedrock's alpha while Bedbug Vibrant is chosen**
  (`client/render/BlockAtlasMips`, FINDINGS-RE 113.5, read from the Bedrock client 1.26.65.1):
  Bedrock's colour atlas is a plain box filter of alpha, each level's alpha the mean of the four texels
  above, so an oak leaf's share of texels at alpha 0.5 or more is 0.672, 0.609, 0.938 and 1 at levels 0
  to 3, and a leaf seen far off or near edge on draws solid. Java (`MipmapGenerator`, the same on 26.1.2
  to 26.4) gives a texture with transparency, and the leaves and flowers its `.mcmeta` names as
  `dark_cutout` or `strict_cutout`, a cut out chain whose alpha it scales back toward level 0's coverage
  (`scaleAlphaToCoverage`): 0.609, 0.688 and 1 for the oak leaf, its alphas just over and under the cut,
  so the holes stay open at the levels between. `SpriteLoaderMipsMixin` marks every sprite the block
  atlas stitches, and `SpriteContentsMipsMixin` lays the box filtered alpha over the chain Java made,
  keeping its colour. Decided here: the rule covers every sprite of the block atlas, since 113.5 reads
  the whole atlas as one box filter, and the colour of each level stays Java's (Java's fill of a clear
  texel's colour from its neighbours, and its darkening for `dark_cutout`), since Bedrock's colour
  filter was not read. The atlas is built as the resources load, so the rule follows the choice in
  Iris's config (`VibrantPack.chosen`), and choosing the pack or leaving it loads the resources again,
  about four seconds. Each stitched atlas records the choice it took, and a load in progress is told by
  its overlay: a failed load never completes `reloadResourcePacks`' future, and the overlay holds
  through the game's recovery load too. Outside Bedbug Vibrant the chain is Java's. The client game tests run with
  `-Dmcaddon.atlasFollowsPack=false`, which holds the atlas Java's whatever the choice
  (`BlockAtlasMips.following`): two loads for each of the 52 tests that choose the pack cost about seven
  minutes. `LeafMipsClientGameTest` turns it on, reads a wall of oak leaves in front of red concrete
  where a texel spans three pixels, with the pack, once with each atlas: no concrete shows with
  Bedrock's alpha and 0.02 of the wall with Java's (both faces of each leaf drawn, below).
- **A leaf's faces are drawn from both sides while Bedbug Vibrant draws the world**
  (`client/render/DoubleSidedCutout`, FINDINGS-RE 113.2 and 113.4): Bedrock draws its leaves with
  culling off and turns the G-buffer normal of a face seen from behind toward the eye, so through a
  hole in a leaf's near face the back of its far face shows, where Java's culled draw shows what lies
  behind the block. Sodium leaves out the faces turned away from the camera (its block face culling)
  and the pipeline culls back faces, so both are turned off for Sodium's cut out pass.
  `SodiumDoubleSidedCutoutMixin` turns off the first (Sodium fills its draw commands in `render` to
  26.2 and for every pass in `prepare` from 26.3). To 26.2 the game sets the cull state at each draw,
  and `DoubleSidedCullMixin` answers `GlCommandEncoder.applyPipelineState` with no culling while the
  cut out pass draws. From 26.3 Iris 1.12 works a pipeline's cull state out once as it builds its own
  pipeline from the game's, on OpenGL and on Vulkan (`PipelineState.cull`), and builds them again as
  it loads a pack, so `IrisDoubleSidedCullMixin` answers no culling for Sodium's `terrain_cutout`
  pipeline while Bedbug Vibrant is the chosen pack; Iris builds its shadow pipelines with no culling.
  `gbuffer_fragment.glsl` discards a back face of any cut out block but a leaf (block id 10002), since
  a crossed plant carries a quad for each side, and turns a leaf back face's normal round; its shade
  stays the face's own, as Bedrock's mesher bakes it into the colour. Between two leaves one face is
  kept (`LeafPairs`, above). Measured on the oak pair of 87 (sky inside the crown, the leaf mask closed
  by a 12 pixel disc, sky told by colour; Bedrock 0.0275 side and 0.0328 under): 0.0672 and 0.1021
  culled, 0.0271 and 0.0385 with both sides and one face per pair. The down faces of the top sky bin,
  the backs of up faces counted with them as Bedrock's G-buffer counts them, read a green albedo byte
  of 56.2 under (Bedrock 55.8), 9.5 percent of them backs of up faces (Bedrock 7.3).
  `LeafFacesClientGameTest` reads one leaf three blocks off in front of red concrete: 0.33 of it shows
  concrete without the pack and 0.12 with it, on OpenGL and on 26.4's Vulkan. Its cost was measured on
  26.2 on an RTX 3060 at 1920 by 1080 under gamescope, render distance 12, in a dark forest of seed 12345
  with the pairs' qualities: a GL timer round `GameRenderer.render` read 16.92 and 16.92 ms a frame
  (median of about 1160 frames) drawn from both sides and 16.86 and 16.85 ms culled, two alternating
  rounds each, so about 0.07 ms.
- **The shadow** is Iris's one map, 4096 texels across, laid out as nested square rings round one
  centre (`shadowClip` in `shadow.glsl`), where Bedrock draws up to four cascades of 2048 over 21, 43,
  64 and 128 blocks of view depth at Ultra (`shadow_configuration.pc.*.json` in Bedrock's renderer). Read from FINDINGS-RE section 48 (a
  RenderDoc capture of 1.26.65.1): `nl = max(N . shadowDirection, 0)` with `shadowDirection` the way
  the light travels, so a face turned toward the light takes nl = 0, the whole normal offset of
  `0.065 (1 - nl)` blocks (`normal_offset_strength`) along the normal its maps give it, and the depth
  bias `b + s tan(acos(max(nl, 0.04)))` of its cascade; then `clamp(round(width), 1, 9)` bilinear
  compares a texel apart across and down, laid out as Bedrock lays them, and the shadow fades to lit
  by `smoothstep(120, 128, viewDepth)`. **Each point takes the numbers of the first cascade whose box
  holds it** (FINDINGS-RE section 51.2, `shadowCascade` in `shadow.glsl`), the point taken after the
  normal offset: a box is centred on the camera plus its forward way (pitch included) times the middle
  of the cascade's slice of view depth (10.69, 32.01, 53.35 and 96.01 blocks at Ultra), reaches its
  half width either side across the light, its half width beyond the centre along the way the light
  travels, and 256 blocks plus its half width the other way. So cascade 0, 58.8 blocks across round a
  point 10.69 ahead, holds points well past a view depth of 21.35. Read from the Bedrock client
  1.26.65.1 (FINDINGS-RE section 79.1): a slice ends at `n + range (128 - n)` with `n` the file's
  `shadow_range.near` of 0.025 and `range` its 0.1666, 0.3333, 0.5 and 1, the first slice starting at
  `n`, and its box is the sphere round the slice's frustum, a half width of
  `sqrt(((f - n) / 2)^2 + 1.64738 f^2)` for a slice from n to f (`Cascade.halfWidth`), 1.64738 being
  `tan^2(35 degrees) (1 + (1060 / 690)^2)`: 29.398, 55.808, 82.850 and 167.375 blocks at Ultra. The
  other presets take the same rule for their own slices. **Decided here, as Java
  has one map:** only the bias, the slope and the filter follow the box, all read from Iris's one map,
  whose rings (below) are snapped to their texels where Bedrock snaps each box's centre; and a point no box holds takes the last cascade's numbers (Bedrock's answer there is
  not published). **The rings stand for the cascades in one map, and each moves only by whole texels
  of its own.** Ring 0 has texels of 1/32 of a block out to 32 blocks from the centre, ring 1 of 1/16
  out to 64 and ring 2 of 1/8 out to 128, so the map holds 2048 texels either way from the centre.
  Bedrock's texels are 0.029, 0.055, 0.081 and 0.163 blocks out to 29, 56, 83 and 167 blocks; ring 0
  is as fine as its cascade 0 and reaches further, and the outer rings are a little coarser than its
  cascades 2 and 3. A point's place in the map is worked out per axis of the light's frame, ring by
  ring, so every ring is a uniform map and a ring's texels lie on a lattice of its own texel size.
  The centre is the camera moved ahead along the view by the middle of the first cascade's slice (slot
  148), as Bedrock centres its cascade 0, then put back onto the lattice of the coarsest ring, 1/8 of a
  block in the light's frame, which lies on every finer ring's lattice too. The lattice is laid from a
  world point on a grid of 1024 blocks near the camera (`cameraPositionInt` and `cameraPositionFract`),
  which keeps the arithmetic in floats exact to about a ten thousandth of a block; crossing a line of
  that grid moves the lattice once. Iris still moves its projection on its grid of `shadowIntervalSize`
  (2 blocks), and the centre is worked out from the light's frame without it, so that step moves no
  shadow. A point near a ring's edge changes ring as the camera moves or turns, as one near a
  cascade's edge does in Bedrock. Decided here, as Java has one map: the rings share one centre, where
  Bedrock centres each cascade on its own slice; and the filter takes Bedrock's taps of the cascade a
  point is in, a texel of the ring the point is in apart. A triangle reaching across a ring's edge is
  drawn straight in the map between its corners, so it bends a little across that edge; Minecraft's
  faces are no larger than a block. `SlidingCameraShadowClientGameTest` slides a spectator 0.13 blocks
  at a time over 60 steps 22 blocks from eight rows of slabs at heights 4 to 11, at four shadow cells a
  block, and finds no cell that changes; with the earlier map, warped round its middle, 2 to 8 cells
  changed at each line of Iris's grid crossed. A cascade's bias and slope are in Bedrock's light space depth of 0 to 1, which spans
  128 blocks past the box's half width (`Cascade.depthBlocks`), a lit face at Ultra moving 0.083,
  0.37, 0.79 and 1.33 blocks toward the light. The four cascades write `StateSlot.CASCADES` (reach,
  bias in blocks, slope in blocks, taps) and `CASCADE_BOXES` (the slice's middle and the half width),
  their count `CASCADE_COUNT`. The normal offset of 0.065 and the map of 2048 texels over 128 blocks are the values the
  Bedrock client 1.26.65.1 uploads (`ShadowFilterOffsetAndRangeFarAndMapSizeAndNormalOffsetStrength`,
  read on a running game). `shadow_style` comes from the active packs' `shadows/global.json`
  (`bedrock.ShadowStyle`, the last pack stating one winning, `StateSlot.BLOCKY_SHADOWS`). The texel size is the pack's
  `texel_size` (`StateSlot.SHADOW_TEXELS`); where no active pack states one it is the player's
  `client.render.ShadowTexels` option (Blocky Shadow Detail, 4 to 64, 16 by default, saved as
  `mcaddon.shadowTexels`), and `ShadowTexels.OVERRIDE` (Ignore Add-On Shadow Detail, off by
  default, `mcaddon.overrideShadowTexels`) has the option win over a pack's too
  (`ShadowStyle.texels`).
  Read from the Bedrock client 1.26.65.1 (`QuantizationParameters` on a running game): with no such
  file in any pack Bedrock draws blocky shadows at 16 texels a block; a file stating no style is soft,
  as Mojang's shadows page says. Under `blocky_shadows` the map is read
  with one compare of the nearest texel, and before any of the above the point is moved to the middle
  of the cell of `1 / texel_size` blocks it lies in, within the plane of its face (`texelCentre` in
  `shadow.glsl`), so a shadow's edge steps across a face a texel at a time; the point lights are read
  at the same point. Under `soft_shadows` neither happens. Bedrock's face normal there is rounded from
  screen derivatives; the face normal of `colortex2` is used here. The test pack states
  `blocky_shadows` at 32 texels, and `SunShadowsClientGameTest` reads the edge stepping at an odd
  thirty-second of a block with the override off and at an even one with the option at 16 overriding
  it, from frames aimed at several places, which all agree. **A blocky edge is a staircase along the
  edge**: the shadow map's own edge wanders by a few thousandths of a block from one row of cells to
  the next, so where the true edge lies near a cell's middle it steps a cell further along in one row
  than the next. A test reads its points in the middle of a row, never on a row boundary, where each
  pixel takes one row or the other and the step seems to move with the frame. **Clouds shade the
  sun.** Bedrock draws its clouds into a layer of the cascade array and multiplies the light by
  `min(1, max(f, 0.6))`, f the share of up to 9 by 9 taps no cloud covers (FINDINGS-RE 48.4). Java's
  clouds are not in Iris's shadow pass, so `cloudShadeAt` in `shadow.glsl` reads Java's own cloud
  texture (`customTexture.cloudCells`, `minecraft:textures/environment/clouds.png`) where the way to
  the light crosses the slab, on the grid Java's clouds are drawn on (below): a texel is a cell of 16
  blocks, one with an alpha of 10 or more holds a cloud, the cell column is `(x + 0.02 t) / 16` and
  the row `z / 16` at game time t, and the slab is 4 blocks over Java's `CLOUD_HEIGHT`. **Java's
  clouds are drawn on Bedrock's grid while Bedbug Vibrant draws the world** (`client/render/CloudGrid`,
  `CloudGridMixin`), read from the Bedrock client 1.26.65.1 (FINDINGS-RE section 64): a texel of
  `clouds.png` is a cell of 16 blocks, the rows start at z 0 and the columns drift 0.02 blocks a tick
  toward -x, where Java draws cells of 12 blocks, rows 3.96 blocks off and a drift of 0.03. Java's
  26.2 `clouds.png` is 256 by 256 with 18103 texels at an alpha of 255 and the rest at 0, the count
  Bedrock's holds, so Java's picture is taken for Bedrock's; whether every texel agrees was not
  checked. Without the pack Java's own grid stands, and a switch between the two builds the mesh
  again. Java's cloud range option still decides how far the clouds reach, where Bedrock's grid at the
  pairs' quality covers one round of the texture. `CloudShadowClientGameTest` reads the cell
  `CloudRenderer` built its mesh round on both grids. Bedrock drifts its clouds by the client ticks
  since the world opened (FINDINGS-RE 83.1), so two players in one Bedrock world see them in different
  places. Decided here: Bedbug drifts them by Java's game time, which every client of a server shares,
  so they agree. A Bedrock picture's clouds stand where Java's stand at the game time
  `409600 k + (50 D mod 204800)` for a drift of D blocks (83.2), which a pair names as its cloud clock.
  `CloudGrid.writeState` hands on whether clouds shade (Sun Shadows on, Java drawing clouds: the option not
  Off and the cloud colour not clear, and the sun above the horizon, since Bedrock's clouds cast no
  shadow while the light is the moon: read from the Bedrock client 1.26.65.1, FINDINGS-RE 59.6 and
  62.10), the drift in cells and the height (`StateSlot.CLOUDS_SHADE` to `SURFACE_CLOUD_EDGE`), each
  client tick. Decided here: a surface reads the slab at points no more than six blocks apart across,
  the most covered deciding, and the air and the water read it once, in its middle. Bedrock's cloud
  layer is an orthographic box 300.26 blocks either side of the camera plus 64 blocks along its
  forward way, 2048 texels across (0.2932 blocks a texel, FINDINGS-RE 51.2), and a point outside it
  across the light takes no cloud shadow. A cell's edge fades over the filter's taps across, a texel
  of that layer each: 9 (`cloud_shadow_pcf_width` held to 9, `SURFACE_CLOUD_EDGE`) on a surface and on the water's
  sun glint, and `round(s width)` held to 9 in the air and the water's volume (`AIR_CLOUD_EDGE`), `s` the
  Volumetric Fog Quality's `shadow_pcf_scale`: 1 at Low, 4 at Medium, 8 at High and 9 at Ultra with
  Ultra's shadows (FINDINGS-RE sections 59.7 and 89.1). Bedrock's
  water extinction, caustics multiplier and ambient terms read no shadow; the caustics multiply a
  direct light the clouds already dimmed. `CloudShadowClientGameTest` reads white ground under a cloud
  and beside it in the grade's scene light. **Bedrock's blended
  blocks cast none** (FINDINGS-RE 99): glass, stained glass, pane edges, ice, copper grates and rails
  go into no shadow cascade, and Bedrock has no coloured shadow map. `shadow_water` draws nothing of
  Java's translucent layer, which holds water, ice, and glass, stained glass and their panes (the
  block models of glass and of the clear pane set `force_translucent`). Java draws the eight copper
  grates and the four rails as cutout, so `shadow.vsh` takes them out of the map by
  `block.properties` id 10003. They still write the voxel grid, and a cutout block stops no point
  light. Every other cutout block casts, as Bedrock draws it alpha tested (FINDINGS-RE 105): iron and
  copper bars and chains, leaves, cobweb, ladders, vines, crossed plants, lanterns and scaffolding,
  and a torch and both item frames, plain or glowing, cast too (FINDINGS-RE 105 and 112).
  **A slime casts its core alone** (FINDINGS-RE 105): Bedrock draws
  the gel blended, and Iris draws Java's translucent gel into the map, so `shadow.fsh` drops a
  slime's translucent texels (`entity.properties` id 20002), the gel's alpha being 180 of 255 and the
  core's 255. A magma cube casts whole, core and outer layer (FINDINGS-RE 112), as Java draws it,
  opaque in one layer. **A sulfur cube casts its core
  alone** (FINDINGS-RE 114.5): Bedrock draws the outer layer blended, and no cascade holds it, its
  opaque texels included. Java (26.2 on) draws the outer layer as the renderer's own model and the
  core as a translucent render layer, and the outer texture has a few opaque texels, so
  `LivingEntityRendererMixin` gives that model no render type while Iris draws Bedbug Vibrant's
  shadow map. A block the cube holds is drawn in the core's place and casts as Java draws it
  (decided here: 114.7 does not read it). `SunShadowsClientGameTest` reads the ground under glass, a
  grate and rails as bright as open ground, under iron bars, a torch and item frames shaded, and under a
  slime's gel as bright
  as open ground beside its shaded core. **The player's body shades the ground in first
  person.** Read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 62.6 to 62.8 and 73.2):
  Bedrock draws the player's own body into a shadow layer of its own, an orthographic box 1.09 blocks
  either side across the light round a point 0.71 blocks under the eye, 0.034 blocks a texel, read
  with cascade 0's bias and slope, the surface taking the darker of it and the cascades. Iris draws
  every entity but a spectator into its one map, the player in first person included, so the body
  casts its shadow there, cut to Bedrock's box: the box reaches 9.97 blocks from that point toward the
  light and 1.097 away from it, and `shadow.fsh` drops every fragment of the player the camera belongs
  to (`minecraft:current_player`, entity id 20001 in `entity.properties`) that lies outside it while
  Iris's `firstPersonCamera` holds. The fragment's place is worked out from `gl_FragCoord` through
  `shadowLightViewAcross`, because the map's rings bend a varying carried across a large triangle. A
  player of the usual size fits inside the box in any standing pose, so the cut shows on a player
  scaled up, or lying down under a high sun. The cut part of the body casts into no other map, as
  Bedrock draws its first-person body into the player layer alone and into no cascade. In third person
  `firstPersonCamera` does not hold, so the body casts uncut, as Bedrock's does into its cascades
  (FINDINGS-RE section 93.2). **What the player holds casts only in third person** (FINDINGS-RE
  section 122.4): Bedrock draws no held item into any shadow layer in first person, and the whole of
  it into its cascades in third person. Iris draws the items of the player in first person into its
  map too, so while Iris draws Bedbug Vibrant's shadow map in first person
  (`VibrantPack.leavesOutHeldItemsOf`, the render state's id against the camera entity's),
  `ItemInHandShadowMixin` submits nothing from `ItemInHandLayer` for the camera's own player and
  `AttachableLayer` leaves out its attachables of the two hand slots. What the player wears still
  casts. **What casts.** An opaque Bedrock caster writes its whole mesh and an alpha
  tested one drops what its colour pass drops, with no dither (FINDINGS-RE 122.1 and 122.2). Iris's
  colour pass cuts Java's cutout textures at a tenth, and `shadow.fsh` cuts every caster at a tenth
  too, so a caster keeps what the frame draws. Decided here: an opaque Java texel under a tenth casts
  nothing, which keeps the clear margins of an item Java draws translucent out of the map.
  `SunShadowsClientGameTest` reads the ground where the shadow of the player's hips falls at noon at
  0.76 of its brightness with the player a spectator, and, for a player scaled to three times the
  size under a morning sun, the ground under the shadow of the chest at 0.77 and under the shadow of
  the shins, which lie outside the box, at 0.95 or more (0.77 uncut). With a shield in each hand in a
  morning sun it finds no more than a few points of the ground darker than with a gold nugget in each
  in first person, where the arms' bob moves their own shadow, and about 190 in third person seen from in
  front. The same holds for a blaze rod, which the test pack's `paddle.json` draws in the hand as three
  half blocks in a row (`geometry.tp.paddle`): about 270 points in third person, and as many in first
  person without the attachable left out. The light is Iris's `shadowLightPosition`, which follows Java's
  `SUN_ANGLE`, so at a clock of 6000 it stands 12 degrees off the zenith; `sunPathRotation` is a
  constant of the pack and stays 0, so a lighting file's `orbital_offset_degrees` is not followed.
  **Every shadow light stands at least 10 degrees over the horizon.** Read from the Bedrock client
  1.26.65.1 (FINDINGS-RE sections 74.3 and 117.15): a lower light's shadow direction keeps its bearing
  and is raised to 10 degrees, for the cascades, the cloud layer and the first-person layer alike.
  `heldTowardLight` in `shadow.glsl` raises the way toward the light, and `shadowTurn` turns Iris's
  shadow view about the camera so that it looks along the raised way; `shadow.vsh` takes each vertex
  back out of Iris's view and into the turned one, and every read of the map, the first-person box,
  the normal offset, the bias and the clouds' shadow use the turned view and the raised way. Iris
  culls nothing in its shadow pass (`shadow.culling = false`), so the turn loses no caster. The
  surfaces', the air's and the water's own light keep the true direction: whether Bedrock lights them
  from the raised one is not read. A sun 5 degrees up therefore casts a shadow about half as long as
  its own angle gives. `SunShadowsClientGameTest` reads a wall of white concrete under a sun 5.3
  degrees up with a stone bar 10 blocks east of it: the wall where a 10 degree light puts the bar's
  shadow keeps at most 0.8 of the sunlit wall's brightness, and the wall where the sun itself would
  put it at least 0.95.
- **The volumetric air** is marched through Bedrock's depth slices: as many as
  Volumetric Fog Quality names (96 at Ultra) from 0.025 to 250 blocks of view depth spaced by
  `exp(4t)`, a step running from one slice centre to the next and the last ending at the centre of the
  last slice (`volumetric_fog_configuration.pc.*.json`, `VolumeScattering`). As Bedrock keeps its
  volume per froxel, a tile of 8 by 8 pixels by a depth slice, `composite.csh` marches each tile once
  a frame and stores in the image `cameraVolume` (`camera_volume.glsl`) the light scattered and the
  transmittance from the eye to the end of every step; `composite2.fsh` reads them for each pixel at
  its own view depth, mixing the four tiles round the pixel and the two step ends round its depth
  linearly. A translucent layer and a raindrop over the pixel read the same volume at their own
  distance. Decided here, where Bedrock filters a froxel over frames: a tile is four marches, one along
  the middle ray of each quarter of it, and keeps their mean at every step; each places its samples a
  quarter of the way apart through each step, after a four by four order of the tile, so neighbouring
  tiles interleave and the read mixes them. One march along the tile's middle ray had a shaft's edge
  lit or not by whole steps from one tile to the next, and the read drew it as a row of lumps the size
  of a tile. `WaterBeamEdgeClientGameTest` reads such an edge in the test pack's pure water,
  `tp:clear_water`, which its `minecraft:warm_ocean` client biome names, under its dark `tp:abyss`
  water fog, so the sheet of sun stands out of the ambient light. The four marches of a group's tiles run as four blocks
  of invocations, and the air's point lights of a step are taken by one of the four, by turns, at four
  times their light, so they cost what one march's did. **A froxel holds the air at its own place whatever geometry lies there**, so a pixel's
  depth never has to be stood in for by a tile's and nothing halos round an edge: a near wall's pixel
  and the sky beside it read the same tiles, each to its own depth. What a froxel cannot tell is the
  air on either side of a surface inside one step: a pixel ending part way through a step takes that
  share of the step's light, sampled where the step lies, which may be behind the surface. A sample
  inside a block that stops point light (`lightStops`) scatters no point light: the walks of
  `shadowcomp1.csh` leave out the block they start in, so a sample in a wall took the light of a
  lantern behind it onto the wall's face (`HiddenLightAirClientGameTest`). The march is
  `lib/volume_march.glsl`; where Iris offers no custom images (every Iris 1.11 and 1.12 build answers
  that it does), nothing holds the volume and each pixel marches its own ray as the tile does. Each
  step applies `exp(-extinction ds)` and adds
  `albedo (directional phase visibility + ambient) (1 - exp(-extinction ds))`, the terms
  `Volumetric.Volume.shade` closes in one integral. The march runs in linear light, as Bedrock's volume does
  before its tone mapper, on the frame decoded by the 2.2 power and with Java's ambient
  light (`StateSlot.AIR_AMBIENT`, `CameraSkyLight.airAmbient`), each step a view depth apart; Java's frame values add the same small light to a dark wall at a fraction of its
  brightness, and a sunlit beam in a cave did not show. The air takes no sun while the camera has no
  sky light (`eyeBrightness`), as in Bedrock, so a beam shows only to a camera some sky light reaches.
  While `deferred` relights the surfaces with Bedrock's light (`bedrockLight()` in `state.glsl`: Sun
  Shadows, PBR or point lights), their sun is `SURFACE_DIRECT` of Java's sky light, and the air's sun
  and ambient terms take the same share, so the air keeps Bedrock's ratio to the surfaces behind it.
  The pack with no relighting draws over Java's own surfaces and keeps the whole
  light. `PackAirClientGameTest` reads a black wall through `tp:haze` under PBR before the colour
  grade exposes the frame (`UngradedFrame`, through `UngradedFrameMixin` at the head of
  `GradePass.draw`), takes the light back out of the scene light the pack hands on (`ToneMapper.unmapGeneric`
  at the reference exposure) and asks for `Volume.shade` with both lights at that share; at the whole light
  the air added a quarter more.
  `CaveLightClientGameTest` reads the far wall of a cave through the haze under a shaft from a camera
  at sky light nought (no beam) and from the same place under a hole in the roof behind it (a beam
  about 1.35 times the wall beside it, seen from the side through `tp:haze` with Bedrock's sky ambient
  filling the air). Bedrock's picture of light falling into a lush cave, looking toward the sun, shows
  its beams at 4.3 times the dark cave beside them. The visibility is one bilinear shadow compare
  with Sun Shadows on and 1 with it off, so light shafts need both options, times the clouds' shade.
  Bedrock's volume reads its cascades with an N.L of one, so with no normal offset and its cascade's
  bias alone, which the march takes by the step's view depth. Decided here: Bedrock filters each
  froxel over `clamp(round(s width), 1, 9)` taps across, `s` the `shadow_pcf_scale` above (1 at Low,
  (4, 2, 1, 1) at Medium, (8, 4, 2, 2) at High, (9, 8, 4, 4) at Ultra with Ultra's shadows), and keeps 0.92 of the last frame;
  a froxel here takes one bilinear compare at each of its four marches' samples, and the ordered
  offsets spread the samples over the tiles around. The water's volume reads the shadow the same way, and a water
  surface reads it as a surface facing up. The directional radiance and the ambient
  light come from the state image (`DIRECTIONAL_LIGHT` and `AIR_AMBIENT`), so both passes light the air alike. A sky pixel
  takes the air to the volume's far end, and a cloud the air to the point where its ray meets the
  cloud slab. A lit cloud takes the air in its own light before it is handed on; the sky, already
  shown through `generic`, is read back into the grade's scene light to take it (`airOverShown` in
  `composite2.fsh`), and is left alone where no air lies, since a reading back stops at the top of
  `generic`. `PackAirClientGameTest` reads the sky 60 degrees up through
  `tp:haze` as `Volumetric.Volume.shade` sees it to `Volumetric.Volume.REACH`.
- **Point Lights** (Block Light Quality, `VibrantVisuals.POINT_LIGHTS`, bit 6 of `StateSlot.PARTS`, Standard by
  default; Volumetric Lights adds them to the air alone, `BLOCK_LIGHT_QUALITY`). Bedrock 1.26.65.1
  on PC draws no point lights: its platform configuration sets `block_lights` off in every preset,
  its video settings offer no such option, and a running game kept the light list empty with
  torches placed. With the option on, Bedbug lights a pixel from every point light block
  within the ray traced reflections' grid of 128 by 64 by 128 blocks, as Bedrock's
  clustered point lights do (`DoDeferredShading`, `ClusterLights.Compute`). `shadow.vsh` finds them:
  Iris hands a terrain vertex its block's light emission in `at_midBlock.w`, the first vertex of a
  block each frame marks it in `lightSeen` and lists its light in `lightList`. `shadowcomp.csh`, one
  thread a cell, then files under each cell of 8 by 8 by 8 blocks of `lightCells`
  (`lib/light_cells.glsl`) the 24 lights (`lights_per_cluster`) nearest the cell's middle whose light
  reaches into it (its radius below, by the Manhattan distance), nearest first and the packed entry deciding a tie, as Bedrock's `ClusterLights`
  keeps a cluster's nearest (FINDINGS-RE 68.4). The order the shadow pass meets lights in changes
  from frame to frame, so a cell that kept the first 24 it met kept another set each frame wherever
  more than 24 reach it: in a castle lit by torches (209 point lights in the grid, 129 cells reached
  by more than 24, up to 63) walls lit and darkened with a still camera. `LightFlickerClientGameTest`
  reads a still room of 49 torches over 40 frames: before, 96 % of its pixels moved by over 1 % (by
  up to 290 % on OpenGL and 550 % on Vulkan), and none since. `lightList` holds 4095 lights, and a
  light past that is left out in whatever order the pass met it. `shaders.properties` sets
  `shadow.culling = false` (Iris's spelling of distance culling): Iris's default culling keeps only the sections that can cast a sun
  shadow into the view, so the lights listed and the blocks marked as stopping them followed the
  camera. Measured in the owner's castle at render distance 20 on an RTX 3060 under Vulkan, 854 by
  480, every Vibrant Visuals part on: 64.5 and 68.8 frames a second with both changes, 66.6 without
  the culling setting and 68.8 before them, within the spread of the runs. `deferred`
  adds each light of the pixel's cell by `surface.glsl`'s `surface_direct`, the sun's BRDF, and
  `composite` adds each light of a step's cell to the volumetric air by the air's phase, as
  Bedrock's `Populate` does under `PointLightVolumetricsEnabled`. Under Point Lights point light
  shadows are not drawn, as Bedrock's Windows presets ship `point_light_shadows` off. Decided here, so that a light in the
  rock does not light a cave's walls through it: Java's block light decides whether a light reaches a
  surface (`pointLit`). Java's light falls a level a block along the shortest open way, so a light of
  level L a Manhattan distance d from the point half a block in front of a face gives it about L - d
  where nothing stands between them and at most L - d - 2 round a wall. A face takes a light's whole
  share while its block light, as its corners blend it, is no more than a level under L - d, and none
  of it from two levels under, linearly between. Decided here: the face's level may come from a brighter
  light, which says nothing of this one, so near the light the light must also reach the block in front
  of the face along the straight line or along one of the six paths of the Manhattan length that cross
  the axes one after another (`pointLightReachesRound` in `light_walk.glsl`), the way Java's light gives
  a block L - d. `shadowcomp1.csh` sets that light's bit in the green of the block's texel of `lightReach`
  for every block Java's light of it could reach (Manhattan distance under L), and the gate takes the
  green's share round the point a sixteenth of a block in front of the face, blended as below. On the
  block light alone, a buried green `tp:lamp` ore lit the walls of the capture's cave (09 B, 09d, 09e,
  09p) through the rock in a green zigzag, along the bands where the glow berries gave a wall the level
  the lamp would have given it. The straight walk alone would shade a light round a corner under Point
  Lights, which draws no point light shadows by design (`PointShadowsClientGameTest` reads a wall point
  whose straight line to a torch crosses a block as lit as its mirror image). A monotone path that is no
  L, a staircase round several blocks, is missed, and that face loses the light. `pointLightReachesAlong`
  steps by unit vectors in bounded loops: written with `block[axis] += toward` in an open `while`, it
  answered false for an open path on an NVIDIA driver. `PointLightsClientGameTest`
  reads the floor beside a block of concrete that glowstone lights, with the lit lamp shut in the block and
  then with a shaft from it to the block's top, and finds it as lit as with concrete in the lamp's place,
  with Point Lights off and on. Java's light reaches nothing past d = L, where a point light reaches its
  radius of about 3.5 L, so over the outer half of Java's reach, by a
  smoothstep from L - d = L / 2 to L - d = 0, the walk of `shadowcomp1.csh` takes over from the block
  light: past Java's reach a face takes the share of the walks that found nothing stopping the light,
  the light's bits in the red of `lightReach` (below) of the eight block middles round the point a sixteenth of a
  block in front of the face, weighed trilinearly as a texture's texels are, leaving out every block
  that stops light so the blend never reaches past a wall (`WalkedAround`, `pointGate`, which the
  water's point glint takes too). A block in another light cell is read through that cell's own slot
  for the light. Taken from the middle of the one block in front of the face, the answer stepped a
  block at a time, and the torch room of pair 11 under Point Lights showed hard stepped shadow edges on
  its walls and ceiling; with the blend they fade over a block. The light from
  behind a subsurface texel keeps its block light gate and fades out over the outer half of Java's
  reach, as that walk says nothing of the way behind the face. d is measured from the light's middle
  to that point, so neither weight steps at a block's edge. A hard cut at block light under half a level
  draws the floor of the Bedrock pairs' scene 20p black in a diamond step along the edge of
  Java's reach (10/20/17 against 37/51/46 within a block, where Bedrock's floor is smooth). The air's
  point lights take no block light gate. Read from the Bedrock client 1.26.65.1 (FINDINGS-RE 88):
  Bedrock's `PopulateVolume` shadows each point light in the air by one unbiased, unfiltered compare
  in the light's cube shadow atlas at the froxel's centre, a hard yes or no, and nothing else (no
  block light, no sky light) keeps a light out of air it cannot reach. Here `shadowcomp1.csh` walks
  the grid of `lightStops` (`pointLightReaches`, `lib/light_walk.glsl`) once a frame from each light
  of a cell to the middle of each block of that cell the light reaches, leaving the block itself out,
  and sets that light's bit in the red of the block's texel of `lightReach`; a step of the march takes
  only the lights its block's bits name, under Volumetric Lights, Point Lights and Point Lights+
  alike, and a surface past Java's reach the bit of the block in front of it. The shadow pass fills
  `lightStops` and `shadowcomp1.csh` walks whenever the air takes point lights (Point Lights and
  Volumetric Fog both on), Point Lights or Point Lights+ light surfaces, or a pack's lighting file names a
  block (`gridWalked`, `StateSlot.TINTED_LIGHTS`); a light that only tints its static light is walked as
  far as its emission, round corners alone. A pack binds eight images at most, so the two walks share `lightReach` as its red
  and green. A light behind a wall from the camera
  therefore scatters nothing in the air on the camera's side; with no test at all that air lay inside
  the light's sphere and drew a round glow on the wall in front of it. Decided here, as Java has no
  shadow atlas: the voxel walk stands for the atlas, so a slab, a stair or a fence stops light as a
  whole block and the cutout stage (leaves, glass, flowers) stops none; the answer is the block's
  middle's and holds for the whole block, where Bedrock's is as coarse as its froxel grid. Only
  blocks the shadow pass draws stop light, which under `shadow.culling = false` (Iris's spelling of distance culling) is every section
  within the shadow distance, the whole grid. Measured on an RTX 3060 at 854 by 480 (a GL timer round `GameRenderer.renderLevel`, two
  rounds of 200 ticks) in a closed room of 25 torches beside 25 pillars in `tp:haze` at Ultra fog:
  Standard 2.6 ms of GPU time a frame, Volumetric Lights 11.7 ms and Point Lights 12.3 ms, against
  17.3 and 18.1 ms with a block light gate read from `WaterLight`'s image per step, and 116 ms with
  the walk taken per light at every step of every pixel. The radius of about 3.5 L fills every cell
  within 50 blocks of a room's torches with its 24 nearest, and the walk runs whenever point lights
  light surfaces; the cell of 8 blocks and Bedrock's 24 lights a cell stay. Measured the same way on
  the same card, 26.2 under gamescope's headless backend, in that room: Standard 6.4 ms, Volumetric
  Lights 24.1, Point Lights 26.7 and Point Lights+ 27.4, against 19.9, 22.9 and 23.0 with a radius of
  L. `HiddenLightAirClientGameTest`
  reads a stone wall in haze with a lantern two blocks behind it under Volumetric Lights, Point Lights
  and Point Lights+, and finds the same scene light with the lantern there as with it gone (2.6 times
  as much ungated), then a lantern in open view 56 blocks down a closed tunnel, whose air takes 2.0
  times the scene light under Volumetric Lights that it takes under Standard. In the cave of the
  Bedrock pairs' scene 09, the walls the rock's lights lit stay as dark as Bedrock draws them.
  **Every program reads the pack's integer images with `imageLoad`, never through a sampler.** Iris
  caches which sampler object each texture unit holds and skips binding none where its cache already
  says none, while Minecraft binds its own sampler objects with `glBindSampler` past that cache. On
  26.1.2 Minecraft leaves a `NEAREST_MIPMAP_LINEAR` sampler on units 0 to 3, which Iris hands the
  samplers of `shadowcomp1`. An integer texture under that filter is incomplete, so Mesa's llvmpipe
  read it as a 1 by 1 by 1 texture of nothing: whichever of `lightStopSampler` and `lightCellSampler`
  sat on such a unit read nothing, and the air took either no point light or one through every wall,
  depending on the shader's text. NVIDIA's driver reads the texture whatever the filter.
  Decided where Mojang publishes nothing:
  - A light of emission L has an intensity `I = 4 pi L^2`, which the shader uses as lux at one block
    (`colour x I / d^2`), so a torch gives 2463 lux a block off, and a radius `r = sqrt(I)`, about
    3.545 L, where the inverse square falls to one lux: a torch reaches 49.6 blocks and a light of 15
    53.2 (read from the Bedrock client 1.26.65.1, FINDINGS-RE 117.6.2 and 117.6.3). L is the block's
    light emission, which Iris hands the shadow pass. The falloff is read from the Bedrock client
    (1.26.65.1, static analysis): nothing at `d^2 >= r^2`, else
    `1 / max(d^2, 0.1) * clamp(1 - (d^2 / (r^2 + 0.0001))^2, 0, 1)^2`, `d` the Manhattan distance
    from the light's middle, since `ManhattanDistAttenuationEnabled` is 1 and its optional attenuation
    window is off (FINDINGS-RE 14.3, 116.4.7 and 117.6.6: code defaults no file key sets). The way toward the
    light stays the straight line. `PointLightsClientGameTest` reads what a torch adds to the floor 2.5
    blocks along X and as far off on the diagonal: 1.01 times as much by a straight line, and over
    1.5 times by the Manhattan distance. The torch adds 9.6 lux of scene light to that white concrete
    floor along X, where `90.190359 L` lumens over the sphere, the GDC 2026 talk's calibration this
    replaces and one nothing in the client multiplies by, added 0.39. Its lux count against the 100 lux of Bedrock's vanilla noon sun,
    which `SURFACE_DIRECT` of Java's full sky light stands for (`surface_point_light`,
    `SurfaceLight.pointLight`).
  - **A light by its block's state is one light of that state's emission.** FINDINGS-RE 117.6.1 and
    117.6.2 build one light per block from the block's emission byte, so four candles in a block that a
    pack names a point light are one light of L 12 (1810 lux a block off, 18 times the noon sun) where
    one candle is L 3, and a sea pickle cluster the same way. Such a light washes out what stands beside
    it, in Bedrock's model as here: 0.7 blocks (Manhattan) from four candles a deepslate face takes about
    25 lux of scene light, the frame's histogram average passes the top clamp of 2, so the exposure stays
    at 0.09 and `generic` shows the face at (206, 202, 171). One, two and three candles give it 1.6, 6.4
    and 14.3 lux, the L squared rule. Two such blocks side by side light a face between them twice over,
    past what `generic` shows. A point light lights the faces of its own block by falloff only, in
    Bedrock as here (FINDINGS-RE 119.3).
  - Which blocks are point lights, which tint their static block light, and their colours, is
    `client/render/PointLightBlocks`, which `VibrantPackFiles` writes into the pack's `block.properties`
    (`LIGHT_BLOCK` 11000 plus 100 times the flags `LIGHT_ADDON`, `LIGHT_POINT` and `LIGHT_TINTED` plus
    the colour's index, `lightFlags`, `lightColourIndex` and `isAddonBlock` in `common.glsl`; an add-on
    block no lighting file decides stays `ADDON_BLOCK`) and into the custom texture
    `pointLightColours`, up to 63 colours, each the bytes over 255 undecoded. The shadow pass lists a
    block that is a point light this frame or tints its static light, marking each in the entry
    (`isPointLight`, `isTintedLight`); a point light is filed out to its radius and a tinting block out
    to its emission, and only point lights light, scatter or are walked. Read from the Bedrock
    client 1.26.65.1 (FINDINGS-RE 117.6.4): Bedrock's list is a resource pack's
    `local_lighting/local_lighting.json`, whose `minecraft:local_light_settings` names blocks by
    identifier, each with a `light_type` and an optional `light_color` (`#rrggbb` or three bytes);
    only `point_light` makes a light, white where no colour is stated. `bedrock/LocalLighting` reads
    it from every active pack, a later pack's entry for a block replacing an earlier one's. Under
    Vibrant Visuals Bedrock makes no point light unless a pack's file names the block, and no list in
    the client names a candle, a candle cake or a sea pickle (FINDINGS-RE 119.2). Bedbug's default
    list is its own choice: where no pack names a block, the point lights are the torches, lanterns,
    end rod, soul and copper lights of Mojang's lighting customisation page, each in the colour that
    page gives it. The page's candles and sea pickles are not on it, so they and candle cakes keep
    Java's static block light, and a pack's `point_light` entry makes one a point light. A pack's
    `point_light` or `static_light` entry replaces the default for the block it names.
    Mojang's 1.26.0 notes call the file's colours sRGB; whether Bedrock decodes them was not read, so
    they are used as written, as a lighting file's are. The page calls every other block that
    sheds light a static light, which Java's block light already carries, so glowstone, a brown
    mushroom or a copper bulb sheds no point light. A brown mushroom of block light 1 drawn as one
    lit the floor under its cap to 0.78 lux against the 0.02 the ambient floor gives it. The test
    pack's file makes the soul lantern a red point light, the end rod a static light and its lit
    `tp:lamp` a green point light, which `PointLightsClientGameTest` reads back off the floor beside
    each.
  - **A block a pack's `local_lighting.json` names colours its static block light**, under every Block
    Light Quality, Standard included, whatever its `light_type`, and also with no `light_type` (read
    from the Bedrock client 1.26.65.1, FINDINGS-RE 118.4 and 125). Each exact colour is a light of its
    own: the blocks named with it give it the brightest of their levels, and its light is the colour,
    the bytes over 255, times the level term `b^2` (the warm curve's red). The emitters no file names are
    one more light, which takes the warm curve of their own level. The static block light is the sum of
    them all, so two blocks of one colour give the brighter of the two, and two colours add, also in a
    channel both hold. A named block never feeds the warm curve. Sky light changes none of it, and an
    entity takes the same light (FINDINGS-RE 125.5 and 125.7). `staticBlockLight` in `point_lights.glsl`
    gives the deferred pass's ambient term, entities included, and the translucent forward pass's
    (`bedrockAmbient(lightCoord, block)`) and the translucent environment term; the indirect specular
    of the composite pass keeps the warm curve. Decided here, since Java's light keeps a level and no
    source: a named block's level at a surface is its emission less the Manhattan distance to the point
    half a block in front of the face, no more than the face's own level, faded out over the second
    level by which it passes the face's level, and it counts only by the share of the blocks round the
    point a sixteenth of a block in front of the face that its light reaches along the straight line or
    round a corner along a path of the Manhattan length, as `pointGate` reads them near a point light
    (see Point Lights). While any active pack names a colour (`StateSlot.TINTED_LIGHTS`,
    `lightsTinted()`), the shadow pass marks `lightStops` and `shadowcomp1` walks each such block out to
    its emission at every Block Light Quality (`gridWalked()`). The face's level alone cannot tell a wall:
    a face another light lights brighter would take the colour of a named block buried in the rock behind
    it. A monotone path that is no L, a staircase round several blocks, stops the colour, and the face takes
    the warm curve there. The unnamed emitters take the face's level less the share the named blocks that
    reach it explain: a named level no more than a level under the face's explains it whole, and one two levels under it explains none. So an unnamed light weaker
    than a named one beside it adds nothing, where Bedrock adds both. `PointLightsClientGameTest` reads
    the floor beside the red soul lantern and the green lamp under Standard, whose other channels stay
    under 0.3 of the coloured one, where the warm curve gives green about 0.9 of red. It then reads the
    floor between a red soul lantern and a verdant froglight the test pack names blue with no
    `light_type`, which keeps 0.85 or more of the red of the lantern alone and of the blue of the
    froglight alone, and the floor beside two red lanterns, which takes the red of the nearer one. Last
    it lights the floor with glowstone beside the lit green lamp outside the room's wall, and the floor's
    green over red stays within 1.1 of its own with no lamp there.
  - The block light keeps only Bedrock's ambient weight of 5.625 lux (see the ambient light above),
    and the light Java's map holds where neither light reaches is taken out of it, over the ambient
    floor, so a room is dark between its lights as Bedrock draws it before its exposure lifts the
    frame. An invisible light block
    draws nothing in the shadow pass and lights nothing.
  - A surface takes its lights from the cell a sixteenth of a block off it along its normal. A face
    on a cell's boundary, as a cave ceiling is at one height in eight, otherwise takes either cell from
    one pixel to the next as its depth rounds, and where the two cells hold different lists (a cell
    past the grid holds none, a full cell keeps the first 24 it met) the face is streaked along the
    rows of the screen.
  In a closed room of white concrete with a torch, with Sun Shadows on, the floor 1.5 blocks across
  from the torch's middle takes 36.6 lux of scene light under Point Lights against 2.1 under
  Standard, 2.5 blocks off 11.3 against 1.7 and 4.5 blocks off 3.0 against 1.05 (3.5, 2.1 and 1.13
  with the lumens rule). `PointLightsClientGameTest` reads such a room: the floor a block from the
  torch takes at least three times the scene light of the floor four blocks off against what Standard
  gives, the haze round the torch scattering its light, the floor beside a brown mushroom and beside
  glowstone taking the same scene light with Point Lights on as off, and
  a ceiling on the grid's top beside a hanging lantern, whose rows agree within 1.4 (about 1.9 when rows
  missed the cell's lights).
  The copper bulbs stay on the light map path: Mojang's lighting customisation page lists them among
  no point lights, and the Minecraft Wiki's Vibrant Visuals history gives them only a static light
  colour (`#f3dfc5` before Preview 26.0.23), Bedrock's coloured block light, which Bedbug does not
  draw. Their point light colours in community packs are those packs' own.
- **Point Lights+** (Block Light Quality's fourth value, `BLOCK_LIGHT_QUALITY` at 3, off unless chosen) shades a
  surface from a point light behind an opaque block. Bedrock draws point light shadows only at its
  Point Lights+ and ++ settings, which its PC presets never choose: a shadow atlas per light with a
  face per axis, one point compare of the surface's light depth against the nearest occluder and a
  slope scaled bias (FINDINGS-RE 76.3). Decided here, as Iris gives a pack one shadow map: the shadow
  pass also marks every block it draws in the solid terrain stage in `lightStops`, an `r8ui` image
  of the voxel grid, and `pointLightReaches` (`lib/light_walk.glsl`) walks that grid a block face
  at a time from a twentieth of a block in front of the face (its own normal, not the mapped one)
  toward the light's middle, at most 56 faces (a light's reach of up to 53.2 blocks), leaving out the block it starts in and the light's own
  block. A marked block takes the light away; Java's block light gate still applies on top. So a
  shadow is hard and as blocky as the grid: a slab, a stair or a fence stops light as a whole block,
  and leaves, glass, flowers and torches (the cutout stage) stop none. The air takes the same walk
  under every Block Light Quality that scatters point lights (see Point Lights).
  `PointShadowsClientGameTest` reads two points of a wall mirrored about a torch, the line to one
  crossing a block of concrete: about 1.02 of each other under Point Lights and 0.81 under
  Point Lights+ (the point light is about a third of the wall's light there). The walk lets a surface
  inside the light's own block through at once, since a walk starting there steps away from the light
  and meets whatever lies past it, which draws a dark square under every lantern on a floor. The same
  test reads the floor in the torch's block keeping its share of the lit wall under both settings.
  Measured on an RTX 3060 at 1920 by 1080 (a GL timer round `GameRenderer.render`, two rounds) in a
  closed room of 25 torches beside 25 pillars: Standard 5.9 to 8.8 ms of GPU time a frame, Point
  Lights 14.0 to 14.3 ms and Point Lights+ 13.4 to 14.5 ms, so the walk costs less than the noise of
  the measure.
- **PBR** reads Iris's `normals` and `specular` samplers, which Iris fills from Bedbug's `_n` and `_s`
  sidecars for the block atlas and for an entity texture. `_s` is decoded back into Bedrock's terms
  (`roughness = (1 - smoothness)^2`, a reflectance of 230 or more a metal, 10 or less none, any
  other `reflectance / 229`, an emission of 255 none), so a metalness comes back quantised to 229
  steps and only a metalness of 255 as a whole metal. Mojang's copper writes 0.52 in a quarter of
  its texels, which Bedrock lights half as a metal; read as a whole metal they took no diffuse light
  and showed as dark specks. A
  texture with no sidecar gets Iris's defaults, which decode to a flat rough dielectric, the same
  surface Sun Shadows lights. A labPBR resource pack's heightmap, kept as heights, reads the next
  sprite's height at a sprite's border; an add-on's reaches the pack as edge slopes worked out within
  its own image. PBR on alone lights by the maps with no shadow.
- **A face seen from behind is lit by its own normal**, as Bedrock's `ActorPrepass` writes it (only
  banners and items in hand flip a normal by `gl_FrontFacing`). A box of no height, such as a bee's or
  a pack moth's wing, draws its two faces in one plane, and the one drawn last is seen from behind
  from one side. The split sum is read there at a facing of nought, with the shadowing's view term
  divided out. Nought over nought is not a number, which draws the pixel black.
- **An alpha tested particle faces the camera** (`gbuffers_particles`). Java hands a particle no
  normal and Iris then gives it world +Z, which lights it from behind whenever the camera looks south.
  Bedrock's `ParticlePrepass` writes an alpha tested particle into the G-buffer with the normal its quad
  carries, which faces the camera, and its texture set's MERS (FINDINGS-RE sections 70.2 to 70.4, read
  from the Bedrock client 1.26.65.1), so the deferred pass lights it and adds its glow.
  `LitFromBehindClientGameTest` reads a particle from the north and the south and a bee's wings
  from below.
- **A blended particle takes no sun or moon** (`gbuffers_particles_translucent`). Bedrock's forward
  particle pass hands the lighting a normal of nothing, so every direct term comes out nothing and a
  blended particle takes Bedrock's ambient light and its texture set's glow alone (FINDINGS-RE sections
  70.5 to 70.7). Iris draws it after the deferred pass. Its fog and the air over it are the composite
  pass's, at its own distance, as for any translucent geometry (see "A translucent block and a blended particle are fogged at their own depth"); the ambient specular, which Bedrock
  measured below its noise, is not added. No client game test reads a blended particle, because none of
  Java's stays still long enough to read.
- **A pack's block texture no texture set describes is lit facing up on every face.** Bedrock gives a
  texel with no texture set the world's up as its normal, a roughness of one and no metalness, emission
  or subsurface (FINDINGS-RE sections 53.4, 54.2 and 55.5). The conversion gives every texture
  `terrain_texture.json` names and no set describes an `_n` whose red and green are nothing
  and whose blue is whole (`TextureSet.undescribed`), which no normal map or heightmap holds, and `gbuffer_fragment.glsl` turns such a texel's
  normal to the world's up. Iris's default `_s` already reads as the rest of that surface. Only a pack's
  own blocks are marked: every vanilla block texture Bedrock's pack stack names has a texture set
  (FINDINGS-RE 95.3), so the game's blocks keep the face's own normal. `BlockPbrClientGameTest`
  reads `tp:bare` in the morning sun.
- **The enchantment glint is lit as the surface under it.** Bedrock adds the square of the glint to the
  albedo before the albedo is decoded (FINDINGS-RE section 65.7). Iris draws Java's glint after the
  deferred pass, and Java's glint blend adds the square of what is written, so `gbuffers_armor_glint`
  writes the glint to `colortex8` and the composite pass lights it: a lit pixel takes
  `decode(albedo + glint) - decode(albedo)` in the light its albedo took (the lit colour over the decoded
  albedo, per channel), and any other pixel the glint as Java adds it. Decided here: the glint's
  `TileLightColor`, which the findings name without saying what fills it, is taken as one, since the
  deferred pass already lights the glint. From 26.3 Java draws the glint inside the surface's own pass
  (a `GLINT` variant of the entity and item pipelines), which Iris hands to the pack's program as
  `mc_hasGlint()` and `mc_sampleGlint()` under `IRIS_INLINE_GLINT`, and `gbuffer_fragment.glsl` adds its
  square to the albedo and the colour there; `gbuffers_armor_glint` then never runs. Java 26.4 draws the
  undyed overlay layer of leather armour with no glint. `GlintClientGameTest` reads a glinting helmet's
  dyed layer at noon and at midnight with the glint held still (`glintSpeed` 0).
- **The cracks of a block being mined multiply the lit scene once.** Read from the Bedrock client
  1.26.65.1 (FINDINGS-RE 84.1): Bedrock draws the crack into its HDR scene colour after the deferred
  lighting and the air laid in front of it, and before the indirect specular, the water, the
  reflections, the translucent geometry and the clouds, as `scene x texel` (no factor of two), unlit,
  with no vertex colour, and a texel under half alpha dropped. The scene then goes through the bloom,
  the local exposure and the grade like any pixel. Java's `destroy_stage_*` hold the same two greys,
  61 and 155 out of 255, as Bedrock's. Iris draws Java's crumbling pass after the deferred pass, so
  `gbuffers_damagedblock` writes the texel whole to `colortex9` (blending off, cleared to white), its
  distance in alpha, and the composite pass multiplies the pixel's linear light by it before the
  indirect specular and the glint, and the air's in-scatter over the pixel by it as well. Bedrock's
  crack writes depth before its translucent chunks are drawn, so a translucent face is not drawn where a
  crack texel lies on it or in front of it: the composite pass leaves the translucent layer out of a
  pixel whose crack stands short of the surface behind the layer, and mining ice or glass shows the scene behind it
  cracked. `CrackClientGameTest` reads blue
  terracotta in a closed room lit by a light block (no sky, so no reflection laid over the crack),
  plain and at the last destroy stage, and asks that every pixel the cracks change keeps, in each
  channel, one of the greys of `destroy_stage_9`'s texels at half alpha or more, and that both show;
  then the same of the terracotta behind a cracked `tp:glaze`, against the terracotta with no glaze. The
  glaze states no collision box, since Java's ambient occlusion darkens a face behind a block whose
  collision shape is whole.
- **Java's sky light takes the hue of the sun or the moon** (`LightingDefinition.Moment`, `StateSlot.DIRECTIONAL_HUE` and
  `directionalHue` in `state.glsl`). Java has no moon of its own: its night sky light is its day
  light at #7a7aff, as much red as green, which decoded to linear light lights every surface violet
  and a pink cherry leaf purple. Bedrock lights the night by its moon, #a3b6ff in Mojang's
  `minecraft:default_lighting` (`MoonColor` and the directional light uniform hold the file's bytes
  over 255 undecoded, `FINDINGS-RE.md` section 14.1). Once the sun is below the horizon the
  directional light takes the lighting's moon colour as it stands, or Mojang's where no file states
  one. **Its strength is the moon's lux**: Bedrock's moon gives 0.4 lux against its 100 lux noon sun,
  where Java's night sky light is about seven of those lux, and the Bedrock pairs of a forest at
  midnight (scene 05) showed Java's land far brighter. The light is the sun from the moment it rises
  to the moment it sets and the moon the rest of the time, each at its lux over 100 of Java's whole
  noon light (Java's day light standing for Bedrock's 100 lux sun, Mojang's 0.4 where the file states
  no moon illuminance), faded over its last 5 degrees above the horizon by
  `clamp(y / cos 85, 0, 1)`, `y` the height of its direction: the light goes to nothing at sunset and
  comes back with the rising moon (read from the Bedrock client 1.26.65.1, FINDINGS-RE 61.4 and 80.4:
  the sun keeps 0.912920 of its lux at 12500 and the moon 0.695010 at 13000). A file stating no sun
  illuminance fades Java's own day light the same way. Weather takes a
  stated light to `min(1, max(directional_light_strength, 1 - 2 k))` of its lux
  (`AtmosphericWeather.directionalShare`, Mojang's strength being nothing) and its hue toward `rain_sky_color`'s grey, 103 over
  255, by the weather weight k (`WeatherWeights`, read from the Bedrock client 1.26.65.1)
  (`LightingDefinition.Moment.brightness`, `DIRECTIONAL_BRIGHTNESS`, which `directionalHue` scales Java's light map light to). The sky ambient,
  whose strength is the directional light's lux, falls with it, as Bedrock's does. The air, the
  water, the clouds and the Iris pack's direct light all take it. `MidnightClientGameTest` reads white concrete under the midnight moon
  at a hue of about 219, where Java's light gave 235, and the midnight sky near its zenith colour's.
  While the sun is up the light takes the lighting's sun colour the
  same way, which Bedrock's pairs show: the desert's sand at 11700 is warm yellow under Mojang's
  (255, 158, 82) sun, and was neutral under Java's near white day light. A file stating no sun colour
  leaves Java's day light as it is. **The light is the colour times the lux, not the lux at the
  colour's hue**: Bedrock uploads `SunColor` and `MoonColor` as the bytes over 255 times the lux (read
  from the Bedrock client 1.26.65.1, FINDINGS-RE 38.3), so a light's luminance is its lux times its
  colour's luminance. Pair 19's sun at 11000, (0.943, 0.697, 0.485) at 36.45 lux, lights with 26.8 lux
  of luminance; held to a luminance of 36.45, its haze was 1.36 times Bedrock's (FINDINGS-RE 47.4,
  question 7). A file stating no sun colour takes Java's day light at a luminance of one.
- **Clouds are lit as Bedrock's `CloudsForwardPBR` lights them** (`gbuffers_clouds` over
  `cloud_light.glsl`, `bedrock.pbr.CloudLight` in Java), while Sun Shadows or PBR is on, read from the
  Bedrock client 1.26.65.1 (`FINDINGS-RE.md` sections 20 and 20.8): the sky's ambient light times the
  face's colour, the directional light scattered through the slab by Henyey-Greenstein at g 0.5,
  dimmed by 0.0625 a block toward the light and faded over 16 blocks of half the view's thickness, not
  times the face's colour, and a Lambert term wrapped by 0.307 on both faces, its back half faded over
  the view's thickness, all in lux. A face's colour is Bedrock's `CloudColor` times the shade its mesh
  gives the face, 1 up, 0.749 down, 1 north and south and 0.922 east and west, in place of Java's
  vertex colour and its own shade; the face's way comes from the screen. `CloudColor` is
  `(0.1 + 0.9 f, 0.1 + 0.9 f, 0.15 + 0.85 f)`, `f = clamp(2 cos(2 pi key) + 0.5, 0, 1)` at the sun's
  turn, mixed toward 191/255 by 0.95 of the rain level and toward 30/255 by 0.95 of the thunder level
  (`CloudLight.colour`, `StateSlot.CLOUD_COLOUR`). Bedrock draws its clouds with blending off, so a lit cloud
  is drawn at an alpha of one and hides the sky behind it. Its light is not held to one: a cloud marks
  colortex1 (alpha 0.25, blending off for that target, its fog share in red), and the composite pass
  tells a cloud by that mark alone, since Java's cloud pipeline writes depth. It hands a cloud to the
  grade at its own lux like any lit pixel, with the air over it to its own view depth, passes Java's
  render fog by and fogs it toward the sky the frame draws there from 0.9 of a reach over the next
  whole of it (`CloudLight.fogReach`, `CLOUD_FOG_REACH`): `R mix(3, 1, k)`, R the render distance and k the
  weather weight: the clouds' own `cloud_render_distance_scale` of 3 mixed toward
  `atmospheric_weather.json`'s 1, read from the Bedrock client 1.26.65.1 (960 blocks clear at a render
  distance of 320; a slope of 1.96 read live fits an upload a second older). A cloud nearer than 0.9 of that in weather is not fogged, in Bedrock either; what hides the
  near clouds of Bedrock's snowy pictures is not settled. Bedrock's image based term is about a
  fiftieth of an underside and left out. Decided here: the slab is 192.33 to 196.33, Java's and
  Bedrock's cloud height, and both thicknesses are measured through the slab alone, capped at 16,
  since Java hands a shader no cells of its clouds to walk. `CloudLightTest` holds the colours, the
  shades, the reach and a noon underside 35 degrees up at Bedrock's measured (27.3, 28.5, 33.8) lux;
  `CloudClientGameTest` reads an underside 75 degrees up at noon, away from the sun, at the green and
  blue over red `CloudLight` gives, and a cloud 35 degrees up past the test's render distance of 80
  blocks: told by its depth, such a cloud took Java's render fog and was drawn as the sky, so pair 05
  at midnight showed one cloud where Bedrock fills the sky with them. The pair rig draws clouds (`clouds fancy` in the scene file), since
  Fabric's client game tests start with them off; the capture's scenes leave them off.
- **A cloud is drawn after the translucent terrain, in the same pass**, on 26.2 (the clouds frame
  pass follows the main pass) and 26.3 (`LevelRenderer.executeClassicTransparency`: translucent
  terrain, then the clouds, the weather and the world border, all after Iris's `deferred`). So a cloud
  seen from above covers water that already wrote its surface to `colortex5`, and `gbuffers_clouds`
  clears `colortex5` (`blend.gbuffers_clouds.colortex5 = off`); left there, the composite pass drew
  that water over the cloud, a flat blue in the shape of every lake under it. `CloudCoverClientGameTest`
  stands nine blocks over the cloud tops and walks until a cloud covers two red concrete strips beside
  a channel of water, and reads the pixel over the water as the cloud's.
- **Translucent blocks that are not water are lit as Bedrock's forward pass lights them**
  (`ForwardPBRTransparent`, read from the Bedrock client 1.26.65.1, FINDINGS-RE sections 54 and 76),
  in `gbuffers_water`, while the deferred pass lights with Bedrock's light: the sun or the moon,
  shadowed under Sun Shadows, `surface_ambient` with its albedo carrying Java's shade of the face, the
  glow, and the ambient specular, the sky probe by `skyReflectionWeight` or the light a metal throws
  back (`surface_environment`) times the split sum, with no screen space reflections, as Bedrock's
  forward pass has none. Under PBR the texture set gives the normal, the metalness, the roughness and
  the glow, read as `gbuffer_fragment.glsl` reads them; otherwise the block is a rough dielectric. The
  ambient specular is added while Sun Shadows or PBR is on, as `composite` adds it to an opaque
  surface. A texel with a subsurface share takes the sun's wrap and its light from behind as the
  deferred pass gives it (`sunThrough` for `T`), with the metalness kept beside the share, as the
  forward pass keeps both (FINDINGS-RE 91.3). Translucent blocks draw nothing in the shadow pass
  (`shadow_water`), so one is never its own occluder for `T` and `T` falls only behind an opaque or
  alpha tested block, as in Bedrock (99.1). Under PBR a pack block texture no texture set describes faces the world's
  up, as on an opaque block (91.5, `TextureSet.undescribed`, which marks every texture
  `terrain_texture.json` names); the game's own blocks keep their face's normal, since every vanilla
  block texture has a set (95.3). The blend weights all of it by the texel's alpha, as Bedrock's does. Iris draws these
  blocks after `deferred`, over a frame already lit with Bedrock's light, so ice, glass and water
  with Water off once took Java's light map: at night ice stood several times brighter than the
  ground beside it and the exposure lifted it into a saturated blue glow. Under Point Lights and Point
  Lights+ each takes every point light of its light cell through `pointLit`, as the deferred pass
  gives an opaque texel: the same light cells, block light gate, subsurface terms and, under Point
  Lights+, voxel walk. Bedrock's forward translucent pass has a point light variant with the deferred
  pass's terms and no caustics (FINDINGS-RE 76.3 and 91.1), which PC never binds. A water surface
  drawn by the Water part takes a specular glint from each point light of its light cell and no
  diffuse term, as Bedrock's `DeferredWater` does (FINDINGS-RE 110, read from the Bedrock client
  1.26.65.1): the sun glint's `waterSunSpecular` (GGX at the texel's roughness, at least 0.05, from
  water's 0.02) by the water normal, times the light's radiance at the point light falloff, added beside
  the sun glint before the fog and the volume (`pointGlint` in `composite2.fsh`). Bedrock gates it by the
  point light shadow alone. Decided here, as for every surface: Java's block light at the surface gates
  it as `pointLit` gates an opaque face, and under Point Lights+ the voxel walk from a twentieth of a
  block above the surface does too, so a light in the rock gives no glint. Bedrock multiplies the sum by
  `1 - TransitioningAmbientScalar.x`, which crossfades its voxel block light against the clustered point
  lights (88.6) and is set on the CPU, unread; Bedbug draws no voxel block light, so the factor is one,
  as on every point light surface here. The water's volume takes no point light here, where Bedrock's
  takes it only through PopulateVolume. `WaterPointGlintClientGameTest` floats over a pool in a black
  room with a torch on a post in it and reads a patch of the surface round the torch's mirror point: the
  largest rise from Standard to Point Lights stands about 2.6 times over the patch's median rise, and
  1.3 times with the glint left out. `TranslucentPointLightsClientGameTest`
  stands ice two blocks from a torch in a black room: its face toward the torch rises against its
  face along the light from Standard to Point Lights by 1.64, and by 1.02 with the point lights left
  out. `CloudCoverClientGameTest` reads ice over white concrete at midnight no brighter than the bare
  concrete beside it, and `ReflectionsClientGameTest` reads `tp:pane`, the mirror's metal at half
  alpha in a blended material, over black concrete at noon: 60 steps bluer than red, where the rough
  dielectric with no ambient specular gave 15. A material instance's `alpha_masked_tint` (95.4)
  needs `render_method` `opaque`, so no translucent block carries the mask (see "Block tints").
- **A translucent block and a blended particle are fogged at their own depth** (FINDINGS-RE 91.4).
  Bedrock fogs such a fragment and lays the air over it before the blend, over a frame its deferred
  pass already fogged at its own depth, so what lies behind glass is fogged once. With the eye out of
  water `gbuffers_water` (every translucent block but a water surface it draws) and
  `gbuffers_particles_translucent` write apart from the frame, as the weather does: premultiplied
  linear light into `colortex12` and the distance weighted the same way into `colortex13`, with or
  without Bedrock's light. `composite` fogs and lights the frame at `depthtex1` wherever that layer
  covers anything but a water surface, then lays the layer over it (`layOver`), fogged toward the sky
  and seen through the air at its own distance; the weather comes after it. A layer further off than a
  water surface is laid under the water first, as the frame behind the water. A cloud clears the
  layer behind it. Whatever `gbuffer_fragment.glsl` draws after the translucent terrain (a translucent
  held item, which falls back to `gbuffers_textured_lit`, the block outline, the world border, an alpha
  tested particle; by `renderStage`) covers the layer by its alpha, through a blend of
  `ZERO ONE_MINUS_SRC_ALPHA` on `colortex12` and `colortex13` for `gbuffers_textured_lit`,
  `gbuffers_textured`, `gbuffers_basic` and `gbuffers_particles`. Iris reads a buffer blend by the name
  of the program file that drew, so a fallback takes it. At any earlier stage they write nothing there. Decided here: the layer is blended in linear light, as Bedrock blends in its HDR
  target, also for Java's colours without Bedrock's light; under water the layer is not used and the
  two programs blend into the frame as before, which `composite` fogs at the nearest surface; a screen
  space reflection reads the frame without the layer, so glass is not reflected.
  `RainFogClientGameTest` reads two black walls 20 and 44 blocks off in a rain fog through a wall of
  `tp:glaze` three blocks ahead: the far wall still shows its fog through the glaze.

**Water** (with Water on and a pack stating the water around the camera, from `WaterMedia.around`)
is read off `WaterPrepass`, `DeferredWater` and the
caustics passes; `scratchpad/vibrant-iris/spec-water.md` of the main checkout holds the reading with
line references. `block.properties` gives water the id 10001, `gbuffers_water` writes nothing to
`colortex0` for it (an alpha of nothing, so `alphaTest.gbuffers_water` is off) and its surface to
`colortex5` (`waterSurface` in `lib/water.glsl`): its normal in world axes, its block and sky light,
and its roughness and reflectance, written whole (`blend.gbuffers_water.colortex5 = off`, so a
translucent face drawn over the water in front clears it). `composite` then draws it.
A surface is drawn this way where the water of its own place is stated, and then seen through that
water (`waterAt`, through `WaterBiomes`'s map and table, the pack's custom textures `waterBiomes` and
`waterTable`); the water the camera is in is the blend around the camera.

- **Waves** are Bedrock's sum of sines over the world's x and z in blocks: per octave a phase of
  `frequency (way . xz) + speed t / 2` (`t` Iris's `frameTimeCounter`, read as seconds), a profile
  `((sin + 1) / 2)^shape`, its gradient worked out per octave, a pull of the position into the larger
  waves, then the weight mixed toward nothing by `mix`, the frequency and speed scaled and the way
  turned 1.399 radians. A face takes the wave normal by its own `y`. Bedrock's shader turns each
  octave by that constant and differentiates exactly, so `direction_increment` and `sampleWidth`
  reach nothing and are not read. A field left out takes the Minecraft Wiki's default.
- **With waves off**, as Mojang's own `water/water.json` states, the normal is the water texture's
  normal map through the face's tangent frame, and the waves never mix with it (read from the Bedrock
  client 1.26.65.1, FINDINGS-RE sections 29.3 and 30.2: Bedrock draws water with `water_still_grey`,
  16 texels a block, 32 frames of 0.1 seconds). Its tilt is `n.xy / n.z` faded by `1 - lod^2`, `lod` the
  map's mip level in texels of the atlas, and nothing from a level of one on, so the water lies flat
  past a texel a pixel. Java reads the map from the texture's labPBR `_n`, which a resource pack (or
  Mojang's texture set turned into one) gives `water_still`; with none the water is flat.
- **The roughness and the reflectance** are the texel's, from its `_s`: roughness `(1 - smoothness)^2`,
  and the reflectance of the indirect specular `mix(0.04, luminance of the texel, metalness)`, about
  0.063 for Mojang's grey water. A texture stating no `_s` (Iris's default holds a smoothness of
  nothing) takes `water_still_grey`'s means, roughness 0.085 and metalness 18/255.
- **The surface** lets `0.98 - 0.98 (1 - N.V)^5` of what is behind it through, and from below the
  same of the angle Snell's law bends it to, nothing past Snell's window. The transmittance and the
  unbent view are Bedrock's (`FINDINGS.md` and `engine-lighting/ssr-water.md` in
  `scratchpad/vv-research/` of the main checkout). Mojang's blend state is in neither the shaders nor
  the `DeferredWater` material, which leaves it to the engine; read from the Bedrock client 1.26.65.1
  (FINDINGS-RE sections 29.3 and 30.2), what comes through is kept and the surface's own light added:
  the sun or the moon by GGX with Schlick's term from 0.02 at the texel's roughness (at least 0.05),
  times `SURFACE_DIRECT` of the directional light, shadowed under Sun Shadows, its glints far past one
  and passed on as such; the ambient light by `0.02 + 0.98 (1 - N.V)^5` and the share the sky
  reflection leaves, `1 - fade^3`, which is nothing under an open sky; and the reflection, which is the
  indirect specular of any surface (the sky probe, the screen and the voxel trace as the Reflections
  choice says) at the texel's reflectance and roughness, under every choice, Off included, since
  Bedrock's image based lighting runs with its screen space reflections off. Bedrock does not bend
  what is behind the surface, and neither does this. **Seen from below**, the surface keeps the
  share of what lies past it that Snell's window lets through, adds the water fog's colour by the fog
  share at its distance and its reflection by the share the fog leaves, and the water's light between
  the eye and the surface is added over all of it (read from the Bedrock client 1.26.65.1, FINDINGS-RE
  sections 33.5 to 33.8). The reflection is the indirect specular with the normal turned toward the
  eye: past the window it mirrors the pool under the surface, and the normal map's tilt, the same
  along a texel row, breaks it into the horizontal streaks and caustic flecks Bedrock's underside
  shows. It is 5 to 7 % of what it reflects in pair 06n. Bedrock's ambient reflection is off there
  and its sun glint from below is nothing.
- **Under water everything is fogged toward the sky Bedrock swaps in under water** (FINDINGS-RE
  sections 33.10 to 33.12). While the camera is in water Bedrock replaces its atmospherics with a
  teal zenith (0, 0.2, 0.2) and horizon (0, 0.8, 0.8) in linear light, a rayleigh term of 0.5, no mie
  and a horizon blend `max` of 0.8, under the moment's own sun, moon and other blend stops
  (`AtmosphereDefinition.Sky.underWater`), whatever the atmospherics or the Sky Scattering option say
  (`SkyScattering.underWater`). `SkyScattering.writeSky` writes that sky into the sky rows. **In lava and powder
  snow** Bedrock swaps in the same zenith and horizon, read from the Bedrock client 1.26.65.1
  (FINDINGS-RE 60.2, 60.4, 78.2 and 78.3): its sky colours are black there as in water and its blend
  toward teal runs on the camera being in a fluid, while the rayleigh term of 0.5 and the `max` of
  0.8 are water's alone, so the sky keeps its own stops and terms (`AtmosphereDefinition.Sky.inFluid`).
  There it fogs toward the fog colour, not the sky term (`AtmosphericScatteringToggles.y`),
  which the rows mark in `curveSaturation.z`, water's mark being
  `curveSaturation.y`. `FogClientGameTest.media` reads the rows in lava and in powder snow. Every pixel under
  water is mixed toward its term in the pixel's direction (`underwaterFog` in `composite2.fsh`, toward
  Bedrock's underground fog colour where the sky light is under 0.9375) by the
  water fog's share at its distance, before the water's volume, and an indirect specular is weighed
  by the share the fog leaves. **The underground fog colour** is the horizon of the sky swapped in
  under water, (0, 0.8, 0.8), times the whole-world ambient illuminance, the same unblended value the
  sky ambient's strength takes, and nothing while the camera is not in water (read from the Bedrock
  client 1.26.65.1, FINDINGS-RE 60.5 and 124.7): (0, 0.016, 0.016) under Mojang's 0.02 lux.
  `AtmosphereDefinition.Sky.undergroundFog` works it out and `SkyScattering.writeSky` hands it to the
  pack as `StateSlot.UNDERGROUND_FOG` (`undergroundFog()` in `state.glsl`); `WaterShadeClientGameTest`
  reads the test pack's (0, 0.024, 0.024) under its 0.03 lux. The distances are the water block blended down the fog stack, each
  place's cleared through its `transition_fog` and followed as the drawn water fog is
  (`PlayerFog.shownWater`, `StateSlot.WATER_FOG`), Mojang's being 0
  to 60 blocks; the block's `fog_color` is not read here, as Bedrock does not. They reach the pack through its state image. Without a pack's water fog, Java's own distances
  stand. The sky probe under water holds that sky, faded below the horizon as in the air (see "The
  probe" under Reflections). A
  screen space reflection under water reads its hit as the frame shows it there (`shownUnderWater`:
  its caustics, the water fog and the water between the eye and it), as Bedrock's reads the last
  frame as shown. `UnderwaterSurfaceClientGameTest` reads a red wall under a near and a far water fog,
  and the surface from below under High and Low.
- **The water's volume** dims what lies under a surface seen from above by its grey transmittance and
  by the per channel extinction both, as Bedrock lays its `WaterExtinction` multiply over the floor it
  lit through the volume (FINDINGS-RE section 30.2); from within the water, by the grey one alone. The
  light the volume scatters toward the eye is added before the per channel extinction, which dims it
  as well, as Bedrock composites the volume in `SurfaceRadianceUpscalePass` ahead of
  `WaterExtinction` (FINDINGS-RE 51.3: in pair 07, 72 % of the blue seen through the surface is that
  dimmed in-scatter, and adding it undimmed gave Java its extra blue; pair 07 went from -3/+2/+18 to
  -2/-1/+7, Java less Bedrock). It is
  `WaterFrame`'s arithmetic, between the surface and what is behind it
  (`depthtex0` and `depthtex1`), walked through `water_light.glsl` (copied into the pack's `lib/`) as
  the Java pass walks it, with `WaterLight`'s image as the custom texture `waterLight`. From the eye
  under water to the first surface, capped at the render distance, it is the same walk kept per
  froxel, as the air is (`composite.csh`): decided here, 96 steps spaced by `exp(4t)` out to the render
  distance, a tile's middle ray placing each step by the tile's four by four order, which every pixel,
  a mote and a reflection's hit read at their own view depth. With Sun Shadows on the sun reaches a place where the shadow map sees it
  (`airVisibility`), which casts light shafts in the water; with it off, where `waterSunTrace` finds
  it. Java's water fog is
  not drawn under water while this is.
- **Caustics** multiply the directional light of a lit pixel by `pow(2 r N.y, power) (power + 1)`,
  `r` the red of the pattern projected straight down at `scale` repeats a block. Read from the Bedrock
  client 1.26.65.1 (FINDINGS-RE section 82.1): the pattern is read at the absolute world x and z, column
  from x and row from z, wrapping, with no offset and no distortion by the water's normal or waves, as
  the nearest texel of a texture of one mip, from a whole frame with no blend between frames; `N` is
  the G-buffer's normal, which the texture set's map has tilted, held at 0 or more, so a face turned
  away from the sky takes no sun and a texel of 0 takes all of it away. Bedbug reads the mapped normal
  in `colortex3` while PBR shades the pixel and the face's in `colortex2` otherwise. `deferred` writes
  that light, the lit colour less the colour lit with no sun, to `colortex6`, so caustics show only
  where Sun Shadows or PBR lights the world. Bedrock picks the pixels by render state; the Minecraft
  Wiki's rule is followed: past a water surface with the eye above water, and with the eye in water
  everywhere but past one. Bedrock reads caustics for the whole world, so they are those of the water
  every unnamed biome takes, else of `minecraft:default_water` (`WaterMedia.Waters.caustics`). A pack's
  `texture` is a strip of square frames, `CausticsTexture.ID`, shown `frame_length` seconds each.
  The lit colour a caustic line lays on is not held to one: Bedrock's sand under a line was lit to
  57 scene units in the 06n capture (FINDINGS-RE section 21.8), 1.4 times what a pixel of one holds,
  so a hold at one cuts the brightest lines. `WaterVolumeClientGameTest` reads the
  brightest pixel of a white floor 0.6 blocks under the eye past one.
  With none, Bedrock draws a texture of its own, 64 looping frames of 32 by 32, which may not be
  shipped here, so Bedbug draws one of its own in the same shape (`OWN_CAUSTICS`,
  `textures/misc/caustics.png`), made by `tools/caustics/build.py` the physical way: a wave height
  field that tiles a two block square and loops over the 64 frames bends sunlight coming straight
  down, and the rays are counted where they land, eight times finer than a texel, blurred by one of
  those cells, and each texel takes the value at its own middle. A fold thinner than a texel is caught
  where it crosses a texel's middle and missed beside it, so a line reads as dots and short dashes
  that still line up along it, as Bedrock's do (FINDINGS-RE 82.3 and 82.5). The 10 waves have random
  headings and 3 to 8.4 crests a tile, each with a twin a quarter turn from it, so rows and columns
  hold the same light (94.5), and one or two turns over the loop mixed, so the field neither turns
  over nor comes back half a loop on. Two things Bedrock's texture shows and a sheet of rays does not
  give are laid over the gathered light (94.3 and 94.2): a slow multiplicative swell of the eight
  longest waves the tile holds, all at one amplitude so the rings of one and two cycles a tile carry
  Bedrock's share of the power, mostly one turn over the loop, with a looping drift of the frame's
  brightness, so lines and floor rise and fall together; and scattered light in soft patches that
  lifts the middle of each cell from three texels off a line, so the zeros gather in the band two
  texels from a line. The bright tenth of the texels then keeps its values, handed out again by each
  texel's light weighed by its 8-connected piece of bright texels (0.8 for a piece of two, 0.9 for
  three), so a short dash alone gives way to the pieces where lines meet (94.4). The values are then mapped onto Bedrock's spread by their share of texels (19.4
  and 82.2: 17.9 % exactly 0, median 0.031, q99 0.522, max 0.976). Decided here, since Bedrock's own
  generator is not known: the depth of 0.0293 tiles, the wave numbers, the sampling, the swell, the
  scattered light and the dash weights, fitted to sections 82 and 94, whose measures `tools/caustics/measure.py` takes
  again. `CausticsTextureTest` holds the spread, the cells a frame (11.3 in Bedrock), the broken lines
  (49 % of line texels with under two line neighbours), the runs of line texels along rows and columns
  (1.31 texels), the dots lining up along the line (0.26 with the next texel along it, and the bright
  runs along the ridge of 94.1: 1.575 long, 0.127 three or four long, 37.4 a frame), the brightest
  texel of a piece of two (a median of 86 levels), the zeros by distance from a
  line (0.372, 0.283 and 0.142 at two, three and four or more), the swell (0.148 of a frame's mean at
  sigma 4, the frame mean drifting by 0.073, 0.041 of the power at one and two cycles a tile), the two axes alike (within 0.04), and the change over
  the loop (0.91 next frame, 0 half a loop on). Bedbug's texture stands at 39.3 runs a frame, 85
  levels for a piece of two and 0.0416 of the power at one and two cycles. Still apart from Bedrock:
  the slow swell turns over more weakly half a loop on (envelope correlation -0.31 at lag 32 against
  -0.44), and its largest pieces peak brighter (172 levels against 148 at six or more). A point of the floor
  under water is mostly dimmed and lit up only where a line crosses it. `VibrantWaterClientGameTest`
  reads the floor at 441 points a fifth of a block apart on 26.2 and 26.3 alike. It measures the dim
  floor by the darkest tenth of the points, since one frame in a loaded run read a single point
  darker.
- **Motes** float in the water while the eye is under it (`moteAlongListed` and `withMote` in
  `composite2.fsh`), as Bedrock's weather pass draws them there (FINDINGS-RE sections 63 and 75, read
  from the Bedrock client 1.26.65.1): ten layers, each a field of 92 motes repeating every 30 blocks,
  in a cube of 30 blocks a side centred 15 blocks ahead of the eye along the view, so each mote of a
  layer shows there once. Each mote is a quad facing the eye from its place 0.05 blocks along the way
  its layer drifts, `0.05 / 1.7783` blocks of the screen's height wide (Bedrock widens it in clip
  units, so its width on screen falls with distance as a world size's does), showing one weather
  texel, (70, 103, 195) at an alpha of 134/255. Java has no weather atlas holding that texel, so the
  colour is drawn as the numbers give it. A mote is lit as Bedrock lights weather (below): the sky
  ambient of the moment (the one under water) whole, with no camera sky light, and the directional
  light times the texel twice, with no shadow. Then the water fog and the water between the eye and
  the mote. The layers move once a game tick (`bedrock/water/MoteDrift`, ticked by `VibrantState` while
  the game is not paused): each by `s v 0.01 W`, `s` from 0.75 to 1.25 and `v` from 0.5 to 1 per
  layer, `W` a wind all layers share that turns with game time in seconds times 0.1, its height a
  tenth of its width, plus a turbulence of each layer's own a hundredth as strong. Each drawn frame
  `VibrantState.frame` (from `GameRendererFrameMixin`) writes every layer's place at the frame's partial
  tick share of its last tick's move into the state image, wrapped into the period, as Bedrock lerps
  the base offset per frame (63.5; `MoteDriftTest`). A paused game stops them. Decided here, where the spec leaves it open:
  - The client's noise constants were not read. The wind turns across the ground by three octaves of
    gradient noise and its strength strays by half of itself by three more, scaled so the layers drift
    at Bedrock's measured mean of 0.097 blocks a second, with ten second means from 0.076 to 0.116
    against Bedrock's 0.065 to 0.126 (`MoteDriftTest`). Three octaves per axis, as Bedrock names
    them, ran from 0.03 to 0.20, standing still now and then.
  - A layer's field is cut into five cells a side of six blocks and 92 of the 125 hold a mote each, at
    a place hashed from the cell at least a quad's reach (`MOTE_REACH`) from the cell's faces, so a
    pixel's ray tests a few motes a layer and meets a mote only inside its cell. Bedrock's places are
    random in the whole field. Every layer's walk through the cells along the ray (`moteAlong`) is the
    reference. `composite.csh` lists in `moteTiles` the motes whose box of screen may hold a pixel whose
    ray meets them, up to seven a tile of 8 by 8 pixels; a pixel tests those (`moteAlongListed`), and
    walks every layer where its tile holds more. The box is conservative: where the box round the quad
    lies a hundredth of a block or more in front of the eye, its projected corners; elsewhere the cube
    a quad's reach round the mote's place, clipped there, or the whole screen where its part nearer the
    eye than that comes within reach of the eye's axis (`moteBoxAt`). A mote is boxed and tested as
    every copy that may meet a ray inside the cube: its copy in the cube and, for each face, edge or
    corner that copy lies within a quad's reach of, its copy past it (`moteCopy`). Each copy's place is
    worked out one way (`moteBase` and `moteShifted`), so the list and the walk meet a mote at the same
    distance to the last bit. `VibrantDebug.MOTES` draws where the two disagree.
  - The block light at a mote is the water's block light there, as `surface_block_light` gives it.
    Bedrock reads it from its occlusion map, whose block light was nothing in every capture.
  - Bedrock keeps them in the water by its occlusion height map turned over (medium confidence). Here
    a mote lies only in front of the first surface the ray meets (`depthtex0`): the eye is in water,
    and Java draws a face where water meets air, so a mote never shows past the water's surface or in
    a pocket of air.
  `WaterMotesClientGameTest` reads the middle of a frame through a pool from under water twice, a
  second of game ticks apart with the pack's clock held, and counts the pixels the drifting motes
  changed; the same view from the air changes nowhere. It then follows the layers for ten seconds,
  which take them about a block, and for five seconds paused, which take them nowhere. Through
  `VibrantDebug.MOTES` it finds the list and the walk meeting the same motes on every pixel of the view
  east, of the paused view with the eye three hundredths of a block behind a mote (which fills the
  screen), and of two views with a mote four tenths of a block off near the bottom of the frame.

**Rain and snow are lit as Bedrock's weather pass lights them** (`gbuffers_weather`, `weatherLight` in
`bedrock_light.glsl`, FINDINGS-RE section 63.7, read from the Bedrock client 1.26.65.1), while the
pack lights with Bedrock's light (`bedrockLight`): the texel decoded by the 2.2 power times
`max(Sky.rgb Sky.w + B, floor)` plus the directional light times the texel a second time, with no
facing, no shadow and neither the place's nor the camera's sky light. Otherwise they keep Java's
colours. The program writes them apart from the frame, blended as premultiplied linear light into
`colortex10` and their distance weighted the same way into `colortex11`, and the composite pass
(`layOver`) fogs them toward the sky in their direction by Java's fog distances at their own
distance, lays the air between the eye and them over that, and only then lays them over the frame, as
Bedrock blends its weather over a frame the volume already took. Java draws its own rain and snow
quads, so their shape, speed and reach stay Java's. The block light `B` is that at the top of the drop's
column, whole up to half a block over it and faded out over the next 10.2 blocks
(`1 - clamp((y - 0.5 - H) 25/255, 0, 1)`, FINDINGS-RE sections 63.7 and 93.1), at Bedrock's 5.625 lux.
`client/render/WeatherColumns` holds the columns of 64 blocks a side round the camera, as Bedrock's
occlusion map does, written each tick it rains. `H` is one block over the highest block that stops
rain, water included (FINDINGS-RE section 115.6). Decided here, since 115.6 reads the block property
Bedrock stops the walk on with medium confidence: Java's `MOTION_BLOCKING` height, which Java's own
rain falls to, holds every block that stops motion and every fluid, leaves included. The light is that
of the block at `H`, as its warm curve (`surface_block_light`) quantised as Bedrock's map quantises it
(`bedrock.pbr.ColumnLight`, FINDINGS-RE 115.6): with `m` the largest channel over 6, an intensity of
63 when `m` is over one and else `ceil(63 max(m, 1/63))`, and a share a channel of
`trunc(15 min(1, (c / 6) / (I / 63)))`, read back as `6 (I / 63) (share / 15)`. So level 1 gives no
light, level 4 an intensity of 1 with shares (11, 7, 4) and level 15 0.978 of white. `y` is the height
of the drop's head, one value for the whole drop (FINDINGS-RE 117.9). Decided here, since Java draws a
column as one tall quad with its drops painted on it: a drop is a run of drawn texels down the rain or
snow texture, its head is the run's upper end, which `headAbove` walks up to (Java lays 4 blocks of
height on the texture's height, v growing downward), and a run longer than a block counts as a block.
Decided here: the map follows light changes at once, where Bedrock's waits for the column to be read
again.
`WeatherLightClientGameTest` averages the frame
over a black wall at noon in clear weather and in full rain. A drop's share of a pixel is the same in
every channel, so red and green give the share the drops cover and the scale of Java's rain texture
lit by Bedrock's light, and the blue has to follow within a tenth of the drops' own blue. Lit by Java's
light map, it missed by a seventh of the frame's blue. At midnight it reads rain over lit column tops
against rain over dark ones, with and without light blocks floating 17 blocks over them, and rain over
light blocks of level 1, whose red has to stay within 5 % of the rain's over dark tops: unquantised it
missed by 36 %. It then freezes the world with a roof over all but one column and a rain texture of
block long streaks in place of Java's, and reads that the column top's light adds the same along each
streak and less to each higher one.

**Reflections** (`client/render/Reflections`, `StateSlot.REFLECTIONS`) are Bedrock's indirect specular, read off
`DeferredIndirectSpecular`, `ScreenSpaceReflections` and `SpecularConvolution`; Bedrock does draw
screen space reflections under Vibrant Visuals (`SSRRayMarch`, `SSRRayMarchHZB`, `SSRFillGaps` and
`SSRGetReflectedColor` in veka0/mcbe-shader-codebase), over image based lighting from a probe of the
sky. `scratchpad/vibrant-iris/spec-reflections.md` of the main checkout holds the reading.
`deferred` leaves the reflection out of a lit pixel and `composite` adds `mix(probe, screen,
confidence) (F0 A + B)` (`lib/reflections.glsl`), for a lit pixel and, with a choice other than Off,
for the water surface (its texel's reflectance and roughness). Off leaves out the screen and the voxel
trace only, since Bedrock's image based lighting runs with its screen space reflections off, so a
metal and the water reflect the same probe under every choice. A metal under a roof, at sky light 12 or less with no block light, reflects nothing
and is near black, as in Bedrock, whose only other light there is its lighting file's ambient
floor of 0.02 lux against a sun of 100. A surface no sky reaches
reflects no sky: a smooth stone in a closed room near a lamp once turned white at a grazing angle.
The numbers are the Reflections quality's preset in its renderer's `reflection_configuration.pc.*.json`
and `deferred_renderer.json` where they state one; the rest is decided here:

- **The probe** holds the sky, read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 67 and
  72): Bedrock's sky term (`skyRadiance` in `sky_scattering.glsl`) at the share the sky scattering
  paints, a lux of it being `SURFACE_PER_LUX` of linear light, over Java's sky colour fogged toward the
  fog colour by the distance to the sky plane 16 blocks up over the render distance and the fog colour
  below the horizon (`probeSky` in `sky_reflection.glsl`). The term is worked out at the true
  direction, below the horizon too: `ClampViewVectors` is 0 in every probe draw read, so nothing holds
  the height up. Each face of Bedrock's cube carries a fade (`probeFade`, `SurfaceLight.probeFade`):
  the upward face keeps the whole, the downward face a quarter, and a side face keeps the whole at and
  above its horizon row and fades by its row on the face, `max(0.25, t / 0.5)` with `t` the row from
  the face's foot, so a quarter from an eighth of the way up. Under water and in lava and powder snow
  the same rule holds over the sky swapped in there. The probe draws no terrain, no volume and no
  fog. Read from the Bedrock client 1.26.65.1 (FINDINGS-RE sections 67 and 92.1), the probe draws the
  sky, then the sun and the moon, then the stars, then the clouds over them, and on its downward face
  the sky alone. The sun and the moon are added at their colour times their lux with none of the
  frame's emissive multipliers, so against the sky the probe's sun stands (1 + 25) and its moon
  (1 + 10) times dimmer than the frame's, each faded by the same rule with no floor. The sun is the
  rings of the frame's disc (`sunRing`); the moon is tonight's tile, point sampled, as the frame draws
  it (below), both where Java draws them (`sunPosition`, `moonPosition`). The stars are their alpha
  times StarsColor (`starsColour()`), faded likewise: `client/render/StarMap` lays Bedrock's star
  field (`StarField`, each star turned as Java's `buildStars` turns a quad) into an octahedral
  map of 256 texels a side, each holding the stars' alpha times the share of the texel they cover, the
  pack's custom texture `probeStars`, read in the frame Java turns the stars by `STAR_ANGLE` (slot
  222). A cloud replaces the texel at the light the frame gives it, unfaded, fogged toward the sky as
  the frame fogs it (`probeCloud`). Decided here: the ray from the camera walks the cells of Java's
  cloud texture on Bedrock's grid (`cloud_cells.glsl`, which the cloud shadows read too) through the
  slab, out to Java's cloud range (`StateSlot.CLOUD_DRIFT`, `CLOUD_BOTTOM`, `CLOUDS_DRAWN` and `CLOUD_REACH`), and the face it enters is lit as
  `gbuffers_clouds` lights a face (`cloud_face.glsl`). Decided here too, since the samples of a level
  would hit a star only now and then: a blurred level takes the stars' mean light over the sphere
  (`StarMap.meanLight`, in `StateSlot.PROBE_SKY`), and only a mirror's own reading takes the map. The sun's core and
  the moon's tile cover 7.15 and 18.92 degrees, which the
  convolution's samples would miss, so a stored level blurs them by the lobe itself (`probeBodies`):
  the core's light (the moon's whole tile at its mean texel, also in `PROBE_SKY`) over its solid angle
  weighed by `D / 4` toward it and its facing, over the mean
  facing of the level's samples, the sharpest level at an alpha of 0.06 so the core reaches the texels
  round it. A mirror's own reading (`skyProbe`) draws them point by point. Bedrock stores levels prefiltered by GGX, and so does the pack: `prepare.fsh` blurs five
  octahedral levels of 32 texels a side into `colortex7` (`size.buffer.colortex7`) once a frame, at
  lookups 0, 0.25, 0.5, 0.75 and 1, each with the quality's `ibl.num_samples` Hammersley samples
  (`convolvedSky`), and `storedSky` (`lib/probe.glsl`) reads the two levels the lookup
  `1 - (1 - r)^2` lies between; a lookup under 0.02 reads the sky itself. The level size is the
  pack's own, since the sky is smooth; Bedrock's `dimension` is 128 to 512. The Java arithmetic (`SurfaceLight`) takes the
  integral per pixel with 16 samples (`prefilteredSky`). The split sum's `A` and `B` are Bedrock's
  `brdf_lut.png` (FINDINGS-RE 67.6): 256 by 256 texels of eight bits from its `GenerateBrdf` rule at
  512 samples, read at `(N.V, 1 - r)` between the four nearest texels. `bedrock.pbr.BrdfTable` makes
  the same table as the client starts, which `VibrantState` hands the pack as `brdfTable`, and
  `SurfaceLight` reads it too. `ReflectionsClientGameTest` reads a mirror wall reflecting the sky
  30 degrees down against the same wall reflecting it 30 degrees up, at the ratio
  the term and the fade give, and a mirror low in the east at sunset taking the blue the term paints
  there, where Java's sky colours give the sunset's fog. **The probe is drawn again every frame.** Bedrock draws its probe
  again, one cube face a frame over six frames, every 600 frames, every 100 game ticks of the time of
  day while the daylight cycle runs, when the camera's sky light changes by 3 levels or more and when
  the camera goes into water (FINDINGS-RE 49.3, its `reflection_probe_regen_configuration`). The sky
  the probe holds here moves only with the time of day, the weather and the biome blend, all of which
  change over seconds, so at most it stands a few seconds ahead of Bedrock's, and both triggers a
  player sees at once (the sky light jump and going under) are met at once by a probe drawn every
  frame. Drawing it every frame costs one small pass and keeps no schedule. The probe is weighted as Bedrock's `DoIndirectSpecularShading`
  weighs it (`skyReflectionWeight` in `sky_reflection.glsl`): the cube of `(16 s - 12) / 3`, `s` the
  sky light over 15, so whole from level 14.06 and gone at 11.25 (`start_ibl_fade_light_level` 15 and
  `end_ibl_fade_light_level` 12, which Bedrock reads against sixteen times its 0 to 1 sky light), times
  `ibl_indirect_contribution_multiplier` 0.5, times the `sky.intensity` of the lighting around the
  camera, blended as the sky ambient's is (`IBLParameters.z`, FINDINGS-RE 116.4.5, read from the
  Bedrock client 1.26.65.1; `StateSlot.SKY_INTENSITY`). Mojang's own files state an intensity of 1, and the test
  pack's 0.8, which `LeafDuskClientGameTest` reads in the probe's weight. Where it is brighter, a metal reflects the floor of
  0.02 lux mixed toward its block light (Java's light map less what it holds where no light reaches)
  by the block light's luminance, times its metalness (`surface_environment`; read from the Bedrock
  client 1.26.65.1).
- **The march** is Bedrock's linear one on `depthtex1`: 1 pixel a step, at most the quality's
  `linear_search_step_count` steps, a hit where the scene is in front of the ray and the last step
  no further behind than 2.5 % of the scene's depth (`thickness` 0.025), its
  `binary_search_step_count` halvings, the origin 0.2 blocks off the face. Decided here: with the
  eye in water the march takes 4 pixels a step, a quarter of the steps and two halvings more
  (`SSR_UNDER_WATER_STRIDE`), so it covers the same stretch of the screen. The surface seen from
  below reflects 5 to 7 % of what it finds and everything found there lies behind the water fog,
  and at single pixel steps the march over the underside cost 85 ms a frame at 1920 by 1080 on an
  RTX 3060. The confidence is the
  least of the edge fade (exponent 3, times the aspect ratio across; the offset and the exponents are
  read from the Bedrock client 1.26.65.1, FINDINGS-RE section 33.1, where no preset file states them),
  the fade over the last quarter of the steps (`fading_distance` 0.75), the hit's
  back face, and roughness, which fades screen space reflections out from 0.3 to 0.4
  (`roughness_fade_start` and `roughness_cutoff`, which Mojang's reflections page also states). The hit
  reads this frame's lit colour where Bedrock reads the last frame's, and no temporal accumulation
  runs.
- **Each pixel is marched once, and its misses are gap filled, as in Bedrock** (FINDINGS-RE 33.2).
  The pack's `composite` marches every pixel's reflecting surface into `colortex14`: the water
  surface where `gbuffers_water` drew one (its normal turned toward the eye from below), else the
  surface the deferred pass lit. A surface behind a water surface takes the probe alone, as Bedrock
  marches only the water's G-buffer there. `composite1` runs Bedrock's two gap fills into
  `colortex15`: a miss whose texels straight above and below are both hits becomes their mean, the
  first fill reading a neighbour that missed from the texel two away, the second the first's texels
  one away, so a gap of up to three rows closes. `composite2`, the lighting pass, reads the result.
  A march breaks a reflection into rows of hits and misses where each row's ray meets the edge of what
  it reflects in another place, the clear texels of a leaf canopy's underside above all: capture 12 B
  showed the pool's image of an oak's canopy as rows of sky and sunlit leaves.
  `ReflectionStreaksClientGameTest` counts bright pixels one row tall in a mirror's image of a canopy
  (0.0077 of it without the fills). Under Ray Traced every pixel is marched, where the march once ran
  only where the trace kept less than all.
- **A ray hidden behind nearer geometry is followed past it.** Bedrock's `SSRRayMarch` compares the
  scene with the ray's depth at the step just before, so a ray that crosses a surface's depth while
  a nearer occluder hides it on screen is never in front of that surface again and is lost to the
  sky probe. Behind a tree's canopy over water this drew a patch of sky beside the canopy, speckled
  where the far scene shows through the leaves' holes. Decided here: the thickness test compares
  with the ray's depth at the last step it was in view (a step where the scene was not in front of
  it), so the surface first seen past the occluder's edge or through a hole is the hit when the ray
  crossed its depth while hidden. Such a hit is not halved (the step before lies behind the
  occluder) and reads the texel the depth came from. A ray whose screen path ends behind the
  occluder still falls back to the probe. A ray never hidden marches as in Bedrock.
  `ReflectionOccluderClientGameTest` reads a mirror floor reflecting a lime wall behind a hedge.
  Decided here too: a ray that goes out of view behind a surface less than a block in front of it
  (`SSR_ENTERED_BLOCKS`) has gone into that surface's block, as a ray skimming under a leaf block's
  bottom face through a clear texel does, and marches as in Bedrock until it is in view again.
  Followed past that block, such rays were found on the canopy's sunlit faces further up the screen
  and drew rows of them across its shaded underside.

**Ray traced** reflections have Bedrock's RTX mode as their precedent and are not Vibrant
Visuals. `shadow.vsh` writes every terrain vertex's block (`at_midBlock`) into `voxels`, an Iris
custom image of 128 by 64 by 128 blocks centred on the camera's block (`lib/voxels.glsl`), as the mean
colour of its texture (`mc_midTexCoord` at mip 4) times its tint and, in alpha, a half plus half its
sky light, only while Ray Traced is chosen. Each vertex brings the tint and sky light of its own
corner, ambient occlusion included, and the vertices run in no fixed order, so a texel is one
integer with the alpha in its top byte and keeps the largest any vertex wrote (`imageAtomicMax`).
A plain store kept whichever vertex came last, which changed from frame to frame and made every
reflected block flicker in patches. `ReflectionsClientGameTest` reads a closed room's frames under
each choice and asks that they stay the same. `composite` walks the grid from the surface along the
reflected ray a block face at a time, at most 96 faces, and lights the first block it enters as
`surface.glsl` lights a rough dielectric: its sky light's colour times 0.8 of the light on the face it
entered, shadowed by the shadow map, plus 0.2. A miss is the sky probe, and roughness fades the trace
as it fades screen space reflections. Every block is a whole cube, entities are not in the grid, and
the shadow pass draws only what its frustum holds. Near the side of the grid the trace fades into what Screen space shows,
over the probe: the trace is kept by the least of a weight at the surface, a weight at the block it
hit, and a weight for the faces it crossed, each a smoothstep that is whole from 16 blocks inside the
grid's sides, 8 inside its top and bottom and 16 faces before the 96 step budget runs out, and
nothing at a side or at the last step. A ray that leaves the grid or runs out of steps keeps nothing,
and the screen space march then runs in its place. Decided here: a ray off far water runs along the
surface several times faster than its surface point does, so a fade of a few blocks sweeps
across a few pixels and reads as an edge, and a quarter of the grid's half width each way keeps the
middle 96 by 48 by 96 blocks as traced, where the fade changes nothing.
`RayTracedEdgeClientGameTest` reads a mirror floor whose reflection of a red strip crosses the grid's
side at a sixteenth of a block: neighbouring points differ by at most 3 in a channel with the fade,
and by 53 without it. The image needs Iris's `CUSTOM_IMAGES` feature,
which `shaders.properties` asks for as optional; without it Ray traced is the sky probe alone.
Measured on an RTX 3060 at 1920 by 1080 over a floor of `tp:mirror` filling the view, with Sun
Shadows, PBR and Water on: about 475 frames a second with Reflections off, 299 under Screen space and
283 under Ray traced, so the trace costs about 0.2 ms a frame more than the screen space march.

**A test waits for an eased value before it reads a pixel once.** `VibrantShaders.waitForUnderwaterSky`
waits until the sky's colour under water has settled (`UnderwaterSky.settled()`, with the eyes in water),
and `VibrantShaders.waitForCameraSkyLight` gives the camera's eased sky light 100 undrawn ticks; draw
some ticks before it after moving the camera or a block, since the client applies light changes as it
draws. Two reads that agree are no substitute for either on dim water: 26.1.2's eight bit ungraded
frame holds only a few steps of green there, so the frame stays equal across reads while the light
still rises, and its blue over green jumps from step to step (`WaterShadeClientGameTest`: 8.2 to 13
while ramping, 8.35 settled, against 9.19 expected and a tolerance of 10%). One step of that
green moves the hue further than the tolerance, so the test checks this hue on 26.2 and later only.

`VibrantShaders` in the client game tests chooses the pack through Iris's config and `Iris.reload`,
asserts `Iris.getStoredError()` is empty, and puts Iris's own choice back on close.
`VibrantPackClientGameTest` asserts the pack is written only with Iris, loads, and carries the
options in its state image. `SunShadowsClientGameTest` reads ground under a platform against sunlit
ground, with the shadow placed along the sun's angle, at no more than 0.8 of its brightness (the
ratio of shaded to sunlit ground in the Minecraft Wiki's picture of Bedrock's sun shadows in a
forest, at a lower sun), and the platform's underside no brighter than Java draws it; a black wall
through `tp:haze` with and without a ceiling over the air; and a closed room of white concrete lit by
a light block, whose floor, wall and ceiling keep 0.1414 (5.625 lux a unit of block light) of the
light Java draws them with, in linear light, and whose haze scatters no light from outside.
`BlockPbrClientGameTest` reads `tp:tilt`, a cube whose normal map turns every texel 70 degrees,
against white concrete, which with PBR on is the rough dielectric `SurfaceLight.shade` lights at
Java's albedo, and the side of a niche in a wall of `tp:gloss`, a smooth stone that
is no metal, in a closed room, no brighter than the wall around it. `VibrantWaterClientGameTest` reads
a pool's surface moving with its waves, a pool's floor moving with the caustics, with the clock
stopped, and 49 points of that floor, the middle of which lies within a quarter of the way from the
darkest to the brightest, as thin lines over a dim floor give.
`ReflectionsClientGameTest` reads a floor of `tp:mirror`, a smooth metal, reflecting a red wall on
screen and, looked at steeply, the sky probe, then a red ceiling out of view, which only Ray traced
reflects.
Each class returns at once without Iris.

## Item lock and keep on death

A script's `ItemStack.lockMode` and `keepOnDeath` (and the same members of a `ContainerSlot`), and
the `item_lock` and `keep_on_death` components of `give` and `replaceitem`, are `item/ItemLock`. The
state is kept in the stack's custom data (`mcaddon_item_lock`, `inventory` or `slot`, and
`mcaddon_keep_on_death`), which every client is sent, so the client's predicted click refuses what
the server refuses. A command writes it as `custom_data`; `can_place_on` and `can_destroy` stay
reported. Microsoft Learn's `ItemLockMode` page says an `inventory` stack cannot be dropped or crafted
with and a `slot` stack cannot be moved from its slot, dropped or crafted with (a copy is in
`scratchpad/item-lock/` of the main checkout). Decided here, where nothing more is published:

- **A stack locked in the inventory stays in the player's own `Inventory`**: the hotbar, the main
  slots, the armour and the off hand. It may sit on the cursor and be put down in any of those slots,
  and a shift click moves it only in the player's own inventory screen. It is not put in any other
  slot (a container, the crafting grid, a furnace), thrown, dropped outside the screen, dropped by the
  drop key, or put into or taken out with a bundle (`ItemLock.refusesClick`, from
  `ItemLockClickMixin` at the head of `AbstractContainerMenu.clicked`; the drop key through
  `Inventory.removeFromSelected`, which the client's and the server's drop both call).
- **A stack locked in its slot is not picked up, shift clicked, swapped by a number key or by the
  key swapping the hands** (`ItemLockSwapMixin`), as well as all of the above.
- **Death drops a locked stack** unless it is kept on death, as the two are separate in Bedrock. A
  stack kept on death stays in its slot through `Inventory.dropAll` and is copied into the same slot
  of the respawned player (`ItemLockRespawnMixin`), unless `keepInventory` already carried it over.
- **The creative inventory screen** runs its own clicks on the client, so `ItemLockCreativeMixin`
  refuses there what would throw, drop, bin or overwrite a locked stack, and a shift click on the bin
  while the inventory holds one. The server takes the creative screen's slot changes as they come.
- **Using the item in the world is Java's own.** An item frame, an armour stand, an allay or a block
  placed from the stack takes it as for any stack, and a locked armour piece used from the hand is
  worn. No lock marker is drawn on the slot.

`ItemLockGameTests` drops, clicks and dies with locked stacks, and
`ScriptGameTests.aScriptLocksAStackAndKeepsItOnDeath` reads the test pack's `tp:item_lock` probe back.

## Trail offset

`minecraft:trail` `spawn_offset` is blocks right, up and forward of the entity's feet block, each capped at 16 and turned with the body yaw. Mojang documents the axes (X left/right as -/+, Z backward/forward as -/+, Y below/above) and nothing on the frame, so the turn with the body is decided here. The default is [0, 0, 0], the feet block itself, where a block with a collision shape is refused as Mojang says. `aTrailLeavesItsBlockAtTheOffsetTurnedWithTheBody` reads it back.

## Census reasons: farming and carrying goals

`tp:farmhand` carries one group per field below and `FarmhandGameTests` reads each back. Mojang
publishes the fields and one line each, so these are decided here:

- `minecraft:behavior.harvest_farm_block` and `fertilize_farm_block` count their waits on the game
  clock in place of Java's ten to twenty seconds between searches. Each wait "up to" a number is
  drawn evenly from nothing to it. The harvester's first search waits up to
  `max_seconds_before_search` from the first time the goal is asked. A search that finds nothing
  waits up to `search_cooldown_max_seconds`. A visit that reaped waits `seconds_until_new_task`,
  and one that reaped nothing waits as a failed search does. The fertilizer waits up to its search
  cooldown after a failed search and after every visit, since Mojang says only "before searching
  again".
- `max_fertilizer_usage` counts the bone meal of one visit, one use a tick, and the visit ends once
  it is spent.
- `minecraft:behavior.offer_flower` is `entity/OfferFlowerGoal`, Java's iron golem goal: the
  nearest Java villager inside `search_area` round the entity's box, `chance_to_start` a tick
  weighed over the two ticks between asks, and `filters` asked of the entity alone as the goal
  starts. An add-on entity offering is seen by `minecraft:behavior.take_flower`, and taking the
  flower ends the offer. Nothing is put in the entity's hand; a pack draws the flower itself.
- `allow_simultaneous_interaction`: Mojang's description says true makes the entity wait, which
  contradicts the name. The name is read, because it agrees with Java's copper golem, which queues
  by default. So unless it is true, the porter waits beside a container, for as long as it takes,
  while `getEntitiesWithContainerOpen` lists anybody else or another add-on entity stands taking or
  leaving at it (`AddonEntity.usedContainer`).
- `allowed_items` and `disallowed_items` decide which stacks a porter takes. A container holding
  only refused stacks counts as visited.
- `minecraft:behavior.take_block` `requires_line_of_sight` is Java's enderman test: a ray from the
  middle of the entity's column, at the block's own height, meets that block first.
  `enderman_take_block` asks for sight too, as Java's enderman does.
- `minecraft:behavior.pickup_items` without `track_target` walks to where the item lay as the goal
  started and gives up once the walk ends short of it; with it, the walk is planned again to the
  item every ten goal ticks.
- `minecraft:behavior.stomp_turtle_egg` `search_count` is read as on the walking goals: that many
  random places of the box for every tick since the last look, at most two, and the whole box,
  nearest first, at nothing. The look itself still waits on `interval`.

## Census reasons: death, despawn and projectiles

`tp:revenant` carries one group per field of `minecraft:spawn_on_death`, `minecraft:on_hurt`,
`minecraft:on_hurt_by_player`, `minecraft:tick_world` and `minecraft:instant_despawn`, and
`tp:quarrel` one per new field of `minecraft:projectile`. `RevenantGameTests` reads each back.
Mojang publishes the fields and one line each, so these are decided here:

- `spawn_on_death` places all `spawn_amount` plus a draw from `additional_spawn_range`, both ends
  included, where the entity fell, and only where its `filters` hold, with the killer as `other`.
  `entity_to_spawn` `self` is the entity's own type. `born` makes each arrive as a bred mob does
  (`minecraft:entity_born`, the script cause `Born`, through `VanillaEvents.bred`); `spawned` and
  `summoned` both arrive with `minecraft:entity_spawned`. The name is copied only where the dead
  entity has a custom name. No schema names the `id` this mod once read, so it is not read.
- The filters of `on_hurt` and `on_hurt_by_player` are asked with the attacker as `other` and
  `target`, and the damage the entity last took, so `has_damage` reads the cause.
- `tick_world` with `never_despawn` false despawns through Java's own distance check
  (`Mob.checkDespawn` asking `AddonEntity.removeWhenFarAway`) once the nearest player that is not a
  spectator is further than `distance_to_players`, never under the schema's least 128. With no
  player in the level, or on an entity Java keeps (one a name tag named), nothing despawns, as in
  Java. An entity lets go of the chunk it holds as it is
  removed, also in the tick Java's despawn removes it, which still ticks the entity once.
- `remove_child_entities` takes every mob leashed to the entity (`Leashable.leashableLeashedTo`)
  along with it. Riders are not children here.
- `hit_nearest_passenger` passes a hit on a vehicle carrying anyone to the direct passenger whose
  feet are nearest the point struck.
- `hit_water` makes the surface of water a block hit the projectile stops on, as one stuck in the
  ground does, whether or not `on_hit` states `stick_in_ground`.
- `lightning` calls a bolt down on a living entity struck while the level is thundering and the
  entity's block sees the sky, as Java's channeling trident does. The bolt is the shooter's when
  the shooter is a player.
- `particle` is a legacy particle name, matched to Java's by `BedrockParticles` with the words run
  together (`largesmoke` is `large_smoke`), and shown eight times at the point hit, as Java's
  snowball shows its own. The default, `iconcrack`, breaks the item a thrown item is drawn as, and
  an add-on projectile is drawn as no item, so it shows nothing. A name with no Java particle is
  reported.

The two `weatherAtPosition*` tests run in the mod's own `mcaddon:gametest/weather_reading`
environment (clear weather), a batch of their own, and set the rain and thunder levels they read at
their start. In the default batches another batch's fading weather could be what they read on tick 0.

The thunder test runs in the mod's own `mcaddon:gametest/thunder` environment, a batch of its own,
and sets the rain and thunder levels itself, because a storm otherwise takes five seconds to build.
The despawn test stands its entities 200 blocks over the test, out of reach of every other test's
players, and its own player 150 blocks under them.

## Census reasons: breathing, following and boss goals

`tp:diver` carries one group per field and `DiverGameTests` reads each back. Decided where Mojang
publishes nothing:

- `minecraft:behavior.swim_up_for_breath` is `entity/BreatheGoal`, Java's `BreathAirGoal` with the
  pack's numbers. It starts below Java's seven seconds of air, as Java's dolphin does. The spot is
  the air block nearest the entity, within `search_radius` across (a circle) and from its own height
  up to `search_height` above, with a block of `material_type` under it; `any` is any liquid, as
  for `move_to_liquid`.
- `minecraft:behavior.random_breach` `y_dist`: each column a breach picks is looked at from the
  height of the surface over the entity outwards, one block up and one down in turn, up to `y_dist`
  either way, for air over water.
- `minecraft:behavior.follow_target_leader`: stated `leader_filters` decide who leads, with the
  candidate as `other`, in place of the entity's own kind. Without `always_look_for_leader` the
  entity searches until a search finds nobody or its leader stops being one (dead, out of reach or
  refused by the filters), and never after; a goal of higher priority taking over loses nobody.
  `search_cooldown` is counted in ticks on the game clock between searches, for every follow goal.
  `within_radius` and `follow_distance` are read as the raid captain walk reads them. Mojang
  documents a `within_radius` default of 0, which would never follow, so decided here: absent keeps
  the 12 block reach and a stated value is the reach; absent `follow_distance` keeps the stop at 3.
- `minecraft:behavior.dig` `digs_in_daylight`: under the open sky by day (the clock, as the shelter
  goals tell it) the dig starts at once, waiting out neither `idle_time` nor a disturbance. A named
  entity does not dig unless `allow_dig_when_named` is true, which applies to the dig alone.
- `minecraft:behavior.guardian_attack` `elder_extra_magic_damage`: Bedrock tells an elder by its own
  type, as Java does (`Guardian.GuardianAttackGoal` asks `instanceof ElderGuardian`), and a pack's
  entity is never that type. Decided here: an entity of the `guardian_elder` family, which only
  Mojang's elder guardian carries, is an elder, so its beam deals the extra damage and ignores
  `min_distance`, which Mojang says does not apply to elders.
- `minecraft:behavior.dragonflaming`: each breath leaves Java's dragon breath cloud, an
  `AreaEffectCloud` of instant damage at a quarter duration that its owner is kept out of, on the
  ground half `smoke_radius` ahead of the eyes, `smoke_radius` wide and lasting `smoke_time`.
  Java's dragon breath particle takes no colour, so the cloud is drawn in the potion cloud's
  particles tinted `smoke_color`. `ground_flame_count` counts breaths started on the ground and
  starts again once the entity is off the ground; Mojang says only that the dragon takes off after
  that many.
- `minecraft:behavior.player_ride_tamed` is also `entity/PlayerRideGoal`, running while a player
  rides and holding the controls `control_flags` names, so a goal after it that needs one waits
  until the player gets off. Mojang says only that the mob can be ridden once tamed; the plainest
  reading of a goal's controls is that they are held while the goal applies, which is the ride.

## Census reasons: melee

`tp:striker` carries one group per field below and `StrikerGameTests` reads each back. Mojang's
melee goals (`melee_attack`, `melee_box_attack`, `delayed_attack`, `stomp_attack` and
`use_kinetic_weapon`) share one base definition, which `entity/MeleeBase` reads for all five.

- **The chase is Java's `MeleeAttackGoal` with the pack's numbers.** Bedrock's defaults are exactly
  Java's: a new path every 4 to 10 ticks (`min_path_time` 0.2 and `max_path_time` 0.55 seconds,
  the top left out as Java's `nextInt(7)` leaves it out), 5 ticks more past 16 blocks
  (`inner_boundary_time_increase` past `path_inner_boundary`), 10 more past 32 (the outer pair,
  asked first) and 15 more when no path was found (`path_fail_time_increase`). As in Java, a new
  path is planned only once the target has moved a block, or at one chance in twenty.
- `x_max_rotation` and `y_max_head_rotation` are the turns Java's `LookControl.setLookAt` takes: the
  head's pitch and yaw per tick.
- **`attack_types` is one entity type identifier**, read the way `AddonEntities.typeOf` reads one.
  Mojang says only that it defines the entity types the entity attacks, and its documentation's
  example names `minecraft:sheep`. A goal stating it neither starts nor goes on against anything
  else; a name no type answers to attacks nothing.
- `delayed_attack`'s `sound_event` (default `attack.strong`) is a moment of the entity's
  `sounds.json` entry, made as each swing starts.
- `use_kinetic_weapon` reads the same base: its charge plans paths on the same timings, its blow
  needs the target inside `melee_fov`, and a hit passes on fire and raises `on_kill`. Its
  `track_target` keeps its own default of true, which keeps the goal on while it backs off.
- **`charge_attack` is Java's vex charge** (`VexChargeGoal`), which states Bedrock's defaults: a
  start at a seventh a tick (`success_rate`, weighed over the two ticks between asks) beyond two
  blocks (`min_distance`), aim at the target's eyes, and aiming again inside three
  (`max_distance`). Mojang's schema says the charge cannot start beyond `max_distance`, so that
  bounds the start too. `sound_event` (default `charge`) is a moment of the entity's `sounds.json`
  entry, made as the charge starts. A walking entity's move control lets go of its aim every tick,
  so the aim is renewed each tick while the target is within `max_distance`.
- `set_persistent` on `leap_at_target`, `stalk_and_pounce_on_target`, `ranged_attack` and
  `slime_attack` makes the entity persistent as the goal starts against a player, which is when
  Mojang's "upon targeting a player" can be seen from inside the goal.
- `ranged_attack` counts a target as seen only inside `ranged_fov`, measured across the ground from
  where the head faces, as the other `_fov` fields are. Under `in_range_movement_mode`
  `follow_target` an entity in range walks on until the target is inside the low end of its
  range (`attack_radius_min` or `attack_range`), and stops there without backing off; Mojang's
  "stopping just outside the minimum attack range" names no margin.
- `slime_attack` turns its body at most `y_max_rotation` and its head's pitch at most
  `x_max_rotation` degrees a tick, Java's slime's 10 being Bedrock's default. Its
  `grow_tired_cooldown_time` has a reason in `fields.py`: Java's slime goal starts again in the
  tick it grows tired.
- `ram_attack` `baby_knockback_modifier` (default a third) multiplies the knockback a young rammer
  deals, young being `minecraft:is_baby` or an age under `minecraft:ageable`.
- `aquatic_charge_attack` `charge_speed_multiplier` is the 1.21.120 schema's spelling, replaced at
  1.26.0 by an absolute `charge_speed`. It is read only where `charge_speed` is absent, as a multiple
  of the entity's movement speed at the moment the goal is built: Mojang's nautilus, at a movement
  of 0.15 and the old default of 10, lands near the 1.2 its later file states.

## Census reasons: targeting

`tp:hunter` carries one group per field and `HunterGameTests` reads each back. Each group names its
quarry by a tag of its own, so no entity of a neighbouring test is a candidate. A mock player made
with `makeMockServerPlayerInLevel` reads as creative to `Mob.asValidTarget`, so a test needing a
player as the target joins one through `KeeperGoalGameTests.Listener`. Decided where Mojang
publishes nothing:

- `target_sneak_visibility_multiplier` and `target_invisible_multiplier` shrink each entry's
  `max_dist` for a sneaking or invisible candidate (`TargetSelection.Sight`), the invisible share
  also scaled by the candidate's armour cover with a floor of a tenth, which is Java's
  `getVisibilityPercent`. `HuntGoal` turns Java's own shrinking of its range off, so the two do not
  multiply. Java keeps a floor of two blocks on its range; Bedrock states none, so none is kept.
  `nearest_prioritized_attackable_target` publishes neither field and takes the same defaults,
  0.8 and 0.7, which are Java's numbers.
- `set_persistent` makes the entity persistent as it turns on a player (`Mob.setPersistenceRequired`),
  which `minecraft:despawn` then respects.
- `hurt_owner` on `nearest_prioritized_attackable_target` follows its 1.26.30 schema ("will also
  attack mobs that hurt its owner"): the owner's last attacker (`getLastHurtByMob`, which Java
  forgets after 100 ticks) is a candidate beside those the entries name, inside the goal's range.
  `hurt_by_target` reads a field of the same name with its own meaning (`RetaliateGoal`).
- `defend_trusted_target` `attack_interval` is the seconds after a defence starts before the next
  may start. `must_see_forget_duration` on it and on `defend_village_target` counts only under
  `must_see`, as the village schema and Java's `TargetGoal` both say, from the last tick the target
  was in sight. A goal that ends clears the target, as Java's `TargetGoal.stop` does.
- `defend_village_target` `persist_time` keeps the attack up that many seconds after the target
  left `within_radius` or was forgotten.

## Tinker: components Mojang added in 1.26

`tp:tinker` carries one group per component and `TinkerGameTests` reads each back. Mojang publishes
one line for each of these, so these are decided here:

- `minecraft:memory_behavior.melee_attack` (`MemoryMeleeGoal`) states only a priority and the
  controls. It hits the entity's target once it stands in reach and never walks towards it, leaving
  the walk to the goals that move the entity. The blow is `minecraft:behavior.melee_attack` with
  every field at its default: twice the attacker's width, one blow a second, a target in sight
  within 45 degrees either side of the head. Its controls are `control_flags`, none by default.
- `minecraft:can_stand_on_brittle_ice` answers `BrittleIceBlock.shouldEntityIncreaseCracking`
  (`BrittleIceBlockMixin`), which Java otherwise answers from the `does_not_break_brittle_ice`
  entity type tag. Java has brittle ice from 26.4; below it the component does nothing.
- `minecraft:entity_rotation_always_follows_head` sets the yaw to the head's at the end of
  `AddonEntity.aiStep`, after the look control and the `max_turn` limit, so it overrides both. The
  body is left to Java and to `minecraft:body_rotation_always_follows_head`.
- `minecraft:spherical_look_control` is `SphericalLookControl`, installed while the live set
  carries it, Java's own control coming back when it goes. The two speeds a look behaviour gives
  Java's `setLookAt` are its yaw and pitch speeds, in degrees a tick, and the turn is their average
  along the great circle from the way the head faces to the eyes' line to the point. The breathing
  point `reference_distance` measures from is the eyes. A pitch outside `pitch_limits` is cut to
  them while a look runs; with no look the head keeps its direction, where Java's control drops the
  pitch to level every tick.
- `minecraft:time_marker_sensor` (`TimeMarkerSensor`) names a clock and a marker as Java names its
  world clocks and the time markers its timelines declare, a bare name being in `minecraft:`.
  Bedrock's command metadata lists only the clock `minecraft:overworld` and publishes no marker
  names, so `minecraft:day`, `noon`, `night`, `midnight` and the rest are Java's. A marker fires when
  `ClockTimeMarker.getRepetitionCount` of the clock's ticks goes up, asked every tick so none is
  missed between sensor passes: ticking past it and a clock set forward over it both fire it, once
  however many it passed, and a clock set back fires nothing. The count is taken first when the
  entity starts carrying the trigger, so a marker passed while it was unloaded fires nothing. A
  clock or marker the world lacks fires nothing and is named among the pack's answers. The test
  runs in `mcaddon:gametest/time_marker`, a batch of its own, since it moves the overworld's clock.
