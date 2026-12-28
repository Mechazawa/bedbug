#version 430 compatibility

// The volumetric air the camera is in, built once a frame for composite.fsh to read: per froxel, a tile of
// AIR_TILE by AIR_TILE pixels by one of the depth slices Volumetric Fog Quality names (airSliceDepth),
// as Bedrock's PopulateVolume lights each froxel and its VolumeScattering integrates them front to back.
// One invocation a tile marches the tile's middle ray through the density ramp, lit by the directional
// light where the shadow map and the clouds see it (with Sun Shadows on, which casts light shafts), by
// the sky's ambient light at the camera from all around, and under Volumetric Lights or Point Lights by
// every block shedding light near each step that no block shuts off from it. Each step holds only the
// share of its air the distance fog leaves there, so no air lies past the fog's end. The steps of
// neighbouring tiles are placed by a four by four ordered offset, which the bilinear read spreads over
// the pixels between them, where Bedrock jitters a froxel over frames.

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

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
layout(rgba16f) uniform writeonly image2D airVolume;
#endif
#include "/lib/air.glsl"

void main() {
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    ivec2 tile = ivec2(gl_GlobalInvocationID.xy);
    if (!airDrawn() || any(greaterThanEqual(tile, airTiles()))) return;
    vec2 middle = min((vec2(tile) + 0.5) * float(AIR_TILE), vec2(viewWidth, viewHeight) - 0.5);
    vec3 direction = normalize(playerPositionOf(viewPositionAt(middle / vec2(viewWidth, viewHeight), 0.5)));
    float alongRay = 1.0 / max(dot(direction, mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -1.0)), 1e-4);

    vec4 density = airDensity();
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
    float offset = stepOffset(vec2(tile));
    bool points = partOn(PART_POINT_LIGHTS);
    vec3 gridCorner = cameraPosition - vec3(voxelOrigin(cameraPosition));

    // The air is integrated in linear light, as Bedrock's volume is, so a little light scattered
    // in a dark place shows as much as it does in Bedrock's frame.
    vec3 scattered = vec3(0.0);
    float transmittance = 1.0;
    // Counted by view depth, from the centre of a slice half a slice before the first, as Bedrock's
    // VolumeScattering steps.
    float from = airSliceDepth(-0.5 / float(slices));
    for (int k = 0; k < slices; k++) {
        float to = airSliceDepth((float(k) + 0.5) / float(slices));
        vec3 point = direction * (mix(from, to, offset) * alongRay);
        // Bedrock's PopulateVolume takes the air away by the distance fog at each froxel.
        float stepTransmittance = exp(-extinction * airShare(density, cameraPosition.y + point.y)
            * (1.0 - distanceFog(point)) * (to - from));
        float seen = shafts
            ? airVisibility(point, mix(from, to, offset), cameraPosition + point, towardLight) : 1.0;
        vec3 inScattered = directional * seen + ambient;
        if (points) inScattered += pointScattered(gridCorner + point, direction, airPhaseG());
        scattered += transmittance * albedo * inScattered * (1.0 - stepTransmittance);
        transmittance *= stepTransmittance;
        imageStore(airVolume, airVolumeTexel(tile, k), vec4(scattered, transmittance));
        from = to;
    }
#endif
}
