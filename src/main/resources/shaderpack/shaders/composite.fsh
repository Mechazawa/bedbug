#version 330 compatibility
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
#extension GL_ARB_shader_image_load_store : require
#endif

// Everything after the opaque world is lit, in the order Bedrock lays it on:
//
// - The reflections, while the player has them on and the deferred pass lit the pixel: Bedrock's
//   indirect specular, the sky probe prepare.fsh blurred and, under Medium to Ultra, what the screen
//   shows, or under Ray Traced the blocks around the camera, by the split sum.
// - The water, while the player has Water on and a pack states it: the caustics on what lies under
//   it, the water between the eye and what is seen through it, dimmed and lit as Bedrock's volume
//   lights it (water_light.glsl), and the surface, which lets Bedrock's share of the light through and
//   reflects the sun or the moon and the sky from above, and the water under it from below. Under
//   water everything is first fogged by the water fog's distances toward the sky Bedrock swaps in
//   under water.
// - Java's fog distances over everything drawn, toward the sky scattering term in the pixel's
//   direction where the sky is painted. Under water the water above takes the place of Java's water
//   fog, so only the edge of the render distance is fogged.
// - The volumetric air the camera is in, over the terrain, the clouds and the sky, the sky taking the
//   air to the volume's far end, as Bedrock's volume scattering integrates it: a march along
//   each pixel's ray through the density ramp, lit by the directional light where the shadow map
//   sees it (with Sun Shadows on, which casts light shafts), by the sky's ambient light at the
//   camera from all around, and under Volumetric Lights or Point Lights by every block shedding light
//   near each step that no block shuts off from it. Each step holds only the share of its air the
//   distance fog leaves there, so no air lies past the fog's end.
//   VolumetricFogPass draws the same air in closed form when nothing casts a shadow.
// - With the eye out of water, the translucent blocks and blended particles over all of it, fogged and
//   seen through the air at their own distance, as Bedrock fogs them in their own fragment and blends
//   them over a frame fogged at its own depth (FINDINGS-RE section 91.4). What lies behind them is
//   fogged once, at the depth before them; one behind a water surface is laid under the water.
// - Rain and snow over all of it, fogged and seen through the air at their own distance.
// - Under water, the motes Bedrock's weather pass draws suspended in the water ahead of the camera, in
//   front of the first surface the pixel's ray meets.

uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D colortex3;
uniform sampler2D colortex4;
uniform sampler2D colortex5;
uniform sampler2D colortex6;
uniform sampler2D colortex7;
uniform sampler2D colortex8;
uniform sampler2D colortex9;
uniform sampler2D colortex10;
uniform sampler2D colortex11;
uniform sampler2D colortex12;
uniform sampler2D colortex13;
uniform sampler2D depthtex1;
uniform sampler2D javaLightmap;
uniform mat4 gbufferModelView;
uniform float viewWidth;
uniform float viewHeight;
uniform vec3 fogColor;
uniform sampler2D brdfTable;
uniform float fogStart;
uniform float fogEnd;
uniform float far;
uniform float frameTimeCounter;
uniform int isEyeInWater;
uniform ivec2 eyeBrightness;
uniform vec3 cameraPosition;
uniform vec3 shadowLightPosition;
uniform vec3 sunPosition;
uniform vec3 moonPosition;
uniform sampler2D waterLight;

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/volume.glsl"
#include "/lib/view_ray.glsl"
#include "/lib/screen.glsl"
#include "/lib/cloud_cells.glsl"
#include "/lib/shadow.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/atmosphere.glsl"
#include "/lib/sky_reflection.glsl"
#include "/lib/water_biomes.glsl"
#include "/lib/water.glsl"
float viewDepthOf(vec3 playerPosition) {
    return -(gbufferModelView * vec4(playerPosition, 1.0)).z;
}

// The sun reaches the water where the shadow map and the clouds let it, as they let it into the air,
// and with Sun Shadows off where waterSunTrace finds it; nowhere a block of no sky light.
#define WATER_SUN_VISIBILITY(place, eyeOffset) (waterSkyGate(waterLightSampler, place) \
    * (partOn(PART_SUN_SHADOWS) ? airVisibility(eyeOffset, viewDepthOf(eyeOffset), place, waterToward) \
        : waterSunTrace(waterLightSampler, place, waterToward)))
#include "/lib/water_light.glsl"
#include "/lib/cloud_light.glsl"
#include "/lib/reflections.glsl"
#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/light_walk.glsl"
#include "/lib/point_lights.glsl"
#include "/lib/bedrock_light.glsl"
#include "/lib/cloud_face.glsl"
#include "/lib/probe.glsl"

in vec2 texcoord;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

// Bedrock's volume has as many slices as Volumetric Fog Quality names (airSliceDepth), 96 at Ultra. A
// pixel past the centre of the last slice sees the air to there, as Volumetric.Volume.REACH at Ultra.

float linearFog(float distance, float start, float end) {
    return clamp((distance - start) / max(end - start, 1e-4), 0.0, 1.0);
}

// Java's distance fog at `player` from the eye, in the air: the fog Bedbug painted, which reaches the
// pack only through its state since Iris hands on its own copy of the game's fog, and the edge of the
// render distance, whichever is thicker (Volumetric.DistanceFade). Where Bedbug painted none, Java's
// environmental fog at its defaults, 0 to 1024 blocks, is what a biome no pack fogs gets, and Bedrock
// fogs such a biome near the render distance, which the edge covers. Left in, it adds a hundredth of
// the fog colour every ten blocks, which the exposure lifts into a haze over every dark place. Java
// can hand on a start a fraction of a block over nothing and an end a little over 1024 in the world
// after a fogged one, which is still that default.
float renderEdgeFog(vec3 player) {
    return linearFog(max(length(player.xz), abs(player.y)), far - clamp(far / 10.0, 4.0, 64.0), far);
}

