package at.ioexception.mcaddon.bedrock.fog;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The volumetric air a fog file describes, and what it does to a pixel, against numbers worked out by
 * hand.
 *
 * The air below is 0.2 dense up to height 100 and thins in a straight line to nothing at 200. Its
 * scattering is (0.2, 0.1, 0.05) and its absorption 0.05 grey, so its extinction per unit of density
 * is the luminance of both: 0.2126 * 0.2 + 0.7152 * 0.1 + 0.0722 * 0.05 + 0.05 = 0.16765.
 */
class VolumetricTest {
    private static final float TOLERANCE = 1e-4f;

    private static final String AIR = """
        {
          "minecraft:fog_settings": {
            "description": {"identifier": "test:haze"},
            "volumetric": {
              "density": {
                "air": {"max_density": 0.2, "zero_density_height": 200, "max_density_height": 100},
                "water": {"max_density": 0.5, "uniform": true}
              },
              "media_coefficients": {
                "air": {"scattering": [0.2, 0.1, 0.05], "absorption": [0.05, 0.05, 0.05]}
              },
              "henyey_greenstein_g": {"air": {"henyey_greenstein_g": 0.5}}
            }
          }
        }
        """;

    @TempDir
    Path directory;

    @Test
    void aFileWithOnlyAVolumetricBlockIsReadAndSurvivesTheNetwork() throws IOException {
        FogDefinition fog = read(AIR);
        assertNotNull(fog);
        assertNull(fog.air());

        Volumetric.Volume air = FogDefinition.decode(fog.encode()).volumetric().volume("air");
        assertEquals(0.2f, air.density().maxDensity(), TOLERANCE);
        assertEquals(200f, air.density().zeroDensityHeight(), TOLERANCE);
        assertEquals(100f, air.density().maxDensityHeight(), TOLERANCE);
        assertEquals(0.16765f, air.coefficients().extinction(), TOLERANCE);
        assertEquals(0.5f, air.henyeyGreensteinG(), TOLERANCE);
        // Water states a density and no coefficients, so it scatters and absorbs nothing.
        assertNull(fog.volumetric().volume("water"));
    }

    /**
     * Bedrock's air at the pale garden of pair 19, read from the client: 15 of the 27 places hold
     * `fog_pale_garden` (density 0.07 with both heights at 320, scattering 0.5, absorption
     * (0.25, 0.125, 0.125), g 0.3) and 12 a biome stating no air, which take the fallback air. Each
     * setting blended alone gives the albedo (0.67363, 0.80499, 0.80499), the extinction 0.0226646 a
     * block, g 0.5 and the zero density height (15 x 320 + 12 x 500) / 27 = 400 the client uploaded.
     * With the fallback's heights left out the ramp ended at 320.
     */
    @Test
    void eachSettingOfThePaleGardensAirIsBlendedAlone() {
        Volumetric.Volume pale = new Volumetric.Volume(new Volumetric.Density(0.07f, false, 320, 320),
            new Volumetric.Coefficients(new Vector3f(0.5f), new Vector3f(0.25f, 0.125f, 0.125f)), 0.3f);
        List<Volumetric.Volume> places = new ArrayList<>();
        places.addAll(Collections.nCopies(15, pale));
        places.addAll(Collections.nCopies(12, null));

        Volumetric.Volume air = Volumetric.Volume.layered(
            places.stream().map(place -> place == null ? null : place.density()).toList(),
            places.stream().map(place -> place == null ? null : place.coefficients()).toList(),
            places.stream().map(place -> place == null ? null : place.henyeyGreensteinG()).toList(),
            Volumetric.Volume.FALLBACK_AIR);

        Vector3f albedo = air.coefficients().albedo();
        assertEquals(0.673629f, albedo.x, TOLERANCE);
        assertEquals(0.804992f, albedo.y, TOLERANCE);
        assertEquals(0.804992f, albedo.z, TOLERANCE);
        assertEquals(0.0226646f, air.density().maxDensity() * air.coefficients().extinction(), 1e-6f);
        assertEquals(0.5f, air.henyeyGreensteinG(), TOLERANCE);
        assertEquals(400f, air.density().zeroDensityHeight(), TOLERANCE);
        assertEquals(400f, air.density().maxDensityHeight(), TOLERANCE);
    }

