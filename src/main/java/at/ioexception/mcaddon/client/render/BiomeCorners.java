package at.ioexception.mcaddon.client.render;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.function.Function;
import java.util.stream.IntStream;

/**
 * The eight corners of the world-aligned cell of {@link #SIZE} blocks a side that holds a point, each
 * with the biome stored at its block and its trilinear weight. Bedrock blends the lighting,
 * atmospherics and colour grading collections of the biomes around the camera this way, every field
 * the weighted sum over the corners as stored, with no easing in time (read from the Bedrock client
 * 1.26.65.1). The lattice does not move with the camera, so a blend reaches at most one cell into the
 * next biome.
 */
public record BiomeCorners(List<Corner> corners) {
    public static final int SIZE = 16;

    public record Corner(BlockPos block, Holder<Biome> biome, float weight) {
    }

    /** The corners of the cell holding a point of a level. */
    public static BiomeCorners around(ClientLevel level, Vec3 point) {
        return of(point, block -> ColourGrading.biomeAt(level, block));
    }

    /** The corners of the cell holding a point, each corner's biome as `biomeAt` answers for its block. */
    static BiomeCorners of(Vec3 point, Function<BlockPos, Holder<Biome>> biomeAt) {
        int lowX = Math.floorDiv((int) Math.floor(point.x), SIZE) * SIZE;
        int lowY = Math.floorDiv((int) Math.floor(point.y), SIZE) * SIZE;
        int lowZ = Math.floorDiv((int) Math.floor(point.z), SIZE) * SIZE;
        double pastX = (point.x - lowX) / SIZE;
        double pastY = (point.y - lowY) / SIZE;
        double pastZ = (point.z - lowZ) / SIZE;
        return new BiomeCorners(IntStream.range(0, 8)
            .mapToObj(corner -> {
                boolean highX = (corner & 1) != 0;
                boolean highY = (corner & 2) != 0;
                boolean highZ = (corner & 4) != 0;
                BlockPos block = new BlockPos(lowX + (highX ? SIZE : 0), lowY + (highY ? SIZE : 0),
                    lowZ + (highZ ? SIZE : 0));
                double weight = (highX ? pastX : 1 - pastX) * (highY ? pastY : 1 - pastY)
                    * (highZ ? pastZ : 1 - pastZ);
                return new Corner(block, biomeAt.apply(block), (float) weight);
            })
            .toList());
    }
}
