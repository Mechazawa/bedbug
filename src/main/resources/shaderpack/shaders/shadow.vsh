#version 330 compatibility
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
#extension GL_ARB_shader_image_load_store : require
#endif

#include "/lib/state.glsl"
uniform mat4 gbufferModelViewInverse;
#include "/lib/cloud_cells.glsl"
#include "/lib/shadow.glsl"
#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"

uniform sampler2D gtexture;
uniform mat4 shadowModelViewInverse;
uniform vec3 cameraPosition;
uniform int renderStage;

in vec4 at_midBlock;
in vec2 mc_midTexCoord;
in vec4 mc_Entity;

out vec2 uv;
out vec4 tint;
#ifdef IRIS_FEATURE_SHADOW_CASCADES
out vec3 lightView;
#endif

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(r32ui) uniform uimage3D voxels;
layout(r32ui) uniform uimage2D lightList;
layout(r32ui) uniform uimage3D lightSeen;
layout(r8ui) uniform uimage3D lightStops;
#endif

void main() {
#ifdef IRIS_FEATURE_SHADOW_CASCADES
    lightView = (gl_ModelViewMatrix * gl_Vertex).xyz;
    gl_Position = cascadeProjection(shadowCascade) * vec4(lightView, 1.0);
    // The last cascade draws the whole render list, which the voxel grid and the light list need once;
    // the others draw only what their own box reaches.
    bool gathers = shadowCascade == shadowCascadeCount - 1;
#else
    gl_Position = vec4(shadowClip((gl_ModelViewMatrix * gl_Vertex).xyz), 1.0);
    bool gathers = true;
#endif
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    bool terrain = renderStage == MC_RENDER_STAGE_TERRAIN_SOLID || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT
        || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED;
    // The occlusion a terrain vertex brings in alpha (separateAo) goes back into the colour.
    if (terrain || renderStage == MC_RENDER_STAGE_TERRAIN_TRANSLUCENT) tint = vec4(gl_Color.rgb * gl_Color.a, 1.0);

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    bool voxel = reflections() == REFLECTIONS_RAY_TRACED;
    // Iris hands the block's light emission over in at_midBlock.w. Only the blocks Mojang's lighting
    // customisation page names are point lights (block.properties' ids 10101 to 10106); every other
    // block that sheds light is a static light, which Java's block light already carries.
    int colour = int(mc_Entity.x + 0.5) - 10100;
    bool pointLight = colour >= 1 && colour <= 6;
    int emission = partOn(PART_POINT_LIGHTS) && pointLight ? int(at_midBlock.w + 0.5) : 0;
    // Every block Java draws opaque stops a point light: on a surface under Point Lights+, and in the
    // air whenever the air takes point lights.
    bool stops = renderStage == MC_RENDER_STAGE_TERRAIN_SOLID && partOn(PART_POINT_LIGHTS)
        && (blockLightQuality() == BLOCK_LIGHT_SHADOWED || airTakesPointLights());
    if (gathers && terrain && (voxel || emission > 0 || stops)) {
        vec3 player = (shadowModelViewInverse * (gl_ModelViewMatrix * gl_Vertex)).xyz;
        ivec3 block = ivec3(floor(cameraPosition + player + at_midBlock.xyz / 64.0)) - voxelOrigin(cameraPosition);
        if (all(greaterThanEqual(block, ivec3(0))) && all(lessThan(block, VOXEL_GRID))) {
            if (voxel) {
                vec3 colour = textureLod(gtexture, mc_midTexCoord, 4.0).rgb * tint.rgb;
                float sky = clamp(((gl_TextureMatrix[1] * gl_MultiTexCoord1).y * 16.0 - 0.5) / 15.0, 0.0, 1.0);
                imageAtomicMax(voxels, block, packVoxel(vec4(colour, 0.5 + 0.5 * sky)));
            }
            if (stops) imageStore(lightStops, block, uvec4(1u));
            // Every vertex of the block gets here; the first to mark it lists its light.
            if (emission > 0 && imageAtomicExchange(lightSeen, block, 1u) == 0u) {
                int index = int(imageAtomicAdd(lightList, ivec2(0), 1u)) + 1;
                if (index < LIGHT_LIST_SIZE) imageStore(lightList, lightListTexel(index), uvec4(packLight(block, emission, colour)));
            }
        }
    }
#endif
}
