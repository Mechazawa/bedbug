package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonDropScreen;
import at.ioexception.mcaddon.client.screen.AddonRow;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.client.screen.Card;
import at.ioexception.mcaddon.pack.Archives;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PendingUpdates;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.resource.AddonSet;
import at.ioexception.mcaddon.state.WorldAddonList;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.BuiltInRegistries;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Add-on files dropped onto the Add-Ons screen are read, confirmed and installed.
 *
 * In a single player world the second test add-on, a text file, a web page saved as an add-on, a
 * Bedrock world and a copy of the installed test add-on are dropped together. The first is offered for
 * install and the rest are refused, each for its own reason. Installed, the second add-on waits for
 * the world to close and is off in the world until the outcome's button writes it on in the world's
 * list. Once the world closes it is registered, its entity type with it, and the world opens again
 * playing it. While the world is open the waiting add-on has a row on the world's Add-Ons screen and
 * a second drop of it is refused as installed. On the title screen the newest of two later versions
 * of the test add-on is offered as an update, which waits in the queue for the next start, the other
 * is refused as dropped twice, and a second copy of the add-on just installed is refused.
 * The title screen's Add-Ons screen then names the broken files of the addons folder, and an open
 * row there removes its add-on, which is queued for the next start.
 */
public final class AddonDropClientGameTest implements FabricClientGameTest {
    private static final String SECOND = "tq";
    private static final UUID SECOND_UUID = UUID.fromString("69ad336a-08f9-460e-96cb-04f5fc523976");
    private static final int PATIENCE = 1200;
    /** The heading over the column and the buttons under it, which the column's window leaves out. */
    private static final int COLUMN_MARGIN = 32;
    private static final int NOTCHES = 100;

