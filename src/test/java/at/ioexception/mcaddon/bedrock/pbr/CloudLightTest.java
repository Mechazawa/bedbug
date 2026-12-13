package at.ioexception.mcaddon.bedrock.pbr;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bedrock's clouds against what the Bedrock client 1.26.65.1 uploaded and drew.
 *
 * The cloud colour was read at noon (1, 1, 1), at tick 12500 (0.69326, 0.69326, 0.71030), at
 * midnight (0.1, 0.1, 0.15) and at noon in full rain (0.76157 grey). A noon underside seen about 35
 * degrees up from under the layer came out at (27.3, 28.5, 33.8) lux on average before the post
 * chain, with Mojang's sun of 100 lux in (255, 227, 215) overhead and its sky ambient of
 * (0.473333, 0.655911, 1) at 25.005.
 */
class CloudLightTest {
    @Test
    void theCloudColourFollowsTheSunsTurnAndTheRain() {
        assertArrayEquals(new float[] {1, 1, 1}, CloudLight.colour(6000, 0, 0), 1e-5f);
        assertArrayEquals(new float[] {0.69326f, 0.69326f, 0.71030f}, CloudLight.colour(12500, 0, 0), 5e-4f);
        assertArrayEquals(new float[] {0.1f, 0.1f, 0.15f}, CloudLight.colour(18000, 0, 0), 1e-5f);
        assertArrayEquals(new float[] {0.76157f, 0.76157f, 0.76157f}, CloudLight.colour(6000, 1, 0), 1e-4f);
    }

    /** A cloud fogs from 0.9 of `R mix(3, 1, k)`: 960 blocks clear at R 320, 320 at full weather, 640 half way. */
    @Test
    void theCloudsFogFurtherInClearWeather() {
        assertEquals(960, CloudLight.fogReach(0, 320), 1e-3f);
        assertEquals(320, CloudLight.fogReach(1, 320), 1e-3f);
        assertEquals(640, CloudLight.fogReach(0.5f, 320), 1e-3f);
    }

    @Test
    void eachFaceTakesTheMeshsShade() {
        assertEquals(1, CloudLight.shade(new float[] {0, 1, 0}), 1e-6f);
        assertEquals(191 / 255f, CloudLight.shade(new float[] {0, -1, 0}), 1e-6f);
        assertEquals(235 / 255f, CloudLight.shade(new float[] {-1, 0, 0}), 1e-6f);
        assertEquals(1, CloudLight.shade(new float[] {0, 0, 1}), 1e-6f);
    }

    @Test
    void aNoonUndersideIsWhatBedrockDrew() {
        float elevation = (float) Math.toRadians(35);
        float[] up = {0, (float) Math.sin(elevation), (float) Math.cos(elevation)};
        float[] underside = {0, CloudLight.BOTTOM, 0};
        float thickness = CloudLight.throughSlab(underside, up);
        float[] middle = {up[0] * thickness / 2, CloudLight.BOTTOM + up[1] * thickness / 2, up[2] * thickness / 2};
        float[] overhead = {0, 1, 0};
        float lightDepth = CloudLight.throughSlab(middle, overhead);

        float shade = CloudLight.shade(new float[] {0, -1, 0});
        float[] face = {shade, shade, shade};
        float[] sun = {100, 100 * 227 / 255f, 100 * 215 / 255f};
        float[] direct = CloudLight.direct(face, new float[] {0, -1, 0}, new float[] {-up[0], -up[1], -up[2]},
            overhead, sun, thickness, lightDepth);
        float[] sky = {0.473333f, 0.655911f, 1};
        float[] lit = new float[3];
        for (int channel = 0; channel < 3; channel++) lit[channel] = shade * sky[channel] * 25.005f + direct[channel];

        assertArrayEquals(new float[] {27.3f, 28.5f, 33.8f}, lit, 1.5f);
    }
}
