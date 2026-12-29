package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.screen.AddonFormScreen;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Talking to an NPC a scene has been given, from the use key to the commands its button runs.
 *
 * `dialogue/keeper.json`'s `tp:greeting` is headed "The Ember Keeper" and offers two buttons. Its
 * opening commands set the reader's `tp.dialogue` score to one, "Feed it" adds a hundred and its
 * closing commands add ten, each naming the reader as `@initiator`, so a reader who opens the scene
 * and feeds the ember ends on 111.
 *
 * The screen draws the NPC in a portrait box beside its words, as Bedrock's NPC screen does. A
 * `tp:mite`, 1.08 blocks wide and 0.68 tall, then speaks `tp:farewell`, and the column of pixels just
 * inside each side of its portrait has to stay the box's own grey: a mob sized by its height alone
 * runs over both sides.
 *
 * The NPC is a `tp:brute` without AI, which stays where it is summoned. A wisp does not: its
 * `minecraft:teleport` runs every two to four seconds whatever `NoAI` says, and a jump whose target
 * lies inside the stage's floor falls through to the ground far below, out of the player's reach.
 */
public final class DialogueClientGameTest implements FabricClientGameTest {
    private static final Vec3 NPC = new Vec3(0.5, Stage.FLOOR + 1, 2.5);
    /** The grey a portrait box is filled with, which `AddonFormScreen` paints. */
    private static final int PORTRAIT_GREY = 0x444444;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "survival");
            world.getServer().runCommand("scoreboard objectives add tp.dialogue dummy");
            world.getServer().runCommand("summon tp:brute " + NPC.x + " " + NPC.y + " " + NPC.z + " {NoAI:1b}");
            Entities.waitForClient(context, "tp:brute");
            world.getServer().runCommand("bedrock dialogue change @e[type=tp:brute] tp:greeting");

            Stage.lookAt(context, NPC.add(0, 0.3, 0));
            context.waitFor(client -> client.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof AddonEntity);
            context.getInput().pressKey(options -> options.keyUse);
            context.waitForScreen(AddonFormScreen.class);
            long drawnBefore = Drawn.entities();
            context.waitTicks(3);
            Assert.that(Drawn.entities() > drawnBefore, "Expected the scene's speaker drawn in its portrait box.");

            String title = context.computeOnClient(client -> PlatformClient.currentScreen().getTitle().getString());
            Assert.that(title.equals("The Ember Keeper"), "Expected the scene's screen to carry the name it gives its"
                + " NPC and it carries \"" + title + "\".");
            List<String> shown = context.computeOnClient(client -> PlatformClient.currentScreen().children().stream()
                .filter(AbstractWidget.class::isInstance)
                .map(widget -> ((AbstractWidget) widget).getMessage().getString())
                .toList());
            Assert.that(shown.contains("Feed it") && shown.contains("Walk away"), "Expected the scene's two buttons"
                + " on its screen and it shows " + shown + ".");
            int opened = world.getServer().computeOnServer(DialogueClientGameTest::score);
            Assert.that(opened == 1, "Expected the scene's opening command to set the reader's score to 1 and it is "
                + opened + ".");

            context.clickScreenButton("Feed it");
            context.waitForScreen(null);
            Worlds.waitForServer(context, world.getServer(), server -> score(server) == 111, 40, server ->
                "Expected \"Feed it\" to add 100 and the scene's closing to add 10, leaving the reader on 111, and the"
                    + " score is " + score(server) + ".");

            world.getServer().runCommand("summon tp:mite " + NPC.x + " " + NPC.y + " " + (NPC.z + 2) + " {NoAI:1b}");
            Entities.waitForClient(context, "tp:mite");
            world.getServer().runCommand("bedrock execute as @p run dialogue open @e[type=tp:mite,c=1] @s tp:farewell");
            context.waitForScreen(AddonFormScreen.class);
            context.waitTicks(3);
            List<String> spilled = spilled(context);
            Assert.that(spilled.isEmpty(), () -> "Expected the wide mite inside its portrait box and it covers the"
                + " box's grey at " + spilled + ".");
        }
    }

    /**
     * The pixels of the column just inside each side of the open screen's portrait box that are not the
     * box's grey, as x,y in the frame.
     */
    private static List<String> spilled(ClientGameTestContext context) {
        ScreenRectangle box = context.computeOnClient(client -> ((AddonFormScreen) PlatformClient.currentScreen())
            .portrait());
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        List<String> spilled = new ArrayList<>();
        AtomicBoolean read = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(PlatformRender.mainRenderTarget(client), image -> {
            try (image) {
                for (int x : new int[] {(box.left() + 1) * scale, (box.right() - 1) * scale - 1}) {
                    for (int y = (box.top() + 1) * scale; y < (box.bottom() - 1) * scale; y++) {
                        if ((image.getPixel(x, y) & 0xFFFFFF) != (PORTRAIT_GREY & 0xFFFFFF)) spilled.add(x + "," + y);
                    }
                }
            }
            read.set(true);
        }));
        context.waitFor(client -> read.get());
        return spilled;
    }

    private static int score(MinecraftServer server) {
        Scoreboard board = server.getScoreboard();
        Objective objective = board.getObjective("tp.dialogue");
        ReadOnlyScoreInfo score = objective == null ? null
            : board.getPlayerScoreInfo(Stage.player(server), objective);
        return score == null ? -1 : score.value();
    }
}
