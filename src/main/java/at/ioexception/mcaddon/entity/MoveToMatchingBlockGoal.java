package at.ioexception.mcaddon.entity;

import at.ioexception.mcaddon.bedrock.behaviour.Filter;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.AddonBlocks;
import at.ioexception.mcaddon.server.ServerHooks;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * Walks to the nearest block that answers a question, which is what several of Bedrock's goals are.
 *
 * Java's own goal already searches the ground around a mob and paths to what it finds; all that is
 * left is deciding what counts, and what to do on arrival. The searching happens on Java's own
 * clock, so an entity carrying one costs no more than a vanilla mob does.
 */
public final class MoveToMatchingBlockGoal extends MoveToBlockGoal {
    private final Predicate<BlockState> wanted;
    private final BiConsumer<ServerLevel, BlockPos> arrival;

    /** What a pack's controller reads this walk back as, or null where Bedrock publishes nothing. */
    private final String flag;

    /** The pose held on arrival, or null where the walk is all there is to the behaviour. */
    private final Pose settled;

    /** How near the spot over the block counts as there, from where the entity stands. */
    private final double radius;
    private boolean reached;

    /** How far round and how far above and below the entity a search looks. */
    private final int range;
    private final int height;

    /**
     * How many blocks picked at random a search looks at each tick, or nothing where it looks at every
     * block in range at once. Only the walks to water, land and a liquid state it.
     */
    private int samples;
    private int searchedAt;

    /** Whether the search takes any matching block in range rather than the nearest. */
    private boolean anyInRange;

    /** What a block has to pass besides being one of the blocks looked for, asked of the block itself. */
    private Filter blockFilter;

    /** Bedrock's own timing and arrival, which only `minecraft:behavior.move_to_block` states. */
    private Visit visit;
    private boolean announced;
    private int stayed;

    /** The bites `minecraft:behavior.raid_garden` counts and waits between. */
    private Raid raid;

    /** The search `minecraft:behavior.inspect_bookshelf` spreads over ticks by its `search_count`. */
    private Scan scan;

    /** The waits and the uses of a visit that the two farming goals state. */
    private Farming farming;

    private MoveToMatchingBlockGoal(PathfinderMob mob, JsonObject component,
        Predicate<BlockState> wanted, BiConsumer<ServerLevel, BlockPos> arrival) {
        this(mob, component, wanted, arrival, null, null);
    }

    private MoveToMatchingBlockGoal(PathfinderMob mob, JsonObject component,
        Predicate<BlockState> wanted, BiConsumer<ServerLevel, BlockPos> arrival, String flag) {
        this(mob, component, wanted, arrival, flag, null);
    }

    private MoveToMatchingBlockGoal(PathfinderMob mob, JsonObject component,
        Predicate<BlockState> wanted, BiConsumer<ServerLevel, BlockPos> arrival, String flag,
        Pose settled) {
        super(mob, speed(component), range(component), height(component));
        this.radius = number(component, "goal_radius", 0.5);
        this.range = range(component);
        this.height = height(component);
        this.wanted = wanted;
        this.arrival = arrival;
        this.flag = flag;
        this.settled = settled;
    }

    @Override
    public void start() {
        super.start();
        publish(true);
        announced = false;
        stayed = 0;
    }

    @Override
    public void stop() {
        super.stop();
        publish(false);
        if (raid != null) raid.left();
        if (farming != null) farming.left(mob.level().getGameTime(), mob.getRandom());
        if (settled != null) mob.setPose(Pose.STANDING);
    }

    private void publish(boolean running) {
        if (flag != null && mob instanceof AddonEntity addon) {
            addon.setValue(flag, running);
        }
    }

    /**
     * `minecraft:behavior.move_to_block`, which names the blocks it is looking for, looks every
     * `tick_interval` ticks at a `start_chance`, walks to the spot `target_offset` from the block and
     * raises `on_reach` there and `on_stay_completed` once it has stood there `stay_duration` ticks.
     */
    public static MoveToMatchingBlockGoal named(PathfinderMob mob, JsonObject component) {
        MoveToMatchingBlockGoal goal =
            new MoveToMatchingBlockGoal(mob, component, among(component, "target_blocks"), null);
        goal.visit = Visit.of(component);
        goal.anyInRange = "random".equals(Json.text(component, "target_selection_method", "nearest"));
        goal.blockFilter = Goals.filter(component, "target_block_filters");
        return goal;
    }