    /**
     * Where no fog states any air, the client uploads an extinction of 0.001 a block, an albedo of one
     * and a zero density height of 500. Over the volume's reach that hides about a fifth of what lies
     * behind it.
     */
    @Test
    void placesStatingNoAirHoldTheFallbacksThinGreyHaze() {
        Volumetric.Volume air = Volumetric.Volume.layered(Arrays.asList(null, null), Arrays.asList(null, null),
            Arrays.asList(null, null), Volumetric.Volume.FALLBACK_AIR);
        assertEquals(0.001f, air.density().maxDensity() * air.coefficients().extinction(), 1e-7f);
        assertEquals(1f, air.coefficients().albedo().x, TOLERANCE);
        assertEquals(500f, air.density().zeroDensityHeight(), TOLERANCE);
        assertEquals(0.75f, air.henyeyGreensteinG(), TOLERANCE);
        assertEquals(0.22f, 1 - (float) Math.exp(-air.opticalDepth(100, 0, 1, Volumetric.Volume.REACH,
            Volumetric.DistanceFade.NONE)), 0.01f);
    }

    /**
     * In full rain with no fog stating air or weather, the client uploads 0.004 a block with the air's
     * albedo: the weather's density record replaces the air's by the weather weight.
     */
    @Test
    void theWeatherWeightMixesTheAirsDensityTowardTheWeathers() {
        Volumetric.Volume air = Volumetric.Volume.FALLBACK_AIR;
        Volumetric.Volume rain = air.withDensity(air.density().mix(Volumetric.Volume.FALLBACK_WEATHER, 1));
        assertEquals(0.004f, rain.density().maxDensity() * rain.coefficients().extinction(), 1e-7f);
        Volumetric.Volume half = air.withDensity(air.density().mix(Volumetric.Volume.FALLBACK_WEATHER, 0.5f));
        assertEquals(0.0025f, half.density().maxDensity() * half.coefficients().extinction(), 1e-7f);
    }

    /** A file's heights are held to -64 and 320, so a fog stating 400 ramps under 320. */
    @Test
    void statedHeightsAreHeldToTheWorldsHeight() throws IOException {
        Volumetric.Density density = read(AIR.replace("\"zero_density_height\": 200", "\"zero_density_height\": 400")
            .replace("\"max_density_height\": 100", "\"max_density_height\": -100"))
            .volumetric().volume("air").density();
        assertEquals(320f, density.zeroDensityHeight(), TOLERANCE);
        assertEquals(-64f, density.maxDensityHeight(), TOLERANCE);
    }

    /**
     * Each frame the air moves a hundredth of the way to its target, each setting on its own: from the
     * fallback toward the haze above the density is 0.05 + 0.01 x (0.2 - 0.05) after one frame.
     */
    @Test
    void theEasedAirMovesAHundredthOfTheWayAFrame() throws IOException {
        Volumetric.Volume haze = read(AIR).volumetric().volume("air");
        Volumetric.Volume step = Volumetric.Volume.FALLBACK_AIR.toward(haze, 0.01f);
        assertEquals(0.0515f, step.density().maxDensity(), 1e-6f);
        assertEquals(0.0218f, step.coefficients().scattering().x(), 1e-6f);
        assertEquals(0.7475f, step.henyeyGreensteinG(), 1e-6f);
        assertEquals(497f, step.density().zeroDensityHeight(), 1e-3f);
    }

    /**
     * Along a path from 50 to 250, 50 blocks of height are whole, the ramp from 100 to 200 averages
     * a half and the rest is clear: 100 of the 200 blocks of rise, a half. Going down is the same.
     */
    @Test
    void theDensityAlongAPathFollowsTheRampBetweenItsHeights() throws IOException {
        Volumetric.Density density = read(AIR).volumetric().volume("air").density();
        assertEquals(0.2f * 0.5f * 400, density.along(50, 250, 400, 1, 1), TOLERANCE);
        assertEquals(0.2f * 0.5f * 400, density.along(250, 50, 400, 1, 1), TOLERANCE);
        // Level at 122.62 the share is (200 - 122.62) / 100 = 0.7738.
        assertEquals(0.2f * 0.7738f * 29.5f, density.along(122.62f, 122.62f, 29.5f, 1, 1), TOLERANCE);
        assertEquals(0f, density.along(210, 260, 70, 1, 1), TOLERANCE);
    }

