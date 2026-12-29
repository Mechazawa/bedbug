package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.AddonInstall;
import at.ioexception.mcaddon.client.AddonSession;
import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.WorldAddons;
import at.ioexception.mcaddon.pack.McAddonPaths;
import at.ioexception.mcaddon.pack.PendingUpdates;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.registry.ActiveAddons;
import at.ioexception.mcaddon.state.WorldAddonList;
import at.ioexception.mcaddon.util.LangText;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Bedrock's pack list: every add-on this game has loaded as a row with its icon, name, description
 * and whether it is on, the way to its settings and to what this mod could not do for it, and a
 * click on the row opening it to the rest.
 *
 * Open it with `AddonsScreen.of(parent)`; Done goes back to `parent`. In a single player world
 * this client hosts each row has a switch writing the world's add-on list at once, which the world
 * plays the next time it opens, and Reopen World asks, naming what the switches change, then saves,
 * leaves and opens it again at once. On a
 * server the client does not host each row reads On or Off as the server plays it, a line says
 * they are the server's, and nothing switches. Outside a world each row says whether a new world
 * plays the add-on, a line over the rows names Create World and Edit World as the places to switch
 * them, and an open row has a Remove button, which queues the add-on's entry in `addons/` for
 * removal at the next start, and a Keep button taking that back once it is queued. Create World
 * and Edit World open it with a switch on each row over the world's add-on list: Create World
 * plays the choice once Done is pressed, and Edit World writes each switch into the world's list
 * at once and activates nothing. A row turned off that the world played says what leaves the world
 * with it. A saved world whose list leaves an installed add-on unnamed opens it the same way
 * before the world loads, with a button turning every add-on on. Open World writes the list and
 * opens the world, and Cancel or Escape go back to the world list with nothing written.
 *
 * Under the rows are the drop hint with the button opening the addons folder, and a red card of the
 * files in that folder that could not be loaded, so the add-ons come first in a small window. A red
 * line at the top of the list counts those files and scrolls to the card when clicked. The advice
 * over the rows sits on a card of its own and the warnings on a dark band, so both read over a
 * bright world behind the screen.
 */
public final class AddonsScreen extends ColumnScreen {
    /** Where the list is opened from, which decides whether a row can be switched. */
    private enum Mode {
        IN_WORLD, CREATE_WORLD, EDIT_WORLD, FIRST_OPEN
    }

    private static final Identifier GEAR = Platform.id("mcaddon", "textures/gui/gear.png");
    private static final Identifier GEAR_OFF = Platform.id("mcaddon", "textures/gui/gear_off.png");
    private static final Identifier INFO = Platform.id("mcaddon", "textures/gui/info.png");
    private static final int LIST_BUTTON_WIDTH = 80;
    private static final int LIST_BUTTON_GAP = 6;
    private static final SystemToast.SystemToastId PROBLEMS = new SystemToast.SystemToastId(10000L);
    private static boolean problemsReported;

    private final Mode mode;
    /** The world whose list Edit World switches, or null. */
    private final Path world;
    /** What Open World runs for a world opening with this list, or null. */
    private final Runnable open;
    private WorldAddonList initial;
    private WorldAddonList chosen;
    private final Set<Path> opened = new HashSet<>();
    /** How far down the column the card of files that could not be loaded begins, once it is filled. */
    private int problemsTop;
    private final PackIcons icons = new PackIcons();

