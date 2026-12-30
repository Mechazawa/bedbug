package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.AddonSession;
import at.ioexception.mcaddon.client.WorldAddons;
import at.ioexception.mcaddon.client.download.DownloadConsent;
import at.ioexception.mcaddon.client.download.DownloadProgress;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.BlockLightQuality;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.screen.AddonDropScreen;
import at.ioexception.mcaddon.client.screen.AddonFormScreen;
import at.ioexception.mcaddon.client.screen.AddonRow;
import at.ioexception.mcaddon.client.screen.DownloadConsentScreen;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.client.screen.PackSettingsScreen;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * The pictures of the README and the Modrinth gallery, written to `mcaddon.capture.out`, in a world made
 * from the seed `mcaddon.capture.seed`. `tools/screenshots/shoot.py` starts it through `runCapture`,
 * which adds it as the entrypoint of a mod of its own, so the client game test suite never runs it.
 *
 * The run starts with the Vibrant Visuals Tour installed and the showcase add-on not: the showcase
 * add-on at `mcaddon.capture.drop` is dropped onto the Add-Ons screen and installed the way a player
 * installs it. The download question is answered with yes to both, so the world after it is drawn with
 * Bedrock's own visuals and block materials, which the build staged, through the Bedbug Vibrant shader
 * pack with every Vibrant Visuals part on.
 */
public final class ScreenshotsClientGameTest implements FabricClientGameTest {
    private static final Pattern LOCATED = Pattern.compile("\\[(-?\\d+), [^,]+, (-?\\d+)]");
    private static final int PATIENCE = 1200;
    private static final String SHOWCASE = "bb";
    /** How far the picnic's ground reaches from its middle, in blocks. */
    private static final int STAGE = 16;
    /** How far from the plains `locate` names the flattest ground is looked for, in blocks. */
    private static final int SEARCH = 256;
    private static final int WEST_STEP = 24;
    private static final int WEST_SAMPLES = 6;
    /** How far from the picnic's middle the ground has to be level, in blocks. */
    private static final int PICNIC = 6;
    /** How far the showcase's biome is painted from the picnic's middle, in blocks. */
    private static final int MEADOW = 96;
    private static final int FIELD_AWAY = 1000;
    /** Where the cherry trees round the picnic stand, from its middle: none to the west, where the sun sets. */
    private static final int[][] TREES = {{7, 9}, {10, -7}, {1, 13}, {-4, -12}, {12, 3}, {-6, 12}, {3, -13}};
    /** How far south of the picnic the point light room stands, and the height of its floor. */
    private static final int ROOM_AWAY = 3000;
    private static final int ROOM_FLOOR = 200;
    private static final String BLOCK_MATERIALS = "mcaddon/bedrock_block_materials";
    /** Bytes a second, as a download of the block materials ran on a fast line. */
    private static final double MATERIALS_SPEED = 9_600_000;

    private final Path out = Path.of(System.getProperty("mcaddon.capture.out"));
    /** The groups of pictures `mcaddon.capture.only` names, or none for every group. */
    private final List<String> only = Stream.of(System.getProperty("mcaddon.capture.only", "").split(","))
        .filter(group -> !group.isBlank()).toList();
    private ClientGameTestContext context;
    private TestServerContext server;
    private int centreX;
    private int centreZ;
    private int floor;

