package at.ioexception.mcaddon.client.render;

//? if >=26.4 {
/*import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/^*
 * The images the client made while the game runs, each with the texture uploaded from it.
 *
 * From 26.4 the texture manager never closes a texture it was handed, so this owns them. The class
 * names client types in its signatures, so a dedicated server never loads it.
 ^/
public final class MadeImages {
    private static final Map<Identifier, MadeImage> MADE = new HashMap<>();

    private MadeImages() {
    }

    public static void register(Identifier id, NativeImage image) {
        TextureResources texture = TextureResources.from2dImage(id::toString, image);
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
        Optional.ofNullable(MADE.put(id, new MadeImage(image, texture))).ifPresent(MadeImage::close);
    }

    public static NativeImage pixels(Identifier id) {
        return Optional.ofNullable(MADE.get(id)).map(MadeImage::pixels).orElse(null);
    }

    public static void release(Identifier id) {
        Optional.ofNullable(MADE.remove(id)).ifPresent(MadeImage::close);
    }

    private record MadeImage(NativeImage pixels, TextureResources texture) {
        private void close() {
            texture.close();
            pixels.close();
        }
    }
}
*///?}
