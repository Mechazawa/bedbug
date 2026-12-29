package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.AddonInstall;
import at.ioexception.mcaddon.pack.BedrockPack;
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
import java.util.stream.Stream;

/**
 * What a drop of add-on files does, before and after: a card per file with the add-on's icon, name,
 * version and packs and what installing it does, in green, yellow for a wait and red for a refusal,
 * with Install, which names how many it installs and is off when none can, and Cancel; then what
 * became of each, with a button in the card of a new add-on that turns it on in the single player
 * world that is open. Both lists put the refused files last. The heading, the question and the button
 * say Update in place of Install where each add-on installed is an update.
 */
public final class AddonDropScreen extends ColumnScreen {
    private final List<DroppedAddon> dropped;
    private final AddonInstall.Outcome outcome;
    private final Set<UUID> turnedOn = new HashSet<>();
    private final PackIcons icons = new PackIcons();

    private AddonDropScreen(Screen parent, List<DroppedAddon> dropped, AddonInstall.Outcome outcome) {
        super(Component.translatable(onlyUpdates(outcome == null ? dropped.stream().map(DroppedAddon::verdict)
            : outcome.results().stream().map(AddonInstall.Result::became))
            ? "mcaddon.drop.title.update" : "mcaddon.drop.title"), parent);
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
            String question = onlyUpdates(dropped.stream().map(DroppedAddon::verdict)) ? "mcaddon.drop.confirm.update"
                : "mcaddon.drop.confirm";
            text(Component.translatable(installable() == 0 ? "mcaddon.drop.nothing" : question).getString());
            gap();
            dropped.stream()
                .sorted(Comparator.comparing(addon -> addon.verdict() == DroppedAddon.Verdict.REFUSED))
                .forEach(addon -> {
                    List<Card.Line> lines = described(addon, addon.message());
                    lines.add(new Card.Line(addon.message(), addon.verdict().colour()));
                    addon.warnings().forEach(warning -> lines.add(new Card.Line(warning, Card.YELLOW)));
                    card(icons.of(addon.icon()), lines, addon.verdict() == DroppedAddon.Verdict.REFUSED, List.of());
                });
            return;
        }
        outcome.results().stream()
            .sorted(Comparator.comparing(result -> result.became() == DroppedAddon.Verdict.REFUSED))
            .forEach(result -> {
                List<Card.Line> lines = described(result.addon(), result.outcome());
                boolean turnsOn = outcome.world() != null && result.playable();
                lines.add(new Card.Line(turnsOn && turnedOn.contains(result.addon().uuid())
                    ? Component.translatable("mcaddon.drop.done.new_in_world.on") : result.outcome(),
                    result.became().colour()));
                card(icons.of(result.addon().icon()), lines, result.became() == DroppedAddon.Verdict.REFUSED,
                    turnsOn && !turnedOn.contains(result.addon().uuid())
                        ? List.of(turnOnButton(result.addon().uuid())) : List.of());
            });
        if (outcome.results().stream().anyMatch(result -> result.playable()
            || result.became() == DroppedAddon.Verdict.AFTER_RESTART)) {
            text(Component.translatable("mcaddon.drop.other_worlds").getString(), Card.GREY);
        }
    }

    /**
     * The add-on's name and version, unless the message under it names the file already, and a grey
     * line naming its packs where it has any.
     */
    private static List<Card.Line> described(DroppedAddon addon, Component message) {
        List<Card.Line> lines = new ArrayList<>();
        if (!message.getString().contains(addon.title())) {
            lines.add(new Card.Line(Component.literal(addon.title()), Card.WHITE));
        }
        if (!addon.packs().isEmpty()) lines.add(new Card.Line(contents(addon.packs()), Card.GREY));
        return lines;
    }

    /** `Contains: behavior pack, resource pack`, naming the kind of each pack, the behavior packs first. */
    static Component contents(List<BedrockPack> packs) {
        String kinds = packs.stream()
            .sorted(Comparator.comparing(pack -> pack.role() != PackRole.BEHAVIOUR))
            .map(pack -> Component.translatable(pack.role() == PackRole.RESOURCE
                ? "mcaddon.drop.pack.resource" : "mcaddon.drop.pack.behaviour").getString())
            .collect(Collectors.joining(", "));
        return Component.translatable("mcaddon.drop.packs", kinds);
    }

    /** Writes the add-on on in the open world's list, which it plays from the next time the world opens. */
    private Button turnOnButton(UUID uuid) {
        return Button.builder(Component.translatable("mcaddon.drop.turn_on"), pressed -> {
            WorldAddonList.read(outcome.world()).orElseGet(() -> new WorldAddonList(List.of()))
                .with(uuid, true).write(outcome.world());
            turnedOn.add(uuid);
            rebuildWidgets();
        }).build();
    }

    /**
     * Whether every add-on that is not refused is an update, and there is one: such a drop changes nothing
     * until the next start, so its question, button and heading say Update.
     */
    private static boolean onlyUpdates(Stream<DroppedAddon.Verdict> verdicts) {
        List<DroppedAddon.Verdict> kept = verdicts.filter(verdict -> verdict != DroppedAddon.Verdict.REFUSED).toList();
        return !kept.isEmpty() && kept.stream().allMatch(verdict -> verdict == DroppedAddon.Verdict.UPDATE);
    }

    /** How many of the dropped add-ons Install installs or stages. */
    private long installable() {
        return dropped.stream().filter(addon -> addon.verdict() != DroppedAddon.Verdict.REFUSED).count();
    }

    @Override
    List<Button> footer() {
        if (outcome != null) return super.footer();
        long count = installable();
        String key = onlyUpdates(dropped.stream().map(DroppedAddon::verdict)) ? "mcaddon.drop.update_button"
            : "mcaddon.drop.install";
        Button install = Button.builder(count == 1 ? Component.translatable(key)
                : Component.translatable(key + ".many", count),
            button -> AddonInstall.install(parent, dropped)).build();
        install.active = count > 0;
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
