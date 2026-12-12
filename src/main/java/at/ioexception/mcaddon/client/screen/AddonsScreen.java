package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.AddonInstall;
import at.ioexception.mcaddon.client.WorldAddons;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Bedrock's pack list: every add-on this game has loaded as a row with its icon, name, description
 * and whether it is on, the way to its settings and to what this mod could not do for it, and a
 * click on the row opening it to the rest.
 *
 * Open it with `new AddonsScreen(parent)`; Done goes back to `parent`. In a world each row reads On
 * or Off as the world plays it, nothing switches, and a line over the rows names Edit World as the
 * place to switch them, except on a server, which decides for itself. Create World and Edit World
 * open it with a switch on each row over the world's add-on list: Create World plays the choice once
 * Done is pressed, and Edit World writes each switch into the world's list at once and activates
 * nothing. A row Edit World turned off says what leaves the world with it. A saved world whose list
 * leaves an installed add-on unnamed opens it the same way before the world loads, with a button
 * turning every add-on on, and Open World writes the list and opens the world.
 *
 * Under the rows are the drop hint with the button opening the addons folder, and a red card of the
 * files in that folder that could not be loaded, so the add-ons come first in a small window.
 */
public final class AddonsScreen extends ColumnScreen {
    /** Where the list is opened from, which decides whether a row can be switched. */
    private enum Mode {
        IN_WORLD, CREATE_WORLD, EDIT_WORLD, FIRST_OPEN
    }

    private static final Identifier GEAR = Platform.id("mcaddon", "textures/gui/gear.png");
    private static final Identifier GEAR_OFF = Platform.id("mcaddon", "textures/gui/gear_off.png");
    private static final Identifier INFO = Platform.id("mcaddon", "textures/gui/info.png");

    private final Mode mode;
    /** The world whose list Edit World switches, or null. */
    private final Path world;
    /** What Done runs for a world opening with this list, or null. */
    private final Runnable open;
    private final WorldAddonList initial;
    private WorldAddonList chosen;
    private final Set<Path> opened = new HashSet<>();
    private final PackIcons icons = new PackIcons();

    public AddonsScreen(Screen parent) {
        this(parent, Mode.IN_WORLD, null, null, null);
    }

    private AddonsScreen(Screen parent, Mode mode, Path world, WorldAddonList list, Runnable open) {
        super(Component.translatable("mcaddon.addons.title"), parent);
        this.mode = mode;
        this.world = world;
        this.open = open;
        this.initial = list;
        this.chosen = list;
    }

    /** The add-ons a world being created will play, every installed one on until the player chooses. */
    public static AddonsScreen forNewWorld(CreateWorldScreen parent) {
        return new AddonsScreen(parent, Mode.CREATE_WORLD, null,
            WorldAddons.chosen().orElseGet(() -> WorldAddonList.defaults(ActiveAddons.installed())), null);
    }

    /** The add-ons a saved world plays, switched in its own list. */
    public static AddonsScreen forWorld(Screen parent, Path world) {
        return new AddonsScreen(parent, Mode.EDIT_WORLD, world, WorldAddonList.read(world)
            .orElseGet(() -> new WorldAddonList(List.of()))
            .naming(ActiveAddons.installed()), null);
    }

    /** A saved world's list, naming add-ons it has not used before, which Done writes before running `open`. */
    public static AddonsScreen forFirstOpen(Screen parent, Path world, WorldAddonList list, Runnable open) {
        return new AddonsScreen(parent, Mode.FIRST_OPEN, world, list, open);
    }