float distanceFog(vec3 player) {
    vec2 painted = paintedFogDistances();
    float distance = length(player);
    float environmental = painted.y > 0.0 ? linearFog(distance, painted.x, painted.y)
        : fogStart <= 1.0 && fogEnd >= 1000.0 ? 0.0 : linearFog(distance, fogStart, fogEnd);
    return max(environmental, renderEdgeFog(player));
}

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
// What every point light of the cell holding `at` gives a water surface there: Bedrock's DeferredWater
// adds the sun glint's BRDF per light and no diffuse term (FINDINGS-RE section 110, read from the Bedrock
// client 1.26.65.1), from water's 0.02 at the texel's roughness, by the water normal and the view in
// world axes. A light reaches the surface as it reaches an opaque face in pointLit (pointGate): Java's
// block light at the surface `blockLevel` near the light and the walk past its reach, and under Point
// Lights+ (`shadowed`) the voxel walk from the surface too.
// The factor of pi matches the sun glint's directionalLight, which holds pi.
vec3 pointGlint(vec3 at, vec3 normal, vec3 view, float roughness, float blockLevel, bool shadowed) {
    ivec3 cell;
    int count = lightsAround(at + normal / 16.0, cell);
    if (count == 0) return vec3(0.0);
    WalkedAround around = walkedAround(at + normal / 16.0);
    vec3 front = at + normal * 0.5;
    vec3 glint = vec3(0.0);
    for (int i = 0; i < count; i++) {
        vec3 toward;
        ivec3 source;
        float emission;
        vec3 light = pointLightAt(cell, i, at, toward, source, emission);
        float reaches = pointGate(cell, i, source, emission, front, blockLevel, around);
        if (reaches <= 0.0 || !any(greaterThan(light, vec3(0.0)))) continue;
        if (shadowed && !pointLightReaches(at + normal / 20.0, source)) continue;
        glint += light * reaches * waterSunSpecular(normal, view, toward, roughness);
    }
    return glint * 3.14159265;
}
#endif

// A four by four ordered offset, so the steps of neighbouring pixels interleave.
float stepOffset(vec2 pixel) {
    ivec2 cell = ivec2(pixel) & 3;
    const float order[16] = float[](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0,
        13.0, 5.0);
    return (order[cell.y * 4 + cell.x] + 0.5) / 16.0;
}

// `water` from `offset` from the eye on, along the unit world `direction` for `distance` blocks of ray:
// what lies beyond dimmed and the light the water scatters on the way. The volume dims and scatters by
// the view depth the ray covers (waterInScatter); seen through a surface, both what lies beyond and the
// light the volume scattered are then dimmed per channel by the blocks of ray (waterTransmitted), as
// Bedrock lays its volume over the frame before its WaterExtinction multiply. Linear light.
vec3 throughWater(vec3 behind, vec3 offset, vec3 direction, float distance, WaterHere water, bool within) {
    float alongRay = 1.0 / max(dot(direction, mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -1.0)), 1e-4);
    float depth = min(distance / alongRay, waterReach());
    vec3 place = cameraPosition + offset;
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    vec3 volume = behind * waterTransmittedWithin(water.volumeExtinction, depth)
        + waterInScatter(waterLight, place, offset, direction, depth, alongRay, water.albedo,
            water.volumeExtinction, waterPhaseG(), towardLight, SURFACE_DIRECT * directionalLight(),
            waterJitter(gl_FragCoord.xy), waterAmbient());
    return within ? volume : volume * waterTransmitted(water.extinction, depth * alongRay);
}

// Bedrock's fog colour under water toward the unit world `direction`, linear: the sky it swaps in under
// water, mixed toward its underground fog colour where the place's sky light is under 0.9375.
vec3 underwaterFog(vec3 direction, float skyLevel) {
    const vec3 UNDERGROUND = vec3(0.0, 0.016, 0.016);
    return mix(UNDERGROUND, skyRadiance(direction, atmosphere()), max(0.9375, skyLevel)) * SURFACE_PER_LUX;
}

// Whether the frame is fogged toward the sky Bedrock swaps in under water: the camera is in water a
// pack states, and VibrantPack wrote that sky with a ground multiple.
bool fogsUnderWater() {
    return isEyeInWater == 1 && partOn(PART_WATER) && waterStated() && atmosphere().curveSaturation.y > 0.0;
}

// The share of the water fog at `distance` blocks under water: the distances a pack's water fog
// states, else Java's own.
float waterFogShare(float distance) {
    vec2 stated = waterFogDistances();
    return stated.y > 0.0 ? linearFog(distance, stated.x, stated.y) : linearFog(distance, fogStart, fogEnd);
}

// The motes Bedrock's weather pass draws with the eye under water (FINDINGS-RE sections 63 and 75, read
// from the Bedrock client 1.26.65.1): ten layers, each a field of 92 motes repeating every 30 blocks,
// in a cube of 30 blocks a side centred 15 blocks ahead of the eye, so each mote of a layer shows once
// in it. A mote is a quad facing the eye MOTE_WIDTH blocks wide, from its place 0.05 blocks along the
// way its layer drifts (MoteDrift, which moves the layers once a game tick), showing one blue weather
// texel at 134/255 alpha. Decided here, so a ray tests a few motes a layer: a layer's field is cut into
// MOTE_CELLS_ACROSS cells a side and 92 of them hold a mote each, at a place hashed from the cell.
const float MOTE_PERIOD = 30.0;
const int MOTE_LAYERS = 10;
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

