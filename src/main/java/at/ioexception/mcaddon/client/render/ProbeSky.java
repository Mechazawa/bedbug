package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.StarField;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.attribute.EnvironmentAttributes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.FloatBuffer;
import java.util.Optional;

/**
 * What the Bedbug Vibrant pack's sky needs beside the state image: the star field ({@link StarMap}) as
 * {@link #STARS}, each star's alpha in the order the sky draws them as {@link #STAR_ALPHAS}, and the moon
 * of tonight's phase as {@link #MOON}, Java's own 32 by 32 tile of `textures/environment/celestial/moon/`,
 * read through the resource packs.
 */
public final class ProbeSky {
    public static final Identifier STARS = McAddon.id("dynamic/probe_stars");
    public static final Identifier MOON = McAddon.id("dynamic/probe_moon");
    public static final Identifier STAR_ALPHAS = McAddon.id("dynamic/star_alphas");
    private static final float STAR_MEAN = StarMap.meanLight();
    private static final int MOON_TILE = 32;
    /** How often, in client ticks, the moon tile is asked whether the resources were reloaded. */
    private static final int MOON_LOOK = 20;
    /** The phase and the pack the moon tile was read for: a reload opens every pack afresh. */
    private static String moonPhase;
    private static Object moonSource;
    private static int moonLookedAt;
    /** The mean of the moon tile's texels in linear light. */
    private static float[] moonMean = new float[3];

    private ProbeSky() {
    }

    /**
     * Makes sure the moon tile stands for tonight's phase and the resources loaded now, and writes the
     * state slots the two images go with: the angle Java turns its stars by in radians, the stars' mean
     * light ({@link StarMap#meanLight}) and the moon tile's mean texel.
     */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        Minecraft client = tick.client();
        Camera camera = tick.camera();
        String phase = camera.attributeProbe().getValue(EnvironmentAttributes.MOON_PHASE, 1f).getSerializedName();
        if (!phase.equals(moonPhase) || ++moonLookedAt >= MOON_LOOK) {
            moonLookedAt = 0;
            showMoon(client, phase);
        }
        float starAngle = (float) Math.toRadians(camera.attributeProbe().getValue(EnvironmentAttributes.STAR_ANGLE,
            client.getDeltaTracker().getGameTimeDeltaPartialTick(false)));
        StateSlot.PROBE_SKY.put(state, starAngle, STAR_MEAN, moonMean[0], moonMean[1], moonMean[2]);
    }

    /**
     * Holds the star map and a moon that draws nothing before any frame: Iris looks a custom texture up as
     * it builds the pipeline.
     */
    static void placeholders() {
        if (MadeImages.pixels(STARS) == null) MadeImages.register(STARS, starImage());
        if (MadeImages.pixels(MOON) == null) MadeImages.register(MOON, darkTile());
        if (MadeImages.pixels(STAR_ALPHAS) == null) MadeImages.register(STAR_ALPHAS, starAlphas());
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

    /** One texel a star, its alpha out of 255 in red. */
    private static NativeImage starAlphas() {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, StarField.STARS.size(), 1, false);
        for (int star = 0; star < StarField.STARS.size(); star++) {
            image.setPixelABGR(star, 0, 0xFF000000 | StarField.STARS.get(star).alpha());
        }
        return image;
    }

    /** A tile of black, which the probe reads as no moon. */
    private static NativeImage darkTile() {
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, MOON_TILE, MOON_TILE, false);
        image.fillRect(0, 0, MOON_TILE, MOON_TILE, 0xFF000000);
        return image;
    }

    /**
     * Reads tonight's tile again where the phase or the pack it comes from changed. A tile that is
     * missing, unreadable or not 32 by 32 leaves the probe with no moon.
     */
    private static void showMoon(Minecraft client, String phase) {
        Identifier tile = Identifier.withDefaultNamespace("textures/environment/celestial/moon/" + phase + ".png");
        Optional<Resource> resource = client.getResourceManager().getResource(tile);
        Object source = resource.map(Resource::source).orElse(null);
        if (phase.equals(moonPhase) && source == moonSource) return;
        moonPhase = phase;
        moonSource = source;
        NativeImage image = resource.map(found -> read(found, tile)).orElse(null);
        if (image == null || image.getWidth() != MOON_TILE || image.getHeight() != MOON_TILE) {
            if (image != null) {
                McAddon.LOGGER.warn("The moon texture {} is not {} by {}, so the sky probe holds no moon.", tile,
                    MOON_TILE, MOON_TILE);
                image.close();
            }
            image = darkTile();
        }
        moonMean = mean(image);
        MadeImages.register(MOON, image);
    }

    private static NativeImage read(Resource resource, Identifier tile) {
        try (InputStream in = resource.open()) {
            return NativeImage.read(in);
        } catch (IOException unreadable) {
            McAddon.LOGGER.warn("Could not read the moon texture {}.", tile);
            return null;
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
