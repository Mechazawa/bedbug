package at.ioexception.mcaddon.client.screen;

import at.ioexception.mcaddon.client.render.MadeImages;
import at.ioexception.mcaddon.platform.Platform;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** The pack icons one screen shows, each image loaded once and released when the screen goes. */
final class PackIcons {
    private static final Identifier UNKNOWN = Platform.id("minecraft", "textures/misc/unknown_pack.png");

    private final Map<Path, Identifier> loaded = new HashMap<>();

    /** The image at `file` as a texture, or the game's blank pack icon where there is none or it cannot be read. */
    Identifier of(Path file) {
        if (file == null) return UNKNOWN;
        return loaded.computeIfAbsent(file, key -> {
            if (!Files.isRegularFile(key)) return UNKNOWN;
            Identifier id = Platform.id("mcaddon", "addon_icon/" + Integer.toHexString(key.toString().hashCode()));
            try (InputStream stream = Files.newInputStream(key)) {
                MadeImages.register(id, NativeImage.read(stream));
                return id;
            } catch (IOException | RuntimeException unreadable) {
                return UNKNOWN;
            }
        });
    }

    void release() {
        loaded.values().stream().filter(id -> !id.equals(UNKNOWN)).forEach(MadeImages::release);
        loaded.clear();
    }
}
