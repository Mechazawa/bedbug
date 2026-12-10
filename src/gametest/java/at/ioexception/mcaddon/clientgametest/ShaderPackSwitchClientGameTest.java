package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.integration.IrisIntegration;
import at.ioexception.mcaddon.client.render.GraphicsMode;
import at.ioexception.mcaddon.client.render.ShadowQuality;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.screen.AddonOptionsScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.language.I18n;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Choosing Vibrant Visuals has Iris draw with Bedbug Vibrant: at once where Iris draws with no pack,
 * after asking where it draws with another, and Classic puts back what Iris drew with before. The
 * options screen offers the same switch while another pack draws, and greys out what needs it until
 * then. The other pack is an empty one this test writes into the shader packs folder.
 */
public final class ShaderPackSwitchClientGameTest implements FabricClientGameTest {
    private static final String OTHER = "Bedbug Test Plain";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        Optional<String> previousPack = context.computeOnClient(client -> IrisIntegration.chosenPack());
        boolean previouslyEnabled = context.computeOnClient(client -> IrisIntegration.shadersEnabled());
        Path saved = FabricLoader.getInstance().getConfigDir().resolve("mcaddon-shader-pack.txt");
        writeOtherPack(context);
        context.setScreen(() -> new TitleScreen());
        try {
            choose(context, Optional.empty(), false);
            mode(context, GraphicsMode.CLASSIC);
            mode(context, GraphicsMode.VIBRANT_VISUALS);
            Assert.that(chosen(context),
                "Choosing Vibrant Visuals with no shader pack left Iris without Bedbug Vibrant.");
            mode(context, GraphicsMode.CLASSIC);
            Assert.that(!context.computeOnClient(client -> IrisIntegration.shadersEnabled()),
                "Classic did not put back Iris drawing with no shader pack.");

            choose(context, Optional.of(OTHER), true);
            mode(context, GraphicsMode.VIBRANT_VISUALS);
            Assert.that(context.computeOnClient(client -> Worlds.screen(client) instanceof ConfirmScreen),
                "Choosing Vibrant Visuals while Iris draws with another pack asked nothing.");
            press(context, I18n.get("mcaddon.shaderPack.switch.no"));
            Assert.that(!chosen(context) && pack(context).equals(Optional.of(OTHER)),
                "Keep did not leave Iris drawing with the other pack.");
            mode(context, GraphicsMode.CLASSIC);
            mode(context, GraphicsMode.VIBRANT_VISUALS);
            press(context, I18n.get("mcaddon.shaderPack.switch.yes"));
            Assert.that(chosen(context), "Switch did not have Iris draw with Bedbug Vibrant.");
            mode(context, GraphicsMode.CLASSIC);
            Assert.that(pack(context).equals(Optional.of(OTHER))
                    && context.computeOnClient(client -> IrisIntegration.shadersEnabled()),
                "Classic did not put back the pack Iris drew with before the switch.");

            context.runOnClient(client -> GraphicsMode.OPTION.set(GraphicsMode.VIBRANT_VISUALS));
            press(context, I18n.get("mcaddon.shaderPack.switch.no"));
            context.setScreen(() -> new AddonOptionsScreen(new TitleScreen()));
            Assert.that(!shadowQualityButton(context).active,
                "Shadow Quality is not greyed out while Iris draws with another pack.");
            press(context, I18n.get(VibrantOptions.USE_PACK));
            Assert.that(chosen(context), "Use Bedbug Vibrant did not have Iris draw with Bedbug Vibrant.");
            Assert.that(shadowQualityButton(context).active,
                "Shadow Quality is still greyed out once Iris draws with Bedbug Vibrant.");
        } finally {
            context.runOnClient(client -> GraphicsMode.OPTION.set(GraphicsMode.VIBRANT_VISUALS));
            context.setScreen(() -> new TitleScreen());
            choose(context, previousPack, previouslyEnabled);
            try {
                Files.deleteIfExists(saved);
            } catch (IOException failed) {
                throw new UncheckedIOException(failed);
            }
        }
    }

    private static void writeOtherPack(ClientGameTestContext context) {
        Path properties = context.computeOnClient(client -> client.gameDirectory.toPath())
            .resolve("shaderpacks").resolve(OTHER).resolve("shaders").resolve("shaders.properties");
        try {
            Files.createDirectories(properties.getParent());
            Files.writeString(properties, "# Draws as Java does.\n");
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    private static void choose(ClientGameTestContext context, Optional<String> pack, boolean enabled) {
        context.runOnClient(client -> IrisIntegration.choose(pack, enabled));
        context.waitTicks(2);
    }

    private static void mode(ClientGameTestContext context, GraphicsMode mode) {
        context.runOnClient(client -> GraphicsMode.OPTION.set(mode));
        context.waitTicks(2);
    }

    private static boolean chosen(ClientGameTestContext context) {
        return context.computeOnClient(client -> VibrantPack.chosen());
    }

    private static Optional<String> pack(ClientGameTestContext context) {
        return context.computeOnClient(client -> IrisIntegration.chosenPack());
    }

    private static AbstractWidget shadowQualityButton(ClientGameTestContext context) {
        String label = context.computeOnClient(client -> I18n.get(ShadowQuality.KEY)) + ": ";
        return context.computeOnClient(client -> widgets(Worlds.screen(client))
            .filter(widget -> widget.getMessage().getString().startsWith(label))
            .findFirst()
            .orElseThrow(() -> new AssertionError("The options screen has no Shadow Quality button.")));
    }

    private static void press(ClientGameTestContext context, String label) {
        context.runOnClient(client -> widgets(Worlds.screen(client))
            .filter(widget -> widget.getMessage().getString().equals(label))
            .map(AbstractButton.class::cast)
            .findFirst()
            .orElseThrow(() -> new AssertionError("No button is labelled " + label))
            .onPress(new MouseButtonInfo(0, 0)));
        context.waitTicks(2);
    }

    private static Stream<AbstractWidget> widgets(Object parent) {
        Stream<AbstractWidget> own = parent instanceof AbstractWidget widget ? Stream.of(widget) : Stream.empty();
        Stream<AbstractWidget> inner = parent instanceof ContainerEventHandler container
            ? container.children().stream().flatMap(ShaderPackSwitchClientGameTest::widgets) : Stream.empty();
        return Stream.concat(own, inner);
    }
}
