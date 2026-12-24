package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.download.DownloadConsent;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.UnderwaterSky;
import at.ioexception.mcaddon.client.render.VibrantDebug;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.render.VolumetricFogQuality;
import at.ioexception.mcaddon.clientgametest.mixin.LocalPlayerAccessor;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.impl.client.gametest.world.TestWorldSaveImpl;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * The Vibrant Visuals capture: an off and an on picture of every scene `mcaddon.capture.scenes`
 * lists, written to `mcaddon.capture.out`, with Bedrock's own visuals and block materials in use where
 * `mcaddon.capture.defaults` is true. `tools/capture/capture.py` writes the scene file and
 * starts this through `runCapture`, which adds it to the run as an entrypoint of a mod of its own,
 * so the client game test suite never runs it.
 */
public final class CaptureClientGameTest implements FabricClientGameTest {
    private static final Pattern OFFSET = Pattern.compile("\\$\\{([xyz])([+-][0-9.]+)?}");
    /**
     * A whole number of the clouds' rounds, for every cloud texture width up to 1024: a picture is taken
     * at a game time that is a multiple of it plus the scene's cloud clock, so the clouds stand in one place.
     */
    private static final long CLOUD_ROUND = 1024 * 400;
    /** What the shader pack's `frameTimeCounter` reads during the capture, which places waves and caustics. */
    private static final float IRIS_SECONDS = 10;

    /** A world standing still: nothing spawns, grows or changes the weather, and the player only looks. */
    private static final List<String> RULES = List.of("gamemode spectator @a", "gamerule advance_time false",
        "gamerule advance_weather false", "gamerule spawn_mobs false", "gamerule random_tick_speed 0",
        "gamerule spawn_wandering_traders false", "gamerule spawn_patrols false", "gamerule spawn_phantoms false",
        "difficulty peaceful");

    /** The ticks under water after which Java's water fog reaches as far as it ever does. */
    private static final int FULL_WATER_VISION = 600;

    /** Frames drawn before the first picture of a scene, which the shader pack's shadow map fills over. */
    private static final int SETTLE_FRAMES = 200;
    /** Ticks the sky's colour under water takes to settle, and a second more. */
    private static final int UNDER_WATER_TICKS = 16 * 20;

    /** Ticks with no light work in a row after which the light counts as settled. */
    private static final int QUIET_TICKS = 40;

    /** How long the chunks in view may take to be generated, lit and sent. */
    private static final int CHUNK_TICKS = 6000;

