package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonFormScreen;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetTooltipHolder;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.util.List;

/**
 * The test add-on's handbook is a 2.x `CustomForm` whose pages are turned by buttons setting
 * observables. Turning a page has to leave the same screen open and redraw it with the other page,
 * and the promise the pack waits on has to settle only when a handler closes the form.
 *
 * The test add-on's ledger is a form taller than a small window. Its last buttons start out of
 * sight; the wheel has to scroll them into view where a click with the pointer lands on them, and a
 * redraw the pack sends while the form shows has to leave it scrolled where it was.
 *
 * The test add-on's hint forms carry tooltips and descriptions on their controls, which have to
 * reach the Java widgets as their tooltips. A modal form naming no submit button gets Bedrock's.
 *
 * The test add-on's icon form names a picture beside each button the ways a pack writes one. The
 * pack's own image is drawn in the square left of its button, a vanilla item's and a vanilla
 * block's icon too, and a button naming no picture spans the column. The form lies on a panel
 * centred on the screen, its title centred in the panel's header and its column inside the panel.
 */
public final class FormClientGameTest implements FabricClientGameTest {
    private static final String FIRST_PAGE = "The first page tells of embers.";
    private static final String SECOND_PAGE = "The second page tells of sprites.";
    private static final String TALLY = "Tally";
    private static final String SIGN = "Sign the ledger";

    /** Small enough at any scale the game picks that forty lines of text do not fit. */
    private static final int SMALL_WIDTH = 640;
    private static final int SMALL_HEIGHT = 360;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            world.getServer().runCommand("bedrock execute as @a run scriptevent tp:handbook");

            context.waitForScreen(AddonFormScreen.class);
            Screen handbook = context.computeOnClient(client -> PlatformClient.currentScreen());
            List<String> firstShown = shown(context);
            expect(firstShown.contains("Handbook, page 1 of 2"), "the first page's heading", firstShown);
            expect(firstShown.contains(FIRST_PAGE), "the first page's text", firstShown);
            expect(!firstShown.contains(SECOND_PAGE), "no text from the second page", firstShown);

            context.clickScreenButton("Next page");
            context.waitFor(client -> shown(PlatformClient.currentScreen()).contains(SECOND_PAGE));
            List<String> secondShown = shown(context);
            expect(context.computeOnClient(client -> PlatformClient.currentScreen()) == handbook,
                "the same screen after a page turn", secondShown);
            expect(secondShown.contains("Handbook, page 2 of 2"), "the second page's heading", secondShown);
            expect(!secondShown.contains(FIRST_PAGE), "no text from the first page", secondShown);
            expect(world.getServer().computeOnServer(server -> tagged(server, "tp:handbook_").isEmpty()),
                "the form's promise still waiting while it shows", secondShown);

            context.clickScreenButton("Put the book away");
            context.waitForScreen(null);
            waitForTag(context, world, "tp:handbook_ServerClosed");

            // The close button is the player closing the form rather than the pack.
            world.getServer().runCommand("bedrock execute as @a run scriptevent tp:handbook");
            context.waitForScreen(AddonFormScreen.class);
            context.clickScreenButton("Close");
            context.waitForScreen(null);
            waitForTag(context, world, "tp:handbook_ClientClosed");

