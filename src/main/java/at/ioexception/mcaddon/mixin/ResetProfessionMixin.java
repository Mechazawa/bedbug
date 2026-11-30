package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.bedrock.behaviour.CuredVillager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.ResetProfession;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A cured villager keeps its job until it claims a job site, so Java's reset passes it by until then. */
@Mixin(ResetProfession.class)
public abstract class ResetProfessionMixin {
    @Inject(method = "lambda$create$2", at = @At("HEAD"), cancellable = true)
    private static void mcaddon$keepCuredJob(ServerLevel level, Villager villager, long time,
        CallbackInfoReturnable<Boolean> info) {
        if (((CuredVillager) villager).mcaddon$keepsJob()) info.setReturnValue(false);
    }
}
