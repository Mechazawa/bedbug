package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Leaves out the missing model warning for each state of a dormant add-on's block from 26 on. Such a
 * block stays registered while no pack offers its models, so every resource reload would name each of
 * its states. Before 26 `BlockStateModelLoaderMixin` and `ModelBakeryMixin` skip the block instead.
 */
@Pseudo
@Mixin(targets = "net.minecraft.client.resources.model.ModelManager")
public abstract class DormantBlockModelMixin {
    //? if >=26 {
    @com.llamalad7.mixinextras.injector.WrapWithCondition(method = "lambda$createBlockStateToModelDispatch$0",
        at = @org.spongepowered.asm.mixin.injection.At(value = "INVOKE",
            target = "Lorg/slf4j/Logger;warn(Ljava/lang/String;Ljava/lang/Object;)V"))
    private static boolean mcaddon$unlessDormant(org.slf4j.Logger logger, String message, Object state) {
        return !(state instanceof net.minecraft.world.level.block.state.BlockState blockState
            && at.ioexception.mcaddon.registry.ActiveAddons.isDormant(net.minecraft.core.registries.Registries.BLOCK,
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(blockState.getBlock())));
    }
    //?}
}
