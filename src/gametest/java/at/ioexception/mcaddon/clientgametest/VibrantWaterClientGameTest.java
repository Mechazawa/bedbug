package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.mixin.BiomeTemperatureAccessor;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.Arrays;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Bedbug Vibrant draws the test pack's water, `minecraft:default_water`, with its waves and caustics.
 *
 * The clock stands still. Seen at a low angle over a pool with a black floor, the surface is all
 * reflection and water, and its waves make it shimmer, where Bedbug Vibrant draws no texture of the
 * water. Seen from under the water of a pool with a white floor, with Sun Shadows on so the floor is
 * lit the way Bedrock lights it, the caustics play over the floor. Bedbug Vibrant draws no Java
 * water fog there, whose clearing as the eyes get used to the water would move the picture too. The
 * caustics are thin lines over a dim floor, as Bedrock's are, so across the floor most points lie
 * near the darkest. A pool one block deep over a white floor, seen from above out of plains with the
 * waves held still, takes its water from the corners of its cell of Bedrock's water biome map, 16 blocks
 * a side: with only its own blocks in `tp:glade` it keeps the plains water, and once the corners of its
 * cell are `tp:glade`, whose water is another, it looks other. The sky's colour under
 * water settles to the water fog colour in force at the eye's light, starting well below it.
 */
public final class VibrantWaterClientGameTest implements FabricClientGameTest {
    private static final int FRAMES = 8;
    /** The test pack's caustics go round once in 64 frames of 0.08 seconds, about 102 ticks. */
    private static final int CAUSTICS_FRAMES = 36;
    private static final int TICKS_APART = 3;
    /** The side of the square of floor pixels read under the caustics, about two fifths of a block there. */
    private static final int AROUND = 128;
    /**
     * How far the brightest and the darkest of the frames lie apart, in steps of eight bits. The
     * caustics move most of the floor by about eighteen and the waves the surface by eight.
     */
    private static final int MOVING = 4;
    /**
     * The middle of the floor's points lies within this share of the way from the darkest tenth to the
     * brightest: Bedrock's caustics texture is under a fifth of its brightest over half its texels.
     * The darkest tenth stands for the dim floor, as one frame can read a single point a little darker.
     */
    private static final double THIN_LINES = 0.25;
    /**
     * The floor is read at this many points along each side, a fifth of a block apart. The lines of the
     * caustics are broken into dots, so the brightest point is the brightest dot one of them meets:
     * seven points a side met no line in some runs and read the floor as even, and fourteen met no
     * bright dot of the dotted texture.
     */
    private static final int ACROSS = 21;
    /**
     * How far one channel of the pool's colour, averaged over {@link #FRAMES} frames so the waves'
     * own change of up to eighteen in one frame mostly cancels, moves between the two waters, in
     * steps of eight bits. The two waters are a blue and a bright green whose luminance can lie close
     * together.
     */
    private static final int OTHER_WATER = 20;
    /** How far one channel of the pool's averaged colour may move while its water stays the same. */
    private static final int SAME_WATER = 6;
    /** The shader pack's clock while the two waters are compared and while the floor's points are read. */
    private static final float PINNED_SECONDS = 10;
    /** Ticks for the sky's colour under water to settle once the eyes are under (`UnderwaterSky`). */
    private static final int UNDER_WATER_SETTLED = 15 * 20;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("gamerule advance_time false");
            // In three pieces, since fillbiome refuses more than 32768 blocks at once, as far east as the
            // camera's fog layer and the corners of its cell reach.
            world.getServer().runCommand("fillbiome -12 100 -20 8 136 12 minecraft:plains");
            world.getServer().runCommand("fillbiome 9 100 -20 30 136 12 minecraft:plains");
            world.getServer().runCommand("fillbiome 31 100 -20 50 136 12 minecraft:plains");
            int floor = Stage.FLOOR;
            // The white pool lies in the water biome map's cell whose corners are x 0 and 16 and z -16
            // and 0. Each corner's biome is the one at the top of its column, so a post of stone puts
            // that top where fillbiome reaches; the corner at 0 0 is the stage's.
            world.getServer().runCommand("setblock 0 " + floor + " -16 minecraft:stone");
            world.getServer().runCommand("setblock 16 " + floor + " -16 minecraft:stone");
            world.getServer().runCommand("setblock 16 " + floor + " 0 minecraft:stone");
            world.getServer().runCommand("fill -4 " + (floor - 4) + " 2 4 " + floor + " 10 minecraft:black_concrete");
            world.getServer().runCommand("fill -3 " + (floor - 3) + " 3 3 " + floor + " 9 minecraft:water");
            world.getServer().runCommand("fill -4 " + (floor - 4) + " -10 4 " + floor + " -2 minecraft:white_concrete");
            world.getServer().runCommand("fill -3 " + (floor - 3) + " -9 3 " + floor + " -3 minecraft:water");
            world.getServer().runCommand("fill 10 " + (floor - 2) + " -10 16 " + floor
                + " -4 minecraft:white_concrete");
            world.getServer().runCommand("fill 11 " + floor + " -9 15 " + floor + " -5 minecraft:water");
            // tp:glade's white ash drifts through the air over the pool, and a flake in front of the pixel
            // read turns that frame's colour a pale grey.
            ParticleStatus particles = context.computeOnClient(client -> client.options.particles().get());
            context.runOnClient(client -> {
                PlatformRender.hideHud(client, true);
                client.options.particles().set(ParticleStatus.MINIMAL);
                client.particleEngine.clearParticles();
            });
            Worlds.waitForChunks(world);