    /**
     * With the heights the other way round the ramp is one block tall just under the zero density
     * height: full to 99, half on average from 99 to 100. From 50 to 250 that is 49.5 of 200 blocks.
     */
    @Test
    void reversedHeightsRampOverOneBlockUnderTheZeroDensityHeight() {
        Volumetric.Density reversed = new Volumetric.Density(0.2f, false, 100, 200);
        assertEquals(0.2f * 49.5f, reversed.along(50, 250, 200, 1, 1), TOLERANCE);
        assertEquals(0f, reversed.along(200, 300, 100, 1, 1), TOLERANCE);
        assertEquals(0.5f, reversed.share(99.5f), TOLERANCE);
    }

    /**
     * Equal heights, as all of Mojang's own fogs state them, ramp over the one block under them:
     * from 300 to 340 that is 19 whole blocks and half of one.
     */
    @Test
    void equalHeightsRampOverTheBlockUnderThem() {
        Volumetric.Density step = new Volumetric.Density(0.2f, false, 320, 320);
        assertEquals(0.2f * 19.5f, step.along(300, 340, 40, 1, 1), TOLERANCE);
        assertEquals(0.2f * 50, step.along(10, 60, 50, 1, 1), TOLERANCE);
        assertEquals(0.25f, step.share(319.75f), TOLERANCE);
        Volumetric.Density uniform = new Volumetric.Density(0.2f, true, 0, 0);
        assertEquals(0.2f * 40, uniform.along(300, 340, 40, 1, 1), TOLERANCE);
    }

    /** (1 - g^2) / (4 pi (1 + g^2 - 2 g cos)^1.5) with g 0.5: 0.75 / (4 pi 1.25^1.5) and 0.75 / (4 pi 0.125). */
    @Test
    void thePhaseIsHenyeyGreensteins() throws IOException {
        Volumetric.Volume air = read(AIR).volumetric().volume("air");
        assertEquals(0.0427058f, Volumetric.henyeyGreenstein(air.henyeyGreensteinG(), 0), TOLERANCE);
        assertEquals(0.4774648f, Volumetric.henyeyGreenstein(air.henyeyGreensteinG(), 1), TOLERANCE);
    }

    /** Air stating no asymmetry takes Bedrock's 0.75, and stated air keeps its own. */
    @Test
    void airStatingNoAsymmetryTakesBedrocksDefault() throws IOException {
        assertEquals(0.75f, read(AIR.replace("\"henyey_greenstein_g\": {\"air\": {\"henyey_greenstein_g\": 0.5}}",
            "\"henyey_greenstein_g\": {}")).volumetric().volume("air").henyeyGreensteinG(), TOLERANCE);
        assertEquals(0.5f, read(AIR).volumetric().volume("air").henyeyGreensteinG(), TOLERANCE);
    }

    /** An asymmetry past 0.99 either way is held there: at a right angle 0.0199 / (4 pi 1.9801^1.5) = 5.68346e-4. */
    @Test
    void theAsymmetryIsClampedToNinetyNineHundredths() {
        assertEquals(5.68346e-4f, Volumetric.henyeyGreenstein(1.5f, 0), 1e-8f);
        assertEquals(5.68346e-4f, Volumetric.henyeyGreenstein(-1, 0), 1e-8f);
    }

    /**
     * A surface of 0.4 grey 29.5 blocks off along a level ray at height 122.62, the sun straight up
     * at a radiance of pi, and an ambient of (0.5, 0.6, 0.8).
     *
     * The path's extinction is 0.16765 * 0.2 * 0.7738 * 29.5 = 0.765393, which keeps e^-0.765393 =
     * 0.465151 of the surface. The albedo is each channel's scattering over its scattering and
     * absorption: (0.8, 0.666667, 0.5). The light scattered at the right angle is pi * 0.0427058 =
     * 0.134165 of the sun plus the ambient, and 1 - 0.465151 of it reaches the eye, so red is
     * 0.4 * 0.465151 + 0.8 * 0.634165 * 0.534849 = 0.457406.
     */
    @Test
    void aSurfaceIsDimmedByThePathAndLitByWhatItScatters() throws IOException {
        Volumetric.Volume air = read(AIR).volumetric().volume("air");
        Vector3f seen = air.shade(new Vector3f(0.4f), 122.62f, 0, 29.5f, 29.5f, 0, new Vector3f((float) Math.PI),
            new Vector3f(0.5f, 0.6f, 0.8f), Volumetric.DistanceFade.NONE);
        assertEquals(0.457406f, seen.x, TOLERANCE);
        assertEquals(0.447838f, seen.y, TOLERANCE);
        assertEquals(0.435879f, seen.z, TOLERANCE);
    }

