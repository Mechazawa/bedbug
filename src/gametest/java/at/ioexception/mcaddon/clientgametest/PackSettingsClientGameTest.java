package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.ScriptClock;
import at.ioexception.mcaddon.client.screen.AddonOptionsScreen;
import at.ioexception.mcaddon.client.screen.AddonReportScreen;
import at.ioexception.mcaddon.client.screen.AddonRow;
import at.ioexception.mcaddon.client.screen.AddonsScreen;
import at.ioexception.mcaddon.client.screen.PackSettingsScreen;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.network.Channels;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformCommands;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.server.WorldPackSettings;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

/**
 * The add-on screen opens from the options screen Mod Menu shows and from the pause menu, lists the
 * test add-on with the behaviour pack's description over the resource pack's, which differs, and
 * opens its settings, drawn from both of its manifests.
 *
 * In a single player world the player owns the world, so the behaviour pack's toggle, slider and
 * dropdown are moved there with the pointer and the pack's script reads the new values back through
 * `World.getPackSettings` and hears each change through `packSettingChange`. The resource pack's
 * three are moved the same way and the client's own Molang reads them back on a `tp:gazed`, whose
 * `pre_animation` asks the three pack setting queries. On a dedicated server the same player, no
 * operator there, finds the world's controls greyed out and a change sent by hand refused, and
 * once made an operator changes one.
 */
public final class PackSettingsClientGameTest implements FabricClientGameTest {
    private static final String ADDON = "Test Add-On";
    private static final int PATIENCE = 200;
    private static final String IN_WORLD_HINT = "Changes apply the next time this world opens.";
    private static final String BEHAVIOUR_DESCRIPTION =
        "Behaviour half of the add-on the verify harness runs against.";
    private static final String RESOURCE_DESCRIPTION =
        "Resource half of the add-on the verify harness runs against.";

    /** The heading above the column and the Done button below it. */
    private static final int VIEW_MARGIN = 32;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            context.runOnClient(client -> PlatformClient.setScreen(new AddonOptionsScreen(null)));
            context.waitForScreen(AddonOptionsScreen.class);
            context.runOnClient(client -> nested(PlatformClient.currentScreen(),
                    net.minecraft.network.chat.Component.translatable("mcaddon.addons.button").getString())
                .onPress(new net.minecraft.client.input.MouseButtonInfo(0, 0)));
            context.waitForScreen(AddonsScreen.class);

            openFromThePauseMenu(context);
            Assert.that(shown(context).contains("How the sprite looks to you."),
                "Expected the resource pack's label resolved through its own texts, and found " + shown(context));

