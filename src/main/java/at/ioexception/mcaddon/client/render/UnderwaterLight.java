package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.platform.Platform;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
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
 * floor fifteen blocks down is unlit before the water dims it by its own extinction.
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

    /**
     * The sky light at a block as Bedrock leaves it in water: the brightest of {@link #sky} at each block a
     * path through water reaches, less a level for each block of the path, as sky light spreads through
     * air. Bedrock lowers no sky light through water (a floor under six blocks of water keeps full sky
     * light, FINDINGS-RE section 21.8), so the water under a roof beside an open shaft takes the shaft's
     * light, less its distance from it. Whether Bedrock spreads it sideways through water as through air
     * is decided here; the camera's sky light under a roof was not read from the client.
     */
    public static int spread(Level level, BlockPos start) {
        int best = sky(level, start);
        if (!level.getFluidState(start).is(FluidTags.WATER)) return best;
        LongSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        seen.add(start.asLong());
        queue.enqueue(start.asLong());
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (int steps = 1; steps < 15 - best && !queue.isEmpty(); steps++) {
            for (int count = queue.size(); count > 0; count--) {
                long from = queue.dequeueLong();
                for (Direction direction : Direction.values()) {
                    next.set(from).move(direction);
                    if (!seen.add(next.asLong()) || !level.isLoaded(next)) continue;
                    BlockState state = level.getBlockState(next);
                    if (state.getLightDampening() >= 15) continue;
                    best = Math.max(best, sky(level, next) - steps);
                    if (state.getFluidState().is(FluidTags.WATER)) queue.enqueue(next.asLong());
                }
            }
        }
        return best;
    }

    /** Meshes every section again, so the terrain takes the light the option asks for. */
    static void relight() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.level != null) Platform.rebuildSections(client);
    }
}
