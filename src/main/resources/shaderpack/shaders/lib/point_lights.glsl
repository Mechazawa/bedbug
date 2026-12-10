// Reading the light cells: what Bedrock's point lights give a surface and the air. Needs
// light_cells.glsl, surface.glsl and common.glsl first, and the pass's `javaLightmap`.

// The colours of block.properties' ids 10101 to 10106 as Bedrock gives them, the bytes over 255 that
// Bedrock does not decode, as it uses a lighting file's colours. Any other block
// that sheds light takes the colour of Java's full block light, less what Java's map holds where no
// light reaches, at a brightest channel of one as Bedrock's colours are.
vec3 pointLightColour(int index) {
    const vec3 BEDROCK[6] = vec3[](vec3(0xEF, 0xE3, 0x9D), vec3(0xFF, 0x00, 0x00), vec3(0xFF, 0xFF, 0xFF),
        vec3(0xCE, 0x81, 0x33), vec3(0x00, 0xFF, 0xFF), vec3(0xB8, 0xEF, 0x8D));
    if (index > 0) return BEDROCK[min(index, 6) - 1] / 255.0;
    vec3 java = max(decodeGamma(texture(javaLightmap, vec2(15.5, 0.5) / 16.0).rgb)
        - decodeGamma(texture(javaLightmap, vec2(0.5) / 16.0).rgb), 0.0);
    return java / max(max(java.r, max(java.g, java.b)), 1e-4);
}

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D lightCellSampler;

// How many lights the cell holding `at` (in blocks from the grid's corner) lists, none outside the grid.
int lightsAround(vec3 at, out ivec3 cell) {
    ivec3 block = ivec3(floor(at));
    cell = block / LIGHT_CELL;
    if (any(lessThan(block, ivec3(0))) || any(greaterThanEqual(block, VOXEL_GRID))) return 0;
    return min(int(texelFetch(lightCellSampler, lightSlot(cell, 0), 0).r), LIGHTS_PER_CELL);
}

// The light of the cell's `slot`th light at `at`: its colour times surface_point_light, with the way
// toward it.
vec3 pointLightAt(ivec3 cell, int slot, vec3 at, out vec3 toward) {
    uint entry = texelFetch(lightCellSampler, lightSlot(cell, slot + 1), 0).r;
    vec3 centre = vec3(uvec3(entry, entry >> 7u, entry >> 13u) & uvec3(127u, 63u, 127u)) + 0.5;
    toward = centre - at;
    float distanceSquared = dot(toward, toward);
    toward *= inversesqrt(max(distanceSquared, 1e-6));
    float emission = float(entry >> 20u & 15u);
    return pointLightColour(int(entry >> 24u)) * surface_point_light(emission, distanceSquared);
}

// What every point light reaching `at` gives a surface there, by the BRDF the sun's light takes.
// The normal and the view are in world axes. The cell is the one a sixteenth of a block off the
// surface along its normal: a face lying on the boundary of two cells, or of the grid, otherwise takes
// either cell from one pixel to the next, as the depth it was read back from rounds.
vec3 pointLit(vec3 at, vec3 albedo, vec3 normal, vec3 view, vec3 mer) {
    ivec3 cell;
    int count = lightsAround(at + normal / 16.0, cell);
    vec3 lit = vec3(0.0);
    for (int i = 0; i < count; i++) {
        vec3 toward;
        vec3 light = pointLightAt(cell, i, at, toward);
        if (any(greaterThan(light, vec3(0.0)))) lit += surface_direct(albedo, normal, view, toward, mer, light);
    }
    return lit;
}

// What every point light reaching `at` scatters along `direction` in air of phase `g`, in the units
// of state.glsl's directionalLight, whose noon sun of SURFACE_SUN_LUX is π.
vec3 pointScattered(vec3 at, vec3 direction, float g) {
    ivec3 cell;
    int count = lightsAround(at, cell);
    vec3 scattered = vec3(0.0);
    for (int i = 0; i < count; i++) {
        vec3 toward;
        vec3 light = pointLightAt(cell, i, at, toward);
        scattered += light * henyeyGreenstein(g, dot(direction, toward));
    }
    return scattered * 3.14159265 / SURFACE_DIRECT;
}
#endif