            Vec3 surface = new Vec3(0.5, floor + 0.9, 7.5);
            int waved = spread(context, FRAMES, () -> shaders.pixelAt(surface));
            // The waves are held still while the two waters are compared, so each reads the same surface
            // however slowly the frames come. The camera stands in plains, high beside a pool one block
            // deep over a white floor, looking down into it, where the floor shows through each water by
            // that water's own extinction.
            VibrantShaders.pinnedSeconds = PINNED_SECONDS;
            world.getServer().runCommand("tp @a 33.5 " + (floor + 16) + " -6.5");
            context.waitFor(client -> client.player.getX() == 33.5);
            Vec3 white = new Vec3(13.5, floor + 0.5, -6.5);
            int plains = average(context, () -> shaders.pixelAt(white));
            // The pool's own blocks turn glade, whose water is the test pack's tp:murk, and none of its
            // cell's corners does: the pool keeps the plains water, as the map's cells are 16 blocks.
            world.getServer().runCommand("fillbiome 8 100 -12 15 136 -2 tp:glade");
            // A client drawing on the CPU can take longer than a few ticks to hear of the new biome.
            BlockPos pool = BlockPos.containing(white);
            context.waitFor(client -> client.level.getBiome(pool).getRegisteredName().equals("tp:glade"));
            context.waitTicks(10);
            int ownBlocks = average(context, () -> shaders.pixelAt(white));
            // Every corner of the pool's cell turns glade. The camera stands far enough off that every place
            // of its fog layer and every corner of its own cell stays plains, so the glade's fog, grade and
            // light stay out of the frame and only the water differs.
            world.getServer().runCommand("fillbiome 0 100 -16 16 136 0 tp:glade");
            BlockPos corner = new BlockPos(16, floor, -16);
            context.waitFor(client -> client.level.getBiome(corner).getRegisteredName().equals("tp:glade"));
            context.waitTicks(10);
            int glade = average(context, () -> shaders.pixelAt(white));
            VibrantShaders.pinnedSeconds = Float.NaN;
            world.getServer().runCommand("fillbiome 0 100 -16 16 136 0 minecraft:plains");

