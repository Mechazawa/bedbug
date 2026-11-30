package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.bedrock.behaviour.CuredVillager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.npc.villager.VillagerDataHolder;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Villager.class)
public abstract class CuredVillagerMixin implements CuredVillager {
    @Unique
    private static final String KEEPS_JOB = "mcaddon:keeps_job";

    @Unique
    private boolean mcaddonKeepsJob;

    @Override
    public void mcaddon$cured(VillagerDataHolder zombie) {
        Villager villager = (Villager) (Object) this;
        VillagerData data = villager.getVillagerData().withType(zombie.getVillagerData().type());
        if (villager.isBaby()) {
            villager.setVillagerData(data);
        } else if (data.profession().is(VillagerProfession.NITWIT)) {
            villager.setVillagerData(data.withProfession(villager.level().registryAccess(), VillagerProfession.NONE));
        } else {
            villager.setVillagerData(data);
            mcaddonKeepsJob = true;
        }
    }

    @Override
    public boolean mcaddon$keepsJob() {
        return mcaddonKeepsJob;
    }

    @Inject(method = "customServerAiStep", at = @At("TAIL"))
    private void mcaddon$claimJobSite(ServerLevel level, CallbackInfo info) {
        if (mcaddonKeepsJob && ((Villager) (Object) this).getBrain().hasMemoryValue(MemoryModuleType.JOB_SITE)) {
            mcaddonKeepsJob = false;
        }
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void mcaddon$saveKeptJob(ValueOutput output, CallbackInfo info) {
        if (mcaddonKeepsJob) output.putBoolean(KEEPS_JOB, true);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void mcaddon$readKeptJob(ValueInput input, CallbackInfo info) {
        mcaddonKeepsJob = input.getBooleanOr(KEEPS_JOB, false);
    }
}
