package at.ioexception.mcaddon.client.render;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bedrock 1.26.65.1's cascades at Ultra: a face turned toward the light takes the bias
 * `b + s tan(acos(0.04))` of its cascade in light space depth, which over boxes 157.4, 183.8, 210.8 and
 * 295.4 blocks deep is 0.083, 0.37, 0.79 and 1.33 blocks.
 */
class ShadowQualityTest {
    private static final double FLOOR_TANGENT = Math.sqrt(1 - 0.04 * 0.04) / 0.04;

    @Test
    void aLitFaceTakesBedrocksBiasInBlocksAtUltra() {
        List<Double> blocks = ShadowQuality.ULTRA.cascades.stream()
            .map(cascade -> (cascade.bias() + cascade.slope() * FLOOR_TANGENT) * cascade.depthBlocks()).toList();
        assertEquals(0.083, blocks.get(0), 0.002);
        assertEquals(0.37, blocks.get(1), 0.005);
        assertEquals(0.79, blocks.get(2), 0.005);
        assertEquals(1.33, blocks.get(3), 0.005);
    }

    @Test
    void theFilterTakesAtMostNineTapsAcross() {
        assertEquals(List.of(9, 8, 4, 4),
            ShadowQuality.ULTRA.cascades.stream().map(ShadowQuality.Cascade::taps).toList());
    }
}
