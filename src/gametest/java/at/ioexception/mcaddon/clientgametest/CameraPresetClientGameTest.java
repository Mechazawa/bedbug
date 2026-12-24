package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Submitted;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The camera presets a pack describes in `cameras/presets/`, set by `/camera` and by a script.
 *
 * The test pack's `tp:overlook` is a free camera at 0.5 120 0.5 turned to a pitch of 20 and a yaw of
 * 45, hearing from the player; `tp:overlook_east` inherits all of that and states only its own x and
 * yaw. The presets built on the orbit cameras are `OrbitCameraClientGameTest`'s.
 *
 * Each preset is read back off the camera the client draws from and the place its sound engine
 * hears from: an inherited field that went missing leaves the camera somewhere else, and a listener
 * left on the camera hears from 120 blocks up.
 *
 * A position and a turn stated for a preset stay with it until `default`, so setting the preset again
 * without them stands the camera where it stood.
 *
 * `tp:overlook` also asks for the player's effects and states `extend_player_rendering`, and
 * `tp:distant` inherits from it and states both false. `tp:shaded` is a third person camera stating
 * `player_effects` false, and `tp:aloft` a fixed boom a hundred blocks over the player looking down.
 */
public final class CameraPresetClientGameTest implements FabricClientGameTest {
    private static final double TOLERANCE = 1e-3;
    private static final int PATIENCE = 200;

