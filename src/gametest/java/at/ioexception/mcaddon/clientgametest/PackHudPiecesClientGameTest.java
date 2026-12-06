package at.ioexception.mcaddon.clientgametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import java.util.Map;
import java.util.function.ToLongFunction;

/**
 * The test add-on's `ui/hud_screen.json`, `ui/scoreboards.json` and `ui/hud_crosshair_overlay.json`
 * hide the hearts, the hotbar, the crosshair, the boss bars, the chat, the scoreboard sidebar and the
 * coordinates while the title is `tp_bare`, each through a binding laid over its definition or over a
 * key naming it by its path. Each piece is watched through what Java draws it with: a sprite, or the
 * overlay the display hands it to. Every piece is drawn before the title, none while it stands and
 * all again once the titles are cleared.
 */
public final class PackHudPiecesClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 200;
    private static final int WATCHED = 10;

    private static final Map<String, ToLongFunction<String>> PIECES = Map.of(
        "minecraft:hud/heart/container", Drawn::times,
        "minecraft:hud/hotbar", Drawn::times,
        "minecraft:hud/crosshair", Drawn::times,
        "boss_bar", Drawn::piece,
        "chat", Drawn::piece,
        "sidebar", Drawn::piece);

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            world.getServer().runCommand("gamemode survival @a");
            world.getServer().runCommand("bossbar add tp:pieces \"Pieces\"");
            world.getServer().runCommand("bossbar set tp:pieces players @a");
            world.getServer().runCommand("scoreboard objectives add tp_pieces dummy");
            world.getServer().runCommand("scoreboard objectives setdisplay sidebar tp_pieces");
            world.getServer().runCommand("bedrock gamerule showcoordinates true");

            PIECES.keySet().forEach(piece -> drawn(context, piece, "before the title"));
            position(context, true, "before the title");

            world.getServer().runCommand("title @a title tp_bare");
            context.waitTicks(2);
            PIECES.keySet().forEach(piece -> undrawn(context, piece));
            position(context, false, "while the title is tp_bare");

            world.getServer().runCommand("title @a clear");
            PIECES.keySet().forEach(piece -> drawn(context, piece, "once the titles were cleared"));
            position(context, true, "once the titles were cleared");

            world.getServer().runCommand("bedrock gamerule showcoordinates false");
            world.getServer().runCommand("bossbar remove tp:pieces");
            world.getServer().runCommand("scoreboard objectives remove tp_pieces");
        }
    }

    private static void drawn(ClientGameTestContext context, String piece, String when) {
        long before = context.computeOnClient(client -> PIECES.get(piece).applyAsLong(piece));
        Worlds.waitForClient(context, client -> PIECES.get(piece).applyAsLong(piece) > before, PATIENCE,
            () -> "Expected " + piece + " to be drawn " + when + ", and it was not.");
    }

    private static void undrawn(ClientGameTestContext context, String piece) {
        long hidden = context.computeOnClient(client -> PIECES.get(piece).applyAsLong(piece));
        context.waitTicks(WATCHED);
        long since = context.computeOnClient(client -> PIECES.get(piece).applyAsLong(piece)) - hidden;
        Assert.that(since == 0, "Expected " + piece + " to be drawn no more while the title is tp_bare, and it was"
            + " drawn " + since + " more times.");
    }

    private static void position(ClientGameTestContext context, boolean shown, String when) {
        context.runOnClient(client -> Drawn.clearTexts());
        context.waitTicks(WATCHED);
        boolean drew = context.computeOnClient(client -> Drawn.drewText("Position: "));
        Assert.that(drew == shown, "Expected the coordinates " + (shown ? "drawn " : "not drawn ") + when + ".");
    }
}
