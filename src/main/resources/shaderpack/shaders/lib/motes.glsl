// The motes, shared by composite.csh, which lists the ones each tile of the screen may show, and
// composite2.fsh, which draws them. Needs state.glsl first, and the including pass's `cameraPosition` and
// `gbufferModelViewInverse`.
//
// The motes Bedrock's weather pass draws with the eye under water (FINDINGS-RE sections 63 and 75, read
// from the Bedrock client 1.26.65.1): ten layers, each a field of 92 motes repeating every 30 blocks,
// in a cube of 30 blocks a side centred 15 blocks ahead of the eye, so each mote of a layer shows once
// in it. A mote is a quad facing the eye MOTE_WIDTH blocks wide, from its place 0.05 blocks along the
// way its layer drifts (MoteDrift, which moves the layers once a game tick), showing one blue weather
// texel at 134/255 alpha. Decided here, so a ray tests a few motes a layer: a layer's field is cut into
// MOTE_CELLS_ACROSS cells a side and 92 of them hold a mote each, at a place hashed from the cell and
// at least MOTE_REACH from its faces, so every point a ray meets a mote at lies in the mote's cell.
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
// How far a point where a ray meets a mote may lie from the mote's place: its seen length along its
// heading and half its width.
const float MOTE_REACH = MOTE_LENGTH + 0.5 * MOTE_WIDTH;
const float MOTE_MARGIN = MOTE_REACH / MOTE_CELL;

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

// The mote the cell `wrapped` (0 to MOTE_CELLS_ACROSS - 1 on each axis) of `layer`'s field holds, each axis from nothing to one across the cell, or a negative
// x where it holds none. 47 is prime to MOTE_CELLS, so each layer's cells are dealt out in an order of
// their own and exactly MOTES_A_LAYER of them hold one.
vec3 moteIn(ivec3 wrapped, int layer) {
    int index = wrapped.x + MOTE_CELLS_ACROSS * (wrapped.y + MOTE_CELLS_ACROSS * wrapped.z);
    if ((index * 47 + layer * 29) % MOTE_CELLS >= MOTES_A_LAYER) return vec3(-1.0);
    return MOTE_MARGIN + (1.0 - 2.0 * MOTE_MARGIN) * vec3(moteHash(uvec3(index, layer, 7919)) >> 8u) / 16777216.0;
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

// The cell of a layer's field the mote `cell` (0 to MOTE_CELLS - 1) names.
ivec3 moteCellAt(int cell) {
    return ivec3(cell % MOTE_CELLS_ACROSS, (cell / MOTE_CELLS_ACROSS) % MOTE_CELLS_ACROSS,
        cell / (MOTE_CELLS_ACROSS * MOTE_CELLS_ACROSS));
}

// The place, from the eye, of the mote the cell `wrapped` (0 to MOTE_CELLS_ACROSS - 1 on each axis) of
// `layer`'s field holds, in the field from the layer's start, or a negative w where it holds none.
vec4 moteBase(int layer, ivec3 wrapped) {
    vec3 inCell = moteIn(wrapped, layer);
    if (inCell.x < 0.0) return vec4(0.0, 0.0, 0.0, -1.0);
    return vec4(motePlace(layer) + (vec3(wrapped) + inCell) * MOTE_CELL - cameraPosition, 1.0);
}

// The place of the mote at `base` moved `periods` fields along. Every copy's place is worked out this
// way from moteBase, so the tile list and the walk test a mote at the same place to the last bit.
vec3 moteShifted(vec3 base, vec3 periods) {
    return base + MOTE_PERIOD * periods;
}

// The copies of the mote at `base` that may meet a ray inside the cube, as the fields they lie along
// (moteShifted): copy 0 is the one in the cube, and copies 1 to MOTE_COPIES - 1 lie past the faces along
// the axes their bits name, x first, each only where the copy in the cube lies within MOTE_REACH of the
// face it crosses on every axis it names. A negative w where a copy does not count. A mote near an edge
// or a corner has a copy past each face it lies near and past each pair of them.
const int MOTE_COPIES = 8;

vec4 moteCopy(vec3 base, int copy) {
    vec3 middle = moteCubeMiddle();
    vec3 periods = -floor((base - middle + 0.5 * MOTE_PERIOD) / MOTE_PERIOD);
    vec3 fromMiddle = moteShifted(base, periods) - middle;
    vec3 named = vec3(copy & 1, (copy >> 1) & 1, (copy >> 2) & 1);
    // A thousandth of slack for the rounding of the copy in the cube at a face.
    vec3 near = vec3(greaterThanEqual(abs(fromMiddle), vec3(0.5 * MOTE_PERIOD - MOTE_REACH - 1e-3)));
    if (any(greaterThan(named, near))) return vec4(0.0, 0.0, 0.0, -1.0);
    return vec4(periods - sign(fromMiddle) * named, 1.0);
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
        ivec3 wrapped = ivec3(mod(vec3(cell), float(MOTE_CELLS_ACROSS)));
        vec4 base = moteBase(layer, wrapped);
        if (base.w >= 0.0) {
            vec3 place = moteShifted(base.xyz, vec3((cell - wrapped) / MOTE_CELLS_ACROSS));
            float along = moteMet(place, direction, heading, reach);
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
