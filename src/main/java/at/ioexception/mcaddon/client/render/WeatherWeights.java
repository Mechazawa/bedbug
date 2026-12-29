package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

/**
 * The one weight by which Bedrock moves its Vibrant Visuals light into and out of weather, read from
 * the Bedrock client 1.26.65.1: the directional light's lux and colour, the sun's and the moon's tint,
 * the clouds' reach and the fog distances' mix with the weather fog all take it. Each game tick it
 * moves a hundredth of the way to its target, the rain level once for each place of the biome fog
 * layer round the camera ({@link PlayerFog#layer}) whose biome has precipitation, rain or snow, five
 * such places at full rain making the whole weight. A camera in a dry biome gets none. Only that tick
 * writes it, so a new level starts it at nothing and it climbs to its target.
 */
public final class WeatherWeights {
    /** The share of the way to its target the weight moves in a game tick. */
    private static final float PER_TICK = 0.01f;
    /** What each precipitating place adds to the target at full rain. */
    private static final float PER_PLACE = 0.2f;

    private static Level weighedIn;
    private static float weight;
    private static boolean settling;

    private WeatherWeights() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(WeatherWeights::tick);
    }

    private static void tick(Minecraft client) {
        if (client.level == null) {
            weighedIn = null;
            return;
        }
        if (client.isPaused() && weighedIn == client.level && !settling) return;

        float target = target(precipitating(client.level, PlatformRender.mainCamera(client).blockPosition()),
            client.level.getRainLevel(1));
        weight = settling ? target : advance(weighedIn == client.level ? weight : 0, target);
        settling = false;
        weighedIn = client.level;
    }

    private static int precipitating(ClientLevel level, BlockPos camera) {
        return (int) PlayerFog.layer(camera).filter(place -> level.getBiome(place).value().hasPrecipitation()).count();
    }

    /** The weight's target with `places` of the biome fog layer precipitating at the rain level `rain`. */
    static float target(int places, float rain) {
        return Math.clamp(PER_PLACE * places * rain, 0f, 1f);
    }

    /** The weight a game tick later. */
    static float advance(float weight, float target) {
        return weight + (target - weight) * PER_TICK;
    }

    /** Puts the weight at its target on the next tick, for a picture that must not wait for it. */
    public static void settle() {
        settling = true;
    }

    /**
     * The weight the fog distances mix toward the weather fog by: this one while the Bedbug Vibrant pack
     * draws, else the rain level where rain or snow falls on the camera's block under the open sky.
     */
    public static float atCamera(ClientLevel level, BlockPos camera, float partialTick) {
        if (VibrantPack.drawing()) return weight;
        return level.precipitationAt(camera) != Biome.Precipitation.NONE && level.canSeeSky(camera)
            ? level.getRainLevel(partialTick) : 0;
    }

    /** From 0 in clear weather to 1. */
    public static float weight() {
        return weight;
    }
}
