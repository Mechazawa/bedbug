package at.ioexception.mcaddon.bedrock.behaviour;

/**
 * A villager a cure made, which takes its job the way Bedrock's `villager_v2` does in
 * `minecraft:entity_transformed`: an adult keeps the job the zombie villager had, and a nitwit,
 * which that event names no group for, is jobless.
 *
 * Java's `ResetProfession` takes the job of any villager that holds no job site and has never
 * traded, which a naturally spawned zombie villager has not, so a cured farmer was jobless on its
 * first tick. Bedrock takes a job only from a villager that lost the job site it held, so the kept
 * job is held until the villager claims a job site.
 */
public interface CuredVillager {
    void mcaddon$cured();

    boolean mcaddon$keepsJob();
}
