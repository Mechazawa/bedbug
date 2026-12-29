package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.hud.HudElement;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.platform.PlatformClient;
import at.ioexception.mcaddon.server.PlayerHuds;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;

/**
 * `/hud` hides pieces of the heads-up display on the clients of the players it names and nobody
 * else's, and `reset` draws them again.
 *
 * Each piece is watched through the sprite Java draws it with, so a hidden piece is one whose sprite
 * stops being drawn while the rest of the display goes on being drawn around it. The client is the
 * dedicated server's first player and a {@link Bystander} its second: the bystander's display is
 * hidden first and has to leave the client's alone, and nothing the client is told reaches the
 * bystander. The paper doll, which this mod draws, is watched through the mob the display draws. The
 * script's `ScreenDisplay.setHudVisibility` changes the same set as the command, and a piece no Java
 * client draws is refused the way a function line naming it is.
 */
public final class HudClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;

    /** How many ticks a piece is watched for being drawn, or for not being drawn. */
    private static final int WATCHED = 10;

    /** How long the paper doll stays once the player stops doing what it is drawn for, and a little more. */
    private static final int LINGER = 20;

    /** The sprite each piece is drawn with, which a survival player with an effect on sees every frame. */
    private static final Map<HudElement, String> SPRITES = Map.of(
        HudElement.CROSSHAIR, "minecraft:hud/crosshair",
        HudElement.HOTBAR, "minecraft:hud/hotbar",
        HudElement.HEALTH, "minecraft:hud/heart/container",
        HudElement.HUNGER, "minecraft:hud/food_empty",
        HudElement.PROGRESS_BAR, "minecraft:hud/experience_bar_background",
        HudElement.STATUS_EFFECTS, "minecraft:hud/effect_background");

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestDedicatedServerContext server = Worlds.server(context);
            var connection = server.connect()) {
            Worlds.waitForChunks(connection);
            String player = server.computeOnServer(minecraft -> client(minecraft).getName().getString());
            server.runCommand("gamemode survival " + player);
            server.runCommand("effect give " + player + " minecraft:speed infinite");
            SPRITES.forEach((element, sprite) -> drawn(context, sprite, element + " before anything was hidden"));
            Bystander bystander = server.computeOnServer(Bystander::join);

            theBystandersAlone(context, server, bystander);
            SPRITES.keySet().forEach(element -> oneAtATime(context, server, player, element));
            everything(context, server, player);
            refused(server, player);
            paperDoll(context, server, player);
            fromTheScript(context, server, player);

            int sent = server.computeOnServer(minecraft -> bystander.sent(PlayerHuds.KIND).size());
            Assert.that(sent == 1, "Expected nothing the client's display was told to reach " + Bystander.NAME
                + " beside its own one message, and found " + sent + ".");
        }
    }

    /** The bystander's whole display is hidden, which reaches its queue and leaves the client drawing. */
    private static void theBystandersAlone(ClientGameTestContext context, TestServerContext server,
        Bystander bystander) {
        server.runCommand("bedrock hud " + Bystander.NAME + " hide");
        Worlds.waitForServer(context, server, minecraft -> !bystander.sent(PlayerHuds.KIND).isEmpty(), PATIENCE,
            "Expected /hud hide for " + Bystander.NAME + " to send it a message, and none was sent.");
        int hidden = Integer.parseInt((String) Bystander.field(
            server.computeOnServer(minecraft -> bystander.sent(PlayerHuds.KIND).get(0)), "body"));
        Assert.that(HudElement.fromBits(hidden).containsAll(Arrays.asList(HudElement.values())),
            "Expected /hud hide with no element to hide every piece of " + Bystander.NAME + "'s display and it"
                + " hid " + HudElement.fromBits(hidden) + ".");

        SPRITES.forEach((element, sprite) -> drawn(context, sprite, element + " with only " + Bystander.NAME
            + "'s display hidden"));
        Assert.that(context.computeOnClient(client -> Arrays.stream(HudElement.values())
                .noneMatch(ClientSession.current().hud::hides)),
            "Expected the client to hide nothing while only " + Bystander.NAME + "'s display was hidden.");
    }

    private static void oneAtATime(ClientGameTestContext context, TestServerContext server, String player,
        HudElement element) {
        server.runCommand("bedrock hud " + player + " hide " + element.bedrockName());
        Worlds.waitForClient(context, client -> ClientSession.current().hud.hides(element), PATIENCE,
            () -> "Expected /hud hide " + element.bedrockName() + " to reach the client.");
        notDrawn(context, element);
        SPRITES.forEach((other, sprite) -> {
            if (other != element) drawn(context, sprite, other + " while only " + element + " was hidden");
        });

        server.runCommand("bedrock hud " + player + " reset " + element.bedrockName());
        Worlds.waitForClient(context, client -> !ClientSession.current().hud.hides(element), PATIENCE,
            () -> "Expected /hud reset " + element.bedrockName() + " to reach the client.");
        drawn(context, SPRITES.get(element), element + " once it was reset");
    }

    /** `all` hides every piece a Java client draws, and `reset` with no element draws them all again. */
    private static void everything(ClientGameTestContext context, TestServerContext server, String player) {
        server.runCommand("bedrock hud " + player + " hide all");
        Worlds.waitForClient(context, client -> Arrays.stream(HudElement.values())
                .filter(HudElement::drawnByJava).allMatch(ClientSession.current().hud::hides), PATIENCE,
            () -> "Expected /hud hide all to hide every piece a Java client draws.");
        SPRITES.keySet().forEach(element -> undrawn(context, element));

        server.runCommand("bedrock hud " + player + " reset");
        Worlds.waitForClient(context, client -> Arrays.stream(HudElement.values())
                .noneMatch(ClientSession.current().hud::hides), PATIENCE,
            () -> "Expected /hud reset with no element to draw every piece again.");
        SPRITES.forEach((element, sprite) -> drawn(context, sprite, element + " once everything was reset"));
    }

    private static void refused(TestServerContext server, String player) {
        String said = Worlds.said(server, "bedrock hud " + player + " hide touch_controls");
        Assert.that(said.contains("hud touch_controls, which Java has no form of"),
            "Expected /hud hide touch_controls to be refused as a piece Java has no form of, and the command said: "
                + said);
    }

    /**
     * The paper doll is not drawn while its option is off, which it is in a game that never turned it
     * on. Once the video settings' paper doll button turns it on, which the screen saves to
     * `options.txt`, it is drawn while the player rides and for a moment after, and not while they
     * stand. `/hud` hides it while the hotbar goes on being drawn, and `reset` draws it again. The
     * button turns it off again.
     */
    private static void paperDoll(ClientGameTestContext context, TestServerContext server, String player) {
        dollUndrawn(context, "while " + player + " stood still");

        server.runCommand("execute at " + player + " run summon minecraft:oak_boat ~ ~ ~ {Tags:[\"mcaddon_doll\"]}");
        server.runCommand("ride " + player + " mount @e[tag=mcaddon_doll,limit=1]");
        context.waitTicks(LINGER);
        dollUndrawn(context, "while " + player + " rode a boat with the paper doll option as the game started");
        pressPaperDollOption(context, true);
        dollDrawn(context, "while " + player + " rode a boat");

        server.runCommand("bedrock hud " + player + " hide paperdoll");
        Worlds.waitForClient(context, client -> ClientSession.current().hud.hides(HudElement.PAPERDOLL), PATIENCE,
            () -> "Expected /hud hide paperdoll to reach the client.");
        String hotbar = SPRITES.get(HudElement.HOTBAR);
        long beside = context.computeOnClient(client -> Drawn.times(hotbar));
        dollUndrawn(context, "once /hud hid it");
        Assert.that(context.computeOnClient(client -> Drawn.times(hotbar)) > beside,
            "Expected the hotbar to go on being drawn while the paper doll was hidden.");

        server.runCommand("bedrock hud " + player + " reset paperdoll");
        Worlds.waitForClient(context, client -> !ClientSession.current().hud.hides(HudElement.PAPERDOLL), PATIENCE,
            () -> "Expected /hud reset paperdoll to reach the client.");
        dollDrawn(context, "once /hud reset it");

        server.runCommand("ride " + player + " dismount");
        server.runCommand("kill @e[tag=mcaddon_doll]");
        context.waitTicks(LINGER);
        dollUndrawn(context, "once " + player + " had left the boat");

        pressPaperDollOption(context, false);
        server.runCommand("execute at " + player + " run summon minecraft:oak_boat ~ ~ ~ {Tags:[\"mcaddon_doll\"]}");
        server.runCommand("ride " + player + " mount @e[tag=mcaddon_doll,limit=1]");
        context.waitTicks(LINGER);
        dollUndrawn(context, "while " + player + " rode a boat once the paper doll option was turned off");
        server.runCommand("ride " + player + " dismount");
        server.runCommand("kill @e[tag=mcaddon_doll]");
    }

    /** Presses the paper doll's button in the video settings and closes them, which saves the options. */
    private static void pressPaperDollOption(ClientGameTestContext context, boolean to) {
        context.runOnClient(client -> PlatformClient.setScreen(new VideoSettingsScreen(null, client, client.options)));
        context.runOnClient(client -> PlatformClient.currentScreen().children().stream()
            .filter(OptionsList.class::isInstance).map(OptionsList.class::cast).findFirst()
            .map(list -> (AbstractButton) list.findOption(PaperDoll.OPTION))
            .orElseThrow(() -> new AssertionError("Expected the video settings to list the paper doll option."))
            .onPress(new MouseButtonInfo(0, 0)));
        context.runOnClient(client -> PlatformClient.setScreen(null));
        Assert.that(context.computeOnClient(client -> PaperDoll.OPTION.get()) == to,
            "Expected the paper doll button to turn the option " + (to ? "on" : "off") + ".");
        String saved = context.computeOnClient(HudClientGameTest::savedOptions);
        Assert.that(saved.contains("mcaddon.paperDoll:" + to),
            "Expected options.txt to keep the paper doll option as " + to + ".");
    }

    private static String savedOptions(Minecraft client) {
        try {
            return Files.readString(client.gameDirectory.toPath().resolve("options.txt"));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void dollDrawn(ClientGameTestContext context, String what) {
        long before = context.computeOnClient(client -> Drawn.entities());
        Worlds.waitForClient(context, client -> Drawn.entities() > before, PATIENCE,
            () -> "Expected the paper doll to be drawn " + what + ", and it was not.");
    }

    private static void dollUndrawn(ClientGameTestContext context, String what) {
        context.waitTicks(2);
        long before = context.computeOnClient(client -> Drawn.entities());
        context.waitTicks(WATCHED);
        long since = context.computeOnClient(client -> Drawn.entities()) - before;
        Assert.that(since == 0, "Expected the paper doll to be drawn no more " + what + ", and it was drawn "
            + since + " more times.");
    }

    /** The script hides the hotbar, reads that back, and resets every piece through the same set. */
    private static void fromTheScript(ClientGameTestContext context, TestServerContext server, String player) {
        server.runCommand("bedrock execute as " + player + " run scriptevent tp:hud_hide");
        Worlds.waitForClient(context, client -> ClientSession.current().hud.hides(HudElement.HOTBAR), PATIENCE,
            () -> "Expected the script's setHudVisibility to hide the client's hotbar.");
        notDrawn(context, HudElement.HOTBAR);
        Worlds.waitForServer(context, server, minecraft -> client(minecraft).entityTags()
                .contains("tp:hud_hotbar_hidden"), PATIENCE,
            minecraft -> "Expected the script to read the hotbar back as hidden, and " + player + " carries "
                + client(minecraft).entityTags() + ".");

        server.runCommand("bedrock execute as " + player + " run scriptevent tp:hud_reset");
        Worlds.waitForClient(context, client -> !ClientSession.current().hud.hides(HudElement.HOTBAR), PATIENCE,
            () -> "Expected the script's resetHudElementsVisibility to draw the client's hotbar again.");
        drawn(context, SPRITES.get(HudElement.HOTBAR), "the hotbar once the script reset the display");
        Worlds.waitForServer(context, server, minecraft -> client(minecraft).entityTags()
                .contains("tp:hud_all_drawn"), PATIENCE,
            minecraft -> "Expected the script to read back no hidden piece, and " + player + " carries "
                + client(minecraft).entityTags() + ".");
    }

    private static void drawn(ClientGameTestContext context, String sprite, String what) {
        long before = context.computeOnClient(client -> Drawn.times(sprite));
        Worlds.waitForClient(context, client -> Drawn.times(sprite) > before, PATIENCE,
            () -> "Expected " + sprite + " to be drawn for " + what + ", and it was not.");
    }

    /** The piece's sprite is drawn no more, while another piece goes on being drawn beside it. */
    private static void notDrawn(ClientGameTestContext context, HudElement element) {
        String witness = SPRITES.get(element == HudElement.CROSSHAIR ? HudElement.HEALTH : HudElement.CROSSHAIR);
        long beside = context.computeOnClient(client -> Drawn.times(witness));
        undrawn(context, element);
        Assert.that(context.computeOnClient(client -> Drawn.times(witness)) > beside,
            "Expected " + witness + " to go on being drawn while " + element + " was hidden.");
    }

    private static void undrawn(ClientGameTestContext context, HudElement element) {
        String sprite = SPRITES.get(element);
        context.waitTicks(2);
        long hidden = context.computeOnClient(client -> Drawn.times(sprite));
        context.waitTicks(WATCHED);
        long since = context.computeOnClient(client -> Drawn.times(sprite)) - hidden;
        Assert.that(since == 0, "Expected " + element + " to be drawn no more once hidden, and " + sprite
            + " was drawn " + since + " more times.");
    }

    /** The first player, which is the test client: the bystander joins after it. */
    private static ServerPlayer client(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0);
    }
}
