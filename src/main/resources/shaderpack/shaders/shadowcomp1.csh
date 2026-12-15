#version 430 compatibility

// The air's point light shadows, after shadowcomp has filed the lights and the shadow pass has marked
// the blocks that stop them. Bedrock's PopulateVolume shadows each point light in the air by its cube shadow
// atlas at the froxel's centre, a hard yes or no, and keeps no light out of the air by anything else
// (read from the Bedrock client 1.26.65.1, FINDINGS-RE 88). Here the walk of light_walk.glsl stands
// for the atlas, once a frame for each block of the voxel grid that stops no light and each light of
// its cell whose sphere reaches into the block, from the light's middle to the block's: bit i of the
// block's texel in lightReach is set where nothing stops the cell's ith light on the way, which
// pointScattered reads for every step of the march in that block.

layout(local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
const ivec3 workGroups = ivec3(16, 8, 16);

#include "/lib/state.glsl"
#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/light_walk.glsl"

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D lightCellSampler;
layout(r32ui) uniform writeonly uimage3D lightReach;
#endif

void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (!airTakesPointLights()) return;
    ivec3 block = ivec3(gl_GlobalInvocationID);
    uint reached = 0u;
    if (texelFetch(lightStopSampler, block, 0).r == 0u) {
        ivec3 cell = block / LIGHT_CELL;
        int count = min(int(texelFetch(lightCellSampler, lightSlot(cell, 0), 0).r), LIGHTS_PER_CELL);
        vec3 middle = vec3(block) + 0.5;
        for (int i = 0; i < count; i++) {
            uint entry = texelFetch(lightCellSampler, lightSlot(cell, i + 1), 0).r;
            ivec3 source = lightBlock(entry);
            float emission = lightEmission(entry);
            vec3 centre = vec3(source) + 0.5;
            vec3 nearest = clamp(centre, vec3(block), vec3(block) + 1.0);
            if (dot(nearest - centre, nearest - centre) >= emission * emission) continue;
            if (pointLightReaches(middle, source)) reached |= 1u << uint(i);
        }
    }
    imageStore(lightReach, block, uvec4(reached));
#endif
}