    private record Visit(int interval, double chance, Vec3i offset, String onReach, int stay, String onStayed) {
        static Visit of(JsonObject component) {
            List<JsonElement> offset = Json.list(component, "target_offset");
            return new Visit((int) number(component, "tick_interval", 20), number(component, "start_chance", 1),
                offset.size() == 3 ? new Vec3i((int) Math.floor(offset.get(0).getAsDouble()),
                    (int) Math.floor(offset.get(1).getAsDouble()), (int) Math.floor(offset.get(2).getAsDouble()))
                    : Vec3i.ZERO,
                Goals.event(component, "on_reach"), Math.max(1, (int) number(component, "stay_duration", 0)),
                Goals.event(component, "on_stay_completed"));
        }
    }

    @Override
    protected int nextStartTick(PathfinderMob mob) {
        if (samples > 0 || raid != null || farming != null) return 0;

        return visit == null ? super.nextStartTick(mob) : reducedTickDelay(Math.max(1, visit.interval()));
    }

    /**
     * `search_count` blocks picked at random for every tick since the last look, the first that
     * matches taken. With `target_selection_method` `random`, any matching block in range rather than
     * the nearest. Otherwise Java's own search for the nearest.
     */
    @Override
    protected boolean findNearestBlock() {
        if (samples > 0) return sample();
        if (!anyInRange) return super.findNearestBlock();

        BlockPos from = mob.blockPosition();
        List<BlockPos> found = new ArrayList<>();
        for (BlockPos at : BlockPos.betweenClosed(from.offset(-range, -height, -range),
            from.offset(range, height, range))) {
            if (Platform.withinHome(mob, at) && isValidTarget(mob.level(), at)) found.add(at.immutable());
        }
        if (found.isEmpty()) return false;

        blockPos = found.get(mob.getRandom().nextInt(found.size()));
        return true;
    }

