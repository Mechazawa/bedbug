package at.ioexception.mcaddon.client.render;

//? if >=26.3 {
/*import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} else {
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.Predicate;

/**
 * The top faces of the two highest runs of water in every column within the render distance, by
 * which the water surface pass tells a water surface from any other translucent block.
 *
 * A column is one texel of a square texture as many chunks across as the render distance spans, at
 * its world position modulo that width, so the texture never moves with the camera and every chunk
 * in reach has a place of its own. A texel holds the two heights above the world's lowest block, 0
 * for none, each in two bytes with the low byte first. A chunk is read again when it loads, when a
 * block in it changes, and when it first comes into reach.
 */
public final class WaterTops {
    private static final int SIDE = 16;
    private static final long NONE = Long.MIN_VALUE;
    private static final Predicate<BlockState> WATER = state -> state.getFluidState().is(FluidTags.WATER);
    private static final LongSet CHANGED = new LongOpenHashSet();
    private static final ByteBuffer TILE = MemoryUtil.memAlloc(SIDE * SIDE * 4);

    private static ClientLevel level;
    private static int chunksAcross;
    /** The chunk each place of the texture holds, by its packed position. */
    private static long[] held;
    private static GpuTexture texture;
    private static GpuTextureView view;

    private WaterTops() {
    }

    public static void changed(BlockPos pos) {
        if (texture != null) CHANGED.add(ChunkPos.pack(pos));
    }

    public static void loaded(LevelChunk chunk) {
        if (texture != null) CHANGED.add(chunk.getPos().pack());
    }

    /**
     * Brings every chunk within `radius` chunks of the camera's chunk up to date and answers the
     * texture, which is `2 * radius + 1` chunks across.
     */
    public static GpuTextureView around(ClientLevel current, int centreX, int centreZ, int radius) {
        int across = 2 * radius + 1;
        GpuDevice device = RenderSystem.getDevice();
        if (current != level || across != chunksAcross) {
            if (texture != null) {
                view.close();
                texture.close();
            }
            texture = device.createTexture(() -> "mcaddon water tops",
                GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                //? if >=26.3 {
                /*com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,
                *///?} elif >=26.2 {
                com.mojang.blaze3d.GpuFormat.RGBA8_UNORM,
                //?} else {
                /*com.mojang.blaze3d.textures.TextureFormat.RGBA8,
                *///?}
                across * SIDE, across * SIDE, 1, 1);
            view = device.createTextureView(texture);
            held = new long[across * across];
            Arrays.fill(held, NONE);
            level = current;
            chunksAcross = across;
        }

        CommandEncoder encoder = device.createCommandEncoder();
        for (int x = centreX - radius; x <= centreX + radius; x++) {
            for (int z = centreZ - radius; z <= centreZ + radius; z++) {
                long pos = ChunkPos.pack(x, z);
                int column = Math.floorMod(x, across);
                int row = Math.floorMod(z, across);
                if (held[column + row * across] == pos && !CHANGED.contains(pos)) continue;
                held[column + row * across] = pos;
                write(current.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false), TILE.clear());
                //? if >=26.2 {
                encoder.writeToTexture(texture, TILE, 0, 0, column * SIDE, row * SIDE, SIDE, SIDE);
                //?} else {
                /*encoder.writeToTexture(texture, TILE, com.mojang.blaze3d.platform.NativeImage.Format.RGBA, 0, 0,
                    column * SIDE, row * SIDE, SIDE, SIDE);
                *///?}
            }
        }
        CHANGED.clear();
        return view;
    }

    /** Fills the tile, a row of texels for each z, with the chunk's water tops, or with none. */
    private static void write(LevelChunk chunk, ByteBuffer tile) {
        int[] tops = new int[SIDE * SIDE * 2];
        if (chunk != null) {
            boolean[] waterAbove = new boolean[SIDE * SIDE];
            LevelChunkSection[] sections = chunk.getSections();
            for (int index = sections.length - 1; index >= 0; index--) {
                LevelChunkSection section = sections[index];
                if (section.hasOnlyAir() || !section.maybeHas(WATER)) {
                    Arrays.fill(waterAbove, false);
                    continue;
                }
                int bottom = index * SIDE;
                for (int y = SIDE - 1; y >= 0; y--) {
                    for (int texel = 0; texel < SIDE * SIDE; texel++) {
                        boolean water = section.getFluidState(texel % SIDE, y, texel / SIDE).is(FluidTags.WATER);
                        if (water && !waterAbove[texel]) {
                            int slot = tops[texel * 2] == 0 ? texel * 2 : texel * 2 + 1;
                            if (tops[slot] == 0) tops[slot] = bottom + y + 1;
                        }
                        waterAbove[texel] = water;
                    }
                }
            }
        }
        for (int top : tops) {
            tile.put((byte) top).put((byte) (top >> 8));
        }
        tile.flip();
    }
}
