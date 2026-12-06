package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
//? if >=26.4 {
/*import com.mojang.blaze3d.pipeline.RenderPipeline;
*///?} elif >=26.3 {
/*import com.mojang.renderpearl.api.pipeline.RenderPipeline;
*///?} else {
import com.mojang.blaze3d.pipeline.RenderPipeline;
//?}
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws a pass whose texture has a physically based texture set through `surface.glsl`, a pipeline of
 * this mod's own that reads the set's normal and combined maps and lights the texel as Bedrock's
 * Vibrant Visuals does, by Java's sun and Java's light levels.
 *
 * It is the player's choice ({@link VibrantVisuals#PBR}) and gives way to an Iris shader pack, which
 * reads the same set from the labPBR sidecars. The pipeline carries no uniform block of its own, so
 * the direction of the light reaches the shader as the first column of the render type's texture
 * matrix, which the game writes for every draw and the shader reads nothing else from. Before 26
 * there is no such pipeline and nothing changes.
 */
public final class SurfaceShading {
    /** The maps a pass reads beside its colour texture. */
    public record Surface(Identifier normal, Identifier mer) {
    }

    public static final Identifier FLAT_NORMAL = McAddon.id("textures/misc/flat_normal.png");
    public static final Identifier ROUGH_SURFACE = McAddon.id("textures/misc/rough_surface.png");

    private static final Method SHADER_PACK_IN_USE = irisQuestion();
    private static final Object IRIS = irisApi();

    private SurfaceShading() {
    }

    /** Whether a pass with a texture set is drawn through this pipeline now. */
    public static boolean active() {
        return VibrantVisuals.PBR.on() && !shaderPackInUse();
    }

    private static boolean shaderPackInUse() {
        if (IRIS == null) return false;
        try {
            return (boolean) SHADER_PACK_IN_USE.invoke(IRIS);
        } catch (ReflectiveOperationException | RuntimeException unanswered) {
            return false;
        }
    }

