package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.LocalLighting;
import at.ioexception.mcaddon.registry.ActiveAddons;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The files of {@link VibrantPack} in Iris's `shaderpacks` folder: the pack the jar ships, written
 * once as the client starts, and its `block.properties`, written again whenever the active add-ons
 * name other blocks.
 */
final class VibrantPackFiles {
    /** The `mc_Entity` of an add-on block, `ADDON_BLOCK` in common.glsl. */
    static final int ADDON_BLOCK = 10200;
    /** The point lights' colours by index ({@link PointLightBlocks}), which the pack reads as `pointLightColours`. */
    static final Identifier POINT_LIGHT_COLOURS = McAddon.id("dynamic/point_light_colours");
    private static final List<String> SHARED = List.of("transfer.glsl", "volume.glsl", "view_ray.glsl",
        "surface.glsl", "sky_reflection.glsl", "water_biomes.glsl", "water_light.glsl", "post_chain.glsl",
        "sky_scattering.glsl", "cloud_light.glsl");

    private static String namedBlocks;
    private static int[] pointLightColours = new int[PointLightBlocks.COLOURS];
    private static int[] pointLightColoursShown;
    private static boolean lightsTinted;

    private VibrantPackFiles() {
    }

    private static Path root() {
        return FabricLoader.getInstance().getGameDir().resolve("shaderpacks").resolve(VibrantPack.NAME);
    }

    /**
     * Writes the pack, with a copy of each of the {@link #SHARED} includes, which the mod's assets
     * hold, in its `shaders/lib/`, and names the active add-ons' blocks to it.
     */
    static void install() {
        Path root = root();
        var mod = FabricLoader.getInstance().getModContainer(McAddon.MOD_ID).orElseThrow();
        Path source = mod.findPath("shaderpack").orElseThrow();
        try {
            if (Files.exists(root.resolve("shaders"))) {
                try (Stream<Path> old = Files.walk(root.resolve("shaders"))) {
                    for (Path path : old.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
                }
            }
            try (Stream<Path> files = Files.walk(source)) {
                for (Path path : files.filter(Files::isRegularFile).toList()) {
                    Path target = root.resolve(source.relativize(path).toString());
                    Files.createDirectories(target.getParent());
                    Files.copy(path, target);
                }
            }
            for (String shared : SHARED) {
                Files.copy(mod.findPath("assets/mcaddon/shaders/include/" + shared).orElseThrow(),
                    root.resolve("shaders/lib/" + shared));
            }
        } catch (IOException failed) {
            throw new UncheckedIOException("Could not write the " + VibrantPack.NAME + " shader pack to " + root,
                failed);
        }
        namedBlocks = null;
        nameBlocks();
    }

    /**
     * Writes the names of every add-on block and every point light block ({@link PointLightBlocks})
     * into the pack's `block.properties`, and answers whether they changed.
     */
    static boolean nameBlocks() {
        PointLightBlocks blocks = PointLightBlocks.of(LocalLighting.of(ActiveAddons.active().converted()));
        pointLightColours = blocks.colours();
        lightsTinted = blocks.tints();
        if (blocks.properties().equals(namedBlocks)) return false;
        var mod = FabricLoader.getInstance().getModContainer(McAddon.MOD_ID).orElseThrow();
        try {
            String shipped = Files.readString(mod.findPath("shaderpack/shaders/block.properties").orElseThrow());
            Files.writeString(root().resolve("shaders/block.properties"), shipped + blocks.properties());
        } catch (IOException failed) {
            McAddon.LOGGER.warn("Could not name the blocks to the {} shader pack: {}", VibrantPack.NAME,
                failed.toString());
            return false;
        }
        namedBlocks = blocks.properties();
        return true;
    }

    /** Whether the pack walks the grid toward the blocks whose static block light takes a colour. */
    static void writeState(FloatBuffer state, StateRows.Tick tick) {
        StateSlot.TINTED_LIGHTS.put(state, lightsTinted ? 1 : 0);
    }

    /** Hands the point lights' colours to the pack, once each time they change. */
    static void showPointLightColours() {
        int[] colours = pointLightColours;
        if (colours == pointLightColoursShown) return;
        pointLightColoursShown = colours;
        NativeImage image = MadeImages.pixels(POINT_LIGHT_COLOURS);
        if (image == null) {
            image = new NativeImage(NativeImage.Format.RGBA, PointLightBlocks.COLOURS, 1, false);
            MadeImages.register(POINT_LIGHT_COLOURS, image);
        }
        for (int i = 0; i < colours.length; i++) {
            int rgb = colours[i];
            image.setPixelABGR(i, 0, 0xFF000000 | (rgb & 0xFF) << 16 | rgb & 0xFF00 | rgb >> 16 & 0xFF);
        }
        MadeImages.upload(POINT_LIGHT_COLOURS);
    }
}
