package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;

import java.util.List;

/**
 * How the Bedbug Vibrant shader pack draws reflections, which Bedrock draws only under Vibrant
 * Visuals. Off by default, as in Bedrock's default graphics.
 */
public enum Reflections implements StringRepresentable {
    OFF("off"),
    SCREEN_SPACE("screen_space"),
    RAY_TRACED("ray_traced");

    public static final String KEY = "options.mcaddon.reflections";
    public static final OptionInstance<Reflections> OPTION = new OptionInstance<>(KEY,
        OptionInstance.cachedConstantTooltip(Component.translatable(KEY + ".tooltip")),
        (caption, value) -> value.label(),
        new OptionInstance.Enum<>(List.of(values()), StringRepresentable.fromEnum(Reflections::values)), OFF,
        value -> { });

    private final String name;

    Reflections(String name) {
        this.name = name;
    }

    @Override
    public String getSerializedName() {
        return name;
    }

    public Component label() {
        return Component.translatable(KEY + "." + name);
    }
}
