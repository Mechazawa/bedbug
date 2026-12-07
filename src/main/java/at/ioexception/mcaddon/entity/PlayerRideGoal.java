package at.ioexception.mcaddon.entity;

import com.google.gson.JsonObject;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;

/**
 * `minecraft:behavior.player_ride_tamed` while a player rides: it holds the controls its
 * `control_flags` name, so the goals after it that need them wait until the player gets off.
 * Who may get on at all is answered in `AddonEntity.canAddPassenger`.
 */
final class PlayerRideGoal extends Goal {
    private final AddonEntity mob;

    PlayerRideGoal(AddonEntity mob, JsonObject component) {
        this.mob = mob;
        setFlags(Goals.controls(component));
    }

    @Override
    public boolean canUse() {
        return mob.getPassengers().stream().anyMatch(Player.class::isInstance);
    }
}
