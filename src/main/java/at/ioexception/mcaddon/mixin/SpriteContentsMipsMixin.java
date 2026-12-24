package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.render.BlockAtlasMips;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

/** Makes a block atlas sprite's mip levels with Bedrock's alpha while {@link BlockAtlasMips} asks for it. */
@Pseudo
@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents")
public abstract class SpriteContentsMipsMixin implements BlockAtlasMips.Sprite {
    @Unique
    private boolean onBlockAtlas;

    @Override
    public void mcaddon$markOnBlockAtlas() {
        onBlockAtlas = true;
    }

    //? if >=26 {
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(
        method = "increaseMipLevel", require = 1,
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/texture/MipmapGenerator;generateMipLevels"))
    private com.mojang.blaze3d.platform.NativeImage[] mcaddon$boxFilterAlpha(
        net.minecraft.resources.Identifier name,
        com.mojang.blaze3d.platform.NativeImage[] images, int levels,
        net.minecraft.client.renderer.texture.MipmapStrategy strategy, float alphaCutoffBias,
        com.mojang.blaze3d.platform.Transparency transparency,
        com.llamalad7.mixinextras.injector.wrapoperation.Operation<com.mojang.blaze3d.platform.NativeImage[]> make) {
        com.mojang.blaze3d.platform.NativeImage[] made =
            make.call(name, images, levels, strategy, alphaCutoffBias, transparency);
        if (onBlockAtlas && BlockAtlasMips.boxFilters()) BlockAtlasMips.boxFilterAlpha(made);
        return made;
    }
    //?}
}
