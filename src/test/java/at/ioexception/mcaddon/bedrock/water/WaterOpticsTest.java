package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.util.Json;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The water a pack describes, as the coefficients the water pass draws with, against numbers
 * worked out by hand from the published measurements `WaterSettings` names.
 */
class WaterOpticsTest {
    private static final WaterFrame.Light NO_SUN = new WaterFrame.Light(0, new float[] {0, 1, 0},
        new float[] {0, 0, 0});

    private static final float CLOSE = 1e-4f;

    @Test
    void clearWaterIsPureWater() {
        WaterOptics optics = settings(0, 0, 0).optics();

        // Pope and Fry's absorption plus 0.00288 (lambda / 500)^-4.32: 0.000927, 0.001908, 0.004540.
        assertArrayEquals(new float[] {0.340927f, 0.058408f, 0.013760f}, optics.extinction(), CLOSE);
        assertArrayEquals(new float[] {0.002720f, 0.032667f, 0.329946f}, optics.albedo(), CLOSE);
        // 0.2126 * 0.340927 + 0.7152 * 0.058408 + 0.0722 * 0.013760
        assertEquals(0.115248f, optics.volumeExtinction(), CLOSE);
    }

    @Test
    void eachConcentrationAddsItsOwnAbsorptionAndScattering() {
        WaterOptics optics = settings(1, 1.4f, 0.5f).optics();

        // Blue: 0.00922 + 0.0479 * 1.4^0.6151 (0.058914) + 0.868 * exp(-0.14) (0.754604)
        // + 0.025 * exp(-0.084) (0.022986) absorbs 0.845724; 0.004540 + 0.30 * 1.4^0.62 * 550 / 450
        // (0.451722) + 0.255 * 555 / 450 (0.314500) scatters 0.770762.
        assertArrayEquals(new float[] {0.932907f, 0.893969f, 1.616484f}, optics.extinction(), CLOSE);
        assertArrayEquals(new float[] {0.569605f, 0.703399f, 0.476814f}, optics.albedo(), CLOSE);
        assertEquals(0.954413f, optics.volumeExtinction(), CLOSE);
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
    void aFogsWaterMediumIsItsDensityTimesItsCoefficientsWithTheAbsorptionInOneChannel() {
        Volumetric.Volume volume = new Volumetric.Volume(new Volumetric.Density(0.25f, true, 0, 0),
            new Volumetric.Coefficients(new Vector3f(0.01811f, 0.02126f, 0.027953f),
                new Vector3f(0.2f, 0.07874f, 0.083465f)), 0);
        WaterOptics optics = WaterOptics.of(volume);

        // The absorption's luminance is 0.104861 and the scattering's 0.021074, so the extinction is
        // 0.125934 on one channel. A quarter of the absorption, 0.026215, dims every channel.
        assertArrayEquals(new float[] {0.030743f, 0.031530f, 0.033204f}, optics.extinction(), CLOSE);
        assertArrayEquals(new float[] {0.143805f, 0.168818f, 0.221964f}, optics.albedo(), CLOSE);
        assertEquals(0.031484f, optics.volumeExtinction(), CLOSE);
    }

    @Test
    void theWaterFileDimsAndTheFogsMediumScatters() {
        WaterOptics water = settings(0, 0, 0).optics();
        WaterOptics fog = new WaterOptics(new float[] {1, 1, 1}, new float[] {0.5f, 0.25f, 0.125f}, 0.75f);
        WaterOptics both = water.scatteringAs(fog);

        assertArrayEquals(water.extinction(), both.extinction());
        assertArrayEquals(fog.albedo(), both.albedo());
        assertEquals(fog.volumeExtinction(), both.volumeExtinction());
    }

    @Test
    void aSurfaceSeenThroughWaterIsDimmedPerChannelAndTheWaterGlowsOverIt() {
        WaterOptics optics = new WaterOptics(new float[] {0.5f, 0.25f, 0.125f}, new float[] {0.5f, 0.5f, 0.5f},
            0.25f);
        // A dye of pure red at half its contribution: (1 + (1 - 1) / 2, 1 - 1 / 2, 1 - 1 / 2) times
        // the albedo, lit by a source of 0.8 all along the way.
        WaterFrame frame = optics.dyed(new float[] {1, 0, 0}, 0.5f).lit(NO_SUN, 64);
        assertArrayEquals(new float[] {0.5f, 0.25f, 0.25f}, frame.albedo(), CLOSE);

        // sRGB 0.5 is 0.214041 linear. Over 2 blocks: red 0.214041 * exp(-1) + 0.4 * (1 - exp(-0.5))
        // = 0.078741 + 0.157388 = 0.236129, which is sRGB 0.523182.
        float[] seen = frame.seen(new float[] {0.5f, 0.5f, 0.5f}, 2, new float[] {0.8f, 0.8f, 0.8f});
        assertEquals(0.523182f, seen[0], CLOSE);
        // Green: 0.214041 * exp(-0.5) + 0.2 * 0.393469 = 0.208516, sRGB 0.493985.
        assertEquals(0.493985f, seen[1], CLOSE);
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
    void theSunIsScatteredByTheWatersPhaseWhereItReachesAndTheAmbientLightEverywhere() {
        float[] up = {0, 1, 0};
        float[] down = {0, -1, 0};
        float[] ambient = {0.01f, 0.02f, 0.03f};
        WaterFrame.Light even = new WaterFrame.Light(0, up, new float[] {1, 1, 1});
        // An even phase is 1 / (4 pi) = 0.079577 whichever way the eye looks.
        assertArrayEquals(new float[] {0.089577f, 0.099577f, 0.109577f}, even.source(down, 1, ambient), CLOSE);
        assertArrayEquals(ambient, even.source(down, 0, ambient), CLOSE);

        // Henyey-Greenstein at g 0.5: (1 - 0.25) / (4 pi (1.25 - cos)^1.5), toward the sun 0.477465,
        // away from it 0.017684.
        WaterFrame.Light forward = new WaterFrame.Light(0.5f, up, new float[] {1, 1, 1});
        assertEquals(0.477465f, forward.source(up, 1, new float[3])[0], CLOSE);
        assertEquals(0.017684f, forward.source(down, 1, new float[3])[0], CLOSE);
    }

    @Test
    void theDistanceStopsAtTheReach() {
        WaterFrame frame = new WaterFrame(new float[] {1, 1, 1}, new float[] {0.5f, 0.5f, 0.5f}, 1, 3, NO_SUN);
        float[] source = {1, 1, 1};

        assertArrayEquals(frame.seen(new float[] {1, 1, 1}, 3, source), frame.seen(new float[] {1, 1, 1}, 300, source),
            0);
    }

    private static WaterSettings settings(float cdom, float chlorophyll, float sediment) {
        return new WaterSettings("tp:water", cdom, chlorophyll, sediment, 0, WaterSettings.Waves.DEFAULT,
            WaterSettings.Caustics.DEFAULT);
    }
}
