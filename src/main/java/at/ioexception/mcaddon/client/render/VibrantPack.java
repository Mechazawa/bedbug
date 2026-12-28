package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.AtmosphereDefinition;
import at.ioexception.mcaddon.bedrock.LightingDefinition;
import at.ioexception.mcaddon.bedrock.LocalLighting;
import at.ioexception.mcaddon.bedrock.ShadowStyle;
import at.ioexception.mcaddon.bedrock.StarsColour;
import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.bedrock.fog.Volumetric;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.pbr.BrdfTable;
import at.ioexception.mcaddon.bedrock.pbr.CloudLight;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.bedrock.water.MoteDrift;
import at.ioexception.mcaddon.bedrock.water.WaterFrame;
import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.bedrock.water.WaterSettings;
import at.ioexception.mcaddon.client.integration.IrisIntegration;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Bedbug Vibrant, the Iris shader pack that draws what Java's own renderer cannot: the parts of
 * Vibrant Visuals that need a sun shadow map or the terrain shader.
 *
 * The pack ships in the jar and is copied into Iris's `shaderpacks` folder as the client starts, so
 * the player picks it in Iris's own shader pack screen. Its programs never change. What the active
 * add-ons state reaches them through {@link #STATE}, an image of one row whose texels each hold a
 * float as its four bytes, written again every client tick and read by the pack as an Iris custom
 * texture.
 */
public final class VibrantPack {
    public static final String NAME = "Bedbug Vibrant";
    public static final Identifier STATE = McAddon.id("dynamic/vibrant_state");
    /** The `mc_Entity` of an add-on block, `ADDON_BLOCK` in common.glsl. */
    static final int ADDON_BLOCK = 10200;
    private static final java.util.function.Supplier<Path> ROOT =
        () -> FabricLoader.getInstance().getGameDir().resolve("shaderpacks").resolve(NAME);
    private static String namedBlocks;
    /** The point lights' colours by index ({@link PointLightBlocks}), which the pack reads as `pointLightColours`. */
    public static final Identifier POINT_LIGHT_COLOURS = McAddon.id("dynamic/point_light_colours");
    private static int[] pointLightColours = new int[PointLightBlocks.COLOURS];
    private static int[] pointLightColoursShown;
    /** The caustics texture the active water names, a vertical strip of square frames. */
    public static final Identifier CAUSTICS = McAddon.id("dynamic/vibrant_caustics");
    /** Bedrock's split sum table ({@link BrdfTable}), which the pack reads as `brdfTable`. */
    public static final Identifier BRDF_TABLE = McAddon.id("dynamic/brdf_table");
    /**
     * The caustics drawn where no pack names a texture of its own, as Bedrock draws its own: light
     * refracted by moving waves onto a floor, made by `tools/caustics/build.py`.
     */
    private static final Path OWN_CAUSTICS = FabricLoader.getInstance().getModContainer(McAddon.MOD_ID)
        .flatMap(mod -> mod.findPath("assets/mcaddon/textures/misc/caustics.png")).orElse(null);

    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");
    /** Iris before 1.12 has no Vulkan backend and ends the game as it starts on Vulkan. */
    private static final boolean IRIS_ON_VULKAN = !IRIS || VibrantPack.class.getClassLoader()
        .getResource("net/irisshaders/iris/vulkan/VulkanShaderCompiler.class") != null;
    private static final List<String> SHARED = List.of("transfer.glsl", "volume.glsl", "view_ray.glsl",
        "surface.glsl", "sky_reflection.glsl", "water_biomes.glsl", "water_light.glsl", "post_chain.glsl",
        "sky_scattering.glsl", "cloud_light.glsl");

    /** The under-water motes, which drift once a game tick and stand still while the game is paused. */
    private static final MoteDrift MOTES = new MoteDrift(0x6D6F746573L);
    /** {@link StateSlot#FRAME_ENCODED} of the state the pack draws with now. */
    private static boolean framesEncoded;
    private static Path causticsShown;
    private static int causticsFrames;

    private VibrantPack() {
    }

    public static void register() {
        if (!IRIS) return;
        install(ROOT.get());
        namedBlocks = null;
        nameBlocks();
        BlockAtlasMips.register();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level != null && !client.isPaused()) MOTES.tick(client.level.getGameTime());
            write(state(client));
            IrisPackSwitch.remind(client);
        });
    }

    /**
     * Moves what Bedrock works out once a drawn frame to this frame's share of the last tick in the
     * state image: the under-water motes' layers and the stars' colour.
     */
    public static void frame(Minecraft client) {
        NativeImage image = IRIS ? MadeImages.pixels(STATE) : null;
        if (image == null) return;
        float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float[] motes = MOTES.slots(partialTick);
        for (int i = 0; i < motes.length; i++) {
            image.setPixelABGR(StateSlot.MOTES.index() + i, 0, Float.floatToRawIntBits(motes[i]));
        }
        if (client.level != null && client.level.dimensionType().skybox() == DimensionType.Skybox.OVERWORLD) {
            float stars = StarsColour.of(CameraSkyLight.sunAngle(), client.level.getRainLevel(partialTick));
            image.setPixelABGR(StateSlot.STARS_COLOUR.index(), 0, Float.floatToRawIntBits(stars));
        }
        MadeImages.upload(STATE);
    }

    /** Puts the under-water motes' layers back at their start, so a test reads the same field every run. */
    public static void restartMotes() {
        MOTES.restart();
    }

    /** Where the under-water motes' layers stand. */
    public static double[] motePlace(int layer) {
        return MOTES.place(layer);
    }

    public static boolean irisLoaded() {
        return IRIS;
    }

    /** Whether the game can draw on Vulkan with the Iris installed, which holds with no Iris. */
    public static boolean irisRunsOnVulkan() {
        return IRIS_ON_VULKAN;
    }

    /** Whether Iris draws the world with this pack. */
    public static boolean drawing() {
        return IRIS && IrisIntegration.packInUse(NAME);
    }

    /** Whether Iris is drawing Bedbug Vibrant's shadow map. */
    public static boolean drawingShadows() {
        return drawing() && IrisIntegration.renderingShadows();
    }

    /**
     * Whether this pack is the one Iris's config draws with. Iris builds no pipeline outside a world,
     * so a screen outside one asks this rather than {@link #drawing}.
     */
    public static boolean chosen() {
        return IRIS && IrisIntegration.chosen(NAME);
    }

    /** Whether an Iris shader pack draws the world, which then takes the place of this mod's passes. */
    public static boolean shaderPackInUse() {
        return IRIS && IrisIntegration.shaderPackInUse();
    }

    /**
     * Whether this pack lights the world with Bedrock's light: it draws, and Sun Shadows, PBR or a Block
     * Light Quality that lights surfaces is on, as `bedrockLight()` in the pack's `state.glsl` decides.
     * Volumetric Lights alone leaves every surface in Java's light. Bedrock's light is measured for a
     * frame its auto exposure lifts.
     */
    public static boolean drawsBedrockLight() {
        return drawing() && (VibrantVisuals.SUN_SHADOWS.on() || VibrantVisuals.PBR.on()
            || VibrantVisuals.POINT_LIGHTS.on() && BlockLightQuality.OPTION.get().lightsSurfaces());
    }

    /**
     * Whether the frame in the main target is the pack's, written through `encodeFrame`. The pack does
     * that while the colour grade exposes the frame (Colour Grading on, or {@link #drawsBedrockLight}),
     * because the exposure lifts a dark frame by as much as seven stops, and eight bits of sRGB then
     * show every step between two levels as a band. Bedrock holds the frame in floating point until it
     * is tone mapped. 26.1.2 has no sixteen bit texture to read it back into, so there it is left as
     * it was.
     */
    public static boolean encodesFrames() {
        return framesEncoded && drawing();
    }

    /**
     * Names every add-on block and every point light block to the pack ({@link PointLightBlocks}), and
     * has Iris read the pack again when the names changed while Iris has it chosen, with a world open
     * or not: Iris reads `block.properties` only as it loads the pack, and opening a world reuses that
     * load. Only an add-on block's textures carry Bedbug's own marks in their labPBR sidecars: an edge
     * form heightmap texel in `_n` and a tint mask in `_s` (`AlphaMaskedTint`). A labPBR resource
     * pack's own sidecars for the game's blocks hold ambient occlusion and porosity in the same
     * channels.
     */
    public static void follow() {
        if (IRIS && nameBlocks() && IrisIntegration.chosen(NAME)) {
            Minecraft.getInstance().execute(IrisIntegration::reload);
        }
    }

    /** Writes the blocks' names into the pack's `block.properties`, and answers whether they changed. */
    private static boolean nameBlocks() {
        PointLightBlocks blocks = PointLightBlocks.of(LocalLighting.of(ActiveAddons.active().converted()));
        pointLightColours = blocks.colours();
        if (blocks.properties().equals(namedBlocks)) return false;
        var mod = FabricLoader.getInstance().getModContainer(McAddon.MOD_ID).orElseThrow();
        try {
            String shipped = Files.readString(mod.findPath("shaderpack/shaders/block.properties").orElseThrow());
            Files.writeString(ROOT.get().resolve("shaders/block.properties"), shipped + blocks.properties());
        } catch (IOException failed) {
            McAddon.LOGGER.warn("Could not name the blocks to the {} shader pack: {}", NAME, failed.toString());
            return false;
        }
        namedBlocks = blocks.properties();
        return true;
    }

    /**
     * Writes the pack, with a copy of each of the {@link #SHARED} includes, which the mod's assets
     * hold, in its `shaders/lib/`.
     */
    private static void install(Path root) {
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
            throw new UncheckedIOException("Could not write the " + NAME + " shader pack to " + root, failed);
        }
    }

    /**
     * Every {@link StateSlot} as the pack reads it this tick, nothing where a slot does not apply.
     */
    private static FloatBuffer state(Minecraft client) {
        FloatBuffer slots = FloatBuffer.allocate(StateSlot.COUNT);
        int flags = 0;
        for (VibrantVisuals part : VibrantVisuals.values()) {
            if (part.on()) flags |= 1 << part.ordinal();
        }
        StateSlot.PARTS.put(slots, flags);
        Reflections reflections = Reflections.OPTION.get();
        StateSlot.REFLECTIONS.put(slots, reflections.mode.ordinal());
        ShadowQuality shadowQuality = ShadowQuality.OPTION.get();
        StateSlot.CASCADE_COUNT.put(slots, shadowQuality.cascades.size());
        StateSlot.AIR_SLICES.put(slots, VolumetricFogQuality.OPTION.get().slices);
        StateSlot.BLOCK_LIGHT_QUALITY.put(slots, BlockLightQuality.OPTION.get().ordinal());
        StateSlot.MARCH_STEPS.put(slots, reflections.marchSteps);
        StateSlot.MARCH_HALVINGS.put(slots, reflections.marchHalvings);
        StateSlot.PROBE_SAMPLES.put(slots, reflections.probeSamples);
        for (int index = 0; index < shadowQuality.cascades.size(); index++) {
            ShadowQuality.Cascade cascade = shadowQuality.cascades.get(index);
            float depth = cascade.depthBlocks();
            StateSlot.CASCADES.putAt(slots, 4 * index, cascade.far(), cascade.bias() * depth,
                cascade.slope() * depth, cascade.taps());
            StateSlot.CASCADE_BOXES.putAt(slots, 2 * index, cascade.middle(), cascade.halfWidth());
        }
        VibrantSettings settings = VibrantSettings.active();
        ShadowStyle shadows = settings.shadows();
        StateSlot.SHADOW_TEXELS.put(slots,
            shadows.texels(ShadowTexels.OPTION.get().texels, ShadowTexels.OVERRIDE.get()));
        StateSlot.BLOCKY_SHADOWS.put(slots, shadows.blocky() ? 1 : 0);
        //? if >=26.2 {
        StateSlot.FRAME_ENCODED.put(slots, VibrantVisuals.COLOUR_GRADING.on() || drawsBedrockLight() ? 1 : 0);
        //?}
        SurfaceLight.Ambient ambient = CameraSkyLight.ambient();
        StateSlot.DEBUG_TERM.put(slots, VibrantDebug.drawn().ordinal());
        StateSlot.SKY_INTENSITY.put(slots, ambient.skyIntensity());
        StateSlot.SKY_STRENGTH.put(slots, ambient.skyStrength());
        StateSlot.CAMERA_SKY.put(slots, ambient.cameraSky());
        StateSlot.AMBIENT_FLOOR.put(slots, ambient.floorColour().x, ambient.floorColour().y,
            ambient.floorColour().z, ambient.floorLux());
        if (client.level == null) return slots;

        //? if >=26.2 {
        Camera camera = client.gameRenderer.mainCamera();
        //?} else {
        /*Camera camera = client.gameRenderer.getMainCamera();
        *///?}
        Volumetric.Volume air = PlayerFog.easedAir();
        if (air != null && air.dims()) {
            Volumetric.Density density = air.density();
            Vector3f albedo = air.coefficients().albedo();
            StateSlot.AIR_DENSITY.put(slots, density.maxDensity(), density.zeroDensityHeight(),
                density.maxDensityHeight(), density.uniform() ? 1 : 0);
            StateSlot.AIR_ALBEDO.put(slots, albedo.x, albedo.y, albedo.z);
            StateSlot.AIR_PHASE_G.put(slots, air.henyeyGreensteinG());
            StateSlot.AIR_EXTINCTION.put(slots, air.coefficients().extinction());
        }
        if (client.level.dimensionType().hasSkyLight()) {
            Vector3f directional = CameraSkyLight.directional(camera, 1);
            StateSlot.DIRECTIONAL_LIGHT.put(slots, directional.x, directional.y, directional.z);
            int tick = (int) Math.floorMod(Platform.dayTime(client.level), 24000L);
            LightingDefinition.Moment lighting = CameraSkyLight.lighting(camera, 1);
            StateSlot.DIRECTIONAL_HUE.put(slots, lighting.hue().x, lighting.hue().y, lighting.hue().z);
            StateSlot.DIRECTIONAL_BRIGHTNESS.put(slots, lighting.brightness());
            float rain = client.level.getRainLevel(1);
            float thunder = client.level.getThunderLevel(1);
            StateSlot.CLOUD_COLOUR.put(slots, CloudLight.colour(tick, rain, thunder));
            StateSlot.CLOUD_FOG_REACH.put(slots,
                CloudLight.fogReach(WeatherWeights.weight(), PlayerFog.renderDistanceBlocks()));
            Float clouds = Platform.cloudHeight(client, camera, 1);
            // Bedrock's clouds cast no shadow while the sun is below the horizon, the moon's light included.
            boolean sunUp = Math.cos(Math.toRadians(CameraSkyLight.sunAngle())) > 0;
            if (clouds != null) {
                float drift = CloudGrid.driftCells(client.level.getGameTime());
                StateSlot.CLOUD_DRIFT.put(slots, drift);
                StateSlot.CLOUD_BOTTOM.put(slots, clouds);
                StateSlot.CLOUDS_DRAWN.put(slots, 1);
                StateSlot.CLOUD_REACH.put(slots, client.options.cloudRange().get() * 16f);
            }
            if (clouds != null && VibrantVisuals.SUN_SHADOWS.on() && sunUp) {
                StateSlot.CLOUDS_SHADE.put(slots, 1);
                StateSlot.SURFACE_CLOUD_EDGE.put(slots, shadowQuality.cloudEdge());
                StateSlot.AIR_CLOUD_EDGE.put(slots, shadowQuality.airCloudEdge(VolumetricFogQuality.OPTION.get()));
            }
        }
        if (client.level.dimension() == Level.END) {
            // Bedrock lights the End by its flash as the directional light, shadowed and with no sky
            // light cut (FINDINGS-RE 92.4). Iris turns the shadow map to the flash in the End
            // (endFlashShadows), so shadowLightPosition is the flash's direction.
            LightingDefinition.Orbital flash = EndSky.flash(client.level, client.level.getBiome(camera.blockPosition()),
                1);
            float brightness = flash.intensity() / SurfaceLight.SUN_LUX;
            StateSlot.DIRECTIONAL_LIGHT.put(slots, flash.colour()[0] * brightness * (float) Math.PI,
                flash.colour()[1] * brightness * (float) Math.PI, flash.colour()[2] * brightness * (float) Math.PI);
            StateSlot.DIRECTIONAL_HUE.put(slots, flash.colour());
            StateSlot.DIRECTIONAL_BRIGHTNESS.put(slots, brightness);
            StateSlot.END_FLASH_LIGHT.put(slots, 1);
        }
        // Bedrock swaps its sky for the one under water while the camera is in water, whatever the
        // atmospherics, and the fog under water and the sky probe follow it. In lava and powder snow it
        // swaps in the same zenith and horizon under its own sky.
        AtmosphereDefinition.Sky underWater = UnderwaterSky.underWater()
            ? SkyScattering.underWater(client.level, camera, 1) : null;
        SkyScattering.Around sky = underWater == null ? SkyScattering.around(client.level, camera, 1) : null;
        AtmosphereDefinition.Sky end = underWater == null ? EndSky.around(client.level, camera, 1) : null;
        if (underWater != null || sky != null || end != null) {
            ByteBuffer rows = ByteBuffer.allocate(StateSlot.SKY.width * Float.BYTES).order(ByteOrder.nativeOrder());
            // A frame the grade exposes takes the sky in the scene's light like everything else.
            boolean toneMaps = ColourGrading.current().toneMaps();
            if (underWater != null) {
                underWater.write(rows, toneMaps ? AutoExposure.REFERENCE : underWater.exposure(), 1,
                    AtmosphereDefinition.Fluid.WATER).flip();
            } else if (UnderwaterSky.inLavaOrPowderSnow(camera)) {
                AtmosphereDefinition.Sky inFluid = sky.sky().inFluid();
                inFluid.write(rows, toneMaps ? AutoExposure.REFERENCE : inFluid.exposure(), sky.painted(),
                    AtmosphereDefinition.Fluid.LAVA_OR_POWDER_SNOW).flip();
            } else if (end != null) {
                end.write(rows, toneMaps ? AutoExposure.REFERENCE : end.exposure(), 1).flip();
                StateSlot.END_SKY.put(slots, 1);
            } else {
                sky.sky().write(rows, toneMaps ? AutoExposure.REFERENCE : sky.exposure(), sky.painted()).flip();
            }
            for (int index = 0; index < StateSlot.SKY.width; index++) {
                StateSlot.SKY.putAt(slots, index, rows.getFloat());
            }
        }
        if (drawsBedrockLight() && client.level.getRainLevel(1) > 0) {
            WeatherColumns.around(client.level, camera.blockPosition());
        }
        StateSlot.PROBE_SKY.put(slots, ProbeSky.slots(client, camera));
        Vector3f airAmbient = CameraSkyLight.airAmbient(client.level, camera);
        StateSlot.AIR_AMBIENT.put(slots, airAmbient.x, airAmbient.y, airAmbient.z);
        StateSlot.EMISSIVE_DESATURATION.put(slots, CameraSkyLight.lighting(camera, 1).emissiveDesaturation());
        StateSlot.GRADE_READS_SCENE.put(slots, ColourGrading.current().toneMaps() ? 1 : 0);
        StateSlot.GENERIC_CURVE.put(slots, EngineValues.GENERIC_CONTRAST, EngineValues.GENERIC_SCALE,
            EngineValues.GENERIC_OFFSET, EngineValues.GENERIC_CROSSTALK);
        StateSlot.GENERIC_CROSS_SATURATION.put(slots, EngineValues.GENERIC_CROSS_SATURATION);
        StateSlot.REFERENCE_EXPOSURE.put(slots, AutoExposure.REFERENCE);
        StateSlot.SKY_COLOUR.put(slots, ambient.skyColour().x, ambient.skyColour().y, ambient.skyColour().z);

        FogDefinition.Medium painted = PlayerFog.painted();
        if (painted != null) StateSlot.PAINTED_FOG.put(slots, painted.start(), painted.end());

        float reach = PlayerFog.renderDistanceBlocks();
        WaterMedia.Seen water = WaterMedia.around(client.level, camera, 1, reach);
        if (water != null) {
            WaterFrame frame = water.frame();
            WaterSettings.Waves waves = water.waves();
            StateSlot.WATER_STATED.put(slots, 1);
            StateSlot.WATER_EXTINCTION.put(slots, frame.extinction());
            StateSlot.WATER_ALBEDO.put(slots, frame.albedo());
            StateSlot.WATER_VOLUME_EXTINCTION.put(slots, frame.volumeExtinction());
            StateSlot.WATER_REACH.put(slots, reach);
            StateSlot.WAVES.put(slots, waves.enabled() ? 1 : 0, waves.depth(), waves.frequency(),
                waves.frequencyScaling(), waves.mix(), waves.octaves(), waves.pull(), waves.shape(), waves.speed(),
                waves.speedScaling());
        }
        if (VibrantVisuals.WATER.on() && shaderPackInUse()) {
            BlockPos block = camera.blockPosition();
            WaterBiomes.around(client.level, camera.position().x, camera.position().z);
            int[] origin = WaterBiomes.origin();
            StateSlot.WATER_BIOMES_ORIGIN.put(slots, origin[0] * WaterOptics.CELL, origin[1] * WaterOptics.CELL);
            WaterLight.around(client.level, block);
            BlockPos corner = WaterLight.corner();
            StateSlot.WATER_LIGHT_CORNER.put(slots, corner.getX(), corner.getY(), corner.getZ());
            WaterFrame.Light light = WaterMedia.light(client.level, camera, 1);
            StateSlot.WATER_PHASE_G.put(slots, light.g());
            StateSlot.WATER_AMBIENT.put(slots, light.ambient());
            FogDefinition.Medium fog = PlayerFog.shownWater(client.level, block);
            if (fog != null) StateSlot.WATER_FOG.put(slots, fog.start(), fog.end());
        }
        WaterMedia.Caustics caustics = settings.water().caustics();
        showCaustics(caustics.image() != null ? caustics.image() : OWN_CAUSTICS);
        StateSlot.MOTES.put(slots, MOTES.slots(client.getDeltaTracker().getGameTimeDeltaPartialTick(false)));
        StateSlot.CAUSTICS.put(slots, caustics.settings().enabled() ? 1 : 0, caustics.settings().frameLength(),
            caustics.settings().power(), caustics.settings().scale(), causticsFrames);
        return slots;
    }

    /** Hands the texture at `image` to the pack, counting its frames; nothing where it is shown already. */
    private static void showCaustics(Path image) {
        if (java.util.Objects.equals(image, causticsShown)) return;
        causticsShown = image;
        causticsFrames = 0;
        MadeImages.release(CAUSTICS);
        if (image == null) return;
        try (var in = Files.newInputStream(image)) {
            NativeImage frames = NativeImage.read(in);
            causticsFrames = frames.getHeight() / frames.getWidth();
            MadeImages.register(CAUSTICS, frames);
        } catch (IOException unreadable) {
            McAddon.LOGGER.warn("Could not read the caustics texture {}.", image);
        }
    }

    private static void write(FloatBuffer slots) {
        NativeImage image = MadeImages.pixels(STATE);
        if (image == null) {
            image = new NativeImage(NativeImage.Format.RGBA, StateSlot.COUNT, 1, false);
            MadeImages.register(STATE, image);
        }
        for (int i = 0; i < StateSlot.COUNT; i++) image.setPixelABGR(i, 0, Float.floatToRawIntBits(slots.get(i)));
        MadeImages.upload(STATE);
        framesEncoded = slots.get(StateSlot.FRAME_ENCODED.index()) > 0.5;
        // Iris looks the caustics texture up when it builds the pipeline, so some image has to hold the id.
        if (MadeImages.pixels(CAUSTICS) == null) {
            MadeImages.register(CAUSTICS, new NativeImage(NativeImage.Format.RGBA, 1, 1, true));
        }
        WeatherColumns.image();
        if (MadeImages.pixels(BRDF_TABLE) == null) MadeImages.register(BRDF_TABLE, brdfTable());
        ProbeSky.placeholders();
        showPointLightColours();
    }

    /** Hands the point lights' colours to the pack, once each time they change. */
    private static void showPointLightColours() {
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

    private static NativeImage brdfTable() {
        byte[] texels = BrdfTable.texels();
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, BrdfTable.SIZE, BrdfTable.SIZE, false);
        for (int row = 0; row < BrdfTable.SIZE; row++) {
            for (int column = 0; column < BrdfTable.SIZE; column++) {
                int at = (row * BrdfTable.SIZE + column) * 4;
                image.setPixelABGR(column, row, 0xFF000000 | (texels[at + 1] & 0xFF) << 8 | texels[at] & 0xFF);
            }
        }
        return image;
    }
}
