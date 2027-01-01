#version 430 compatibility

// The point lights' shadows on the voxel grid, after shadowcomp has filed the lights and the shadow
// pass has marked the blocks that stop them. Bedrock's PopulateVolume shadows each point light in the
// air by its cube shadow atlas at the froxel's centre, a hard yes or no, and keeps no light out of the
// air by anything else (read from the Bedrock client 1.26.65.1, FINDINGS-RE 88). Here the walk of
// light_walk.glsl stands for the atlas, once a frame for each block of the voxel grid and each point
// light of its cell whose light reaches into the block, from the block's middle to the light's, leaving
// the block itself out: bit i of the red of the block's texel in lightReach is set where nothing stops the
// cell's ith light on the way. pointScattered reads it for every step of the air's march in that block,
// and pointLit for a surface past Java's reach. Where Java's light of a point light, or of a block whose
// static light takes a colour, reaches the block, bit i of the green is set where the light reaches the
// block along the straight line or round a corner along a path of the Manhattan length that crosses the
// axes one after another (pointLightReachesRound), which pointLit and staticBlockLight read near the light.

layout(local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
const ivec3 workGroups = ivec3(16, 8, 16);

#include "/lib/state.glsl"
#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/light_walk.glsl"

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(r32ui) uniform readonly uimage3D lightCells;
layout(rg32ui) uniform writeonly uimage3D lightReach;
#endif

void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (!gridWalked()) return;
    bool points = pointLightsWalked();
    ivec3 block = ivec3(gl_GlobalInvocationID);
    ivec3 cell = block / LIGHT_CELL;
    int count = min(int(imageLoad(lightCells, lightSlot(cell, 0)).r), LIGHTS_PER_CELL);
    vec3 middle = vec3(block) + 0.5;
    uint reached = 0u;
    uint rounded = 0u;
    for (int i = 0; i < count; i++) {
        uint entry = imageLoad(lightCells, lightSlot(cell, i + 1)).r;
        ivec3 source = lightBlock(entry);
        float apart = manhattanToBox(source, vec3(block), vec3(block) + 1.0);
        float emission = lightEmission(entry);
        bool point = points && isPointLight(entry);
        bool far = point && apart < lightRadius(emission);
        bool near = (point || isTintedLight(entry)) && apart < emission;
        if (!far && !near) continue;
        bool straight = pointLightReaches(middle, source);
        if (far && straight) reached |= 1u << uint(i);
        if (near && (straight || pointLightReachesRound(block, source))) rounded |= 1u << uint(i);
    }
    imageStore(lightReach, block, uvec4(reached, rounded, 0u, 0u));
#endif
}
