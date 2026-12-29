package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.MadeImages;
import at.ioexception.mcaddon.client.render.PlayerFog;
import at.ioexception.mcaddon.client.render.StateSlot;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantState;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.core.BlockPos;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;

import java.util.Arrays;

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
    private static final float GLADE_AIR_END = 0.85f;
    private static final int GLADE_WATER = 0x1ED2A0;
    /** The water of the definition at the bottom of Bedrock's fog stack (FINDINGS-RE 117.1). */
    private static final float BOTTOM_WATER_END = 15f;
    private static final int BOTTOM_WATER = 0x44AFF5;
    /** The places of Bedrock's biome fog layer round the camera's block, across and up. */
    private static final int[][] LAYER = {{0, 0}, {-12, 0}, {-8, -8}, {0, -12}, {8, -8}, {12, 0}, {8, 8}, {0, 12},
        {-8, 8}};
    private static final int[] LAYER_RISES = {0, -3, 3};
    /** A drawn frame of 50 milliseconds moves the following fog about a tenth of a block. */
    private static final float FOLLOW_TOLERANCE = 0.3f;
    /** The camera may sink a little toward the barrier it stands on, which moves its depth's share. */
    private static final float DEPTH_TOLERANCE = 0.05f;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            stack(context, world);
            biome(context, world);
            fallback(context, world);
            eases(context, world);
            transition(context, world);
            media(context, world);
            depth(context, world);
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
        waitForColour(context, 0x123A5C, "the camera is under water below tp:dusk and the frame never took its"
            + " water fog.");
        float[] water = context.computeOnClient(client -> new float[] {Worlds.fog(client).environmentalEnd,
            depthShare(entry(client), PlatformRender.cameraPosition().y)});
        Assert.near(water[0], 0.4f * distance * water[1], DISTANCE_TOLERANCE,
            "where tp:dusk's water fog ends, four tenths of the render distance shrunk by the camera's depth");
        dry(context, world);
        waitForColour(context, DUSK, "the camera left the water and the frame never went back to tp:dusk.");

        world.getServer().runCommand("bedrock fog @a push tp:fog_glade glade");
        waitForColour(context, GLADE, "tp:fog_glade was pushed over tp:dusk and the frame's fog never took it.");
        world.getServer().runCommand("bedrock fog @a pop glade");
        waitForColour(context, DUSK, "tp:fog_glade was popped and the frame's fog never went back to tp:dusk.");

        world.getServer().runCommand("bedrock fog @a pop dusk");
        Worlds.waitForClient(context,
            client -> ClientSession.current().fog() == null && !matches(Worlds.fog(client), DUSK), PATIENCE,
            () -> "the last fog on the stack was popped and the frame kept tp:dusk's colour.");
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
        Worlds.waitForClient(context, client -> gladeShare(client) == 1, PATIENCE,
            () -> "tp:glade was filled round the camera again and the client never held it.");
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
     * Bedrock's fog stack ends in a definition built into its code that states every medium, so a place
     * whose fogs state none takes that one's: its air ends at the render distance and its water is
     * `#44AFF5` up to fifteen blocks. `tp:glade` is left on the cell of the camera's column alone, so the
     * places of the biome fog layer on plains, which no add-on fogs, take the bottom's air and water.
     */
    private static void fallback(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~-4 ~-16 ~16 ~8 ~16 minecraft:plains");
        world.getServer().runCommand("execute as @p at @s run fillbiome ~ ~-4 ~ ~ ~8 ~ tp:glade");
        float distance = context.computeOnClient(client -> PlayerFog.renderDistanceBlocks());
        Worlds.waitForClient(context, client -> {
            float glade = gladeShare(client);
            return glade > 0 && glade < 1 && Math.abs(Worlds.fog(client).environmentalEnd
                - mix(glade, GLADE_AIR_END, 1) * distance) < DISTANCE_TOLERANCE;
        }, PATIENCE, () -> gladeShare(Minecraft.getInstance()) + " of the biome fog layer stands in tp:glade, and"
            + " the air fog ends at " + Worlds.fog(Minecraft.getInstance()).environmentalEnd + " blocks where the"
            + " glade's places end it at 85 hundredths of the render distance, " + distance
            + ", and the others at the whole of it.");

        world.getServer().runCommand("execute as @p at @s run setblock ~ ~1.62 ~ water");
        Worlds.waitForClient(context, client -> Worlds.cameraMedium(client) == FogType.WATER,
            PATIENCE, () -> "the water set at the camera never reached the camera.");
        float wentIn = context.computeOnClient(FogClientGameTest::entry);
        Worlds.waitForClient(context, client -> Math.abs(Worlds.fog(client).environmentalEnd - waterEnd(client, wentIn))
            < DISTANCE_TOLERANCE, PATIENCE, () -> "the water fog ends at "
            + Worlds.fog(Minecraft.getInstance()).environmentalEnd + " blocks, where eighteen blocks at the glade's"
            + " places and fifteen at the others end it at " + waterEnd(Minecraft.getInstance(), wentIn) + ".");
        float glade = context.computeOnClient(FogClientGameTest::gladeShare);
        Vector3f colour = context.computeOnClient(client -> PlayerFog.waterColour(client.level, Worlds.camera(client)));
        for (int channel = 0; channel < 3; channel++) {
            int shift = 16 - 8 * channel;
            Assert.near(colour.get(channel), mix(glade, (GLADE_WATER >> shift & 0xFF) / 255f,
                (BOTTOM_WATER >> shift & 0xFF) / 255f), COLOUR_TOLERANCE,
                "the water fog colour, the glade's at its places and #44AFF5 at the others, in channel " + channel);
        }
        dry(context, world);
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~-4 ~-16 ~16 ~8 ~16 tp:glade");
        Worlds.waitForClient(context, client -> gladeShare(client) == 1, PATIENCE,
            () -> "tp:glade was filled round the camera again and the client never held it.");
    }

    /** The share of the biome fog layer's places round the camera that stand in `tp:glade`. */
    private static float gladeShare(Minecraft client) {
        BlockPos camera = Worlds.camera(client).blockPosition();
        long glade = Arrays.stream(LAYER_RISES).boxed()
            .flatMap(rise -> Arrays.stream(LAYER).map(across -> camera.offset(across[0], rise, across[1])))
            .filter(place -> client.level.getBiome(place).getRegisteredName().equals("tp:glade"))
            .count();
        return glade / (float) (LAYER.length * LAYER_RISES.length);
    }

    private static float waterEnd(Minecraft client, float wentIn) {
        return mix(gladeShare(client), GLADE_WATER_END, BOTTOM_WATER_END)
            * depthShare(wentIn, PlatformRender.cameraPosition().y);
    }

    private static float mix(float share, float glade, float other) {
        return glade * share + other * (1 - share);
    }

    /**
     * `tp:fog_glade`'s water clears from a fog ending at a hundredth of a block toward its eighteen
     * blocks: a tenth of the way until four tenths of a second, then in a straight line from nothing to
     * half the way at two seconds, and to the whole way at six. The transition counts real time, and the
     * fog drawn follows it, starting where it starts as the camera goes under and keeping 0.3 of its gap
     * a second after. The camera goes under with the game's ticks frozen, so the game time stands still
     * while the frames are drawn: the fog read 40 client ticks later is where that following puts it
     * after the real seconds the frames counted. Both shrink by the camera's depth under where it went
     * in ({@link #depthShare}). Once the ticks run again, the fog ends where the water block does.
     */
    private static void transition(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("gamemode creative @a");
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~-4 ~-16 ~16 ~16 ~16 tp:glade");
        context.runOnClient(client -> PlayerFog.easing(true));
        world.getServer().runCommand("tick freeze");
        world.getServer().runCommand("execute as @p at @s run setblock ~ ~1.62 ~ water");
        Worlds.waitForClient(context, client -> Worlds.cameraMedium(client) == FogType.WATER,
            PATIENCE, () -> "the water set at the camera never reached the camera.");
        long under = context.computeOnClient(client -> client.level.getGameTime());
        float wentIn = context.computeOnClient(FogClientGameTest::entry);

        // The fog moves once a drawn frame, toward the transition at the frame's own count of seconds, so
        // a slow renderer's long frames carry it further than a smooth follow would. It is followed the
        // same way here, frame by frame as each tick shows the seconds counted.
        float counted = context.computeOnClient(client -> PlayerFog.secondsUnderWater());
        double followed = followedGladeEnd(counted);
        for (int tick = 0; tick < 40; tick++) {
            context.waitTick();
            float now = context.computeOnClient(client -> PlayerFog.secondsUnderWater());
            followed += (1 - Math.pow(0.3, now - counted)) * (gladeEnd(now) - followed);
            counted = now;
        }
        float followedEnd = (float) followed;
        float[] read = context.computeOnClient(client -> new float[] {Worlds.fog(client).environmentalEnd,
            PlayerFog.secondsUnderWater(), client.level.getGameTime() - under,
            depthShare(wentIn, PlatformRender.cameraPosition().y)});
        world.getServer().runCommand("tick unfreeze");
        Assert.that(read[2] == 0, () -> "the game time moved " + read[2] + " ticks while the ticks were frozen.");
        Assert.that(read[1] > 0.5f, () -> "the camera was under water for " + read[1]
            + " seconds of real time over 40 client ticks with the game time frozen.");
        float expected = read[3] * followedEnd;
        Assert.near(read[0], expected, FOLLOW_TOLERANCE, "where the water fog ends " + read[1]
            + " seconds after the camera went under, following tp:fog_glade's transition at 0.3 of its gap a"
            + " second (the transition alone puts it at "
            + read[3] * gladeEnd(read[1]) + ")");

        Worlds.waitForClient(context, client -> Math.abs(Worlds.fog(client).environmentalEnd
            - GLADE_WATER_END * depthShare(wentIn, PlatformRender.cameraPosition().y)) < DISTANCE_TOLERANCE,
            PATIENCE * 4, () -> "the water fog ends at " + Worlds.fog(Minecraft.getInstance()).environmentalEnd
                + " blocks long after tp:fog_glade's transition, where its water block ends at "
                + GLADE_WATER_END + " shrunk by the depth.");
        context.runOnClient(client -> PlayerFog.easing(false));
        dry(context, world);
    }

    /** Where the glade's water fog ends `seconds` into its transition, before the depth shrinks it. */
    private static float gladeEnd(float seconds) {
        return GLADE_WATER_INITIAL_END + (GLADE_WATER_END - GLADE_WATER_INITIAL_END) * gladeProgress(seconds);
    }

    /**
     * Where the drawn water fog ends `seconds` after the camera went under, followed smoothly: it starts
     * at the transition's start and keeps `0.3^dt` of its gap to the transition over each `dt` seconds.
     */
    private static float followedGladeEnd(float seconds) {
        double step = 1e-3;
        double end = gladeEnd(0);
        for (double time = step; time <= seconds; time += step) {
            end += (1 - Math.pow(0.3, step)) * (gladeEnd((float) time) - end);
        }
        return (float) end;
    }

    /** Takes away the water set at the camera and what flowed from it, and waits for the camera to be out. */
    private static void dry(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("execute as @p at @s run fill ~-8 ~-1 ~-8 ~8 ~3 ~8 air replace water");
        Worlds.waitForClient(context, client -> Worlds.cameraMedium(client) != FogType.WATER,
            PATIENCE, () -> "the water at the camera was taken away and the camera is still in it.");
    }

    /** The share of the way the glade's water fog has cleared, as its transition states it. */
    private static float gladeProgress(float seconds) {
        return seconds < 2f ? Math.max(0.1f, 0.5f * seconds / 2f) : Math.min(1f, 0.5f + 0.5f * (seconds - 2f) / 4f);
    }

    /** Where the water fog shrinks from: the eye as the camera went under, or the sea where that is higher. */
    private static float entry(Minecraft client) {
        return Math.max(client.level.getSeaLevel(), (float) PlatformRender.cameraPosition().y);
    }

    /**
     * The share of its distances the water fog keeps, read from the Bedrock client: `1 - d / 60`, `d`
     * being how far the eye's block lies under where the camera went in, and a third from 40 blocks down.
     */
    private static float depthShare(float wentIn, double eye) {
        float depth = wentIn - (float) Math.floor(eye);
        if (depth <= 0) return 1;
        return depth >= 40 ? 1 / 3f : 1 - depth / 60;
    }

    /**
     * Under water the fog reaches less far the deeper the camera is under where it went in. The camera
     * goes in at the top of a column of water in glass, standing on a barrier, waits out `tp:fog_glade`'s
     * transition, and is moved thirty blocks down onto a second barrier, still in the water: the fog
     * then ends at about half of the eighteen blocks it ended at on top.
     */
    private static void depth(ClientGameTestContext context, TestSingleplayerContext world) {
        // Wide enough that no place of the biome fog layer, top or bottom, reads the plains beside it.
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~102 ~-16 ~16 ~114 ~16 tp:glade");
        world.getServer().runCommand("execute as @p at @s run fillbiome ~-16 ~132 ~-16 ~16 ~144 ~16 tp:glade");
        world.getServer().runCommand("execute as @p at @s run fill ~-2 ~99 ~-2 ~2 ~141 ~2 glass");
        world.getServer().runCommand("execute as @p at @s run fill ~-1 ~100 ~-1 ~1 ~140 ~1 water");
        world.getServer().runCommand("execute as @p at @s run setblock ~ ~137 ~ barrier");
        world.getServer().runCommand("execute as @p at @s run setblock ~ ~107 ~ barrier");
        world.getServer().runCommand("execute as @p at @s run tp @s ~ ~138 ~");
        Worlds.waitForClient(context, client -> Worlds.cameraMedium(client) == FogType.WATER,
            PATIENCE, () -> "the camera moved into the column of water and is not under water.");
        float wentIn = context.computeOnClient(FogClientGameTest::entry);
        context.waitTicks(140);
        float[] top = context.computeOnClient(client -> new float[] {Worlds.fog(client).environmentalEnd,
            depthShare(wentIn, PlatformRender.cameraPosition().y)});
        Assert.near(top[0], GLADE_WATER_END * top[1], DEPTH_TOLERANCE,
            "where the water fog ends at the top of the column, shrunk by its depth under where it went in");

        world.getServer().runCommand("execute as @p at @s run tp @s ~ ~-30 ~");
        context.waitTicks(10);
        float[] deep = context.computeOnClient(client -> new float[] {Worlds.fog(client).environmentalEnd,
            depthShare(wentIn, PlatformRender.cameraPosition().y)});
        Assert.that(deep[1] < 0.55f, () -> "the camera stands " + deep[1] + " of the way where it should be about"
            + " thirty blocks under where it went in.");
        Assert.near(deep[0], GLADE_WATER_END * deep[1], DEPTH_TOLERANCE,
            "where the water fog ends thirty blocks under where the camera went in, about half as far");
        world.getServer().runCommand("execute as @p at @s run tp @s ~ ~-108 ~");
        Worlds.waitForClient(context, client -> Worlds.cameraMedium(client) != FogType.WATER,
            PATIENCE, () -> "the camera left the column of water and is still under water.");
    }

    /**
     * With the easing on, the open air's fog follows its target a hundredth of the way each drawn
     * frame. In `tp:glade`, whose fog starts at three tenths of the render distance, `tp:dusk` is pushed,
     * starting at a fifth: what is left of the way is 0.99 to the power of a whole number of frames, and
     * it shrinks as frames are drawn.
     */
    private static void eases(ClientGameTestContext context, TestSingleplayerContext world) {
        float distance = context.computeOnClient(client -> PlayerFog.renderDistanceBlocks());
        // The easing starts from the fog the last frame was painted with, so a frame has to be painted
        // with the glade's fog first: the client may hold the glade round the camera before it draws one.
        Worlds.waitForClient(context, client -> Math.abs(Worlds.fog(client).environmentalStart - 0.3f * distance)
            < DISTANCE_TOLERANCE, PATIENCE, () -> "the camera stands in tp:glade and the fog starts at "
            + Worlds.fog(Minecraft.getInstance()).environmentalStart + " blocks where the glade starts it at "
            + 0.3f * distance + ".");
        context.runOnClient(client -> PlayerFog.easing(true));
        world.getServer().runCommand("bedrock fog @a push tp:dusk ease");
        Worlds.waitForClient(context, client -> ClientSession.current().fog() != null, PATIENCE,
            () -> "tp:dusk was pushed and never reached the client.");
        float first = context.computeOnClient(client -> Worlds.fog(client).environmentalStart);
        context.waitTicks(20);
        float later = context.computeOnClient(client -> Worlds.fog(client).environmentalStart);
        context.runOnClient(client -> PlayerFog.easing(false));
        world.getServer().runCommand("bedrock fog @a pop ease");
        Worlds.waitForClient(context, client -> ClientSession.current().fog() == null, PATIENCE,
            () -> "tp:dusk was popped and the client kept it.");

        float firstFrames = framesEased(first, 0.3f * distance, 0.2f * distance);
        float laterFrames = framesEased(later, 0.3f * distance, 0.2f * distance);
        Assert.that(firstFrames > -0.05f && laterFrames > firstFrames + 0.5f, () -> "the fog starts at " + first
            + " blocks as tp:dusk arrives and at " + later + " a second later, where it eases from "
            + 0.3f * distance + " toward " + 0.2f * distance + " a hundredth of the way a frame.");
        Assert.near(firstFrames, Math.round(firstFrames), 0.05,
            "the frames the fog eased by as tp:dusk arrived, a whole number");
        Assert.near(laterFrames, Math.round(laterFrames), 0.05,
            "the frames the fog eased by a second after tp:dusk arrived, a whole number");
    }

    /** How many frames of a hundredth of the way each leave a fog from `from` to `to` at `found`. */
    private static float framesEased(float found, float from, float to) {
        return (float) (Math.log((found - to) / (from - to)) / Math.log(0.99));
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
     * there, and is marked to fog toward the fog colour: the first two rows of its sky and the fluid mark
     * in its tenth.
     */
    private static void assertFluidSky(ClientGameTestContext context, String fluid) {
        if (!VibrantPack.irisLoaded()) return;
        context.waitTicks(2);
        float[] sky = context.computeOnClient(client -> {
            int[] state = MadeImages.pixels(VibrantState.STATE).getPixelsABGR();
            int rows = StateSlot.SKY.index();
            int[] slots = {rows, rows + 1, rows + 2, rows + 4, rows + 5, rows + 6, rows + 38};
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
