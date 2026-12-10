package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.integration.SodiumIntegration;
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.ShadowTexels;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.caffeinemc.mods.sodium.client.config.ConfigManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.stream.Stream;

/**
 * The paper doll and colour grading options are reachable from Mod Menu's config screen and from
 * Sodium's video settings, which replace Java's Video Settings screen.
 *
 * The Mod Menu screen is built from the factory Mod Menu itself finds through the `modmenu`
 * entrypoint of this mod, and its buttons are found by label and pressed. Sodium's own option
 * registry is asked for both options and for the value each one is bound to.
 */
public final class SettingsClientGameTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        modMenu(context);
        // Sodium has no 26.4 build, so a 26.4 run carries none to ask.
        //? if <26.4 {
        sodium(context);
        //?}
    }

    private static void modMenu(ClientGameTestContext context) {
        var factory = FabricLoader.getInstance().getEntrypointContainers("modmenu", ModMenuApi.class).stream()
            .filter(container -> container.getProvider().getMetadata().getId().equals("mcaddon"))
            .map(container -> container.getEntrypoint().getModConfigScreenFactory())
            .findFirst()
            .orElseThrow(() -> new AssertionError("Mod Menu finds no entrypoint of mcaddon."));
        context.setScreen(() -> factory.create(new TitleScreen()));

        List<String> labels = context.computeOnClient(client -> widgets(Worlds.screen(client))
            .map(widget -> widget.getMessage().getString()).toList());
        Assert.that(labels.contains("Paper Doll: OFF"), "The Mod Menu screen has no Paper Doll button: " + labels);

        press(context, "Paper Doll: OFF");
        Assert.that(PaperDoll.OPTION.get(), "Pressing the Paper Doll button left the option off.");
        for (VibrantVisuals part : VibrantVisuals.values()) {
            String label = context.computeOnClient(client -> I18n.get(part.key())) + ": OFF";
            Assert.that(labels.contains(label), "The Mod Menu screen has no " + label + " button: " + labels);
            press(context, label);
            Assert.that(part.on(), "Pressing the " + label + " button left the option off.");
        }

        String reflections = context.computeOnClient(client -> I18n.get(Reflections.KEY)) + ": Off";
        Assert.that(labels.contains(reflections), "The Mod Menu screen has no " + reflections + " button: " + labels);
        press(context, reflections);
        Assert.that(Reflections.OPTION.get() == Reflections.SCREEN_SPACE,
            "Pressing the Reflections button did not choose Screen space.");
        String texels = context.computeOnClient(client -> I18n.get(ShadowTexels.KEY)) + ": 16";
        Assert.that(labels.contains(texels), "The Mod Menu screen has no " + texels + " button: " + labels);
        press(context, texels);
        Assert.that(ShadowTexels.OPTION.get() == ShadowTexels.THIRTY_TWO,
            "Pressing the Shadow Texels per Block button did not choose 32.");
        String override = context.computeOnClient(client -> I18n.get(ShadowTexels.OVERRIDE_KEY)) + ": OFF";
        Assert.that(labels.contains(override), "The Mod Menu screen has no " + override + " button: " + labels);
        press(context, override);
        Assert.that(ShadowTexels.OVERRIDE.get(), "Pressing the " + override + " button left the option off.");
        saved(context);

        context.runOnClient(client -> {
            Reflections.OPTION.set(Reflections.OFF);
            ShadowTexels.OPTION.set(ShadowTexels.SIXTEEN);
            ShadowTexels.OVERRIDE.set(false);
            PaperDoll.OPTION.set(false);
            for (VibrantVisuals part : VibrantVisuals.values()) part.option.set(false);
        });
        context.setScreen(() -> new TitleScreen());
    }

    /** The choice is written to options.txt as its name and read back through the game's own loader. */
    private static void saved(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.options.save();
            var file = client.gameDirectory.toPath().resolve("options.txt");
            try {
                Assert.that(java.nio.file.Files.readAllLines(file).stream()
                    .anyMatch(line -> line.startsWith("mcaddon.reflections:") && line.contains("screen_space")),
                    "options.txt does not hold mcaddon.reflections as screen_space.");
                Assert.that(java.nio.file.Files.readAllLines(file).stream()
                    .anyMatch(line -> line.startsWith("mcaddon.shadowTexels:") && line.contains("32")),
                    "options.txt does not hold mcaddon.shadowTexels as 32.");
            } catch (java.io.IOException unreadable) {
                throw new AssertionError(unreadable);
            }
            Reflections.OPTION.set(Reflections.OFF);
            ShadowTexels.OPTION.set(ShadowTexels.SIXTEEN);
            client.options.load();
            Assert.that(Reflections.OPTION.get() == Reflections.SCREEN_SPACE,
                "Loading options.txt did not read mcaddon.reflections back.");
            Assert.that(ShadowTexels.OPTION.get() == ShadowTexels.THIRTY_TWO,
                "Loading options.txt did not read mcaddon.shadowTexels back.");
        });
    }

    private static void press(ClientGameTestContext context, String label) {
        context.runOnClient(client -> widgets(Worlds.screen(client))
            .filter(widget -> widget.getMessage().getString().equals(label))
            .map(AbstractButton.class::cast)
            .findFirst()
            .orElseThrow(() -> new AssertionError("No button is labelled " + label))
            .onPress(new MouseButtonInfo(0, 0)));
        context.waitTick();
    }

    private static void sodium(ClientGameTestContext context) {
        Assert.that(FabricLoader.getInstance().isModLoaded("sodium"), "The client test run carries no Sodium.");
        context.runOnClient(client -> {
            var config = ConfigManager.CONFIG;
            Assert.that(config != null, "Sodium has built no config.");
            Assert.that(config.getOption(SodiumIntegration.PAPER_DOLL) != null, "Sodium lists no Paper Doll option.");
            Assert.that(config.readBooleanOption(SodiumIntegration.PAPER_DOLL) == PaperDoll.OPTION.get(),
                "Sodium reads another Paper Doll value than the game.");
            for (VibrantVisuals part : VibrantVisuals.values()) {
                var id = SodiumIntegration.idOf(part);
                Assert.that(config.getOption(id) != null, "Sodium lists no " + id + " option.");
                Assert.that(config.readBooleanOption(id) == part.on(),
                    "Sodium reads another " + id + " value than the game.");
            }
            Assert.that(config.getOption(SodiumIntegration.REFLECTIONS) != null, "Sodium lists no Reflections option.");
            Assert.that(config.readEnumOption(SodiumIntegration.REFLECTIONS, Reflections.class)
                == Reflections.OPTION.get(), "Sodium reads another Reflections value than the game.");
            Assert.that(config.readEnumOption(SodiumIntegration.SHADOW_TEXELS, ShadowTexels.class)
                == ShadowTexels.OPTION.get(), "Sodium reads another Shadow Texels per Block value than the game.");
            Assert.that(config.readBooleanOption(SodiumIntegration.OVERRIDE_SHADOW_TEXELS)
                == ShadowTexels.OVERRIDE.get(),
                "Sodium reads another Override Add-on Shadow Texel Size value than the game.");
        });
    }

    private static Stream<AbstractWidget> widgets(Object parent) {
        Stream<AbstractWidget> own = parent instanceof AbstractWidget widget ? Stream.of(widget) : Stream.empty();
        Stream<AbstractWidget> inner = parent instanceof ContainerEventHandler container
            ? container.children().stream().flatMap(SettingsClientGameTest::widgets) : Stream.empty();
        return Stream.concat(own, inner);
    }
}