// How far along the unit world `direction` the ray from the eye meets the mote of `layer` it meets
// first, short of `reach` blocks, or -1 where it meets none.
float moteAlongLayer(vec3 direction, float reach, int layer) {
    vec3 heading = moteHeading(layer);
    vec3 headingAcross = heading - direction * dot(heading, direction);
    float stretch = length(headingAcross);
    vec3 lengthwise = stretch > 1e-4 ? headingAcross / stretch : vec3(0.0);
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
            vec3 toMote = (vec3(cell) + inCell - origin) * MOTE_CELL;
            float along = dot(toMote, direction);
            vec3 across = toMote - direction * along;
            // The quad runs from the mote's place on along its heading, so the ray meets it where the
            // mote lies up to its seen length behind the ray along that way.
            float lengthOff = dot(across, lengthwise);
            if (along > 0.0 && along < reach && lengthOff <= 0.0 && lengthOff >= -MOTE_LENGTH * stretch
                && length(across - lengthwise * lengthOff) <= 0.5 * MOTE_WIDTH) {
                return along;
            }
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
    vec3 middle = mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -0.5 * MOTE_PERIOD);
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

// `seen` with the mote `along` blocks along the unit world `direction` laid over it, linear: the texel
// lit as Bedrock lights weather (weatherLight), then the water fog and the water between the eye and
// the mote.
vec3 withMote(vec3 seen, vec3 direction, float along, bool waterFog) {
    vec3 place = cameraPosition + direction * along;
    vec4 cell = waterLightCell(waterLight, ivec3(floor(place)));
    vec3 lit = weatherLight(decodeGamma(MOTE_TEXEL), surface_block_light(cell.g));
    if (waterFog) lit = mix(lit, underwaterFog(direction, cell.r), waterFogShare(along));
    vec3 mote = throughWater(lit, vec3(0.0), direction, along,
        WaterHere(waterExtinction(), waterAlbedo(), waterVolumeExtinction()), true);
    return mix(seen, mote, MOTE_ALPHA);
}

// What the frame shows at `at` under water, from `lit`, the colour the deferred pass lit there, linear:
// the caustics on its sun, the water fog and the water between the eye and it. A reflection reads
// this, as Bedrock's reads the last frame as it was shown.
vec3 shownUnderWater(vec3 lit, vec2 at) {
    vec3 player = playerPositionOf(viewPositionAt(at, texture(depthtex1, at).r));
    float distance = length(player);
    vec3 direction = player / max(distance, 1e-4);
    ivec2 texel = ivec2(at * vec2(viewWidth, viewHeight));
    vec3 direct = texelFetch(colortex6, texel, 0).rgb;
    vec3 normal = mat3(gbufferModelViewInverse) * fromOctahedral(texelFetch(colortex2, texel, 0).xy);
    vec3 shown = lit + direct * (causticsMultiplier(cameraPosition + player, normal, frameTimeCounter, caustics()) - 1.0);
    shown = mix(shown, underwaterFog(direction, 1.0), waterFogShare(distance));
    return throughWater(shown, vec3(0.0), direction, distance,
        WaterHere(waterExtinction(), waterAlbedo(), waterVolumeExtinction()), true);
}

