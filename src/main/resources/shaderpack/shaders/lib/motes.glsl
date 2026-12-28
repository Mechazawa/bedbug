// The motes, shared by composite.csh, which lists the ones each tile of the screen may show, and
// composite.fsh, which draws them. Needs state.glsl first, and the including pass's `cameraPosition` and
// `gbufferModelViewInverse`.
//
// The motes Bedrock's weather pass draws with the eye under water (FINDINGS-RE sections 63 and 75, read
// from the Bedrock client 1.26.65.1): ten layers, each a field of 92 motes repeating every 30 blocks,
// in a cube of 30 blocks a side centred 15 blocks ahead of the eye, so each mote of a layer shows once
// in it. A mote is a quad facing the eye MOTE_WIDTH blocks wide, from its place 0.05 blocks along the
// way its layer drifts (MoteDrift, which moves the layers once a game tick), showing one blue weather
// texel at 134/255 alpha. Decided here, so a ray tests a few motes a layer: a layer's field is cut into
// MOTE_CELLS_ACROSS cells a side and 92 of them hold a mote each, at a place hashed from the cell.
const float MOTE_PERIOD = 30.0; // MoteDrift.PERIOD
const int MOTE_CELLS_ACROSS = 5;
const int MOTE_CELLS = MOTE_CELLS_ACROSS * MOTE_CELLS_ACROSS * MOTE_CELLS_ACROSS;
const int MOTES_A_LAYER = 92;
const float MOTE_CELL = MOTE_PERIOD / float(MOTE_CELLS_ACROSS);
// Bedrock widens a mote by 0.05 over 1.7783411 in clip units before the divide, which is that many
// blocks of the screen's height at any distance.
const float MOTE_WIDTH = 0.05 / 1.7783411;
const float MOTE_LENGTH = 0.05;
const vec3 MOTE_TEXEL = vec3(70.0, 103.0, 195.0) / 255.0;
const float MOTE_ALPHA = 134.0 / 255.0;

uvec3 moteHash(uvec3 v) {
    v = v * 1664525u + 1013904223u;
    v.x += v.y * v.z;
    v.y += v.z * v.x;
    v.z += v.x * v.y;
    v ^= v >> 16u;
    v.x += v.y * v.z;
    v.y += v.z * v.x;
    v.z += v.x * v.y;
    return v;
}

// The mote `cell` of `layer`'s field holds, each axis from nothing to one across the cell, or a negative
// x where it holds none. 47 is prime to MOTE_CELLS, so each layer's cells are dealt out in an order of
// their own and exactly MOTES_A_LAYER of them hold one.
vec3 moteIn(ivec3 cell, int layer) {
    ivec3 wrapped = ivec3(mod(vec3(cell), float(MOTE_CELLS_ACROSS)));
    int index = wrapped.x + MOTE_CELLS_ACROSS * (wrapped.y + MOTE_CELLS_ACROSS * wrapped.z);
    if ((index * 47 + layer * 29) % MOTE_CELLS >= MOTES_A_LAYER) return vec3(-1.0);
    return vec3(moteHash(uvec3(index, layer, 7919)) >> 8u) / 16777216.0;
}

// How far along the unit world `direction` the ray from the eye meets the mote whose place lies `toMote`
// from the eye, heading along `heading`, short of `reach` blocks, or -1 where it misses it. The quad runs
// from the mote's place on along its heading, so the ray meets it where the mote lies up to its seen
// length behind the ray along that way.
float moteMet(vec3 toMote, vec3 direction, vec3 heading, float reach) {
    vec3 headingAcross = heading - direction * dot(heading, direction);
    float stretch = length(headingAcross);
    vec3 lengthwise = stretch > 1e-4 ? headingAcross / stretch : vec3(0.0);
    float along = dot(toMote, direction);
    vec3 across = toMote - direction * along;
    float lengthOff = dot(across, lengthwise);
    return along > 0.0 && along < reach && lengthOff <= 0.0 && lengthOff >= -MOTE_LENGTH * stretch
        && length(across - lengthwise * lengthOff) <= 0.5 * MOTE_WIDTH ? along : -1.0;
}

// The cube the motes show in, from the eye: its middle MOTE_PERIOD / 2 ahead along the view.
vec3 moteCubeMiddle() {
    return mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -0.5 * MOTE_PERIOD);
}

