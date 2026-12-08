package at.ioexception.mcaddon.bedrock.water;

import at.ioexception.mcaddon.bedrock.fog.Volumetric;

/**
 * How a body of water dims what is seen through it and how much light it scatters back toward the
 * eye, per block, in the red, green and blue channels.
 *
 * Bedrock's shaders take water as two inputs. `WaterExtinctionCoefficients` is a per channel
 * extinction that dims the scene behind the water over the distance travelled in it.
 * `WaterAlbedoExtinction` is the water's volume: an albedo per channel and one extinction, since
 * Bedrock's volumes hold a single channel of extinction. Here the extinction is the sum of the
 * absorption and the scattering, the albedo is the scattering over that sum in each channel, which is
 * the single scattering albedo, and the volume's extinction is the sum's luminance.
 *
 * A block is a metre, so a coefficient per metre is a coefficient per block.
 */
public record WaterOptics(float[] extinction, float[] albedo, float volumeExtinction) {

    /** The weights Bedrock reduces a colour to one channel with. */
    static final float[] LUMA = {0.2126f, 0.7152f, 0.0722f};

    public static WaterOptics of(float[] absorption, float[] scattering) {
        float[] extinction = new float[3];
        float[] albedo = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            extinction[channel] = absorption[channel] + scattering[channel];
            albedo[channel] = extinction[channel] <= 0 ? 0 : scattering[channel] / extinction[channel];
        }
        return new WaterOptics(extinction, albedo, luminance(extinction));
    }

    /**
     * A fog's water medium: its density times its coefficients, with the absorption reduced to its
     * luminance and the volume's albedo and extinction as `Volumetric.Coefficients` gives them. The
     * density is `max_density`, which Mojang's page states with `uniform` for water.
     */
    public static WaterOptics of(Volumetric.Volume volume) {
        float density = volume.density().maxDensity();
        Volumetric.Coefficients light = volume.coefficients();
        float[] scattering = {light.scattering().x(), light.scattering().y(), light.scattering().z()};
        float absorbed = light.extinction() - luminance(scattering);
        float[] extinction = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            extinction[channel] = density * (absorbed + scattering[channel]);
        }
        org.joml.Vector3f albedo = light.albedo();
        return new WaterOptics(extinction, new float[] {albedo.x, albedo.y, albedo.z}, density * light.extinction());
    }

    /** This water's dimming of the scene, scattering light as `volume` does. */
    public WaterOptics scatteringAs(WaterOptics volume) {
        return new WaterOptics(extinction, volume.albedo, volume.volumeExtinction);
    }

    /** This water with its albedo coloured by a biome's water colour `dye`, linear, `contribution` of the way. */
    public WaterOptics dyed(float[] dye, float contribution) {
        float[] coloured = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            coloured[channel] = albedo[channel] * (1 + (dye[channel] - 1) * contribution);
        }
        return new WaterOptics(extinction, coloured, volumeExtinction);
    }

    /**
     * The numbers one frame is drawn with.
     *
     * @param light the brightness of the light the water scatters, from nothing to full
     * @param reach the farthest distance travelled in water, which is what the sky is
     */
    public WaterFrame lit(float light, float reach) {
        float[] scattered = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            scattered[channel] = light * albedo[channel];
        }
        return new WaterFrame(extinction.clone(), scattered, volumeExtinction, reach);
    }

    /** The water of one cell four blocks a side, by its quarter chunk position across, or null for none. */
    @FunctionalInterface
    public interface Cells {
        WaterOptics at(int quartX, int quartZ);
    }

    /**
     * The water at a place across the world, blended over the four cells around it, or null where none
     * of them holds any.
     *
     * Bedrock's water shaders read the water of the four texels of a biome map around the place and
     * mix every number linearly by how far the place lies between them, across only. Here a texel is
     * a cell, standing at its middle. A cell holding no water is left out and the rest share its
     * weight, since Bedrock has no biome without water.
     */
    public static WaterOptics around(double x, double z, Cells cells) {
        double acrossX = x / 4 - 0.5;
        double acrossZ = z / 4 - 0.5;
        int baseX = (int) Math.floor(acrossX);
        int baseZ = (int) Math.floor(acrossZ);
        float pastX = (float) (acrossX - baseX);
        float pastZ = (float) (acrossZ - baseZ);
        float[] extinction = new float[3];
        float[] albedo = new float[3];
        float volume = 0;
        float total = 0;
        for (int corner = 0; corner < 4; corner++) {
            int stepX = corner & 1;
            int stepZ = corner >> 1;
            float weight = (stepX == 1 ? pastX : 1 - pastX) * (stepZ == 1 ? pastZ : 1 - pastZ);
            WaterOptics cell = weight <= 0 ? null : cells.at(baseX + stepX, baseZ + stepZ);
            if (cell == null) continue;
            for (int channel = 0; channel < 3; channel++) {
                extinction[channel] += cell.extinction[channel] * weight;
                albedo[channel] += cell.albedo[channel] * weight;
            }
            volume += cell.volumeExtinction * weight;
            total += weight;
        }
        if (total <= 0) return null;
        for (int channel = 0; channel < 3; channel++) {
            extinction[channel] /= total;
            albedo[channel] /= total;
        }
        return new WaterOptics(extinction, albedo, volume / total);
    }

    static float luminance(float[] colour) {
        return LUMA[0] * colour[0] + LUMA[1] * colour[1] + LUMA[2] * colour[2];
    }
}
