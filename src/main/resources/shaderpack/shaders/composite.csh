#version 430 compatibility

// The volume the camera is in, built once a frame for composite.fsh to read (camera_volume.glsl): per
// froxel, a tile of VOLUME_TILE by VOLUME_TILE pixels by one depth slice, as Bedrock's PopulateVolume
// lights each froxel and its VolumeScattering integrates them front to back. One invocation a tile
// marches the tile's middle ray, each step placed by a four by four ordered offset of the tile, which
// the read spreads over the pixels between tiles, where Bedrock jitters a froxel over frames.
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

layout(local_size_x = 8, local_size_y = 8, local_size_z = 1) in;
const vec2 workGroupsRender = vec2(0.125, 0.125);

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
// The pixels each mote's quad may cover, as the corners of a box: from its place to its seen length
// along its heading, widened by its width and two pixels. A box whose low corner lies past its high one
// covers none.
shared vec4 moteBoxes[MOTES];

vec4 moteBoxAt(vec3 place, vec3 heading) {
    const vec4 NONE = vec4(1.0, 1.0, 0.0, 0.0);
    vec4 from = gbufferModelView * vec4(place, 1.0);
    vec4 to = gbufferModelView * vec4(place + heading * MOTE_LENGTH, 1.0);
    float near = min(-from.z, -to.z);
    if (max(-from.z, -to.z) < 0.05) return NONE;
    vec2 screen = vec2(viewWidth, viewHeight);
    if (near < 0.05) return vec4(0.0, 0.0, screen);
    vec4 fromClip = gbufferProjection * from;
    vec4 toClip = gbufferProjection * to;
    vec2 fromPixel = (fromClip.xy / fromClip.w * 0.5 + 0.5) * screen;
    vec2 toPixel = (toClip.xy / toClip.w * 0.5 + 0.5) * screen;
    float reach = 0.5 * MOTE_WIDTH * max(gbufferProjection[0][0] * screen.x, gbufferProjection[1][1] * screen.y)
        * 0.5 / near + 2.0;
    return vec4(min(fromPixel, toPixel) - reach, max(fromPixel, toPixel) + reach);
}

// The box of the mote's copy in the cube, and of its copy past a near face (moteOtherCopy) with it.
vec4 moteBox(int mote) {
    int layer = mote / MOTE_CELLS;
    vec4 place = moteInCube(layer, mote % MOTE_CELLS);
    if (place.w < 0.0) return vec4(1.0, 1.0, 0.0, 0.0);
    vec3 heading = moteHeading(layer);
    vec4 box = moteBoxAt(place.xyz, heading);
    vec3 shift = moteOtherCopy(place.xyz);
    if (any(notEqual(shift, vec3(0.0)))) {
        vec4 other = moteBoxAt(place.xyz + shift, heading);
        box = other.x > other.z ? box : box.x > box.z ? other : vec4(min(box.xy, other.xy), max(box.zw, other.zw));
    }
    return box;
}

// Lists the motes each tile of the screen may show: the group's invocations work out every mote's box
// together, and each then keeps those over its tile.
void listMotes(ivec2 tile) {
    for (int mote = int(gl_LocalInvocationIndex); mote < MOTES; mote += 64) moteBoxes[mote] = moteBox(mote);
    memoryBarrierShared();
    barrier();
    if (any(greaterThanEqual(tile, volumeTiles()))) return;
    vec2 low = vec2(tile * MOTE_TILE);
    vec2 high = low + float(MOTE_TILE);
    int count = 0;
    for (int mote = 0; mote < MOTES; mote++) {
        vec4 box = moteBoxes[mote];
        if (box.x > high.x || box.z < low.x || box.y > high.y || box.w < low.y) continue;
        count++;
        if (count < MOTE_TILE_SLOTS) imageStore(moteTiles, moteTileTexel(tile, count), uvec4(mote));
    }
    imageStore(moteTiles, moteTileTexel(tile, 0), uvec4(count));
}

#define CAMERA_VOLUME_STORE
#endif
#include "/lib/volume_march.glsl"

void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    ivec2 tile = ivec2(gl_GlobalInvocationID.xy);
    if (cameraWaterDrawn()) listMotes(tile);
    if (!airDrawn() && !cameraWaterDrawn() || any(greaterThanEqual(tile, volumeTiles()))) return;
    vec2 middle = min((vec2(tile) + 0.5) * float(VOLUME_TILE), vec2(viewWidth, viewHeight) - 0.5);
    marchCameraVolume(middle, volumeFar(), stepOffset(vec2(tile)), tile);
#endif
}