    @Override
    public void runTest(ClientGameTestContext context) {
        this.context = context;
        try {
            Files.createDirectories(out);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        context.getInput().resizeWindow(1280, 720);
        context.getInput().setCursorPos(0, 0);
        context.runOnClient(client -> {
            client.options.particles().set(ParticleStatus.DECREASED);
            client.options.guiScale().set(2);
        });

        downloads();
        install();
        playEveryAddon();
        try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false)
                 .adjustSettings(ui -> {
                     ui.setWorldType(ui.getNormalPresetList().get(0));
                     ui.setSeed(System.getProperty("mcaddon.capture.seed", "bedbug"));
                     ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                 }).create()) {
            server = world.getServer();
            Worlds.waitForChunks(world);
            context.runOnClient(client -> {
                Stream.of(VibrantVisuals.values()).forEach(part -> VibrantParts.set(part, true));
                Reflections.OPTION.set(Reflections.ULTRA);
                client.options.renderDistance().set(16);
            });
            List.of("gamerule advance_weather false", "gamerule spawn_mobs false",
                "gamerule send_command_feedback false", "weather clear", "difficulty peaceful")
                .forEach(server::runCommand);
            picnic();
            Worlds.fabulous(context, false);
            try (VibrantShaders _ = VibrantShaders.choose(context)) {
                Stream.<Map.Entry<String, Runnable>>of(Map.entry("scenes", this::scenes),
                        Map.entry("screens", this::screens), Map.entry("downloads", this::downloadScreens),
                        Map.entry("items", this::items), Map.entry("meadow", this::meadow),
                        Map.entry("tour", this::tour), Map.entry("point-lights", this::pointLights))
                    .filter(group -> only.isEmpty() || only.contains(group.getKey()))
                    .forEach(group -> group.getValue().run());
            }
            context.runOnClient(client -> PlatformRender.hideHud(client, false));
        }
    }

    /** Agrees to both of Mojang's downloads, as a player does, and waits until both are in use. */
    private void downloads() {
        context.runOnClient(client -> DownloadConsent.answer(true, true));
        Worlds.waitForClient(context, client -> MojangDownload.VISUALS.held() != null
                && MojangDownload.MATERIALS.held() != null && !MojangDownload.anyRunning()
                && Worlds.overlay(client) == null
                && client.getResourcePackRepository().getSelectedIds().contains(BLOCK_MATERIALS), PATIENCE,
            () -> "Bedrock's visuals and block materials were never in use.");
    }

    /**
     * The question about Mojang's files, and the progress screen part way through the block materials,
     * both over the picnic. The files were staged, so the downloads finished at once; the progress screen
     * is shown with the block materials' progress set to where a download on a fast line stands after
     * nine seconds, and set back after.
     */
    private void downloadScreens() {
        lookAt(6000, 4.5, 2.7, -4.0, -0.5, 1.4, 1.2);
        critters();
        context.runOnClient(client -> DownloadConsent.ask(null));
        context.waitForScreen(DownloadConsentScreen.class);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("download-consent");
        DownloadProgress done = MojangDownload.MATERIALS.progress();
        long total = MojangDownload.MATERIALS.size();
        long held = total * 42 / 100;
        setProgress(new DownloadProgress(DownloadProgress.Phase.DOWNLOADING, held, total, MATERIALS_SPEED, null,
            held, System.nanoTime()));
        context.runOnClient(client -> PlatformClient.setScreen(new DownloadProgressScreen(null)));
        context.waitForScreen(DownloadProgressScreen.class);
        context.waitTicks(20);
        save("download-progress");
        setProgress(done);
        context.runOnClient(client -> PlatformClient.setScreen(null));
        context.waitTicks(5);
    }

    /** The block materials' progress, which only the download itself sets. */
    private void setProgress(DownloadProgress progress) {
        context.runOnClient(client -> {
            try {
                Field field = MojangDownload.class.getDeclaredField("progress");
                field.setAccessible(true);
                field.set(MojangDownload.MATERIALS, progress);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
        });
    }

    /**
     * Chooses every installed add-on on for the world about to be made and plays them, as a player
     * switching them on in Create World does: the jar carries the showcase and the tour, which new
     * worlds leave off.
     */
    private void playEveryAddon() {
        context.runOnClient(client -> {
            WorldAddonList list = WorldAddonList.defaults(ActiveAddons.installed());
            for (ConvertedPack addon : ActiveAddons.installed().converted()) {
                list = list.with(addon.pack().manifest().uuid(), true);
            }
            WorldAddons.pending(list);
            AddonSession.play(list.resolve(ActiveAddons.installed()));
        });
        Worlds.waitForClient(context, client -> ActiveAddons.installed().converted().stream()
                .allMatch(addon -> ActiveAddons.isActive(addon.namespace())) && Worlds.overlay(client) == null,
            PATIENCE, () -> "The installed add-ons were never all played.");
    }

    /** Drops the showcase add-on onto the Add-Ons screen on the title screen, and installs it. */
    private void install() {
        Path archive = Path.of(System.getProperty("mcaddon.capture.drop"));
        context.runOnClient(client -> PlatformClient.setScreen(AddonsScreen.of(new TitleScreen())));
        context.waitForScreen(AddonsScreen.class);
        context.runOnClient(client -> PlatformClient.currentScreen().onFilesDrop(List.of(archive)));
        context.waitForScreen(AddonDropScreen.class);
        context.waitTicks(10);
        save("install-card");
        AddonRows.click(context, "Install 1 Add-On");
        Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof AddonDropScreen screen
                && screen.children().stream().anyMatch(widget -> widget instanceof AbstractWidget button
                    && button.getMessage().getString().equals("Done"))
                && Worlds.overlay(client) == null, PATIENCE,
            () -> "The showcase add-on never finished installing.");
        AddonRows.click(context, "Done");
        context.waitTicks(5);
        context.runOnClient(client -> PlatformClient.setScreen(new TitleScreen()));
    }

    /**
     * A picnic on the flattest natural ground of a plains near the one `locate` names, painted a cherry
     * grove and ringed with cherry trees grown on the ground where each stands, with the showcase's quilt
     * and toadstools. Only grass and flowers are cleared: no terrain is cut, so no wall shows.
     */
    private void picnic() {
        String said = Worlds.said(server, "locate biome minecraft:plains");
        Matcher found = LOCATED.matcher(said);
        Assert.that(found.find(), () -> "No plains: " + said);
        int locatedX = Integer.parseInt(found.group(1));
        int locatedZ = Integer.parseInt(found.group(2));
        int[] clearing = server.computeOnServer(minecraft -> flattest(minecraft.overworld(), locatedX, locatedZ));
        centreX = clearing[0];
        floor = clearing[1];
        centreZ = clearing[2];
        server.runCommand("tp @a " + centreX + " " + (floor + 30) + " " + centreZ);
        context.waitTicks(100);
        String across = "~-" + STAGE + " %s ~-" + STAGE + " ~" + STAGE + " %s ~" + STAGE;
        Stream.of("#minecraft:replaceable", "#minecraft:flowers").forEach(plant ->
            command("fill " + across.formatted("~-2", "~3") + " air replace " + plant));
        for (int x = -STAGE - 8; x <= STAGE + 8; x += 16) {
            for (int z = -STAGE - 8; z <= STAGE + 8; z += 16) {
                command("fillbiome ~" + x + " ~-8 ~" + z + " ~" + (x + 15) + " ~24 ~" + (z + 15)
                    + " minecraft:cherry_grove");
            }
        }
        for (int[] spot : TREES) {
            server.runOnServer(minecraft -> {
                ServerLevel level = minecraft.overworld();
                int ground = ground(level, centreX + spot[0], centreZ + spot[1], false);
                level.getRandom().setSeed(spot[0] * 31L + spot[1]);
                minecraft.getCommands().performPrefixedCommand(minecraft.createCommandSourceStack(),
                    "place feature minecraft:cherry " + (centreX + spot[0]) + " " + (ground + 1) + " "
                        + (centreZ + spot[1]));
            });
        }
        for (int dx = -STAGE + 2; dx <= STAGE - 2; dx++) {
            for (int dz = -STAGE + 2; dz <= STAGE - 2; dz++) {
                if ((Math.abs(dx) > 3 || Math.abs(dz) > 3)
                    && Math.floorMod(dx * 73856093 ^ dz * 19349663, 13) == 0) {
                    command("setblock ~" + dx + " ~1 ~" + dz + " pink_petals[flower_amount=4] keep");
                }
            }
        }
        command("fill ~-2 ~ ~-1 ~2 ~ ~2 bb:quilt");
        for (int[] spot : new int[][] {{-4, 5}, {4, 3}, {-5, -2}, {-3, 4}, {1, 6}, {-7, 7}}) {
            command("setblock ~" + spot[0] + " ~1 ~" + spot[1] + " bb:toadstool keep");
        }
        command("kill @e[type=!minecraft:player]");
        context.waitTicks(100);
        server.runCommand("kill @e[type=minecraft:item]");
    }

    /**
     * The middle of the flattest open plains within `SEARCH` blocks of the given column, as its x, the
     * height of its top grass block, and its z. The ground within `PICNIC` blocks has to be level
     * and open; around that a column is scored by the spread of the ground heights within `STAGE` blocks
     * of it, by how many of them are no open grass (a tree, a leaf canopy, water, stone), and by how far
     * the land to the west rises, so the sunset is in open sky.
     */
    private static int[] flattest(ServerLevel level, int x, int z) {
        int[] best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int dx = -SEARCH; dx <= SEARCH; dx += 8) {
            for (int dz = -SEARCH; dz <= SEARCH; dz += 8) {
                int middle = ground(level, x + dx, z + dz, true);
                if (middle == Integer.MIN_VALUE
                    || !level.getBiome(new BlockPos(x + dx, middle, z + dz)).is(Biomes.PLAINS)
                    || !level(level, x + dx, z + dz, middle)) {
                    continue;
                }
                int low = middle;
                int high = middle;
                int bare = 0;
                for (int sx = -STAGE; sx <= STAGE; sx += 4) {
                    for (int sz = -STAGE; sz <= STAGE; sz += 4) {
                        int around = ground(level, x + dx + sx, z + dz + sz, true);
                        if (around == Integer.MIN_VALUE) {
                            bare++;
                        } else {
                            low = Math.min(low, around);
                            high = Math.max(high, around);
                        }
                    }
                }
                int score = (high - low) * 8 + bare * 3;
                if (score < bestScore) {
                    score += westernRise(level, x + dx, z + dz, middle) * 4;
                }
                if (score < bestScore) {
                    bestScore = score;
                    best = new int[] {x + dx, middle, z + dz};
                }
            }
        }
        Assert.that(best != null, "No level plains near " + x + " " + z + ".");
        return best;
    }

    /** Whether the open ground within `PICNIC` blocks of the column stands at `height` everywhere. */
    private static boolean level(ServerLevel level, int x, int z, int height) {
        for (int sx = -PICNIC; sx <= PICNIC; sx += 2) {
            for (int sz = -PICNIC; sz <= PICNIC; sz += 2) {
                if (ground(level, x + sx, z + sz, true) != height) return false;
            }
        }
        return true;
    }

    /**
     * How far the land to the west rises over the horizon seen from `middle`, as the steepest rise
     * in blocks per hundred blocks: the sun sets due west, and a hill there hides it.
     */
    private static int westernRise(ServerLevel level, int x, int z, int middle) {
        return IntStream.rangeClosed(1, WEST_SAMPLES)
            .map(step -> {
                int distance = step * WEST_STEP;
                int top = level.getChunk((x - distance) >> 4, z >> 4)
                    .getHeight(Heightmap.Types.MOTION_BLOCKING, (x - distance) & 15, z & 15);
                return Math.max(0, top - middle) * 100 / distance;
            })
            .max()
            .orElse(0);
    }

    /**
     * Brings the meadow's ground in front of the camera to one level: a dent of one or two blocks is
     * filled and a single grass or dirt block standing one higher is taken off, so no hole or step
     * shows at the low angle it is shot from. Trees, water and anything deeper or higher stay.
     */
    private void level(ServerLevel world) {
        int surface = floor + 1;
        for (int x = centreX - 45; x <= centreX + 8; x++) {
            for (int z = centreZ - 15; z <= centreZ + 30; z++) {
                int top = world.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                BlockPos under = new BlockPos(x, top - 1, z);
                boolean soil = world.getBlockState(under).is(Blocks.GRASS_BLOCK)
                    || world.getBlockState(under).is(Blocks.DIRT);
                if (soil && top == surface + 1) {
                    world.setBlockAndUpdate(under, Blocks.AIR.defaultBlockState());
                    world.setBlockAndUpdate(under.below(), Blocks.GRASS_BLOCK.defaultBlockState());
                } else if (soil && top >= surface - 2 && top < surface) {
                    for (int y = top - 1; y < surface - 1; y++) {
                        world.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.DIRT.defaultBlockState());
                    }
                    world.setBlockAndUpdate(new BlockPos(x, surface - 1, z), Blocks.GRASS_BLOCK.defaultBlockState());
                }
            }
        }
    }

    /**
     * The height of the column's top block where that block is a grass block and, when `open` asks, no
     * leaves hang over it, else `Integer.MIN_VALUE`. A chunk's heightmap answers its top block itself,
     * where the level's answers the air over it. The chunk is generated first, since the level answers
     * the bottom of the world for one not loaded.
     */
    private static int ground(ServerLevel level, int x, int z, boolean open) {
        var chunk = level.getChunk(x >> 4, z >> 4);
        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15);
        boolean covered = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15) != top;
        return level.getBlockState(new BlockPos(x, top, z)).is(Blocks.GRASS_BLOCK) && !(open && covered)
            ? top : Integer.MIN_VALUE;
    }

    /**
     * Bedbugs of each colour on the quilt and lumen moths over it, summoned again before each picture
     * and then held where they stand by freezing the ticks, because the bedbugs wander off the quilt
     * and a pack's own goals move them even with no AI. A standing mob's body does not turn to the
     * yaw it is given, a pig's no more than a bedbug's, so the client's frozen bodies and heads are
     * turned to it. The old ones are discarded rather than killed, which would leave their death
     * smoke in the picture.
     */
    private void critters() {
        server.runCommand("tick unfreeze");
        server.runOnServer(minecraft -> StreamSupport
            .stream(minecraft.overworld().getAllEntities().spliterator(), false)
            .filter(entity -> SHOWCASE.equals(EntityType.getKey(entity.getType()).getNamespace()))
            .toList().forEach(Entity::discard));
        String[] colours = {"chestnut", "rose", "plum", "rose", "chestnut", "plum"};
        int[][] spots = {{-2, -1, 30}, {1, -1, 300}, {-1, 2, 120}, {2, 1, 250}, {-4, 2, 160}, {-4, -3, 250}};
        for (int i = 0; i < spots.length; i++) {
            server.runCommand("bedrock summon bb:bedbug " + (centreX + spots[i][0]) + ".5 " + (floor + 1) + " "
                + (centreZ + spots[i][1]) + ".5 " + spots[i][2] + " 0 bb:become_" + colours[i]);
        }
        for (double[] moth : new double[][] {{-1.5, 2.4, 2.5}, {-3.5, 2.8, -1.5}, {-0.5, 3.0, -0.5}}) {
            server.runCommand("summon bb:lumen_moth " + (centreX + moth[0]) + " " + (floor + 1 + moth[1]) + " "
                + (centreZ + moth[2]) + " {NoGravity:1b}");
        }
        server.runOnServer(minecraft -> Stream.of(spots).forEach(spot -> minecraft.overworld()
            .getEntities((Entity) null, new AABB(new BlockPos(centreX + spot[0], floor + 1, centreZ + spot[1])),
                entity -> SHOWCASE.equals(EntityType.getKey(entity.getType()).getNamespace()))
            .forEach(bedbug -> {
                bedbug.setYRot(spot[2]);
                bedbug.setYHeadRot(spot[2]);
                bedbug.setYBodyRot(spot[2]);
            })));
        context.waitTicks(4);
        server.runCommand("tick freeze");
        faceBodies();
    }

    /** Turns the client's frozen showcase mobs, body and head, to the yaw each was given. */
    private void faceBodies() {
        context.waitTicks(2);
        context.runOnClient(client -> client.level.entitiesForRendering().forEach(entity -> {
            if (entity instanceof LivingEntity critter
                && SHOWCASE.equals(EntityType.getKey(entity.getType()).getNamespace())) {
                critter.yBodyRot = critter.getYRot();
                critter.yBodyRotO = critter.getYRot();
                critter.setYHeadRot(critter.getYRot());
                critter.yHeadRotO = critter.getYRot();
            }
        }));
    }

    /**
     * The world pictures, taken as a spectator, who neither falls nor holds anything, with the display
     * hidden: the hero looking into the sunset, the mobs close up in the morning, the twinkle particle
     * over the toadstools at dusk, and the player's own view beside the overlook camera preset at noon.
     */
    private void scenes() {
        server.runCommand("gamemode spectator @a");
        context.runOnClient(client -> PlatformRender.hideHud(client, true));
        shootAt(12150, "hero", 5.5, 1.3, 1.0, -10.0, 2.2, -2.0);
        shootAt(2000, "mobs", 3.5, 1.4, -3.8, -0.8, 1.1, 1.0);


        shootAt(6000, "camera-own", 3.5, 1, -2.5, 0, 1.5, 0.5);
        server.runCommand("bedrock camera @a set bb:overlook pos " + (centreX - 5.5) + " " + (floor + 6.5) + " "
            + (centreZ - 6.5) + " facing " + (centreX + 1.0) + " " + (floor - 0.5) + " " + (centreZ + 0.5));
        context.waitTicks(120);
        critters();
        context.waitTicks(30);
        save("camera-preset");
        server.runCommand("bedrock camera @a clear");
        context.waitTicks(10);
    }

    /** The screens, over the picnic at noon. */
    private void screens() {
        server.runCommand("gamemode creative @a");
        lookAt(6000, 4.5, 2.7, -4.0, -0.5, 1.4, 1.2);
        critters();
        context.runOnClient(client -> PlatformClient.setScreen(AddonsScreen.of(null)));
        context.waitForScreen(AddonsScreen.class);
        context.waitTicks(10);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("addons-screen");
        context.runOnClient(client -> {
            AddonRow row = AddonRows.row(SHOWCASE);
            PlatformClient.currentScreen().children().stream()
                .filter(AbstractButton.class::isInstance)
                .map(AbstractButton.class::cast)
                .filter(button -> button.getClass().getSimpleName().equals("IconButton"))
                .filter(button -> button.getY() >= row.getY() && button.getY() < row.getY() + row.getHeight()
                    && button.getX() > row.getX())
                .min(Comparator.comparingInt(AbstractButton::getX))
                .orElseThrow(() -> new AssertionError("The showcase's row has no settings button."))
                .onPress(new MouseButtonInfo(0, 0));
        });
        context.waitForScreen(PackSettingsScreen.class);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("pack-settings");

        context.runOnClient(client -> PlatformClient.setScreen(null));
        context.waitTicks(5);

        context.runOnClient(client -> client.options.guiScale().set(3));
        server.runCommand("bedrock execute as @a run scriptevent bb:guide");
        context.waitForScreen(AddonFormScreen.class);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("form");
        context.runOnClient(client -> {
            PlatformClient.setScreen(null);
            client.options.guiScale().set(2);
        });
        context.waitTicks(5);

        lookAt(6000, 3.5, 1.0, -3.5, 0.0, 1.0, 0.5);
        critters();
        context.waitTicks(20);
        server.runCommand("bedrock execute as @a at @s run dialogue open @e[type=bb:bedbug,c=1] @s bb:picnic");
        context.waitForScreen(AddonFormScreen.class);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("dialogue");
        context.runOnClient(client -> PlatformClient.setScreen(null));
        context.waitTicks(5);
    }

    /** The creative inventory on the add-ons' own tab, over the cherry trees at the picnic's edge. */
    private void items() {
        lookAt(6000, 4.5, 2.7, -4.0, -0.5, 1.4, 1.2);
        List.of("bb:bug_net", "bb:honey_bun", "bb:lumen_jar", "bb:quilt_patch", "bb:quilt", "bb:toadstool",
            "bb:bedbug_spawn_egg", "bb:lumen_moth_spawn_egg").forEach(item -> server.runCommand("give @a " + item));
        context.runOnClient(client -> client.options.guiScale().set(3));
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitForScreen(CreativeModeInventoryScreen.class);
        context.runOnClient(client -> ((FabricCreativeModeInventoryScreen) PlatformClient.currentScreen())
            .setSelectedTab(BuiltInRegistries.CREATIVE_MODE_TAB.getValue(McAddon.id("addons"))));
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("items");
        context.runOnClient(client -> {
            PlatformClient.setScreen(null);
            client.options.guiScale().set(2);
        });
        context.waitTicks(5);
    }

    /**
     * The showcase's own biome painted over a flat plains clearing far from the picnic, wider than its
     * fog reaches, seen at golden hour into the low sun with one bedbug in front for scale: its grass
     * tint, its fog and its colour grade, the last off and on in the same frozen moment.
     */
    private void meadow() {
        server.runCommand("tick unfreeze");
        server.runCommand("gamemode spectator @a");
        context.runOnClient(client -> PlatformRender.hideHud(client, true));
        String said = Worlds.said(server, "execute positioned " + (centreX + FIELD_AWAY) + " " + floor + " "
            + centreZ + " run locate biome minecraft:plains");
        Matcher found = LOCATED.matcher(said);
        Assert.that(found.find(), () -> "No plains away from the picnic: " + said);
        int plainsX = Integer.parseInt(found.group(1));
        int plainsZ = Integer.parseInt(found.group(2));
        int[] field = server.computeOnServer(minecraft -> flattest(minecraft.overworld(), plainsX, plainsZ));
        centreX = field[0];
        floor = field[1];
        centreZ = field[2];
        server.runCommand("tp @a " + centreX + " " + (floor + 30) + " " + centreZ);
        context.waitTicks(100);
        for (int x = -MEADOW; x < MEADOW; x += 16) {
            for (int z = -MEADOW; z < MEADOW; z += 16) {
                command("fillbiome ~" + x + " ~-16 ~" + z + " ~" + (x + 15) + " ~40 ~" + (z + 15) + " bb:meadow");
            }
        }
        command("fill ~-6 ~1 ~-4 ~8 ~3 ~4 air replace #minecraft:replaceable");
        server.runOnServer(minecraft -> level(minecraft.overworld()));
        lookAt(12000, 7.0, 1.2, 0.5, -40.0, 0.4, 9.0);
        context.waitTicks(140);
        server.runCommand("kill @e[type=!minecraft:player]");
        server.runCommand("bedrock summon bb:bedbug " + (centreX + 3) + ".5 " + (floor + 1) + " " + centreZ
            + ".5 250 0 bb:become_rose");
        context.waitTicks(4);
        server.runCommand("tick freeze");
        faceBodies();
        context.waitTicks(20);
        save("biome");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, false));
        context.waitTicks(60);
        save("grading-off");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, true));
        context.waitTicks(60);
        save("grading-on");
        server.runCommand("tick unfreeze");
    }

    /**
     * The Vibrant Visuals Tour: its light shafts scene, which the tour's own script builds and moves the
     * player to, then the tour's menu over it.
     */
    private void tour() {
        // A flying spectator has no hand, so the guide book stays out of view, and sees wider than a walker.
        server.runCommand("gamemode spectator @a");
        context.runOnClient(client -> PlatformRender.hideHud(client, true));
        server.runCommand("bedrock execute as @a run scriptevent vvtour:go shafts");
        context.waitTicks(600);
        save("tour-scene");
        server.runCommand("bedrock execute as @a run scriptevent vvtour:menu");
        context.waitForScreen(AddonFormScreen.class);
        context.getInput().setCursorPos(640, 360);
        context.waitTicks(10);
        for (int i = 0; i < 40; i++) {
            context.getInput().scroll(-1);
            context.waitTick();
        }
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("tour-menu");
        context.runOnClient(client -> PlatformClient.setScreen(null));
    }

    /**
     * A closed sandstone room high over the world, lit only by candles on a low altar between two
     * posts a block in front of its back wall: once under Point Lights, where the candles' light
     * passes through the posts and lights the whole wall, and once under Point Lights+, where the
     * posts shade the wall and the floor beside them and the light spills between them. Candles shed
     * less block light than a lantern, so the shadows lose more of the light, and the second frame
     * keeps the first frame's exposure, so only the setting differs.
     */
    private void pointLights() {
        server.runCommand("tick unfreeze");
        server.runCommand("gamemode spectator @a");
        context.runOnClient(client -> PlatformRender.hideHud(client, true));
        centreZ += ROOM_AWAY;
        floor = ROOM_FLOOR;
        server.runCommand("tp @a " + centreX + " " + (floor + 3) + " " + centreZ);
        context.waitTicks(100);
        command("fill ~-7 ~ ~-2 ~8 ~7 ~9 smooth_sandstone");
        command("fill ~-6 ~ ~-1 ~7 ~ ~8 birch_planks");
        command("fill ~-6 ~7 ~-1 ~7 ~7 ~8 dark_oak_planks");
        command("fill ~-6 ~1 ~-1 ~7 ~6 ~8 air");
        command("fill ~-1 ~1 ~ ~-1 ~3 ~ deepslate_bricks");
        command("fill ~2 ~1 ~ ~2 ~3 ~ deepslate_bricks");
        command("fill ~ ~1 ~ ~1 ~1 ~ polished_deepslate");
        command("fill ~ ~2 ~ ~1 ~2 ~ candle[candles=2,lit=true]");
        server.runCommand("kill @e[type=!minecraft:player]");
        VibrantShaders.steadyLight = true;
        VibrantShaders.smokeless = true;
        context.runOnClient(client -> {
            BlockLightQuality.OPTION.set(BlockLightQuality.POINT_LIGHTS);
            client.particleEngine.clearParticles();
        });
        lookAt(18000, 1.0, 1.8, 3.8, 1.0, 1.3, -1.0);
        context.waitTicks(200);
        server.runCommand("tick freeze");
        context.waitTicks(20);
        save("point-lights");
        VibrantShaders.heldExposure = true;
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_SHADOWS));
        context.waitTicks(80);
        save("point-lights-plus");
        server.runCommand("tick unfreeze");
        VibrantShaders.heldExposure = false;
        VibrantShaders.steadyLight = false;
        VibrantShaders.smokeless = false;
        context.runOnClient(client -> BlockLightQuality.OPTION.set(BlockLightQuality.POINT_LIGHTS));
    }

    private void shootAt(int time, String name, double x, double y, double z, double atX, double atY, double atZ) {
        lookAt(time, x, y, z, atX, atY, atZ);
        context.waitTicks(140);
        critters();
        context.waitTicks(20);
        save(name);
    }

    private void lookAt(int time, double x, double y, double z, double atX, double atY, double atZ) {
        server.runCommand("time set " + time);
        server.runCommand("tp @a " + (centreX + x) + " " + (floor + y) + " " + (centreZ + z) + " facing "
            + (centreX + atX) + " " + (floor + atY) + " " + (centreZ + atZ));
        context.waitTicks(40);
    }

    /** A command whose `~` coordinates stand at the middle of the picnic's floor. */
    private void command(String line) {
        server.runCommand("execute positioned " + centreX + " " + floor + " " + centreZ + " run " + line);
    }

    /** The frame as the main target holds it, display and screen included. */
    private void save(String name) {
        Path file = out.resolve(name + ".png");
        AtomicBoolean written = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                image.writeToFile(file);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            written.set(true);
        }));
        context.waitFor(client -> written.get());
        System.out.println("SCREENSHOT " + file.getFileName());
    }
}
