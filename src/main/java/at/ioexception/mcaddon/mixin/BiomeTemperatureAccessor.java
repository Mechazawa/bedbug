package at.ioexception.mcaddon.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** A biome's temperature at a block, lowered with height above the sea as Bedrock lowers it. */
@Mixin(Biome.class)
public interface BiomeTemperatureAccessor {
    @Invoker("getHeightAdjustedTemperature")
    float mcaddon$temperatureAt(BlockPos position, int seaLevel);
}