// Bedrock's indirect specular of a surface: the sky probe by skyReflectionWeight, or the light a
// metal throws back where that is brighter (surface_environment), with what the screen shows laid
// over it by the march's confidence, all by the split sum. Linear light. Under Ray Traced the block
// the voxel trace finds is laid over that by the roughness fade, and toward the grid's faces and the
// end of the trace's steps it fades into what Screen space shows, so a reflection whose ray leaves
// the grid has no edge.
vec3 indirectSpecular(vec3 view, vec3 normal, vec3 reflectance, float roughness, float skyLevel,
    vec3 block, float metalness) {
    vec3 toEye = -normalize(view);
    vec3 reflected = mat3(gbufferModelViewInverse) * reflect(-toEye, normal);
    SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
    vec3 environment = surface_environment(storedSky(colortex7, reflected, roughness, probeView())
        * skyReflectionWeight(skyLevel, skyIntensity()), ambient, block, metalness);
    // The share of what Screen space shows that is laid over the probe, and the traced block's share
    // over the result.
    float screenShare = reflections() == REFLECTIONS_SCREEN_SPACE ? 1.0 : 0.0;
    float tracedShare = 0.0;
    vec3 traced = vec3(0.0);
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (reflections() == REFLECTIONS_RAY_TRACED && roughness <= SSR_ROUGHNESS_CUTOFF) {
        vec3 worldNormal = mat3(gbufferModelViewInverse) * normal;
        vec3 start = playerPositionOf(view) + worldNormal * 0.05;
        vec3 gridCorner = cameraPosition - vec3(voxelOrigin(cameraPosition));
        vec3 entered;
        float travelled;
        int steps;
        vec4 hit = traceVoxels(gridCorner + start, reflected, entered, travelled, steps);
        // A ray that leaves the grid or runs out of steps has found nothing the trace can answer.
        float kept = hit.a > 0.25 ? min(min(voxelEdgeWeight(gridCorner + start),
            voxelEdgeWeight(gridCorner + start + reflected * travelled)),
            smoothstep(0.0, 1.0, float(VOXEL_STEPS - steps) / VOXEL_FADE_STEPS)) : 0.0;
        screenShare = 1.0 - kept;
        if (kept > 0.0) {
            float skyLevel = (hit.a - 0.5) * 2.0;
            vec3 sky = skyLightAt((skyLevel * 15.0 + 0.5) / 16.0);
            vec3 point = start + reflected * travelled + entered * 0.05;
            vec3 light = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
            float lit = max(dot(entered, light), 0.0)
                * airVisibility(point, viewDepthOf(point), cameraPosition + point, light);
            traced = decodeGamma(hit.rgb)
                * (sky * SURFACE_DIRECT * lit + surface_ambient(ambient, skyLevel, vec3(0.0)));
            float fade = 1.0 - (max(roughness, SSR_ROUGHNESS_FADE_START) - SSR_ROUGHNESS_FADE_START)
                / (SSR_ROUGHNESS_CUTOFF - SSR_ROUGHNESS_FADE_START);
            tracedShare = fade * kept;
        }
    }
#endif
    if (screenShare > 0.0) {
        vec3 hit = screenSpaceReflection(depthtex1, colortex2, view, normal, roughness,
            vec2(viewWidth, viewHeight), isEyeInWater == 1 ? SSR_UNDER_WATER_STRIDE : 1);
        if (hit.z > 0.0) {
            vec3 lit = decodeSrgb(texture(colortex0, hit.xy).rgb);
            environment = mix(environment, fogsUnderWater() ? shownUnderWater(lit, hit.xy) : lit,
                hit.z * screenShare);
        }
    }
    environment = mix(environment, traced, tracedShare);
    vec2 scale = splitSum(brdfTable, max(dot(normal, toEye), 0.0), roughness);
    return environment * (reflectance * scale.x + scale.y);
}

// The view depth past which a pixel sees no more air: the centre of the volume's last slice, as
// Volumetric.Volume.REACH at Ultra. The sky lies there.
#define AIR_FAR airSliceDepth((float(max(airSlices(), 1)) - 0.5) / float(max(airSlices(), 1)))

// The view depth at which the ray along `direction` meets the cloud slab, or AIR_FAR where it never
// does within it.
float cloudViewDepth(vec3 direction, float alongRay) {
    float height = direction.y > 0.0 ? CLOUD_BOTTOM : CLOUD_TOP;
    float run = (height - cameraPosition.y) / direction.y;
    return run > 0.0 ? run / alongRay : AIR_FAR;
}

// The volumetric air the camera is in, from the eye to `viewEnd` blocks of view depth along the unit
// world `direction`, `alongRay` blocks of ray to a block of view depth: the light it scatters toward
// the eye, linear, and through `transmittance` the share of what lies beyond that comes through.
vec3 airScattered(vec3 direction, float alongRay, float viewEnd, out float transmittance) {
    transmittance = 1.0;
    vec4 density = airDensity();
    if (!partOn(PART_VOLUMETRIC_FOG) || isEyeInWater != 0 || density.x <= 0.0) return vec3(0.0);

    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    // Bedrock's air takes no sun while the camera has no sky light, and the End flash wherever it is.
    // The air keeps Bedrock's ratio to the surfaces, which deferred lights by SURFACE_DIRECT of the sun.
    float airUnit = bedrockLight() ? SURFACE_DIRECT : 1.0;
    vec3 directional = eyeBrightness.y > 0 || endFlashLight()
        ? directionalLight() * henyeyGreenstein(airPhaseG(), dot(direction, towardLight)) * airUnit : vec3(0.0);
    // The shadow map is read only where it can dim a light.
    bool shafts = partOn(PART_SUN_SHADOWS) && any(greaterThan(directional, vec3(0.0)));
    vec3 albedo = airAlbedo();
    vec3 ambient = airAmbient() * airUnit;
    float extinction = airExtinction() * density.x;
    int slices = max(airSlices(), 1);
    float end = min(viewEnd, AIR_FAR);
    float offset = stepOffset(gl_FragCoord.xy);
    bool points = partOn(PART_POINT_LIGHTS);
    vec3 gridCorner = cameraPosition - vec3(voxelOrigin(cameraPosition));

    // The air is integrated in linear light, as Bedrock's volume is, so a little light scattered
    // in a dark place shows as much as it does in Bedrock's frame.
    vec3 scattered = vec3(0.0);
    // Counted by view depth, from the centre of a slice half a slice before the first, as Bedrock's
    // VolumeScattering steps.
    float from = airSliceDepth(-0.5 / float(slices));
    for (int k = 0; k < slices && from < end; k++) {
        float to = min(airSliceDepth((float(k) + 0.5) / float(slices)), end);
        float stepLength = to - from;
        vec3 point = direction * (mix(from, to, offset) * alongRay);
        // Bedrock's PopulateVolume takes the air away by the distance fog at each froxel.
        float stepTransmittance = exp(-extinction * airShare(density, cameraPosition.y + point.y)
            * (1.0 - distanceFog(point)) * stepLength);
        float seen = shafts
            ? airVisibility(point, mix(from, to, offset), cameraPosition + point, towardLight) : 1.0;
        vec3 inScattered = directional * seen + ambient;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
        if (points) {
            inScattered += pointScattered(gridCorner + point, direction, airPhaseG());
        }
#endif
        scattered += transmittance * albedo * inScattered * (1.0 - stepTransmittance);
        transmittance *= stepTransmittance;
        from = to;
    }
    return scattered;
}

