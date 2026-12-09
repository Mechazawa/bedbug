package at.ioexception.mcaddon.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.util.HashSet;
import java.util.Set;
//? if >=26.4 {
/*import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
*///?} else {
import net.minecraft.client.renderer.texture.DynamicTexture;
//?}

/**
 * The images the client makes while the game runs, each handed to the texture manager by an id in
 * place of whatever the id named.
 *
 * Before 26.4 a dynamic texture keeps its image. From 26.4 a texture is uploaded once from an image
 * and the texture manager never closes one it was handed, so this keeps both and closes them. The
 * class names client types in its signatures, so a dedicated server never loads it.
 */
public final class MadeImages {
    //? if >=26.4 {
    /*private static final Map<Identifier, MadeImage> MADE = new HashMap<>();
    *///?}

    private static final Set<Identifier> REGISTERED = new HashSet<>();

    private MadeImages() {
    }

    public static void register(Identifier id, NativeImage image) {
        REGISTERED.add(id);
        //? if >=26.4 {
        /*TextureResources texture = TextureResources.from2dImage(id::toString, image);
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
        Optional.ofNullable(MADE.put(id, new MadeImage(image, texture))).ifPresent(MadeImage::close);
        *///?} elif >=1.21.5 {
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, image));
        //?} else {
        /*Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(image));
        *///?}
    }

    /** The pixels of an image handed over by that id, or null where the id names none. */
    public static NativeImage pixels(Identifier id) {
        if (!REGISTERED.contains(id)) return null;
        //? if >=26.4 {
        /*return Optional.ofNullable(MADE.get(id)).map(MadeImage::pixels).orElse(null);
        *///?} else {
        return Minecraft.getInstance().getTextureManager().getTexture(id) instanceof DynamicTexture made
            ? made.getPixels() : null;
        //?}
    }

    /** Sends the pixels of an image handed over by that id to the GPU again, after they were changed. */
    public static void upload(Identifier id) {
        //? if >=26.4 {
        /*MadeImage made = MADE.get(id);
        TextureResources texture = TextureResources.from2dImage(id::toString, made.pixels());
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
        MADE.put(id, new MadeImage(made.pixels(), texture));
        made.texture().close();
        *///?} else {
        ((DynamicTexture) Minecraft.getInstance().getTextureManager().getTexture(id)).upload();
        //?}
    }

    /** Forgets an image handed over by that id, and frees it. */
    public static void release(Identifier id) {
        REGISTERED.remove(id);
        Minecraft.getInstance().getTextureManager().release(id);
        //? if >=26.4 {
        /*Optional.ofNullable(MADE.remove(id)).ifPresent(MadeImage::close);
        *///?}
    }

    //? if >=26.4 {
    /*private record MadeImage(NativeImage pixels, TextureResources texture) {
        private void close() {
            texture.close();
            pixels.close();
        }
    }
    *///?}
}