    private static Method irisQuestion() {
        if (!FabricLoader.getInstance().isModLoaded("iris")) return null;
        try {
            return Class.forName("net.irisshaders.iris.api.v0.IrisApi").getMethod("isShaderPackInUse");
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    private static Object irisApi() {
        if (SHADER_PACK_IN_USE == null) return null;
        try {
            return SHADER_PACK_IN_USE.getDeclaringClass().getMethod("getInstance").invoke(null);
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    /** The direction the light comes from now, in the frame an entity's vertices are drawn in. */
    public static Matrix4f lightMatrix() {
        return new Matrix4f().setColumn(0, new Vector4f(SurfaceLight.lightDirection(sunAngle()), 0));
    }

    /** Java's sun angle in degrees at the camera, which Java turns the sun by as it draws the sky. */
    public static float sunAngle() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) return 0;
        //? if >=26.2 {
        net.minecraft.client.Camera camera = client.gameRenderer.mainCamera();
        //?} else {
        /*net.minecraft.client.Camera camera = client.gameRenderer.getMainCamera();
        *///?}
        return camera.attributeProbe().getValue(
            net.minecraft.world.attribute.EnvironmentAttributes.SUN_ANGLE,
            client.getDeltaTracker().getGameTimeDeltaPartialTick(false));
    }

    private static final Map<String, RenderType> TYPES = new ConcurrentHashMap<>();
    private static final net.minecraft.client.renderer.rendertype.TextureTransform LIGHT =
        new net.minecraft.client.renderer.rendertype.TextureTransform("mcaddon_surface_light",
            SurfaceShading::lightMatrix);

    //? if >=26.4 {
    /*    private static RenderPipeline pipeline(String name, boolean cull) {
        return RenderPipeline.builder()
            .withLocation(McAddon.id("pipeline/" + name))
            .withVertexShader(McAddon.id("core/surface_spirv"))
            .withFragmentShader(McAddon.id("core/surface_spirv"))
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.GLOBALS)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.FOG)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER0_SAMPLER1_SAMPLER2)
            .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
                .withUniform("NormalSampler", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("MerSampler", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
                .build())
            .withVertexBinding(0, com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY)
            .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
            .withDepthStencilState(com.mojang.renderpearl.api.pipeline.DepthStencilState.DEFAULT)
            .withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
            .withShaderDefine("ALPHA_CUTOUT", 0.1f)
            .withCull(cull)
            .build();
    }
    *///?} elif >=26.3 {
    /*    private static RenderPipeline pipeline(String name, boolean cull) {
        return RenderPipeline.builder(
                net.minecraft.client.renderer.RenderPipelines.ENTITY_SNIPPET)
            .withLocation(McAddon.id("pipeline/" + name))
            .withVertexShader(McAddon.id("core/surface_spirv"))
            .withFragmentShader(McAddon.id("core/surface_spirv"))
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER1)
            .withBindGroupLayout(com.mojang.renderpearl.api.pipeline.BindGroupLayout.builder()
                .withUniform("NormalSampler", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("MerSampler", com.mojang.renderpearl.api.pipeline.UniformType.COMBINED_IMAGE_SAMPLER)
                .build())
            .withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
            .withShaderDefine("ALPHA_CUTOUT", 0.1f)
            .withCull(cull)
            .build();
    }
    *///?} elif >=26.2 {
        private static RenderPipeline pipeline(String name, boolean cull) {
        return net.minecraft.client.renderer.RenderPipelines.register(RenderPipeline.builder(
                net.minecraft.client.renderer.RenderPipelines.ENTITY_SNIPPET)
            .withLocation(McAddon.id("pipeline/" + name))
            .withVertexShader(McAddon.id("core/surface"))
            .withFragmentShader(McAddon.id("core/surface"))
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER1)
            .withBindGroupLayout(com.mojang.blaze3d.pipeline.BindGroupLayout.builder()
                .withSampler("NormalSampler")
                .withSampler("MerSampler")
                .build())
            .withShaderDefine("ALPHA_CUTOUT", 0.1f)
            .withCull(cull)
            .build());
    }
    //?} else {
    /*    private static RenderPipeline pipeline(String name, boolean cull) {
        return net.minecraft.client.renderer.RenderPipelines.register(RenderPipeline.builder(
                net.minecraft.client.renderer.RenderPipelines.ENTITY_SNIPPET)
            .withLocation(McAddon.id("pipeline/" + name))
            .withVertexShader(McAddon.id("core/surface"))
            .withFragmentShader(McAddon.id("core/surface"))
            .withSampler("Sampler1")
            .withSampler("NormalSampler")
            .withSampler("MerSampler")
            .withShaderDefine("ALPHA_CUTOUT", 0.1f)
            .withCull(cull)
            .build());
    }
    *///?}

    private static RenderPipeline culled;
    private static RenderPipeline unculled;

    /**
     * Builds the pipelines. Before 26.3 they join the game's own list, which the shader manager
     * compiles as resources load; from 26.3 the game compiles a pipeline the first time it is used.
     */
    public static void register() {
        culled = pipeline("surface_cull", true);
        unculled = pipeline("surface", false);
    }

    /** The render type of a pass whose texture has a texture set, lit as {@link SurfaceLight} says. */
    public static RenderType renderType(Identifier texture, Surface surface, boolean cull) {
        return TYPES.computeIfAbsent(texture + " " + surface.normal() + " " + surface.mer() + " " + cull,
            key -> RenderType.create("mcaddon_surface", setup(cull ? culled : unculled)
                .withTexture("Sampler0", texture)
                .withTexture("NormalSampler", surface.normal())
                .withTexture("MerSampler", surface.mer())
                .useLightmap()
                .useOverlay()
                .affectsCrumbling()
                .setTextureTransform(LIGHT)
                .setOutline(net.minecraft.client.renderer.rendertype.RenderSetup.OutlineProperty.AFFECTS_OUTLINE)
                .createRenderSetup()));
    }

    private static net.minecraft.client.renderer.rendertype.RenderSetup.RenderSetupBuilder setup(
        RenderPipeline pipeline) {
        //? if >=26.4 {
        /*return net.minecraft.client.renderer.rendertype.RenderSetup.nonOitBuilder(pipeline);
        *///?} else {
        return net.minecraft.client.renderer.rendertype.RenderSetup.builder(pipeline);
        //?}
    }
}