    /**
     * Puts an Add-Ons button on the pause menu, in the row of the button that leaves the world, which
     * moves down a row to make room.
     */
    public static void addToPauseMenu() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof PauseScreen)) return;

            //? if >=26 {
            List<AbstractWidget> buttons = Screens.getWidgets(screen);
            //?} else {
            /*List<AbstractWidget> buttons = Screens.getButtons(screen);
            *///?}
            buttons.stream()
                .filter(Button.class::isInstance)
                .max(Comparator.comparingInt(AbstractWidget::getY))
                .ifPresent(leave -> {
                    buttons.add(Button.builder(Component.translatable("mcaddon.addons.button"),
                            button -> Platform.setScreen(new AddonsScreen(screen)))
                        .bounds(leave.getX(), leave.getY(), leave.getWidth(), BUTTON_HEIGHT)
                        .build());
                    leave.setY(leave.getY() + ROW_HEIGHT);
                });
        });
    }

    @Override
    protected void fill() {
        List<AddonEntry> addons = AddonEntry.loaded().stream()
            .map(addon -> chosen == null ? addon : new AddonEntry(addon.converted(), chosen.plays(addon.uuid())))
            .toList();
        if (mode == Mode.FIRST_OPEN) {
            text(Component.translatable("mcaddon.addons.first_open").getString());
            skip(AddonRow.GAP);
            Button all = widget(Button.builder(Component.translatable("mcaddon.addons.all_on"),
                    button -> choose(addons.stream().reduce(chosen, (list, addon) -> list.with(addon.uuid(), true),
                        (first, second) -> second)))
                .bounds(left(), 0, WIDTH, BUTTON_HEIGHT).build());
            all.active = addons.stream().anyMatch(addon -> !addon.active());
            nextRow();
        }
        if (addons.isEmpty()) {
            text(Component.translatable("mcaddon.addons.none").getString(), Card.GREY);
            skip(AddonRow.GAP);
        } else if (chosen == null && !onServer()) {
            text(Component.translatable("mcaddon.addons.switch_hint").getString(), Card.GREY);
            skip(AddonRow.GAP);
        }
        addons.forEach(this::show);

        if (chosen != null) {
            gap();
            Button vanilla = Button.builder(Component.translatable("mcaddon.addons.bedrock_for_vanilla",
                state(chosen.bedrockForVanilla())),
                button -> choose(chosen.withBedrockForVanilla(!chosen.bedrockForVanilla()))).build();
            card(null, List.of(new Card.Line(Component.translatable("mcaddon.addons.bedrock_for_vanilla.about"),
                Card.WHITE)), false, List.of(vanilla));
        }
        if (chosen == null) gap();
        installing();
    }

    /** How to install more add-ons, and the files of the addons folder that could not be loaded. */
    private void installing() {
        card(null, List.of(new Card.Line(Component.translatable("mcaddon.addons.drop_hint"), Card.WHITE)), false,
            List.of(Button.builder(Component.translatable("mcaddon.addons.open_folder"),
                button -> Platform.openFolder(McAddonPaths.addons())).build()));
        List<String> problems = ActiveAddons.installed().packs().problems();
        if (!problems.isEmpty()) card(null, problemLines(problems), true, List.of());
    }

    /** A client playing on a server it does not host takes the server's add-ons, so nothing is switched here. */
    private static boolean onServer() {
        Minecraft client = Minecraft.getInstance();
        return client.getConnection() != null && !client.hasSingleplayerServer();
    }

    /**
     * What could not be loaded from the addons folder: the folder, then a line per problem with the
     * name of the file it is about in bold.
     */
    private static List<Card.Line> problemLines(List<String> problems) {
        List<String> entries = entriesOf(McAddonPaths.addons());
        List<Card.Line> lines = new ArrayList<>();
        lines.add(new Card.Line(Component.translatable("mcaddon.addons.problems",
            McAddonPaths.shown(McAddonPaths.addons())), Card.RED));
        problems.forEach(problem -> lines.add(new Card.Line(entries.stream()
            .filter(entry -> problem.startsWith(entry + " "))
            .max(Comparator.comparingInt(String::length))
            .map(entry -> Component.empty().append(Component.literal(entry).withStyle(ChatFormatting.BOLD))
                .append(problem.substring(entry.length())))
            .orElseGet(() -> Component.literal(problem)), Card.WHITE)));
        return lines;
    }

    private static List<String> entriesOf(Path folder) {
        try (Stream<Path> listed = Files.list(folder)) {
            return listed.map(entry -> entry.getFileName().toString()).toList();
        } catch (IOException | RuntimeException unlisted) {
            return List.of();
        }
    }

    private void show(AddonEntry addon) {
        Path root = addon.converted().root();
        boolean switchable = chosen != null;
        boolean saved = mode == Mode.EDIT_WORLD || mode == Mode.FIRST_OPEN;
        List<Card.Line> warnings = new ArrayList<>();
        if (mode == Mode.EDIT_WORLD && initial.plays(addon.uuid()) && !addon.active()) {
            warnings.add(new Card.Line(Component.translatable("mcaddon.addons.removal_warning"), Card.RED));
        }
        if (saved && !addon.active() && addon.converted().addsDimension()) {
            warnings.add(new Card.Line(Component.translatable("mcaddon.addons.dimension_warning"), Card.YELLOW));
        }
        AddonRow row = widget(new AddonRow(left(), WIDTH, font, addon, icons.of(root.resolve("pack.png")),
            opened.contains(root), switchable, warnings, () -> {
                if (!opened.remove(root)) opened.add(root);
                rebuildWidgets();
            }));

        if (switchable) {
            Button turn = widgetBelow(Button.builder(state(addon.active()),
                    button -> choose(chosen.with(addon.uuid(), !addon.active())))
                .size(AddonRow.SWITCH, BUTTON_HEIGHT).build(), (AddonRow.HEADER - BUTTON_HEIGHT) / 2);
            turn.setX(left() + row.controlsLeft());
        }

        IconButton settings = widgetBelow(new IconButton(Component.translatable("mcaddon.addons.settings"), GEAR,
            GEAR_OFF, () -> Platform.setScreen(new PackSettingsScreen(this, addon))), AddonRow.CONTROLS_TOP);
        settings.setX(left() + row.iconsLeft());
        settings.active = addon.hasSettings();
        settings.setTooltip(Tooltip.create(Component.translatable(
            settings.active ? "mcaddon.addons.settings" : "mcaddon.addons.settings.none")));

        IconButton report = widgetBelow(new IconButton(Component.translatable("mcaddon.addons.report"), INFO, INFO,
            () -> Platform.setScreen(new AddonReportScreen(this, addon))), AddonRow.CONTROLS_TOP);
        report.setX(settings.getX() + IconButton.SIZE + 2);
        report.setTooltip(Tooltip.create(Component.translatable("mcaddon.addons.report")));

        skip(row.getHeight() + AddonRow.GAP);
    }

    /** `On` in green or `Off`, so a switch shows its state at a glance. */
    private static Component state(boolean on) {
        return on ? Component.translatable("mcaddon.addons.state.on").withStyle(ChatFormatting.GREEN)
            : Component.translatable("mcaddon.addons.state.off");
    }

    /** Files dropped onto the window are read as add-ons to install, and the player is asked first. */
    @Override
    public void onFilesDrop(List<Path> files) {
        AddonInstall.drop(this, files);
    }

    /**
     * Names add-ons just installed in the list being chosen: on for a world being created, which
     * plays every installed add-on, and off for a saved one, which never takes one by itself.
     */
    public void installed(Set<UUID> uuids) {
        if (chosen == null || uuids.isEmpty()) return;
        WorldAddonList named = chosen.naming(ActiveAddons.installed());
        if (mode == Mode.CREATE_WORLD) {
            for (UUID uuid : uuids) named = named.with(uuid, true);
        }
        choose(named);
    }

    /** Takes a changed list, which Edit World writes into the world at once. */
    private void choose(WorldAddonList list) {
        chosen = list;
        if (mode == Mode.EDIT_WORLD) chosen.write(world);
        rebuildWidgets();
    }

    /** A world opening with this list opens from a button saying so, in place of Done. */
    @Override
    List<Button> footer() {
        if (mode != Mode.FIRST_OPEN) return super.footer();
        return List.of(Button.builder(Component.translatable("mcaddon.addons.open_world"), button -> onClose())
            .build());
    }

    /** Create World plays a changed choice as it is shown again, and a world opening takes its list and opens. */
    @Override
    public void onClose() {
        super.onClose();
        if (mode == Mode.CREATE_WORLD && !chosen.equals(initial)) {
            WorldAddons.choose((CreateWorldScreen) parent, chosen);
        } else if (mode == Mode.FIRST_OPEN) {
            chosen.write(world);
            open.run();
        }
    }

    @Override
    public void removed() {
        icons.release();
        super.removed();
    }
}
