package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;

import java.util.function.Predicate;

/**
 * `minecraft:dweller`: the points of interest an inhabitant claims, in Java's own point of interest
 * manager, the way Java's villager claims a home, a meeting point and a job site.
 *
 * An entity whose `dweller_role` is `inhabitant` and which `can_find_poi` takes a ticket on the
 * nearest free bed, bell and job site within Java's villager search range, every
 * `update_interval_base` plus up to `update_interval_variant` ticks, and holds each until it dies.
 * A `preferred_profession` narrows the job site to that profession's. Java's villagers and other
 * dwellers then pass over what it holds.
 *
 * A `defender` counts as an iron golem to the villagers that see it (`GolemSensorMixin`), and a
 * `passive` dweller as a cat to the cat spawner's count of a village's cats (`CatSpawnerMixin`).
 */
public final class Dwelling {
    /** Every vanilla dweller checks every 60 ticks plus up to 40, and Mojang states no default. */
    private static final int BASE = 60;
    private static final int VARIANT = 40;

    /** The part a dweller plays in its village, as `dweller_role` names it. */
    public enum Role {
        INHABITANT, DEFENDER, HOSTILE, PASSIVE;

        private static Role named(String name) {
            return name == null ? null : switch (name) {
                case "inhabitant" -> INHABITANT;
                case "defender" -> DEFENDER;
                case "hostile" -> HOSTILE;
                case "passive" -> PASSIVE;
                default -> null;
            };
        }

        /** The role an add-on entity's live `minecraft:dweller` gives it, or null. */
        public static Role of(Entity entity) {
            Dwelling dwelling = entity instanceof AddonEntity mob
                ? tryFrom(mob.components().live("minecraft:dweller")) : null;
            return dwelling == null ? null : dwelling.role;
        }
    }

    private final boolean findsPoi;
    private final Role role;
    private final int base;
    private final int variant;
    private final Predicate<Holder<PoiType>> jobSite;

    private Dwelling(JsonObject component) {
        this.findsPoi = Json.flag(component, "can_find_poi", false);
        String role = Json.text(component, "dweller_role", null);
        this.role = Role.named(role == null ? Json.text(component, "dwelling_role", null) : role);
        this.base = (int) Json.number(component, "update_interval_base", BASE);
        this.variant = (int) Json.number(component, "update_interval_variant", VARIANT);
        this.jobSite = profession(Json.text(component, "preferred_profession", null));
    }

    static Dwelling tryFrom(JsonObject component) {
        return component == null ? null : new Dwelling(component);
    }

    /** Ticks until the next look round the dwelling. */
    int interval(RandomSource random) {
        return Math.max(1, base) + random.nextInt(Math.max(0, variant) + 1);
    }

    void claim(AddonEntity mob) {
        if (!findsPoi || role != Role.INHABITANT || !(mob.level() instanceof ServerLevel level)) return;

        mob.claims().take(level, PoiClaims.HOME, type -> type.is(PoiTypes.HOME));
        mob.claims().take(level, PoiClaims.MEETING, type -> type.is(PoiTypes.MEETING));
        mob.claims().take(level, PoiClaims.JOB_SITE, jobSite);
    }

    /**
     * The job sites a Bedrock profession name takes, through Java's profession of that name. Four
     * names are written apart in Bedrock; a name Java has no profession for takes any job site.
     */
    private static Predicate<Holder<PoiType>> profession(String bedrock) {
        Predicate<Holder<PoiType>> any = type -> type.is(PoiTypeTags.ACQUIRABLE_JOB_SITE);
        if (bedrock == null) return any;

        String java = bedrock.equals("stone_mason") ? "mason" : bedrock.replace("_", "");
        return BuiltInRegistries.VILLAGER_PROFESSION.getOptional(Identifier.withDefaultNamespace(java))
            .map(found -> found.acquirableJobSite())
            .orElse(any);
    }
}
