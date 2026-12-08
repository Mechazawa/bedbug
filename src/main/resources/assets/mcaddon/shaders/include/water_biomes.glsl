// The water at a place, as WaterBiomes holds it: a map of the biome index of every cell four blocks
// a side, and a table of each biome's water, a row of eight floats each as its four bytes.
// WaterOptics.around is the same arithmetic and documents it.

struct WaterHere {
    vec3 extinction;
    vec3 albedo;
    float volumeExtinction;
};

float waterTableFloat(sampler2D table, int row, int column) {
    uvec4 bytes = uvec4(round(texelFetch(table, ivec2(column, row), 0) * 255.0));
    return uintBitsToFloat(bytes.r | (bytes.g << 8u) | (bytes.b << 16u) | (bytes.a << 24u));
}

// `place` is the position across in blocks, taken modulo the map's width in blocks or not, and
// `cells` that width in cells. False where none of the four cells around holds water.
bool waterAround(sampler2D map, sampler2D table, vec2 place, float cells, out WaterHere water) {
    water = WaterHere(vec3(0.0), vec3(0.0), 0.0);
    vec2 across = place / 4.0 - 0.5;
    vec2 base = floor(across);
    vec2 past = across - base;
    float total = 0.0;
    for (int corner = 0; corner < 4; corner++) {
        vec2 side = vec2(corner & 1, corner >> 1);
        vec2 share = mix(1.0 - past, past, side);
        float weight = share.x * share.y;
        // GLSL leaves the integer remainder of a negative number undefined, so the cell wraps by the
        // floored float modulo.
        ivec2 texel = ivec2(mod(base + side, cells));
        int row = int(round(texelFetch(map, texel, 0).r * 255.0));
        if (weight <= 0.0 || waterTableFloat(table, row, 0) < 0.5) continue;
        water.extinction += weight * vec3(waterTableFloat(table, row, 1), waterTableFloat(table, row, 2),
            waterTableFloat(table, row, 3));
        water.albedo += weight * vec3(waterTableFloat(table, row, 4), waterTableFloat(table, row, 5),
            waterTableFloat(table, row, 6));
        water.volumeExtinction += weight * waterTableFloat(table, row, 7);
        total += weight;
    }
    if (total <= 0.0) return false;
    water.extinction /= total;
    water.albedo /= total;
    water.volumeExtinction /= total;
    return true;
}
