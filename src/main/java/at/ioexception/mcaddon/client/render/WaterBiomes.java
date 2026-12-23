package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.bedrock.water.WaterSettings;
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
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which biome every cell around the camera lies in, and the water each of those biomes holds, so a
 * pixel showing water takes the water of its own place (`water_biomes.glsl`). This is Bedrock's
 * design: its water shaders read a biome index per cell out of a map and the water of each biome out
 * of a buffer.
 *
 * Both are images the Bedbug Vibrant pack reads. {@link #MAP} is Bedrock's map, read from the Bedrock
 * client 1.26.65.1 (FINDINGS-RE sections 55.7 and 71.6): {@link #CELLS} cells a side of
 * {@link WaterOptics#CELL} blocks, centred on the corner of the lattice nearest the camera
 * ({@link #origin()}), so the cell `(i, j)` is the chunk `i - 16, j - 16` chunks from that corner. A
 * place past the map takes its edge cell. Its red is the index of the cell's biome, 0 for a cell that
 * is not loaded. Decided here, since how Bedrock fills a cell is not read: the biome is the one at the
 * top of the cell's lowest corner column, where its water is whole in the blend, the highest block
 * there that blocks motion or holds a fluid, since Bedrock's water takes no biome blending up or down.
 * {@link #TABLE} has a row per index of {@link #FLOATS} floats, each as its four bytes: 1 where the
 * biome holds water, its extinction, its dyed albedo and its volume's extinction
 * (`WaterMedia.optics`), then its waves' numbers in the order of {@link WaterSettings.Waves} less
 * `enabled`. Index 0 holds none. A level's first 255 biomes take an index; one past those holds no
 * water here.
 */
public final class WaterBiomes {
    public static final Identifier MAP = McAddon.id("dynamic/water_biomes");
    public static final Identifier TABLE = McAddon.id("dynamic/water_table");
    public static final int CELLS = 32;
    static final int FLOATS = 17;
    private static final int ROWS = 256;
    private static final LongSet CHANGED = new LongOpenHashSet();
    private static final Map<Holder<Biome>, Integer> INDICES = new IdentityHashMap<>();
    private static final List<Holder<Biome>> BIOMES = new ArrayList<>();

    private static ClientLevel level;
    private static NativeImage map;
    private static int originX;
    private static int originZ;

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

    /** The corner of the lattice the map is centred on, in chunks. */
    public static int[] origin() {
        return new int[] {originX, originZ};
    }

    /**
     * Centres the map on the corner of the lattice nearest `x`, `z`, brings its cells up to date and
     * writes the table again, since a pushed fog may change any biome's water.
     */
    public static void around(ClientLevel current, double x, double z) {
        int centreX = (int) Math.round(x / WaterOptics.CELL);
        int centreZ = (int) Math.round(z / WaterOptics.CELL);
        boolean whole = map == null || current != level || centreX != originX || centreZ != originZ;
        if (map == null) {
            map = new NativeImage(NativeImage.Format.RGBA, CELLS, CELLS, true);
            MadeImages.register(MAP, map);
        }
        if (current != level) {
            INDICES.clear();
            BIOMES.clear();
        }
        level = current;
        originX = centreX;
        originZ = centreZ;

        boolean moved = whole || !CHANGED.isEmpty();
        for (int cellX = 0; cellX < CELLS; cellX++) {
            for (int cellZ = 0; cellZ < CELLS; cellZ++) {
                int chunkX = centreX - CELLS / 2 + cellX;
                int chunkZ = centreZ - CELLS / 2 + cellZ;
                if (whole || CHANGED.contains(ChunkPos.pack(chunkX, chunkZ))) {
                    map.setPixelABGR(cellX, cellZ, 0xFF000000 | indexAt(chunkX, chunkZ));
                }
            }
        }
        CHANGED.clear();
        if (moved) MadeImages.upload(MAP);
        writeTable();
    }

    private static int indexAt(int chunkX, int chunkZ) {
        LevelChunk chunk = level.getChunkSource().getChunk(chunkX, chunkZ, ChunkStatus.FULL, false);
        if (chunk == null) return 0;
        int height = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0) - 1;
        return indexOf(ColourGrading.biomeAt(level,
            new BlockPos(chunkX << 4, Math.max(height, level.getMinY()), chunkZ << 4)));
    }

    private static int indexOf(Holder<Biome> biome) {
        return INDICES.computeIfAbsent(biome, holder -> {
            if (BIOMES.size() >= ROWS - 1) return 0;
            BIOMES.add(holder);
            return BIOMES.size();
        });
    }

    private static void writeTable() {
        NativeImage table = MadeImages.pixels(TABLE);
        if (table == null) {
            table = new NativeImage(NativeImage.Format.RGBA, FLOATS, ROWS, true);
            MadeImages.register(TABLE, table);
        }
        for (int index = 1; index < ROWS; index++) {
            float[] row = index <= BIOMES.size() ? row(BIOMES.get(index - 1)) : new float[FLOATS];
            for (int column = 0; column < FLOATS; column++) {
                table.setPixelABGR(column, index, Float.floatToRawIntBits(row[column]));
            }
        }
        MadeImages.upload(TABLE);
    }

    private static float[] row(Holder<Biome> biome) {
        WaterOptics optics = WaterMedia.optics(biome);
        if (optics == null) return new float[FLOATS];
        WaterSettings own = VibrantSettings.active().water().of(biome);
        WaterSettings.Waves waves = own == null ? WaterSettings.Waves.DEFAULT : own.waves();
        return new float[] {1, optics.extinction()[0], optics.extinction()[1], optics.extinction()[2],
            optics.albedo()[0], optics.albedo()[1], optics.albedo()[2], optics.volumeExtinction(),
            waves.depth(), waves.frequency(), waves.frequencyScaling(), waves.mix(), waves.octaves(), waves.pull(),
            waves.shape(), waves.speed(), waves.speedScaling()};
    }
}
