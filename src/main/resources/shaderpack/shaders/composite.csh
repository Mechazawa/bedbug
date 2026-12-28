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

const int MOTES = MOTE_LAYERS * MOTE_CELLS;
// The pixels each mote's quad may cover, as the corners of a box: from its place to its seen length
// along its heading, widened by its width and two pixels. A box whose low corner lies past its high one
// covers none.
shared vec4 moteBoxes[MOTES];

vec4 moteBox(int mote) {
    const vec4 NONE = vec4(1.0, 1.0, 0.0, 0.0);
    int layer = mote / MOTE_CELLS;
    vec4 place = moteInCube(layer, mote % MOTE_CELLS);
    if (place.w < 0.0) return NONE;
    vec4 from = gbufferModelView * vec4(place.xyz, 1.0);
    vec4 to = gbufferModelView * vec4(place.xyz + moteHeading(layer) * MOTE_LENGTH, 1.0);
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

// The light the air scatters per unit of its extinction at `point` from the eye, `viewDepth` blocks of
// view depth off.
vec3 airSource(vec3 point, float viewDepth, vec3 direction, vec3 directional, vec3 ambient, vec3 towardLight,
    bool shafts, bool points) {
    float seen = shafts ? airVisibility(point, viewDepth, cameraPosition + point, towardLight) : 1.0;
    vec3 source = directional * seen + ambient;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    // A sample inside a block that stops light scatters none of it. The step a surface ends part way
    // through is sampled where the step lies, inside the block or past it, and the walks that light
    // the air leave the block they start in out, so a sample in a wall would take the light of a lamp
    // behind the wall onto the wall's face.
    vec3 inGrid = cameraPosition - vec3(voxelOrigin(cameraPosition)) + point;
    ivec3 block = ivec3(floor(inGrid));
    bool inGridBounds = all(greaterThanEqual(block, ivec3(0))) && all(lessThan(block, VOXEL_GRID));
    if (points && !(inGridBounds && imageLoad(lightStops, block).r != 0u)) {
        source += pointScattered(inGrid, direction, airPhaseG());
    }
#endif
    return source;
}

void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    ivec2 tile = ivec2(gl_GlobalInvocationID.xy);
    if (cameraWaterDrawn()) listMotes(tile);
    bool air = airDrawn();
    if (!air && !cameraWaterDrawn() || any(greaterThanEqual(tile, volumeTiles()))) return;
    vec2 middle = min((vec2(tile) + 0.5) * float(VOLUME_TILE), vec2(viewWidth, viewHeight) - 0.5);
    vec3 direction = normalize(playerPositionOf(viewPositionAt(middle / vec2(viewWidth, viewHeight), 0.5)));
    float alongRay = 1.0 / max(dot(direction, mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -1.0)), 1e-4);
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    float offset = stepOffset(vec2(tile));
    int slices = volumeSlices();

    vec4 density = airDensity();
    vec3 albedo;
    vec3 ambient;
    vec3 directional;
    float extinction;
    bool shafts;
    if (air) {
        // Bedrock's air takes no sun while the camera has no sky light, and the End flash wherever it is.
        // The air keeps Bedrock's ratio to the surfaces, which deferred lights by SURFACE_DIRECT of the
        // sun.
        float airUnit = bedrockLight() ? SURFACE_DIRECT : 1.0;
        directional = eyeBrightness.y > 0 || endFlashLight()
            ? directionalLight() * henyeyGreenstein(airPhaseG(), dot(direction, towardLight)) * airUnit
            : vec3(0.0);
        albedo = airAlbedo();
        ambient = airAmbient() * airUnit;
        extinction = airExtinction() * density.x;
    } else {
        directional = SURFACE_DIRECT * directionalLight()
            * henyeyGreenstein(waterPhaseG(), dot(direction, towardLight));
        albedo = waterAlbedo();
        ambient = waterAmbient();
        extinction = waterVolumeExtinction();
    }
    // The shadow map is read only where it can dim a light.
    bool lit = any(greaterThan(directional, vec3(0.0)));
    bool points = air && partOn(PART_POINT_LIGHTS);

    // The volume is integrated in linear light, as Bedrock's is, so a little light scattered in a dark
    // place shows as much as it does in Bedrock's frame.
    vec3 scattered = vec3(0.0);
    float transmittance = 1.0;
    float from = air ? volumeStepEnd(-1) : 0.0;
    for (int k = 0; k < slices; k++) {
        float to = volumeStepEnd(k);
        float at = mix(from, to, offset);
        vec3 point = direction * (at * alongRay);
        vec3 source;
        float stepTransmittance;
        if (air) {
            // Bedrock's PopulateVolume takes the air away by the distance fog at each froxel.
            stepTransmittance = exp(-extinction * airShare(density, cameraPosition.y + point.y)
                * (1.0 - distanceFog(point)) * (to - from));
            source = airSource(point, at, direction, directional, ambient, towardLight,
                lit && partOn(PART_SUN_SHADOWS), points);
        } else {
            stepTransmittance = exp(-extinction * (to - from));
            vec3 waterToward = towardLight;
            source = (lit ? directional * WATER_SUN_VISIBILITY(cameraPosition + point, point) : vec3(0.0))
                + ambient;
        }
        scattered += transmittance * albedo * source * (1.0 - stepTransmittance);
        transmittance *= stepTransmittance;
        imageStore(cameraVolume, volumeTexel(tile, k), vec4(scattered, transmittance));
        from = to;
    }
#endif
}
