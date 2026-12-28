// The water at a place, as WaterBiomes holds it: Bedrock's map of the biome index of 32 by 32 cells
// sixteen blocks a side, centred on a corner of the lattice, and a table of each biome's water, a
// row of floats each as its four bytes. WaterOptics.around is the same arithmetic and documents it.

struct WaterHere {
    vec3 extinction;
    vec3 albedo;
    float volumeExtinction;
};

// The table rows of the four cells a place blends, and the share of each. A cell whose biome holds
// no water has a share of nothing, and the others share its weight.
struct WaterCells {
    int rows[4];
    float shares[4];
};

const float WATER_CELL = 16.0; // WaterOptics.CELL
const int WATER_CELLS = 32; // WaterBiomes.CELLS

float waterTableFloat(sampler2D table, int row, int column) {
    uvec4 bytes = uvec4(round(texelFetch(table, ivec2(column, row), 0) * 255.0));
    return uintBitsToFloat(bytes.r | (bytes.g << 8u) | (bytes.b << 16u) | (bytes.a << 24u));
}

// `place` is the position across in blocks and `origin` the corner the map is centred on. The cell a
// place lies in and the ones one further along x and z, each mixed by how far the place lies into its
// cell, as Bedrock's water shaders read the map. A cell past the map is its edge cell. False where
// none of the four holds water.
bool waterCellsAround(sampler2D map, sampler2D table, vec2 place, vec2 origin, out WaterCells cells) {
    vec2 across = (place - origin) / WATER_CELL;
    vec2 base = floor(across);
    vec2 past = across - base;
    float total = 0.0;
    for (int corner = 0; corner < 4; corner++) {
        ivec2 side = ivec2(corner & 1, corner >> 1);
        vec2 share = mix(1.0 - past, past, vec2(side));
        ivec2 texel = clamp(ivec2(base) + WATER_CELLS / 2 + side, 0, WATER_CELLS - 1);
        int row = int(round(texelFetch(map, texel, 0).r * 255.0));
        bool held = waterTableFloat(table, row, 0) > 0.5;
        cells.rows[corner] = row;
        cells.shares[corner] = held ? share.x * share.y : 0.0;
        total += cells.shares[corner];
    }
    if (total <= 0.0) return false;
    for (int corner = 0; corner < 4; corner++) cells.shares[corner] /= total;
    return true;
}

// The table's float `column` blended over the cells.
float waterBlended(sampler2D table, WaterCells cells, int column) {
    float sum = 0.0;
    for (int corner = 0; corner < 4; corner++) {
        if (cells.shares[corner] > 0.0) sum += cells.shares[corner] * waterTableFloat(table, cells.rows[corner], column);
    }
    return sum;
}

WaterHere waterOf(sampler2D table, WaterCells cells) {
    return WaterHere(vec3(waterBlended(table, cells, 1), waterBlended(table, cells, 2), waterBlended(table, cells, 3)),
        vec3(waterBlended(table, cells, 4), waterBlended(table, cells, 5), waterBlended(table, cells, 6)),
        waterBlended(table, cells, 7));
}
