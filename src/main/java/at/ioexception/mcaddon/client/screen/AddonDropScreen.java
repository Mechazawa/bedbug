package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.AddonInstall;
import at.ioexception.mcaddon.pack.PackRole;
import at.ioexception.mcaddon.resource.DroppedAddon;
import at.ioexception.mcaddon.state.WorldAddonList;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * What a drop of add-on files does, before and after: a card per file with the add-on's icon, name,
 * version and packs and what installing it does, in green, yellow for a wait and red for a refusal,
 * with Install and Cancel; then what became of each, with a switch in the card of a new add-on that
 * turns it on in the single player world that is open. Both lists put the refused files last.
 */
public final class AddonDropScreen extends ColumnScreen {
    private final List<DroppedAddon> dropped;
    private final AddonInstall.Outcome outcome;
    private final Set<UUID> turnedOn = new HashSet<>();
    private final PackIcons icons = new PackIcons();

    private AddonDropScreen(Screen parent, List<DroppedAddon> dropped, AddonInstall.Outcome outcome) {
        super(Component.translatable("mcaddon.drop.title"), parent);
        this.dropped = dropped;
        this.outcome = outcome;
    }

    /** Asks whether to install what was dropped. */
    public static AddonDropScreen confirm(Screen parent, List<DroppedAddon> dropped) {
        return new AddonDropScreen(parent, dropped, null);
    }

    /** Says what became of each add-on. */
    public static AddonDropScreen outcome(Screen parent, AddonInstall.Outcome outcome) {
        return new AddonDropScreen(parent, outcome.results().stream().map(AddonInstall.Result::addon).toList(),
            outcome);
    }

    @Override
    protected void fill() {
        if (outcome == null) {
            text(Component.translatable("mcaddon.drop.confirm").getString());
            gap();
            dropped.stream()
                .sorted(Comparator.comparing(addon -> addon.verdict() == DroppedAddon.Verdict.REFUSED))
                .forEach(addon -> {
                    List<Card.Line> lines = described(addon);
                    lines.add(new Card.Line(addon.message(), addon.verdict().colour()));
                    addon.warnings().forEach(warning -> lines.add(new Card.Line(warning, Card.YELLOW)));
                    card(icons.of(addon.icon()), lines, addon.verdict() == DroppedAddon.Verdict.REFUSED, List.of());
                });
            return;
        }
        outcome.results().stream()
            .sorted(Comparator.comparing(result -> result.became() == DroppedAddon.Verdict.REFUSED))
            .forEach(result -> {
                List<Card.Line> lines = described(result.addon());
                boolean turnsOn = outcome.world() != null && result.playable();
                lines.add(new Card.Line(turnsOn && turnedOn.contains(result.addon().uuid())
                    ? Component.translatable("mcaddon.drop.done.new_in_world.on") : result.outcome(),
                    result.became().colour()));
                card(icons.of(result.addon().icon()), lines, result.became() == DroppedAddon.Verdict.REFUSED,
                    turnsOn ? List.of(turnOnButton(result.addon().uuid())) : List.of());
            });
        if (outcome.results().stream().anyMatch(result -> result.playable()
            || result.became() == DroppedAddon.Verdict.AFTER_RESTART)) {
            text(Component.translatable("mcaddon.drop.other_worlds").getString(), Card.GREY);
        }
    }

    /** The add-on's name and version, and a grey line naming its packs where it has any. */
    private static List<Card.Line> described(DroppedAddon addon) {
        List<Card.Line> lines = new ArrayList<>();
        lines.add(new Card.Line(Component.literal(addon.title()), Card.WHITE));
        if (!addon.packs().isEmpty()) {
            String kinds = addon.packs().stream()
                .map(pack -> Component.translatable(pack.role() == PackRole.RESOURCE
                    ? "mcaddon.drop.pack.resource" : "mcaddon.drop.pack.behaviour").getString())
                .collect(Collectors.joining(", "));
            lines.add(new Card.Line(Component.translatable("mcaddon.drop.packs", kinds), Card.GREY));
        }
        return lines;
    }

    /** Writes the add-on on in the open world's list, which it plays from the next time the world opens. */
    private Button turnOnButton(UUID uuid) {
        boolean on = turnedOn.contains(uuid);
        Button button = Button.builder(Component.translatable(on ? "mcaddon.drop.turned_on"
                : "mcaddon.drop.turn_on"), pressed -> {
                    WorldAddonList.read(outcome.world()).orElseGet(() -> new WorldAddonList(List.of()))
                        .with(uuid, true).write(outcome.world());
                    turnedOn.add(uuid);
                    rebuildWidgets();
                })
            .build();
        button.active = !on;
        return button;
    }

    @Override
    List<Button> footer() {
        if (outcome != null) return super.footer();
        Button install = Button.builder(Component.translatable("mcaddon.drop.install"),
            button -> AddonInstall.install(parent, dropped)).build();
        install.active = dropped.stream().anyMatch(addon -> addon.verdict() != DroppedAddon.Verdict.REFUSED);
        return List.of(install, Button.builder(CommonComponents.GUI_CANCEL, button -> onClose()).build());
    }

    /** A list of add-ons the drop came from shows the new ones, which Create World plays. */
    @Override
    public void onClose() {
        if (outcome != null && parent instanceof AddonsScreen addons) addons.installed(outcome.playable());
        super.onClose();
    }

    @Override
    public void removed() {
        icons.release();
        super.removed();
    }
}
