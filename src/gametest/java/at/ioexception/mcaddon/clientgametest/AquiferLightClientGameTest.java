package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantVisuals;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/**
 * The floor and the walls of a flooded room beside an open shaft take the light faces are meshed with
 * as Bedrock leaves it in water: the shaft's 15 less their distance across from the shaft's footprint,
 * at every depth, where Java takes a level off for each block of water down and has nothing left beside
 * the shaft. An entity in that water is lit the same way, and once the shaft is closed the room is dark.
 *
 * A stone room is flooded 20 blocks deep under a stone roof with a shaft three by three blocks through
 * it. The test reads the sky light `getLightCoords` gives the water along the floor away from the shaft
 * and up a wall four blocks from it, with the Water option on and off.
 */
public final class AquiferLightClientGameTest implements FabricClientGameTest {
    private static final int FLOOR = Stage.FLOOR;
    private static final int SURFACE = FLOOR + 20;
    /** The shaft's footprint, across. */
    private static final int SHAFT_X = 1;
    private static final int SHAFT_NEAR_Z = -5;
    private static final int SHAFT_FAR_Z = -3;
    private static final int WALL_X = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "spectator");
            world.getServer().runCommand("fill -6 " + FLOOR + " -6 6 " + (SURFACE + 2) + " 46 minecraft:stone");
            world.getServer().runCommand("fill -5 " + (FLOOR + 1) + " -5 5 " + SURFACE + " 45 minecraft:water");
            world.getServer().runCommand("fill -" + SHAFT_X + " " + (SURFACE + 1) + " " + SHAFT_NEAR_Z + " "
                + SHAFT_X + " " + (SURFACE + 2) + " " + SHAFT_FAR_Z + " minecraft:air");
            world.getServer().runCommand("summon minecraft:pig 0.5 " + (FLOOR + 5) + " 4.5 {NoAI:1b,NoGravity:1b,"
                + "Silent:1b}");
            world.getServer().runCommand("tp @a 0.5 " + (SURFACE + 4) + " 10.5");
            context.waitTicks(40);
            Worlds.waitForChunks(world);

            List<BlockPos> floor = new ArrayList<>();
            for (int z = SHAFT_FAR_Z + 1; z <= 12; z++) floor.add(new BlockPos(0, FLOOR + 1, z));
            List<BlockPos> wall = new ArrayList<>();
            for (int y = FLOOR + 1; y <= SURFACE; y++) wall.add(new BlockPos(WALL_X, y, -4));

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, true));
            int[] floorLit = skyAt(context, floor);
            int[] wallLit = skyAt(context, wall);
            int pigLit = context.computeOnClient(AquiferLightClientGameTest::pigSky);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, false));
            int[] floorJava = skyAt(context, floor);
            int[] wallJava = skyAt(context, wall);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, true));

            world.getServer().runCommand("fill -" + SHAFT_X + " " + (SURFACE + 1) + " " + SHAFT_NEAR_Z + " "
                + SHAFT_X + " " + (SURFACE + 2) + " " + SHAFT_FAR_Z + " minecraft:stone");
            context.waitTicks(40);
            int[] floorClosed = skyAt(context, floor);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.WATER, false));

            for (int i = 0; i < floor.size(); i++) {
                BlockPos at = floor.get(i);
                int expected = Math.max(0, 15 - distance(at));
                int shown = floorLit[i];
                int java = floorJava[i];
                Assert.that(shown == Math.max(expected, java), () -> "the water on the floor at " + at.toShortString()
                    + " is lit at sky level " + shown + ", where the shaft's 15 less its distance gives " + expected
                    + " and Java's own is " + java + ".");
                int closed = floorClosed[i];
                Assert.that(closed == 0, () -> "with the shaft closed the water on the floor at " + at.toShortString()
                    + " is still lit at sky level " + closed + ".");
            }
            for (int i = 0; i < wall.size(); i++) {
                BlockPos at = wall.get(i);
                int expected = 15 - distance(at);
                int shown = wallLit[i];
                int java = wallJava[i];
                Assert.that(shown == expected, () -> "the water at the wall at " + at.toShortString()
                    + " is lit at sky level " + shown + ", where the shaft's 15 less its distance gives " + expected
                    + " at every height (Java's own is " + java + ").");
            }
            int lowWallJava = wallJava[0];
            Assert.that(lowWallJava < 15 - distance(wall.getFirst()), () -> "Java's own light at the foot of the "
                + "wall is " + lowWallJava + ", so the room does not show what Bedrock's light changes.");
            int pigExpected = 15 - distance(new BlockPos(0, FLOOR + 5, 4));
            Assert.that(pigLit == pigExpected, () -> "a pig in the water is lit at sky level " + pigLit
                + ", where the water around it takes " + pigExpected + ".");
        }
    }

    /** Blocks across from the shaft's footprint, down left out: the shaft keeps 15 to the floor. */
    private static int distance(BlockPos at) {
        int dx = Math.max(0, Math.abs(at.getX()) - SHAFT_X);
        int dz = at.getZ() < SHAFT_NEAR_Z ? SHAFT_NEAR_Z - at.getZ() : Math.max(0, at.getZ() - SHAFT_FAR_Z);
        return dx + dz;
    }

    private static int[] skyAt(ClientGameTestContext context, List<BlockPos> blocks) {
        return context.computeOnClient(client -> blocks.stream().mapToInt(at -> LightCoordsUtil.sky(
            //? if >=26.2 {
            LightCoordsUtil.getLightCoords(client.level, at)
            //?} else {
            /*net.minecraft.client.renderer.LevelRenderer.getLightCoords(client.level, at)
            *///?}
        )).toArray());
    }

    private static int pigSky(Minecraft client) {
        Entity pig = client.level.getEntities((Entity) null, new AABB(-6, FLOOR, -6, 6, FLOOR + 22, 46),
            entity -> EntityType.getKey(entity.getType()).getPath().equals("pig")).getFirst();
        return LightCoordsUtil.sky(client.getEntityRenderDispatcher().getRenderer(pig).getPackedLightCoords(pig, 1));
    }
}
