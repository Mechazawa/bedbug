// Reading the light cells: what Bedrock's point lights give a surface and the air. Needs
// light_cells.glsl, light_walk.glsl, surface.glsl and common.glsl first.

// The colour of a listed light by the index its block's id carries (lightColourIndex): the bytes over 255,
// which Bedrock does not decode, as it uses a lighting file's colours. VibrantPack writes them from the
// active packs' local_lighting.json over the colours Mojang's lighting customisation page gives.
uniform sampler2D pointLightColours;

vec3 pointLightColour(int index) {
    return texelFetch(pointLightColours, ivec2(index, 0), 0).rgb;
}

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(r32ui) uniform readonly uimage3D lightCells;
layout(rg32ui) uniform readonly uimage3D lightReach;

// How many lights the cell holding `at` (in blocks from the grid's corner) lists, none outside the grid.
int lightsAround(vec3 at, out ivec3 cell) {
    ivec3 block = ivec3(floor(at));
    cell = block / LIGHT_CELL;
    if (any(lessThan(block, ivec3(0))) || any(greaterThanEqual(block, VOXEL_GRID))) return 0;
    return min(int(imageLoad(lightCells, lightSlot(cell, 0)).r), LIGHTS_PER_CELL);
}

// The light of the cell's `slot`th light at `at`: its colour times surface_point_light at the
// Manhattan distance, as Bedrock's `ManhattanDistAttenuationEnabled` is 1 (FINDINGS-RE 14.3, 116.4.7
// and 117.6.6), with the way toward it, its block and its emission. A listed light that is no point
// light this frame gives nothing.
vec3 pointLightAt(ivec3 cell, int slot, vec3 at, out vec3 toward, out ivec3 source, out float emission) {
    uint entry = imageLoad(lightCells, lightSlot(cell, slot + 1)).r;
    if (!isPointLight(entry)) return vec3(0.0);
    source = lightBlock(entry);
    vec3 centre = vec3(source) + 0.5;
    toward = centre - at;
    vec3 across = abs(toward);
    float manhattan = across.x + across.y + across.z;
    toward *= inversesqrt(max(dot(toward, toward), 1e-6));
    emission = lightEmission(entry);
    return pointLightColour(lightColour(entry)) * surface_point_light(emission, manhattan * manhattan);
}

// What every point light reaching `at` gives a surface there, by the BRDF the sun's light takes.
// The normal and the view are in world axes. The cell is the one a sixteenth of a block off the
// surface along its normal: a face lying on the boundary of two cells, or of the grid, otherwise takes
// either cell from one pixel to the next, as the depth it was read back from rounds.
//
// Near the light, Java's block light and the voxel grid decide together whether it reaches a surface.
// Java's light falls one level a block along the shortest open way, so a light of level L a Manhattan
// distance d from the point in front of the face gives it about L - d where nothing stands between them,
// and no more than L - d - 2 where a wall does. The face's block light `blockLevel` (0 to 15), as its
// corners blend it, may fall a level short of that, so the light fades out between one and two levels
// short and is gone behind a wall. A face's level may also come from a brighter light, which says nothing
// of this one, so the light must also reach the block in front of the face along the straight line or
// along a path of the Manhattan length that crosses the axes one after another (`lightReach`'s green, shadowcomp1),
// the way Java's light reaches L - d. A light buried in rock reaches no face of a cave that way, and a
// light round a corner of a room does. Java's light reaches nothing past d = L, where a point light reaches
// lightRadius, so over the outer half of L the straight walk of shadowcomp1 takes over: whether nothing
// stops the light on its way to the middles of the blocks round the point a sixteenth of a block in front
// of the face (`lightReach`'s red). Each grid answer is blended between the eight nearest middles as a texture
// is between its texels (WalkedAround), leaving out the blocks that stop light, so the blend never reaches
// past a wall. Both are measured from points, so neither steps at a block's edge.
//
// Under Point Lights+ (`shadowed`) a light that a block stops on its way to the point a twentieth of a
// block in front of the face (`face`, the face's own normal) gives the face's front nothing.
//
// A texel with a subsurface share `subsurface` takes each light's wrap and back term as it takes the
// sun's (FINDINGS-RE section 91.1, read from the Bedrock client 1.26.65.1). The light from behind comes
// through at Bedrock's 1 - smoothstep(t), t the blocks between the texel and the nearest surface to the
// light. Under Point Lights+ that is the voxel walk from a twentieth of a block inside the face, which
// leaves the texel's own block out: a block of the grid stops light whole and is a block thick, so any
// other block on the way lets nothing through, and none lets all of it through. Under Point Lights,
// which shades nothing, all of it comes through. The light from behind is gated by Java's block light
// too, against the point half a block behind the face: Java's light reaches the face round the texel's
// own block, so up to BACK_SLACK levels short of a straight line through it, and from behind a wall
// it reaches far shorter or not at all. It fades out over the outer half of Java's reach, as the walk
// from the block in front of the face says nothing of the way behind it.
const float BACK_SLACK = 4.0;

