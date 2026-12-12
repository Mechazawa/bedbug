package at.ioexception.mcaddon.bedrock.fog;

import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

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
     * Half the places round the camera hold the air and half hold none, as at the edge of Bedrock's
     * forest beside a taiga, where its volume held half the taiga's air: the air keeps its albedo,
     * its asymmetry and its heights, at half its extinction.
     */
    @Test
    void airHalfTheWayToAPlaceWithNoneHoldsHalfItsDensity() throws IOException {
        Volumetric.Volume air = read(AIR).volumetric().volume("air");
        Volumetric.Volume mixed = Volumetric.Volume.blend(Map.of(air, 2f), 4f);

        assertEquals(0.5f * 0.2f * 0.16765f, mixed.coefficients().extinction() * mixed.density().maxDensity(),
            TOLERANCE * TOLERANCE);
        assertEquals(air.coefficients().albedo().x, mixed.coefficients().albedo().x, TOLERANCE);
        assertEquals(0.5f, mixed.henyeyGreensteinG(), TOLERANCE);
        assertEquals(1f, mixed.density().share(100), TOLERANCE);
        assertEquals(0.5f, mixed.density().share(150), TOLERANCE);
        assertNull(Volumetric.Volume.blend(Map.of(), 4f));
    }

    /**
     * Along a path from 50 to 250, 50 blocks of height are whole, the ramp from 100 to 200 averages
     * a half and the rest is clear: 100 of the 200 blocks of rise, a half. Going down is the same.
     */
    @Test
    void theDensityAlongAPathFollowsTheRampBetweenItsHeights() throws IOException {
        Volumetric.Density density = read(AIR).volumetric().volume("air").density();
        assertEquals(0.2f * 0.5f * 400, density.along(50, 250, 400), TOLERANCE);
        assertEquals(0.2f * 0.5f * 400, density.along(250, 50, 400), TOLERANCE);
        // Level at 122.62 the share is (200 - 122.62) / 100 = 0.7738.
        assertEquals(0.2f * 0.7738f * 29.5f, density.along(122.62f, 122.62f, 29.5f), TOLERANCE);
        assertEquals(0f, density.along(210, 260, 70), TOLERANCE);
    }

    /**
     * With the heights the other way round the ramp is one block tall just under the zero density
     * height: full to 99, half on average from 99 to 100. From 50 to 250 that is 49.5 of 200 blocks.
     */
    @Test
    void reversedHeightsRampOverOneBlockUnderTheZeroDensityHeight() {
        Volumetric.Density reversed = new Volumetric.Density(0.2f, false, 100, 200);
        assertEquals(0.2f * 49.5f, reversed.along(50, 250, 200), TOLERANCE);
        assertEquals(0f, reversed.along(200, 300, 100), TOLERANCE);
        assertEquals(0.5f, reversed.share(99.5f), TOLERANCE);
    }

    /**
     * Equal heights, as all of Mojang's own fogs state them, ramp over the one block under them:
     * from 300 to 340 that is 19 whole blocks and half of one.
     */
    @Test
    void equalHeightsRampOverTheBlockUnderThem() {
        Volumetric.Density step = new Volumetric.Density(0.2f, false, 320, 320);
        assertEquals(0.2f * 19.5f, step.along(300, 340, 40), TOLERANCE);
        assertEquals(0.2f * 50, step.along(10, 60, 50), TOLERANCE);
        assertEquals(0.25f, step.share(319.75f), TOLERANCE);
        Volumetric.Density uniform = new Volumetric.Density(0.2f, true, 0, 0);
        assertEquals(0.2f * 40, uniform.along(300, 340, 40), TOLERANCE);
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
            new Vector3f(0.5f, 0.6f, 0.8f));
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
        Vector3f straight = air.shade(new Vector3f(0.4f), 190, 0, 400, 400, 0, new Vector3f(), new Vector3f(1));
        assertEquals(0.623983f, straight.x, TOLERANCE);
        Vector3f slanted = air.shade(new Vector3f(0.4f), 190, 0, 500, 400, 0, new Vector3f(), new Vector3f(1));
        assertEquals(0.623983f, slanted.x, TOLERANCE);
    }

    private FogDefinition read(String json) throws IOException {
        Path file = directory.resolve("fog.json");
        Files.writeString(file, json);
        return FogDefinition.tryFrom(file);
    }
}