// The lit scene in Bedrock's lux, as the frame the colour grade reads: GradePass takes a pixel as the
// scene light `generic` shows at the reference exposure (AutoExposure.REFERENCE), so the pack hands it
// on that way, a lux being SURFACE_PER_LUX of its linear light. Light past the brightest Java's frame
// is read as passes as a value above one (genericHandedOn).
vec3 shownOfLux(vec3 lux) {
    return encodeSrgb(genericHandedOn(lux * referenceExposure(), genericCurveNumbers(), genericCrossSaturation()));
}

vec3 sceneShown(vec3 shown) {
    return shownOfLux(decodeSrgb(shown) / SURFACE_PER_LUX);
}

// A pixel already handed on as the grade reads it (the sky with the sun's disc, a cloud) with the air
// over it: dimmed by `transmittance` and `scattered` (linear light) added, in the grade's scene light
// where it reads one. A value past one is that many times the top, as the disc's is, so the disc is
// dimmed by the air as Bedrock dims it, and takes none of the air's light of its own.
vec3 airOverShown(vec3 shown, float transmittance, vec3 scattered) {
    if (!gradeReadsScene()) return encodeSrgb(max(decodeSrgb(shown) * transmittance + scattered, 0.0));
    vec3 exposed = genericUncurve(decodeSrgb(shown), genericCurveNumbers(), genericCrossSaturation());
    return shownOfLux(exposed / referenceExposure() * transmittance + scattered / SURFACE_PER_LUX);
}

// Whether shade() handed the pixel on as the grade reads it.
bool handedOn = false;

// The share of Java's fog the pixel took, which shade() sets.
float fogShare = 0.0;

// The crack texel over the pixel, white where no block is being mined, which shade() sets.
vec3 crack = vec3(1.0);

// The depth shade() fogged and lit the pixel at: the depth before the translucent layer wherever that
// layer covers anything but a water surface, which shade() sets.
float sceneDepth = 1.0;

// The translucent blocks and blended particles over the pixel (colortex12), and whether shade() laid
// them under a water surface in front of them already.
vec4 translucentLayer = vec4(0.0);
bool translucentLaid = false;

float translucentDistanceOf(vec4 layer) {
    return texelFetch(colortex13, ivec2(gl_FragCoord.xy), 0).r / max(layer.a, 1e-4);
}

