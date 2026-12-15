// Bedrock's point lights: every block shedding light in the grid voxels.glsl lays round the camera.
// The shadow pass lists each once in lightList, in whatever order its vertices run, and shadowcomp
// files under each cell of LIGHT_CELL blocks a side the LIGHTS_PER_CELL lights (Bedrock's
// lights_per_cluster) nearest the cell's middle whose light reaches into it, as Bedrock's clustering
// keeps a cluster's nearest. A cell's first slot counts its lights, the others hold one each, nearest
// first. Needs voxels.glsl first.
const int LIGHT_CELL = 8;
const ivec3 LIGHT_CELLS = VOXEL_GRID / LIGHT_CELL;
const int LIGHTS_PER_CELL = 24;
const int LIGHT_SLOTS = LIGHTS_PER_CELL + 1;

// lightList: texel 0 counts the lights the shadow pass met, texel i holds the ith, LIGHT_LIST_WIDTH a
// row. A light past the last texel is left out.
const int LIGHT_LIST_WIDTH = 64;
const int LIGHT_LIST_SIZE = LIGHT_LIST_WIDTH * LIGHT_LIST_WIDTH;

ivec2 lightListTexel(int index) {
    return ivec2(index % LIGHT_LIST_WIDTH, index / LIGHT_LIST_WIDTH);
}

ivec3 lightSlot(ivec3 cell, int slot) {
    return ivec3(cell.xy, cell.z * LIGHT_SLOTS + slot);
}

// The block in the grid, its emission and the index of its colour, in 32 bits.
uint packLight(ivec3 block, int emission, int colour) {
    return uint(block.x) | uint(block.y) << 7u | uint(block.z) << 13u | uint(emission) << 20u | uint(colour) << 24u;
}

// The block in the grid a packed light stands in.
ivec3 lightBlock(uint entry) {
    return ivec3(uvec3(entry, entry >> 7u, entry >> 13u) & uvec3(127u, 63u, 127u));
}

// The emission of a packed light, its reach in blocks.
float lightEmission(uint entry) {
    return float(entry >> 20u & 15u);
}
