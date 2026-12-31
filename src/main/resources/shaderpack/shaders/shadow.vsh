#version 330 compatibility
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
#extension GL_ARB_shader_image_load_store : require
#endif

#include "/lib/state.glsl"
#include "/lib/common.glsl"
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

// The cutout blocks of block.properties that Bedrock draws blended.
const int NO_SUN_SHADOW = 10003;

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(r32ui) uniform uimage2D lightList;
layout(r32ui) uniform uimage3D lightSeen;
layout(r8ui) uniform uimage3D lightStops;
#endif

void main() {
    // Iris draws the map along the true light; the vertex goes back to the camera's frame and into the
    // held light's (shadow.glsl).
    vec3 lightView = (gl_ModelViewMatrix * gl_Vertex).xyz;
    vec3 fromCamera = (shadowModelViewInverse * vec4(lightView, 1.0)).xyz;
    gl_Position = vec4(shadowClip(shadowView(fromCamera)), 1.0);
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    bool terrain = renderStage == MC_RENDER_STAGE_TERRAIN_SOLID || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT
        || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED;
    // The occlusion a terrain vertex brings in alpha (separateAo) goes back into the colour.
    if (terrain || renderStage == MC_RENDER_STAGE_TERRAIN_TRANSLUCENT) tint = vec4(gl_Color.rgb * gl_Color.a, 1.0);
    // Bedrock draws its blended chunk layer into no shadow cascade (FINDINGS-RE 99). The translucent
    // blocks are shadow_water's, and these leave the map here. They still write the images below.
    if (terrain && int(mc_Entity.x + 0.5) == NO_SUN_SHADOW) gl_Position = vec4(2.0, 2.0, 2.0, 1.0);

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    bool voxel = reflections() == REFLECTIONS_RAY_TRACED;
    // Iris hands the block's light emission over in at_midBlock.w. Only the blocks VibrantPack names as
    // point lights in block.properties are; every other block that sheds light is a static light, which
    // Java's block light already carries. A block a pack's local_lighting.json names is listed too, as
    // its static block light takes its colour (point_lights.glsl).
    int flags = lightFlags(int(mc_Entity.x + 0.5));
    bool point = partOn(PART_POINT_LIGHTS) && (flags & LIGHT_POINT) != 0;
    bool tinted = (flags & LIGHT_TINTED) != 0;
    int emission = point || tinted ? int(at_midBlock.w + 0.5) : 0;
    // Every block Java draws opaque stops a point light, wherever the grid is walked toward one.
    bool stops = renderStage == MC_RENDER_STAGE_TERRAIN_SOLID && pointLightsWalked();
    if (terrain && (voxel || emission > 0 || stops)) {
        ivec3 block = ivec3(floor(cameraPosition + fromCamera + at_midBlock.xyz / 64.0)) - voxelOrigin(cameraPosition);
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
                if (index < LIGHT_LIST_SIZE) imageStore(lightList, lightListTexel(index), uvec4(packLight(block, emission, lightColourIndex(int(mc_Entity.x + 0.5)), point, tinted)));
            }
        }
    }
#endif
}