            world.getServer().runCommand("tp @a 0.5 " + (floor - 2) + " -5.5");
            context.waitFor(client -> client.player.getZ() == -5.5);
            context.waitTicks(2);
            Vector3f entered = context.computeOnClient(client -> CameraSkyLight.ambient().skyColour());
            // The floor is read once the sky's colour under water has settled, so it holds one light
            // across all the points however slowly they are read.
            UndrawnTicks.waitTicks(context, UNDER_WATER_SETTLED);
            Vector3f settled = context.computeOnClient(client -> CameraSkyLight.ambient().skyColour());
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SUN_SHADOWS, true));
            Vec3 bottom = new Vec3(2, floor - 3, -5.5);
            int playing = spreadAround(context, shaders, bottom);
            // The caustics are held at one moment while the floor's points are read, so the points differ
            // only by where they lie, however slowly they are read.
            VibrantShaders.pinnedSeconds = PINNED_SECONDS;
            // Each quarter of the points is read from one frame looking at the quarter's middle.
            int[] across = IntStream.range(0, ACROSS * ACROSS)
                .mapToObj(point -> new Vec3(-2.3 + point % ACROSS * 0.2, floor - 3, -8.3 + point / ACROSS * 0.2))
                .collect(Collectors.groupingBy(point -> (point.x < -0.155 ? 0 : 1) + (point.z < -6.155 ? 0 : 2)))
                .values().stream()
                .flatMapToInt(quarter -> IntStream.of(shaders.pixelsAt(middleOf(quarter), quarter)))
                .map(pixel -> (int) Math.round(VibrantShaders.luminance(pixel)))
                .sorted().toArray();
            VibrantShaders.pinnedSeconds = Float.NaN;
            // The air's sky colour is that of the temperature at the camera's block, lowered with height.
            Vector3f air = context.computeOnClient(client -> {
                BlockPos block = PlatformRender.mainCamera(client).blockPosition();
                return SurfaceLight.Ambient.skyColour(((BiomeTemperatureAccessor) (Object)
                    client.level.getBiome(block).value()).mcaddon$temperatureAt(block, client.level.getSeaLevel()));
            });
            Vector3f expected = context.computeOnClient(client -> {
                Camera camera = PlatformRender.mainCamera(client);
                int darkening = SurfaceLight.Ambient.skyDarkening(
                    (int) Math.floorMod(Platform.dayTime(client.level), 24000L));
                return SurfaceLight.Ambient.underWater(PlayerFog.waterColour(client.level, camera),
                    SurfaceLight.Ambient.underWaterBrightness(CameraSkyLight.level(),
                        client.level.getBrightness(LightLayer.BLOCK, camera.blockPosition()), darkening),
                    SurfaceLight.Ambient.underWaterPush(CameraSkyLight.level(), darkening));
            });

            context.runOnClient(client -> {
                VibrantParts.set(VibrantVisuals.SUN_SHADOWS, false);
                VibrantParts.set(VibrantVisuals.WATER, false);
                PlatformRender.hideHud(client, false);
                client.options.particles().set(particles);
            });
            world.getServer().runCommand("gamerule advance_time true");

            int ownMoved = IntStream.of(16, 8, 0)
                .map(shift -> Math.abs((ownBlocks >> shift & 0xFF) - (plains >> shift & 0xFF))).max().orElseThrow();
            Assert.that(ownMoved <= SAME_WATER, () -> "the pool is " + Integer.toHexString(ownBlocks & 0xFFFFFF)
                + " with only its own blocks in tp:glade against " + Integer.toHexString(plains & 0xFFFFFF)
                + " in plains, though every corner of its 16 block cell is plains.");
            Assert.that(IntStream.of(16, 8, 0)
                    .map(shift -> Math.abs((glade >> shift & 0xFF) - (plains >> shift & 0xFF))).max().orElseThrow()
                    > OTHER_WATER,
                () -> "the pool seen from plains is " + Integer.toHexString(plains & 0xFFFFFF) + " in plains and "
                    + Integer.toHexString(glade & 0xFFFFFF) + " in tp:glade, whose water is another.");
            Assert.that(waved >= MOVING, () -> "with Water on the surface of a pool changes by only " + waved
                + " over time, though the water's waves move.");
            Assert.that(playing >= MOVING, () -> "with Water on the floor under water changes by only " + playing
                + " over time, though the water's caustics play on it.");
            int darkest = across[across.length / 10];
            int middle = across[across.length / 2];
            int brightest = across[across.length - 1];
            Assert.that(middle - darkest <= (brightest - darkest) * THIN_LINES, () -> "across the floor under water"
                + " the caustics run from a darkest tenth of " + darkest + " through " + middle + " to " + brightest
                + ".");
            Assert.that(settled.distance(expected) < 1e-5f,
                () -> "fifteen seconds under water the sky's colour is " + settled + ", where Bedrock's is the water"
                    + " fog colour in force at the eye's light, " + expected + ".");
            Assert.that(entered.z < expected.z / 2, () -> "as the eyes go under the sky's colour is already "
                + entered + ", where Bedrock's starts at 0.2 of " + expected + ".");
            // Plains name no water fog here, so the water is the bottom of the fog stack's #44AFF5.
            Assert.that(expected.distance(air) > 0.1f, () -> "the pool's water leaves the sky's"
                + " colour at " + expected + ", too near the air's to tell the two apart.");
        }
    }

    /**
     * How far apart the brightest and the darkest of the frames are at the pixels of the floor around
     * `point`, with Water on: the least of the tenth that change most. The lines of the caustics are
     * thin, and a client drawing on the CPU gets through few frames of their round, so one point can
     * miss them all. A bubble drifting past changes a few pixels with no caustics at all.
     */
    private static int spreadAround(ClientGameTestContext context, VibrantShaders shaders, Vec3 point) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, true));
        shaders.pixelAt(point);
        int[][] frames = IntStream.range(0, CAUSTICS_FRAMES).mapToObj(frame -> {
            context.waitTicks(TICKS_APART);
            return shaders.middle(AROUND);
        }).toArray(int[][]::new);
        int[] spreads = IntStream.range(0, AROUND * AROUND).map(index -> {
            IntSummaryStatistics seen = Arrays.stream(frames)
                .mapToInt(frame -> (int) Math.round(VibrantShaders.luminance(frame[index]))).summaryStatistics();
            return seen.getMax() - seen.getMin();
        }).sorted().toArray();
        return spreads[spreads.length * 9 / 10];
    }

    private static Vec3 middleOf(List<Vec3> points) {
        return points.stream().reduce(Vec3.ZERO, Vec3::add).scale(1.0 / points.size());
    }

    /** The pixel's colour averaged per channel over {@link #FRAMES} frames {@link #TICKS_APART} ticks apart. */
    private static int average(ClientGameTestContext context, IntSupplier pixel) {
        int[] sums = new int[3];
        for (int frame = 0; frame < FRAMES; frame++) {
            context.waitTicks(TICKS_APART);
            int colour = pixel.getAsInt();
            for (int channel = 0; channel < 3; channel++) sums[channel] += colour >> 16 - 8 * channel & 0xFF;
        }
        return Math.round(sums[0] / (float) FRAMES) << 16 | Math.round(sums[1] / (float) FRAMES) << 8
            | Math.round(sums[2] / (float) FRAMES);
    }

    private static int spread(ClientGameTestContext context, int frames, IntSupplier pixel) {
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, true));
        context.waitTicks(2);
        int[] seen = IntStream.range(0, frames).map(frame -> {
            context.waitTicks(TICKS_APART);
            return (int) Math.round(VibrantShaders.luminance(pixel.getAsInt()));
        }).toArray();
        return IntStream.of(seen).max().orElseThrow() - IntStream.of(seen).min().orElseThrow();
    }
}
