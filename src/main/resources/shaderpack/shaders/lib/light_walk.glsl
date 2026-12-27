// Walking the voxel grid toward a point light: the stand-in for Bedrock's shadow atlas of a light.
// Needs voxels.glsl first.

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(r8ui) uniform readonly uimage3D lightStops;

// The most block faces a walk toward a light crosses: a straight line crosses a face for each block of
// its Manhattan length, and a light of emission 15 reaches lightRadius(15), 53.2 blocks.
const int LIGHT_WALK = 56;

// Whether the light in `source` reaches `from` (in blocks from the grid's corner, a little off the
// surface) with no block that stops light between them. The walk crosses the grid a block face at a
// time along the straight line to the light's middle, as Bedrock's shadow map of the light holds the
// nearest occluder along that line, and leaves out the block it starts in and the light's own block.
bool pointLightReaches(vec3 from, ivec3 source) {
    vec3 direction = vec3(source) + 0.5 - from;
    ivec3 cell = ivec3(floor(from));
    ivec3 stepTo = ivec3(sign(direction));
    vec3 across = abs(1.0 / max(abs(direction), vec3(1e-6)));
    vec3 next = (vec3(stepTo) * (vec3(cell) - from) + (vec3(stepTo) * 0.5 + 0.5)) * across;
    if (cell == source) return true;
    for (int steps = 0; steps < LIGHT_WALK; steps++) {
        if (next.x < next.y && next.x < next.z) {
            next.x += across.x;
            cell.x += stepTo.x;
        } else if (next.y < next.z) {
            next.y += across.y;
            cell.y += stepTo.y;
        } else {
            next.z += across.z;
            cell.z += stepTo.z;
        }
        if (cell == source || any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, VOXEL_GRID))) return true;
        if (imageLoad(lightStops, cell).r != 0u) return false;
    }
    return true;
}
#endif
