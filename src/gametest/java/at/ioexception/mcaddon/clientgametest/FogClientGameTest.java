package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.MadeImages;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.material.FogType;

/**
 * The fog a pack describes is the fog a frame is drawn with.
 *
 * `/fog` keeps a stack per player. `tp:dusk` paints the air `#3A2E5C` from a fifth of the render
 * distance to nine tenths of it and the water `#123A5C` up to four tenths of it, and `tp:fog_glade`
 * pushed over it paints `#d2661e`; popping the top gives the one under it back and popping the last
 * gives the game's own fog back.
 *
 * `tp:glade`'s client biome names `tp:fog_glade` as well, so standing in that biome puts its air
 * colour and its water fog's eighteen blocks on the environment the game draws fog from, and its air
 * fog reaches from three tenths of the render distance to 85 hundredths of it.
 */
public final class FogClientGameTest implements FabricClientGameTest {
    private static final float COLOUR_TOLERANCE = 0.002f;
    private static final float DISTANCE_TOLERANCE = 0.01f;
    private static final int PATIENCE = 100;

    private static final int DUSK = 0x3A2E5C;
    private static final int GLADE = 0xD2661E;
    private static final float GLADE_WATER_END = 18f;
    private static final float GLADE_WATER_INITIAL_END = 0.01f;
    /** A tick of the transition at its steepest is 0.18 blocks. */
    private static final float TRANSITION_TOLERANCE = 0.1f;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            stack(context, world);
            biome(context, world);
            transition(context, world);
            media(context, world);
        }
    }

    private static void stack(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("bedrock fog @a push tp:dusk dusk");
        waitForColour(context, DUSK, "tp:dusk was pushed and the frame's fog never took its colour.");
        float distance = context.computeOnClient(client -> PlayerFog.renderDistanceBlocks());
        FogData dusk = context.computeOnClient(Worlds::fog);
        Assert.near(dusk.environmentalStart, 0.2f * distance, DISTANCE_TOLERANCE,
            "where tp:dusk's fog starts, a fifth of the render distance");
        Assert.near(dusk.environmentalEnd, 0.9f * distance, DISTANCE_TOLERANCE,
            "where tp:dusk's fog ends, nine tenths of the render distance");

        world.getServer().runCommand("execute as @p at @s run setblock ~ ~1.62 ~ water");
        waitForFog(context, 0x123A5C, 0f, 0.4f * distance,
            "the camera is under water below tp:dusk and the frame never took its water fog");
        dry(context, world);
        waitForColour(context, DUSK, "the camera left the water and the frame never went back to tp:dusk.");

        world.getServer().runCommand("bedrock fog @a push tp:fog_glade glade");
        waitForColour(context, GLADE, "tp:fog_glade was pushed over tp:dusk and the frame's fog never took it.");
        world.getServer().runCommand("bedrock fog @a pop glade");
        waitForColour(context, DUSK, "tp:fog_glade was popped and the frame's fog never went back to tp:dusk.");

        world.getServer().runCommand("bedrock fog @a pop dusk");
        Worlds.waitForClient(context, client -> PlayerFog.active() == null && !matches(Worlds.fog(client), DUSK),
            PATIENCE, () -> "the last fog on the stack was popped and the frame kept tp:dusk's colour.");
    }

    private static void biome(ClientGameTestContext context, TestSingleplayerContext world) {
        // The overworld's day darkens the fog colour every biome states, and at noon it leaves it alone.
        world.getServer().runCommand("time set noon");
        context.waitTicks(2);
        BlockPos standing = context.computeOnClient(client -> client.player.blockPosition());
        int before = context.computeOnClient(client -> fogColour(client, standing));
        Assert.that((before & 0xFFFFFF) != GLADE, "the world's own biome already has tp:glade's fog colour.");

        // The flat world's floor is four blocks above the bottom of the world, so the fill reaches down to it,
        // under the biome fog layer's lowest places three blocks below the camera.
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~-4 ~-16 ~16 ~8 ~16 tp:glade");
        Worlds.waitForClient(context, client -> (fogColour(client, standing) & 0xFFFFFF) == GLADE, PATIENCE,
            () -> "the player stands in " + Minecraft.getInstance().level.getBiome(standing).getRegisteredName()
                + ", whose client biome names tp:fog_glade, and the fog colour there is "
                + Integer.toHexString(fogColour(Minecraft.getInstance(), standing)) + " where it was "
                + Integer.toHexString(before) + ".");
        float distance = context.computeOnClient(client -> PlayerFog.renderDistanceBlocks());
        Worlds.waitForClient(context, client -> Math.abs(Worlds.fog(client).environmentalStart - 0.3f * distance)
            < DISTANCE_TOLERANCE
            && Math.abs(Worlds.fog(client).environmentalEnd - 0.85f * distance) < DISTANCE_TOLERANCE,
            PATIENCE, () -> "tp:glade's fog reaches from three tenths of the render distance to 85 hundredths of it, "
                + distance + " blocks, and the frame's fog reaches from "
                + Worlds.fog(Minecraft.getInstance()).environmentalStart
                + " to " + Worlds.fog(Minecraft.getInstance()).environmentalEnd + " in "
                + Minecraft.getInstance().level.getBiome(Worlds.camera(Minecraft.getInstance()).blockPosition())
                    .getRegisteredName() + ".");
        float waterEnd = context.computeOnClient(client ->
            client.level.environmentAttributes().getValue(EnvironmentAttributes.WATER_FOG_END_DISTANCE, standing));
        Assert.near(waterEnd, GLADE_WATER_END, DISTANCE_TOLERANCE,
            "where tp:glade's water fog ends, the eighteen blocks tp:fog_glade states for water");
    }

    /**
     * `tp:fog_glade`'s water clears from a fog ending at a hundredth of a block, a tenth of the way
     * toward its eighteen blocks as the camera goes under, half of the way after two seconds and the
     * whole way after six. The frame read a second and a half after the camera went under has to be
     * that far along, with the tolerance of the tick either side of it the frame may have been drawn
     * in, and the frame read after six seconds ends where the water block does.
     */
    private static void transition(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("gamemode creative @a");
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~-4 ~-16 ~16 ~16 ~16 tp:glade");
        world.getServer().runCommand("execute as @p at @s run setblock ~ ~1.62 ~ water");
        Worlds.waitForClient(context, client -> Worlds.cameraMedium(client) == FogType.WATER,
            PATIENCE, () -> "the water set at the camera never reached the camera.");
        long under = context.computeOnClient(client -> client.level.getGameTime());

        context.waitTicks(30);
        float[] read = context.computeOnClient(client -> new float[] {Worlds.fog(client).environmentalEnd,
            client.level.getGameTime() - under});
        boolean near = false;
        for (float ticks = read[1] - 2; ticks <= read[1] + 2; ticks++) {
            near |= Math.abs(read[0] - GLADE_WATER_INITIAL_END - (GLADE_WATER_END - GLADE_WATER_INITIAL_END)
                * gladeProgress(ticks / 20f)) < TRANSITION_TOLERANCE;
        }
        Assert.that(near, "the water fog ends at " + read[0] + " blocks " + read[1]
            + " ticks after the camera went under, where tp:fog_glade's transition puts it at "
            + (GLADE_WATER_INITIAL_END + (GLADE_WATER_END - GLADE_WATER_INITIAL_END) * gladeProgress(read[1] / 20f)));

        context.waitTicks(100);
        FogData cleared = context.computeOnClient(Worlds::fog);
        Assert.near(cleared.environmentalEnd, GLADE_WATER_END, DISTANCE_TOLERANCE,
            "where the water fog ends once the camera was under water for longer than tp:fog_glade's transition");
        dry(context, world);
    }

    /** Takes away the water set at the camera and what flowed from it, and waits for the camera to be out. */
    private static void dry(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("execute as @p at @s run fill ~-8 ~-1 ~-8 ~8 ~3 ~8 air replace water");
        Worlds.waitForClient(context, client -> Worlds.cameraMedium(client) != FogType.WATER,
            PATIENCE, () -> "the water at the camera was taken away and the camera is still in it.");
    }

    /** The share of the way the glade's water fog has cleared, as its transition states it. */
    private static float gladeProgress(float seconds) {
        return seconds < 2f ? 0.1f + 0.4f * seconds / 2f : Math.min(1f, 0.5f + 0.5f * (seconds - 2f) / 4f);
    }

    /**
     * `tp:fog_glade` states lava, lava resistance, powder snow and weather beside its air. Standing
     * in `tp:glade` the camera takes each in turn, and the frame's fog reads back the numbers.
     * In lava and powder snow the sky the Bedbug Vibrant pack is handed is the one Bedrock swaps in there.
     */
    private static void media(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("gamemode creative @a");
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~-4 ~-16 ~16 ~16 ~16 tp:glade");
        float distance = context.computeOnClient(client -> PlayerFog.renderDistanceBlocks());

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, true));
        world.getServer().runCommand("execute as @p at @s run setblock ~ ~1.62 ~ lava");
        waitForFog(context, 0xB32400, 0f, 4f, "the camera is in lava and the frame never took tp:fog_glade's lava fog");
        assertFluidSky(context, "lava");
        world.getServer().runCommand("effect give @a fire_resistance 100 0 true");
        waitForFog(context, 0xFFAA00, 0.1f, 12f,
            "the camera entity resists fire and the frame never took tp:fog_glade's lava resistance fog");
        world.getServer().runCommand("effect clear @a");
        world.getServer().runCommand("execute as @p at @s run setblock ~ ~1.62 ~ powder_snow");
        waitForFog(context, 0xE0F0FF, 0f, 0.5f * distance,
            "the camera is in powder snow and the frame never took tp:fog_glade's powder snow fog");
        assertFluidSky(context, "powder snow");
        world.getServer().runCommand("execute as @p at @s run setblock ~ ~1.62 ~ air");
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.SKY_SCATTERING, false));

        world.getServer().runCommand("weather rain 100000");
        waitForFog(context, 0x5A5A5A, 0.2f * distance, 0.6f * distance,
            "it rains on the camera and the frame never took tp:fog_glade's weather fog", PATIENCE * 4);
        world.getServer().runCommand("weather clear");
        Worlds.waitForClient(context, client -> !matches(Worlds.fog(client), 0x5A5A5A), PATIENCE * 4,
            () -> "the rain stopped and the frame kept the weather fog.");
    }

    /**
     * With the sky scattering painting, the sky the Bedbug Vibrant pack is handed while the camera is in
     * lava or powder snow has the teal zenith (0, 0.2, 0.2) and horizon (0, 0.8, 0.8) Bedrock swaps in
     * there, and is marked to fog toward the fog colour: slots 64 to 66, 68 to 70 and 102 of its state.
     */
    private static void assertFluidSky(ClientGameTestContext context, String fluid) {
        if (!VibrantPack.irisLoaded()) return;
        context.waitTicks(2);
        float[] sky = context.computeOnClient(client -> {
            int[] state = MadeImages.pixels(VibrantPack.STATE).getPixelsABGR();
            int[] slots = {64, 65, 66, 68, 69, 70, 102};
            float[] values = new float[slots.length];
            for (int index = 0; index < slots.length; index++) {
                values[index] = Float.intBitsToFloat(state[slots[index]]);
            }
            return values;
        });
        float[] teal = {0, 0.2f, 0.2f, 0, 0.8f, 0.8f, 1};
        for (int index = 0; index < teal.length; index++) {
            Assert.near(sky[index], teal[index], COLOUR_TOLERANCE, "row value " + index + " of the sky the pack is"
                + " handed with the camera in " + fluid);
        }
    }

    private static void waitForFog(ClientGameTestContext context, int colour, float start, float end,
        String failure) {
        waitForFog(context, colour, start, end, failure, PATIENCE);
    }

    private static void waitForFog(ClientGameTestContext context, int colour, float start, float end,
        String failure, int patience) {
        Worlds.waitForClient(context, client -> matches(Worlds.fog(client), colour), patience,
            () -> failure + " It is " + Worlds.fog(Minecraft.getInstance()).color + ".");
        FogData fog = context.computeOnClient(Worlds::fog);
        Assert.near(fog.environmentalStart, start, DISTANCE_TOLERANCE, "where the fog starts: " + failure);
        Assert.near(fog.environmentalEnd, end, DISTANCE_TOLERANCE, "where the fog ends: " + failure);
    }

    /** The fog colour the biome states at a place, which 26.3 keeps as a vector of three channels. */
    private static int fogColour(Minecraft client, BlockPos at) {
        //? if >=26.3 {
        /*return net.minecraft.util.ARGB.colorFromVector3f(
            client.level.environmentAttributes().getValue(EnvironmentAttributes.FOG_COLOR, at));
        *///?} else {
        return client.level.environmentAttributes().getValue(EnvironmentAttributes.FOG_COLOR, at);
        //?}
    }

    private static void waitForColour(ClientGameTestContext context, int colour, String failure) {
        Worlds.waitForClient(context, client -> matches(Worlds.fog(client), colour), PATIENCE,
            () -> failure + " It is " + Worlds.fog(Minecraft.getInstance()).color + ".");
    }

    private static boolean matches(FogData fog, int colour) {
        return fog != null
            && Math.abs(fog.color.x() - (colour >> 16 & 0xFF) / 255f) < COLOUR_TOLERANCE
            && Math.abs(fog.color.y() - (colour >> 8 & 0xFF) / 255f) < COLOUR_TOLERANCE
            && Math.abs(fog.color.z() - (colour & 0xFF) / 255f) < COLOUR_TOLERANCE;
    }
}