// The levels a light of `emission` at `source` would still have at `point` were Java's light to spread
// in a straight line: its emission less the Manhattan distance from its middle.
float pointReach(ivec3 source, float emission, vec3 point) {
    vec3 apart = abs(vec3(source) + 0.5 - point);
    return emission - (apart.x + apart.y + apart.z);
}

// The walk's answers of the eight blocks whose middles stand round a point, with the share each takes of
// it: trilinear, and nothing for a block that stops light or lies outside the grid.
struct WalkedAround {
    ivec3 blocks[8];
    uint reached[8];
    uint rounded[8];
    float weights[8];
};

WalkedAround walkedAround(vec3 point) {
    WalkedAround around;
    vec3 low = point - 0.5;
    ivec3 base = ivec3(floor(low));
    vec3 share = low - vec3(base);
    for (int corner = 0; corner < 8; corner++) {
        ivec3 step = ivec3(corner & 1, corner >> 1 & 1, corner >> 2 & 1);
        ivec3 block = base + step;
        vec3 along = mix(1.0 - share, share, vec3(step));
        bool inGrid = all(greaterThanEqual(block, ivec3(0))) && all(lessThan(block, VOXEL_GRID));
        bool open = inGrid && imageLoad(lightStops, block).r == 0u;
        around.blocks[corner] = block;
        uvec2 walks = open ? imageLoad(lightReach, block).rg : uvec2(0u);
        around.reached[corner] = walks.r;
        around.rounded[corner] = walks.g;
        around.weights[corner] = open ? along.x * along.y * along.z : 0.0;
    }
    return around;
}

// The share of the walks round a point that found nothing stopping `entry`, the `slot`th light of
// `cell`: the straight walks of lightReach's red, or with `roundCorners` those of its green. A block in
// another cell keeps its own list, where the same light has a slot of its own or none.
float walkedShare(WalkedAround around, ivec3 cell, int slot, uint entry, bool roundCorners) {
    float reached = 0.0;
    float total = 0.0;
    for (int corner = 0; corner < 8; corner++) {
        float weight = around.weights[corner];
        if (weight <= 0.0) continue;
        ivec3 other = around.blocks[corner] / LIGHT_CELL;
        int at = slot;
        if (other != cell) {
            at = -1;
            int count = min(int(imageLoad(lightCells, lightSlot(other, 0)).r), LIGHTS_PER_CELL);
            for (int i = 0; i < count && at < 0; i++) {
                if (imageLoad(lightCells, lightSlot(other, i + 1)).r == entry) at = i;
            }
            if (at < 0) continue;
        }
        total += weight;
        uint bits = roundCorners ? around.rounded[corner] : around.reached[corner];
        reached += weight * float(bits >> uint(at) & 1u);
    }
    return total > 0.0 ? reached / total : 0.0;
}

// How far Java's block light `blockLevel` at a face whose point in front of it lies at `reach` from a
// light measures that light. A face more than a level short of the light's reach lies behind a wall from
// it (unwalled, the first), and one more than a level past it takes its level from a brighter light (the
// second, how far this light explains the level), each fading over the next level.
vec2 measuredByLevel(float reach, float blockLevel) {
    return clamp(vec2(blockLevel - reach, reach - blockLevel) + 2.0, 0.0, 1.0);
}

// The share of the cell's `slot`th light that reaches the face whose point in front of it is `front`:
// near the light Java's block light `blockLevel` and the grid's paths round corners, past Java's reach
// the straight walks, both from the walks `around`.
float pointGate(ivec3 cell, int slot, ivec3 source, float emission, vec3 front, float blockLevel,
    WalkedAround around) {
    float reach = pointReach(source, emission, front);
    float near = smoothstep(0.0, 0.5 * emission, reach);
    uint entry = imageLoad(lightCells, lightSlot(cell, slot + 1)).r;
    float nearGate = near > 0.0
        ? measuredByLevel(reach, blockLevel).x * walkedShare(around, cell, slot, entry, true) : 0.0;
    if (near >= 1.0) return nearGate;
    return mix(walkedShare(around, cell, slot, entry, false), nearGate, near);
}

