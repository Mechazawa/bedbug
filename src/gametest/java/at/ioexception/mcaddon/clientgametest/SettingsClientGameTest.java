package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.integration.SodiumIntegration;
import at.ioexception.mcaddon.client.render.GraphicsMode;
import at.ioexception.mcaddon.client.render.PackNeed;
import at.ioexception.mcaddon.client.render.PaperDoll;
import at.ioexception.mcaddon.client.render.Reflections;
import at.ioexception.mcaddon.client.render.ShadowQuality;
import at.ioexception.mcaddon.client.render.VibrantOptions;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.client.render.VibrantPreferences;
import at.ioexception.mcaddon.client.render.VolumetricFogQuality;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.caffeinemc.mods.sodium.client.config.ConfigManager;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.SemanticVersion;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.resources.language.I18n;

import java.nio.file.Files;
import java.util.List;
import java.util.stream.Stream;

/**
 * The paper doll and the Vibrant Visuals options are reachable from Mod Menu's config screen and from
 * Sodium's video settings, which replace Java's Video Settings screen.
 *
 * The Mod Menu screen is built from the factory Mod Menu itself finds through the `modmenu`
 * entrypoint of this mod, and its buttons are found by label and pressed. Sodium's own option
 * registry is asked for every option and for the value each one is bound to. Iris is installed in
 * the test runs and draws with no shader pack, so each option needing the Bedbug Vibrant shader pack
 * is greyed out on both.
 */
public final class SettingsClientGameTest implements FabricClientGameTest {
    private static final Version IRIS_WITH_VULKAN = irisWithVulkan();

    @Override
    public void runTest(ClientGameTestContext context) {
        vulkanAdvice(context);
        modMenu(context);
        // Sodium has no 26.4 build, so a 26.4 run carries none to ask.
        //? if <26.4 {
        sodium(context);
        //?}
    }

    /**
     * The Graphics Mode tooltip recommends Vulkan while the game draws with OpenGL, unless the Iris
     * installed is older than 1.12, which has no Vulkan backend and stops the game from starting there.
     */
    private static void vulkanAdvice(ClientGameTestContext context) {
        boolean irisOnVulkan = FabricLoader.getInstance().getModContainer("iris")
            .map(iris -> iris.getMetadata().getVersion().compareTo(IRIS_WITH_VULKAN) >= 0)
            .orElse(true);
        //? if >=26.2 {
        boolean openGl = context.computeOnClient(client -> "OpenGL".equals(
            com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName()));
        //?} else {
        /*boolean openGl = false;
        *///?}
        boolean advised = context.computeOnClient(client -> GraphicsMode.describe().getString()
            .contains(I18n.get(GraphicsMode.KEY + ".tooltip.vulkan")));
        Assert.that(advised == (openGl && irisOnVulkan), () -> "The Graphics Mode tooltip "
            + (advised ? "recommends" : "does not recommend") + " Vulkan, with OpenGL drawing: " + openGl
            + ", and Iris able to run on Vulkan: " + irisOnVulkan + ".");
    }

