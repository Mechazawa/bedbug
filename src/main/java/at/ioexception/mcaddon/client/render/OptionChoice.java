package at.ioexception.mcaddon.client.render;

import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;

import java.util.List;
import java.util.function.Consumer;

/** A value of one of the mod's choice options, saved by its serialized name. */
public interface OptionChoice extends StringRepresentable {
    default Component label() {
        return Component.translatable("options.mcaddon.choice." + getSerializedName());
    }

    static <E extends Enum<E> & OptionChoice> OptionInstance<E> option(String key,
        OptionInstance.TooltipSupplier<E> tooltip, E[] values, E initial, Consumer<E> changed) {
        return new OptionInstance<>(key, tooltip, (caption, value) -> value.label(),
            new OptionInstance.Enum<>(List.of(values), StringRepresentable.fromEnum(() -> values)), initial,
            changed::accept);
    }
}
