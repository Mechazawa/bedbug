#version 430 compatibility

// The volume the camera is in, built once a frame for composite2.fsh to read (camera_volume.glsl): per
// froxel, a tile of VOLUME_TILE by VOLUME_TILE pixels by one depth slice, as Bedrock's PopulateVolume
// lights each froxel and its VolumeScattering integrates them front to back. Four invocations a tile
// each march the middle ray of a quarter of it, each step placed at its own quarter of the way through
// the step after a four by four ordered offset of the tile, and the tile keeps the mean of the four at
// every step, where Bedrock jitters a froxel over frames and filters it over them. One march along a
// tile's middle ray puts the light at a shaft's edge in or out by whole steps from one tile to the next,
// which the read would mix into lumps the size of a tile.
//
// - The air: through the density ramp, lit by the directional light where the shadow map and the
//   clouds see it (with Sun Shadows on, which casts light shafts), by the sky's ambient light at the
//   camera from all around, and under Volumetric Lights or Point Lights by every block shedding light
//   near each step that no block shuts off from it. Each step holds only the share of its air the
//   distance fog leaves there, so no air lies past the fog's end.
// - The motes in the water around a camera in water: which of them each tile of the screen may show
//   (motes.glsl), so a pixel tests those few.
// - The water around a camera in water: dimmed by its volume's grey extinction and lit as
//   water_light.glsl lights it, the sun where the shadow map and the clouds let it in (with Sun Shadows
//   on) or where waterSunTrace finds it, and the sky's ambient light at the camera.

// An invocation for each quarter of a tile of VOLUME_TILE by VOLUME_TILE pixels, a group for eight by
// eight tiles, which share the work of the motes' boxes (listMotes). The group's invocations are laid
// out a quarter at a time: the first GROUP_TILES march the first quarter of each of its tiles, the next
// GROUP_TILES the second and so on, so the invocations running together all march the same quarter and
// take the point lights at the same steps.
const int GROUP_TILE_SIDE = 8;
const int GROUP_TILES = GROUP_TILE_SIDE * GROUP_TILE_SIDE;
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;
const vec2 workGroupsRender = vec2(0.25, 0.25);

uniform float viewWidth;
uniform float viewHeight;
uniform float fogStart;
uniform float fogEnd;
uniform float far;
uniform int isEyeInWater;
uniform ivec2 eyeBrightness;
uniform vec3 cameraPosition;
uniform vec3 shadowLightPosition;
uniform mat4 gbufferModelView;
uniform mat4 gbufferProjection;
uniform sampler2D waterLight;

#define SURFACE_NO_DERIVATIVES
#include "/lib/state.glsl"
#include "/lib/volume.glsl"
#include "/lib/view_ray.glsl"
#include "/lib/screen.glsl"
#include "/lib/cloud_cells.glsl"
#include "/lib/shadow.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"
#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/light_walk.glsl"
#include "/lib/point_lights.glsl"

float viewDepthOf(vec3 playerPosition) {
    return -(gbufferModelView * vec4(playerPosition, 1.0)).z;
}

// The sun reaches the water where the shadow map and the clouds let it, as they let it into the air,
// and with Sun Shadows off where waterSunTrace finds it; nowhere a block of no sky light.
#define WATER_SUN_VISIBILITY(place, eyeOffset) (waterSkyGate(waterLight, place) \
    * (partOn(PART_SUN_SHADOWS) ? airVisibility(eyeOffset, viewDepthOf(eyeOffset), place, waterToward) \
        : waterSunTrace(waterLight, place, waterToward)))
#include "/lib/water_light.glsl"

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(rgba16f) uniform writeonly image2D cameraVolume;
layout(r32ui) uniform writeonly uimage2D moteTiles;
#endif
#include "/lib/camera_volume.glsl"
#include "/lib/motes.glsl"

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
const int MOTES = MOTE_LAYERS * MOTE_CELLS;
// The pixels each mote's quad may cover, as the corners of a box. A box whose low corner lies past its
// high one covers none.
shared vec4 moteBoxes[MOTES];