    private boolean sample() {
        int ticks = Math.max(1, Math.min(mob.tickCount - searchedAt, MOST_TICKS_SAMPLED));
        searchedAt = mob.tickCount;
        BlockPos from = mob.blockPosition();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i < samples * ticks; i++) {
            at.setWithOffset(from, mob.getRandom().nextIntBetweenInclusive(-range, range),
                mob.getRandom().nextIntBetweenInclusive(-height, height),
                mob.getRandom().nextIntBetweenInclusive(-range, range));
            if (!Platform.withinHome(mob, at) || !isValidTarget(mob.level(), at)) continue;

            blockPos = at.immutable();
            return true;
        }
        return false;
    }

    /** The ticks a search catches up on at most, so a goal held off for long does not look all at once. */
    private static final int MOST_TICKS_SAMPLED = 2;

    @Override
    public boolean canUse() {
        if (onLandOnly && (mob.isInLiquid() || !mob.onGround())) return false;
        if (raid != null && !raid.ready(mob.level().getGameTime())) return false;
        if (scan != null) return scan.found();
        if (farming != null) {
            long now = mob.level().getGameTime();
            if (!farming.ready(now, mob.getRandom())) return false;

            boolean found = super.canUse();
            if (!found) farming.foundNothing(now, mob.getRandom());
            return found;
        }

        return super.canUse() && (visit == null || mob.getRandom().nextDouble() < visit.chance());
    }

    @Override
    public boolean canContinueToUse() {
        return super.canContinueToUse() && (visit == null || visit.onStayed() == null || stayed < visit.stay())
            && (farming == null || !farming.spent());
    }

    /** A raid walks into the crop itself, where Java's walk stops on top of the block it found. */
    @Override
    protected BlockPos getMoveToTarget() {
        if (raid != null) return blockPos;

        return visit == null ? super.getMoveToTarget() : super.getMoveToTarget().offset(visit.offset());
    }

    /** `minecraft:behavior.move_to_land`, which is any ground that is not under a liquid. */
    public static MoveToMatchingBlockGoal land(PathfinderMob mob, JsonObject component) {
        return new MoveToMatchingBlockGoal(mob, component,
            state -> state.getFluidState().isEmpty() && !state.isAir(), null).sampling(component);
    }

    /** `minecraft:behavior.move_to_lava`, which a pack gives to something that lives in it. */
    public static MoveToMatchingBlockGoal lava(PathfinderMob mob, JsonObject component) {
        return new MoveToMatchingBlockGoal(mob, component,
            //? if >=26.4 {
            /*state -> state.getFluidState().is(Fluids.LAVA), null);
            *///?} else {
            state -> state.getFluidState().is(Fluids.LAVA)
                || state.getFluidState().is(Fluids.FLOWING_LAVA), null);
            //?}
    }

    /** `minecraft:behavior.move_to_water`, which looks as far for water as its pack says. */
    public static MoveToMatchingBlockGoal water(PathfinderMob mob, JsonObject component) {
        return new MoveToMatchingBlockGoal(mob, component,
            state -> state.getFluidState().is(FluidTags.WATER), null).sampling(component);
    }

    /**
     * `minecraft:behavior.move_to_liquid`, which takes an entity on land into the liquid its
     * `material_type` names: water, lava or either.
     */
    public static MoveToMatchingBlockGoal liquid(PathfinderMob mob, JsonObject component) {
        String material = Json.text(component, "material_type", "any").toLowerCase(java.util.Locale.ROOT);
        Predicate<BlockState> wanted = switch (material) {
            case "water" -> state -> state.getFluidState().is(FluidTags.WATER);
            case "lava" -> state -> state.getFluidState().is(FluidTags.LAVA);
            default -> state -> !state.getFluidState().isEmpty();
        };
        MoveToMatchingBlockGoal goal = new MoveToMatchingBlockGoal(mob, component, wanted, null)
            .sampling(component);
        goal.onLandOnly = true;
        return goal;
    }

    /** Whether the walk starts only from land, the way a walk into a liquid does. */
    private boolean onLandOnly;

    private MoveToMatchingBlockGoal sampling(JsonObject component) {
        samples = Math.max(0, (int) number(component, "search_count", DEFAULT_SAMPLES));
        return this;
    }

    /** Mojang's `search_count` where a pack states none. */
    private static final int DEFAULT_SAMPLES = 10;

    /**
     * `minecraft:behavior.inspect_bookshelf`, which is a walk over to a shelf and a look at it.
     *
     * It looks at `search_count` places a tick, every place in range when that is 0, in the order
     * Java's own search tries them, and carries on from where it stopped.
     */
    public static MoveToMatchingBlockGoal bookshelf(PathfinderMob mob, JsonObject component) {
        MoveToMatchingBlockGoal goal = new MoveToMatchingBlockGoal(mob, component,
            state -> state.is(net.minecraft.world.level.block.Blocks.BOOKSHELF)
                || state.is(net.minecraft.world.level.block.Blocks.CHISELED_BOOKSHELF), null);
        goal.scan = goal.new Scan((int) number(component, "search_count", 10),
            order(range(component), height(component), goal.verticalSearchStart));
        return goal;
    }

    /**
     * `minecraft:behavior.raid_garden`, which eats the blocks a pack listed rather than leaving them.
     *
     * It eats one crop a visit, `initial_eat_delay` seconds after it arrives, looks for the next one
     * `eat_delay` seconds later, and once it has eaten `max_to_eat` waits `full_delay` seconds.
     */
    public static MoveToMatchingBlockGoal raid(PathfinderMob mob, JsonObject component) {
        MoveToMatchingBlockGoal goal = new MoveToMatchingBlockGoal(mob, component, among(component, "blocks"),
            (level, at) -> level.destroyBlock(at, false, mob));
        goal.raid = new Raid(Goals.ticks(component, "initial_eat_delay", 0), Goals.ticks(component, "eat_delay", 2),
            Goals.ticks(component, "full_delay", 100), (int) number(component, "max_to_eat", 6));
        return goal;
    }

    private static final class Raid {
        private final int firstBite;
        private final int betweenBites;
        private final int whenFull;
        private final int most;
        private int eaten;
        private long readyAt;
        private long arrivedAt = -1;

        Raid(int firstBite, int betweenBites, int whenFull, int most) {
            this.firstBite = firstBite;
            this.betweenBites = betweenBites;
            this.whenFull = whenFull;
            this.most = most;
        }

        boolean ready(long now) {
            return now >= readyAt;
        }

        /** Whether the entity standing at its crop since `now` or earlier has waited long enough. */
        boolean bites(long now) {
            if (arrivedAt < 0) arrivedAt = now;
            return now - arrivedAt >= firstBite;
        }

        void bitten(long now) {
            arrivedAt = -1;
            if (most > 0 && ++eaten >= most) {
                eaten = 0;
                readyAt = now + whenFull;
            } else {
                readyAt = now + betweenBites;
            }
        }

        void left() {
            arrivedAt = -1;
        }
    }

    private final class Scan {
        private final int perTick;
        private final List<Vec3i> order;
        private int cursor;
        private long scannedAt = -1;

        Scan(int perTick, List<Vec3i> order) {
            this.perTick = perTick;
            this.order = order;
        }

        /** Looks on from the cursor for as many places as the ticks since the last look allow. */
        boolean found() {
            long now = mob.level().getGameTime();
            long ticks = scannedAt < 0 ? 1 : Math.max(1, now - scannedAt);
            scannedAt = now;
            long looks = perTick <= 0 ? order.size() : Math.min(order.size(), perTick * ticks);
            BlockPos from = mob.blockPosition();
            for (long i = 0; i < looks; i++) {
                BlockPos at = from.offset(order.get(cursor));
                cursor = (cursor + 1) % order.size();
                if (Platform.withinHome(mob, at) && isValidTarget(mob.level(), at)) {
                    blockPos = at;
                    cursor = 0;
                    return true;
                }
            }
            return false;
        }
    }

    /** Rings outwards from the feet, nearest first, at each height in the order Java's goal tries them. */
    private static List<Vec3i> order(int range, int height, int start) {
        List<Vec3i> order = new java.util.ArrayList<>();
        for (int dy = start; dy <= height; dy = dy > 0 ? -dy : 1 - dy) {
            for (int ring = 0; ring < range; ring++) {
                for (int dx = 0; dx <= ring; dx = dx > 0 ? -dx : 1 - dx) {
                    for (int dz = dx < ring && dx > -ring ? ring : 0; dz <= ring; dz = dz > 0 ? -dz : 1 - dz) {
                        order.add(new Vec3i(dx, dy - 1, dz));
                    }
                }
            }
        }
        return order.isEmpty() ? List.of(Vec3i.ZERO) : order;
    }

    /**
     * `minecraft:behavior.harvest_farm_block`, which takes the crop once it is worth taking.
     *
     * Java knows when a crop has stopped growing, so what counts as ripe is the block's own answer
     * rather than a list of ages per crop.
     */
    public static MoveToMatchingBlockGoal harvest(PathfinderMob mob, JsonObject component) {
        MoveToMatchingBlockGoal goal = new MoveToMatchingBlockGoal(mob, component, MoveToMatchingBlockGoal::ripe,
            (level, at) -> level.destroyBlock(at, true, mob));
        goal.farming = new Farming(Goals.ticks(component, "max_seconds_before_search", 1),
            Goals.ticks(component, "search_cooldown_max_seconds", 8),
            Goals.ticks(component, "seconds_until_new_task", 0.5), 0);
        return goal;
    }

    /** `minecraft:behavior.fertilize_farm_block`, which is bone meal by another name. */
    public static MoveToMatchingBlockGoal fertilize(PathfinderMob mob, JsonObject component) {
        MoveToMatchingBlockGoal goal = new MoveToMatchingBlockGoal(mob, component,
            state -> state.getBlock() instanceof BonemealableBlock && !ripe(state),
            (level, at) -> bonemeal(level, at, mob));
        int cooldown = Goals.ticks(component, "search_cooldown_max_seconds", 8);
        goal.farming = new Farming(0, cooldown, -1, (int) number(component, "max_fertilizer_usage", 1));
        return goal;
    }

    /**
     * When the two farming goals may search, and how often a visit may use its block.
     *
     * The first search comes up to `firstSearch` ticks after the goal is first asked. A search that
     * finds nothing, and a visit that did no work, wait up to `searchCooldown` ticks before the next.
     * A visit that worked waits `afterWork` ticks where that is stated and the search cooldown where it
     * is not. Every wait up to a number is drawn evenly from nothing to that number.
     */
    private static final class Farming {
        private final int firstSearch;
        private final int searchCooldown;
        private final int afterWork;
        private final int mostUses;
        private long readyAt = -1;
        private int uses;

        Farming(int firstSearch, int searchCooldown, int afterWork, int mostUses) {
            this.firstSearch = firstSearch;
            this.searchCooldown = searchCooldown;
            this.afterWork = afterWork;
            this.mostUses = mostUses;
        }

        boolean ready(long now, net.minecraft.util.RandomSource random) {
            if (readyAt < 0) readyAt = now + Goals.between(random, 0, firstSearch);
            return now >= readyAt;
        }

        void foundNothing(long now, net.minecraft.util.RandomSource random) {
            readyAt = now + Goals.between(random, 0, searchCooldown);
        }

        void used() {
            uses++;
        }

        /** Whether this visit has used its block as often as the goal allows. */
        boolean spent() {
            return mostUses > 0 && uses >= mostUses;
        }

        void left(long now, net.minecraft.util.RandomSource random) {
            readyAt = now + (uses > 0 && afterWork >= 0 ? afterWork : Goals.between(random, 0, searchCooldown));
            uses = 0;
        }
    }

    /**
     * `minecraft:behavior.ocelot_sit_on_block`, which is a cat claiming whatever is warm.
     *
     * Java writes this as a goal on its own cat, holding the list of blocks it likes. The list is
     * the same here, because it is the blocks themselves that a pack means by the name. The sitting
     * is the pose, which is what `q.is_sitting` already answers from.
     */
    public static MoveToMatchingBlockGoal sitOnBlock(PathfinderMob mob, JsonObject component) {
        return new MoveToMatchingBlockGoal(mob, component,
            state -> state.is(net.minecraft.world.level.block.Blocks.CHEST)
                || state.is(net.minecraft.world.level.block.Blocks.FURNACE)
                || state.getBlock() instanceof net.minecraft.world.level.block.BedBlock,
            null, null, Pose.SITTING);
    }

    @Override
    protected void moveMobToBlock() {
        walk(getMoveToTarget());
    }

    /** The selector ticks a running goal every second tick unless it asks for each one. */
    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    /**
     * Java's own tick paths to within a block of the spot and measures from the middle of that
     * block, so an entity stops a block short and Bedrock's default radius of half a block is never
     * reached. This walk paths onto the spot itself and measures from the entity's feet.
     */
    @Override
    public void tick() {
        BlockPos target = getMoveToTarget();
        reached = mob.position().closerThan(Vec3.atBottomCenterOf(target), radius);
        if (reached) {
            tryTicks--;
        } else if (++tryTicks % RETRY_TICKS == 0) {
            walk(target);
        }
        if (!reached) return;
        mob.getNavigation().stop();
        if (settled != null) mob.setPose(settled);
        if (visit != null && mob instanceof AddonEntity addon) arrive(addon);
        if (arrival == null || !(mob.level() instanceof ServerLevel level)) return;
        if (!isValidTarget(level, blockPos) || raid != null && !raid.bites(level.getGameTime())) return;
        if (farming != null && farming.spent()) return;

        arrival.accept(level, blockPos);
        if (raid != null) raid.bitten(level.getGameTime());
        if (farming != null) farming.used();
    }

    private void arrive(AddonEntity addon) {
        if (!announced) {
            announced = true;
            if (visit.onReach() != null) addon.raiseEvent(visit.onReach());
            return;
        }
        if (++stayed == visit.stay() && visit.onStayed() != null) addon.raiseEvent(visit.onStayed());
    }

    @Override
    protected boolean isReachedTarget() {
        return reached;
    }

    /** How often Java's own goal plans its walk again while it has not arrived. */
    private static final int RETRY_TICKS = 40;

    private void walk(BlockPos target) {
        mob.getNavigation().moveTo(mob.getNavigation().createPath(target, 0), speedModifier);
    }

    @Override
    protected boolean isValidTarget(LevelReader level, BlockPos at) {
        return wanted.test(level.getBlockState(at)) && (blockFilter == null
            || blockFilter.matches(Filter.Context.aboutBlock(mob, ServerHooks.state(), at.immutable())));
    }

    /** A crop that bone meal would no longer change is one that has finished growing. */
    private static boolean ripe(BlockState state) {
        return state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
    }

    private static void bonemeal(ServerLevel level, BlockPos at, PathfinderMob mob) {
        BlockState state = level.getBlockState(at);
        if (!(state.getBlock() instanceof BonemealableBlock crop)) return;
        if (!Platform.canBonemeal(crop, level, at, state)) return;

        Platform.bonemeal(crop, level, mob.getRandom(), at, state);
    }

    /** The blocks a component lists under one key, as the question the goal asks of a state. */
    private static Predicate<BlockState> among(JsonObject component, String key) {
        Set<Block> blocks = new LinkedHashSet<>();
        for (JsonElement element : Json.list(component, key)) {
            if (!element.isJsonPrimitive()) continue;

            Block block = AddonBlocks.named(element.getAsString());
            if (block != null) blocks.add(block);
        }
        return state -> blocks.contains(state.getBlock());
    }

    private static double speed(JsonObject component) {
        return number(component, "speed_multiplier", 1);
    }

    private static int range(JsonObject component) {
        return (int) number(component, "search_range", 16);
    }

    private static int height(JsonObject component) {
        return (int) number(component, "search_height", 4);
    }

    private static double number(JsonObject component, String key, double fallback) {
        return at.ioexception.mcaddon.bedrock.behaviour.ServerEntityDefinition
            .number(component, key, fallback);
    }
}
