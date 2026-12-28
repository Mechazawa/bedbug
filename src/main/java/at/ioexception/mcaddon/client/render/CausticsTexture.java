package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/** The caustics texture the active water names, a vertical strip of square frames, which the pack reads. */
final class CausticsTexture {
    static final Identifier ID = McAddon.id("dynamic/vibrant_caustics");
    /**
     * The caustics drawn where no pack names a texture of its own, as Bedrock draws its own: light
     * refracted by moving waves onto a floor, made by `tools/caustics/build.py`.
     */
    private static final Path OWN = FabricLoader.getInstance().getModContainer(McAddon.MOD_ID)
        .flatMap(mod -> mod.findPath("assets/mcaddon/textures/misc/caustics.png")).orElse(null);

    private static Path shown;
    private static int frames;

    private CausticsTexture() {
    }

    /** Shows the active water's caustics and writes their settings with the frames the texture holds. */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        WaterMedia.Caustics caustics = VibrantSettings.active().water().caustics();
        show(caustics.image() != null ? caustics.image() : OWN);
        StateSlot.CAUSTICS.put(state, caustics.settings().enabled() ? 1 : 0, caustics.settings().frameLength(),
            caustics.settings().power(), caustics.settings().scale(), frames);
    }

    /** Hands the texture at `image` to the pack, counting its frames; nothing where it is shown already. */
    private static void show(Path image) {
        if (Objects.equals(image, shown)) return;
        shown = image;
        frames = 0;
        MadeImages.release(ID);
        if (image == null) return;
        try (var in = Files.newInputStream(image)) {
            NativeImage strip = NativeImage.read(in);
            frames = strip.getHeight() / strip.getWidth();
            MadeImages.register(ID, strip);
        } catch (IOException unreadable) {
            McAddon.LOGGER.warn("Could not read the caustics texture {}.", image);
        }
    }

    /** Iris looks the texture up when it builds the pipeline, so some image has to hold the id. */
    static void placeholder() {
        if (MadeImages.pixels(ID) != null) return;
        MadeImages.register(ID, new NativeImage(NativeImage.Format.RGBA, 1, 1, true));
    }
}