const vec4 MOTE_NO_BOX = vec4(1.0, 1.0, 0.0, 0.0);
// How far in front of the eye a box is projected from; nearer, its pixels are bounded otherwise.
const float MOTE_NEAR = 0.01;

// The pixel `view` (a view position in front of the eye) projects to.
vec2 motePixel(vec3 view) {
    vec4 clip = gbufferProjection * vec4(view, 1.0);
    return (clip.xy / clip.w * 0.5 + 0.5) * vec2(viewWidth, viewHeight);
}

// The box of the pixels whose ray meets the mote at `place`, a pixel wider all round for rounding. A ray
// meets it at a point P where moteMet's terms put P at place + t heading - r - t (heading . direction)
// direction, t from nothing to MOTE_LENGTH and r at most half its width, so P lies within MOTE_REACH of
// the place, and P + t (heading . direction) direction, on the same ray, lies in the box round the quad
// from its place to MOTE_LENGTH along its heading, widened by half its width. Where that box lies
// wholly MOTE_NEAR or more in front of the eye, its corners' pixels bound every pixel. Elsewhere P lies
// in front of the eye in the cube MOTE_REACH round the place: its part MOTE_NEAR or more in front is
// bounded by its corners' pixels, and its part nearer reaches the screen only within twice MOTE_NEAR
// over the projection's scale of the eye's axis, where the box is the whole screen.
vec4 moteBoxAt(vec3 place, vec3 heading) {
    vec3 low = min(place, place + heading * MOTE_LENGTH) - 0.5 * MOTE_WIDTH;
    vec3 high = max(place, place + heading * MOTE_LENGTH) + 0.5 * MOTE_WIDTH;
    vec3 corners[8];
    float nearest = 1e9;
    for (int corner = 0; corner < 8; corner++) {
        vec3 at = mix(low, high, vec3(corner & 1, (corner >> 1) & 1, (corner >> 2) & 1));
        corners[corner] = (gbufferModelView * vec4(at, 1.0)).xyz;
        nearest = min(nearest, -corners[corner].z);
    }
    vec4 box = MOTE_NO_BOX;
    if (nearest >= MOTE_NEAR) {
        box = vec4(1e9, 1e9, -1e9, -1e9);
        for (int corner = 0; corner < 8; corner++) {
            vec2 pixel = motePixel(corners[corner]);
            box = vec4(min(box.xy, pixel), max(box.zw, pixel));
        }
        return box + vec4(-1.0, -1.0, 1.0, 1.0);
    }
    vec3 viewLow = vec3(1e9);
    vec3 viewHigh = vec3(-1e9);
    for (int corner = 0; corner < 8; corner++) {
        vec3 at = place + MOTE_REACH * (vec3(corner & 1, (corner >> 1) & 1, (corner >> 2) & 1) * 2.0 - 1.0);
        vec3 view = (gbufferModelView * vec4(at, 1.0)).xyz;
        viewLow = min(viewLow, view);
        viewHigh = max(viewHigh, view);
    }
    if (-viewLow.z <= 0.0) return MOTE_NO_BOX;
    vec2 nearAxis = 2.0 * MOTE_NEAR / vec2(gbufferProjection[0][0], gbufferProjection[1][1]);
    if (-viewHigh.z < MOTE_NEAR && all(lessThanEqual(viewLow.xy, nearAxis))
        && all(greaterThanEqual(viewHigh.xy, -nearAxis))) {
        return vec4(0.0, 0.0, viewWidth, viewHeight);
    }
    if (-viewLow.z < MOTE_NEAR) return MOTE_NO_BOX;
    viewHigh.z = min(viewHigh.z, -MOTE_NEAR);
    box = vec4(1e9, 1e9, -1e9, -1e9);
    for (int corner = 0; corner < 8; corner++) {
        vec2 pixel = motePixel(mix(viewLow, viewHigh, vec3(corner & 1, (corner >> 1) & 1, (corner >> 2) & 1)));
        box = vec4(min(box.xy, pixel), max(box.zw, pixel));
    }
    return box + vec4(-1.0, -1.0, 1.0, 1.0);
}