    /**
     * At height 190 the air is a tenth as dense, so its extinction is 0.0033530 a block. A wall 400
     * blocks off along the view axis sees the air only to the centre of Bedrock's last depth slice,
     * 0.025 + 249.975 (e^(4 * 95.5 / 96) - 1) / (e^4 - 1) = 244.7499 blocks, counted from the centre
     * of the slice half a slice before the first, -0.071159: 244.8211 blocks, which keeps
     * e^-0.820885 = 0.440042 of it: red is 0.4 * 0.440042 + 0.8 * 0.559958 = 0.623983. Bedrock counts
     * the air by view depth, so a ray 500 blocks long to a wall 400 deep takes the same.
     */
    @Test
    void theAirEndsAtTheLastDepthSliceOfBedrocksVolume() throws IOException {
        Volumetric.Volume air = read(AIR).volumetric().volume("air");
        Vector3f straight = air.shade(new Vector3f(0.4f), 190, 0, 400, 400, 0, new Vector3f(), new Vector3f(1),
            Volumetric.DistanceFade.NONE);
        assertEquals(0.623983f, straight.x, TOLERANCE);
        Vector3f slanted = air.shade(new Vector3f(0.4f), 190, 0, 500, 400, 0, new Vector3f(), new Vector3f(1),
            Volumetric.DistanceFade.NONE);
        assertEquals(0.623983f, slanted.x, TOLERANCE);
    }

    /**
     * Bedrock's PopulateVolume holds `1 - f` of each froxel's air, `f` the distance fog there. A
     * uniform air of 0.008 a block under a fog ramping from nothing at the eye to whole at 100 blocks
     * keeps the 0.0712 blocks behind the eye whole and half of the next 100, none past them:
     * 0.008 x 50.0712 = 0.400570 of extinction, where the air to the volume's far end holds
     * 0.008 x 244.8211 = 1.958569.
     */
    @Test
    void theDistanceFogTakesTheAirAwayPastItsEnd() {
        Volumetric.Volume air = new Volumetric.Volume(new Volumetric.Density(0.2f, true, 0, 0),
            new Volumetric.Coefficients(new Vector3f(0.04f), new Vector3f()), 0.5f);
        assertEquals(0.400570f, air.opticalDepth(100, 0, 1, 400, new Volumetric.DistanceFade(0, 100, 1000, 1001)),
            TOLERANCE);
        assertEquals(1.958569f, air.opticalDepth(100, 0, 1, 400, Volumetric.DistanceFade.NONE), TOLERANCE);
    }

    /**
     * The fog from 0 to 200 blocks and the edge from 40 to 80 cross at 50 blocks, where s / 200 and
     * (s - 40) / 40 are both a quarter. The air left is 50 - 6.25 blocks before the crossing and
     * 2 x 30 - (80^2 - 50^2) / 80 = 11.25 blocks after it, so 0.008 x (55 + 0.0712) = 0.440570.
     */
    @Test
    void theThickerOfTheFogAndTheEdgeTakesTheAir() {
        Volumetric.Volume air = new Volumetric.Volume(new Volumetric.Density(0.2f, true, 0, 0),
            new Volumetric.Coefficients(new Vector3f(0.04f), new Vector3f()), 0.5f);
        assertEquals(0.440570f, air.opticalDepth(100, 0, 1, 400, new Volumetric.DistanceFade(0, 200, 40, 80)),
            TOLERANCE);
    }

    /**
     * From 50 to 250 over 400 blocks weighed from one down to nothing: whole to a quarter of the way,
     * weighing 0.21875, then the ramp 1.5 - 2p weighed by 1 - p from a quarter to three quarters,
     * 0.145833, and nothing after: 0.2 x 400 x 0.364583 = 29.1667.
     */
    @Test
    void aWeightAlongThePathIsSummedWithTheRamp() throws IOException {
        Volumetric.Density density = read(AIR).volumetric().volume("air").density();
        assertEquals(29.1667f, density.along(50, 250, 400, 1, 0), 1e-3f);
    }

    private FogDefinition read(String json) throws IOException {
        Path file = directory.resolve("fog.json");
        Files.writeString(file, json);
        return FogDefinition.tryFrom(file);
    }
}
