// Java's clouds as cells of Bedrock's grid, which Java draws its clouds on while this pack draws
// (FINDINGS-RE section 64): a texel of Java's cloud texture is a cell of 16 blocks, its rows start at
// z 0, one whose alpha is 10 or more holds a cloud, and the columns drift by cloudDrift() cells. The
// slab is CLOUD_THICKNESS blocks over cloudBottom(). Needs state.glsl first.
uniform sampler2D cloudCells;

const float CLOUD_CELL = 16.0; // CloudGrid.CELL
const float CLOUD_THICKNESS = 4.0;

float cloudDrift() {
    return state(SLOT_CLOUD_DRIFT);
}

float cloudBottom() {
    return state(SLOT_CLOUD_BOTTOM);
}

// Whether Java draws clouds, and how far across from the camera they reach in blocks.
bool cloudsDrawn() {
    return state(SLOT_CLOUDS_DRAWN) > 0.5;
}

float cloudReach() {
    return state(SLOT_CLOUD_REACH);
}

float cloudCellAt(ivec2 cell, ivec2 size) {
    return texelFetch(cloudCells, ivec2(mod(vec2(cell), vec2(size))), 0).a >= 10.0 / 255.0 ? 1.0 : 0.0;
}

// The cell of the grid a world place across the ground lies in, in cells and fractions of one.
vec2 cloudGrid(vec2 worldXZ) {
    return vec2(worldXZ.x / CLOUD_CELL + cloudDrift(), worldXZ.y / CLOUD_CELL);
}