vec3 pointLit(vec3 at, vec3 face, vec3 albedo, vec3 normal, vec3 view, vec3 mer, float subsurface, float blockLevel,
    bool shadowed) {
    ivec3 cell;
    int count = lightsAround(at + normal / 16.0, cell);
    if (count == 0) return vec3(0.0);
    WalkedAround around = walkedAround(at + normal / 16.0);
    vec3 front = at + normal * 0.5;
    vec3 back = at - normal * 0.5;
    vec3 lit = vec3(0.0);
    for (int i = 0; i < count; i++) {
        vec3 toward;
        ivec3 source;
        float emission;
        vec3 light = pointLightAt(cell, i, at, toward, source, emission);
        if (!any(greaterThan(light, vec3(0.0)))) continue;
        float reaches = pointGate(cell, i, source, emission, front, blockLevel, around);
        if (shadowed && reaches > 0.0 && !pointLightReaches(at + face / 20.0, source)) reaches = 0.0;
        float through = 0.0;
        if (subsurface > 0.0) {
            float behind = pointReach(source, emission, back);
            through = clamp(blockLevel + BACK_SLACK - behind, 0.0, 1.0) * smoothstep(0.0, 0.5 * emission, behind);
            if (shadowed && through > 0.0 && !pointLightReaches(at - face / 20.0, source)) through = 0.0;
        }
        if (reaches <= 0.0 && through <= 0.0) continue;
        lit += surface_direct(albedo, normal, view, toward, mer, light, reaches, vec2(subsurface, through));
    }
    return lit;
}

// What every point light reaching `at` scatters along `direction` in air of phase `g`, in the units
// of state.glsl's directionalLight, whose noon sun of SURFACE_SUN_LUX is π. A light scatters only where
// shadowcomp1 found nothing stopping its light between its middle and the block holding `at`.
vec3 pointScattered(vec3 at, vec3 direction, float g) {
    ivec3 cell;
    int count = lightsAround(at, cell);
    if (count == 0) return vec3(0.0);
    uint reached = imageLoad(lightReach, ivec3(floor(at))).r;
    vec3 scattered = vec3(0.0);
    for (int i = 0; i < count; i++) {
        if ((reached >> uint(i) & 1u) == 0u) continue;
        vec3 toward;
        ivec3 source;
        float emission;
        vec3 light = pointLightAt(cell, i, at, toward, source, emission);
        scattered += light * henyeyGreenstein(g, dot(direction, toward));
    }
    return scattered * 3.14159265 / SURFACE_DIRECT;
}
// The static block light a surface at `at` takes at the block level `level` (0 to 1). Read from the
// Bedrock client 1.26.65.1 (FINDINGS-RE 125): every exact colour a pack's local_lighting.json names, with
// or without a light_type, is a light of its own, and the blocks it names give it the brightest of their
// levels; the emitters no file names are one more, which takes Bedrock's warm curve. The light is the sum:
// the warm curve of the unnamed emitters' level, plus each colour times the level term b^2 of its own
// level. Two blocks of one colour give the brighter of the two, and two colours add, also in a channel
// both hold.
//
// Java's light keeps a level and no source. Decided here: a named block's level at the surface is its
// emission less the Manhattan distance to the point in front of the face, no more than the face's level,
// faded out over the second level by which it passes the face's level (a wall then stands between), and
// it counts only by the share of the blocks round the point a sixteenth of a block in front of the face
// that its light reaches along the straight line or round a corner along a path of the Manhattan length,
// as pointGate measures a point light near it (walkedShare). The face's level alone cannot tell a wall: a
// face another light lights brighter passes the level test for a named block behind rock. The unnamed
// emitters take the face's level, less the share the named blocks that reach it explain: a named level no
// more than a level under the face's explains it whole, and one two levels under it explains none. So an
// unnamed light weaker than a named one beside it adds nothing.
vec3 staticBlockLight(vec3 at, vec3 normal, float level) {
    vec3 warm = surface_block_light(level);
    ivec3 cell;
    int count = lightsAround(at + normal / 16.0, cell);
    if (count == 0 || level <= 0.0) return warm;
    vec3 front = at + normal * 0.5;
    float blockLevel = level * 15.0;
    WalkedAround around = walkedAround(at + normal / 16.0);
    int colours[LIGHTS_PER_CELL];
    float terms[LIGHTS_PER_CELL];
    int named = 0;
    float explained = 0.0;
    for (int i = 0; i < count; i++) {
        uint entry = imageLoad(lightCells, lightSlot(cell, i + 1)).r;
        if (!isTintedLight(entry)) continue;
        float reach = pointReach(lightBlock(entry), lightEmission(entry), front);
        vec2 measured = measuredByLevel(reach, blockLevel);
        float own = clamp(min(reach, blockLevel) / 15.0, 0.0, 1.0);
        float reaches = measured.x * walkedShare(around, cell, i, entry, true);
        explained = max(explained, reaches * measured.y);
        colours[named] = lightColour(entry);
        terms[named] = reaches * own * own;
        named++;
    }
    vec3 light = warm * (1.0 - explained);
    for (int i = 0; i < named; i++) {
        bool brightest = true;
        for (int j = 0; j < named; j++) {
            if (j != i && colours[j] == colours[i] && (terms[j] > terms[i] || (terms[j] == terms[i] && j < i))) {
                brightest = false;
            }
        }
        if (brightest) light += pointLightColour(colours[i]) * terms[i];
    }
    return light;
}
#endif