    @Override
    public void runTest(ClientGameTestContext context) {
        Served.waitForInstalled(context);
        AddonSet before = ActiveAddons.installed();
        Path game = FabricLoader.getInstance().getGameDir();
        Path files = game.resolve("dropped-files");
        Path second = game.resolve("addons-dropped").resolve("second-addon.mcaddon");
        Path testAddon = game.resolve("addons").resolve("test-addon.mcaddon");
        try {
            Files.createDirectories(files);
            Path notes = Files.writeString(files.resolve("notes.txt"), "Not an add-on.");
            Path empty = Files.writeString(files.resolve("empty.mcaddon"), "Not a zip.");
            Path bedrockWorld = Files.writeString(files.resolve("Survival.mcworld"), "A Bedrock world.");
            Path copy = Files.copy(testAddon, files.resolve("test-addon.mcaddon"));
            Path update = raised(testAddon, files.resolve("test-addon-next.mcaddon"), 9);
            Path between = raised(testAddon, files.resolve("test-addon-between.mcaddon"), 8);

            TestWorldSave save;
            try (TestSingleplayerContext world = context.worldBuilder().create()) {
                save = world.getWorldSave();
                Worlds.waitForChunks(world);
                drop(context, () -> AddonsScreen.of(null), List.of(second, notes, empty, bedrockWorld, copy));
                String asked = text(context);
                Assert.that(asked.contains("Second Test Add-On 1.0.0")
                        && asked.contains("Ready to install. No restart is needed."),
                    "The second add-on is not offered for install: " + asked);
                Assert.that(asked.contains("Cannot install: this is not an add-on."),
                    "A text file is not refused as no add-on: " + asked);
                Assert.that(asked.contains("empty.mcaddon is not a valid add-on file. Download it again."),
                    "An archive holding no pack is not refused: " + asked);
                Assert.that(asked.contains("Survival.mcworld is a Bedrock world, not an add-on."),
                    "A Bedrock world is not refused as one: " + asked);
                Assert.that(asked.contains("this add-on is installed already"),
                    "A copy of the installed test add-on is not refused: " + asked);
                colour(context, "Second Test Add-On 1.0.0", "Ready to install.", Card.GREEN);
                colour(context, "notes.txt", "Cannot install", Card.RED);
                Assert.that(context.computeOnClient(client ->
                        card("empty.mcaddon").getMessage().getString().indexOf("empty.mcaddon")
                            == card("empty.mcaddon").getMessage().getString().lastIndexOf("empty.mcaddon")),
                    "A refused card names its file twice.");
                screenshot(context, "confirm-in-world");

                install(context, "Install 1 Add-On");
                String outcome = text(context);
                Assert.that(outcome.contains("In this world, it stays off until you turn it on."),
                    "The outcome does not say the add-on is off in this world: " + outcome);
                Assert.that(Files.isRegularFile(game.resolve("addons").resolve("second-addon.mcaddon")),
                    "The second add-on was not copied into the addons folder.");
                Assert.that(!ActiveAddons.isActive(SECOND), "The second add-on was played in the open world.");
                colour(context, "Second Test Add-On 1.0.0", "You can use it in other worlds now.", Card.GREEN);
                Assert.that(context.computeOnClient(client -> {
                    Card card = card("Second Test Add-On 1.0.0");
                    AbstractWidget button = labelled("Turn on in this world");
                    return button.getY() > card.getY() && button.getY() + button.getHeight() < card.getY()
                        + card.getHeight();
                }), "The button turning the add-on on is not in its card.");
                AddonRows.clickInColumn(context, "Turn on in this world");
                Assert.that(WorldAddonList.read(save.getSaveDirectory()).orElseThrow().plays(SECOND_UUID),
                    "Turning the add-on on did not write it on in the world's list.");
                String turnedOn = text(context);
                Assert.that(turnedOn.contains("To use it now, open the pause menu") && !turnedOn.contains("stays off"),
                    "The card still says the add-on is off in this world after it was turned on: " + turnedOn);
                Assert.that(!AddonRows.shows(context, "Turn on in this world"),
                    "The button turning the add-on on stays after it was pressed.");
                screenshot(context, "outcome-in-world");
                AddonRows.click(context, "Done");
                context.waitForScreen(AddonsScreen.class);
                Assert.that(context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
                        .anyMatch(widget -> widget instanceof AddonRow row
                            && row.title().startsWith("Second Test Add-On 1.0.0"))),
                    "The world's Add-Ons screen has no row for the add-on waiting for the world to close.");

                context.runOnClient(client -> PlatformClient.currentScreen().onFilesDrop(List.of(second)));
                context.waitForScreen(AddonDropScreen.class);
                String again = text(context);
                Assert.that(again.contains("this add-on is installed already")
                        && again.contains("None of these files can be installed."),
                    "The add-on installed in this world is offered again: " + again);
                Assert.that(context.computeOnClient(client -> !labelled("Install 0 Add-Ons").active),
                    "Install is not greyed out with nothing to install.");
                AddonRows.click(context, "Cancel");
            }

            Worlds.waitForClient(context, client -> ActiveAddons.installed().converted().stream()
                    .anyMatch(one -> one.namespace().equals(SECOND)) && Worlds.overlay(client) == null, PATIENCE,
                () -> "The second add-on was not registered once the world closed.");
            Assert.that(BuiltInRegistries.ENTITY_TYPE.containsKey(Platform.id(SECOND, "hermit")),
                "The second add-on's entity type was not registered.");
            Assert.that(ActiveAddons.isActive(SECOND), "The second add-on is not played with no world open.");

            try (TestSingleplayerContext world = save.open()) {
                Worlds.waitForChunks(world);
                Assert.that(ActiveAddons.isActive(SECOND), "The world does not play the add-on its list turned on.");
            }
            Served.waitForInstalled(context);

            drop(context, () -> AddonsScreen.of(new TitleScreen()), List.of(between, update, second));
            screenshot(context, "confirm-title");
            scrollWhole(context);
            screenshot(context, "confirm-title-end");
            colour(context, "Test Add-On 9.0.0", "Updates version", Card.YELLOW);
            String asked = text(context);
            Assert.that(asked.contains("Updates version 1.0.0 to 9.0.0. Restart the game to finish."),
                "A newer version of the test add-on is not offered as an update: " + asked);
            Assert.that(asked.contains("this add-on is installed already"),
                "A second copy of the add-on just installed is not refused: " + asked);
            colour(context, "Test Add-On 8.0.0", "version 9.0.0 of this add-on is also among these files", Card.RED);
            Assert.that(context.computeOnClient(client -> labelled("Update 1 Add-On").active),
                "Install does not read Update when the one add-on it installs is an update.");
            Assert.that(asked.contains("Do you want to update these add-ons?"),
                "A drop installing only an update does not ask whether to update: " + asked);
            Assert.that(heading(context).equals("Update Add-Ons"),
                "A drop installing only an update is headed " + heading(context));
            install(context, "Update 1 Add-On");
            screenshot(context, "outcome-title");
            Assert.that(heading(context).equals("Update Add-Ons"),
                "The outcome of an update alone is headed " + heading(context));
            colour(context, "Test Add-On 9.0.0", "The update is ready. Restart the game to finish.", Card.YELLOW);
            Assert.that(text(context).contains("The update is ready. Restart the game to finish."),
                "The outcome does not say the update waits for the next start.");
            Assert.that(PendingUpdates.waiting(McAddonPaths.cache()).stream()
                    .map(waiting -> waiting.entry().getFileName().toString()).toList()
                    .equals(List.of("test-addon-next.mcaddon")),
                "The update does not wait in the queue for the next start, alone.");
            AddonRows.click(context, "Done");
            context.waitForScreen(AddonsScreen.class);
            Assert.that(context.computeOnClient(client -> AddonRows.row(SECOND) != null),
                "The Add-Ons screen has no row for the add-on just installed.");
            String listed = text(context);
            Assert.that(listed.contains("Broken Download.mcaddon is not a valid add-on file. Download it again."),
                "The Add-Ons screen does not name a web page saved as an add-on: " + listed);
            Assert.that(listed.contains("World.mcworld is a Bedrock world, not an add-on."),
                "The Add-Ons screen does not name a Bedrock world in the addons folder: " + listed);
            colour(context, "Broken Download.mcaddon", "Bedbug could not load these files.", Card.RED);
            colour(context, "Broken Download.mcaddon", "Folder: ", Card.GREY);
            Path home = Path.of(System.getProperty("user.home")).toAbsolutePath();
            if (game.toAbsolutePath().startsWith(home)) {
                Assert.that(listed.contains("Folder: ~/"),
                    "The Add-Ons screen does not write the home folder as ~: " + listed);
            }
            screenshot(context, "addons-title");
            showWhy(context);
            screenshot(context, "addons-title-end");
            remove(context);
            AddonRows.click(context, "Done");
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        } finally {
            restore(context, before, game);
        }
    }

    /**
     * The red line at the top of the list names how many files could not be loaded, and a click on it
     * brings the card telling why whole into the column, however far down the list it is.
     */
    private static void showWhy(ClientGameTestContext context) {
        Assert.that(!problemsCardWhole(context), "The card of files that could not load is in view before "
            + "the red line at the top is clicked, so the window is too tall to test the line.");
        AddonRows.click(context, "The addons folder has 2 problems. Show why");
        Assert.that(problemsCardWhole(context), "Clicking the red line at the top of the list did not bring "
            + "the card of files that could not load into view.");
    }

    private static boolean problemsCardWhole(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            Card problems = card("Broken Download.mcaddon");
            return problems.getY() >= COLUMN_MARGIN
                && problems.getY() + problems.getHeight() <= PlatformClient.currentScreen().height - COLUMN_MARGIN;
        });
    }

    private static String heading(ClientGameTestContext context) {
        return context.computeOnClient(client -> PlatformClient.currentScreen().getTitle().getString());
    }

    private static void remove(ClientGameTestContext context) {
        AddonRows.clickRowBody(context, SECOND);
        AddonRows.clickInColumn(context, "Remove");
        context.waitForScreen(ConfirmScreen.class);
        AddonRows.click(context, "Remove");
        context.waitForScreen(AddonsScreen.class);
        Assert.that(PendingUpdates.removing(McAddonPaths.cache(), "second-addon.mcaddon"),
            "Remove did not queue the add-on's entry for the next start.");
        Assert.that(AddonRows.warning(context, SECOND).contains("Removed the next time you start the game."),
            "The removed add-on's row does not say it goes at the next start.");
        Assert.that(!AddonRows.shows(context, "Remove"), "A removed add-on can be removed again.");
    }

    private static void drop(ClientGameTestContext context, Supplier<AddonsScreen> screen, List<Path> files) {
        context.runOnClient(client -> PlatformClient.setScreen(screen.get()));
        context.waitForScreen(AddonsScreen.class);
        context.runOnClient(client -> PlatformClient.currentScreen().onFilesDrop(files));
        context.waitForScreen(AddonDropScreen.class);
    }

    /** Presses Install and waits for the screen saying what became of each add-on. */
    private static void install(ClientGameTestContext context, String label) {
        AddonRows.click(context, label);
        Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof AddonDropScreen screen
                && screen.children().stream().anyMatch(widget -> widget instanceof AbstractWidget button
                    && button.getMessage().getString().equals("Done"))
                && Worlds.overlay(client) == null, PATIENCE,
            () -> "The install never said what became of the add-ons.");
    }

    /** Asserts the line holding `fragment` of the card holding `title` is drawn in `colour`. */
    private static void colour(ClientGameTestContext context, String title, String fragment, int colour) {
        int drawn = context.computeOnClient(client -> card(title).colourOf(fragment));
        Assert.that(drawn == colour, "The line \"" + fragment + "\" of " + title + " is drawn in "
            + Integer.toHexString(drawn) + ", not " + Integer.toHexString(colour) + ".");
    }

    /**
     * Turns the wheel down until the last card of the column stands whole in its window, the place
     * between the heading and the buttons under the column, which the wheel has to reach.
     */
    private static void scrollWhole(ClientGameTestContext context) {
        for (int notch = 0; notch < NOTCHES; notch++) {
            boolean whole = context.computeOnClient(client -> {
                Card last = PlatformClient.currentScreen().children().stream()
                    .filter(Card.class::isInstance).map(Card.class::cast)
                    .max(java.util.Comparator.comparingInt(Card::getY)).orElseThrow();
                return last.getY() >= COLUMN_MARGIN
                    && last.getY() + last.getHeight() <= PlatformClient.currentScreen().height - COLUMN_MARGIN;
            });
            if (whole) return;
            context.getInput().setCursorPos(context.computeOnClient(client -> client.getWindow().getWidth() / 2.0),
                context.computeOnClient(client -> client.getWindow().getHeight() / 2.0));
            context.getInput().scroll(-1);
            context.waitTick();
        }
        throw new AssertionError("The wheel never brought the column's last card whole into view.");
    }

    private static Card card(String title) {
        return PlatformClient.currentScreen().children().stream()
            .filter(Card.class::isInstance)
            .map(Card.class::cast)
            .filter(card -> card.getMessage().getString().contains(title))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No card for " + title + " on " + PlatformClient.currentScreen()));
    }

    private static AbstractWidget labelled(String label) {
        return PlatformClient.currentScreen().children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(AbstractWidget.class::cast)
            .filter(widget -> widget.getMessage().getString().equals(label))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No widget labelled " + label + "."));
    }

    /** Every line of the open screen, joined with spaces, which puts a wrapped sentence back together. */
    private static String text(ClientGameTestContext context) {
        return context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(widget -> ((AbstractWidget) widget).getMessage().getString())
            .collect(Collectors.joining(" ")));
    }

    /** The archive with every manifest's header version raised to `major`, a later release of the same add-on. */
    private static Path raised(Path archive, Path target, int major) throws IOException {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(archive));
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(target))) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                byte[] bytes = in.readAllBytes();
                if (entry.getName().endsWith("manifest.json")) {
                    JsonObject manifest = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                    JsonArray version = new JsonArray();
                    List.of(major, 0, 0).forEach(version::add);
                    manifest.getAsJsonObject("header").add("version", version);
                    bytes = manifest.toString().getBytes(StandardCharsets.UTF_8);
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(bytes);
                out.closeEntry();
            }
        }
        return target;
    }

    private static void screenshot(ClientGameTestContext context, String name) {
        Path file = FabricLoader.getInstance().getGameDir().resolve("drop-screenshots").resolve(name + ".png");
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

    /** Puts the installed set back, leaving the second add-on registered and dormant, and the files out. */
    private static void restore(ClientGameTestContext context, AddonSet before, Path game) {
        context.runOnClient(client -> {
            ActiveAddons.install(before);
            client.reloadResourcePacks();
        });
        try {
            Files.deleteIfExists(game.resolve("addons").resolve("second-addon.mcaddon"));
            Path pending = McAddonPaths.cache().resolve("pending");
            if (Files.exists(pending)) Archives.delete(pending);
            Path removing = McAddonPaths.cache().resolve("removing");
            if (Files.exists(removing)) Archives.delete(removing);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        context.waitFor(client -> Worlds.overlay(client) == null);
        context.runOnClient(client -> PlatformClient.setScreen(new TitleScreen()));
    }
}
