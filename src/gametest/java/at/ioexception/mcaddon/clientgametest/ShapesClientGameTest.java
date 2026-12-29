package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.shape.ShownText;
import at.ioexception.mcaddon.client.render.PlayerShapes;
import at.ioexception.mcaddon.client.render.Submitted;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.minecraft.client.gui.Font;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.List;

/**
 * The text primitives a pack's script adds reach the players they are for and are drawn there.
 *
 * The test pack's `tp:shapes add` puts up a red label on a blue plate for the client alone, one for
 * the {@link Bystander} alone, one that lasts a second and one riding on the client's head. The
 * client has to hold its own two and the brief one and never the bystander's, which goes to the
 * bystander's queue instead; the frame has to carry the label where the script put it, in its
 * colour, on its plate and tested against depth, and the worn label over the player's head. Then
 * the brief one runs out, `text` rewrites and moves the first, `remove` takes it away and `clear`
 * takes the rest, each of which the client has to follow. A label both shown to and hidden from the
 * client, and one shown to nobody by default, reach neither player, and two lines with a gap of four
 * font pixels are drawn that much further apart than two lines with none.
 */
public final class ShapesClientGameTest implements FabricClientGameTest {
    private static final String MINE = "tp shape mine";
    private static final String THEIRS = "tp shape theirs";
    private static final String BRIEF = "tp shape brief";
    private static final String WORN = "tp shape worn";
    private static final String CHANGED = "tp shape changed";
    private static final String SPACED = "tp spaced one\ntp spaced two";
    private static final List<String> UNSEEN = List.of("tp shape hidden", "tp shape quiet");
    private static final double SPACED_LINES = (9 + 4) * 0.025;
    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;
    private static final int PATIENCE = 100;
    private static final double TOLERANCE = 0.05;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestDedicatedServerContext server = Worlds.server(context);
            var connection = server.connect()) {
            Worlds.waitForChunks(connection);
            String player = server.computeOnServer(minecraft -> client(minecraft).getName().getString());
            Bystander bystander = server.computeOnServer(Bystander::join);
            Vec3 feet = server.computeOnServer(minecraft -> client(minecraft).position());

            server.runCommand("bedrock execute as " + player + " run scriptevent tp:shapes add");
            waitForHeld(context, List.of(MINE, WORN, BRIEF, SPACED), "the client's own shapes");
            Assert.that(!held(context).contains(THEIRS), "Expected the bystander's shape to stay off the client.");
            Assert.that(UNSEEN.stream().noneMatch(held(context)::contains),
                () -> "Expected the hidden and the quiet shapes off the client and found " + held(context) + ".");
            answers(server);
            sentToBystander(server, bystander);
            drawn(context, feet);

            Worlds.waitForClient(context, client -> !names().contains(BRIEF), PATIENCE,
                () -> "Expected the one second shape to run out and found " + names() + ".");

            server.runCommand("bedrock execute as " + player + " run scriptevent tp:shapes text");
            waitForHeld(context, List.of(CHANGED, WORN), "the rewritten shape");
            Vec3 moved = context.computeOnClient(client -> PlayerShapes.held().stream()
                .filter(shape -> shape.text().getString().equals(CHANGED)).findFirst().orElseThrow().location());
            Assert.near(moved.distanceTo(feet.add(0, 3, 3)), 0, TOLERANCE, "the moved shape's distance from where "
                + "setLocation put it");

            server.runCommand("bedrock execute as " + player + " run scriptevent tp:shapes remove");
            Worlds.waitForClient(context, client -> names().equals(List.of(WORN)), PATIENCE,
                () -> "Expected only the worn shape after remove and found " + names() + ".");

            server.runCommand("bedrock execute as " + player + " run scriptevent tp:shapes clear");
            Worlds.waitForClient(context, client -> PlayerShapes.held().isEmpty(), PATIENCE,
                () -> "Expected no shapes after removeAll and found " + names() + ".");
            Assert.that(context.computeOnClient(client -> Submitted.shapes().texts().isEmpty()),
                "Expected nothing drawn once every shape was removed.");
        }
    }

    /** What the manager answered, which the script wrote down as tags. */
    private static void answers(TestDedicatedServerContext server) {
        List<String> tags = server.computeOnServer(minecraft -> client(minecraft).entityTags().stream()
            .filter(tag -> tag.startsWith("tp:shapes_")).sorted().toList());
        for (String wanted : List.of("tp:shapes_max_1000", "tp:shapes_brief_total_1", "tp:shapes_listed_7",
            "tp:shapes_again_PrimitiveShapeError", "tp:shapes_scale_PropertyOutOfBoundsError")) {
            Assert.that(tags.contains(wanted), () -> "Expected the tag " + wanted + " and found " + tags + ".");
        }
    }

    private static void sentToBystander(TestDedicatedServerContext server, Bystander bystander) {
        List<String> bodies = server.computeOnServer(minecraft -> bystander.sent(ShownText.KIND).stream()
            .map(payload -> (String) Bystander.field(payload, "body")).toList());
        Assert.that(!bodies.isEmpty() && bodies.getLast().contains(THEIRS),
            () -> "Expected the bystander to be sent its own shape and found " + bodies + ".");
        Assert.that(bodies.stream().noneMatch(body -> body.contains(MINE)),
            () -> "Expected the client's shape to stay off the bystander and found " + bodies + ".");
        Assert.that(bodies.stream().noneMatch(body -> UNSEEN.stream().anyMatch(body::contains)),
            () -> "Expected the hidden and the quiet shapes off the bystander and found " + bodies + ".");
    }

    private static void drawn(ClientGameTestContext context, Vec3 feet) {
        record Frame(Submitted submitted, Vec3 camera, Vec3 player) {
        }
        Frame frame = context.computeOnClient(client -> new Frame(Submitted.shapes(), PlatformRender.cameraPosition(),
            client.player.position()));

        Submitted.Text mine = text(frame.submitted(), MINE);
        Assert.that(mine.colour() == RED, () -> "Expected the label drawn red and found "
            + Integer.toHexString(mine.colour()) + ".");
        Assert.that(mine.mode() == Font.DisplayMode.POLYGON_OFFSET,
            () -> "Expected a depth tested label drawn against depth and found " + mine.mode() + ".");
        Assert.that(frame.submitted().plates().contains(BLUE), () -> "Expected a blue plate and found "
            + frame.submitted().plates().stream().map(Integer::toHexString).toList() + ".");
        near(mine.position(), feet.add(0, 2, 3).subtract(frame.camera()), "the label");

        Submitted.Text worn = text(frame.submitted(), WORN);
        Assert.that(worn.mode() == Font.DisplayMode.SEE_THROUGH,
            () -> "Expected a label with no depth test drawn through everything and found " + worn.mode() + ".");
        near(worn.position(), frame.player().add(0, 2.5, 0).subtract(frame.camera()), "the worn label");

        Assert.that(frame.submitted().texts().stream().noneMatch(text -> text.text().equals(THEIRS)),
            "Expected the bystander's label left out of the client's frame.");

        float first = text(frame.submitted(), "tp spaced one").lineStart().y();
        float second = text(frame.submitted(), "tp spaced two").lineStart().y();
        Assert.near(first - second, SPACED_LINES, 0.005, "the height between two lines four font pixels apart");
    }

    private static Submitted.Text text(Submitted submitted, String wanted) {
        return submitted.texts().stream().filter(text -> text.text().equals(wanted)).findFirst()
            .orElseThrow(() -> new AssertionError("Expected " + wanted + " drawn and found "
                + submitted.texts().stream().map(Submitted.Text::text).toList() + "."));
    }

    private static void near(Vector3f found, Vec3 wanted, String what) {
        Assert.near(new Vec3(found.x(), found.y(), found.z()).distanceTo(wanted), 0, TOLERANCE,
            what + "'s distance from where the script put it");
    }

    private static void waitForHeld(ClientGameTestContext context, List<String> wanted, String what) {
        Worlds.waitForClient(context, client -> names().containsAll(wanted), PATIENCE,
            () -> "Expected the client to hold " + what + " " + wanted + " and found " + names() + ".");
    }

    private static List<String> held(ClientGameTestContext context) {
        return context.computeOnClient(client -> names());
    }

    /** The text of every shape the client holds. Read on the client thread. */
    private static List<String> names() {
        return PlayerShapes.held().stream().map(shape -> shape.text().getString()).toList();
    }

    private static ServerPlayer client(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0);
    }
}
