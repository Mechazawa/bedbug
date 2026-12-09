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

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What a drop of add-on files does, before and after: each add-on with its packs and what installing
 * it does, and Install and Cancel; then what became of each, with a switch that turns a new add-on on
 * in the single player world that is open.
 */
public final class AddonDropScreen extends ColumnScreen {
    private final List<DroppedAddon> dropped;
    private final AddonInstall.Outcome outcome;
    private final Set<UUID> turnedOn = new HashSet<>();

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
            dropped.forEach(addon -> {
                describe(addon);
                text(addon.message().getString());
                addon.warnings().forEach(warning -> text(warning.getString()));
                gap();
            });
            return;
        }
        outcome.results().forEach(result -> {
            describe(result.addon());
            text(result.outcome().getString());
            if (outcome.world() != null && result.playable()) turnOnButton(result.addon().uuid());
            gap();
        });
        if (outcome.results().stream().anyMatch(result -> result.playable()
            || result.addon().verdict() == DroppedAddon.Verdict.AFTER_RESTART)) {
            text(Component.translatable("mcaddon.drop.other_worlds").getString());
        }
    }

    /** The add-on's name and version and each of its packs. */
    private void describe(DroppedAddon addon) {
        text(addon.title());
        addon.packs().forEach(pack -> text(Component.translatable(pack.role() == PackRole.RESOURCE
            ? "mcaddon.addons.pack.resources" : "mcaddon.addons.pack.behaviour", nameOf(pack)).getString()));
    }

    private static String nameOf(BedrockPack pack) {
        return pack.displayName() + " " + pack.manifest().version();
    }

    /** Writes the add-on on in the open world's list, which it plays from the next time the world opens. */
    private void turnOnButton(UUID uuid) {
        boolean on = turnedOn.contains(uuid);
        Button button = widget(Button.builder(Component.translatable(on ? "mcaddon.drop.turned_on"
                : "mcaddon.drop.turn_on"), pressed -> {
                    WorldAddonList.read(outcome.world()).orElseGet(() -> new WorldAddonList(List.of()))
                        .with(uuid, true).write(outcome.world());
                    turnedOn.add(uuid);
                    rebuildWidgets();
                })
            .bounds(left(), 0, WIDTH, BUTTON_HEIGHT).build());
        button.active = !on;
        nextRow();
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
}
