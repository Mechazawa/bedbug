package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.util.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The water a pack describes, as the coefficients the water pass draws with, against numbers worked
 * out by hand from the tables `WaterSettings` describes as read from the Bedrock client.
 */
class WaterOpticsTest {
    private static final WaterFrame.Light NO_SUN = new WaterFrame.Light(0, new float[] {0, 1, 0},
        new float[] {0, 0, 0}, new float[] {0, 0, 0});

    private static final float CLOSE = 1e-4f;

    @Test
    void clearWaterIsBedrocksPureWater() {
        WaterOptics optics = settings(0, 0, 0).optics();

        // Absorption (0.3019707, 0.0455319, 0.003) plus scattering (0.00706993, 0.01553689, 0.0381471).
        assertArrayEquals(new float[] {0.309041f, 0.061069f, 0.041147f}, optics.extinction(), CLOSE);
        assertArrayEquals(new float[] {0.022877f, 0.254416f, 0.927091f}, optics.albedo(), CLOSE);
        // 0.2126 * 0.309041 + 0.7152 * 0.061069 + 0.0722 * 0.041147
        assertEquals(0.112349f, optics.volumeExtinction(), CLOSE);
    }

    @Test
    void eachConcentrationIsReadOffItsTableAndSedimentScattersByTheChlorophyll() {
        WaterOptics optics = settings(4.05f, 1.37f, 0.5f).optics();

        // Chlorophyll 1.37 lies 70 % of the way from the knot at 1.3 to the one at 1.4: 1.3^0.65 and
        // 1.4^0.65 mix to 1.226909, 1.3^0.62 and 1.4^0.62 to 1.215371. CDOM 4.05 lies 45 % of the way
        // from the first knot, worth nothing, to the second at 4.11, worth 0.11 - 0.0345, so 0.034318.
        // Sediment's absorption reads 0.5, its scattering reads the chlorophyll, 1.37.
        // Red absorbs 0.3019707 + 0.020961 * 1.226909 + 0.0308574 * 0.034318 + 0.00172998 * 0.5 = 0.329612
        // and scatters 0.00706993 + 0.254873 * 1.215371 + 0.0179221 * 1.37 = 0.341388.
        assertArrayEquals(new float[] {0.671000f, 0.516160f, 0.829358f}, optics.extinction(), CLOSE);
        assertArrayEquals(new float[] {0.508775f, 0.813170f, 0.658225f}, optics.albedo(), CLOSE);
        assertEquals(0.571692f, optics.volumeExtinction(), CLOSE);
    }

    @Test
    void theColourContributionIsAGreyMediumOfAlbedoATenth() {
        WaterSettings settings = new WaterSettings("tp:water", 0, 0, 0, 0.5f, WaterSettings.Waves.DEFAULT,
            WaterSettings.Caustics.DEFAULT);
        WaterOptics optics = settings.optics();

        // Scattering gains 0.5 and absorption 0.5 (1 / 0.1 - 1) = 4.5 in every channel.
        assertArrayEquals(new float[] {5.309041f, 5.061069f, 5.041147f}, optics.extinction(), CLOSE);
        assertArrayEquals(new float[] {0.095511f, 0.101863f, 0.106751f}, optics.albedo(), CLOSE);
        assertEquals(5.112349f, optics.volumeExtinction(), CLOSE);
    }

    @Test
    void aConcentrationLeftOutTakesTheClientsDefault() {
        WaterSettings settings = WaterSettings.tryFrom(Json.parse("""
            {"description": {"identifier": "tp:plain"}, "particle_concentrations": {"cdom": 7}}
            """).getAsJsonObject());

        assertEquals(new WaterSettings("tp:plain", 7, 0.5f, 1, 0, WaterSettings.Waves.DEFAULT,
            WaterSettings.Caustics.DEFAULT), settings);
        assertEquals(0.5f, WaterSettings.tryFrom(Json.parse("""
            {"description": {"identifier": "tp:bare"}}
            """).getAsJsonObject()).cdom(), 0);
    }

