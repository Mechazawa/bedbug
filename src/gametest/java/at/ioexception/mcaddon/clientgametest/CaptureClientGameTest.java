package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Vibrant Visuals capture: an off and an on picture of every scene `mcaddon.capture.scenes`
 * lists, written to `mcaddon.capture.out`. `tools/capture/capture.py` writes the scene file and
 * starts this through `runCapture`, which adds it to the run as an entrypoint of a mod of its own,
 * so the client game test suite never runs it.
 */
public final class CaptureClientGameTest implements FabricClientGameTest {
    private static final Pattern OFFSET = Pattern.compile("\\$\\{([xyz])([+-][0-9.]+)?}");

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

        try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false)
            .adjustSettings(ui -> {
                ui.setWorldType(ui.getNormalPresetList().get(0));
                ui.setSeed(System.getProperty("mcaddon.capture.seed", "12345"));
                ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            }).create()) {
            Worlds.waitForChunks(world);
            context.getInput().resizeWindow(1280, 720);
            run(world, "gamemode spectator @a");
            run(world, "gamerule advance_time false");
            run(world, "gamerule advance_weather false");
            run(world, "gamerule spawn_mobs false");
            run(world, "difficulty peaceful");
            context.runOnClient(client -> Platform.hideHud(client, true));
            Map<String, double[]> anchors = new HashMap<>();
            scenes.stream().filter(scene -> !scene.iris).forEach(scene -> scene.shoot(context, world, anchors, out));
            if (anyIris) {
                Worlds.fabulous(context, false);
                try (VibrantShaders shaders = VibrantShaders.choose(context)) {
                    scenes.stream().filter(scene -> scene.iris)
                        .forEach(scene -> scene.shoot(context, world, anchors, out));
                }
            }
            context.runOnClient(client -> {
                setOptions(List.of());
                Platform.hideHud(client, false);
            });
            Worlds.fabulous(context, false);
        }
    }

    /** Every Vibrant Visuals option off but those named, and reflections off. */
    private static void setOptions(List<String> on) {
        for (VibrantVisuals visual : VibrantVisuals.values()) {
            visual.option.set(on.contains(visual.name().toLowerCase(Locale.ROOT)));
        }
        Reflections.OPTION.set(Reflections.OFF);
    }

    private static void run(TestSingleplayerContext world, String command) {
        world.getServer().runCommand(command);
    }

    private static void shot(ClientGameTestContext context, Path file) {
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
        private int settle = 100;
        private String weather = "clear";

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
                    case "settle" -> scene.settle = Integer.parseInt(rest);
                    case "weather" -> scene.weather = rest;
                    default -> throw new AssertionError("Unknown scene line: " + line);
                }
            }
            return scenes;
        }

        String tag() {
            return name.split(" ")[0];
        }

        void shoot(ClientGameTestContext context, TestSingleplayerContext world, Map<String, double[]> anchors,
            Path out) {
            double[] origin = anchors.computeIfAbsent(anchor,
                key -> world.getServer().computeOnServer(server -> anchorOf(server, key)));
            context.runOnClient(client -> {
                client.options.fov().set(fov);
                client.options.renderDistance().set(render);
                client.options.simulationDistance().set(Math.min(render, 12));
            });
            if (!iris) {
                Worlds.fabulous(context, fabulous);
            }
            run(world, "tick unfreeze");
            run(world, "weather " + weather + " 1000000");
            run(world, "tp @a " + fill(view, origin));
            context.waitTicks(260);
            for (String command : setup) {
                if (command.equals("!reload")) {
                    context.waitTicks(settle);
                    context.runOnClient(Platform::rebuildSections);
                    context.waitTicks(100);
                } else if (command.startsWith("!wait ")) {
                    context.waitTicks(Integer.parseInt(command.substring("!wait ".length())));
                } else {
                    run(world, fill(command, origin));
                }
            }
            if (push != null) {
                run(world, "bedrock fog @a push " + push + " capture");
            }
            run(world, "time set " + time);
            run(world, "tp @a " + fill(view, origin));
            context.waitTicks(settle + 120);
            run(world, "tick freeze");
            context.runOnClient(client -> setOptions(also));

            String base = name.replace(' ', '-');
            if (toggle.equals("none")) {
                context.waitTicks(10);
                shot(context, out.resolve(base + ".png"));
            } else if (toggle.equals("reflections")) {
                for (Reflections mode : Reflections.values()) {
                    context.runOnClient(client -> Reflections.OPTION.set(mode));
                    context.waitTicks(80);
                    shot(context, out.resolve(base + "-" + mode.getSerializedName().replace('_', '-') + ".png"));
                }
            } else {
                VibrantVisuals visual = VibrantVisuals.valueOf(toggle.toUpperCase(Locale.ROOT));
                context.runOnClient(client -> visual.option.set(false));
                context.waitTicks(30);
                shot(context, out.resolve(base + "-off.png"));
                context.runOnClient(client -> visual.option.set(true));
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
                        int pointY = level.getChunkSource().getGenerator().getBaseHeight(pointX, pointZ,
                            Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
                        lowest = Math.min(lowest, pointY);
                        highest = Math.max(highest, pointY);
                        if (level.getNoiseBiome(pointX >> 2, pointY >> 2, pointZ >> 2).is(key)) {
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
