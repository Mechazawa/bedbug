package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.download.DownloadConsent;
import at.ioexception.mcaddon.client.download.DownloadProgress;
import at.ioexception.mcaddon.client.download.MojangDownload;
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.client.screen.AddonDropScreen;
import at.ioexception.mcaddon.client.screen.AddonFormScreen;
import at.ioexception.mcaddon.client.screen.AddonReportScreen;
import at.ioexception.mcaddon.client.screen.AddonRow;
import at.ioexception.mcaddon.client.screen.DownloadConsentScreen;
import at.ioexception.mcaddon.client.screen.DownloadProgressScreen;
import at.ioexception.mcaddon.client.screen.PackSettingsScreen;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.report.Compatibility;
import net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.level.levelgen.Heightmap;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * The pictures of the README and the Modrinth gallery, written to `mcaddon.capture.out`, in a world made
 * from the seed `mcaddon.capture.seed`. `tools/screenshots/shoot.py` starts it through `runCapture`,
 * which adds it as the entrypoint of a mod of its own, so the client game test suite never runs it.
 *
 * The run starts with the test add-on installed and the showcase add-on not: the showcase add-on at
 * `mcaddon.capture.drop` is dropped onto the Add-Ons screen and installed the way a player installs it.
 * The download question is answered with yes to both, so the world after it is drawn with Bedrock's own
 * visuals and block materials, which the build staged, through the Bedbug Vibrant shader pack with every
 * Vibrant Visuals part on.
 */
public final class ScreenshotsClientGameTest implements FabricClientGameTest {
    private static final Pattern LOCATED = Pattern.compile("\\[(-?\\d+), [^,]+, (-?\\d+)]");
    private static final int PATIENCE = 1200;
    private static final String SHOWCASE = "bb";
    private static final String TEST_ADDON = "tp";
    /** How far the picnic's stage reaches from its middle, in blocks. */
    private static final int STAGE = 16;
    /** How far the showcase's biome is painted from the picnic's middle, in blocks. */
    private static final int MEADOW = 96;
    /** Where the cherry trees around the picnic stand, from its middle. */
    private static final int[][] TREES = {{-8, 6}, {7, 9}, {-11, -4}, {10, -7}, {1, 13}, {-4, -12}, {12, 3}};
    private static final String BLOCK_MATERIALS = "mcaddon/bedrock_block_materials";
    /** Bytes a second, as a download of the block materials ran on a fast line. */
    private static final double MATERIALS_SPEED = 9_600_000;

