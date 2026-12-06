package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.registry.RecipeRules;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A recipe stating `assume_symmetry` false never matches its pattern's mirror image. */
@Mixin(ShapedRecipePattern.class)
public abstract class ShapedRecipeMirrorMixin {
    @WrapOperation(method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;)Z", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/item/crafting/ShapedRecipePattern;matches("
            + "Lnet/minecraft/world/item/crafting/CraftingInput;Z)Z"))
    private boolean mcaddon$unmirrored(ShapedRecipePattern pattern, CraftingInput input, boolean mirrored,
                                       Operation<Boolean> original) {
        return (!mirrored || RecipeRules.mirrors(pattern)) && original.call(pattern, input, mirrored);
    }
}
