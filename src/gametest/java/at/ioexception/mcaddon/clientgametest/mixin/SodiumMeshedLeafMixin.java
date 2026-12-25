package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.Meshed;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands `Meshed` every face of a leaf block that Sodium's mesher does not cull. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.model.AbstractBlockRenderContext", remap = false)
public abstract class SodiumMeshedLeafMixin {
    @Shadow(remap = false)
    protected net.minecraft.world.level.block.state.BlockState state;

    @Shadow(remap = false)
    protected net.minecraft.core.BlockPos pos;

    @Inject(method = "renderQuad", require = 0, at = @At(value = "INVOKE", target = "processQuad"))
    private void mcaddon$count(net.caffeinemc.mods.sodium.client.render.model.MutableQuadViewImpl quad,
        CallbackInfo info) {
        if (quad.getCullFace() != null && state.is(net.minecraft.tags.BlockTags.LEAVES)) {
            Meshed.leafFace(pos, quad.getCullFace());
        }
    }
}