    /** The pause menu's list: switches over the world's list in a world this client hosts, else read only. */
    public static AddonsScreen of(Screen parent) {
        Path world = hostedWorld();
        return world == null ? new AddonsScreen(parent, Mode.IN_WORLD, null, null, null) : inWorld(parent, world);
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

    /**
     * The list of the single player world this client hosts, compared with the list the world opened
     * with, so a row turned off warns of what leaves the world when it opens again.
     */
    private static AddonsScreen inWorld(Screen parent, Path world) {
        WorldAddonList written = WorldAddonList.read(world).orElseGet(() -> new WorldAddonList(List.of()))
            .naming(ActiveAddons.installed());
        AddonsScreen screen = new AddonsScreen(parent, Mode.IN_WORLD, world, written, null);
        WorldAddonList playing = ActiveAddons.world();
        if (playing != null) screen.initial = playing.naming(ActiveAddons.installed());
        return screen;
    }

    /** A saved world's list, naming add-ons it has not used before, which Done writes before running `open`. */
    public static AddonsScreen forFirstOpen(Screen parent, Path world, WorldAddonList list, Runnable open) {
        return new AddonsScreen(parent, Mode.FIRST_OPEN, world, list, open);
    }

    /**
     * Puts the Add-Ons button on the pause menu and the world list, and says on the first title screen
     * of a start that something in the addons folder could not be loaded.
     */
    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof PauseScreen) addToPauseMenu(screen);
            if (screen instanceof SelectWorldScreen) addToWorldList(screen);
            if (screen instanceof TitleScreen) reportProblems(client);
        });
    }

    /** The button goes in the row of the button that leaves the world, which moves down a row. */
    private static void addToPauseMenu(Screen screen) {
        List<AbstractWidget> buttons = widgetsOf(screen);
        buttons.stream()
            .filter(Button.class::isInstance)
            .max(Comparator.comparingInt(AbstractWidget::getY))
            .ifPresent(leave -> {
                buttons.add(Button.builder(Component.translatable("mcaddon.addons.button"),
                        button -> PlatformClient.setScreen(AddonsScreen.of(screen)))
                    .bounds(leave.getX(), leave.getY(), leave.getWidth(), BUTTON_HEIGHT)
                    .build());
                leave.setY(leave.getY() + ROW_HEIGHT);
            });
    }

    /**
     * The button goes beside the search box. A resize lays the world list out again with its widgets
     * kept, so the button already there is moved.
     */
    private static void addToWorldList(Screen screen) {
        List<AbstractWidget> widgets = widgetsOf(screen);
        Component label = Component.translatable("mcaddon.addons.button");
        widgets.stream().filter(EditBox.class::isInstance).findFirst().ifPresent(search -> {
            AbstractWidget addons = widgets.stream()
                .filter(widget -> widget instanceof Button && widget.getMessage().equals(label))
                .findFirst()
                .orElseGet(() -> {
                    Button added = Button.builder(label, button -> PlatformClient.setScreen(AddonsScreen.of(screen)))
                        .build();
                    widgets.add(added);
                    return added;
                });
            int x = search.getX() + search.getWidth() + LIST_BUTTON_GAP;
            addons.setRectangle(Math.min(LIST_BUTTON_WIDTH, screen.width - x - LIST_BUTTON_GAP), search.getHeight(),
                x, search.getY());
        });
    }

    private static List<AbstractWidget> widgetsOf(Screen screen) {
        //? if >=26 {
        return Screens.getWidgets(screen);
        //?} else {
        /*return Screens.getButtons(screen);
        *///?}
    }

    private static void reportProblems(Minecraft client) {
        int problems = ActiveAddons.installed().packs().problems().size();
        if (problemsReported || problems == 0) return;
        problemsReported = true;
        SystemToast.add(PlatformClient.toasts(client), PROBLEMS, Component.translatable("mcaddon.addons.title"),
            problems == 1 ? Component.translatable("mcaddon.addons.problem_toast")
                : Component.translatable("mcaddon.addons.problems_toast", problems));
    }

    @Override
    protected void fill() {
        List<AddonEntry> addons = AddonEntry.loaded().stream()
            .map(addon -> chosen == null ? addon : new AddonEntry(addon.converted(), chosen.plays(addon.uuid())))
            .toList();
        List<LangText> problems = ActiveAddons.installed().packs().problems();
        if (!problems.isEmpty()) {
            widget(new AlertLink(left(), WIDTH, problems.size() == 1
                    ? Component.translatable("mcaddon.addons.problems_link")
                    : Component.translatable("mcaddon.addons.problems_link.many", problems.size()),
                Component.translatable("mcaddon.addons.problems_link.show"), () -> rebuildScrolledTo(problemsTop)));
            skip(AlertLink.HEIGHT + AddonRow.GAP);
        }
        if (mode == Mode.FIRST_OPEN) {
            note("mcaddon.addons.first_open", Card.WHITE);
            // The add-ons Bedbug carries stay off until a player turns each one on by its own switch.
            List<AddonEntry> offered = addons.stream().filter(addon -> addon.converted().onInNewWorlds()).toList();
            Button all = widget(Button.builder(Component.translatable("mcaddon.addons.all_on"),
                    button -> choose(offered.stream().reduce(chosen, (list, addon) -> list.with(addon.uuid(), true),
                        (first, second) -> second)))
                .bounds(left(), 0, WIDTH, BUTTON_HEIGHT).build());
            all.active = offered.stream().anyMatch(addon -> !addon.active());
            nextRow();
        }
        if (addons.isEmpty()) {
            note("mcaddon.addons.none", Card.GREY);
        } else if (mode == Mode.IN_WORLD && chosen != null) {
            note("mcaddon.addons.in_world_hint", Card.YELLOW);
        } else if (mode == Mode.EDIT_WORLD) {
            note("mcaddon.addons.edit_world_hint", Card.YELLOW);
        } else if (chosen == null) {
            note(onServer() ? "mcaddon.addons.server_hint" : "mcaddon.addons.switch_hint", Card.GREY);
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
        installing(problems);
    }

    /** A line of advice over the rows, on a card of its own so it reads over a bright world. */
    private void note(String key, int colour) {
        card(null, List.of(new Card.Line(Component.translatable(key), colour)), false, List.of());
    }

    /** How to install more add-ons, and the files of the addons folder that could not be loaded. */
    private void installing(List<LangText> problems) {
        card(null, List.of(new Card.Line(Component.translatable("mcaddon.addons.drop_hint"), Card.WHITE)), false,
            List.of(Button.builder(Component.translatable("mcaddon.addons.open_folder"),
                button -> PlatformClient.openFolder(McAddonPaths.addons())).build()));
        problemsTop = row();
        if (!problems.isEmpty()) card(null, problemLines(problems), true, List.of());
    }

    /** A client playing on a server it does not host takes the server's add-ons, so nothing is switched here. */
    private static boolean onServer() {
        Minecraft client = Minecraft.getInstance();
        return client.getConnection() != null && !client.hasSingleplayerServer();
    }

    /** The folder of the single player world this client hosts, or null. */
    private static Path hostedWorld() {
        Minecraft client = Minecraft.getInstance();
        return client.hasSingleplayerServer() && client.getConnection() != null
            ? client.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize() : null;
    }

    /**
     * What could not be loaded from the addons folder: a heading, the folder in grey, then a paragraph
     * per problem with the name of the file it is about in bold.
     */
    private static List<Card.Line> problemLines(List<LangText> problems) {
        List<String> entries = entriesOf(McAddonPaths.addons());
        List<Card.Line> lines = new ArrayList<>();
        lines.add(new Card.Line(Component.translatable("mcaddon.addons.problems"), Card.RED));
        lines.add(new Card.Line(Component.translatable("mcaddon.addons.problems.folder",
            McAddonPaths.shown(McAddonPaths.addons())), Card.GREY));
        problems.forEach(problem -> {
            // A sibling makes the card wrap the line by its styles, and a line with none wraps a path
            // between its folders.
            boolean named = !problem.args().isEmpty() && entries.contains(problem.args().get(0));
            Component line = named
                ? Component.empty().append(problem.component(Set.of((String) problem.args().get(0))))
                : problem.component();
            lines.add(new Card.Line(line, Card.WHITE, true));
        });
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
        boolean saved = world != null;
        List<Card.Line> warnings = new ArrayList<>();
        // Only a world that played the add-on holds anything of it, so only that world can miss it.
        boolean leaving = saved && initial.plays(addon.uuid()) && !addon.active();
        if (leaving && mode != Mode.FIRST_OPEN) {
            warnings.add(new Card.Line(Component.translatable("mcaddon.addons.removal_warning"), Card.RED));
        }
        if (leaving && addon.converted().addsDimension()) {
            warnings.add(new Card.Line(Component.translatable("mcaddon.addons.dimension_warning"), Card.YELLOW));
        }
        String entry = addon.converted().pack().origin();
        boolean removing = PendingUpdates.removing(McAddonPaths.cache(), entry);
        if (removing) {
            warnings.add(new Card.Line(Component.translatable("mcaddon.addons.removing"), Card.YELLOW));
        }
        boolean removable = mode == Mode.IN_WORLD && world == null && !onServer()
            && Files.exists(McAddonPaths.addons().resolve(entry));
        AddonRow row = widget(new AddonRow(left(), WIDTH, font, addon, icons.of(root.resolve("pack.png")),
            opened.contains(root), switchable ? null : fixedState(addon), removable, warnings, () -> {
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
            GEAR_OFF, () -> PlatformClient.setScreen(new PackSettingsScreen(this, addon))), AddonRow.CONTROLS_TOP);
        settings.setX(left() + row.iconsLeft());
        boolean waiting = addon.waiting();
        settings.active = addon.hasSettings() && !waiting;
        settings.setTooltip(Tooltip.create(Component.translatable(settings.active ? "mcaddon.addons.settings"
            : waiting && addon.hasSettings() ? "mcaddon.addons.settings.waiting" : "mcaddon.addons.settings.none")));

        IconButton report = widgetBelow(new IconButton(Component.translatable("mcaddon.addons.report"), INFO, INFO,
            () -> PlatformClient.setScreen(new AddonReportScreen(this, addon))), AddonRow.CONTROLS_TOP);
        report.setX(settings.getX() + IconButton.SIZE + 2);
        report.setTooltip(Tooltip.create(Component.translatable("mcaddon.addons.report")));

        if (removable && row.expanded()) {
            Button remove = widgetBelow(removing
                ? Button.builder(Component.translatable("mcaddon.addons.keep"), button -> keep(addon))
                    .tooltip(Tooltip.create(Component.translatable("mcaddon.addons.keep.about"))).build()
                : Button.builder(Component.translatable("mcaddon.addons.remove"), button -> askToRemove(addon))
                    .build(), row.removeTop());
            remove.setWidth(AddonRow.REMOVE_WIDTH);
            remove.setX(left() + row.removeLeft());
        }

        skip(row.getHeight() + AddonRow.GAP);
    }

    /** Asks before removing, naming the other add-ons that leave with this one. */
    private void askToRemove(AddonEntry addon) {
        String entry = addon.converted().pack().origin();
        Set<String> taken;
        try {
            taken = PendingUpdates.removal(McAddonPaths.addons(), entry);
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not read {} to remove {}.", McAddonPaths.addons(), entry, failure);
            return;
        }
        List<String> others = AddonEntry.loaded().stream()
            .filter(other -> !other.converted().root().equals(addon.converted().root())
                && taken.contains(other.converted().pack().origin()))
            .map(other -> other.converted().displayName())
            .toList();
        MutableComponent message = Component.translatable("mcaddon.addons.remove.message");
        if (!others.isEmpty()) {
            message.append(" ").append(Component.translatable("mcaddon.addons.remove.also",
                String.join(", ", others)));
        }
        PlatformClient.setScreen(new ConfirmScreen(yes -> {
            if (yes) {
                try {
                    PendingUpdates.remove(McAddonPaths.cache(), McAddonPaths.addons(), entry);
                } catch (IOException failure) {
                    McAddon.LOGGER.error("Could not queue {} for removal.", entry, failure);
                    failed("mcaddon.addons.remove.failed", addon);
                }
            }
            PlatformClient.setScreen(this);
        }, Component.translatable("mcaddon.addons.remove.title"),
            Component.empty().append(Component.literal(addon.converted().displayName()).withStyle(ChatFormatting.BOLD))
                .append("\n").append(message),
            Component.translatable("mcaddon.addons.remove"), CommonComponents.GUI_CANCEL));
    }

    /** Takes back a queued removal of the add-on and of everything queued with it. */
    private void keep(AddonEntry addon) {
        String entry = addon.converted().pack().origin();
        try {
            PendingUpdates.keep(McAddonPaths.cache(), McAddonPaths.addons(), entry);
        } catch (IOException failure) {
            McAddon.LOGGER.error("Could not take back the removal of {}.", entry, failure);
            failed("mcaddon.addons.keep.failed", addon);
        }
        rebuildWidgets();
    }

    private static void failed(String key, AddonEntry addon) {
        SystemToast.add(PlatformClient.toasts(Minecraft.getInstance()), PROBLEMS,
            Component.translatable(key, addon.converted().displayName()),
            Component.translatable("mcaddon.addons.see_log"));
    }

    /**
     * What a row with no switch says: on a server whether the server plays the add-on, and outside a
     * world whether a new world plays it, which is all the list can say there.
     */
    private static Card.Line fixedState(AddonEntry addon) {
        if (onServer()) {
            return new Card.Line(Component.translatable(addon.active() ? "mcaddon.addons.state.on"
                : "mcaddon.addons.state.off"), addon.active() ? Card.GREEN : Card.GREY);
        }
        boolean on = addon.converted().onInNewWorlds();
        return new Card.Line(Component.translatable(on ? "mcaddon.addons.state.new_on"
            : "mcaddon.addons.state.new_off"), on ? Card.GREEN : Card.GREY);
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
     * plays every installed add-on, and off for a saved one, which never takes one by itself. A world
     * this client hosts reads its own list again.
     */
    public void installed(Set<UUID> uuids) {
        if (chosen == null || uuids.isEmpty()) return;
        if (mode == Mode.IN_WORLD) {
            // An add-on installed in a world is registered once the world closes, and the drop's own
            // button may have written it into the world's list, which a write from here would undo.
            chosen = WorldAddonList.read(world).orElse(chosen).naming(ActiveAddons.installed());
            rebuildWidgets();
            return;
        }
        WorldAddonList named = chosen.naming(ActiveAddons.installed());
        if (mode == Mode.CREATE_WORLD) {
            for (UUID uuid : uuids) named = named.with(uuid, true);
        }
        choose(named);
    }

    /** Takes a changed list, which Edit World and a hosted world write into the world at once. */
    private void choose(WorldAddonList list) {
        chosen = list;
        if (mode == Mode.EDIT_WORLD || mode == Mode.IN_WORLD) chosen.write(world);
        rebuildWidgets();
    }

    /**
     * A world opening with this list opens from a button saying so or is left with Cancel, in place of
     * Done. A hosted world
     * whose list no longer matches what it plays can be reopened at once beside Done.
     */
    @Override
    List<Button> footer() {
        if (mode == Mode.FIRST_OPEN) {
            return List.of(
                Button.builder(Component.translatable("mcaddon.addons.open_world"), button -> openWorld()).build(),
                Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).build());
        }
        if (mode != Mode.IN_WORLD || world == null) return super.footer();
        Button reopen = Button.builder(Component.translatable("mcaddon.addons.reopen_world"), button -> askToReopen())
            .tooltip(Tooltip.create(Component.translatable("mcaddon.addons.reopen_world.about"))).build();
        reopen.active = !chosen.equals(initial);
        List<Button> buttons = new ArrayList<>(super.footer());
        buttons.add(reopen);
        return buttons;
    }

    /**
     * Asks before the world is left, naming each add-on the switches turned on or off and the Bedrock
     * behavior for vanilla where it changed.
     */
    private void askToReopen() {
        MutableComponent message = Component.translatable("mcaddon.addons.reopen.message").append("\n");
        changed(true).ifPresent(names -> message.append("\n").append(
            Component.translatable("mcaddon.addons.reopen.on", names).withStyle(ChatFormatting.GREEN)));
        changed(false).ifPresent(names -> message.append("\n").append(
            Component.translatable("mcaddon.addons.reopen.off", names).withStyle(ChatFormatting.YELLOW)));
        if (chosen.bedrockForVanilla() != initial.bedrockForVanilla()) {
            message.append("\n").append(Component.translatable("mcaddon.addons.bedrock_for_vanilla",
                state(chosen.bedrockForVanilla())));
        }
        PlatformClient.setScreen(new ConfirmScreen(yes -> {
            if (yes) reopen();
            else PlatformClient.setScreen(this);
        }, Component.translatable("mcaddon.addons.reopen.title"), message,
            Component.translatable("mcaddon.addons.reopen_world"), CommonComponents.GUI_CANCEL));
    }

    /**
     * The names of the add-ons the switches turned `on` (or off), joined, or empty where there are none.
     * A name comes from the loaded add-on, since the list names an add-on written by an install with none.
     */
    private Optional<String> changed(boolean on) {
        List<AddonEntry> loaded = AddonEntry.loaded();
        List<String> names = chosen.addons().stream()
            .filter(entry -> entry.on() == on && initial.plays(entry.uuid()) != on)
            .map(entry -> loaded.stream().filter(addon -> addon.uuid().equals(entry.uuid())).findFirst()
                .map(addon -> addon.converted().displayName()).orElse(entry.name()))
            .toList();
        return names.isEmpty() ? Optional.empty() : Optional.of(String.join(", ", names));
    }

    /**
     * Saves and leaves the hosted world and opens it again through the world list's own path, whose
     * hold activates the list's add-ons and reloads the resources before the world loads. A world
     * that then refuses to open, such as one whose data packs fail without an add-on's dimension,
     * puts the installed set back and leaves the player on the world list.
     */
    private void reopen() {
        String levelId = world.getFileName().toString();
        PlatformClient.leaveWorld();
        PlatformClient.openWorld(levelId, () -> {
            AddonSession.leave();
            PlatformClient.setScreen(new SelectWorldScreen(new TitleScreen()));
        });
    }

    private void openWorld() {
        PlatformClient.setScreen(parent);
        chosen.write(world);
        open.run();
    }

    /**
     * Create World plays a changed choice as it is shown again. A world that was opening is not
     * opened, and the player is put back on the world list.
     */
    @Override
    public void onClose() {
        if (mode == Mode.FIRST_OPEN) {
            PlatformClient.setScreen(
                parent instanceof SelectWorldScreen ? parent : new SelectWorldScreen(new TitleScreen()));
            return;
        }
        super.onClose();
        if (mode == Mode.CREATE_WORLD && !chosen.equals(initial)) {
            WorldAddons.choose((CreateWorldScreen) parent, chosen);
        }
    }

    @Override
    public void removed() {
        icons.release();
        super.removed();
    }
}
