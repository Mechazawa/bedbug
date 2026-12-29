package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.grading.LocalExposure;
import at.ioexception.mcaddon.bedrock.grading.ToneMapper;
import at.ioexception.mcaddon.bedrock.pbr.CloudLight;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.bedrock.water.MoteDrift;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The shaders read the numbers Java works with from Java: `lib/slots.glsl` is written from
 * {@link StateSlot}, and every constant in {@link #SHARED} is written into its line of its GLSL file.
 * A test that finds a file differing writes it again and fails, so the next run passes once the
 * written file is committed.
 */
class ShaderLayoutTest {
    /** The test runs in `versions/<minecraft>/`. */
    private static final Path RESOURCES = Path.of("../../src/main/resources");
    private static final Path PACK = RESOURCES.resolve("shaderpack/shaders");
    private static final Path INCLUDE = RESOURCES.resolve("assets/mcaddon/shaders/include");
    private static final Path SLOTS = PACK.resolve("lib/slots.glsl");

    private static final List<Shared> SHARED = List.of(
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_DIRECT", SurfaceLight.DIRECT, "SurfaceLight.DIRECT"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_SUN_LUX", SurfaceLight.SUN_LUX, "SurfaceLight.SUN_LUX"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_DIELECTRIC", SurfaceLight.DIELECTRIC,
            "SurfaceLight.DIELECTRIC"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_MIN_ROUGHNESS", SurfaceLight.MIN_ROUGHNESS,
            "SurfaceLight.MIN_ROUGHNESS"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_EPSILON", SurfaceLight.EPSILON, "SurfaceLight.EPSILON"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_BLOCK_AMBIENT_LUX", SurfaceLight.Ambient.BLOCK,
            "SurfaceLight.Ambient.BLOCK"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_BLOCK_SPECULAR", SurfaceLight.Ambient.BLOCK_SPECULAR,
            "SurfaceLight.Ambient.BLOCK_SPECULAR"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_WRAP", SurfaceLight.Scattering.WRAP,
            "SurfaceLight.Scattering.WRAP"),
        new Shared(INCLUDE, "surface.glsl", "float SURFACE_EMISSIVE_MULTIPLIER", SurfaceLight.EMISSIVE_MULTIPLIER,
            "SurfaceLight.EMISSIVE_MULTIPLIER"),
        new Shared(INCLUDE, "cloud_light.glsl", "float CLOUD_BOTTOM", CloudLight.BOTTOM, "CloudLight.BOTTOM"),
        new Shared(INCLUDE, "cloud_light.glsl", "float CLOUD_TOP", CloudLight.TOP, "CloudLight.TOP"),
        new Shared(INCLUDE, "cloud_light.glsl", "float CLOUD_REACH", CloudLight.REACH, "CloudLight.REACH"),
        new Shared(INCLUDE, "cloud_light.glsl", "float CLOUD_PHASE_G", CloudLight.PHASE_G, "CloudLight.PHASE_G"),
        new Shared(INCLUDE, "cloud_light.glsl", "float CLOUD_EXTINCTION", CloudLight.EXTINCTION,
            "CloudLight.EXTINCTION"),
        new Shared(INCLUDE, "cloud_light.glsl", "float CLOUD_WRAP", CloudLight.WRAP, "CloudLight.WRAP"),
        new Shared(INCLUDE, "post_chain.glsl", "float GENERIC_TOP", ToneMapper.GENERIC_TOP, "ToneMapper.GENERIC_TOP"),
        new Shared(INCLUDE, "post_chain.glsl", "float PAST_TOP", ToneMapper.PAST_TOP, "ToneMapper.PAST_TOP"),
        new Shared(INCLUDE, "bloom.glsl", "float BLOOM_INTENSITY", EngineValues.BLOOM_INTENSITY,
            "EngineValues.BLOOM_INTENSITY"),
        new Shared(INCLUDE, "local_exposure.glsl", "int SLICES", LocalExposure.SLICES, "LocalExposure.SLICES"),
        new Shared(INCLUDE, "local_exposure.glsl", "float RANGE_LOW", EngineValues.LOCAL_LOG_LOW,
            "EngineValues.LOCAL_LOG_LOW"),
        new Shared(INCLUDE, "local_exposure.glsl", "float RANGE_HIGH", EngineValues.LOCAL_LOG_HIGH,
            "EngineValues.LOCAL_LOG_HIGH"),
        new Shared(INCLUDE, "local_exposure.glsl", "float BASE_CONTRAST", EngineValues.LOCAL_BASE_CONTRAST,
            "EngineValues.LOCAL_BASE_CONTRAST"),
        new Shared(INCLUDE, "local_exposure.glsl", "float DETAIL", EngineValues.LOCAL_DETAIL,
            "EngineValues.LOCAL_DETAIL"),
        new Shared(INCLUDE, "local_exposure.glsl", "float GAUSSIAN_SHARE", EngineValues.LOCAL_GAUSSIAN_SHARE,
            "EngineValues.LOCAL_GAUSSIAN_SHARE"),
        new Shared(INCLUDE, "water_light.glsl", "int WATER_LIGHT_SIDE", WaterLight.SIDE, "WaterLight.SIDE"),
        new Shared(INCLUDE, "water_light.glsl", "int WATER_LIGHT_TILES", WaterLight.TILES, "WaterLight.TILES"),
        new Shared(INCLUDE, "water_biomes.glsl", "float WATER_CELL", WaterOptics.CELL, "WaterOptics.CELL"),
        new Shared(INCLUDE, "water_biomes.glsl", "int WATER_CELLS", WaterBiomes.CELLS, "WaterBiomes.CELLS"),
        new Shared(PACK, "lib/common.glsl", "int ADDON_BLOCK", VibrantPackFiles.ADDON_BLOCK,
            "VibrantPackFiles.ADDON_BLOCK"),
        new Shared(PACK, "lib/common.glsl", "int POINT_LIGHT_COLOURS", PointLightBlocks.COLOURS,
            "PointLightBlocks.COLOURS"),
        new Shared(PACK, "lib/cloud_cells.glsl", "float CLOUD_CELL", CloudGrid.CELL, "CloudGrid.CELL"),
        new Shared(PACK, "lib/motes.glsl", "float MOTE_PERIOD", MoteDrift.PERIOD, "MoteDrift.PERIOD"));

    private static final Pattern NUMBERED_READ = Pattern.compile("\\bstate(Vec3)?\\s*\\(\\s*\\d");
    private static final Pattern SLOT_NAME = Pattern.compile("\\bSLOT_[A-Z0-9_]+");

    @Test
    void theSlotHeaderIsWrittenFromStateSlot() throws IOException {
        List<String> lines = new ArrayList<>(List.of(
            "// The texels of the state image, written by ShaderLayoutTest from StateSlot: change StateSlot.",
            "const int MOTE_LAYERS = " + MoteDrift.LAYERS + "; // MoteDrift.LAYERS",
            "const int MOTE_SLOTS_PER_LAYER = " + MoteDrift.SLOTS_PER_LAYER + "; // MoteDrift.SLOTS_PER_LAYER"));
        Arrays.stream(StateSlot.values())
            .map(slot -> "const int SLOT_" + slot.name() + " = " + slot.index() + "; // " + slot.width
                + (slot.width == 1 ? " float" : " floats"))
            .forEach(lines::add);
        String written = String.join("\n", lines) + "\n";
        if (!written.equals(Files.exists(SLOTS) ? Files.readString(SLOTS) : "")) {
            Files.writeString(SLOTS, written);
            fail(SLOTS.normalize() + " did not follow StateSlot and is written again; commit it.");
        }
    }

    @Test
    void everySharedConstantHoldsItsJavaValue() throws IOException {
        List<String> rewritten = new ArrayList<>();
        for (Path file : SHARED.stream().map(Shared::file).distinct().toList()) {
            String text = Files.readString(file);
            String updated = text;
            for (Shared shared : SHARED) {
                if (shared.file().equals(file)) updated = shared.writtenInto(updated);
            }
            if (!updated.equals(text)) {
                Files.writeString(file, updated);
                rewritten.add(file.normalize().toString());
            }
        }
        assertEquals(List.of(), rewritten, "these did not hold their Java values and are written again; commit them");
    }

    @Test
    void thePackReadsTheStateOnlyBySlotName() throws IOException {
        Set<String> declared = Arrays.stream(StateSlot.values()).map(slot -> "SLOT_" + slot.name())
            .collect(Collectors.toSet());
        Set<String> problems = new TreeSet<>();
        try (Stream<Path> files = Files.walk(PACK)) {
            for (Path file : files.filter(path -> path.toString().matches(".*\\.(glsl|fsh|vsh|csh|gsh)")).toList()) {
                String text = Files.readString(file);
                if (NUMBERED_READ.matcher(text).find()) problems.add(file + " reads a slot by its number");
                Matcher names = SLOT_NAME.matcher(text);
                while (names.find()) {
                    if (!declared.contains(names.group())) problems.add(file + " names " + names.group());
                }
            }
        }
        assertTrue(problems.isEmpty(), () -> String.join("\n", problems));
    }

    /**
     * A GLSL constant written from a Java one: `declaration` is its type and name.
     */
    private record Shared(Path file, String declaration, Number value, String source) {
        Shared(Path root, String name, String declaration, Number value, String source) {
            this(root.resolve(name), declaration, value, source);
        }

        String line() {
            String number = declaration.startsWith("int ") ? Integer.toString(value.intValue())
                : Float.toString(value.floatValue());
            return "const " + declaration + " = " + number + "; // " + source;
        }

        String writtenInto(String text) {
            Matcher matcher = Pattern.compile("(?m)^const " + Pattern.quote(declaration) + " = .*$").matcher(text);
            if (!matcher.find()) fail(file.normalize() + " declares no `const " + declaration + "`");
            return matcher.replaceFirst(Matcher.quoteReplacement(line()));
        }
    }
}
