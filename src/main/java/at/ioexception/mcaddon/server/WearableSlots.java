package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.platform.PlatformRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The slots some registered item may be worn in by each entity type, worked out the first time a
 * type is asked about. Item components and entity type tags come with the server's data, so the
 * answers last until that data is loaded again.
 */
public final class WearableSlots {
    private final Map<EntityType<?>, Set<EquipmentSlot>> byType = new ConcurrentHashMap<>();

    public Set<EquipmentSlot> of(EntityType<?> type) {
        return byType.computeIfAbsent(type, PlatformRegistries::slotsItemsAllow);
    }

    void forget() {
        byType.clear();
    }
}