void shade() {
    colour = texelFetch(colortex0, ivec2(gl_FragCoord.xy), 0);
    float nearestDepth = texture(depthtex0, texcoord).r;
    float behindDepth = texture(depthtex1, texcoord).r;
    vec4 water = texelFetch(colortex5, ivec2(gl_FragCoord.xy), 0);
    bool surface = partOn(PART_WATER) && water.a > 0.5;
    translucentLayer = texelFetch(colortex12, ivec2(gl_FragCoord.xy), 0);
    bool layered = translucentLayer.a > 0.0;
    // A water surface keeps its own depth. The layer lies behind it where it is further off than the
    // surface, which the water then covers as it covers anything under it.
    if (layered && surface) {
        float surfaceDistance = length(playerPositionOf(viewPositionAt(texcoord, nearestDepth)));
        if (translucentDistanceOf(translucentLayer) >= surfaceDistance - 0.05) {
            colour.rgb = encodeSrgb(mix(decodeSrgb(colour.rgb), translucentLayer.rgb / translucentLayer.a,
                translucentLayer.a));
            translucentLaid = true;
        }
    }
    // Bedrock draws a crack before the translucent blocks and writes its depth, so a translucent face is
    // not drawn where a crack texel lies on it or in front of it (FINDINGS-RE 84.1). A crack lies there
    // when it stands short of the surface behind the translucent layer.
    // Fetched at the pixel: a filtered read beside a crack's edge mixes a grey into a near white.
    vec4 crackTexel = texelFetch(colortex9, ivec2(gl_FragCoord.xy), 0);
    float behindDistance = behindDepth < 1.0
        ? length(playerPositionOf(viewPositionAt(texcoord, behindDepth))) : far * 4.0;
    if (layered && !translucentLaid && any(lessThan(crackTexel.rgb, vec3(1.0)))
        && crackTexel.a < behindDistance - 0.05) {
        translucentLayer = vec4(0.0);
        layered = false;
        nearestDepth = behindDepth;
    }
    float depth = layered && !surface ? behindDepth : nearestDepth;
    sceneDepth = depth;
    vec3 player = playerPositionOf(viewPositionAt(texcoord, depth));
    vec3 direction = normalize(player);
    float reach = waterReach();
    float distance = depth < 1.0 ? length(player) : reach;
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    bool underwater = isEyeInWater == 1;
    // The water the camera is in, and a water surface gbuffers_water drew where its place has water.
    bool cameraWater = partOn(PART_WATER) && waterStated();

    vec4 surfaceAlbedo = texelFetch(colortex1, ivec2(gl_FragCoord.xy), 0);
    // The cracks of a block being mined (gbuffers_damagedblock) multiply the lit scene by their texel,
    // once, ahead of the indirect specular, the water and the clouds, as Bedrock's crack pass does
    // (FINDINGS-RE 84.1). The air in front is darkened with it where it is laid on below.
    crack = crackTexel.rgb;
    colour.rgb = encodeSrgb(decodeSrgb(colour.rgb) * crack);
    // The enchantment glint, squared by Java's glint blend (gbuffers_armor_glint). Bedrock adds it to the
    // albedo before the albedo is decoded, so a lit pixel takes it in the light its albedo took; any
    // other pixel takes it as Java adds it.
    vec3 glint = texelFetch(colortex8, ivec2(gl_FragCoord.xy), 0).rgb;
    if (any(greaterThan(glint, vec3(0.0)))) {
        if (surfaceAlbedo.a > 0.5 && bedrockLight()) {
            vec3 base = decodeGamma(surfaceAlbedo.rgb);
            vec3 light = decodeSrgb(colour.rgb) / max(base, vec3(1e-3));
            vec3 added = decodeGamma(min(surfaceAlbedo.rgb + glint, vec3(1.0))) - base;
            colour.rgb = encodeSrgb(max(decodeSrgb(colour.rgb) + added * light, 0.0));
        } else {
            colour.rgb += glint;
        }
    }
    if (surfaceAlbedo.a > 0.5 && behindDepth < 1.0 && (partOn(PART_SUN_SHADOWS) || partOn(PART_PBR))) {
        vec4 surface = texelFetch(colortex2, ivec2(gl_FragCoord.xy), 0);
        vec4 material = partOn(PART_PBR) ? texelFetch(colortex3, ivec2(gl_FragCoord.xy), 0) : vec4(surface.xy, 0.0, 1.0);
        vec3 linearAlbedo = decodeGamma(surfaceAlbedo.rgb);
        vec3 block = surface_block_light(lightLevel(surface.z));
        float skyLevel = lightLevel(surface.w);
        vec3 specular = indirectSpecular(viewPositionAt(texcoord, behindDepth), fromOctahedral(material.xy),
            mix(vec3(0.04), linearAlbedo, material.z), material.w, skyLevel, block, material.z);
        colour.rgb = encodeSrgb(max(decodeSrgb(colour.rgb) + specular, 0.0));
    }

    if (cameraWater || surface) {
        vec3 behindPlayer = playerPositionOf(viewPositionAt(texcoord, behindDepth));

        // Caustics multiply the directional light of a lit surface seen through a water surface from
        // above, or seen through no water surface from below one. Light past one passes on, as Bedrock
        // lights a floor under a strong line past it.
        vec3 direct = texelFetch(colortex6, ivec2(gl_FragCoord.xy), 0).rgb;
        if (behindDepth < 1.0 && surface != underwater && any(greaterThan(direct, vec3(0.0)))) {
            // Bedrock reads the G-buffer's normal, which the texture set's map has tilted.
            vec4 stored = partOn(PART_PBR) ? texelFetch(colortex3, ivec2(gl_FragCoord.xy), 0) : texelFetch(colortex2, ivec2(gl_FragCoord.xy), 0);
            vec3 normal = fromOctahedral(stored.xy);
            float multiplier = causticsMultiplier(cameraPosition + behindPlayer,
                mat3(gbufferModelViewInverse) * normal, frameTimeCounter, caustics());
            colour.rgb = encodeSrgb(max(decodeSrgb(colour.rgb) + direct * (multiplier - 1.0), 0.0));
        }

        vec3 seen = decodeSrgb(colour.rgb);
        // Under water Bedrock fogs everything toward the sky it swaps in under water (which VibrantPack
        // writes with a ground multiple) by the water fog's distances, before the water's volume, and
        // a reflection takes the share the fog leaves.
        bool waterFog = fogsUnderWater();
        float fogged = waterFog ? waterFogShare(distance) : 0.0;
        if (surface) {
            vec3 normal = fromOctahedral(water.xy);
            float facing = max(dot(normal, -direction), 0.0);
            vec2 lights = waterUnbytes(water.z);
            float skyLight = lightLevel(lights.y);
            vec3 block = surface_block_light(lightLevel(lights.x));
            float roughness = waterRoughnessOf(water);
            float reflectance = waterUnbytes(water.w).y;
            if (underwater) {
                // Bedrock's surface from below: what Snell's window lets through and the surface's
                // reflection of the water under it, by the normal facing the eye, both seen through the
                // volume's light between the eye and the surface.
                vec3 below = dot(normal, -direction) < 0.0 ? -normal : normal;
                vec3 reflected = indirectSpecular(viewPositionAt(texcoord, depth), mat3(gbufferModelView) * below,
                    vec3(reflectance), roughness, skyLight, block, 0.0);
                vec3 behind = seen;
                vec3 own = reflected;
                if (waterFog) {
                    vec3 fogColour = underwaterFog(direction, skyLight);
                    behind = behindDepth < 1.0
                        ? mix(seen, fogColour, waterFogShare(length(behindPlayer))) : fogColour;
                    own = fogColour * fogged + reflected * (1.0 - fogged);
                }
                seen = behind * waterTransmittance(facing, true) + own;
            } else {
                float behind = behindDepth < 1.0 ? length(behindPlayer) : reach;
                WaterHere here;
                waterAt(cameraPosition + player, here);
                seen = throughWater(seen, player, direction, min(behind, reach) - min(distance, reach), here, false);
                // A water surface reads the sun as any surface does, by its face.
                float sunlit = partOn(PART_SUN_SHADOWS) ? sunVisibility(player, vec3(0.0, 1.0, 0.0), towardLight,
                    viewDepthOf(player), false) * cloudShadeAt(player, cameraPosition + player, towardLight, 8,
                    surfaceCloudEdge()) : 1.0;
                // Bedrock's surface shade: the ambient light by the share its sky reflection leaves
                // (fade^3) and the sun's glints; the reflection
                // itself is the indirect specular, as on any surface.
                float fresnel = 0.02 + 0.98 * pow(1.0 - facing, 5.0);
                SurfaceAmbient around = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
                vec3 shade = fresnel * (1.0 - skyReflectionFade(skyLight))
                    * surface_ambient(around, skyLight, block)
                    + SURFACE_DIRECT * directionalLight() * waterSunSpecular(normal, -direction, towardLight, roughness)
                    * sunlit;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
                if (partOn(PART_POINT_LIGHTS) && blockLightQuality() >= BLOCK_LIGHT_POINT) {
                    shade += pointGlint(cameraPosition + player - vec3(voxelOrigin(cameraPosition)), normal,
                        -direction, roughness, lights.x * 16.0 - 0.5, blockLightQuality() == BLOCK_LIGHT_SHADOWED);
                }
#endif
                vec3 reflected = indirectSpecular(viewPositionAt(texcoord, depth), mat3(gbufferModelView) * normal,
                    vec3(reflectance), roughness, skyLight, block, 0.0);
                seen = seen * waterTransmittance(facing, false) + shade + reflected;
            }
        }
        if (waterFog && !surface) {
            vec4 lit = texelFetch(colortex2, ivec2(gl_FragCoord.xy), 0);
            float skyLevel = surfaceAlbedo.a > 0.5 ? lightLevel(lit.w) : 1.0;
            seen = depth < 1.0 ? mix(seen, underwaterFog(direction, skyLevel), fogged)
                : underwaterFog(direction, 1.0);
        }
        if (underwater && cameraWater) {
            seen = throughWater(seen, vec3(0.0), direction, distance,
                WaterHere(waterExtinction(), waterAlbedo(), waterVolumeExtinction()), true);
            float mote = moteAlong(direction, depth < 1.0 ? distance : MOTE_PERIOD * 2.0);
            if (mote > 0.0) seen = withMote(seen, direction, mote, waterFog);
        }
        // The sun's glints are far past one, and pass on to the grade as such (sceneShown).
        colour.rgb = encodeSrgb(max(seen, 0.0));
    }

    // A cloud is told by its mark, since Java's cloud pipeline writes depth. It passes Java's fog by,
    // which past the render distance would hide every cloud as the sky, and is fogged toward the sky
    // behind it by the share gbuffers_clouds worked out from its distance, as Bedrock fogs a cloud. A
    // cloud and the sky are handed on as the grade reads them here, with the air between the eye and
    // them over them.
    vec4 cloudMark = texelFetch(colortex1, ivec2(gl_FragCoord.xy), 0);
    bool cloud = abs(cloudMark.a - CLOUD_MARK) < 0.1;
    if (cloud || depth >= 1.0 && !(cameraWater && underwater)) {
        handedOn = true;
        float alongRay = 1.0 / max(dot(direction, mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -1.0)), 1e-4);
        float transmittance;
        float cloudDepth = depth < 1.0 ? -viewPositionAt(texcoord, depth).z : cloudViewDepth(direction, alongRay);
        vec3 scattered = airScattered(direction, alongRay, cloud ? cloudDepth : AIR_FAR, transmittance);
        if (!cloud) {
            if (transmittance < 1.0) colour.rgb = airOverShown(colour.rgb, transmittance, scattered);
            return;
        }
        // The lit cloud takes the air in its own light before it is handed on; the sky it fogs toward
        // takes it as the sky does.
        Atmosphere sky = atmosphere();
        vec3 skyBehind = mix(fogColor, skyOf(direction, sky), sky.horizon.w);
        if (transmittance < 1.0) skyBehind = airOverShown(skyBehind, transmittance, scattered);
        vec3 lit = encodeSrgb(decodeSrgb(colour.rgb) * transmittance + scattered);
        colour.rgb = mix(gradeReadsScene() ? sceneShown(lit) : lit, skyBehind, cloudMark.r);
        return;
    }

    float fog = cameraWater && underwater ? renderEdgeFog(player) : distanceFog(player);
    fogShare = depth < 1.0 ? fog : 0.0;
    // Under Vibrant Visuals Bedrock fogs toward the sky scattering term in the pixel's direction, so a
    // far mountain fades into the sky behind it; a fog file sets only the distances.
    // In lava and powder snow it fogs toward the fog colour (AtmosphericScatteringToggles.y, read from the
    // Bedrock client 1.26.65.1).
    Atmosphere sky = atmosphere();
    vec3 fogTarget = sky.curveSaturation.z > 0.0 ? fogColor : mix(fogColor, skyOf(direction, sky), sky.horizon.w);
    if (depth >= 1.0) return;
    float viewDepth = -viewPositionAt(texcoord, depth).z;
    float transmittance;
    vec3 scattered = airScattered(direction, distance / max(viewDepth, 1e-4), viewDepth, transmittance) * crack;
    if (!gradeReadsScene()) {
        colour.rgb = encodeSrgb(max(decodeSrgb(mix(colour.rgb, fogTarget, fog)) * transmittance + scattered,
            0.0));
        return;
    }
    // The lit pixel takes the air in its own light and the fog's share, already shown as the sky, takes
    // it as the sky does, so a far pixel the fog took meets the air over the sky behind it.
    handedOn = true;
    vec3 lit = sceneShown(encodeSrgb(max(decodeSrgb(colour.rgb) * transmittance + scattered, 0.0)));
    vec3 fogged = transmittance < 1.0 ? airOverShown(fogTarget, transmittance, scattered) : fogTarget;
    colour.rgb = mix(lit, fogged, fog);
}

