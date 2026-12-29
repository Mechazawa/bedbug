package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonReportScreen;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.report.Compatibility;
import at.ioexception.mcaddon.report.Verdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;

/**
 * The Compatibility screen says first whether an add-on works. An add-on with nothing to report shows
 * the verdict and what it adds alone. `/mcaddon report` typed by a player opens the screen the server built, and the
 * raw names wait behind Show details, which scrolls them into the upper half of the screen.
 */
public final class CompatibilityClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        clean(context);
        try (TestSingleplayerContext world = context.worldBuilder()
            .adjustSettings(ui -> ui.setAllowCommands(true)).create()) {
            Worlds.waitForChunks(world);
            typed(context);
        }
    }

    /** A report with nothing in it, sent the way a server sends one, shows the verdict and nothing else. */
    private static void clean(ClientGameTestContext context) {
        Compatibility clean = new Compatibility("Clean Add-On 1.0.0",
            new Verdict.Facts(true, 0, null, 0, true, false).verdict(), List.of(), List.of(), List.of(),
            new Compatibility.Contents(1, 1, 1, 1, false));
        context.runOnClient(client -> PlatformClient.setScreen(
            new AddonReportScreen(null, Compatibility.decode(clean.encode()))));
        context.waitForScreen(AddonReportScreen.class);
        List<String> shown = context.computeOnClient(client -> shown(PlatformClient.currentScreen()));
        Assert.that(shown.equals(List.of("Clean Add-On 1.0.0 Compatibility",
                "Works. Adds 1 mob, 1 item, 1 block and 1 sound.", "Done")),
            "A clean add-on's report shows more than its verdict and contents: " + shown);
        ScreenPictures.save(context, "report-clean");
        context.runOnClient(client -> PlatformClient.currentScreen().onClose());
    }

    /** `/mcaddon report tp` opens the test pack's report, built where its script runs. */
    private static void typed(ClientGameTestContext context) {
        context.runOnClient(client -> client.player.connection.sendCommand("mcaddon report tp"));
        Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof AddonReportScreen, PATIENCE,
            () -> "/mcaddon report tp opened no report, and the screen is " + PlatformClient.currentScreen());

        Compatibility expected = context.computeOnClient(client ->
            Compatibility.of(testPack(), ActiveAddons.active(), client.getSingleplayerServer()));
        Compatibility opened = context.computeOnClient(client ->
            ((AddonReportScreen) PlatformClient.currentScreen()).report());
        Assert.that(opened.name().equals("Test Add-On 1.0.0")
                && opened.verdict().english().equals(expected.verdict().english()),
            () -> "The report opened reads \"" + opened.name() + ": " + opened.verdict().english()
                + "\", where the test pack's own reads \"" + expected.verdict().english() + "\".");

        List<String> shown = context.computeOnClient(client -> shown(PlatformClient.currentScreen()));
        Assert.that(shown.get(1).startsWith(opened.verdict().english()),
            "The verdict does not open the card under the title: " + shown);
        Assert.that(shown.contains("Looks"), "The test pack's report has no Looks heading: " + shown);
        ScreenPictures.save(context, "report-test-pack");
        Assert.that(shown.contains("Show details") && shown.stream().noneMatch(line -> line.contains("x1")),
            "The raw names are shown before Show details is pressed: " + shown);

        context.clickScreenButton("mcaddon.report.details.show");
        Worlds.waitForClient(context, client -> shown(PlatformClient.currentScreen()).stream()
                .anyMatch(line -> line.contains("block trait minecraft:connection")), PATIENCE,
            () -> "Show details does not list the raw names: " + shown(PlatformClient.currentScreen()));
        String first = opened.details().getFirst().substring(0, Math.min(20, opened.details().getFirst().length()));
        int[] place = context.computeOnClient(client -> {
            Screen screen = PlatformClient.currentScreen();
            int top = screen.children().stream().filter(AbstractWidget.class::isInstance)
                .map(AbstractWidget.class::cast)
                .filter(widget -> widget.getMessage().getString().startsWith(first)).mapToInt(AbstractWidget::getY)
                .findFirst().orElse(-1);
            return new int[] {top, screen.height};
        });
        Assert.that(place[0] >= 0 && place[0] < place[1] / 2,
            "Show details left the first detail line out of view, at y " + place[0] + " of " + place[1] + ".");
        context.runOnClient(client -> PlatformClient.currentScreen().onClose());
    }

    private static ConvertedPack testPack() {
        return ActiveAddons.loaded().stream().filter(addon -> "tp".equals(addon.namespace())).findFirst()
            .orElseThrow(() -> new AssertionError("The test pack is not loaded."));
    }

    private static List<String> shown(Screen screen) {
        return screen == null ? List.of() : screen.children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(widget -> ((AbstractWidget) widget).getMessage().getString())
            .toList();
    }
}
