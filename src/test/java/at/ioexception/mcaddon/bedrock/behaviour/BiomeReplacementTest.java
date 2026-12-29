package at.ioexception.mcaddon.bedrock.behaviour;

import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a `minecraft:replace_biomes` entry is read and which columns of its targets it takes. */
class BiomeReplacementTest {
    private static final long SEED = 12345L;

    @Test
    void aReplacementTakesTheShareOfTheAreaItsAmountNames() {
        BiomeReplacement replacement = new BiomeReplacement(List.of("plains"), 0.3f, 4f);
        int taken = 0;
        int sampled = 0;
        for (int x = 0; x < 8192; x += 16) {
            for (int z = 0; z < 8192; z += 16) {
                sampled++;
                if (replacement.takes(replacement.roll(SEED, x, z))) taken++;
            }
        }
        double share = (double) taken / sampled;
        assertTrue(Math.abs(share - 0.3) < 0.03, "Expected about 0.3 of the area taken and found " + share);
    }

    @Test
    void aHigherFrequencyScaleMakesSmallerPatches() {
        int wide = edges(new BiomeReplacement(List.of("plains"), 0.5f, 1f));
        int narrow = edges(new BiomeReplacement(List.of("plains"), 0.5f, 4f));
        double ratio = (double) narrow / wide;
        assertTrue(ratio > 3 && ratio < 5, "Expected four times the patch edges at four times the frequency and"
            + " found " + wide + " against " + narrow);
    }

    @Test
    void anEntryTakesOnlyTheTargetsOfItsDimensionUnderTheirJavaNames() {
        BiomeReplacement overworld = BiomeReplacement.read(Json.parse("""
            {"dimension": "minecraft:overworld", "targets": ["mesa", "minecraft:roofed_forest", "hell"],
             "amount": 0.4, "noise_frequency_scale": 2}"""));
        assertEquals(List.of("minecraft:badlands", "minecraft:dark_forest"), overworld.targets());

        BiomeReplacement nether = BiomeReplacement.read(Json.parse("""
            {"dimension": "minecraft:nether", "targets": ["hell", "plains"],
             "amount": 0.4, "noise_frequency_scale": 2}"""));
        assertEquals(List.of("minecraft:nether_wastes"), nether.targets());
    }

    @Test
    void anEntryOutsideMojangsRangesReplacesNothing() {
        assertNull(BiomeReplacement.read(Json.parse("""
            {"dimension": "minecraft:the_end", "targets": ["plains"], "amount": 0.4, "noise_frequency_scale": 2}""")));
        assertNull(BiomeReplacement.read(Json.parse("""
            {"dimension": "minecraft:overworld", "targets": ["plains"], "amount": 0, "noise_frequency_scale": 2}""")));
        assertNull(BiomeReplacement.read(Json.parse("""
            {"dimension": "minecraft:overworld", "targets": ["plains"], "amount": 0.4,
             "noise_frequency_scale": 101}""")));
        assertNull(BiomeReplacement.read(Json.parse("""
            {"dimension": "minecraft:overworld", "targets": ["hell"], "amount": 0.4, "noise_frequency_scale": 2}""")));
    }

    /** How often a straight line across the world crosses from taken to untaken and back. */
    private static int edges(BiomeReplacement replacement) {
        int edges = 0;
        boolean was = replacement.takes(replacement.roll(SEED, 0, 0));
        for (int x = 4; x < 1 << 18; x += 4) {
            boolean is = replacement.takes(replacement.roll(SEED, x, 7));
            if (is != was) edges++;
            was = is;
        }
        return edges;
    }
}