    @Test
    void aNumberPastMojangsRangeIsBroughtInsideIt() {
        WaterSettings settings = WaterSettings.tryFrom(Json.parse("""
            {"description": {"identifier": "tp:muddy"},
             "particle_concentrations": {"cdom": 40, "chlorophyll": -3, "suspended_sediment": 900},
             "biome_water_color_contribution": 2,
             "waves": {"octaves": 40.7, "shape": 0, "pull": -3},
             "caustics": {"enabled": false, "power": 9, "texture": "textures/caustics"}}
            """).getAsJsonObject());

        WaterSettings.Waves waves = WaterSettings.Waves.DEFAULT;
        assertEquals(new WaterSettings("tp:muddy", 15, 0, 300, 1,
            new WaterSettings.Waves(false, waves.depth(), waves.frequency(), waves.frequencyScaling(), waves.mix(), 30,
                -1, 1, waves.speed(), waves.speedScaling()),
            new WaterSettings.Caustics(false, 0.09f, 6, 0.5f, "textures/caustics")), settings);
    }

    @Test
    void aSurfaceSeenThroughWaterIsDimmedPerChannelAndTheWaterGlowsOverIt() {
        WaterOptics optics = new WaterOptics(new float[] {0.5f, 0.25f, 0.125f}, new float[] {0.5f, 0.5f, 0.5f},
            0.25f);
        // Lit by a source of 0.8 all along the way.
        WaterFrame frame = optics.lit(NO_SUN, 64);

        // sRGB 0.5 is 0.214041 linear. Over 2 blocks: red 0.214041 * exp(-1) + 0.4 * (1 - exp(-0.5))
        // = 0.078741 + 0.157388 = 0.236129, which is sRGB 0.523182.
        float[] seen = frame.seenThroughSurface(new float[] {0.5f, 0.5f, 0.5f}, 2,
            new float[] {0.8f, 0.8f, 0.8f});
        assertEquals(0.523182f, seen[0], CLOSE);
        // Green: 0.214041 * exp(-0.5) + 0.4 * 0.393469 = 0.287210, sRGB 0.572339.
        assertEquals(0.572339f, seen[1], CLOSE);
    }

    @Test
    void aSurfaceSeenFromWithinTheWaterIsDimmedOnlyByTheVolumesGreyTransmittance() {
        WaterOptics optics = new WaterOptics(new float[] {0.5f, 0.25f, 0.125f}, new float[] {0.5f, 0.5f, 0.5f},
            0.25f);
        WaterFrame frame = optics.lit(NO_SUN, 64);

        // Over 2 blocks every channel keeps exp(-0.5) = 0.606531: 0.214041 * 0.606531 + 0.4 * 0.393469
        // = 0.287210, sRGB 0.572339, in red as in green.
        float[] seen = frame.seenFromWithin(new float[] {0.5f, 0.5f, 0.5f}, 2, new float[] {0.8f, 0.8f, 0.8f});
        assertEquals(0.572339f, seen[0], CLOSE);
        assertEquals(0.572339f, seen[1], CLOSE);
    }

