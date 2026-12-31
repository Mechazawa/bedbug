package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.client.integration.IrisIntegration;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

/**
 * Bedbug Vibrant, the Iris shader pack that draws what Java's own renderer cannot: the parts of
 * Vibrant Visuals that need a sun shadow map or the terrain shader.
 *
 * The pack ships in the jar and {@link VibrantPackFiles} copies it into Iris's `shaderpacks` folder
 * as the client starts, so the player picks it in Iris's own shader pack screen. Its programs never
 * change; {@link VibrantState} hands them what the active add-ons and the options state.
 */
public final class VibrantPack {
    public static final String NAME = "Bedbug Vibrant";

    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");
    /** Iris before 1.12 has no Vulkan backend and ends the game as it starts on Vulkan. */
    private static final boolean IRIS_ON_VULKAN = !IRIS || VibrantPack.class.getClassLoader()
        .getResource("net/irisshaders/iris/vulkan/VulkanShaderCompiler.class") != null;

    private VibrantPack() {
    }

    public static void register() {
        if (!IRIS) return;
        VibrantPackFiles.install();
        BlockAtlasMips.register();
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            VibrantState.tick(client);
            IrisPackSwitch.remind(client);
        });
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
     * Whether Iris is drawing Bedbug Vibrant's shadow map in first person and entity `id` is the one the
     * camera belongs to, whose held items Bedrock casts no shadow of there (FINDINGS-RE section 122.4).
     */
    public static boolean leavesOutHeldItemsOf(int id) {
        if (!drawingShadows()) return false;
        net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.world.entity.Entity camera = client.getCameraEntity();
        return client.options.getCameraType().isFirstPerson() && camera != null && camera.getId() == id;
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
     * Names every add-on block and every point light block to the pack ({@link PointLightBlocks}), and
     * has Iris read the pack again when the names changed while Iris has it chosen, with a world open
     * or not: Iris reads `block.properties` only as it loads the pack, and opening a world reuses that
     * load. Only an add-on block's textures carry Bedbug's own marks in their labPBR sidecars: an edge
     * form heightmap texel in `_n` and a tint mask in `_s` (`AlphaMaskedTint`). A labPBR resource
     * pack's own sidecars for the game's blocks hold ambient occlusion and porosity in the same
     * channels.
     */
    public static void follow() {
        if (IRIS && VibrantPackFiles.nameBlocks() && IrisIntegration.chosen(NAME)) {
            Minecraft.getInstance().execute(IrisIntegration::reload);
        }
    }
}
