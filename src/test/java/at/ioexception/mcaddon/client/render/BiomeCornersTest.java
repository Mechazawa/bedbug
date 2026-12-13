package at.ioexception.mcaddon.client.render;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The corner weights against places where Bedrock's blended lighting was read and the biome at each
 * corner taken from a Java world of the same seed: the lux and the grade temperature read there are
 * the weighted sums of the corners' collections.
 */
class BiomeCornersTest {
    private static final float TOLERANCE = 5e-4f;

    private final Holder<Biome> named = Holder.direct(null);
    private final Holder<Biome> other = Holder.direct(null);

    /** The share of a point's blend the corners a predicate names hold. */
    private float shareOf(Vec3 point, Predicate<BlockPos> holds) {
        return (float) BiomeCorners.of(point, block -> holds.test(block) ? named : other).corners().stream()
            .filter(corner -> corner.biome() == named)
            .mapToDouble(BiomeCorners.Corner::weight)
            .sum();
    }

    @Test
    void theWeightsSumToOne() {
        assertEquals(1, shareOf(new Vec3(-979.5, 161.5, 928.5), block -> true), 1e-6f);
    }

    @Test
    void aDarkForestBesideAnOceanTakesTheShareItsCornersHoldAtEachHeight() {
        assertEquals(0.161f, shareOf(new Vec3(72.5, 68, -37.5),
            block -> block.getX() == 64 && block.getZ() == -48), TOLERANCE);
        assertEquals(0.692f, shareOf(new Vec3(72.5, 230, -37.5),
            block -> !(block.getX() == 64 && block.getZ() == -32)), TOLERANCE);
    }

    @Test
    void aPaleGardenBesideABirchForestTakesItsShare() {
        Set<BlockPos> birch = Set.of(new BlockPos(-976, 160, 928), new BlockPos(-976, 176, 928));
        assertEquals(0.2432f, shareOf(new Vec3(-979.5, 161.5, 928.5), block -> !birch.contains(block)), TOLERANCE);
    }

    @Test
    void theLatticeStaysPutAndCountsBelowNothingOnTheLowSide() {
        BiomeCorners corners = BiomeCorners.of(new Vec3(-0.5, 16, 15.5), block -> other);

        assertEquals(new BlockPos(-16, 16, 0), corners.corners().getFirst().block());
        assertEquals(new BlockPos(0, 32, 16), corners.corners().getLast().block());
        assertEquals((0.5f / 16) * (0.5f / 16), corners.corners().getFirst().weight(), 1e-6f);
    }
}
