// Walking the voxel grid toward a point light: the stand-in for Bedrock's shadow atlas of a light.
// Needs voxels.glsl first.

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(r8ui) uniform readonly uimage3D lightStops;

// The most block faces a walk toward a light crosses: a straight line crosses a face for each block of
// its Manhattan length, and a light of emission 15 reaches lightRadius(15), 53.2 blocks.
const int LIGHT_WALK = 56;
// The most blocks a path round a corner takes along one axis: Java's light reaches 15 blocks.
const int LIGHT_PATH = 15;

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

// Whether the light in `source` reaches the block `from` along a path of blocks of the Manhattan
// length between them that crosses the axes of the unit steps `first`, `second` and `third` in turn,
// with no block that stops light on the way, leaving out `from` itself and the light's own block.
// Java's light that reaches a block at its emission less the Manhattan distance came along a path of
// that length.
bool pointLightReachesAlong(ivec3 from, ivec3 source, ivec3 first, ivec3 second, ivec3 third) {
    ivec3 block = from;
    for (int leg = 0; leg < 3; leg++) {
        ivec3 unit = leg == 0 ? first : leg == 1 ? second : third;
        int along = unit.x * (source.x - block.x) + unit.y * (source.y - block.y) + unit.z * (source.z - block.z);
        ivec3 step = unit * (along < 0 ? -1 : 1);
        for (int taken = 0; taken < LIGHT_PATH && taken < abs(along); taken++) {
            block += step;
            if (block == source) return true;
            if (any(lessThan(block, ivec3(0))) || any(greaterThanEqual(block, VOXEL_GRID))) return true;
            if (imageLoad(lightStops, block).r != 0u) return false;
        }
    }
    return true;
}

// Whether the light in `source` reaches the block `from` along any of the six paths of
// pointLightReachesAlong.
bool pointLightReachesRound(ivec3 from, ivec3 source) {
    ivec3 x = ivec3(1, 0, 0);
    ivec3 y = ivec3(0, 1, 0);
    ivec3 z = ivec3(0, 0, 1);
    return pointLightReachesAlong(from, source, x, y, z) || pointLightReachesAlong(from, source, x, z, y)
        || pointLightReachesAlong(from, source, y, x, z) || pointLightReachesAlong(from, source, y, z, x)
        || pointLightReachesAlong(from, source, z, x, y) || pointLightReachesAlong(from, source, z, y, x);
}
#endif
