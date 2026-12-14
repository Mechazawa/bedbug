package at.ioexception.mcaddon.bedrock.water;

/**
 * How a body of water dims what is seen through it and how much light it scatters back toward the
 * eye, per block, in the red, green and blue channels.
 *
 * Bedrock's shaders take water as two inputs, as read from the Bedrock client 1.26.65.1.
 * `WaterExtinctionCoefficients` is the extinction `a + b` per channel, which dims the scene behind
 * the water over the distance travelled in it. `WaterAlbedoExtinction` is the water's volume: the
 * albedo `b / (a + b)` per channel, nothing where that sum is under {@link #LEAST}, and one
 * extinction, the Rec. 709 luminance of `a + b`, since Bedrock's volumes hold a single channel.
 *
 * A block is a metre, so a coefficient per metre is a coefficient per block.
 */
public record WaterOptics(float[] extinction, float[] albedo, float volumeExtinction) {

    /** The weights Bedrock reduces a colour to one channel with. */
    static final float[] LUMA = {0.2126f, 0.7152f, 0.0722f};

    /** The least extinction Bedrock divides by for an albedo. */
    public static final float LEAST = 1.19e-7f;

    public static WaterOptics of(float[] absorption, float[] scattering) {
        float[] extinction = new float[3];
        float[] albedo = new float[3];
        for (int channel = 0; channel < 3; channel++) {
            extinction[channel] = absorption[channel] + scattering[channel];
            albedo[channel] = extinction[channel] < LEAST ? 0 : scattering[channel] / extinction[channel];
        }
        return new WaterOptics(extinction, albedo, luminance(extinction));
    }

    /**
     * The numbers one frame is drawn with.
     *
     * @param reach the farthest distance travelled in water, which is what the sky is
     */
    public WaterFrame lit(WaterFrame.Light light, float reach) {
        return new WaterFrame(extinction.clone(), albedo.clone(), volumeExtinction, reach, light);
    }

    /** The side of a cell of Bedrock's water biome map, in blocks, which is a chunk's. */
    public static final int CELL = 16;

    /** The water of one cell {@link #CELL} blocks a side, by its chunk position, or null for none. */
    @FunctionalInterface
    public interface Cells {
        WaterOptics at(int cellX, int cellZ);
    }

    /**
     * The water at a place across the world, blended over the four cells around it, or null where none
     * of them holds any.
     *
     * Bedrock's water shaders read the cell a place lies in and the cells one further along x and z,
     * and mix every number bilinearly by how far the place lies into its cell, across only (read from
     * the Bedrock client 1.26.65.1, FINDINGS-RE sections 55.6 and 55.7). So a cell's water is whole
     * at its lowest corner. A cell holding no water is left out and the rest share its weight, since
     * Bedrock has no biome without water.
     */
    public static WaterOptics around(double x, double z, Cells cells) {
        double acrossX = x / CELL;
        double acrossZ = z / CELL;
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
