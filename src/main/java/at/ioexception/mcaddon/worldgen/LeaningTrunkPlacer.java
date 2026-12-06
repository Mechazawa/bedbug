package at.ioexception.mcaddon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.IntProvider;
import net.minecraft.util.valueproviders.IntProviders;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.foliageplacers.FoliagePlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.TrunkPlacerType;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * Bedrock's `acacia_trunk` as it grows under an acacia canopy: Java's forking trunk with the lean
 * and the branch the pack states in place of the ones Java fixes.
 *
 * The trunk leans `lean_steps` times, one column in one direction each log, from `lean_height` logs
 * below its top. Without `allow_diagonal_growth` each step also lays a log beside the last before it
 * rises, so the lean is joined face to face. The branch, at `branch_chance`, leaves the trunk
 * `branch_position` logs below where the lean starts, in another direction, rising one log for each
 * of its `branch_length` steps. The top carries the canopy one wider, as Java's forking trunk does,
 * and the branch carries it as drawn.
 */
public final class LeaningTrunkPlacer extends TrunkPlacer {
    public static final MapCodec<LeaningTrunkPlacer> CODEC = RecordCodecBuilder.mapCodec(instance ->
        trunkPlacerParts(instance).and(instance.group(
                IntProviders.CODEC.fieldOf("lean_height").forGetter(placer -> placer.leanHeight),
                IntProviders.CODEC.fieldOf("lean_steps").forGetter(placer -> placer.leanSteps),
                Codec.BOOL.fieldOf("diagonal").forGetter(placer -> placer.diagonal),
                Branch.CODEC.optionalFieldOf("branch").forGetter(placer -> placer.branch)))
            .apply(instance, LeaningTrunkPlacer::new));
    public static final TrunkPlacerType<LeaningTrunkPlacer> TYPE = new TrunkPlacerType<>(CODEC);

    private final IntProvider leanHeight;
    private final IntProvider leanSteps;
    private final boolean diagonal;
    private final Optional<Branch> branch;

    public LeaningTrunkPlacer(int baseHeight, int heightRandA, int heightRandB, IntProvider leanHeight,
        IntProvider leanSteps, boolean diagonal, Optional<Branch> branch) {
        super(baseHeight, heightRandA, heightRandB);
        this.leanHeight = leanHeight;
        this.leanSteps = leanSteps;
        this.diagonal = diagonal;
        this.branch = branch;
    }

    /** A branch leaving the trunk below its lean. */
    public record Branch(float chance, IntProvider length, IntProvider position) {
        static final Codec<Branch> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.floatRange(0, 1).fieldOf("chance").forGetter(Branch::chance),
                IntProviders.CODEC.fieldOf("length").forGetter(Branch::length),
                IntProviders.CODEC.fieldOf("position").forGetter(Branch::position))
            .apply(instance, Branch::new));
    }

    @Override
    protected TrunkPlacerType<?> type() {
        return TYPE;
    }

    @Override
    public List<FoliagePlacer.FoliageAttachment> placeTrunk(WorldGenLevel level,
        BiConsumer<BlockPos, BlockState> trunkSetter, RandomSource random, int treeHeight, BlockPos origin,
        //? if >=26.3 {
        /*net.minecraft.world.level.levelgen.feature.TreeFeature config) {
        *///?} else {
        net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration config) {
        //?}
        placeBelowTrunkBlock(level, trunkSetter, random, origin.below(), config);
        List<FoliagePlacer.FoliageAttachment> attachments = new ArrayList<>();
        Direction lean = Direction.Plane.HORIZONTAL.getRandomDirection(random);
        int leanStart = treeHeight - leanHeight.sample(random);
        int steps = leanSteps.sample(random);

        BlockPos.MutableBlockPos log = origin.mutable();
        BlockPos crown = null;
        for (int y = 0; y < treeHeight; y++) {
            log.setY(origin.getY() + y);
            if (y >= leanStart && steps > 0) {
                if (!diagonal) placeLog(level, trunkSetter, random, log, config);
                log.move(lean);
                steps--;
            }
            if (placeLog(level, trunkSetter, random, log, config)) crown = log.above().immutable();
        }
        if (crown != null) attachments.add(new FoliagePlacer.FoliageAttachment(crown, 1, false));

        branch.ifPresent(stated -> {
            Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
            if (side == lean || random.nextFloat() >= stated.chance()) return;
            int start = leanStart - stated.position().sample(random);
            int length = stated.length().sample(random);
            BlockPos.MutableBlockPos twig = origin.mutable();
            BlockPos top = null;
            for (int y = start; y < treeHeight && length > 0; y++, length--) {
                if (y < 1) continue;
                twig.move(side).setY(origin.getY() + y);
                if (placeLog(level, trunkSetter, random, twig, config)) top = twig.above().immutable();
            }
            if (top != null) attachments.add(new FoliagePlacer.FoliageAttachment(top, 0, false));
        });
        return attachments;
    }
}