            changeTheWorlds(context, world.getServer());
            changeThePlayers(context, world);
        }

        try (TestDedicatedServerContext server = Worlds.server(context);
            var connection = server.connect()) {
            Worlds.waitForChunks(connection);
            refusedWithoutOperator(context, server);
        }
    }

    private static void openFromThePauseMenu(ClientGameTestContext context) {
        context.runOnClient(client -> PlatformClient.setScreen(new PauseScreen(true)));
        context.waitForScreen(PauseScreen.class);
        context.clickScreenButton("mcaddon.addons.button");
        context.waitForScreen(AddonsScreen.class);
        Assert.that(shown(context).stream().anyMatch(line -> line.startsWith(IN_WORLD_HINT)),
            "Expected the pause menu's Add-Ons screen to say when a switch applies, and found " + shown(context));
        collapsedRow(context);
        expandedRow(context);

        clickOnRow(context, "Compatibility");
        context.waitForScreen(AddonReportScreen.class);
        context.clickScreenButton("mcaddon.report.details.show");
        context.waitTicks(2);
        ScreenPictures.save(context, "report-details");
        Worlds.waitForClient(context, client -> shown(PlatformClient.currentScreen()).containsAll(List.of(
                "Behavior pack: " + ADDON + " 1.0.0", "Resource pack: " + ADDON + " 1.0.0", "Module: script 1.0.0"))
                && shown(PlatformClient.currentScreen()).contains("Textures, models and the controllers drawing them."),
            PATIENCE, () -> "Expected Show details to list both packs and their modules, and found "
                + shown(PlatformClient.currentScreen()));
        context.runOnClient(client -> PlatformClient.currentScreen().onClose());
        context.waitForScreen(AddonsScreen.class);
        ScreenPictures.save(context, "addons-pause");

        clickOnRow(context, "Settings");
        Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof PackSettingsScreen, PATIENCE,
            () -> "Expected Settings to open the add-on's settings, and found " + PlatformClient.currentScreen() + " "
                + shown(PlatformClient.currentScreen()));
        Worlds.waitForClient(context, client -> shown(PlatformClient.currentScreen()).contains("Ember glows: On")
                && widget(PlatformClient.currentScreen(), "Ember glows: On").active, PATIENCE,
            () -> "Expected the host's own world settings to be changeable, and found "
                + shown(PlatformClient.currentScreen()));
        Assert.that(shown(context).contains("For this world") && shown(context).contains("For you"),
            "Expected the settings headed by whom they are for, and found " + shown(context));
        ScreenPictures.save(context, "pack-settings");
    }

    private static AddonRow addonRow() {
        return widgets(PlatformClient.currentScreen()).stream()
            .filter(AddonRow.class::isInstance)
            .map(AddonRow.class::cast)
            .findFirst()
            .orElseThrow(() -> new AssertionError("No add-on row on " + PlatformClient.currentScreen()));
    }

    private static void collapsedRow(ClientGameTestContext context) {
        AddonRow row = context.computeOnClient(client -> addonRow());
        List<String> listed = shown(context);
        Assert.that(row.title().equals(ADDON + " 1.0.0") && row.state().equals("On") && !row.expanded()
                && row.details().isEmpty(),
            "Expected the add-on's row to show its name, version and that it is on, closed, and found " + listed);
        Assert.that(row.summary().endsWith("...") && BEHAVIOUR_DESCRIPTION.startsWith(row.summary().substring(
                0, row.summary().length() - 3)),
            "Expected one line of the behaviour pack's description cut short, and found " + row.summary());
        boolean registered = context.computeOnClient(client ->
            at.ioexception.mcaddon.client.render.MadeImages.pixels(row.icon()) != null);
        Assert.that(registered, "Expected the test add-on's own icon registered as a texture, and found " + row.icon());
        Assert.that(context.computeOnClient(client -> widget(PlatformClient.currentScreen(), "Settings").active),
            "Expected the add-on with settings to have its settings button on.");
    }

    private static void expandedRow(ClientGameTestContext context) {
        clickRow(context);
        Worlds.waitForClient(context, client -> addonRow().expanded(), PATIENCE,
            () -> "Expected a click on the row to open it, and found " + shown(PlatformClient.currentScreen()));
        List<String> listed = context.computeOnClient(client -> addonRow().details());
        String text = listed.stream().map(String::strip).collect(java.util.stream.Collectors.joining(" "));
        int behaviour = text.indexOf(BEHAVIOUR_DESCRIPTION);
        Assert.that(behaviour >= 0 && text.indexOf(RESOURCE_DESCRIPTION) > behaviour,
            "Expected the behaviour pack's description and then the resource pack's, which says something else,"
                + " and found " + listed);
        Assert.that(listed.contains("By Bedbug") && listed.contains("Contains: behavior pack, resource pack")
                && listed.stream().noneMatch(line -> line.contains("Module")),
            "Expected the open row to list the author and the kinds of pack, with no modules, and found " + listed);

        clickRow(context);
        Worlds.waitForClient(context, client -> !addonRow().expanded(), PATIENCE,
            () -> "Expected a second click to close the row, and found " + shown(PlatformClient.currentScreen()));
    }

    private static void clickRow(ClientGameTestContext context) {
        AddonRows.reveal(context, screen -> addonRow());
        double[] point = context.computeOnClient(client -> {
            AddonRow row = addonRow();
            int scale = client.getWindow().getGuiScale();
            return new double[] {(row.getX() + 100) * scale, (row.getY() + 8) * scale};
        });
        press(context, point);
    }

    private static void changeTheWorlds(ClientGameTestContext context, TestServerContext server) {
        click(context, "Ember glows: On");
        waitForShown(context, "Ember glows: Off");
        slide(context, "Ember heat: 5", 1, 8, 3);
        waitForShown(context, "Ember heat: 3");
        click(context, "Ember mood: Restless");
        waitForShown(context, "Ember mood: Calm");

        server.runCommand("bedrock execute as @a run scriptevent tp:pack_settings");
        Set<String> wanted = Set.of("tp:setting_read_ember_glows_false", "tp:setting_read_ember_heat_3",
            "tp:setting_read_ember_mood_calm", "tp:setting_heard_ember_glows_false",
            "tp:setting_heard_ember_heat_3", "tp:setting_heard_ember_mood_calm");
        Worlds.waitForServer(context, server, minecraft -> tags(minecraft).containsAll(wanted), PATIENCE,
            minecraft -> "Expected the pack's script to read and hear " + wanted + ", and found " + tags(minecraft));

        String saved = server.computeOnServer(minecraft ->
            String.valueOf(ServerSession.of(minecraft).state().section("packSettings")));
        Assert.that(saved.contains("\"tp:ember_heat\":3"),
            "Expected the world to keep its settings beside it, and found " + saved);
    }

    private static void changeThePlayers(ClientGameTestContext context, TestSingleplayerContext world) {
        click(context, "Sprite lit: Off");
        waitForShown(context, "Sprite lit: On");
        slide(context, "Sprite size: 2", 1, 4, 4);
        waitForShown(context, "Sprite size: 4");
        click(context, "Sprite hue: Red");
        waitForShown(context, "Sprite hue: Blue");

        world.getServer().runCommand("summon tp:gazed ~2 ~ ~2");
        AddonEntity gazed = Entities.waitForClient(context, "tp:gazed");
        String read = context.computeOnClient(client -> {
            ScriptClock clock = ScriptClock.of(gazed);
            clock.tick();
            return "lit " + clock.variable("lit") + ", size " + clock.variable("size") + ", blue "
                + clock.variable("blue") + ", heat " + clock.variable("heat");
        });
        Assert.that(read.equals("lit 1.0, size 4.0, blue 1.0, heat 3.0"),
            "Expected the client's Molang to read the player's resource pack settings and the world's, and found "
                + read);

        String kept = readConfig();
        Assert.that(kept.contains("\"tp:sprite_size\":4"),
            "Expected the player's settings kept in the client's configuration, and found " + kept);
    }

    private static void refusedWithoutOperator(ClientGameTestContext context, TestDedicatedServerContext server) {
        server.runOnServer(minecraft -> PlatformCommands.setOperator(minecraft, player(minecraft), false));
        context.runOnClient(client -> PlatformClient.setScreen(AddonsScreen.of(null)));
        context.waitForScreen(AddonsScreen.class);
        Assert.that(!shown(context).contains("Turn add-ons on or off for a world in Edit World.")
                && shown(context).stream().noneMatch(line -> line.startsWith(IN_WORLD_HINT))
                && !shown(context).contains("Reopen World") && !shown(context).contains("On"),
            "Expected the Add-Ons screen on a server to switch nothing and say nothing of switching, and found "
                + shown(context));
        clickOnRow(context, "Settings");
        Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof PackSettingsScreen, PATIENCE,
            () -> "Expected Settings to open the add-on's settings, and found " + PlatformClient.currentScreen() + " "
                + shown(PlatformClient.currentScreen()));
        Worlds.waitForClient(context, client -> shown(PlatformClient.currentScreen()).stream()
                .anyMatch(line -> line.startsWith("Only an operator or the owner of the world")), PATIENCE,
            () -> "Expected a player who is no operator told they cannot change the world's settings, and found "
                + shown(PlatformClient.currentScreen()));
        Assert.that(
            !context.computeOnClient(client -> widget(PlatformClient.currentScreen(), "Ember glows: On").active),
            "Expected the world's toggle greyed out for a player who is no operator.");

        context.runOnClient(client -> Channels.sendRequest(WorldPackSettings.KIND,
            "{\"name\":\"tp:ember_glows\",\"value\":false}"));
        context.waitTicks(20);
        server.runCommand("bedrock execute as @a run scriptevent tp:pack_settings");
        Worlds.waitForServer(context, server, minecraft -> tags(minecraft).contains("tp:setting_read_ember_glows_true")
                && !tags(minecraft).contains("tp:setting_heard_ember_glows_false"), PATIENCE,
            minecraft -> "Expected a change from a player who is no operator refused, and found " + tags(minecraft));

        server.runOnServer(minecraft -> PlatformCommands.setOperator(minecraft, player(minecraft), true));
        context.runOnClient(client -> PlatformClient.setScreen(AddonsScreen.of(null)));
        context.waitForScreen(AddonsScreen.class);
        clickOnRow(context, "Settings");
        Worlds.waitForClient(context, client -> PlatformClient.currentScreen() instanceof PackSettingsScreen, PATIENCE,
            () -> "Expected Settings to open the add-on's settings, and found " + PlatformClient.currentScreen() + " "
                + shown(PlatformClient.currentScreen()));
        Worlds.waitForClient(context, client -> widget(PlatformClient.currentScreen(), "Ember glows: On").active,
            PATIENCE,
            () -> "Expected an operator able to change the world's settings, and found "
                + shown(PlatformClient.currentScreen()));
        click(context, "Ember glows: On");
        Worlds.waitForServer(context, server,
            minecraft -> tags(minecraft).contains("tp:setting_heard_ember_glows_false"), PATIENCE,
            minecraft -> "Expected an operator's change taken, and found " + tags(minecraft));
        // The run directory's ops.json outlives the server, so later tests would meet an operator.
        server.runOnServer(minecraft -> PlatformCommands.setOperator(minecraft, player(minecraft), false));
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0);
    }

    private static Set<String> tags(MinecraftServer server) {
        return player(server).entityTags();
    }

    private static String readConfig() {
        try {
            return Files.readString(FabricLoader.getInstance().getConfigDir().resolve("mcaddon-pack-settings.json"));
        } catch (IOException missing) {
            return "nothing, " + missing;
        }
    }

    private static void waitForShown(ClientGameTestContext context, String label) {
        Worlds.waitForClient(context, client -> shown(PlatformClient.currentScreen()).contains(label), PATIENCE,
            () -> "Expected " + label + " on the settings screen, and found " + shown(PlatformClient.currentScreen()));
    }

    /** A button anywhere among the screen's widgets, a row of an options list included. */
    private static Button nested(net.minecraft.client.gui.components.events.ContainerEventHandler parent,
        String label) {
        return everything(parent)
            .filter(Button.class::isInstance)
            .map(Button.class::cast)
            .filter(button -> button.getMessage().getString().equals(label))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No button labelled " + label + " on " + parent));
    }

    private static java.util.stream.Stream<net.minecraft.client.gui.components.events.GuiEventListener> everything(
        net.minecraft.client.gui.components.events.ContainerEventHandler parent) {
        return parent.children().stream().flatMap(child ->
            child instanceof net.minecraft.client.gui.components.events.ContainerEventHandler inner
                ? java.util.stream.Stream.concat(java.util.stream.Stream.of(child), everything(inner))
                : java.util.stream.Stream.of(child));
    }

    /** A click with the pointer on the button labelled `label` laid over the test add-on's row. */
    private static void clickOnRow(ClientGameTestContext context, String label) {
        AddonRows.reveal(context, screen -> addonRow());
        double[] point = context.computeOnClient(client -> {
            AddonRow row = widgets(PlatformClient.currentScreen()).stream()
                .filter(AddonRow.class::isInstance)
                .map(AddonRow.class::cast)
                .filter(one -> one.title().equals(ADDON + " 1.0.0"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No row for " + ADDON + " on " + PlatformClient.currentScreen()));
            AbstractWidget button = widgets(PlatformClient.currentScreen()).stream()
                .filter(widget -> widget.getMessage().getString().equals(label))
                .filter(widget -> widget.getY() >= row.getY() && widget.getY() < row.getY() + row.getHeight())
                .findFirst()
                .orElseThrow(() -> new AssertionError("No " + label + " button on the row of " + ADDON));
            int scale = client.getWindow().getGuiScale();
            return new double[] {(button.getX() + button.getWidth() / 2.0) * scale,
                (button.getY() + button.getHeight() / 2.0) * scale};
        });
        press(context, point);
    }

    /**
     * A press of the left button with the pointer at `point`, in window pixels. The game hands a click
     * to no screen while an overlay is drawn, and the reload a join's add-ons ask for leaves its overlay
     * fading over the world for a while after the world has opened.
     */
    private static void press(ClientGameTestContext context, double[] point) {
        Worlds.waitForClient(context, client -> Worlds.overlay(client) == null, PATIENCE,
            () -> "Expected the resource reload's overlay gone before a click.");
        context.getInput().setCursorPos(point[0], point[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
    }

    /** A click with the pointer in the middle of the widget, which reaches it only while it is shown. */
    private static void click(ClientGameTestContext context, String label) {
        pointAndPress(context, label, 0.5);
    }

    /** A click on a slider where `value` lies between `low` and `high`. */
    private static void slide(ClientGameTestContext context, String label, double low, double high, double value) {
        pointAndPress(context, label, (value - low) / (high - low));
    }

    private static void pointAndPress(ClientGameTestContext context, String label, double along) {
        bringIntoView(context, label);
        double[] point = context.computeOnClient(client -> {
            AbstractWidget widget = widget(PlatformClient.currentScreen(), label);
            int inset = widget instanceof AbstractSliderButton ? 4 : 0;
            int scale = client.getWindow().getGuiScale();
            return new double[] {(widget.getX() + inset + along * (widget.getWidth() - 2 * inset)) * scale,
                (widget.getY() + widget.getHeight() / 2.0) * scale};
        });
        press(context, point);
    }

    /** Turns the wheel until the widget lies wholly between the heading and the Done button. */
    private static void bringIntoView(ClientGameTestContext context, String label) {
        for (int notch = 0; notch < PATIENCE; notch++) {
            int off = context.computeOnClient(client -> {
                Screen screen = PlatformClient.currentScreen();
                AbstractWidget widget = widget(screen, label);
                if (widget.getY() < VIEW_MARGIN) return 1;
                return widget.getY() + widget.getHeight() > screen.height - VIEW_MARGIN ? -1 : 0;
            });
            if (off == 0) return;
            context.getInput().scroll(off);
            context.waitTick();
        }
        throw new AssertionError("The wheel never brought " + label + " into view.");
    }

    private static AbstractWidget widget(Screen screen, String label) {
        return widgets(screen).stream()
            .filter(widget -> widget.getMessage().getString().equals(label))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No widget labelled " + label + " in " + shown(screen)));
    }

    private static List<AbstractWidget> widgets(Screen screen) {
        return screen == null ? List.of() : screen.children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(AbstractWidget.class::cast)
            .toList();
    }

    private static List<String> shown(ClientGameTestContext context) {
        return context.computeOnClient(client -> shown(PlatformClient.currentScreen()));
    }

    private static List<String> shown(Screen screen) {
        return widgets(screen).stream().map(widget -> widget.getMessage().getString()).toList();
    }
}
