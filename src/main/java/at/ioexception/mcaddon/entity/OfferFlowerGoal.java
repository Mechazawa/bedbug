package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.EnumSet;

/**
 * `minecraft:behavior.offer_flower`: holding a flower out to a villager, which is Java's iron golem
 * `OfferFlowerGoal` with the pack's numbers.
 *
 * While `filters` hold, at `chance_to_start` a tick, the entity picks the nearest villager inside
 * `search_area` round its box and looks at it for `max_offer_flower_duration` seconds, turning its
 * head at most `max_head_rotation_y` and `max_rotation_x` degrees a tick. While it does,
 * `minecraft:behavior.take_flower` sees it offering, and taking the flower ends the offer.
 */
final class OfferFlowerGoal extends Goal {
    /** How often the selector asks a goal that is not running whether it may start. */
    private static final int ASKED_EVERY = 2;

    private final AddonEntity mob;
    private final Filter filters;
    private final double chance;
    private final Vec3 searchArea;
    private final int duration;
    private final float maxYaw;
    private final float maxPitch;
    private Villager villager;

    OfferFlowerGoal(AddonEntity mob, JsonObject component) {
        this.mob = mob;
        this.filters = Goals.filter(component, "filters");
        this.chance = BedrockUnits.chanceOverTicks(Json.number(component, "chance_to_start", 0.000125),
            ASKED_EVERY);
        this.searchArea = BedrockUnits.blocks(component.get("search_area"), new Vec3(6, 2, 6));
        this.duration = Goals.ticks(component, "max_offer_flower_duration", 20);
        this.maxYaw = (float) Json.number(component, "max_head_rotation_y", 30);
        this.maxPitch = (float) Json.number(component, "max_rotation_x", 30);
        setFlags(EnumSet.of(Goal.Flag.MOVE, Goal.Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (mob.getRandom().nextDouble() >= chance) return false;
        if (!filters.matches(new Filter.Context(mob, null, null, ServerHooks.state()))) return false;

        villager = mob.level().getEntitiesOfClass(Villager.class,
                mob.getBoundingBox().inflate(searchArea.x, searchArea.y, searchArea.z))
            .stream()
            .min(Comparator.comparingDouble(mob::distanceToSqr))
            .orElse(null);
        return villager != null;
    }

    @Override
    public boolean canContinueToUse() {
        return villager != null && villager.isAlive() && mob.offersFlower();
    }

    @Override
    public void start() {
        mob.holdOutFlower(duration);
    }

    @Override
    public void stop() {
        mob.holdOutFlower(0);
        villager = null;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        mob.getLookControl().setLookAt(villager, maxYaw, maxPitch);
    }
}
