package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import com.mojang.blaze3d.platform.NativeImage;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
//? if >=26.3 {
/*import com.mojang.renderpearl.api.textures.GpuTextureView;
*///?} else {
import com.mojang.blaze3d.textures.GpuTextureView;
//?}
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.Arrays;

/**
 * Java's light in every block around the camera, which says where the sun reaches the water's volume
 * (`water_light.glsl`): nowhere a block of no sky light, as Bedrock's `PopulateVolume` keeps the sun
 * out of a cell of none, and where the walk toward the sun meets no block that stops its light.
 *
 * {@link #IMAGE} holds {@link #SIDE} blocks a side in all three axes, five sections, at each block's
 * world position modulo that side, so the image never moves with the camera; {@link #corner} is the
 * lowest block it holds now, so a place outside the five sections reads as not known. Each layer of one
 * height is a tile of the image, {@link #TILES} tiles across. A texel's red is the sky light of the
 * block (in water the level `UnderwaterLight.spread` gives) and its green the block
 * light, each times 17; its blue is 255 where the block stops the sun's light, and its alpha 255 where
 * the block is known. A section is read again when it comes into reach and when a block or the light
 * in it or in a section beside it changes.
 */
public final class WaterLight {
    public static final Identifier IMAGE = McAddon.id("dynamic/water_light");
    static final int SIDE = 80;
    static final int TILES = 9;
    private static final int SECTIONS = SIDE / 16;
    private static final long NONE = Long.MAX_VALUE;
    private static final LongSet CHANGED = new LongOpenHashSet();
    /** The section each place of the image holds, by its packed position. */
    private static final long[] HELD = new long[SECTIONS * SECTIONS * SECTIONS];

    private static ClientLevel level;
    private static NativeImage image;
    private static BlockPos corner = BlockPos.ZERO;

    private WaterLight() {
    }

    /** Marks a section to be read again, where the image holds it. */
    public static void changed(int sectionX, int sectionY, int sectionZ) {
        long pos = SectionPos.asLong(sectionX, sectionY, sectionZ);
        if (HELD[place(sectionX, sectionY, sectionZ)] == pos) CHANGED.add(pos);
    }

    /**
     * {@link #changed} for a section and the sections around it, whose levels in water come from paths
     * into it (`UnderwaterLight`).
     */
    public static void changedAround(int sectionX, int sectionY, int sectionZ) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) changed(sectionX + dx, sectionY + dy, sectionZ + dz);
            }
        }
    }

    public static void loaded(LevelChunk chunk) {
        for (int y = chunk.getMinSectionY(); y <= chunk.getMaxSectionY(); y++) {
            changed(chunk.getPos().x(), y, chunk.getPos().z());
        }
    }

    /** Brings every section within two of the camera's section up to date in the image. */
    public static void around(ClientLevel current, BlockPos camera) {
        if (image == null) {
            image = new NativeImage(NativeImage.Format.RGBA, SIDE * TILES, SIDE * TILES, true);
            MadeImages.register(IMAGE, image);
        }
        if (current != level) {
            Arrays.fill(HELD, NONE);
            level = current;
        }
        int centreX = SectionPos.blockToSectionCoord(camera.getX());
        int centreY = SectionPos.blockToSectionCoord(camera.getY());
        int centreZ = SectionPos.blockToSectionCoord(camera.getZ());
        corner = SectionPos.of(centreX - 2, centreY - 2, centreZ - 2).origin();
        boolean moved = false;
        for (int x = centreX - 2; x <= centreX + 2; x++) {
            for (int y = centreY - 2; y <= centreY + 2; y++) {
                for (int z = centreZ - 2; z <= centreZ + 2; z++) {
                    long pos = SectionPos.asLong(x, y, z);
                    int place = place(x, y, z);
                    if (HELD[place] == pos && !CHANGED.contains(pos)) continue;
                    HELD[place] = pos;
                    write(x, y, z);
                    moved = true;
                }
            }
        }
        CHANGED.clear();
        if (moved) MadeImages.upload(IMAGE);
    }

    public static BlockPos corner() {
        return corner;
    }

    /** The sky light the image holds for a block it holds. */
    public static int skyLight(BlockPos block) {
        int layer = Math.floorMod(block.getY(), SIDE);
        return (image.getPixel(layer % TILES * SIDE + Math.floorMod(block.getX(), SIDE),
            layer / TILES * SIDE + Math.floorMod(block.getZ(), SIDE)) >> 16 & 0xFF) / 17;
    }

    /** A world coordinate modulo the side, where the image holds that block. */
    public static float place(double coordinate) {
        return (float) (coordinate - SIDE * Math.floor(coordinate / SIDE));
    }

    /** The image, for a pass to sample. */
    public static GpuTextureView view() {
        //? if >=26.4 {
        /*return Minecraft.getInstance().getTextureManager().getTexture(IMAGE).textureView();
        *///?} else {
        return Minecraft.getInstance().getTextureManager().getTexture(IMAGE).getTextureView();
        //?}
    }

    private static int place(int sectionX, int sectionY, int sectionZ) {
        return Math.floorMod(sectionX, SECTIONS) + SECTIONS * (Math.floorMod(sectionY, SECTIONS)
            + SECTIONS * Math.floorMod(sectionZ, SECTIONS));
    }

    private static void write(int sectionX, int sectionY, int sectionZ) {
        LevelChunk chunk = level.getChunkSource().getChunk(sectionX, sectionZ, ChunkStatus.FULL, false);
        int index = sectionY - level.getMinSectionY();
        LevelChunkSection section = chunk == null || index < 0 || index >= chunk.getSections().length ? null
            : chunk.getSections()[index];
        SectionPos at = SectionPos.of(sectionX, sectionY, sectionZ);
        DataLayer skyLayer = level.getLightEngine().getLayerListener(LightLayer.SKY).getDataLayerData(at);
        DataLayer blockLayer = level.getLightEngine().getLayerListener(LightLayer.BLOCK).getDataLayerData(at);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int worldX = sectionX * 16 + x;
                int worldZ = sectionZ * 16 + z;
                for (int y = 15; y >= 0; y--) {
                    int worldY = sectionY * 16 + y;
                    int texel = 0;
                    if (section != null) {
                        BlockState state = section.getBlockState(x, y, z);
                        pos.set(worldX, worldY, worldZ);
                        // A section the light engine holds no data for is answered from the sections around it.
                        int sky = skyLayer == null ? level.getBrightness(LightLayer.SKY, pos) : skyLayer.get(x, y, z);
                        int block = blockLayer == null ? level.getBrightness(LightLayer.BLOCK, pos)
                            : blockLayer.get(x, y, z);
                        int lifted = state.getFluidState().is(FluidTags.WATER) ? UnderwaterLight.spread(level, pos)
                            : sky;
                        boolean blocks = state.getLightDampening() >= 15;
                        texel = 0xFF000000 | (blocks ? 0xFF0000 : 0)
                            | block * 17 << 8 | lifted * 17;
                    }
                    int layer = Math.floorMod(worldY, SIDE);
                    image.setPixelABGR(layer % TILES * SIDE + Math.floorMod(worldX, SIDE),
                        layer / TILES * SIDE + Math.floorMod(worldZ, SIDE), texel);
                }
            }
        }
    }
}
