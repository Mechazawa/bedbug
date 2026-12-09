package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.BedrockUnits;
import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.stream.IntStream;

/**
 * The jumps `minecraft:teleport` asks of an add-on entity: about at random, towards a target too far
 * off, and out of the way of a projectile.
 *
 * A pack gives how often to try, how likely each try is and the box to land in; what it is
 * describing is a mob that blinks about rather than walks, which Java has no component for but can
 * be asked to do outright. The two teleport times are seconds between tries and
 * `random_teleport_cube` is the whole width of the box on each axis, so a jump reaches half of it
 * from where the entity stands. A jump out of the light is priced apart from one out of the dark,
 * which is what makes an enderman's daylight blink more likely than its night one.
 */
final class Teleporting {
    /** As many places as Java's enderman tries before a projectile it could not get away from lands. */
    private static final int DODGE_TRIES = 64;

    private final AddonEntity owner;
    private int readyAt;

    Teleporting(AddonEntity owner) {
        this.owner = owner;
    }

    /**
     * Tries a jump once the time between tries is up.
     *
     * A try with a target further off than `target_distance` blocks is spent on closing that
     * distance instead, at `target_teleport_chance`, which is how an enderman crosses a field to
     * whoever looked at it. Java writes the same jump into its enderman, sixteen blocks at a time.
     */
    final void tick() {
        JsonObject body = owner.components().live("minecraft:teleport");
        if (body == null || owner.level().isClientSide() || owner.tickCount < readyAt) return;

        RandomSource random = owner.getRandom();
        readyAt = owner.tickCount + Goals.between(random,
            Math.max(1, Goals.ticks(body, "min_random_teleport_time", 0)),
            Math.max(1, Goals.ticks(body, "max_random_teleport_time", 20)));

        LivingEntity target = owner.getTarget();
        double reach = Json.number(body, "target_distance", 16);
        if (target != null && target.isAlive() && owner.distanceTo(target) > reach) {
            if (random.nextDouble() < Json.number(body, "target_teleport_chance", 1)) {
                Vec3 towards = target.position().subtract(owner.position()).normalize().scale(reach);
                jumpTo(owner.getX() + towards.x, owner.getY() + towards.y, owner.getZ() + towards.z);
            }
            return;
        }

        if (!Goals.flag(body, "random_teleports", true)) return;
        boolean lit = owner.level().getMaxLocalRawBrightness(owner.blockPosition()) > 7;
        double chance = lit ? Json.number(body, "light_teleport_chance", 0.01)
            : Json.number(body, "dark_teleport_chance", 0.01);
        if (random.nextDouble() <= chance) blink(body);
    }

    /**
     * Blinks out of the way of a projectile about to land, which costs the projectile its blow.
     *
     * `teleports_on_projectile_hit` asks for it and `projectile_filter` says which projectiles are
     * worth it, with the projectile as `other`. Java's enderman does the same for every projectile.
     */
    final boolean dodges(DamageSource source) {
        JsonObject teleport = owner.components().live("minecraft:teleport");
        if (teleport == null || !Goals.flag(teleport, "teleports_on_projectile_hit", false)) return false;
        if (!source.is(DamageTypeTags.IS_PROJECTILE)) return false;
        if (!Goals.filter(teleport, "projectile_filter").matches(new Filter.Context(owner,
            source.getDirectEntity(), source.getDirectEntity(), ServerHooks.state()))) {
            return false;
        }

        return IntStream.range(0, DODGE_TRIES).anyMatch(ignored -> blink(teleport));
    }

    /**
     * One jump to somewhere in `random_teleport_cube`, which is in blocks and centred on the entity.
     *
     * Like Bedrock's teleport, the jump drops to the first block below that stops movement and is
     * given up where the entity would stand inside a block or in a liquid, which `randomTeleport`
     * does for Java's enderman.
     */
    private boolean blink(JsonObject teleport) {
        Vec3 cube = BedrockUnits.blocks(teleport.get("random_teleport_cube"), new Vec3(32, 16, 32));
        RandomSource random = owner.getRandom();
        double x = owner.getX() + (random.nextDouble() - 0.5) * cube.x;
        double y = owner.getY() + (random.nextDouble() - 0.5) * cube.y;
        double z = owner.getZ() + (random.nextDouble() - 0.5) * cube.z;
        return jumpTo(x, y, z);
    }

    /**
     * Java's enderman jump, which drops from a target to the first block below it that stops
     * movement. Java starts that search under the block the target lies in, so a target inside a
     * floor one block thick dropped through it to the ground below. Such a target lands on the block.
     */
    private boolean jumpTo(double x, double y, double z) {
        BlockPos inside = BlockPos.containing(x, y, z);
        double landing = Platform.blocksMotion(owner.level().getBlockState(inside)) ? inside.getY() + 1 : y;
        return Platform.randomTeleport(owner, x, landing, z);
    }
}
