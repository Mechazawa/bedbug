// Reading the light cells: what Bedrock's point lights give a surface and the air. Needs
// light_cells.glsl, surface.glsl and common.glsl first.

// The colours of block.properties' ids 10101 to 10106 as Bedrock gives them, the bytes over 255 that
// Bedrock does not decode, as it uses a lighting file's colours. No other block is a point light.
vec3 pointLightColour(int index) {
    const vec3 BEDROCK[6] = vec3[](vec3(0xEF, 0xE3, 0x9D), vec3(0xFF, 0x00, 0x00), vec3(0xFF, 0xFF, 0xFF),
        vec3(0xCE, 0x81, 0x33), vec3(0x00, 0xFF, 0xFF), vec3(0xB8, 0xEF, 0x8D));
    return BEDROCK[clamp(index, 1, 6) - 1] / 255.0;
}

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D lightCellSampler;
uniform usampler3D lightStopSampler;

// The most block faces a walk toward a light crosses: a light reaches 15 blocks, so a straight line to
// it crosses no more than 27 faces.
const int LIGHT_WALK = 30;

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
        if (texelFetch(lightStopSampler, cell, 0).r != 0u) return false;
    }
    return true;
}

// How many lights the cell holding `at` (in blocks from the grid's corner) lists, none outside the grid.
int lightsAround(vec3 at, out ivec3 cell) {
    ivec3 block = ivec3(floor(at));
    cell = block / LIGHT_CELL;
    if (any(lessThan(block, ivec3(0))) || any(greaterThanEqual(block, VOXEL_GRID))) return 0;
    return min(int(texelFetch(lightCellSampler, lightSlot(cell, 0), 0).r), LIGHTS_PER_CELL);
}

// The light of the cell's `slot`th light at `at`: its colour times surface_point_light, with the way
// toward it, its block and its emission.
vec3 pointLightAt(ivec3 cell, int slot, vec3 at, out vec3 toward, out ivec3 source, out float emission) {
    uint entry = texelFetch(lightCellSampler, lightSlot(cell, slot + 1), 0).r;
    source = ivec3(uvec3(entry, entry >> 7u, entry >> 13u) & uvec3(127u, 63u, 127u));
    vec3 centre = vec3(source) + 0.5;
    toward = centre - at;
    float distanceSquared = dot(toward, toward);
    toward *= inversesqrt(max(distanceSquared, 1e-6));
    emission = float(entry >> 20u & 15u);
    return pointLightColour(int(entry >> 24u)) * surface_point_light(emission, distanceSquared);
}

// What every point light reaching `at` gives a surface there, by the BRDF the sun's light takes.
// The normal and the view are in world axes. The cell is the one a sixteenth of a block off the
// surface along its normal: a face lying on the boundary of two cells, or of the grid, otherwise takes
// either cell from one pixel to the next, as the depth it was read back from rounds.
//
// The block light Java spread decides whether a light reaches the surface. Java's light falls one
// level a block along the shortest open way, so a light of level L a Manhattan distance d from the
// point in front of the face gives it about L - d where nothing stands between them, and no more than
// L - d - 2 where a wall does. The face's block light `blockLevel` (0 to 15), as its corners blend it,
// may fall a level short of that, so the light fades out between one and two levels short and is gone
// behind a wall. Java's light also reaches nothing past d = L, where a point light still reaches L
// blocks in a straight line, so the light fades out over the outer half of L in d too. Both are
// measured from the point, so neither steps at a block's edge.
//
// Under Point Lights+ (`shadowed`) a light that a block stops on its way to the point a twentieth of a
// block in front of the face (`face`, the face's own normal) also gives it nothing.
vec3 pointLit(vec3 at, vec3 face, vec3 albedo, vec3 normal, vec3 view, vec3 mer, float blockLevel, bool shadowed) {
    ivec3 cell;
    int count = lightsAround(at + normal / 16.0, cell);
    vec3 front = at + normal * 0.5;
    vec3 lit = vec3(0.0);
    for (int i = 0; i < count; i++) {
        vec3 toward;
        ivec3 source;
        float emission;
        vec3 light = pointLightAt(cell, i, at, toward, source, emission);
        vec3 apart = abs(vec3(source) + 0.5 - front);
        float reach = emission - (apart.x + apart.y + apart.z);
        float share = clamp(blockLevel + 2.0 - reach, 0.0, 1.0) * smoothstep(0.0, 0.5 * emission, reach);
        if (share > 0.0 && any(greaterThan(light, vec3(0.0)))
            && (!shadowed || pointLightReaches(at + face / 20.0, source))) {
            lit += surface_direct(albedo, normal, view, toward, mer, light * share, 1.0, vec2(0.0));
        }
    }
    return lit;
}

// What every point light reaching `at` scatters along `direction` in air of phase `g`, in the units
// of state.glsl's directionalLight, whose noon sun of SURFACE_SUN_LUX is π. `blockLevel` is Java's
// block light (0 to 15) in the block holding `at`, or below nothing where it is not known, which
// scatters no point light. A light reaches the air as pointLit lets it reach a surface, measured from
// `at` itself, so the air behind a wall from a light takes none of it.
vec3 pointScattered(vec3 at, vec3 direction, float g, float blockLevel) {
    if (blockLevel < 0.0) return vec3(0.0);
    ivec3 cell;
    int count = lightsAround(at, cell);
    vec3 scattered = vec3(0.0);
    for (int i = 0; i < count; i++) {
        vec3 toward;
        ivec3 source;
        float emission;
        vec3 light = pointLightAt(cell, i, at, toward, source, emission);
        vec3 apart = abs(vec3(source) + 0.5 - at);
        float reach = emission - (apart.x + apart.y + apart.z);
        float share = clamp(blockLevel + 2.0 - reach, 0.0, 1.0) * smoothstep(0.0, 0.5 * emission, reach);
        scattered += light * share * henyeyGreenstein(g, dot(direction, toward));
    }
    return scattered * 3.14159265 / SURFACE_DIRECT;
}
#endif