    private static final Vec3 OVERLOOK = new Vec3(0.5, 120, 0.5);
    private static final Vec3 EAST = new Vec3(4.5, 120, 0.5);
    private static final Vec3 LOWERED = new Vec3(0.5, 110, 0.5);

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);

            world.getServer().runCommand("bedrock camera @a set tp:overlook_east");
            placed(context, EAST, 20, -90, "/camera @a set tp:overlook_east, which inherits its height, its z and"
                + " its pitch from tp:overlook");
            Worlds.waitForClient(context, client -> hearing(client).distanceTo(client.player.getEyePosition()) < 0.01,
                PATIENCE, () -> "tp:overlook_east inherits \"listener\": \"player\", and the client hears from "
                    + hearing(Minecraft.getInstance()) + " while the player's eyes are at "
                    + Minecraft.getInstance().player.getEyePosition() + ".");

            world.getServer().runCommand("bedrock camera @a set tp:overlook ease 1 linear pos 0.5 110 0.5");
            placed(context, LOWERED, 20, 45, "/camera @a set tp:overlook ease 1 linear pos 0.5 110 0.5, which"
                + " moves the preset and keeps its rotation");

            world.getServer().runCommand("bedrock camera @a set minecraft:free pos 0.5 100 0.5 rot 0 0");
            Worlds.waitForClient(context, client -> hearing(client).distanceTo(Worlds.camera(client).position()) < 0.01,
                PATIENCE, () -> "minecraft:free hears from the camera as Bedrock's presets do by default, and the"
                    + " client hears from " + hearing(Minecraft.getInstance()) + ".");

            script(context, world);
            kept(context, world);
            effects(context, world);
            afar(context, world);
        }
    }

    /**
     * A free camera draws the world without the player's night vision and blindness, as Mojang's camera
     * command introduction says, unless its preset states `player_effects` true. A camera tied to the
     * player draws them, and `player_effects` false takes them away from no camera. They are read off
     * the frame's lightmap and fog, each after a camera that draws the other way, so a check cannot
     * pass on a frame drawn before the camera changed.
     */
    private static void effects(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("effect give @a minecraft:night_vision infinite 0 true");
        world.getServer().runCommand("effect give @a minecraft:blindness infinite 0 true");
        Worlds.waitForClient(context, client -> client.player.getActiveEffects().size() == 2, PATIENCE,
            () -> "the player was given night vision and blindness, and the client never had both.");

        world.getServer().runCommand("bedrock camera @a set minecraft:free pos 0.5 100 0.5 rot 0 0");
        drawnThrough(context, false, "minecraft:free, which draws without the player's effects");
        world.getServer().runCommand("bedrock camera @a set tp:overlook");
        drawnThrough(context, true, "tp:overlook, which states \"player_effects\": true");
        world.getServer().runCommand("bedrock camera @a set minecraft:free pos 0.5 100 0.5 rot 0 0");
        drawnThrough(context, false, "minecraft:free again");
        world.getServer().runCommand("bedrock camera @a set tp:distant");
        drawnThrough(context, true, "tp:distant, whose \"player_effects\": false leaves tp:overlook's true");
        world.getServer().runCommand("bedrock camera @a set minecraft:free pos 0.5 100 0.5 rot 0 0");
        drawnThrough(context, false, "minecraft:free again");
        world.getServer().runCommand("bedrock camera @a set tp:shaded");
        drawnThrough(context, true, "tp:shaded, a third person camera stating \"player_effects\": false");
        world.getServer().runCommand("bedrock camera @a set minecraft:free pos 0.5 100 0.5 rot 0 0");
        drawnThrough(context, false, "minecraft:free again");
        world.getServer().runCommand("bedrock camera @a set minecraft:third_person");
        drawnThrough(context, true, "minecraft:third_person, which is tied to the player");
        Assert.that(context.computeOnClient(client -> client.player.hasEffect(
                net.minecraft.world.effect.MobEffects.BLINDNESS)),
            "the player's game tick still has the blindness a free camera leaves out of the frame.");

        world.getServer().runCommand("bedrock camera @a clear");
        world.getServer().runCommand("effect clear @a");
    }

    private static void drawnThrough(ClientGameTestContext context, boolean shown, String what) {
        Worlds.waitForClient(context, client -> {
            boolean night = Worlds.lightmap(client).nightVisionEffectIntensity > 0.5f;
            boolean blind = Worlds.fog(client).environmentalEnd < 10f;
            return night == shown && blind == shown;
        }, PATIENCE, () -> {
            Minecraft client = Minecraft.getInstance();
            return "Expected the frame under " + what + (shown ? " with" : " without") + " night vision and"
                + " blindness, and it was drawn with a night vision of "
                + Worlds.lightmap(client).nightVisionEffectIntensity + " and fog ending at "
                + Worlds.fog(client).environmentalEnd + ".";
        });
    }

    /**
     * A free camera a hundred blocks over the player still draws the player and the pig it leads, which
     * Java leaves undrawn past 64 blocks, whatever its preset states for `extend_player_rendering`. At
     * the test's render distance of 80 blocks the reach is three times 72 blocks, so a free camera 240
     * blocks up leaves them undrawn, and so does a fixed boom a hundred blocks up, as only a free camera
     * extends the drawing. The models are read from the frames the client drew.
     */
    private static void afar(ClientGameTestContext context, TestSingleplayerContext world) {
        Stage.build(context, world, "creative");
        world.getServer().runCommand("summon minecraft:pig 2.5 120 0.5 {NoAI:1b}");
        world.getServer().runOnServer(server -> {
            net.minecraft.server.level.ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            player.level().getEntitiesOfClass(net.minecraft.world.entity.animal.pig.Pig.class,
                player.getBoundingBox().inflate(8)).forEach(pig -> pig.setLeashedTo(player, true));
        });
        Worlds.waitForClient(context, client -> pig(client) != null
                && ((net.minecraft.world.entity.Leashable) pig(client)).getLeashHolder() == client.player,
            PATIENCE, () -> "a pig was summoned beside the player and leashed to it, and the client never had it so.");

        world.getServer().runCommand("bedrock camera @a set tp:overlook pos 0.5 220 0.5 rot 90 0");
        drawnFromAfar(context, client -> new Vec3(0.5, 220, 0.5), true, "tp:overlook a hundred blocks up");
        world.getServer().runCommand("effect give @a minecraft:blindness infinite 0 true");
        world.getServer().runCommand("bedrock camera @a set tp:overlook pos 0.5 219 0.5 rot 90 0");
        drawnFromAfar(context, client -> new Vec3(0.5, 219, 0.5), false,
            "tp:overlook a hundred blocks up with blindness, whose fog ends 5 blocks off");
        world.getServer().runCommand("effect clear @a");
        world.getServer().runCommand("bedrock camera @a set tp:distant pos 0.5 221 0.5 rot 90 0");
        drawnFromAfar(context, client -> new Vec3(0.5, 221, 0.5), true,
            "tp:distant, whose \"extend_player_rendering\": false Bedrock reads nowhere");
        world.getServer().runCommand("bedrock camera @a set minecraft:free pos 0.5 360 0.5 rot 90 0");
        drawnFromAfar(context, client -> new Vec3(0.5, 360, 0.5), false,
            "minecraft:free 240 blocks up, past three times 72 blocks");
        world.getServer().runCommand("bedrock camera @a set tp:aloft");
        drawnFromAfar(context, client -> Cameras.middle(client).add(0, 100, 0), false,
            "tp:aloft, a fixed boom, which extends no drawing");
        world.getServer().runCommand("bedrock camera @a clear");
        world.getServer().runCommand("kill @e[type=minecraft:pig]");
    }

    private static void drawnFromAfar(ClientGameTestContext context,
        java.util.function.Function<Minecraft, Vec3> camera, boolean drawn, String what) {
        Cameras.placed(context, camera, 90, 0, what);
        context.runOnClient(client -> {
            Submitted.watch(client.player);
            Submitted.watch(pig(client));
        });
        context.waitTicks(10);
        context.runOnClient(client -> {
            for (net.minecraft.world.entity.Entity entity : java.util.List.of(client.player, pig(client))) {
                boolean seen = !Submitted.watched(entity).models().isEmpty();
                Submitted.unwatch(entity);
                Assert.that(seen == drawn, "Expected " + entity.getType().getDescription().getString()
                    + (drawn ? " drawn" : " left undrawn") + " under " + what + ".");
            }
        });
    }

    private static net.minecraft.world.entity.Entity pig(Minecraft client) {
        for (net.minecraft.world.entity.Entity entity : client.level.entitiesForRendering()) {
            if (entity instanceof net.minecraft.world.entity.animal.pig.Pig) return entity;
        }
        return null;
    }

    /**
     * A position and a turn `/camera set` states are kept for that preset until `default`, even
     * through a `clear`, as Mojang's camera command introduction describes.
     */
    private static void kept(ClientGameTestContext context, TestSingleplayerContext world) {
        Vec3 stated = new Vec3(2.5, 115, 3.5);
        world.getServer().runCommand("bedrock camera @a set tp:overlook_east pos 2.5 115 3.5 rot 5 30");
        placed(context, stated, 5, 30, "/camera @a set tp:overlook_east pos 2.5 115 3.5 rot 5 30");

        world.getServer().runCommand("bedrock camera @a clear");
        Worlds.waitForClient(context,
            client -> Worlds.camera(client).position().distanceTo(client.player.getEyePosition()) < 0.01, PATIENCE,
            () -> "/camera @a clear gave the camera back to the player, and it stands at "
                + Worlds.camera(Minecraft.getInstance()).position() + ".");
        world.getServer().runCommand("bedrock camera @a set tp:overlook_east");
        placed(context, stated, 5, 30, "/camera @a set tp:overlook_east after a clear, which keeps the stated"
            + " position and turn");

        world.getServer().runCommand("bedrock camera @a set tp:overlook_east rot 15 60");
        placed(context, stated, 15, 60, "/camera @a set tp:overlook_east rot 15 60, which keeps the position");

        world.getServer().runCommand("bedrock camera @a set tp:overlook_east default");
        placed(context, EAST, 20, -90, "/camera @a set tp:overlook_east default");
        world.getServer().runCommand("bedrock camera @a set tp:overlook_east pos 2.5 115 3.5");
        world.getServer().runCommand("bedrock camera @a set tp:overlook");
        placed(context, OVERLOOK, 20, 45, "/camera @a set tp:overlook, whose position is kept apart from"
            + " tp:overlook_east's");
        world.getServer().runCommand("bedrock camera @a set tp:overlook_east");
        placed(context, new Vec3(2.5, 115, 3.5), 20, -90, "/camera @a set tp:overlook_east, which keeps the"
            + " position stated after the default and no turn");
        world.getServer().runCommand("bedrock camera @a clear");
    }

    /** `Camera.setCamera` and `Camera.setDefaultCamera` set the same presets, and `Camera.clear` ends them. */
    private static void script(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("bedrock execute as @a run scriptevent tp:camera");
        placed(context, EAST, 10, 180, "Camera.setCamera(\"tp:overlook_east\", { rotation: { x: 10, y: 180 } })");

        world.getServer().runCommand("bedrock execute as @a run scriptevent tp:camera_default");
        placed(context, OVERLOOK, 20, 45, "Camera.setDefaultCamera(\"tp:overlook\")");

        world.getServer().runCommand("bedrock execute as @a run scriptevent tp:camera_clear");
        Worlds.waitForClient(context,
            client -> Worlds.camera(client).position().distanceTo(client.player.getEyePosition()) < 0.01, PATIENCE,
            () -> "Camera.clear gave the camera back to the player, and it stands at "
                + Worlds.camera(Minecraft.getInstance()).position() + ".");
    }

    private static void placed(ClientGameTestContext context, Vec3 place, float pitch, float yaw, String what) {
        Worlds.waitForClient(context, client -> Worlds.camera(client).position().distanceTo(place) < TOLERANCE
                && Math.abs(Worlds.camera(client).xRot() - pitch) < 0.1
                && Math.abs(Mth.wrapDegrees(Worlds.camera(client).yRot() - yaw)) < 0.1, PATIENCE,
            () -> "Expected the camera under " + what + " at " + place + " with a pitch of " + pitch + " and a yaw of "
                + yaw + ", and it stands at " + Worlds.camera(Minecraft.getInstance()).position() + " with "
                + Worlds.camera(Minecraft.getInstance()).xRot() + " and "
                + Worlds.camera(Minecraft.getInstance()).yRot() + ".");
    }

    private static Vec3 hearing(Minecraft client) {
        return client.getSoundManager().getListenerTransform().position();
    }
}