// The pixels of every copy of the mote that may meet a ray inside the cube (moteCopy).
vec4 moteBox(int mote) {
    int layer = mote / MOTE_CELLS;
    vec4 base = moteBase(layer, moteCellAt(mote % MOTE_CELLS));
    if (base.w < 0.0) return MOTE_NO_BOX;
    vec3 heading = moteHeading(layer);
    vec4 box = MOTE_NO_BOX;
    for (int copy = 0; copy < MOTE_COPIES; copy++) {
        vec4 periods = moteCopy(base.xyz, copy);
        if (periods.w < 0.0) continue;
        vec4 other = moteBoxAt(moteShifted(base.xyz, periods.xyz), heading);
        if (other.x > other.z || other.y > other.w) continue;
        box = box.x > box.z ? other : vec4(min(box.xy, other.xy), max(box.zw, other.zw));
    }
    return box;
}

// Lists the motes each tile of the screen may show: the group's invocations work out every mote's box
// together, and the first of each tile's four then keeps those over its tile.
void listMotes(ivec2 tile, bool lead) {
    for (int mote = int(gl_LocalInvocationIndex); mote < MOTES; mote += 4 * GROUP_TILES) {
        moteBoxes[mote] = moteBox(mote);
    }
    memoryBarrierShared();
    barrier();
    if (!lead || any(greaterThanEqual(tile, volumeTiles()))) return;
    vec2 low = vec2(tile * MOTE_TILE);
    vec2 high = low + float(MOTE_TILE);
    int count = 0;
    for (int mote = 0; mote < MOTES; mote++) {
        vec4 box = moteBoxes[mote];
        if (box.x > box.z || box.y > box.w) continue;
        if (box.x > high.x || box.z < low.x || box.y > high.y || box.w < low.y) continue;
        count++;
        if (count < MOTE_TILE_SLOTS) imageStore(moteTiles, moteTileTexel(tile, count), uvec4(mote));
    }
    imageStore(moteTiles, moteTileTexel(tile, 0), uvec4(count));
}

// Each invocation's march at one step, whose mean over a tile's four quarters the first stores.
shared vec4 volumeSteps[4 * GROUP_TILES];
ivec2 volumeTile;
int volumeQuarter;

void storeVolumeStep(int k, vec4 volume) {
    volumeSteps[gl_LocalInvocationIndex] = volume;
    memoryBarrierShared();
    barrier();
    if (volumeQuarter == 0 && all(lessThan(volumeTile, volumeTiles()))) {
        int first = int(gl_LocalInvocationIndex);
        vec4 mean = 0.25 * (volumeSteps[first] + volumeSteps[first + GROUP_TILES]
            + volumeSteps[first + 2 * GROUP_TILES] + volumeSteps[first + 3 * GROUP_TILES]);
        imageStore(cameraVolume, volumeTexel(volumeTile, k), mean);
    }
    barrier();
}

#define CAMERA_VOLUME_STORE
#endif
#include "/lib/volume_march.glsl"

void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    int local = int(gl_LocalInvocationIndex);
    volumeQuarter = local / GROUP_TILES;
    int inGroup = local % GROUP_TILES;
    volumeTile = ivec2(gl_WorkGroupID.xy) * GROUP_TILE_SIDE
        + ivec2(inGroup % GROUP_TILE_SIDE, inGroup / GROUP_TILE_SIDE);
    if (cameraWaterDrawn()) listMotes(volumeTile, volumeQuarter == 0);
    // Every invocation of the group marches, those past the screen too, since each step's mean waits
    // on all of them.
    if (!airDrawn() && !cameraWaterDrawn()) return;
    vec2 quarter = vec2(volumeTile * 2 + ivec2(volumeQuarter & 1, volumeQuarter >> 1));
    vec2 middle = min((quarter + 0.5) * float(VOLUME_TILE / 2), vec2(viewWidth, viewHeight) - 0.5);
    marchCameraVolume(middle, volumeFar(), (float(volumeQuarter) + stepOffset(vec2(volumeTile))) / 4.0,
        volumeQuarter, 4);
#endif
}
