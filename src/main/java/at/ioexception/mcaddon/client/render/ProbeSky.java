package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.attribute.EnvironmentAttributes;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * What the Bedbug Vibrant pack's sky probe needs of Java's own sky beside the state image: the star
 * field ({@link StarMap}) as {@link #STARS}, and the moon of tonight's phase as {@link #MOON}, Java's
 * own 32 by 32 tile of `textures/environment/celestial/moon/`, read through the resource packs.
 */
public final class ProbeSky {
    public static final Identifier STARS = McAddon.id("dynamic/probe_stars");
    public static final Identifier MOON = McAddon.id("dynamic/probe_moon");
    private static final float STAR_MEAN = StarMap.meanLight();
    private static String moonShown;
    /** The mean of the moon tile's texels in linear light. */
    private static float[] moonMean = new float[3];

    private ProbeSky() {
    }

    /**
     * Makes sure both images stand for this moment and answers the state slots they go with: the angle
     * Java turns its stars by in radians, the stars' mean light ({@link StarMap#meanLight}) and the moon
     * tile's mean texel.
     */
    static float[] slots(Minecraft client, Camera camera) {
        if (MadeImages.pixels(STARS) == null) MadeImages.register(STARS, starImage());
        String phase = camera.attributeProbe().getValue(EnvironmentAttributes.MOON_PHASE, 1f).getSerializedName();
        if (!phase.equals(moonShown) || MadeImages.pixels(MOON) == null) showMoon(client, phase);
        float starAngle = (float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.STAR_ANGLE,
            client.getDeltaTracker().getGameTimeDeltaPartialTick(false)));
        return new float[] {starAngle, STAR_MEAN, moonMean[0], moonMean[1], moonMean[2]};
    }

    /** Holds an image under both ids before any frame: Iris looks a custom texture up as it builds the pipeline. */
    static void placeholders() {
        for (Identifier id : new Identifier[] {STARS, MOON}) {
            if (MadeImages.pixels(id) == null) {
                MadeImages.register(id, new NativeImage(NativeImage.Format.RGBA, 1, 1, true));
            }
        }
    }

    /** The star map with each texel's light as sixteen bits, the high byte in red and the low in green. */
    private static NativeImage starImage() {
        float[] light = StarMap.texels();
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, StarMap.SIZE, StarMap.SIZE, false);
        for (int row = 0; row < StarMap.SIZE; row++) {
            for (int column = 0; column < StarMap.SIZE; column++) {
                int value = Math.round(Math.min(light[row * StarMap.SIZE + column], 1f) * 65535);
                image.setPixelABGR(column, row, 0xFF000000 | (value & 0xFF) << 8 | value >>> 8);
            }
        }
        return image;
    }

    private static void showMoon(Minecraft client, String phase) {
        moonShown = phase;
        Identifier tile = Identifier.withDefaultNamespace("textures/environment/celestial/moon/" + phase + ".png");
        Optional<Resource> resource = client.getResourceManager().getResource(tile);
        if (resource.isEmpty()) return;
        try (InputStream in = resource.get().open()) {
            NativeImage image = NativeImage.read(in);
            moonMean = mean(image);
            MadeImages.register(MOON, image);
        } catch (IOException unreadable) {
            McAddon.LOGGER.warn("Could not read the moon texture {}.", tile);
        }
    }

    private static float[] mean(NativeImage image) {
        float[] sum = new float[3];
        for (int row = 0; row < image.getHeight(); row++) {
            for (int column = 0; column < image.getWidth(); column++) {
                int argb = image.getPixel(column, row);
                sum[0] += SurfaceLight.linear((argb >> 16 & 0xFF) / 255f);
                sum[1] += SurfaceLight.linear((argb >> 8 & 0xFF) / 255f);
                sum[2] += SurfaceLight.linear((argb & 0xFF) / 255f);
            }
        }
        int texels = image.getWidth() * image.getHeight();
        return new float[] {sum[0] / texels, sum[1] / texels, sum[2] / texels};
    }
}