    @Test
    void aPlaceTakesTheWaterOfTheFourCellsAroundItByHowFarItLiesBetweenThem() {
        WaterOptics west = new WaterOptics(new float[] {1, 1, 1}, new float[] {0, 0, 0}, 1);
        WaterOptics east = new WaterOptics(new float[] {3, 5, 7}, new float[] {1, 0.5f, 0.25f}, 2);
        WaterOptics.Cells cells = (quartX, quartZ) -> quartX < 0 ? west : east;

        // x 0 lies on the border between cell -1, whose middle is x -2, and cell 0, whose middle is x 2.
        WaterOptics border = WaterOptics.around(0, 0.5, cells);
        assertArrayEquals(new float[] {2, 3, 4}, border.extinction(), CLOSE);
        assertArrayEquals(new float[] {0.5f, 0.25f, 0.125f}, border.albedo(), CLOSE);
        assertEquals(1.5f, border.volumeExtinction(), CLOSE);

        // x 1 is a quarter of the way from the middle of cell 0 back to that of cell -1.
        assertEquals(2.5f, WaterOptics.around(1, 7, cells).extinction()[0], CLOSE);
        // The middle of a cell is that cell's water alone, and nothing is asked of the cells beside it.
        assertArrayEquals(east.extinction(), WaterOptics.around(2, 2, (quartX, quartZ) -> {
            if (quartX != 0 || quartZ != 0) throw new AssertionError("asked for cell " + quartX + " " + quartZ);
            return east;
        }).extinction(), 0);
    }

    @Test
    void aCellHoldingNoWaterLeavesItsWeightToTheOthers() {
        WaterOptics east = new WaterOptics(new float[] {3, 5, 7}, new float[] {1, 0.5f, 0.25f}, 2);

        assertArrayEquals(east.extinction(), WaterOptics.around(0, 1, (quartX, quartZ) -> quartX < 0 ? null : east)
            .extinction(), CLOSE);
        assertNull(WaterOptics.around(0, 1, (quartX, quartZ) -> null));
    }

    @Test
    void theCellsAreFoundAcrossNegativeCoordinates() {
        WaterOptics.Cells byCell = (quartX, quartZ) -> new WaterOptics(new float[] {quartX, quartZ, 0},
            new float[] {0, 0, 0}, 0);

        // x -5 lies a quarter of the way from the middle of cell -2 (x -6) to that of cell -1 (x -2).
        WaterOptics blended = WaterOptics.around(-5, -6, byCell);
        assertEquals(-1.75f, blended.extinction()[0], CLOSE);
        assertEquals(-2f, blended.extinction()[1], CLOSE);
    }

    @Test
    void theSunIsScatteredByTheWatersPhaseWhereItReachesAndTheSkysLightEverywhere() {
        float[] up = {0, 1, 0};
        float[] down = {0, -1, 0};
        WaterFrame.Light even = new WaterFrame.Light(0, up, new float[] {1, 1, 1},
            new float[] {0.0473333f, 0.0655911f, 0.1f});
        // An even phase is 1 / (4 pi) = 0.079577 whichever way the eye looks, and the sky's light is
        // added as given.
        assertArrayEquals(new float[] {0.126910f, 0.145168f, 0.179577f}, even.source(down, 1), CLOSE);
        assertArrayEquals(new float[] {0.0473333f, 0.0655911f, 0.1f}, even.source(down, 0), CLOSE);

        // Henyey-Greenstein at g 0.5: (1 - 0.25) / (4 pi (1.25 - cos)^1.5), toward the sun 0.477465,
        // away from it 0.017684.
        WaterFrame.Light forward = new WaterFrame.Light(0.5f, up, new float[] {1, 1, 1}, new float[] {0, 0, 0});
        assertEquals(0.477465f, forward.source(up, 1)[0], CLOSE);
        assertEquals(0.017684f, forward.source(down, 1)[0], CLOSE);
    }

    @Test
    void theDistanceStopsAtTheReach() {
        WaterFrame frame = new WaterFrame(new float[] {1, 1, 1}, new float[] {0.5f, 0.5f, 0.5f}, 1, 3, NO_SUN);
        float[] source = {1, 1, 1};

        assertArrayEquals(frame.seenThroughSurface(new float[] {1, 1, 1}, 3, source),
            frame.seenThroughSurface(new float[] {1, 1, 1}, 300, source),
            0);
    }

    private static WaterSettings settings(float cdom, float chlorophyll, float sediment) {
        return new WaterSettings("tp:water", cdom, chlorophyll, sediment, 0, WaterSettings.Waves.DEFAULT,
            WaterSettings.Caustics.DEFAULT);
    }
}
