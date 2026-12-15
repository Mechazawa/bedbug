#version 430 compatibility

// Files the lights the shadow pass listed under the cells of light_cells.glsl: one thread a cell, which
// keeps the LIGHTS_PER_CELL lights nearest the cell's middle among those whose sphere reaches into the
// cell, nearest first, as Bedrock's ClusterLights keeps a cluster's nearest (FINDINGS-RE 68.4). Two
// lights at the same distance are ordered by their packed entry, so a cell holds the same lights in
// the same order every frame, whatever order the shadow pass met them in.

layout(local_size_x = 4, local_size_y = 4, local_size_z = 4) in;
const ivec3 workGroups = ivec3(4, 2, 4);

#include "/lib/state.glsl"
#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(r32ui) uniform readonly uimage2D lightList;
layout(r32ui) uniform writeonly uimage3D lightCells;
#endif

void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    ivec3 cell = ivec3(gl_GlobalInvocationID);
    int listed = min(int(imageLoad(lightList, ivec2(0)).r), LIGHT_LIST_SIZE - 1);
    // Twice the cell's middle, so every distance below is a whole number and the order exact.
    ivec3 middle = cell * (2 * LIGHT_CELL) + LIGHT_CELL;
    vec3 corner = vec3(cell * LIGHT_CELL);
    int distances[LIGHTS_PER_CELL];
    uint entries[LIGHTS_PER_CELL];
    for (int i = 0; i < LIGHTS_PER_CELL; i++) {
        distances[i] = 0;
        entries[i] = 0u;
    }
    int count = 0;
    for (int i = 1; i <= listed; i++) {
        uint entry = imageLoad(lightList, lightListTexel(i)).r;
        ivec3 source = lightBlock(entry);
        float emission = lightEmission(entry);
        vec3 centre = vec3(source) + 0.5;
        vec3 nearest = clamp(centre, corner, corner + float(LIGHT_CELL));
        if (dot(nearest - centre, nearest - centre) >= emission * emission) continue;
        ivec3 apart = source * 2 + 1 - middle;
        int distance = apart.x * apart.x + apart.y * apart.y + apart.z * apart.z;
        if (count == LIGHTS_PER_CELL && (distance > distances[count - 1]
            || distance == distances[count - 1] && entry > entries[count - 1])) continue;
        // Insert in order, dropping the farthest once the cell is full.
        int at = min(count, LIGHTS_PER_CELL - 1);
        while (at > 0 && (distances[at - 1] > distance || distances[at - 1] == distance && entries[at - 1] > entry)) {
            distances[at] = distances[at - 1];
            entries[at] = entries[at - 1];
            at--;
        }
        distances[at] = distance;
        entries[at] = entry;
        count = min(count + 1, LIGHTS_PER_CELL);
    }
    imageStore(lightCells, lightSlot(cell, 0), uvec4(uint(count)));
    for (int i = 0; i < count; i++) imageStore(lightCells, lightSlot(cell, i + 1), uvec4(entries[i]));
#endif
}
