#version 330 compatibility
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
#extension GL_ARB_shader_image_load_store : require
#endif

#include "/lib/shadow.glsl"
#include "/lib/state.glsl"
#include "/lib/voxels.glsl"

uniform sampler2D gtexture;
uniform mat4 shadowModelViewInverse;
uniform vec3 cameraPosition;
uniform int renderStage;

in vec4 at_midBlock;
in vec2 mc_midTexCoord;

out vec2 uv;
out vec4 tint;

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(rgba8) uniform writeonly image3D voxels;
#endif

void main() {
    gl_Position = ftransform();
    gl_Position.xyz = shadowDistort(gl_Position.xyz);
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    bool terrain = renderStage == MC_RENDER_STAGE_TERRAIN_SOLID || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT
        || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED;
    if (terrain && reflections() == REFLECTIONS_RAY_TRACED) {
        vec3 player = (shadowModelViewInverse * (gl_ModelViewMatrix * gl_Vertex)).xyz;
        ivec3 block = ivec3(floor(cameraPosition + player + at_midBlock.xyz / 64.0)) - voxelOrigin(cameraPosition);
        if (all(greaterThanEqual(block, ivec3(0))) && all(lessThan(block, VOXEL_GRID))) {
            vec3 colour = textureLod(gtexture, mc_midTexCoord, 4.0).rgb * gl_Color.rgb;
            float sky = clamp(((gl_TextureMatrix[1] * gl_MultiTexCoord1).y * 16.0 - 0.5) / 15.0, 0.0, 1.0);
            imageStore(voxels, block, vec4(colour, 0.5 + 0.5 * sky));
        }
    }
#endif
}
