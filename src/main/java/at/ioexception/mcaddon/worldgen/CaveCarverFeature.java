package at.ioexception.mcaddon.worldgen;

import at.ioexception.mcaddon.bedrock.behaviour.Scatter;
import at.ioexception.mcaddon.bedrock.molang.MolangExpression;
import at.ioexception.mcaddon.bedrock.molang.MolangParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.material.Fluids;

import java.util.BitSet;
import java.util.Optional;

/**
 * Bedrock's three cave carver features: `minecraft:cave_carver_feature`,
 * `minecraft:underwater_cave_carver_feature` and `minecraft:nether_cave_carver_feature`.
 *
 * Each run carves the chunk holding the position it is given, with the tunnels and rooms started in
 * that chunk and in every chunk within eight of it. Each starting chunk draws from a random seeded by
 * the world seed, the feature's `salt` and the chunk's position, so two neighbouring chunks carve the
 * same tunnel where it crosses between them. A chunk starts caves at a chance of one in
 * `skip_carve_chance`.
 *
 * A carved block becomes `fill`. Air the tunnel passes through becomes `replace_air`, where one is
 * given. Only the blocks the kind strips are carved, and an overworld cave leaves out any piece of a
 * tunnel that would open into water.
 */
//? if >=26.3 {
/*public record CaveCarverFeature(Kind kind, BlockState fill, Optional<BlockState> replaceAir, String width,
    int skipChance, Optional<Integer> heightLimit, Optional<Range> roomScale, Optional<Range> horizontalScale,
    Optional<Range> verticalScale, Optional<Range> floorLevel, long salt)
    implements net.minecraft.world.level.levelgen.feature.Feature {
*///?} else {
public record CaveCarverFeature(Kind kind, BlockState fill, Optional<BlockState> replaceAir, String width,
    int skipChance, Optional<Integer> heightLimit, Optional<Range> roomScale, Optional<Range> horizontalScale,
    Optional<Range> verticalScale, Optional<Range> floorLevel, long salt)
    implements BedrockFeatures.Config {
//?}
    /** Mojang's own example of a cave carved as usual states fifteen, and no default is published. */
    public static final int DEFAULT_SKIP_CHANCE = 15;

    public static final MapCodec<CaveCarverFeature> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Kind.CODEC.fieldOf("kind").forGetter(CaveCarverFeature::kind),
            BlockState.CODEC.fieldOf("fill").forGetter(CaveCarverFeature::fill),
            BlockState.CODEC.optionalFieldOf("replace_air").forGetter(CaveCarverFeature::replaceAir),
            Codec.STRING.optionalFieldOf("width", "0").forGetter(CaveCarverFeature::width),
            Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("skip_carve_chance", DEFAULT_SKIP_CHANCE)
                .forGetter(CaveCarverFeature::skipChance),
            Codec.INT.optionalFieldOf("height_limit").forGetter(CaveCarverFeature::heightLimit),
            Range.CODEC.optionalFieldOf("y_scale").forGetter(CaveCarverFeature::roomScale),
            Range.CODEC.optionalFieldOf("horizontal_radius_multiplier").forGetter(CaveCarverFeature::horizontalScale),
            Range.CODEC.optionalFieldOf("vertical_radius_multiplier").forGetter(CaveCarverFeature::verticalScale),
            Range.CODEC.optionalFieldOf("floor_level").forGetter(CaveCarverFeature::floorLevel),
            Codec.LONG.optionalFieldOf("salt", 0L).forGetter(CaveCarverFeature::salt))
        .apply(instance, CaveCarverFeature::new));

    /** How many chunks either way a tunnel may start from and still reach the chunk being carved. */
    private static final int REACH = 8;

    /** Bedrock's overworld sea level, which an underwater cave never carves at or above. */
    private static final int SEA_LEVEL = 63;

    /** The blocks under the top of the world that are never carved. */
    private static final int PROTECTED_TOP = 7;

    private static final int TUNNEL_LENGTH = 112;

    public MapCodec<CaveCarverFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        Carving carving = new Carving(level, origin.getX() >> 4, origin.getZ() >> 4);
        WorldgenRandom source = new WorldgenRandom(new LegacyRandomSource(0L));
        for (int x = carving.chunkX - REACH; x <= carving.chunkX + REACH; x++) {
            for (int z = carving.chunkZ - REACH; z <= carving.chunkZ + REACH; z++) {
                source.setLargeFeatureSeed(level.getSeed() + salt, x, z);
                if (source.nextInt(skipChance) == 0) carving.from(source, x, z);
            }
        }
        return carving.carved;
    }

    /**
     * What differs between the three carvers: the blocks each strips, how many caves a chunk starts,
     * how thick a tunnel is and how tall it is against its width, and the shape it takes where the
     * pack states none.
     */
    public enum Kind {
        CAVE(15, 1, false, new Range(0.1f, 0.9f), new Range(0.7f, 1.4f), new Range(0.8f, 1.3f),
            new Range(-1f, -0.4f)),
        UNDERWATER(15, 1, false, new Range(0.1f, 0.9f), new Range(0.7f, 1.4f), new Range(0.8f, 1.3f),
            new Range(-1f, -0.4f)),
        NETHER(10, 5, true, new Range(0.5f, 0.5f), new Range(1f, 1f), new Range(1f, 1f), new Range(-0.7f, -0.7f));

        static final Codec<Kind> CODEC = Codec.STRING.xmap(name -> valueOf(name.toUpperCase(java.util.Locale.ROOT)),
            kind -> kind.name().toLowerCase(java.util.Locale.ROOT));

        private final int caveBound;
        private final double tunnelScale;
        private final boolean thick;
        private final Range roomScale;
        private final Range horizontalScale;
        private final Range verticalScale;
        private final Range floorLevel;

        Kind(int caveBound, double tunnelScale, boolean thick, Range roomScale, Range horizontalScale,
            Range verticalScale, Range floorLevel) {
            this.caveBound = caveBound;
            this.tunnelScale = tunnelScale;
            this.thick = thick;
            this.roomScale = roomScale;
            this.horizontalScale = horizontalScale;
            this.verticalScale = verticalScale;
            this.floorLevel = floorLevel;
        }

        /**
         * Whether this carver strips the block. An overworld cave strips stone, dirt, sand and
         * sandstone, an underwater cave water as well, and a nether cave all of those but the sand
         * and the sandstone, with the nether's own stone and water.
         */
        boolean strips(BlockState state) {
            boolean ground = state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.DIRT)
                || state.is(Blocks.GRAVEL);
            boolean sand = state.is(BlockTags.SAND) || state.is(Blocks.SANDSTONE) || state.is(Blocks.RED_SANDSTONE);
            //? if >=26.4 {
            /*boolean water = state.getFluidState().is(Fluids.WATER);
            *///?} else {
            boolean water = state.getFluidState().is(Fluids.WATER) || state.getFluidState().is(Fluids.FLOWING_WATER);
            //?}
            return switch (this) {
                case CAVE -> ground || sand;
                case UNDERWATER -> ground || sand || water;
                case NETHER -> ground || water || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.NYLIUM)
                    || state.is(BlockTags.WART_BLOCKS) || state.is(Blocks.SOUL_SAND) || state.is(Blocks.SOUL_SOIL);
            };
        }

        float thickness(RandomSource random) {
            float thickness = random.nextFloat() * 2f + random.nextFloat();
            if (thick) return thickness * 2f;
            if (random.nextInt(10) == 0) thickness *= random.nextFloat() * random.nextFloat() * 3f + 1f;
            return thickness;
        }
    }

    /** A Bedrock `float_range`, drawn evenly between its two ends. */
    public record Range(float min, float max) {
        static final Codec<Range> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.FLOAT.fieldOf("min").forGetter(Range::min),
                Codec.FLOAT.fieldOf("max").forGetter(Range::max))
            .apply(instance, Range::new));

        float sample(RandomSource random) {
            return max <= min ? min : Mth.randomBetween(random, min, max);
        }
    }

    /** One run over one chunk, carving each block of it at most once. */
    private final class Carving {
        private final WorldGenLevel level;
        private final int chunkX;
        private final int chunkZ;
        private final int bottom;
        private final int top;
        private final BitSet visited = new BitSet();
        private final MolangExpression widening = MolangParser.parse(width);
        private boolean carved;

        Carving(WorldGenLevel level, int chunkX, int chunkZ) {
            this.level = level;
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.bottom = level.getMinY() + 1;
            int ceiling = level.getMaxY() - PROTECTED_TOP;
            if (heightLimit.isPresent()) ceiling = Math.min(ceiling, heightLimit.get());
            if (kind == Kind.UNDERWATER) ceiling = Math.min(ceiling, SEA_LEVEL - 1);
            this.top = ceiling;
        }

        /** The caves one chunk starts, each with a room at one in four and one to four tunnels. */
        void from(RandomSource random, int sourceX, int sourceZ) {
            int caves = random.nextInt(random.nextInt(random.nextInt(kind.caveBound) + 1) + 1);
            for (int cave = 0; cave < caves; cave++) {
                double x = (sourceX << 4) + random.nextInt(16);
                double y = top < bottom + 8 ? bottom : Mth.randomBetweenInclusive(random, bottom + 8, top);
                double z = (sourceZ << 4) + random.nextInt(16);
                double horizontal = horizontalScale.orElse(kind.horizontalScale).sample(random);
                double vertical = verticalScale.orElse(kind.verticalScale).sample(random);
                double floor = floorLevel.orElse(kind.floorLevel).sample(random);
                double widen = widening.evaluate(Scatter.environment(level, BlockPos.containing(x, y, z))).number();

                int tunnels = 1;
                if (random.nextInt(4) == 0) {
                    double radius = 2.5 + random.nextFloat() * 6f;
                    ellipsoid(x + 1, y, z, radius + widen, radius * roomScale.orElse(kind.roomScale).sample(random),
                        floor);
                    tunnels += random.nextInt(4);
                }
                for (int tunnel = 0; tunnel < tunnels; tunnel++) {
                    float yaw = random.nextFloat() * Mth.TWO_PI;
                    float pitch = (random.nextFloat() - 0.5f) / 4f;
                    float thickness = kind.thickness(random);
                    int length = TUNNEL_LENGTH - random.nextInt(TUNNEL_LENGTH / 4);
                    new Tunnel(random.nextLong(), horizontal, vertical, widen, floor)
                        .walk(x, y, z, thickness, yaw, pitch, 0, length, kind.tunnelScale);
                }
            }
        }

        /**
         * Carves the part of an ellipsoid inside the chunk, leaving out the slice under `floor` (as a
         * share of the vertical radius below the middle).
         */
        void ellipsoid(double x, double y, double z, double horizontal, double vertical, double floor) {
            if (horizontal <= 0 || vertical <= 0) return;
            int minX = chunkX << 4;
            int minZ = chunkZ << 4;
            if (Math.abs(x - minX - 8) > 16 + horizontal * 2 || Math.abs(z - minZ - 8) > 16 + horizontal * 2) return;

            int fromX = Math.max(Mth.floor(x - horizontal) - minX - 1, 0);
            int toX = Math.min(Mth.floor(x + horizontal) - minX, 15);
            int fromZ = Math.max(Mth.floor(z - horizontal) - minZ - 1, 0);
            int toZ = Math.min(Mth.floor(z + horizontal) - minZ, 15);
            int fromY = Math.max(Mth.floor(y - vertical) - 1, bottom - 1);
            int toY = Math.min(Mth.floor(y + vertical) + 1, top);
            if (fromX > toX || fromZ > toZ || fromY >= toY) return;
            if (kind == Kind.CAVE && opensIntoWater(minX, minZ, fromX, toX, fromY, toY, fromZ, toZ)) return;

            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int dx = fromX; dx <= toX; dx++) {
                double xd = (minX + dx + 0.5 - x) / horizontal;
                for (int dz = fromZ; dz <= toZ; dz++) {
                    double zd = (minZ + dz + 0.5 - z) / horizontal;
                    if (xd * xd + zd * zd >= 1) continue;
                    for (int worldY = toY; worldY > fromY; worldY--) {
                        double yd = (worldY - 0.5 - y) / vertical;
                        if (yd <= floor || xd * xd + yd * yd + zd * zd >= 1) continue;
                        int index = ((worldY - bottom) << 8) | (dz << 4) | dx;
                        if (visited.get(index)) continue;
                        visited.set(index);
                        carve(at.set(minX + dx, worldY, minZ + dz));
                    }
                }
            }
        }

        private boolean opensIntoWater(int minX, int minZ, int fromX, int toX, int fromY, int toY, int fromZ, int toZ) {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int dx = fromX; dx <= toX; dx++) {
                for (int dz = fromZ; dz <= toZ; dz++) {
                    for (int worldY = Math.max(fromY, bottom); worldY <= toY + 1; worldY++) {
                        if (visited.get(((worldY - bottom) << 8) | (dz << 4) | dx)) continue;
                        if (level.getFluidState(at.set(minX + dx, worldY, minZ + dz)).is(Fluids.WATER)) return true;
                    }
                }
            }
            return false;
        }

        /**
         * Carves one block. Grass or mycelium carved away from over dirt moves down onto the dirt, so a
         * cave opening at the surface keeps its rim green.
         */
        private void carve(BlockPos.MutableBlockPos at) {
            BlockState state = level.getBlockState(at);
            if (state.isAir()) {
                replaceAir.ifPresent(replacement -> set(at, replacement));
                return;
            }
            if (!kind.strips(state)) return;

            set(at, fill);
            BlockPos below = at.below();
            boolean green = state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.MYCELIUM);
            if (green && level.getBlockState(below).is(Blocks.DIRT)) {
                level.setBlock(below, state, Block.UPDATE_CLIENTS);
            }
        }

        private void set(BlockPos at, BlockState state) {
            level.setBlock(at, state, Block.UPDATE_CLIENTS);
            carved = true;
        }

        /** One tunnel, which turns as it goes and may split into two halfway along. */
        private final class Tunnel {
            private final RandomSource random;
            private final double horizontal;
            private final double vertical;
            private final double widen;
            private final double floor;

            Tunnel(long seed, double horizontal, double vertical, double widen, double floor) {
                this.random = RandomSource.create(seed);
                this.horizontal = horizontal;
                this.vertical = vertical;
                this.widen = widen;
                this.floor = floor;
            }

            void walk(double x, double y, double z, float thickness, float yaw, float pitch, int step, int length,
                double scale) {
                int split = random.nextInt(length / 2) + length / 4;
                boolean steep = random.nextInt(6) == 0;
                float yawTurn = 0;
                float pitchTurn = 0;
                for (int at = step; at < length; at++) {
                    double radius = 1.5 + Mth.sin(Mth.PI * at / length) * thickness;
                    float flat = Mth.cos(pitch);
                    x += Mth.cos(yaw) * flat;
                    y += Mth.sin(pitch);
                    z += Mth.sin(yaw) * flat;
                    pitch = pitch * (steep ? 0.92f : 0.7f) + pitchTurn * 0.1f;
                    yaw += yawTurn * 0.1f;
                    pitchTurn = pitchTurn * 0.9f + (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 2f;
                    yawTurn = yawTurn * 0.75f + (random.nextFloat() - random.nextFloat()) * random.nextFloat() * 4f;

                    if (at == split && thickness > 1) {
                        new Tunnel(random.nextLong(), horizontal, vertical, widen, floor).walk(x, y, z,
                            random.nextFloat() * 0.5f + 0.5f, yaw - Mth.HALF_PI, pitch / 3, at, length, 1);
                        new Tunnel(random.nextLong(), horizontal, vertical, widen, floor).walk(x, y, z,
                            random.nextFloat() * 0.5f + 0.5f, yaw + Mth.HALF_PI, pitch / 3, at, length, 1);
                        return;
                    }
                    if (random.nextInt(4) == 0) continue;
                    if (!reaches(x, z, length - at, thickness)) return;
                    ellipsoid(x, y, z, radius * horizontal + widen, radius * scale * vertical, floor);
                }
            }

            /** Whether what is left of the tunnel can still come within reach of the chunk. */
            private boolean reaches(double x, double z, int left, float thickness) {
                double dx = x - (chunkX << 4) - 8;
                double dz = z - (chunkZ << 4) - 8;
                double reach = thickness + 2 + 16;
                return dx * dx + dz * dz - (double) left * left <= reach * reach;
            }
        }
    }
}