    private final Path out = Path.of(System.getProperty("mcaddon.capture.out"));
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
                Reflections.OPTION.set(Reflections.RAY_TRACED);
                client.options.renderDistance().set(16);
            });
            List.of("gamerule advance_weather false", "gamerule spawn_mobs false",
                "gamerule send_command_feedback false", "weather clear", "difficulty peaceful")
                .forEach(server::runCommand);
            picnic();
            Worlds.fabulous(context, false);
            try (VibrantShaders shaders = VibrantShaders.choose(context)) {
                scenes();
                screens();
                paperDoll();
                items();
                meadow();
            }
            context.runOnClient(client -> Platform.hideHud(client, false));
        }
        server();
    }

    /**
     * The question about Mojang's files, then the progress screen part way through the block materials.
     * The build staged both downloads into the cache, so they finish at once; the progress screen is shown
     * with the block materials' progress set to where a download on a fast line stands after nine seconds.
     */
    private void downloads() {
        context.runOnClient(client -> {
            DownloadConsent.forget();
            DownloadConsent.ask(new TitleScreen());
        });
        context.waitForScreen(DownloadConsentScreen.class);
        context.waitTicks(10);
        save("download-consent");
        context.runOnClient(client -> {
            DownloadConsent.answer(true, true);
            Platform.setScreen(new TitleScreen());
        });
        Worlds.waitForClient(context, client -> MojangDownload.VISUALS.held() != null
                && MojangDownload.MATERIALS.held() != null && Worlds.overlay(client) == null
                && !MojangDownload.anyRunning(), PATIENCE,
            () -> "Bedrock's visuals and block materials were never ready.");

        DownloadProgress done = MojangDownload.MATERIALS.progress();
        long total = MojangDownload.MATERIALS.size();
        long held = total * 42 / 100;
        long now = System.nanoTime();
        setProgress(new DownloadProgress(DownloadProgress.Phase.DOWNLOADING, held, total, MATERIALS_SPEED, null,
            held, now));
        context.runOnClient(client -> Platform.setScreen(new DownloadProgressScreen(new TitleScreen())));
        context.waitForScreen(DownloadProgressScreen.class);
        context.waitTicks(10);
        save("download-progress");
        setProgress(done);
        context.runOnClient(client -> Platform.setScreen(new TitleScreen()));
        Worlds.waitForClient(context, client -> Worlds.overlay(client) == null
                && client.getResourcePackRepository().getSelectedIds().contains(BLOCK_MATERIALS), PATIENCE,
            () -> "The block materials never entered the resources.");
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

    /** Drops the showcase add-on onto the Add-Ons screen on the title screen, and installs it. */
    private void install() {
        Path archive = Path.of(System.getProperty("mcaddon.capture.drop"));
        context.runOnClient(client -> Platform.setScreen(new AddonsScreen(new TitleScreen())));
        context.waitForScreen(AddonsScreen.class);
        context.runOnClient(client -> Platform.currentScreen().onFilesDrop(List.of(archive)));
        context.waitForScreen(AddonDropScreen.class);
        context.waitTicks(10);
        save("install-card");
        AddonRows.click(context, "Install");
        Worlds.waitForClient(context, client -> Platform.currentScreen() instanceof AddonDropScreen screen
                && screen.children().stream().anyMatch(widget -> widget instanceof AbstractWidget button
                    && button.getMessage().getString().equals("Done"))
                && Worlds.overlay(client) == null, PATIENCE,
            () -> "The showcase add-on never finished installing.");
        AddonRows.click(context, "Done");
        context.waitTicks(5);
        context.runOnClient(client -> Platform.setScreen(new TitleScreen()));
    }

    /**
     * A stage on the flat ground of a plains, painted a cherry grove and ringed with cherry trees, with
     * the showcase's quilt and toadstools.
     */
    private void picnic() {
        String said = Worlds.said(server, "locate biome minecraft:plains");
        Matcher found = LOCATED.matcher(said);
        Assert.that(found.find(), () -> "No plains: " + said);
        centreX = Integer.parseInt(found.group(1));
        centreZ = Integer.parseInt(found.group(2));
        server.runCommand("tp @a " + centreX + " 200 " + centreZ);
        floor = server.computeOnServer(minecraft -> minecraft.overworld().getChunk(centreX >> 4, centreZ >> 4)
            .getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, centreX & 15, centreZ & 15)) - 1;
        context.waitTicks(100);
        String across = "~-" + STAGE + " %s ~-" + STAGE + " ~" + STAGE + " %s ~" + STAGE;
        command("fill " + across.formatted("~-3", "~-1") + " dirt");
        command("fill " + across.formatted("~", "~") + " grass_block");
        command("fill " + across.formatted("~1", "~16") + " air");
        command("fillbiome " + across.formatted("~-4", "~20") + " minecraft:cherry_grove");
        for (int[] spot : TREES) {
            server.runOnServer(minecraft -> {
                minecraft.overworld().getRandom().setSeed(spot[0] * 31L + spot[1]);
                minecraft.getCommands().performPrefixedCommand(minecraft.createCommandSourceStack(),
                    "place feature minecraft:cherry " + (centreX + spot[0]) + " " + (floor + 1) + " "
                        + (centreZ + spot[1]));
            });
        }
        for (int dx = -STAGE + 2; dx <= STAGE - 2; dx++) {
            for (int dz = -STAGE + 2; dz <= STAGE - 2; dz++) {
                if (Math.abs(dx) > 3 || Math.abs(dz) > 3) {
                    if (Math.floorMod(dx * 73856093 ^ dz * 19349663, 13) == 0) {
                        command("setblock ~" + dx + " ~1 ~" + dz + " pink_petals[flower_amount=4]");
                    }
                }
            }
        }
        command("fill ~-2 ~ ~-1 ~2 ~ ~2 bb:quilt");
        for (int[] spot : new int[][] {{-4, 5}, {4, 3}, {-5, -2}, {-3, 4}, {1, 6}, {-7, 7}}) {
            command("setblock ~" + spot[0] + " ~1 ~" + spot[1] + " bb:toadstool");
        }
        command("kill @e[type=!minecraft:player]");
        context.waitTicks(40);
        context.waitTicks(60);
        server.runCommand("kill @e[type=minecraft:item]");
    }

    /**
     * Bedbugs of each colour on the quilt and lumen moths over it, summoned again before each picture,
     * because the bedbugs wander off the quilt. The old ones are discarded rather than killed, which
     * would leave their death smoke in the picture.
     */
    private void critters() {
        server.runOnServer(minecraft -> StreamSupport
            .stream(minecraft.overworld().getAllEntities().spliterator(), false)
            .filter(entity -> SHOWCASE.equals(EntityType.getKey(entity.getType()).getNamespace()))
            .toList().forEach(Entity::discard));
        String[] colours = {"chestnut", "rose", "plum", "rose", "chestnut", "plum"};
        int[][] spots = {{-2, -1, 30}, {1, -1, 300}, {-1, 2, 120}, {2, 1, 210}, {-4, 2, 160}, {3, 4, 250}};
        for (int i = 0; i < spots.length; i++) {
            server.runCommand("bedrock summon bb:bedbug " + (centreX + spots[i][0]) + ".5 " + (floor + 1) + " "
                + (centreZ + spots[i][1]) + ".5 " + spots[i][2] + " 0 bb:become_" + colours[i]);
        }
        for (double[] moth : new double[][] {{-1.5, 2.4, 2.5}, {2.5, 3.0, 3.0}, {1.0, 3.2, -0.5}}) {
            server.runCommand("summon bb:lumen_moth " + (centreX + moth[0]) + " " + (floor + 1 + moth[1]) + " "
                + (centreZ + moth[2]) + " {NoGravity:1b}");
        }
    }

    /**
     * The world pictures, taken as a spectator, who neither falls nor holds anything, with the display
     * hidden: the hero at sunset, the mobs in the morning, the
     * twinkle particle over the toadstools at dusk and the overlook camera preset at noon.
     */
    private void scenes() {
        server.runCommand("gamemode spectator @a");
        context.runOnClient(client -> Platform.hideHud(client, true));
        shootAt(10400, "hero", 4.5, 2.0, -4.0, -0.3, 1.8, 0.8);
        shootAt(1500, "mobs", -3.5, 2.4, -3.0, 0.5, 1.0, 1.0);

        lookAt(12600, -1.5, 1.8, -3.5, -4.0, 1.2, 2.5);
        context.waitTicks(120);
        critters();
        context.waitTicks(40);
        for (int[] spot : new int[][] {{-5, 1}, {-4, 4}, {-3, 4}}) {
            server.runCommand("bedrock particle bb:twinkle " + (centreX + spot[0]) + ".5 " + (floor + 1.6) + " "
                + (centreZ + spot[1]) + ".5");
        }
        context.waitTicks(25);
        save("particles");

        lookAt(6000, 3.5, 1, -2.5, 0, 1.5, 0.5);
        critters();
        server.runCommand("bedrock camera @a set bb:overlook pos " + (centreX - 6.5) + " " + (floor + 7) + " "
            + (centreZ - 7.5) + " facing " + (centreX + 1.0) + " " + (floor + 1) + " " + (centreZ + 0.5));
        context.waitTicks(200);
        save("camera-preset");
        server.runCommand("bedrock camera @a clear");
        context.waitTicks(10);
    }

    /** Bedrock's paper doll in the corner while the player sneaks, with the showcase's items in the hotbar. */
    private void paperDoll() {
        List<String> items = List.of("bug_net", "honey_bun 12", "lumen_jar 3", "quilt_patch 24", "quilt 64",
            "toadstool 16");
        for (int slot = 0; slot < items.size(); slot++) {
            server.runCommand("item replace entity @a hotbar." + slot + " with bb:" + items.get(slot));
        }
        lookAt(6000, 2.5, 1, -4.5, -0.5, 4.5, 3.5);
        critters();
        context.runOnClient(client -> {
            client.player.getInventory().setSelectedSlot(0);
            client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
            client.options.guiScale().set(3);
            PaperDoll.OPTION.set(true);
            Platform.hideHud(client, false);
        });
        context.getInput().holdShift();
        context.waitTicks(30);
        save("paper-doll");
        context.getInput().releaseShift();
        context.runOnClient(client -> client.options.guiScale().set(2));
        server.runCommand("clear @a");
    }

    /** The screens, over the picnic at noon. */
    private void screens() {
        server.runCommand("gamemode creative @a");
        lookAt(6000, 4.5, 2.7, -4.0, -0.5, 1.4, 1.2);
        critters();
        context.runOnClient(client -> Platform.setScreen(new AddonsScreen(null)));
        context.waitForScreen(AddonsScreen.class);
        context.waitTicks(10);
        AddonRows.clickRowBody(context, SHOWCASE);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("addons-screen");
        context.runOnClient(client -> {
            AddonRow row = AddonRows.row(SHOWCASE);
            Platform.currentScreen().children().stream()
                .filter(AbstractButton.class::isInstance)
                .map(AbstractButton.class::cast)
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

        context.runOnClient(client -> Platform.setScreen(new AddonReportScreen(null,
            Compatibility.of(AddonRows.installed(TEST_ADDON)))));
        context.waitForScreen(AddonReportScreen.class);
        context.waitTicks(20);
        save("compatibility");
        context.runOnClient(client -> Platform.setScreen(null));
        context.waitTicks(5);

        server.runCommand("bedrock execute as @a run scriptevent bb:guide");
        context.waitForScreen(AddonFormScreen.class);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("form");
        context.runOnClient(client -> Platform.setScreen(null));
        context.waitTicks(5);

        server.runCommand("summon tp:brute " + (centreX + 2.5) + " " + (floor + 1) + " " + (centreZ + 4.5)
            + " {NoAI:1b,Rotation:[200f,0f]}");
        lookAt(6000, 3.5, 1.0, -1.5, 2.5, 2.0, 4.5);
        context.waitTicks(20);
        server.runCommand("bedrock dialogue open @e[type=tp:brute,c=1] @a tp:greeting");
        context.waitForScreen(AddonFormScreen.class);
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("dialogue");
        context.runOnClient(client -> Platform.setScreen(null));
        server.runCommand("kill @e[type=tp:brute]");
        context.waitTicks(5);
    }

    /** The creative inventory on the add-ons' own tab, which lists the showcase's and the test add-on's items. */
    private void items() {
        lookAt(6000, 4.5, 2.7, -4.0, -0.5, 1.4, 1.2);
        context.runOnClient(client -> client.options.guiScale().set(3));
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitForScreen(CreativeModeInventoryScreen.class);
        context.runOnClient(client -> ((FabricCreativeModeInventoryScreen) Platform.currentScreen())
            .setSelectedTab(BuiltInRegistries.CREATIVE_MODE_TAB.getValue(McAddon.id("addons"))));
        context.getInput().setCursorPos(0, 0);
        context.waitTicks(20);
        save("items");
        context.runOnClient(client -> {
            Platform.setScreen(null);
            client.options.guiScale().set(2);
        });
        context.waitTicks(5);
    }

    /**
     * The showcase's own biome painted over the picnic and the land around it: its grass and leaf tints
     * and its fog, then the same view with its colour grade off and on.
     */
    private void meadow() {
        server.runCommand("gamemode spectator @a");
        context.runOnClient(client -> Platform.hideHud(client, true));
        for (int x = -MEADOW; x < MEADOW; x += 16) {
            for (int z = -MEADOW; z < MEADOW; z += 16) {
                command("fillbiome ~" + x + " ~-16 ~" + z + " ~" + (x + 15) + " ~40 ~" + (z + 15) + " bb:meadow");
            }
        }
        shootAt(5000, "biome", -14.0, 22.0, -14.0, 30.0, 4.0, 30.0);
        lookAt(5000, 6.0, 2.3, -5.0, -0.5, 1.9, 1.0);
        context.waitTicks(100);
        critters();
        context.waitTicks(40);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, false));
        context.waitTicks(60);
        save("grading-off");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, true));
        context.waitTicks(60);
        save("grading-on");
    }

    /**
     * A dedicated server holding the installed add-ons, joined over the network, with its Add-Ons
     * screen open: on a server the list is the server's.
     */
    private void server() {
        try (TestDedicatedServerContext dedicated = Worlds.server(context);
             var connection = dedicated.connect()) {
            dedicated.runCommand("time set 6000");
            context.waitTicks(100);
            context.runOnClient(client -> Platform.setScreen(new AddonsScreen(null)));
            context.waitForScreen(AddonsScreen.class);
            context.getInput().setCursorPos(0, 0);
            context.waitTicks(20);
            context.runOnClient(client -> Platform.toasts(client).clear());
            context.waitTicks(2);
            save("server-addons");
            context.runOnClient(client -> Platform.setScreen(null));
        }
    }

    private void shootAt(int time, String name, double x, double y, double z, double atX, double atY, double atZ) {
        lookAt(time, x, y, z, atX, atY, atZ);
        context.waitTicks(140);
        critters();
        context.waitTicks(40);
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
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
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
