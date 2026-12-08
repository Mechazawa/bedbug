package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.client.integration.IrisIntegration;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Bedbug Vibrant, the Iris shader pack that draws what Java's own renderer cannot: the parts of
 * Vibrant Visuals that need a sun shadow map or the terrain shader.
 *
 * The pack ships in the jar and is copied into Iris's `shaderpacks` folder as the client starts, so
 * the player picks it in Iris's own shader pack screen. Its programs never change. What the active
 * add-ons state reaches them through {@link #STATE}, an image of one row whose texels each hold a
 * float as its four bytes, written again every client tick and read by the pack as an Iris custom
 * texture.
 */
public final class VibrantPack {
    public static final String NAME = "Bedbug Vibrant";
    public static final Identifier STATE = McAddon.id("dynamic/vibrant_state");
    /** The texels of {@link #STATE}; `state.glsl` names each one. */
    public static final int SLOTS = 64;

    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");

    private VibrantPack() {
    }

    public static void register() {
        if (!IRIS) return;
        install(FabricLoader.getInstance().getGameDir().resolve("shaderpacks").resolve(NAME));
        ClientTickEvents.END_CLIENT_TICK.register(client -> write(state()));
    }

    /** Whether an Iris shader pack draws the world, which then takes the place of this mod's passes. */
    public static boolean shaderPackInUse() {
        return IRIS && IrisIntegration.shaderPackInUse();
    }

    private static void install(Path root) {
        Path source = FabricLoader.getInstance().getModContainer(McAddon.MOD_ID).orElseThrow()
            .findPath("shaderpack").orElseThrow();
        try {
            if (Files.exists(root.resolve("shaders"))) {
                try (Stream<Path> old = Files.walk(root.resolve("shaders"))) {
                    for (Path path : old.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
                }
            }
            try (Stream<Path> files = Files.walk(source)) {
                for (Path path : files.filter(Files::isRegularFile).toList()) {
                    Path target = root.resolve(source.relativize(path).toString());
                    Files.createDirectories(target.getParent());
                    Files.copy(path, target);
                }
            }
        } catch (IOException failed) {
            throw new UncheckedIOException("Could not write the " + NAME + " shader pack to " + root, failed);
        }
    }

    private static float[] state() {
        float[] slots = new float[SLOTS];
        int flags = 0;
        for (VibrantVisuals part : VibrantVisuals.values()) {
            if (part.on()) flags |= 1 << part.ordinal();
        }
        slots[0] = flags;
        return slots;
    }

    private static void write(float[] slots) {
        NativeImage image = MadeImages.pixels(STATE);
        if (image == null) {
            image = new NativeImage(NativeImage.Format.RGBA, SLOTS, 1, false);
            MadeImages.register(STATE, image);
        }
        for (int i = 0; i < SLOTS; i++) image.setPixelABGR(i, 0, Float.floatToRawIntBits(slots[i]));
        MadeImages.upload(STATE);
    }
}
