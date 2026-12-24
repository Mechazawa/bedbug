package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Tells each sprite stitched into the block atlas so, before its mip levels are made. */
@Pseudo
@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteLoader")
public abstract class SpriteLoaderMipsMixin {
    //? if >=26 {
    @org.spongepowered.asm.mixin.Shadow
    @org.spongepowered.asm.mixin.Final
    private net.minecraft.resources.Identifier location;

    @org.spongepowered.asm.mixin.injection.Inject(method = "stitch", require = 1,
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void mcaddon$markBlockAtlas(java.util.List<net.minecraft.client.renderer.texture.SpriteContents> sprites,
        int mipLevel, java.util.concurrent.Executor executor,
        org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> info) {
        if (!net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS.equals(location)) return;
        at.ioexception.mcaddon.client.render.BlockAtlasMips.atlasStitching();
        sprites.forEach(sprite -> ((at.ioexception.mcaddon.client.render.BlockAtlasMips.Sprite) sprite)
            .mcaddon$markOnBlockAtlas());
    }
    //?}
}
