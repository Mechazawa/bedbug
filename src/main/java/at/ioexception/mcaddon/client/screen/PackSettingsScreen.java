package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.PlayerPackSettings;
import at.ioexception.mcaddon.pack.PackManifest;
import at.ioexception.mcaddon.pack.PackRole;
import at.ioexception.mcaddon.pack.PackSettings;
import at.ioexception.mcaddon.registry.ActiveAddons;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * One add-on's settings, drawn from its manifests the way Bedrock draws them: labels, toggles,
 * sliders and dropdowns, in the order the pack lists them.
 *
 * A behaviour pack's settings are the world's. They are shown as the server last told this client
 * and changed by asking the server, so they stay greyed out unless the server says this player may
 * change them, and outside a world. A resource pack's settings are the player's own and change here
 * at once.
 */
public final class PackSettingsScreen extends ColumnScreen {
    private final AddonEntry addon;
    private final List<Runnable> shown = new ArrayList<>();
    private boolean drawnChangeable;

    PackSettingsScreen(Screen parent, AddonEntry addon) {
        super(Component.translatable("mcaddon.settings.title", addon.converted().displayName()), parent);
        this.addon = addon;
    }

    @Override
    public void added() {
        super.added();
        PlayerPackSettings.ask();
    }

    /**
     * The server answered: every control shows the value it holds now, and the screen is laid out
     * again when whether this player may change the world's settings has changed.
     */
    public void told() {
        if (drawnChangeable != PlayerPackSettings.mayChangeWorld()) {
            rebuildWidgets();
        } else {
            shown.forEach(Runnable::run);
        }
    }

    @Override
    protected void fill() {
        shown.clear();
        drawnChangeable = PlayerPackSettings.mayChangeWorld();
        section(PackRole.BEHAVIOUR);
        section(PackRole.RESOURCE);
    }

    private void section(PackRole role) {
        List<PackManifest.Setting> settings = addon.converted().packs().stream()
            .filter(pack -> pack.role() == role)
            .flatMap(pack -> pack.manifest().settings().stream())
            .toList();
        if (settings.isEmpty()) return;

        boolean world = role == PackRole.BEHAVIOUR;
        heading(Component.translatable(world ? "mcaddon.settings.world" : "mcaddon.settings.player").getString());
        if (world && !PlayerPackSettings.connected()) {
            text(Component.translatable("mcaddon.settings.world.closed").getString(), Card.GREY);
        } else if (world && !played()) {
            text(Component.translatable("mcaddon.settings.world.not_played").getString(), Card.GREY);
        } else if (world && !drawnChangeable) {
            text(Component.translatable("mcaddon.settings.world.refused").getString(), Card.GREY);
        }
        skip(HEADING_GAP);
        settings.forEach(setting -> control(setting, world));
        gap();
    }

    private void control(PackManifest.Setting declared, boolean world) {
        if (declared.name() == null) {
            text(Component.translatable(declared.text()).getString());
            return;
        }

        PackSettings layer = world ? PackSettings.TOLD : PackSettings.CHOSEN;
        boolean changeable = !world || drawnChangeable && played();
        switch (declared.type()) {
            case "toggle" -> {
                Button toggle = widget(Button.builder(Component.empty(), button ->
                        change(world, declared, new JsonPrimitive(!layer.of(declared).enabled())))
                    .bounds(left(), 0, WIDTH, BUTTON_HEIGHT).build());
                show(() -> toggle.setMessage(labelled(declared, Component.translatable(
                    layer.of(declared).enabled() ? "mcaddon.settings.on" : "mcaddon.settings.off"))));
                toggle.active = changeable;
            }
            case "dropdown" -> {
                Button dropdown = widget(Button.builder(Component.empty(), button ->
                        change(world, declared, new JsonPrimitive(following(layer.of(declared)))))
                    .bounds(left(), 0, WIDTH, BUTTON_HEIGHT).build());
                show(() -> dropdown.setMessage(labelled(declared, chosenText(layer.of(declared)))));
                dropdown.active = changeable;
            }
            case "slider" -> {
                SettingSlider slider = widget(new SettingSlider(declared, layer, world));
                show(slider::showHeld);
                slider.active = changeable;
            }
            default -> {
                return;
            }
        }
        nextRow();
    }

    /** Whether the world plays this add-on, which is the only way its settings reach the world. */
    private boolean played() {
        return ActiveAddons.active().converted().stream()
            .anyMatch(one -> one.root().equals(addon.converted().root()));
    }

    private void show(Runnable shows) {
        shows.run();
        shown.add(shows);
    }

    private void change(boolean world, PackManifest.Setting setting, JsonElement value) {
        if (world) {
            PlayerPackSettings.propose(setting.name(), value);
        } else {
            PlayerPackSettings.choose(setting, value);
            shown.forEach(Runnable::run);
        }
    }

    private static Component labelled(PackManifest.Setting setting, Component value) {
        return Component.translatable("mcaddon.settings.value", Component.translatable(setting.text()), value);
    }

    /** The option after the one a dropdown holds, the first again after the last. */
    private static String following(PackManifest.Setting dropdown) {
        List<PackManifest.Setting.Option> options = dropdown.options();
        if (options.isEmpty()) return dropdown.value() == null ? "" : dropdown.value().getAsString();

        int held = options.stream().map(PackManifest.Setting.Option::name).toList()
            .indexOf(dropdown.value() == null ? "" : dropdown.value().getAsString());
        return options.get((held + 1) % options.size()).name();
    }

    private static Component chosenText(PackManifest.Setting dropdown) {
        return dropdown.options().stream()
            .filter(option -> dropdown.selected(option.name()))
            .findFirst()
            .<Component>map(option -> Component.translatable(option.text()))
            .orElse(Component.empty());
    }

    /**
     * A slider over a setting's range that stops on its steps, showing the value and not a
     * fraction. Moving it changes the setting only when it lands on another step. A world's slider
     * dragged with the pointer asks the server once, as it is let go, and keeps to the pointer while
     * the server's answers to earlier changes arrive.
     */
    private final class SettingSlider extends AbstractSliderButton {
        private final PackManifest.Setting declared;
        private final PackSettings layer;
        private final boolean world;
        private final double low;
        private final double high;
        private boolean held;

        SettingSlider(PackManifest.Setting declared, PackSettings layer, boolean world) {
            super(left(), 0, WIDTH, BUTTON_HEIGHT, Component.empty(), 0);
            this.declared = declared;
            this.layer = layer;
            this.world = world;
            this.low = Double.isFinite(declared.min()) ? declared.min() : 0;
            this.high = Double.isFinite(declared.max()) && declared.max() > low ? declared.max() : low + 1;
        }

        /** Moves the slider to the value the setting holds, without changing the setting. */
        void showHeld() {
            if (held) return;
            value = Math.clamp((layer.of(declared).number() - low) / (high - low), 0, 1);
            updateMessage();
        }

        private double pointedAt() {
            return declared.with(new JsonPrimitive(low + value * (high - low))).number();
        }

        @Override
        protected void updateMessage() {
            double shown = pointedAt();
            setMessage(labelled(declared, Component.literal(
                shown == Math.rint(shown) ? String.valueOf((long) shown) : String.valueOf(shown))));
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            held = world;
            super.onClick(event, doubleClick);
        }

        @Override
        public void onRelease(MouseButtonEvent event) {
            super.onRelease(event);
            if (!held) return;
            held = false;
            applyValue();
        }

        @Override
        protected void applyValue() {
            if (held) return;
            if (pointedAt() != layer.of(declared).number()) {
                change(world, declared, new JsonPrimitive(pointedAt()));
            }
        }
    }
}
