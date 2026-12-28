package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.server.EntityPropertySync;
import at.ioexception.mcaddon.server.ServerSession;
import at.ioexception.mcaddon.server.VanillaEvents;
import at.ioexception.mcaddon.state.AddonState;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
public abstract class MobEventsMixin {
    @Inject(method = "finalizeSpawn", at = @At("TAIL"))
    private void mcaddon$spawned(net.minecraft.world.level.ServerLevelAccessor level,
        net.minecraft.world.DifficultyInstance difficulty, EntitySpawnReason reason,
        net.minecraft.world.entity.SpawnGroupData group,
        CallbackInfoReturnable<net.minecraft.world.entity.SpawnGroupData> info) {
        VanillaEvents.spawned((Mob) (Object) this, reason);
    }

    @Inject(method = "convertTo(Lnet/minecraft/world/entity/EntityType;Lnet/minecraft/world/entity/ConversionParams;"
        + "Lnet/minecraft/world/entity/EntitySpawnReason;"
        + "Lnet/minecraft/world/entity/ConversionParams$AfterConversion;)Lnet/minecraft/world/entity/Mob;",
        at = @At("RETURN"))
    private void mcaddon$transformed(CallbackInfoReturnable<Mob> info) {
        Mob into = info.getReturnValue();
        if (into == null) return;

        if ((Object) this instanceof net.minecraft.world.entity.monster.zombie.ZombieVillager zombie
            && into instanceof at.ioexception.mcaddon.bedrock.behaviour.CuredVillager cured
            && at.ioexception.mcaddon.registry.ActiveAddons.world().bedrockForVanilla()) {
            cured.mcaddon$cured(zombie);
        }
        AddonState state = ServerSession.stateOf((Mob) (Object) this);
        if (state != null) EntityPropertySync.passSkin((Mob) (Object) this, into, state);
        VanillaEvents.transformed(into);
    }
}
