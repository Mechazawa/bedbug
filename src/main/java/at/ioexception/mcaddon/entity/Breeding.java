package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.registry.AddonEntities;
import at.ioexception.mcaddon.registry.AddonItems;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.Objects;
import java.util.Set;

/**
 * How an add-on entity breeds, which `minecraft:breedable` and `minecraft:offspring` state.
 *
 * Bedrock states breeding as a component naming the items and the offspring; Java writes the same
 * behaviour into `Animal`, which a pack's entity is not one of, so the part of it a pack describes is
 * carried out here: the food that puts the entity in the mood, the mate it pairs with, the rest after
 * and the kind that is born.
 */
public final class Breeding {
    /** The widest radius Bedrock lets `environment_requirements` search. */
    private static final int SEARCH_LIMIT = 16;

    /** How long food keeps an entity in the mood, which is the thirty seconds Java's animals get. */
    private static final int LOVE_TICKS = 600;

    private final AddonEntity owner;
    /** How long this entity stays willing to breed, counted in its own ticks. */
    private int inLoveUntil;
    /** When this entity may be put in the mood again after it last bred, in ticks of its own age. */
    private int readyAt;

    Breeding(AddonEntity owner) {
        this.owner = owner;
    }

    /** Being handed one of the foods a pack said puts this entity in the mood. */
    final boolean feed(Player player, InteractionHand hand) {
        JsonObject breedable = owner.components().live("minecraft:breedable");
        if (breedable == null || !isFood(breedable, player.getItemInHand(hand))) return false;
        if (!willing(breedable, player)) return false;

        if (!player.getAbilities().instabuild) player.getItemInHand(hand).shrink(1);
        inLoveUntil = owner.tickCount + LOVE_TICKS;
        for (int i = 0; i < 7; i++) {
            owner.level().addParticle(ParticleTypes.HEART,
                owner.getRandomX(1), owner.getRandomY() + 0.5, owner.getRandomZ(1), 0, 0, 0);
        }
        return true;
    }

    /** Whether one of the items the pack named as breeding food is what was offered. */
    private static boolean isFood(JsonObject breedable, ItemStack offered) {
        JsonArray items = breedable.getAsJsonArray("breed_items");
        if (items == null || offered.isEmpty()) return false;

        String id = AddonItems.identifierOf(offered.getItem());
        for (JsonElement item : items) {
            if (item.isJsonPrimitive() && AddonEntity.names(item.getAsString(), id)) return true;
        }
        return false;
    }

    /**
     * Whether food may put the entity in the mood at all, which every condition
     * `minecraft:breedable` states has to allow.
     *
     * `require_tame` is yes unless a pack says otherwise, so an entity nobody owns refuses the food
     * of a pack that never mentions it, and Mojang's own breedable entities each write it out.
     */
    private boolean willing(JsonObject breedable, Player feeder) {
        if (owner.tickCount < readyAt) return false;
        if (Goals.flag(breedable, "require_tame", true) && owner.ownerUuid() == null) return false;
        if (Goals.flag(breedable, "require_full_health", false) && owner.getHealth() < owner.getMaxHealth()) {
            return false;
        }
        if (!Goals.flag(breedable, "allow_sitting", false) && owner.getPose() == Pose.SITTING) {
            return false;
        }
        return Goals.filter(breedable, "love_filters")
                .matches(new Filter.Context(owner, feeder, feeder, ServerHooks.state()))
            && environmentAllows(breedable);
    }

    /** `environment_requirements`: enough of the named blocks within the radius, for each entry. */
    private boolean environmentAllows(JsonObject breedable) {
        BlockPos at = owner.blockPosition();
        for (JsonElement element : Json.list(breedable, "environment_requirements")) {
            if (!element.isJsonObject()) continue;

            JsonObject requirement = element.getAsJsonObject();
            Set<Block> wanted = Goals.blocks(requirement, "blocks");
            int radius = (int) Math.max(0, Math.min(SEARCH_LIMIT, Json.number(requirement, "radius", 0)));
            long found = BlockPos.betweenClosedStream(
                    at.offset(-radius, -radius, -radius), at.offset(radius, radius, radius))
                .filter(position -> wanted.contains(owner.level().getBlockState(position).getBlock()))
                .count();
            if (found < Json.number(requirement, "count", 1)) return false;
        }
        return true;
    }

