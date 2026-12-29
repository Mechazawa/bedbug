package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.platform.PlatformRender;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The sky light of what lies under water while the Water option is on.
 *
 * Java takes a level of sky light off for every block of water the light passes down through, so a
 * floor fifteen blocks down is unlit before the water dims it by its own extinction. Bedrock lowers no
 * sky light in water (a floor under six blocks of water keeps full sky light, and the floor and walls of
 * a flooded room beside an open shaft take the shaft's 15 less their distance from it, FINDINGS-RE
 * sections 21.8 and 52.4). So a block of water takes the brightest of the sky light of the first block
 * above its run of water and, along any path through water, the sky light of a block that does not stop
 * light less a level for each block of the path, as sky light spreads through air. Block light stays as
 * Java spreads it.
 *
 * Meshing asks for the light of each face, so the levels are worked out a section at a time and kept
 * until a block or the light in that section or one beside it changes.
 */
public final class UnderwaterLight {
    /** The most blocks a level can travel through water and still beat a level of nothing. */
    private static final int REACH = 14;
    private static final Map<Long, Field> FIELDS = new ConcurrentHashMap<>();
    /** Counts every change, so a field worked out across one is not kept. */
    private static final AtomicLong CHANGES = new AtomicLong();
    private static final ThreadLocal<Field> LAST = new ThreadLocal<>();
    private static volatile Level fieldsOf;

    private UnderwaterLight() {
    }

    /** The packed light Java gave a position, with its sky raised when the position is in water. */
    public static int lift(int packed, BlockState state, BlockPos pos) {
        int sky = liftSky(LightCoordsUtil.sky(packed), state, pos);
        return sky == LightCoordsUtil.sky(packed) ? packed : LightCoordsUtil.pack(LightCoordsUtil.block(packed), sky);
    }

    /** The sky light Java gave a position, raised when the position is in water. */
    public static int liftSky(int sky, BlockState state, BlockPos pos) {
        if (!state.getFluidState().is(FluidTags.WATER) || !VibrantVisuals.WATER.on()) return sky;
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? sky : Math.max(sky, inWater(level, pos));
    }

    /** The sky light at a block as Bedrock leaves it: Java's out of water, the spread level in it. */
    public static int spread(Level level, BlockPos pos) {
        return level.getFluidState(pos).is(FluidTags.WATER) ? inWater(level, pos)
            : level.getBrightness(LightLayer.SKY, pos);
    }

    /** {@link #spread} of a block known to be water. */
    private static int inWater(Level level, BlockPos pos) {
        long section = SectionPos.asLong(pos);
        Field field = LAST.get();
        if (field == null || field.section != section || field.forgotten || fieldsOf != level) {
            field = field(level, section);
            LAST.set(field);
        }
        byte[] levels = field.levels;
        return levels.length == 0 ? aboveRun(level, pos)
            : levels[index(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, 16, 16)];
    }