// The grade's scene light in lux of a pixel shown as it reads one (shownOfLux undone).
vec3 luxOfShown(vec3 shown) {
    return genericUncurve(decodeSrgb(shown), genericCurveNumbers(), genericCrossSaturation()) / referenceExposure();
}

// A layer of premultiplied linear light `layer` whose distance from the eye is `distance` laid over the
// frame shade() handed on, as Bedrock's forward passes blend over its frame: fogged toward the sky in
// its direction by Java's fog distances at its own distance, and the air between the eye and it over
// that. Under water it is laid on as it is.
void layOver(vec4 layer, float distance) {
    vec3 lit = layer.rgb / layer.a;
    if (isEyeInWater != 0) {
        colour.rgb = gradeReadsScene() ? shownOfLux(mix(luxOfShown(colour.rgb), lit / SURFACE_PER_LUX, layer.a))
            : encodeSrgb(mix(decodeSrgb(colour.rgb), lit, layer.a));
        return;
    }
    vec3 direction = normalize(playerPositionOf(viewPositionAt(texcoord, 0.5)));
    float alongRay = 1.0 / max(dot(direction, mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -1.0)), 1e-4);
    float fog = distanceFog(direction * distance);
    Atmosphere sky = atmosphere();
    vec3 fogTarget = mix(fogColor, skyOf(direction, sky), sky.horizon.w);
    float transmittance;
    vec3 scattered = airScattered(direction, alongRay, distance / alongRay, transmittance);
    if (!gradeReadsScene()) {
        vec3 shown = decodeSrgb(mix(encodeSrgb(lit), fogTarget, fog)) * transmittance + scattered;
        colour.rgb = encodeSrgb(max(mix(decodeSrgb(colour.rgb), shown, layer.a), 0.0));
        return;
    }
    vec3 shownLit = sceneShown(encodeSrgb(max(lit * transmittance + scattered, 0.0)));
    vec3 fogged = transmittance < 1.0 ? airOverShown(fogTarget, transmittance, scattered) : fogTarget;
    colour.rgb = shownOfLux(mix(luxOfShown(colour.rgb), luxOfShown(mix(shownLit, fogged, fog)), layer.a));
}