            readTheLedger(context, world);
            readTheHints(context, world);
            seeTheIcons(context, world);
        }
    }

    private static void readTheHints(ClientGameTestContext context, TestSingleplayerContext world) {
        openHints(context, world, "modal");
        expect(hover(context, "Lamp: OFF").equals("Lights the lamp"), "the toggle's tooltip", shown(context));
        expect(hover(context, "Colour: Red").equals("Picks a colour"), "the dropdown's tooltip as a RawMessage",
            shown(context));
        expect(hover(context, "Volume: 0").equals("How loud"), "the slider's tooltip", shown(context));
        expect(hover(context, "Name").equals("What to call it"), "the text field's tooltip", shown(context));
        expect(hover(context, "Submit").isEmpty(), "no tooltip on a widget with none", shown(context));
        context.clickScreenButton("Submit");
        context.waitForScreen(null);

        openHints(context, world, "message");
        expect(hover(context, "Yes").equals("Agrees"), "the first button's tooltip", shown(context));
        expect(hover(context, "No").equals("Declines"), "the second button's tooltip", shown(context));
        context.clickScreenButton("No");
        context.waitForScreen(null);

        openHints(context, world, "box");
        expect(hover(context, "Keep").equals("Keeps it"), "the first option button's tooltip", shown(context));
        expect(hover(context, "Drop").equals("Drops it"), "the second option button's tooltip", shown(context));
        expect(hover(context, "Later").equals("Asks again"), "the third option button's tooltip as a RawMessage",
            shown(context));
        context.clickScreenButton("Later");
        context.waitForScreen(null);

        openHints(context, world, "custom");
        expect(hover(context, "Echo: OFF").equals("Repeats sounds"), "the toggle's description", shown(context));
        expect(hover(context, "Shape: Round").equals("Pick a shape\nHas no corners"),
            "the dropdown's description and its item's", shown(context));
        expect(hover(context, "Apply").equals("Keeps the shape"), "the button's tooltip", shown(context));
        context.clickScreenButton("Shape: Round");
        context.waitFor(client ->
            hoverOn(PlatformClient.currentScreen(), "Shape: Square").endsWith("Has four corners"));
        context.clickScreenButton("Close");
        context.waitForScreen(null);
    }

    private static void seeTheIcons(ClientGameTestContext context, TestSingleplayerContext world) {
        String berry = context.computeOnClient(client ->
            String.valueOf(ActiveAddons.active().texture("textures/items/berry")));
        long apples = Drawn.times(Drawn.item(Platform.id("minecraft", "apple")).toString());
        long sponges = Drawn.times(Drawn.item(Platform.id("minecraft", "sponge")).toString());
        context.runOnClient(client -> Drawn.clearTexts());
        world.getServer().runCommand("bedrock execute as @a run scriptevent tp:icons");
        context.waitForScreen(AddonFormScreen.class);
        context.waitTicks(3);
        expect(Drawn.drewText("Two lines") && Drawn.drewText("on a second line"),
            "both lines of a two line button drawn", shown(context));

        expect("20x20".equals(Drawn.lastSize(berry)), "the pack's berry drawn as a 20 pixel icon, not "
            + Drawn.lastSize(berry), shown(context));
        expect(Drawn.times(Drawn.item(Platform.id("minecraft", "apple")).toString()) > apples,
            "the apple's item icon drawn for textures/items/apple", shown(context));
        expect(Drawn.times(Drawn.item(Platform.id("minecraft", "sponge")).toString()) > sponges,
            "the sponge's item icon drawn for textures/blocks/sponge", shown(context));

        context.runOnClient(client -> {
            AddonFormScreen form = (AddonFormScreen) PlatformClient.currentScreen();
            ScreenRectangle panel = form.panel();
            ScreenRectangle window = form.window();
            List<String> shown = shown(form);
            expect(panel.left() >= 0 && panel.right() <= form.width && panel.top() >= 0
                && panel.bottom() <= form.height, "the panel " + panel + " on the screen", shown);
            expect(Math.abs(panel.left() - (form.width - panel.right())) <= 1, "the panel " + panel
                + " centred across a screen " + form.width + " wide", shown);
            expect(panel.left() < window.left() && window.right() < panel.right() && panel.top() < window.top()
                && window.bottom() < panel.bottom(), "the column " + window + " inside the panel " + panel, shown);

            expect(window.left() - panel.left() == panel.right() - window.right(), "equal insets left "
                + (window.left() - panel.left()) + " and right " + (panel.right() - window.right())
                + " for a form that does not scroll", shown);

            AbstractWidget title = form.children().stream()
                .filter(StringWidget.class::isInstance).map(AbstractWidget.class::cast)
                .filter(widget -> widget.getMessage().getString().equals("Icons")).findFirst().orElseThrow();
            int middle = title.getX() + title.getWidth() / 2;
            expect(Math.abs(middle - (panel.left() + panel.right()) / 2) <= 1 && title.getY() > panel.top()
                && title.getY() + title.getHeight() <= window.top(), "the title centred in the header", shown);

            int indent = AddonFormScreen.ICON_SQUARE;
            for (String pictured : List.of("Berry", "Apple", "Sponge", "Far away")) {
                AbstractWidget button = widget(form, pictured);
                expect(button.getX() == window.left() + indent && button.getX() + button.getWidth() == window.right(),
                    "the button " + pictured + " right of its icon's square", shown);
            }
            AbstractWidget plain = widget(form, "Plain");
            expect(plain.getX() == window.left() && plain.getWidth() == window.width(),
                "a button with no icon across the column", shown);
            AbstractWidget twoLines = widget(form, "");
            expect(twoLines.getHeight() > plain.getHeight() && twoLines.getY() > plain.getY() + plain.getHeight(),
                "a two line button " + twoLines.getHeight() + " tall under the plain one", shown);
        });
        context.clickScreenButton("Apple");
        context.waitForScreen(null);
        waitForTag(context, world, "tp:icons_1");
    }

    private static void openHints(ClientGameTestContext context, TestSingleplayerContext world, String kind) {
        world.getServer().runCommand("bedrock execute as @a run scriptevent tp:hints " + kind);
        context.waitForScreen(AddonFormScreen.class);
    }

    private static String hover(ClientGameTestContext context, String label) {
        return context.computeOnClient(client -> hoverOn(PlatformClient.currentScreen(), label));
    }

    /** The text of the tooltip a widget holds, read off the widget rather than off what is drawn. */
    private static String hoverOn(Screen screen, String label) {
        try {
            Field holder = AbstractWidget.class.getDeclaredField("tooltip");
            holder.setAccessible(true);
            Tooltip tooltip = ((WidgetTooltipHolder) holder.get(widget(screen, label))).get();
            if (tooltip == null) return "";
            //? if >=26.4 {
            /*Field messages = Tooltip.class.getDeclaredField("messages");
            messages.setAccessible(true);
            return ((java.util.List<?>) messages.get(tooltip)).stream()
                .map(line -> ((Component) line).getString()).collect(java.util.stream.Collectors.joining("\n"));
            *///?} else {
            Field message = Tooltip.class.getDeclaredField("message");
            message.setAccessible(true);
            return ((Component) message.get(tooltip)).getString();
            //?}
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void readTheLedger(ClientGameTestContext context, TestSingleplayerContext world) {
        int[] window = context.computeOnClient(client -> new int[] {
            client.getWindow().getWidth(), client.getWindow().getHeight()});
        context.getInput().resizeWindow(SMALL_WIDTH, SMALL_HEIGHT);
        try {
            world.getServer().runCommand("bedrock execute as @a run scriptevent tp:ledger");
            context.waitForScreen(AddonFormScreen.class);
            ScreenRectangle[] bounds = context.computeOnClient(client -> {
                AddonFormScreen form = (AddonFormScreen) PlatformClient.currentScreen();
                return new ScreenRectangle[] {form.panel(), form.window()};
            });
            expect(bounds[0].right() - bounds[1].right() - (bounds[1].left() - bounds[0].left()) >= 10,
                "room for the scroll bar right of a form that scrolls, panel " + bounds[0] + " window "
                + bounds[1], shown(context));
            expect(!inView(context, SIGN), "the ledger's last button out of sight before scrolling", shown(context));

            context.getInput().setCursorPos(SMALL_WIDTH / 2.0, SMALL_HEIGHT / 2.0);
            int before;
            do {
                before = top(context, SIGN);
                context.getInput().scroll(-1);
                context.waitTick();
            } while (top(context, SIGN) != before);
            expect(inView(context, SIGN), "the wheel to bring the ledger's last button into view", shown(context));

            int scrolledTo = top(context, SIGN);
            clickWithPointer(context, TALLY);
            context.waitFor(client -> shown(PlatformClient.currentScreen()).contains("Tallied 1 times"));
            expect(top(context, SIGN) == scrolledTo, "the ledger scrolled where it was after the pack redrew"
                + " it, with its last button at " + scrolledTo + " and not " + top(context, SIGN), shown(context));

            clickWithPointer(context, SIGN);
            context.waitForScreen(null);
            waitForTag(context, world, "tp:ledger_signed");
        } finally {
            context.getInput().resizeWindow(window[0], window[1]);
        }
    }

    private static AbstractWidget widget(Screen screen, String label) {
        return screen.children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(AbstractWidget.class::cast)
            .filter(widget -> widget.getMessage().getString().equals(label))
            .min(java.util.Comparator.comparing(StringWidget.class::isInstance))
            .orElseThrow(() -> new AssertionError("No widget labelled " + label + " in " + shown(screen)));
    }

    private static int top(ClientGameTestContext context, String label) {
        return context.computeOnClient(client -> widget(PlatformClient.currentScreen(), label).getY());
    }

    private static boolean inView(ClientGameTestContext context, String label) {
        return context.computeOnClient(client -> {
            AddonFormScreen screen = (AddonFormScreen) PlatformClient.currentScreen();
            AbstractWidget widget = widget(screen, label);
            return widget.getY() >= screen.window().top()
                && widget.getY() + widget.getHeight() <= screen.window().bottom();
        });
    }

    /** A click placed where the widget is drawn, which reaches a widget only while it is shown. */
    private static void clickWithPointer(ClientGameTestContext context, String label) {
        double[] centre = context.computeOnClient(client -> {
            AbstractWidget widget = widget(PlatformClient.currentScreen(), label);
            int scale = client.getWindow().getGuiScale();
            return new double[] {(widget.getX() + widget.getWidth() / 2.0) * scale,
                (widget.getY() + widget.getHeight() / 2.0) * scale};
        });
        context.getInput().setCursorPos(centre[0], centre[1]);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
    }

    /** Asked from the test thread a tick at a time, because a server-side wait is not on every version. */
    private static void waitForTag(ClientGameTestContext context, TestSingleplayerContext world, String tag) {
        for (int tick = 0; tick < ClientGameTestContext.DEFAULT_TIMEOUT; tick++) {
            if (world.getServer().computeOnServer(server -> tagged(server, "tp:").contains(tag))) return;
            context.waitTick();
        }
        throw new AssertionError("The form's promise never settled with " + tag);
    }

    /** The tags a player carries that the script writes once a form's promise settles. */
    private static List<String> tagged(net.minecraft.server.MinecraftServer server, String prefix) {
        return server.getPlayerList().getPlayers().stream()
            .flatMap(player -> player.entityTags().stream())
            .filter(tag -> tag.startsWith(prefix))
            .toList();
    }

    private static List<String> shown(ClientGameTestContext context) {
        return context.computeOnClient(client -> shown(PlatformClient.currentScreen()));
    }

    /** The text of every widget on a screen, which is how the form draws its labels and buttons. */
    private static List<String> shown(Screen screen) {
        if (screen == null) return List.of();
        return screen.children().stream()
            .filter(AbstractWidget.class::isInstance)
            .map(widget -> ((AbstractWidget) widget).getMessage().getString())
            .toList();
    }

    private static void expect(boolean held, String what, List<String> shown) {
        if (!held) throw new AssertionError("Expected " + what + "; the screen shows " + shown);
    }
}