// The place, from the eye, of the copy of the mote `cell` (0 to MOTE_CELLS - 1) of `layer` holds that
// lies in the cube, or a negative w where the cell holds none.
vec4 moteInCube(int layer, int cell) {
    ivec3 at = ivec3(cell % MOTE_CELLS_ACROSS, (cell / MOTE_CELLS_ACROSS) % MOTE_CELLS_ACROSS,
        cell / (MOTE_CELLS_ACROSS * MOTE_CELLS_ACROSS));
    vec3 inCell = moteIn(at, layer);
    if (inCell.x < 0.0) return vec4(0.0, 0.0, 0.0, -1.0);
    vec3 middle = moteCubeMiddle();
    vec3 place = motePlace(layer) + (vec3(at) + inCell) * MOTE_CELL - cameraPosition;
    return vec4(middle + mod(place - middle + 0.5 * MOTE_PERIOD, MOTE_PERIOD) - 0.5 * MOTE_PERIOD, 1.0);
}

// How far a mote's quad reaches from its place: its seen length along its heading and half its width.
const float MOTE_REACH = MOTE_LENGTH + 0.5 * MOTE_WIDTH;

// The shift from the copy of a mote at `place` (from the eye, in the cube) to its copy past the faces
// of the cube `place` lies within MOTE_REACH of, whose quad may reach into the cube; nothing along an
// axis whose faces it lies near neither of.
vec3 moteOtherCopy(vec3 place) {
    vec3 fromMiddle = place - moteCubeMiddle();
    return mix(vec3(0.0), -sign(fromMiddle) * MOTE_PERIOD,
        greaterThan(abs(fromMiddle), vec3(0.5 * MOTE_PERIOD - MOTE_REACH)));
}

// How far along the unit world `direction` the ray from the eye meets the mote of `layer` it meets
// first, short of `reach` blocks, or -1 where it meets none.
float moteAlongLayer(vec3 direction, float reach, int layer) {
    vec3 heading = moteHeading(layer);
    // The eye in the layer's field, in cells.
    vec3 origin = (cameraPosition - motePlace(layer)) / MOTE_CELL;
    vec3 crossing = 1.0 / max(abs(direction), vec3(1e-6));
    ivec3 cell = ivec3(floor(origin));
    vec3 stepping = sign(direction);
    vec3 next = (stepping * (vec3(cell) - origin) + stepping * 0.5 + 0.5) * crossing;
    float entered = 0.0;
    float cellReach = reach / MOTE_CELL;
    for (int i = 0; i < 5 * MOTE_CELLS_ACROSS && entered < cellReach; i++) {
        vec3 inCell = moteIn(cell, layer);
        if (inCell.x >= 0.0) {
            float along = moteMet((vec3(cell) + inCell - origin) * MOTE_CELL, direction, heading, reach);
            if (along > 0.0) return along;
        }
        if (next.x < next.y && next.x < next.z) {
            entered = next.x;
            cell.x += int(stepping.x);
            next.x += crossing.x;
        } else if (next.y < next.z) {
            entered = next.y;
            cell.y += int(stepping.y);
            next.y += crossing.y;
        } else {
            entered = next.z;
            cell.z += int(stepping.z);
            next.z += crossing.z;
        }
    }
    return -1.0;
}

// How far along the unit world `direction` the first mote the ray meets lies, short of `limit` blocks
// and inside the cube, or -1 where it meets none.
float moteAlong(vec3 direction, float limit) {
    vec3 middle = moteCubeMiddle();
    vec3 crossing = 1.0 / max(abs(direction), vec3(1e-6));
    vec3 side = vec3(greaterThanEqual(direction, vec3(0.0))) * 2.0 - 1.0;
    vec3 toFace = 0.5 * MOTE_PERIOD + middle * side;
    float reach = min(limit, min(toFace.x * crossing.x, min(toFace.y * crossing.y, toFace.z * crossing.z)));
    float nearest = -1.0;
    for (int layer = 0; layer < MOTE_LAYERS; layer++) {
        float along = moteAlongLayer(direction, nearest > 0.0 ? nearest : reach, layer);
        if (along > 0.0) nearest = along;
    }
    return nearest;
}

// moteTiles lists, for each tile of MOTE_TILE by MOTE_TILE pixels, the motes whose quad may cover one
// of its pixels: in the tile's first of MOTE_TILE_SLOTS texels how many, and in the next ones each as
// layer * MOTE_CELLS + cell. A tile with more than fit is marked by a count past them, and its pixels
// walk every layer (moteAlong).
const int MOTE_TILE = 8;
const int MOTE_TILE_SLOTS = 8;

ivec2 moteTileTexel(ivec2 tile, int slot) {
    return ivec2(tile.x * MOTE_TILE_SLOTS + slot, tile.y);
}
