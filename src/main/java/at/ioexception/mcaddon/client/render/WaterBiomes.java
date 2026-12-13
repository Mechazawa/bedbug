package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import com.mojang.blaze3d.platform.NativeImage;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which biome every cell within the render distance lies in, and the water each of those biomes
 * holds, so a pixel showing water takes the water of its own place (`water_biomes.glsl`). This is
 * Bedrock's design: its water shaders read a biome index per cell out of a map and the water of
 * each biome out of a buffer.
 *
 * Both are images the Bedbug Vibrant pack reads. {@link #MAP} has a texel per cell four
 * blocks a side, as many cells across as the render distance spans, at the cell's world position
 * modulo that width. Its red is the index of the cell's biome, 0 for a
 * cell that is not loaded. The biome is the one at the top of the cell's middle column, the highest
 * block there that blocks motion or holds a fluid, since Bedrock's water takes no biome blending
 * up or down. {@link #TABLE} has a row per index of {@link #FLOATS} floats, each as its four bytes:
 * 1 where the biome holds water, its extinction, its dyed albedo and its volume's extinction
 * (`WaterMedia.optics`). Index 0 holds none. A level's first 255 biomes take an index; one past
 * those holds no water here.
 */
public final class WaterBiomes {
    public static final Identifier MAP = McAddon.id("dynamic/water_biomes");
    public static final Identifier TABLE = McAddon.id("dynamic/water_table");
    static final int FLOATS = 8;
    private static final int ROWS = 256;
    private static final int CELLS_PER_CHUNK = 4;
    private static final long NONE = Long.MIN_VALUE;
    private static final LongSet CHANGED = new LongOpenHashSet();
    private static final Map<Holder<Biome>, Integer> INDICES = new IdentityHashMap<>();
    private static final List<Holder<Biome>> BIOMES = new ArrayList<>();
    private static final WaterOptics[] OPTICS = new WaterOptics[ROWS];

    private static ClientLevel level;
    private static int chunksAcross;
    /** The chunk each place of the map holds, by its packed position. */
    private static long[] held;
    private static NativeImage map;

    private WaterBiomes() {
    }

    public static void changed(long chunk) {
        if (map != null) CHANGED.add(chunk);
    }

    public static void changed(BlockPos pos) {
        changed(ChunkPos.pack(pos));
    }

    public static void loaded(LevelChunk chunk) {
        changed(chunk.getPos().pack());
    }

    /** How many cells the map is across. */
    public static int cellsAcross() {
        return chunksAcross * CELLS_PER_CHUNK;
    }

    /**
     * Brings every chunk within `radius` chunks of the camera's chunk up to date in the map, which is
     * `2 * radius + 1` chunks across, and writes the table again, since a pushed fog may change any
     * biome's water. Answers whether any biome in the table holds water.
     */
    public static boolean around(ClientLevel current, int centreX, int centreZ, int radius) {
        int across = 2 * radius + 1;
        if (current != level || across != chunksAcross) {
            if (map == null || across != chunksAcross) {
                map = new NativeImage(NativeImage.Format.RGBA, across * CELLS_PER_CHUNK, across * CELLS_PER_CHUNK,
                    true);
                MadeImages.register(MAP, map);
            }
            if (current != level) {
                INDICES.clear();
                BIOMES.clear();
            }
            held = new long[across * across];
            Arrays.fill(held, NONE);
            level = current;
            chunksAcross = across;
        }

        boolean moved = false;
        for (int x = centreX - radius; x <= centreX + radius; x++) {
            for (int z = centreZ - radius; z <= centreZ + radius; z++) {
                long pos = ChunkPos.pack(x, z);
                int place = Math.floorMod(x, across) + Math.floorMod(z, across) * across;
                if (held[place] == pos && !CHANGED.contains(pos)) continue;
                held[place] = pos;
                write(current.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false), x, z, across);
                moved = true;
            }
        }
        CHANGED.clear();
        if (moved) MadeImages.upload(MAP);
        return writeTable();
    }

    private static void write(LevelChunk chunk, int chunkX, int chunkZ, int across) {
        int left = Math.floorMod(chunkX, across) * CELLS_PER_CHUNK;
        int top = Math.floorMod(chunkZ, across) * CELLS_PER_CHUNK;
        for (int cellX = 0; cellX < CELLS_PER_CHUNK; cellX++) {
            for (int cellZ = 0; cellZ < CELLS_PER_CHUNK; cellZ++) {
                int index = 0;
                if (chunk != null) {
                    int height = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, cellX * 4 + 2, cellZ * 4 + 2) - 1;
                    index = indexOf(ColourGrading.biomeOf(level, chunkX * CELLS_PER_CHUNK + cellX,
                        Math.max(height, level.getMinY()) >> 2, chunkZ * CELLS_PER_CHUNK + cellZ));
                }
                map.setPixelABGR(left + cellX, top + cellZ, 0xFF000000 | index);
            }
        }
    }

    public static String debugAt(int blockX, int blockZ) {
        if (map == null) return "nomap";
        int across = chunksAcross * CELLS_PER_CHUNK;
        StringBuilder out = new StringBuilder("across=" + across + " biomes=" + BIOMES.size());
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int cx = (blockX >> 2) + dx;
                int cz = (blockZ >> 2) + dz;
                int raw = map.getPixel(Math.floorMod(cx, across), Math.floorMod(cz, across));
                int index = (raw & 0xFF) != 0 ? raw & 0xFF : raw >> 16 & 0xFF;
                out.append(" raw=").append(Integer.toHexString(raw));
                WaterOptics optics = OPTICS[index];
                out.append(" [").append(cx).append(',').append(cz).append('=').append(index).append(':')
                    .append(index == 0 || index > BIOMES.size() ? "-" : BIOMES.get(index - 1).getRegisteredName())
                    .append(optics == null ? " noWater" : " ext=" + Arrays.toString(optics.extinction()) + " alb="
                        + Arrays.toString(optics.albedo()) + " vol=" + optics.volumeExtinction()).append(']');
            }
        }
        return out.toString();
    }

    private static int indexOf(Holder<Biome> biome) {
        return INDICES.computeIfAbsent(biome, holder -> {
            if (BIOMES.size() >= ROWS - 1) return 0;
            BIOMES.add(holder);
            return BIOMES.size();
        });
    }

    private static boolean writeTable() {
        NativeImage table = MadeImages.pixels(TABLE);
        if (table == null) {
            table = new NativeImage(NativeImage.Format.RGBA, FLOATS, ROWS, true);
            MadeImages.register(TABLE, table);
        }
        boolean any = false;
        for (int index = 1; index < ROWS; index++) {
            WaterOptics optics = index <= BIOMES.size() ? WaterMedia.optics(BIOMES.get(index - 1)) : null;
            OPTICS[index] = optics;
            any |= optics != null;
            float[] row = optics == null ? new float[FLOATS] : new float[] {1, optics.extinction()[0],
                optics.extinction()[1], optics.extinction()[2], optics.albedo()[0], optics.albedo()[1],
                optics.albedo()[2], optics.volumeExtinction()};
            for (int column = 0; column < FLOATS; column++) {
                table.setPixelABGR(column, index, Float.floatToRawIntBits(row[column]));
            }
        }
        MadeImages.upload(TABLE);
        return any;
    }
}
