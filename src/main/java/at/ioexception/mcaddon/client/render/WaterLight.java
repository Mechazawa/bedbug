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
 * world position modulo that side, so the image never moves with the camera. Each layer of one
 * height is a tile of the image, {@link #TILES} tiles across. A texel's red is the sky light of the
 * block (`UnderwaterLight.sky`, raised to the light above its run of water) and its green the block
 * light, each times 17; its blue is 255 where the block stops the sun's light, and in a block of water
 * eight times the blocks of water from it up to the top of its run, at most 15; its alpha is 255 where
 * the block is known. A section is read again when it comes into reach and when the client marks it
 * for meshing again, which it does when a block or the light in it changes.
 */
public final class WaterLight {
    public static final Identifier IMAGE = McAddon.id("dynamic/water_light");
    static final int SIDE = 80;
    static final int TILES = 9;
    private static final int SECTIONS = SIDE / 16;
    private static final long NONE = Long.MAX_VALUE;
    private static final int MOST_WATER_ABOVE = 15;
    private static final LongSet CHANGED = new LongOpenHashSet();
    /** The section each place of the image holds, by its packed position. */
    private static final long[] HELD = new long[SECTIONS * SECTIONS * SECTIONS];

    private static ClientLevel level;
    private static NativeImage image;

    private WaterLight() {
    }

    /** Marks a section to be read again, where the image holds it. */
    public static void changed(int sectionX, int sectionY, int sectionZ) {
        long pos = SectionPos.asLong(sectionX, sectionY, sectionZ);
        if (HELD[place(sectionX, sectionY, sectionZ)] == pos) CHANGED.add(pos);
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

    /** The blocks of water from `pos` up, at most {@link #MOST_WATER_ABOVE}. */
    private static int waterAbove(BlockPos.MutableBlockPos pos) {
        int run = 0;
        while (run < MOST_WATER_ABOVE && level.getFluidState(pos).is(FluidTags.WATER)) {
            run++;
            pos.move(0, 1, 0);
        }
        return run;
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
                int top = sectionY * 16 + 15;
                int above = section == null ? 0 : UnderwaterLight.sky(level, pos.set(worldX, top + 1, worldZ));
                int run = section == null ? 0 : waterAbove(pos.set(worldX, top + 1, worldZ));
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
                        boolean water = state.getFluidState().is(FluidTags.WATER);
                        int lifted = water ? Math.max(sky, above) : sky;
                        if (!water) above = sky;
                        run = water ? Math.min(run + 1, MOST_WATER_ABOVE) : 0;
                        boolean blocks = state.getLightDampening() >= 15;
                        texel = 0xFF000000 | (blocks ? 0xFF : run * 8) << 16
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