    private static Version irisWithVulkan() {
        try {
            return SemanticVersion.parse("1.12.0");
        } catch (VersionParsingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void modMenu(ClientGameTestContext context) {
        var factory = FabricLoader.getInstance().getEntrypointContainers("modmenu", ModMenuApi.class).stream()
            .filter(container -> container.getProvider().getMetadata().getId().equals("mcaddon"))
            .map(container -> container.getEntrypoint().getModConfigScreenFactory())
            .findFirst()
            .orElseThrow(() -> new AssertionError("Mod Menu finds no entrypoint of mcaddon."));
        context.setScreen(() -> factory.create(new TitleScreen()));

        List<String> labels = labels(context);
        Assert.that(labels.contains("Paper Doll: Off"), "The Mod Menu screen has no Paper Doll button: " + labels);
        Assert.that(labels.stream().noneMatch(label -> label.endsWith(": OFF") || label.endsWith(": ON")),
            "A switch of the Mod Menu screen reads ON or OFF beside the choices' On and Off: " + labels);
        int preferences = labels.stream().filter(label -> label.startsWith("Preferences")).findFirst()
            .map(labels::indexOf).orElse(-1);
        Assert.that(!labels.contains(I18n.get(VibrantOptions.USE_PACK))
                || labels.indexOf(I18n.get(VibrantOptions.USE_PACK)) > preferences,
            "Use Bedbug Vibrant stands above the mode it acts on: " + labels);
        press(context, "Paper Doll: Off");
        Assert.that(PaperDoll.OPTION.get(), "Pressing the Paper Doll button left the option off.");
        Assert.that(labels(context).contains("Paper Doll: On"),
            "A switch turned on does not read On: " + labels(context));

        VibrantOptions.rows().forEach(row -> {
            String label = context.computeOnClient(client -> I18n.get(row.key()));
            AbstractWidget button = context.computeOnClient(client -> widgets(Worlds.screen(client))
                .filter(widget -> widget.getMessage().getString().startsWith(label + ": "))
                .findFirst()
                .orElseThrow(() -> new AssertionError("The Mod Menu screen has no " + label + " button: "
                    + labels)));
            Assert.that(button.active == row.need().met(), () -> label + " is " + (button.active ? "" : "not ")
                + "active, though Bedbug Vibrant is " + (row.need().met() ? "" : "not ") + "drawing or not needed.");
        });
        boolean offered = labels.contains(I18n.get(VibrantOptions.USE_PACK));
        Assert.that(offered == (VibrantPack.irisLoaded() && !VibrantPack.chosen()),
            "The Mod Menu screen does not offer to use Bedbug Vibrant exactly where Iris draws with another pack.");
        String missing = VibrantPack.irisLoaded() ? "options.mcaddon.needsVibrantPack" : "options.mcaddon.needsIris";
        Assert.that(context.computeOnClient(client -> PackNeed.VIBRANT_PACK.describe(ShadowQuality.KEY).getString())
            .startsWith(I18n.get(missing)), "A greyed out option's tooltip does not say what it needs first.");

        preferences(context);
        saved(context);

        context.runOnClient(client -> {
            PaperDoll.OPTION.set(false);
            VibrantPreferences.OPTION.set(VibrantPreferences.CUSTOM);
            ShadowQuality.OPTION.set(ShadowQuality.OFF);
            VolumetricFogQuality.OPTION.set(VolumetricFogQuality.OFF);
            Reflections.OPTION.set(Reflections.OFF);
        });
        context.setScreen(() -> new TitleScreen());
    }

    /**
     * Pressing Preferences sets the three qualities to its preset and shows them on the screen, and a
     * quality set by hand makes the preferences Custom.
     */
    private static void preferences(ClientGameTestContext context) {
        String preferences = context.computeOnClient(client -> I18n.get(VibrantPreferences.KEY));
        press(context, preferences + ": " + I18n.get("options.mcaddon.choice.custom"));
        Assert.that(VibrantPreferences.OPTION.get() == VibrantPreferences.PERFORMANCE,
            "Pressing Preferences did not choose Performance.");
        Assert.that(ShadowQuality.OPTION.get() == ShadowQuality.ULTRA
                && VolumetricFogQuality.OPTION.get() == VolumetricFogQuality.MEDIUM
                && Reflections.OPTION.get() == Reflections.HIGH,
            "Performance did not set shadows Ultra, volumetric fog Medium and reflections High.");
        String fog = context.computeOnClient(client -> I18n.get(VolumetricFogQuality.KEY));
        Assert.that(labels(context).contains(fog + ": " + I18n.get("options.mcaddon.choice.medium")),
            "The screen does not show the Volumetric Fog Quality Performance set.");
        press(context, fog + ": " + I18n.get("options.mcaddon.choice.medium"));
        Assert.that(VolumetricFogQuality.OPTION.get() == VolumetricFogQuality.HIGH,
            "Pressing Volumetric Fog Quality did not choose High.");
        Assert.that(VibrantPreferences.OPTION.get() == VibrantPreferences.CUSTOM,
            "A quality set by hand left the preferences on " + VibrantPreferences.OPTION.get().getSerializedName());
        Assert.that(labels(context).contains(preferences + ": " + I18n.get("options.mcaddon.choice.custom")),
            "The screen does not show the preferences turned Custom.");
    }

    /** The choice is written to options.txt as its name and read back through the game's own loader. */
    private static void saved(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.options.save();
            var file = client.gameDirectory.toPath().resolve("options.txt");
            try {
                Assert.that(Files.readAllLines(file).stream()
                    .anyMatch(line -> line.startsWith("mcaddon.shadowQuality:") && line.contains("ultra")),
                    "options.txt does not hold mcaddon.shadowQuality as ultra.");
            } catch (java.io.IOException unreadable) {
                throw new AssertionError(unreadable);
            }
            ShadowQuality.OPTION.set(ShadowQuality.OFF);
            client.options.load();
            Assert.that(ShadowQuality.OPTION.get() == ShadowQuality.ULTRA,
                "Loading options.txt did not read mcaddon.shadowQuality back.");
        });
    }

    private static List<String> labels(ClientGameTestContext context) {
        return context.computeOnClient(client -> widgets(Worlds.screen(client))
            .map(widget -> widget.getMessage().getString()).toList());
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
            Assert.that(config.getOption(SodiumIntegration.USE_VIBRANT_PACK) != null,
                "Sodium lists no Use Bedbug Vibrant button.");
            VibrantOptions.rows().forEach(row -> {
                var id = SodiumIntegration.idOf(row);
                var option = config.getOption(id);
                Assert.that(option != null, "Sodium lists no " + id + " option.");
                Object read = row.initial() instanceof Boolean ? (Object) config.readBooleanOption(id)
                    : config.readEnumOption(id, ((Enum<?>) row.initial()).getDeclaringClass());
                Assert.that(read.equals(row.option().get()), "Sodium reads another " + id + " value than the game.");
                Assert.that(option.isEnabled() == row.need().met(), () -> "Sodium shows " + id + " as "
                    + (option.isEnabled() ? "enabled" : "greyed out") + " where its need is "
                    + (row.need().met() ? "" : "not ") + "met.");
            });
        });
    }

    private static Stream<AbstractWidget> widgets(Object parent) {
        Stream<AbstractWidget> own = parent instanceof AbstractWidget widget ? Stream.of(widget) : Stream.empty();
        Stream<AbstractWidget> inner = parent instanceof ContainerEventHandler container
            ? container.children().stream().flatMap(SettingsClientGameTest::widgets) : Stream.empty();
        return Stream.concat(own, inner);
    }
}