// VibrantDebug's term of a pixel the deferred pass lit, handed on as the grade reads a lit pixel with no
// fog, air or layer over it; the terms of the indirect specular are worked out here, the others are the
// deferred pass's. Any other pixel reads nothing.
void debugShade(int term) {
    colour = texelFetch(colortex0, ivec2(gl_FragCoord.xy), 0);
    float depth = texture(depthtex1, texcoord).r;
    vec4 surfaceAlbedo = texelFetch(colortex1, ivec2(gl_FragCoord.xy), 0);
    if (surfaceAlbedo.a < 0.5 || depth >= 1.0 || !bedrockLight()) {
        colour.rgb = shownOfLux(vec3(0.0));
        return;
    }
    vec3 light = decodeSrgb(colour.rgb);
    if (term == DEBUG_SPECULAR || term == DEBUG_PROBE || term == DEBUG_SPLIT) {
        vec4 surface = texelFetch(colortex2, ivec2(gl_FragCoord.xy), 0);
        vec4 material = partOn(PART_PBR) ? texelFetch(colortex3, ivec2(gl_FragCoord.xy), 0) : vec4(surface.xy, 0.0, 1.0);
        vec3 view = viewPositionAt(texcoord, depth);
        vec3 normal = fromOctahedral(material.xy);
        vec3 toEye = -normalize(view);
        vec3 reflectance = mix(vec3(0.04), decodeGamma(surfaceAlbedo.rgb), material.z);
        vec2 scale = splitSum(brdfTable, max(dot(normal, toEye), 0.0), material.w);
        if (term == DEBUG_SPECULAR) {
            // A frame adds the indirect specular under Sun Shadows or PBR alone, as shade() does.
            light = partOn(PART_SUN_SHADOWS) || partOn(PART_PBR)
                ? indirectSpecular(view, normal, reflectance, material.w, lightLevel(surface.w),
                    surface_block_light(lightLevel(surface.z)), material.z)
                : vec3(0.0);
        } else if (term == DEBUG_PROBE) {
            light = storedSky(colortex7, mat3(gbufferModelViewInverse) * reflect(-toEye, normal), material.w,
                probeView());
        } else {
            light = vec3(reflectance.g * scale.x + scale.y, scale) * SURFACE_PER_LUX;
        }
    }
    colour.rgb = shownOfLux(light / SURFACE_PER_LUX);
}

void main() {
    if (debugTerm() > 0) {
        debugShade(debugTerm());
        return;
    }
    shade();
    if (gradeReadsScene() && !handedOn && sceneDepth < 1.0) {
        colour.rgb = mix(sceneShown(colour.rgb), colour.rgb, fogShare);
    }
    if (translucentLayer.a > 0.0 && !translucentLaid) layOver(translucentLayer, translucentDistanceOf(translucentLayer));
    // Rain and snow (gbuffers_weather), each drop at its own distance.
    vec4 weather = texelFetch(colortex10, ivec2(gl_FragCoord.xy), 0);
    if (weather.a > 0.0) layOver(weather, texelFetch(colortex11, ivec2(gl_FragCoord.xy), 0).r / weather.a);
}