    /**
     * Forgets the levels of a section and of the sections beside it, which a change in it can reach, and
     * meshes again each of those whose water took a level from outside its own columns.
     */
    public static void changed(int sectionX, int sectionY, int sectionZ) {
        Field tombstone = new Field(0, null, false, CHANGES.incrementAndGet());
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Field gone = FIELDS.put(SectionPos.asLong(sectionX + dx, sectionY + dy, sectionZ + dz), tombstone);
                    if (gone == null) continue;
                    gone.forgotten = true;
                    if (gone.spreads && (dx | dy | dz) != 0) {
                        PlatformRender.rebuildSection(Minecraft.getInstance(), sectionX + dx, sectionY + dy,
                            sectionZ + dz);
                    }
                }
            }
        }
    }

    public static void unloaded(LevelChunk chunk) {
        for (int y = chunk.getMinSectionY(); y <= chunk.getMaxSectionY(); y++) {
            Field gone = FIELDS.remove(SectionPos.asLong(chunk.getPos().x(), y, chunk.getPos().z()));
            if (gone != null) gone.forgotten = true;
        }
    }

    /** Meshes every section again, so the terrain takes the light the option asks for. */
    static void relight() {
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.level != null) PlatformRender.rebuildSections(client);
    }

    private static Field field(Level level, long section) {
        if (fieldsOf != level) {
            synchronized (FIELDS) {
                if (fieldsOf != level) {
                    FIELDS.values().forEach(gone -> gone.forgotten = true);
                    FIELDS.clear();
                    fieldsOf = level;
                }
            }
        }
        Field kept = FIELDS.get(section);
        if (kept != null && kept.levels != null) return kept;
        long start = CHANGES.get();
        Field made = make(level, SectionPos.x(section), SectionPos.y(section), SectionPos.z(section), start);
        Field held = FIELDS.compute(section, (key, now) ->
            now == null || now.levels == null && now.stamp <= start ? made : now);
        if (held.levels != null) return held;
        // The section changed while its levels were worked out, so they are used once and not kept.
        made.forgotten = true;
        return made;
    }

    private static Field make(Level level, int sectionX, int sectionY, int sectionZ, long stamp) {
        int minX = sectionX * 16;
        int minY = sectionY * 16;
        int minZ = sectionZ * 16;
        Box own = Box.read(level, minX, minY, minZ, 16, 16, 16);
        int least = 15;
        boolean wet = false;
        for (int i = 0; i < own.lifted.length; i++) {
            if (!own.water[i]) continue;
            wet = true;
            least = Math.min(least, own.lifted[i]);
        }
        if (!wet) return new Field(SectionPos.asLong(sectionX, sectionY, sectionZ), new byte[0], false, stamp);
        byte[] levels = new byte[16 * 16 * 16];
        for (int i = 0; i < levels.length; i++) levels[i] = (byte) own.lifted[i];
        int margin = REACH - least;
        if (margin <= 0) return new Field(SectionPos.asLong(sectionX, sectionY, sectionZ), levels, false, stamp);

        int side = 16 + 2 * margin;
        Box box = Box.read(level, minX - margin, minY - margin, minZ - margin, side, side, side);
        int[] reached = box.spread();
        boolean spreads = false;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int outer = reached[index(x + margin, y + margin, z + margin, side, side)];
                    int inner = index(x, y, z, 16, 16);
                    if (outer > levels[inner]) {
                        levels[inner] = (byte) outer;
                        spreads = true;
                    }
                }
            }
        }
        return new Field(SectionPos.asLong(sectionX, sectionY, sectionZ), levels, spreads, stamp);
    }

    /** The sky light at a position, or at the first block above its run of water where that is brighter. */
    private static int aboveRun(Level level, BlockPos pos) {
        BlockPos.MutableBlockPos above = pos.mutable();
        while (above.getY() < level.getMaxY() && level.getFluidState(above).is(FluidTags.WATER)) {
            above.move(Direction.UP);
        }
        return Math.max(level.getBrightness(LightLayer.SKY, pos), level.getBrightness(LightLayer.SKY, above));
    }

    private static int index(int x, int y, int z, int sizeX, int sizeZ) {
        return (y * sizeZ + z) * sizeX + x;
    }

    /**
     * The worked out levels of one section, empty where it holds no water, or null for a section that
     * changed at {@link #stamp} and has not been worked out since.
     */
    private static final class Field {
        final long section;
        final byte[] levels;
        /** Whether a block of its water took a level from a path through water. */
        final boolean spreads;
        /** The count of changes when it was worked out, or when it changed. */
        final long stamp;
        volatile boolean forgotten;

        Field(long section, byte[] levels, boolean spreads, long stamp) {
            this.section = section;
            this.levels = levels;
            this.spreads = spreads;
            this.stamp = stamp;
        }
    }

    /** A box of blocks read once: which are water, which stop light, and the sky light each is lit by. */
    private static final class Box {
        final int sizeX;
        final int sizeY;
        final int sizeZ;
        final boolean[] water;
        final boolean[] opaque;
        /** Java's sky light, raised in water to the light above its run of water. */
        final int[] lifted;

        private Box(int sizeX, int sizeY, int sizeZ) {
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            int cells = sizeX * sizeY * sizeZ;
            water = new boolean[cells];
            opaque = new boolean[cells];
            lifted = new int[cells];
        }

        static Box read(Level level, int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ) {
            Box box = new Box(sizeX, sizeY, sizeZ);
            for (int sectionX = minX >> 4; sectionX <= (minX + sizeX - 1) >> 4; sectionX++) {
                for (int sectionZ = minZ >> 4; sectionZ <= (minZ + sizeZ - 1) >> 4; sectionZ++) {
                    ChunkAccess chunk = level.getChunk(sectionX, sectionZ, ChunkStatus.FULL, false);
                    for (int sectionY = minY >> 4; sectionY <= (minY + sizeY - 1) >> 4; sectionY++) {
                        box.readSection(level, chunk, sectionX, sectionY, sectionZ, minX, minY, minZ);
                    }
                }
            }
            BlockPos.MutableBlockPos top = new BlockPos.MutableBlockPos();
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    int above = aboveRun(level, top.set(minX + x, minY + sizeY, minZ + z));
                    for (int y = sizeY - 1; y >= 0; y--) {
                        int cell = index(x, y, z, sizeX, sizeZ);
                        if (box.water[cell]) {
                            box.lifted[cell] = Math.max(box.lifted[cell], above);
                        } else {
                            above = box.lifted[cell];
                        }
                    }
                }
            }
            return box;
        }

        private void readSection(Level level, ChunkAccess chunk, int sectionX, int sectionY, int sectionZ,
            int minX, int minY, int minZ) {
            int index = sectionY - level.getMinSectionY();
            LevelChunkSection section = chunk == null || index < 0 || index >= chunk.getSections().length ? null
                : chunk.getSections()[index];
            SectionPos at = SectionPos.of(sectionX, sectionY, sectionZ);
            DataLayer skyLayer = level.getLightEngine().getLayerListener(LightLayer.SKY).getDataLayerData(at);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int fromX = Math.max(minX, sectionX * 16);
            int fromY = Math.max(minY, sectionY * 16);
            int fromZ = Math.max(minZ, sectionZ * 16);
            int toX = Math.min(minX + sizeX, sectionX * 16 + 16);
            int toY = Math.min(minY + sizeY, sectionY * 16 + 16);
            int toZ = Math.min(minZ + sizeZ, sectionZ * 16 + 16);
            for (int y = fromY; y < toY; y++) {
                for (int z = fromZ; z < toZ; z++) {
                    for (int x = fromX; x < toX; x++) {
                        int cell = index(x - minX, y - minY, z - minZ, sizeX, sizeZ);
                        if (chunk == null) {
                            opaque[cell] = true;
                            continue;
                        }
                        BlockState state = section == null ? Blocks.AIR.defaultBlockState()
                            : section.getBlockState(x & 15, y & 15, z & 15);
                        water[cell] = state.getFluidState().is(FluidTags.WATER);
                        opaque[cell] = state.getLightDampening() >= 15;
                        // A section the light engine holds no data for is answered from the sections around it.
                        lifted[cell] = skyLayer == null ? level.getBrightness(LightLayer.SKY, pos.set(x, y, z))
                            : skyLayer.get(x & 15, y & 15, z & 15);
                    }
                }
            }
        }

        /**
         * The level each block of water reaches along paths through water from every block that does not
         * stop light, a level lower a block, highest first as Java's light engine spreads light.
         */
        int[] spread() {
            int[] reached = new int[lifted.length];
            IntArrayList[] byLevel = new IntArrayList[16];
            for (int value = 0; value < 16; value++) byLevel[value] = new IntArrayList();
            for (int cell = 0; cell < lifted.length; cell++) {
                if (opaque[cell]) {
                    reached[cell] = -1;
                    continue;
                }
                reached[cell] = lifted[cell];
                if (lifted[cell] > 1) byLevel[lifted[cell]].add(cell);
            }
            int layer = sizeX * sizeZ;
            for (int value = 15; value > 1; value--) {
                IntArrayList cells = byLevel[value];
                for (int i = 0; i < cells.size(); i++) {
                    int cell = cells.getInt(i);
                    if (reached[cell] != value) continue;
                    int x = cell % sizeX;
                    int z = cell / sizeX % sizeZ;
                    int y = cell / layer;
                    if (x > 0) reach(reached, byLevel, cell - 1, value - 1);
                    if (x < sizeX - 1) reach(reached, byLevel, cell + 1, value - 1);
                    if (z > 0) reach(reached, byLevel, cell - sizeX, value - 1);
                    if (z < sizeZ - 1) reach(reached, byLevel, cell + sizeX, value - 1);
                    if (y > 0) reach(reached, byLevel, cell - layer, value - 1);
                    if (y < sizeY - 1) reach(reached, byLevel, cell + layer, value - 1);
                }
            }
            return reached;
        }

        private void reach(int[] reached, IntArrayList[] byLevel, int cell, int value) {
            if (!water[cell] || opaque[cell] || reached[cell] >= value) return;
            reached[cell] = value;
            byLevel[value].add(cell);
        }
    }
}
