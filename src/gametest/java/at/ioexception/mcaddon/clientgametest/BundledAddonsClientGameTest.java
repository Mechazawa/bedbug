package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.util.LangText;
import at.ioexception.mcaddon.client.AddonSession;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.pack.BundledAddons;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PackDiscovery;
import at.ioexception.mcaddon.pack.PackOrder;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonPacks;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.fabric.impl.client.gametest.context.TestSingleplayerContextImpl;
import net.fabricmc.fabric.impl.client.gametest.util.ClientGameTestImpl;
import net.fabricmc.fabric.impl.client.gametest.world.TestWorldSaveImpl;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The add-ons the jar carries, installed by the same call the first start makes.
 *
 * A world made before the install keeps its list as it was and opens with no question asked. The
 * Bedbug Showcase and the Vibrant Visuals Tour then sit in `addons/` beside the test add-on, are
 * registered, and are not played on the title screen. Create World's Add-Ons screen lists both Off;
 * switching the Showcase On plays it, and the world made then has it on and the Tour off. The
 * installed set, the files and the install record are put back at the end, with the two add-ons
 * left registered and dormant.
 */
public final class BundledAddonsClientGameTest implements FabricClientGameTest {
    private static final String SHOWCASE = "bb";
    private static final String TOUR = "vvtour";
    private static final int MORE_TAB = 2;

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        AddonSet before = ActiveAddons.installed();
        Path record = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-bundled.json");
        Set<Path> earlier = entries(McAddonPaths.addons());
        try {
            TestWorldSave older;
            try (TestSingleplayerContext world = context.worldBuilder().create()) {
                older = world.getWorldSave();
                Worlds.waitForChunks(world);
            }
            Served.waitForInstalled(context);
            String olderList = list(older.getSaveDirectory());

            List<Path> added = install(context);
            Assert.that(added.stream().map(path -> path.getFileName().toString()).sorted().toList()
                    .equals(List.of("bedbug-showcase.mcaddon", "bedbug-vibrant-visuals-tour.mcaddon")),
                "The first start did not install both add-ons Bedbug carries: " + added);
            Assert.that(Files.isRegularFile(record), "The first start wrote no install record.");
            Assert.that(!ActiveAddons.isActive(SHOWCASE) && !ActiveAddons.isActive(TOUR),
                "An add-on Bedbug carries is played outside a world.");

            try (TestSingleplayerContext world = older.open()) {
                Worlds.waitForChunks(world);
                Assert.that(!ActiveAddons.isActive(SHOWCASE) && !ActiveAddons.isActive(TOUR),
                    "A world made before the install plays an add-on Bedbug carries.");
            }
            Served.waitForInstalled(context);
            Assert.that(olderList.equals(list(older.getSaveDirectory())),
                "Opening a world made before the install changed its add-on list.");

            Path save = createWith(context, SHOWCASE, world -> Assert.that(
                ActiveAddons.isActive(SHOWCASE) && !ActiveAddons.isActive(TOUR),
                "The new world does not play the Showcase alone of the add-ons Bedbug carries."));
            WorldAddonList made = WorldAddonList.read(save)
                .orElseThrow(() -> new AssertionError("The new world was given no add-on list."));
            Assert.that(made.plays(AddonRows.uuid(SHOWCASE)), "The new world's list has the Showcase off: " + made);
            Assert.that(made.turnsOff(AddonRows.uuid(TOUR)), "The new world names no Tour off: " + made);
        } finally {
            restore(context, before, earlier, record);
        }
    }

    /** Runs the first start's install, then registers what it put in `addons/` the way a dropped add-on is. */
    static List<Path> install(ClientGameTestContext context) {
        Set<Path> earlier = entries(McAddonPaths.addons());
        System.setProperty("mcaddon.bundled", "true");
        try {
            BundledAddons.install(McAddonPaths.addons(), McAddonPaths.cache());
        } finally {
            System.clearProperty("mcaddon.bundled");
        }
        List<Path> added = entries(McAddonPaths.addons()).stream().filter(path -> !earlier.contains(path))
            .sorted().toList();
        List<BedrockPack> packs = new ArrayList<>();
        List<LangText> problems = new ArrayList<>();
        added.forEach(path -> packs.addAll(PackDiscovery.read(path, path.getFileName().toString(), problems)));
        AddonSet converted = AddonPacks.convertBeside(ActiveAddons.installed(), PackOrder.sort(packs, problems));
        var registered = context.computeOnClient(client -> AddonSession.install(converted));
        Worlds.waitForClient(context, client -> registered.isDone(), Served.PATIENCE,
            () -> "The add-ons Bedbug carries were never registered.");
        Assert.that(!registered.isCompletedExceptionally(), "Registering the add-ons Bedbug carries failed.");
        Served.waitForInstalled(context);
        return added;
    }

    /**
     * Makes a world in Create World with one add-on Bedbug carries switched On, checks the open
     * world, and answers its folder.
     */
    static Path createWith(ClientGameTestContext context, String namespace, Consumer<TestSingleplayerContext> check) {
        context.runOnClient(client -> CreateWorldScreen.openFresh(client, () -> PlatformClient.setScreen(null)));
        context.waitForScreen(CreateWorldScreen.class);
        context.runOnClient(client -> ((TabNavigationBar) field(CreateWorldScreen.class, "tabNavigationBar",
            Worlds.screen(client))).selectTab(MORE_TAB, true));
        context.waitTick();
        context.clickScreenButton("mcaddon.addons.button");
        context.waitForScreen(AddonsScreen.class);
        Assert.that("Off".equals(AddonRows.state(context, SHOWCASE)), "Create World does not start the Showcase Off.");
        Assert.that("Off".equals(AddonRows.state(context, TOUR)), "Create World does not start the Tour Off.");
        Assert.that("On".equals(AddonRows.state(context, "tp")), "Create World does not start the test add-on On.");
        AddonRows.reveal(context, screen -> AddonRows.row(SHOWCASE));
        AddonRows.reveal(context, screen -> AddonRows.row(TOUR));
        screenshot(context, FabricLoader.getInstance().getGameDir().resolve("bundled-screenshots")
            .resolve("create-world-addons.png"));

        AddonRows.turn(context, namespace);
        Assert.that("On".equals(AddonRows.state(context, namespace)), "The switch did not turn " + namespace + " On.");
        context.clickScreenButton("gui.done");
        Worlds.waitForClient(context, client -> Worlds.overlay(client) == null
                && Worlds.screen(client) instanceof CreateWorldScreen screen
                && screen.getUiState().getSettings().dataConfiguration().dataPacks().getEnabled()
                    .contains("mcaddon/" + namespace),
            Served.PATIENCE, () -> "Create World never loaded its data packs again with " + namespace + ".");
        Assert.that(ActiveAddons.isActive(namespace), "Switching " + namespace + " On did not play it.");

        Path save = context.computeOnClient(client -> client.getLevelSource().getBaseDir()
            .resolve(((CreateWorldScreen) Worlds.screen(client)).getUiState().getTargetFolder()));
        context.clickScreenButton("selectWorld.create");
        ClientGameTestImpl.waitForWorldLoad(context);
        MinecraftServer server = context.computeOnClient(Minecraft::getSingleplayerServer);
        try (TestSingleplayerContext world = new TestSingleplayerContextImpl(context,
            new TestWorldSaveImpl(context, save), server)) {
            Worlds.waitForChunks(world);
            check.accept(world);
        }
        Served.waitForInstalled(context);
        return save;
    }

    /** Puts the installed set back and takes the two add-ons and the record out, leaving them registered. */
    static void restore(ClientGameTestContext context, AddonSet before, Set<Path> earlier, Path record) {
        context.runOnClient(client -> {
            ActiveAddons.install(before);
            client.reloadResourcePacks();
        });
        try {
            for (Path entry : entries(McAddonPaths.addons())) {
                if (!earlier.contains(entry)) Files.deleteIfExists(entry);
            }
            Files.deleteIfExists(record);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        Served.waitForInstalled(context);
    }

    private static String list(Path world) {
        try {
            Path file = world.resolve("data").resolve("mcaddon-addons.json");
            return Files.isRegularFile(file) ? Files.readString(file) : "";
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static Set<Path> entries(Path folder) {
        try (Stream<Path> listed = Files.list(folder)) {
            return Set.copyOf(listed.toList());
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static void screenshot(ClientGameTestContext context, Path file) {
        context.waitTicks(2);
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                Files.createDirectories(file.getParent());
                image.writeToFile(file);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }));
        context.waitTicks(2);
    }

    private static Object field(Class<?> owner, String name, Object instance) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(instance);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }
}
