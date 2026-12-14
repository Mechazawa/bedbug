package at.ioexception.mcaddon.bedrock.pbr;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The split sum table against its rule at 512 samples, which Bedrock's `brdf_lut.png` is.
 */
class BrdfTableTest {
    private static final float BYTE = 1 / 255f;

    /** Three texels hold the rule at their middles, rounded to eight bits, the top row at a roughness of one. */
    @Test
    void aTexelHoldsTheRuleAtItsMiddleRoundedToEightBits() {
        int[][] texels = {{3, 250}, {128, 128}, {240, 12}};
        byte[] table = BrdfTable.texels();
        for (int[] texel : texels) {
            int column = texel[0];
            int row = texel[1];
            double[] rule = BrdfTable.integrate((column + 0.5) / BrdfTable.SIZE, 1 - (row + 0.5) / BrdfTable.SIZE);
            int at = (row * BrdfTable.SIZE + column) * 4;
            assertEquals(Math.round(rule[0] * 255), table[at] & 0xFF, "A at column " + column + ", row " + row);
            assertEquals(Math.round(rule[1] * 255), table[at + 1] & 0xFF, "B at column " + column + ", row " + row);
        }
    }

    /** Read between texels, the table stays within a step of eight bits of the rule. */
    @Test
    void aReadBetweenTexelsFollowsTheRule() {
        float[][] places = {{0.31f, 0.47f}, {0.9f, 0.05f}, {0.07f, 0.83f}};
        for (float[] place : places) {
            double[] rule = BrdfTable.integrate(place[0], place[1]);
            float[] read = BrdfTable.at(place[0], place[1]);
            String where = " at a facing of " + place[0] + " and a roughness of " + place[1];
            assertEquals(rule[0], read[0], 2 * BYTE, "A" + where);
            assertEquals(rule[1], read[1], 2 * BYTE, "B" + where);
        }
    }
}
