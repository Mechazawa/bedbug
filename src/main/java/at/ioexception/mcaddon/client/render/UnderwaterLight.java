package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.platform.Platform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The sky light of what lies under water while the Water option is on.
 *
 * Java takes a level of sky light off for every block of water the light passes down through, so a
 * floor fifteen blocks down is unlit before the water passes dim it by the water's own extinction.
 * Bedrock lights what is under water by the sun and lets the water alone darken it, so a position in
 * water takes the sky light of the first block above its run of water. Block light stays as Java
 * spreads it.
 */
public final class UnderwaterLight {
    private UnderwaterLight() {
    }

    /** The packed light Java gave a position, with its sky raised when the position is in water. */
    public static int lift(int packed, BlockState state, BlockPos pos) {
        if (!state.getFluidState().is(FluidTags.WATER) || !VibrantVisuals.WATER.on()) return packed;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return packed;
        int sky = sky(level, pos);
        return sky > LightCoordsUtil.sky(packed) ? LightCoordsUtil.pack(LightCoordsUtil.block(packed), sky) : packed;
    }

    /** The sky light at a position, or at the first block above its run of water where that is brighter. */
    public static int sky(Level level, BlockPos pos) {
        BlockPos.MutableBlockPos above = pos.mutable();
        while (above.getY() < level.getMaxY() && level.getFluidState(above).is(FluidTags.WATER)) {
            above.move(Direction.UP);
        }
        return Math.max(level.getBrightness(LightLayer.SKY, pos), level.getBrightness(LightLayer.SKY, above));
    }

    /** Meshes every section again, so the terrain takes the light the option asks for. */
    static void relight() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.level != null) Platform.rebuildSections(client);
    }
}
