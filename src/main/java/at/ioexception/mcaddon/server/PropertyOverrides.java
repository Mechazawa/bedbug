package at.ioexception.mcaddon.server;

import at.ioexception.mcaddon.state.AddonState;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The entity properties a script has shown one player differently from everybody else.
 *
 * `Player.setPropertyOverrideForEntity` changes what that player's client draws an entity from and
 * nothing else: the entity's own value, which its behaviour and every other player read, stays as it
 * is. So an override is laid over the entity's values only as they are sent to that one player. It
 * is held for as long as the player is connected.
 */
public final class PropertyOverrides {
    private final Map<UUID, Map<UUID, Map<String, Object>>> byPlayer = new HashMap<>();

    PropertyOverrides() {
    }

    public void set(ServerPlayer player, Entity entity, String name, Object value) {
        byPlayer.computeIfAbsent(player.getUUID(), key -> new HashMap<>())
            .computeIfAbsent(entity.getUUID(), key -> new HashMap<>())
            .put(name, value);
        resend(player, entity);
    }

    public void remove(ServerPlayer player, Entity entity, String name) {
        Map<String, Object> overridden = byPlayer.getOrDefault(player.getUUID(), Map.of()).get(entity.getUUID());
        if (overridden == null || overridden.remove(name) == null) return;

        resend(player, entity);
    }

    public void clear(ServerPlayer player, Entity entity) {
        Map<UUID, Map<String, Object>> byEntity = byPlayer.get(player.getUUID());
        if (byEntity == null || byEntity.remove(entity.getUUID()) == null) return;

        resend(player, entity);
    }

    /** The entity's own values with this player's overrides laid over them. */
    public Map<String, Object> seenBy(ServerPlayer player, Entity entity, Map<String, Object> properties) {
        Map<String, Object> overridden = byPlayer.getOrDefault(player.getUUID(), Map.of()).get(entity.getUUID());
        if (overridden == null || overridden.isEmpty()) return properties;

        Map<String, Object> seen = new HashMap<>(properties);
        seen.putAll(overridden);
        return seen;
    }

    public void forget(ServerPlayer player) {
        byPlayer.remove(player.getUUID());
    }

    /** A player not tracking the entity is sent its values once they start to. */
    private void resend(ServerPlayer player, Entity entity) {
        AddonState state = ServerSession.of(player).state();
        if (state == null || !PlayerLookup.tracking(entity).contains(player)) return;

        EntityPropertySync.sendTo(player, entity, state);
    }
}