    @Override
    public void runTest(ClientGameTestContext context) {
        Path out = Path.of(System.getProperty("mcaddon.capture.out"));
        List<Scene> scenes;
        try {
            Files.createDirectories(out);
            scenes = Scene.read(Files.readAllLines(Path.of(System.getProperty("mcaddon.capture.scenes"))));
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
        String only = System.getProperty("mcaddon.capture.only", "");
        if (!only.isEmpty()) {
            List<String> wanted = List.of(only.split(","));
            scenes.removeIf(scene -> !wanted.contains(scene.tag()));
        }
        boolean anyIris = scenes.stream().anyMatch(scene -> scene.iris);
        Assert.that(!anyIris || VibrantShaders.available(),
            "Scenes drawn by the shader pack were asked for and Iris is not installed.");

        context.getInput().resizeWindow(1280, 720);
        if (Boolean.getBoolean("mcaddon.capture.defaults")) {
            useBedrockDefaults(context);
        }
        VibrantShaders.steadyLight = true;
        context.runOnClient(client -> {
            Platform.hideHud(client, true);
            client.options.particles().set(ParticleStatus.MINIMAL);
        });
        Map<String, double[]> anchors = new HashMap<>();
        TestWorldSave save = worldSave(context, scenes, anchors, out);
        VibrantShaders.pinnedSeconds = IRIS_SECONDS;
        try (TestSingleplayerContext world = save.open()) {
            RULES.forEach(command -> run(world, command));
            waitForChunks(context);
            scenes.stream().filter(scene -> !scene.iris).forEach(scene -> scene.shoot(context, world, anchors, out));
            if (anyIris) {
                Worlds.fabulous(context, false);
                try (VibrantShaders _ = VibrantShaders.choose(context)) {
                    scenes.stream().filter(scene -> scene.iris)
                        .forEach(scene -> scene.shoot(context, world, anchors, out));
                }
            }
            context.runOnClient(client -> {
                setOptions(List.of());
                Platform.hideHud(client, false);
            });
            Worlds.fabulous(context, false);
        } finally {
            VibrantShaders.pinnedSeconds = Float.NaN;
            VibrantShaders.steadyLight = false;
        }
    }

    /**
     * Agrees to both of Mojang's downloads, as a player does, and waits until the files the build staged
     * are in use: the default visuals read and the block materials among the resources.
     */
    private static void useBedrockDefaults(ClientGameTestContext context) {
        context.runOnClient(client -> DownloadConsent.answer(true, true));
        Worlds.waitForClient(context, client -> MojangDownload.VISUALS.held() != null
                && MojangDownload.MATERIALS.held() != null && !MojangDownload.anyRunning()
                && Worlds.overlay(client) == null
                && client.getResourcePackRepository().getSelectedIds().contains("mcaddon/bedrock_block_materials"),
            CHUNK_TICKS, () -> "Bedrock's default visuals and block materials were never in use.");
    }

    /**
     * The world the pictures are taken in. Java does not place a world's features in the same order on
     * every run, so trees differ between two worlds made from one seed. A capture therefore takes the
     * world `mcaddon.capture.world` names, or makes one, visits every scene so each chunk in view is
     * generated, and keeps an untouched copy of it as `world` beside the pictures for the next capture.
     */
    private static TestWorldSave worldSave(ClientGameTestContext context, List<Scene> scenes,
        Map<String, double[]> anchors, Path out) {
        String given = System.getProperty("mcaddon.capture.world", "");
        if (!given.isEmpty()) {
            Path target = context.computeOnClient(client -> client.getLevelSource().getBaseDir()).resolve("capture");
            copy(Path.of(given), target);
            return new TestWorldSaveImpl(context, target);
        }
        TestWorldSave save;
        try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false)
            .adjustSettings(ui -> {
                ui.setWorldType(ui.getNormalPresetList().get(0));
                ui.setSeed(System.getProperty("mcaddon.capture.seed", "12345"));
                ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            }).create()) {
            Worlds.waitForChunks(world);
            RULES.forEach(command -> run(world, command));
            scenes.forEach(scene -> scene.visit(context, world, anchors));
            save = world.getWorldSave();
        }
        copy(save.getSaveDirectory(), out.resolve("world"));
        return save;
    }

    /** Copies a world directory, leaving out the lock a running game holds. */
    private static void copy(Path from, Path to) {
        try {
            if (Files.exists(to)) {
                try (Stream<Path> old = Files.walk(to)) {
                    for (Path path : old.sorted(Comparator.reverseOrder()).toList()) {
                        Files.delete(path);
                    }
                }
            }
            try (Stream<Path> paths = Files.walk(from)) {
                for (Path path : paths.filter(path -> !path.getFileName().toString().equals("session.lock")).toList()) {
                    Path target = to.resolve(from.relativize(path).toString());
                    if (Files.isDirectory(path)) {
                        Files.createDirectories(target);
                    } else {
                        Files.copy(path, target);
                    }
                }
            }
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    /**
     * Every Vibrant Visuals option off but those named, reflections off unless `reflections:<mode>` is
     * named, and Block Light Quality at `block_light:<quality>` and Volumetric Fog Quality at
     * `volumetric_fog:<quality>` where one is named and the fog is on.
     */
    private static void setOptions(List<String> on) {
        for (VibrantVisuals visual : VibrantVisuals.values()) {
            VibrantParts.set(visual, on.contains(visual.name().toLowerCase(Locale.ROOT)));
        }
        Stream.of(BlockLightQuality.values())
            .filter(quality -> on.contains("block_light:" + quality.getSerializedName()))
            .findFirst().ifPresent(BlockLightQuality.OPTION::set);
        Stream.of(VolumetricFogQuality.values())
            .filter(quality -> on.contains("volumetric_fog")
                && on.contains("volumetric_fog:" + quality.getSerializedName()))
            .findFirst().ifPresent(VolumetricFogQuality.OPTION::set);
        Reflections.OPTION.set(Stream.of(Reflections.values())
            .filter(mode -> on.contains("reflections:" + mode.getSerializedName()))
            .findFirst().orElse(Reflections.OFF));
    }

    private static void run(TestSingleplayerContext world, String command) {
        world.getServer().runCommand(command);
    }

    /**
     * Runs a command with the overworld's random seeded from the command, so a `place feature` grows
     * the same tree on every run.
     */
    private static void runSeeded(TestSingleplayerContext world, String command) {
        world.getServer().runOnServer(server -> {
            server.overworld().getRandom().setSeed(command.hashCode());
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
        });
    }

    /**
     * Waits until the client holds every chunk within a circle of its render distance less two, which
     * the server sends only once they are generated and lit. `CompleteFrames` then has Sodium build
     * each of them before the next frame.
     */
    private static void waitForChunks(ClientGameTestContext context) {
        for (int waited = 0; ; waited += 20) {
            int missing = context.computeOnClient(client -> {
                int centreX = SectionPos.blockToSectionCoord(client.player.getBlockX());
                int centreZ = SectionPos.blockToSectionCoord(client.player.getBlockZ());
                int reach = client.options.getEffectiveRenderDistance() - 2;
                int count = 0;
                for (int x = -reach; x <= reach; x++) {
                    for (int z = -reach; z <= reach; z++) {
                        if (x * x + z * z <= reach * reach
                            && !client.level.getChunkSource().hasChunk(centreX + x, centreZ + z)) {
                            count++;
                        }
                    }
                }
                return count;
            });
            if (missing == 0) {
                break;
            }
            Assert.that(waited < CHUNK_TICKS, missing + " chunks in view never arrived.");
            if (waited % 400 == 0) {
                System.out.println("CAPTURE waiting for " + missing + " chunks");
            }
            context.waitTicks(20);
        }
        context.waitTicks(20);
    }

    /**
     * Waits until neither the server's nor the client's light engine has had work for `QUIET_TICKS`
     * ticks running, so every light change the setup caused has reached the client.
     */
    private static void waitForLight(ClientGameTestContext context, TestSingleplayerContext world) {
        int quiet = 0;
        for (int waited = 0; quiet < QUIET_TICKS; waited++) {
            Assert.that(waited < CHUNK_TICKS, "The light never settled.");
            boolean busy = world.getServer().computeOnServer(
                server -> server.overworld().getChunkSource().getLightEngine().hasLightWork())
                || context.computeOnClient(client -> client.level.getChunkSource().getLightEngine().hasLightWork());
            quiet = busy ? 0 : quiet + 1;
            context.waitTick();
        }
    }

    private static Stream<Entity> entities(MinecraftServer server) {
        return StreamSupport.stream(server.overworld().getAllEntities().spliterator(), false)
            .filter(entity -> !(entity instanceof Player));
    }

    /** Takes away every entity but players and those kept: the mobs the world made and dropped items. */
    private static void discardEntitiesBut(TestSingleplayerContext world, Set<UUID> kept) {
        world.getServer().runOnServer(server -> entities(server).filter(entity -> !kept.contains(entity.getUUID()))
            .toList().forEach(Entity::discard));
    }

    /**
     * Takes the picture of a frame drawn with no particles, with Java's water fog as far out as it goes,
     * and with its exposure worked out afresh: the client draws nothing while the test thread waits, so
     * the first frame after the pause starts the average again from that frame alone.
     */
    private static void shot(ClientGameTestContext context, Path file) {
        context.runOnClient(client -> {
            client.particleEngine.clearParticles();
            ((LocalPlayerAccessor) client.player).mcaddon$setWaterVisionTime(FULL_WATER_VISION);
        });
        VibrantShaders.exposeAfresh(context);
        AtomicBoolean written = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                image.writeToFile(file);
            } catch (IOException failure) {
                throw new AssertionError(failure);
            }
            written.set(true);
        }));
        context.waitFor(client -> written.get());
        System.out.println("CAPTURE shot " + file.getFileName());
        if (Boolean.getBoolean("mcaddon.capture.ungraded")) writeUngraded(context, file);
    }

    /**
     * Writes the scene light the colour grade reads the frame as (AutoExposure.scene), in Bedrock's lux,
     * beside the picture: two little endian ints, the width and the height, then three little endian
     * floats a pixel, the bottom row first.
     */
    private static void writeUngraded(ClientGameTestContext context, Path file) {
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        ByteBuffer bytes = ByteBuffer.allocate(8 + frame.pixels().length * 4).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(frame.width()).putInt(frame.height());
        for (int row = frame.height() - 1; row >= 0; row--) {
            for (int across = 0; across < frame.width(); across++) {
                for (float channel : frame.sceneAt(across, row)) bytes.putFloat(channel);
            }
        }
        try {
            Files.write(file.resolveSibling(file.getFileName() + ".ungraded"), bytes.array());
        } catch (IOException failure) {
            throw new AssertionError(failure);
        }
    }

    /** One block of the scene file; `tools/capture/scenes.py` describes each line. */
    private static final class Scene {
        private String name;
        private String anchor = "fixed 0 0";
        private final List<String> setup = new ArrayList<>();
        private String view;
        private long time = 6000;
        private String toggle;
        private final List<String> also = new ArrayList<>();
        private String push;
        private boolean iris;
        private boolean fabulous;
        private int render = 12;
        private int fov = 70;
        private CloudStatus clouds = CloudStatus.OFF;
        private int settle = 100;
        private String weather = "clear";
        private long cloudClock;

        static List<Scene> read(List<String> lines) {
            List<Scene> scenes = new ArrayList<>();
            Scene scene = null;
            for (String raw : lines) {
                String line = raw.strip();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int space = line.indexOf(' ');
                String word = space < 0 ? line : line.substring(0, space);
                String rest = space < 0 ? "" : line.substring(space + 1).strip();
                if (word.equals("scene")) {
                    scene = new Scene();
                    scene.name = rest;
                    scenes.add(scene);
                    continue;
                }
                if (scene == null) {
                    throw new AssertionError("A line before the first scene: " + line);
                }
                switch (word) {
                    case "anchor" -> scene.anchor = rest;
                    case "setup" -> scene.setup.add(rest);
                    case "view" -> scene.view = rest;
                    case "time" -> scene.time = Long.parseLong(rest);
                    case "toggle" -> scene.toggle = rest;
                    case "also" -> scene.also.addAll(List.of(rest.split(" ")));
                    case "push" -> scene.push = rest;
                    case "iris" -> scene.iris = true;
                    case "fabulous" -> scene.fabulous = true;
                    case "render" -> scene.render = Integer.parseInt(rest);
                    case "fov" -> scene.fov = Integer.parseInt(rest);
                    case "clouds" -> scene.clouds = CloudStatus.valueOf(rest.toUpperCase(Locale.ROOT));
                    case "settle" -> scene.settle = Integer.parseInt(rest);
                    case "weather" -> scene.weather = rest;
                    case "cloudclock" -> scene.cloudClock = Long.parseLong(rest);
                    default -> throw new AssertionError("Unknown scene line: " + line);
                }
            }
            return scenes;
        }

        String tag() {
            return name.split(" ")[0];
        }

        /** Stands where the pictures are taken, and where the setup moves to, until every chunk in view is there. */
        void visit(ClientGameTestContext context, TestSingleplayerContext world, Map<String, double[]> anchors) {
            double[] origin = origin(world, anchors);
            look(context);
            run(world, "tp @a " + fill(view, origin));
            waitForChunks(context);
            for (String command : setup) {
                if (command.startsWith("tp ")) {
                    run(world, fill(command, origin));
                    waitForChunks(context);
                }
            }
        }

        private double[] origin(TestSingleplayerContext world, Map<String, double[]> anchors) {
            return anchors.computeIfAbsent(anchor, key -> {
                double[] found = world.getServer().computeOnServer(server -> anchorOf(server, key));
                System.out.println("CAPTURE anchor " + key + " is " + found[0] + " " + found[1] + " " + found[2]);
                return found;
            });
        }

        private void look(ClientGameTestContext context) {
            context.runOnClient(client -> {
                client.options.fov().set(fov);
                client.options.cloudStatus().set(clouds);
                client.options.renderDistance().set(render);
                client.options.simulationDistance().set(Math.min(render, 12));
                // The server sends a player the chunks of the distance its client last told it.
                client.options.broadcastOptions();
            });
        }

        void shoot(ClientGameTestContext context, TestSingleplayerContext world, Map<String, double[]> anchors,
            Path out) {
            double[] origin = origin(world, anchors);
            look(context);
            if (!iris) {
                Worlds.fabulous(context, fabulous);
            }
            run(world, "tick unfreeze");
            run(world, "weather " + weather + " 1000000");
            run(world, "tp @a " + fill(view, origin));
            context.waitTicks(260);
            // Each scene is photographed in its weather settled, whatever the scene before it had.
            context.runOnClient(client -> at.ioexception.mcaddon.client.render.WeatherWeights.settle());
            waitForChunks(context);
            discardEntitiesBut(world, Set.of());
            for (String command : setup) {
                if (command.equals("!reload")) {
                    context.waitTicks(settle);
                    context.runOnClient(Platform::rebuildSections);
                    context.waitTicks(100);
                } else if (command.startsWith("!wait ")) {
                    context.waitTicks(Integer.parseInt(command.substring("!wait ".length())));
                } else {
                    runSeeded(world, fill(command, origin));
                }
            }
            Set<UUID> placed = world.getServer().computeOnServer(server -> entities(server)
                .map(Entity::getUUID).collect(Collectors.toSet()));
            if (push != null) {
                run(world, "bedrock fog @a push " + push + " capture");
            }
            run(world, "time set " + time);
            run(world, "tp @a " + fill(view, origin));
            context.waitTicks(settle + 120);
            discardEntitiesBut(world, placed);
            run(world, "tick freeze");
            // Forward by more than a round, so a pack's water fog has long finished clearing, and on by the
            // scene's cloud clock, so the clouds stand where Bedrock's stood.
            world.getServer().runOnServer(server -> {
                long now = server.overworld().getGameTime();
                server.getWorldData().overworldData().setGameTime((now / CLOUD_ROUND + 2) * CLOUD_ROUND + cloudClock);
                server.forceGameTimeSynchronization();
            });
            waitForLight(context, world);
            long shown = context.computeOnClient(client -> client.level.getGameTime());
            if (Math.floorMod(shown, CLOUD_ROUND) != cloudClock) {
                throw new AssertionError("Scene " + name + " stands at game time " + shown + ", not at its cloud clock "
                    + cloudClock + " past a round of " + CLOUD_ROUND + ".");
            }
            context.runOnClient(client -> setOptions(also));
            context.waitTicks(SETTLE_FRAMES);
            // A camera under water waits for the sky's colour there to finish easing in.
            Worlds.waitForClient(context, client -> UnderwaterSky.settled(), UNDER_WATER_TICKS,
                () -> "the sky's colour under water never settled.");

            String base = name.replace(' ', '-');
            if (toggle.equals("none")) {
                context.waitTicks(10);
                shot(context, out.resolve(base + ".png"));
            } else if (toggle.equals("debug")) {
                // The pack draws a term only on the pixels it relights; anywhere else an ordinary frame
                // would be saved under the term's name. Volumetric Lights alone relights none.
                boolean relit = context.computeOnClient(client -> VibrantPack.drawing()
                    && (VibrantVisuals.SUN_SHADOWS.on() || VibrantVisuals.PBR.on() || VibrantVisuals.POINT_LIGHTS.on()
                        && BlockLightQuality.OPTION.get() != BlockLightQuality.VOLUMETRIC_LIGHTS));
                Assert.that(relit, "Scene " + name + " toggles debug, which needs `iris` and Bedrock's light: "
                    + "sun_shadows, pbr or point lights in `also`.");
                context.waitTicks(10);
                shot(context, out.resolve(base + ".png"));
                VibrantDebug before = context.computeOnClient(client -> VibrantDebug.drawn());
                try {
                    for (VibrantDebug term : VibrantDebug.values()) {
                        if (term == VibrantDebug.OFF) continue;
                        context.runOnClient(client -> VibrantDebug.draw(term));
                        context.waitTicks(10);
                        shot(context, out.resolve(base + "-debug-" + term.name().toLowerCase(Locale.ROOT) + ".png"));
                    }
                } finally {
                    context.runOnClient(client -> VibrantDebug.draw(before));
                }
            } else if (toggle.equals("reflections")) {
                for (Reflections mode : Reflections.values()) {
                    context.runOnClient(client -> Reflections.OPTION.set(mode));
                    context.waitTicks(80);
                    shot(context, out.resolve(base + "-" + mode.getSerializedName().replace('_', '-') + ".png"));
                }
            } else {
                VibrantVisuals visual = VibrantVisuals.valueOf(toggle.toUpperCase(Locale.ROOT));
                context.runOnClient(client -> VibrantParts.set(visual, false));
                context.waitTicks(30);
                shot(context, out.resolve(base + "-off.png"));
                context.runOnClient(client -> VibrantParts.set(visual, true));
                context.waitTicks(30);
                shot(context, out.resolve(base + "-on.png"));
            }
            run(world, "tick unfreeze");
            if (push != null) {
                run(world, "bedrock fog @a remove capture");
            }
            context.runOnClient(client -> setOptions(List.of()));
        }

        private static String fill(String text, double[] origin) {
            Matcher matcher = OFFSET.matcher(text);
            StringBuilder filled = new StringBuilder();
            while (matcher.find()) {
                double value = origin["xyz".indexOf(matcher.group(1))]
                    + (matcher.group(2) == null ? 0 : Double.parseDouble(matcher.group(2)));
                String written = value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
                matcher.appendReplacement(filled, written);
            }
            matcher.appendTail(filled);
            return filled.toString();
        }

        private static double[] anchorOf(MinecraftServer server, String spec) {
            String[] words = spec.split(" ");
            ServerLevel level = server.overworld();
            int x;
            int z;
            switch (words[0]) {
                case "fixedy" -> {
                    return new double[] {
                        Double.parseDouble(words[1]), Double.parseDouble(words[2]), Double.parseDouble(words[3])};
                }
                case "fixed" -> {
                    x = Integer.parseInt(words[1]);
                    z = Integer.parseInt(words[2]);
                }
                case "biome" -> {
                    ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME, Identifier.parse(words[1]));
                    int fromX = words.length > 3 ? Integer.parseInt(words[2]) : 0;
                    int fromZ = words.length > 3 ? Integer.parseInt(words[3]) : 0;
                    var found = level.findClosestBiome3d(holder -> holder.is(key), new BlockPos(fromX, 64, fromZ),
                        8000, 32, 64);
                    if (found == null) {
                        throw new AssertionError("No " + words[1] + " within 8000 blocks of " + fromX + " " + fromZ);
                    }
                    x = found.getFirst().getX();
                    z = found.getFirst().getZ();
                    int reach = words.length > 4 ? Integer.parseInt(words[4]) : 0;
                    if (reach > 0) {
                        int[] best = mostInside(level, key, x, z, reach);
                        x = best[0];
                        z = best[1];
                    }
                }
                case "shallow" -> {
                    return shallowSea(level);
                }
                default -> throw new AssertionError("Unknown anchor: " + spec);
            }
            level.getChunk(x >> 4, z >> 4);
            return new double[] {x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z};
        }

        /** The point near (x, z) whose ring of `reach` blocks lies most in the biome, flattest first. */
        private static int[] mostInside(ServerLevel level, ResourceKey<Biome> key, int x, int z, int reach) {
            int[] best = {x, z};
            double bestScore = -1e9;
            for (int dx = -256; dx <= 256; dx += 32) {
                for (int dz = -256; dz <= 256; dz += 32) {
                    int centreX = x + dx;
                    int centreZ = z + dz;
                    int hits = 0;
                    int lowest = Integer.MAX_VALUE;
                    int highest = Integer.MIN_VALUE;
                    for (int point = 0; point < 17; point++) {
                        double angle = point * Math.PI / 8;
                        int radius = point == 16 ? 0 : reach;
                        int pointX = centreX + (int) (Math.cos(angle) * radius);
                        int pointZ = centreZ + (int) (Math.sin(angle) * radius);
                        int pointY = level.getChunkSource().getGenerator().getFirstFreeHeight(pointX, pointZ,
                            Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
                        lowest = Math.min(lowest, pointY);
                        highest = Math.max(highest, pointY);
                        if (level.getBiome(new BlockPos(pointX, pointY, pointZ)).is(key)) {
                            hits++;
                        }
                    }
                    double score = hits * 100 - (highest - lowest) - (lowest < 64 ? 1000 : 0);
                    if (score > bestScore) {
                        bestScore = score;
                        best = new int[] {centreX, centreZ};
                    }
                }
            }
            return best;
        }

        /** A sea column with its surface at 63 and its floor at 60, three blocks of water. */
        private static double[] shallowSea(ServerLevel level) {
            var found = level.findClosestBiome3d(holder -> holder.is(BiomeTags.IS_OCEAN),
                new BlockPos(0, 63, 0), 6400, 32, 64);
            if (found == null) {
                throw new AssertionError("No ocean within 6400 blocks of the origin");
            }
            BlockPos centre = found.getFirst();
            for (int radius = 0; radius < 400; radius += 2) {
                for (int dx = -radius; dx <= radius; dx += 2) {
                    for (int dz = -radius; dz <= radius; dz += 2) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        int x = centre.getX() + dx;
                        int z = centre.getZ() + dz;
                        level.getChunk(x >> 4, z >> 4);
                        if (level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) == 63
                            && level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) == 60) {
                            return new double[] {x, 63, z};
                        }
                    }
                }
            }
            throw new AssertionError("No shallow sea near " + centre);
        }
    }
}