    /**
     * Whether `breeds_with` names the kind the other entity is.
     *
     * Mojang writes it as a map from each mate to the event breeding with it raises, and the
     * schema as a list of objects naming `mate_type`; either names who this entity pairs with.
     */
    public boolean pairsWith(AddonEntity other) {
        return entryFor(other) != null;
    }

    /**
     * Breeds with the mate, and answers whether a child is born where the two stand.
     *
     * The event `breeds_with` names for the mate is raised, which is how a pack makes its entity
     * pregnant, and `causes_pregnancy` is that event carrying the child instead of one being born.
     * The entity then rests for `breed_cooldown` seconds before food works on it again.
     */
    public boolean conceive(AddonEntity mate) {
        JsonObject breedable = owner.components().live("minecraft:breedable");
        JsonElement entry = entryFor(mate);
        rest();

        String event = entry == null || !entry.isJsonObject() ? null
            : entry.getAsJsonObject().has("breed_event")
                ? Goals.event(entry.getAsJsonObject(), "breed_event")
                : Goals.text(entry.getAsJsonObject(), "event");
        owner.raiseEvent(event);
        return !Goals.flag(breedable, "causes_pregnancy", false);
    }

    /** Leaves the mood and waits out `breed_cooldown`, whose seconds Bedrock defaults to sixty. */
    public void rest() {
        inLoveUntil = 0;
        readyAt = owner.tickCount + Goals.ticks(owner.components().live("minecraft:breedable"), "breed_cooldown", 60);
    }

    /** The `breeds_with` entry naming the other entity's kind, or null where none does. */
    private JsonElement entryFor(AddonEntity other) {
        JsonObject breedable = owner.components().live("minecraft:breedable");
        JsonElement listed = breedable == null ? null : breedable.get("breeds_with");
        if (listed == null) return null;

        String kind = BuiltInRegistries.ENTITY_TYPE.getKey(other.getType()).toString();
        if (listed.isJsonObject() && !listed.getAsJsonObject().has("mate_type")) {
            return listed.getAsJsonObject().get(kind);
        }
        return Json.list(breedable, "breeds_with").stream()
            .filter(JsonElement::isJsonObject)
            .filter(entry -> kind.equals(Goals.text(entry.getAsJsonObject(), "mate_type")))
            .findFirst()
            .orElse(null);
    }

    /** Whether the food `minecraft:breedable` names has put this entity in the mood. */
    public boolean inTheMood() {
        return inLoveUntil > owner.tickCount;
    }

    /** A pack's controller reads being in the mood back as `q.is_in_love`. */
    final void publish() {
        if (!owner.components().has("minecraft:breedable")) return;

        boolean inLove = inTheMood();
        if (inLove != Boolean.TRUE.equals(owner.value("is_in_love"))) owner.setValue("is_in_love", inLove);
    }

    /**
     * What a pack says is born, or another of the same kind when it says nothing.
     *
     * A pack names the child in three places: `minecraft:offspring` names it outright, its
     * `offspring_pairs` name one per pair of parents, and `minecraft:breedable` names one per mate.
     * All three are the same statement, so whichever the pack wrote is taken.
     */
    public EntityType<?> offspringType() {
        JsonObject component = owner.components().live("minecraft:offspring");
        String named = component == null ? null : Json.text(component, "identifier", null);

        if (named == null) named = firstNamed(component, "offspring_pairs", "baby");
        if (named == null) {
            named = firstNamed(owner.components().live("minecraft:breedable"), "breeds_with", "baby_type");
        }
        return named == null ? owner.getType() : AddonEntities.typeOf(named.split("<")[0]);
    }

    /** The first entity a list of entries names under the given field. */
    private static String firstNamed(JsonObject body, String list, String field) {
        return Json.list(body, list).stream()
            .filter(JsonElement::isJsonObject)
            .map(entry -> Json.text(entry.getAsJsonObject(), field, null))
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(null);
    }
}
