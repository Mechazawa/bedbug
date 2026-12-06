package at.ioexception.mcaddon.bedrock.behaviour;

import net.minecraft.world.entity.npc.villager.VillagerDataHolder;

/**
 * A villager a cure made, which takes its job the way Bedrock's `villager_v2` does in
 * `minecraft:entity_transformed`: it comes from the zombie villager's biome, an adult keeps the job
 * the zombie villager had, and a nitwit, which that event names no group for, is jobless.
 *
 * Java's `ResetProfession` takes the job of any villager that holds no job site and has never
 * traded, which a naturally spawned zombie villager has not, so a cured farmer was jobless on its
 * first tick. Bedrock takes a job only from a villager that lost the job site it held, so the kept
 * job is held until the villager claims a job site. Up to 26.1.2 Java also gives the villager the
 * biome it stands in rather than the zombie villager's.
 *
 * A cure goes this way only in a world whose add-on list turns on Bedrock behaviour for vanilla;
 * otherwise it is Java's own.
 */
public interface CuredVillager {
    void mcaddon$cured(VillagerDataHolder zombie);

    boolean mcaddon$keepsJob();
}
