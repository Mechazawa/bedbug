#version 330 compatibility
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
#extension GL_ARB_shader_image_load_store : require
#endif

// Everything after the opaque world is lit, in the order Bedrock lays it on:
//
// - The reflections, while the player has them on and the deferred pass lit the pixel: Bedrock's
//   indirect specular, the sky probe and, under Screen space, what the screen shows, or under Ray
//   traced the blocks around the camera, by the split sum.
// - The water, while the player has Water on and a pack states it: the caustics on what lies under
//   it, the water between the eye and what is seen through it, dimmed and lit as WaterPass draws
//   it, and the surface, which lets Bedrock's share of the light through and reflects the sun or
//   the moon and the sky.
// - Java's fog over everything drawn. Under water the water above takes the place of Java's water
//   fog, so only the edge of the render distance is fogged.
// - The volumetric air the camera is in, as Bedrock's volume scattering integrates it: a march along
//   each pixel's ray through the density ramp, lit by the directional light where the shadow map
//   sees it (with Sun Shadows on, which casts light shafts), by the sky's ambient light at the
//   camera from all around, and under Point Lights by every block shedding light near each step.
//   VolumetricFogPass draws the same air in closed form when nothing casts a shadow.

uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D colortex3;
uniform sampler2D colortex4;
uniform sampler2D colortex5;
uniform sampler2D colortex6;
uniform sampler2D depthtex1;
uniform sampler2D javaLightmap;
uniform mat4 gbufferModelView;
uniform float viewWidth;
uniform float viewHeight;
uniform vec3 fogColor;
uniform float fogStart;
uniform float fogEnd;
uniform float far;
uniform float frameTimeCounter;
uniform int isEyeInWater;
uniform vec3 cameraPosition;
uniform vec3 shadowLightPosition;
uniform sampler2D waterLight;

#include "/lib/state.glsl"
#include "/lib/screen.glsl"
#include "/lib/shadow.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"
#include "/lib/sky_reflection.glsl"
#include "/lib/water_biomes.glsl"
#include "/lib/water.glsl"
// The sun reaches the water where the shadow map sees it, and with Sun Shadows off where
// waterSunTrace finds it; nowhere a block of no sky light.
#define WATER_SUN_VISIBILITY(place, eyeOffset) (waterSkyGate(waterLightSampler, place) \
    * (partOn(PART_SUN_SHADOWS) ? airVisibility(eyeOffset) : waterSunTrace(waterLightSampler, place, waterToward)))
#include "/lib/water_light.glsl"
#include "/lib/reflections.glsl"
#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/point_lights.glsl"

in vec2 texcoord;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

const float PI = 3.14159265;
// Bedrock's volume: 96 slices of view depth from 0.025 to 250 blocks spaced by exp(4t), the ultra
// settings of its renderer's volumetric_fog_configuration. A pixel past the centre of the last slice
// sees the air to there, as Volumetric.Volume.REACH.
const int AIR_SLICES = 96;
const float AIR_NEAR = 0.025;
const float AIR_FAR = 250.0;

float linearFog(float distance, float start, float end) {
    return clamp((distance - start) / max(end - start, 1e-4), 0.0, 1.0);
}

float airShare(vec4 density, float height) {
    if (density.w > 0.5) return 1.0;
    if (density.y == density.z) return height <= density.y ? 1.0 : 0.0;
    return clamp((density.y - height) / (density.y - density.z), 0.0, 1.0);
}

float sliceDepth(float t) {
    return AIR_NEAR + (AIR_FAR - AIR_NEAR) * (exp(4.0 * t) - 1.0) / (exp(4.0) - 1.0);
}

// A four by four ordered offset, so the steps of neighbouring pixels interleave.
float stepOffset(vec2 pixel) {
    ivec2 cell = ivec2(pixel) & 3;
    const float order[16] = float[](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0,
        13.0, 5.0);
    return (order[cell.y * 4 + cell.x] + 0.5) / 16.0;
}

// The water the camera is in, from the eye along the unit world `direction` for `distance` blocks, as
// WaterPass draws it: what lies beyond dimmed per channel and the light the water scatters on the way.
// Linear light.
vec3 throughWater(vec3 behind, vec3 direction, float distance) {
    float travelled = min(distance, waterReach());
    vec3 place = mod(cameraPosition, float(WATER_LIGHT_SIDE));
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    return behind * exp(-waterExtinction() * travelled) + waterInScatter(waterLight, javaLightmap, place, vec3(0.0),
        direction, travelled, waterAlbedo(), waterVolumeExtinction(), waterPhaseG(), towardLight, directionalLight(),
        waterJitter(gl_FragCoord.xy), waterLightLevels(waterLight, place, vec2(1.0, 0.0)));
}

// The same through the water of one place, from a surface `offset` from the eye on.
vec3 throughWater(vec3 behind, vec3 offset, float distance, WaterHere water) {
    float travelled = min(distance, waterReach());
    vec3 place = mod(cameraPosition, float(WATER_LIGHT_SIDE)) + offset;
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    return behind * exp(-water.extinction * travelled) + waterInScatter(waterLight, javaLightmap, place, offset,
        normalize(offset), travelled, water.albedo, water.volumeExtinction, waterPhaseG(), towardLight,
        directionalLight(), waterJitter(gl_FragCoord.xy), waterLightLevels(waterLight, place, vec2(1.0, 0.0)));
}

// The light the water around the camera scatters toward the eye along `direction` once it fills the
// whole view.
vec3 waterGlow(vec3 direction) {
    vec3 place = mod(cameraPosition, float(WATER_LIGHT_SIDE));
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    float sunlit = waterSkyGate(waterLight, place)
        * (partOn(PART_SUN_SHADOWS) ? airVisibility(vec3(0.0)) : waterSunTrace(waterLight, place, towardLight));
    return waterAlbedo() * (directionalLight() * waterPhase(waterPhaseG(), dot(direction, towardLight)) * sunlit
        + waterAmbient(javaLightmap, waterLightLevels(waterLight, place, vec2(1.0, 0.0))));
}

// Bedrock's indirect specular of a surface: the sky probe by skyReflectionWeight, at least the
// block light a metal throws back, with what the screen shows laid over it by the march's
// confidence, all by the split sum. Linear light.
vec3 indirectSpecular(vec3 view, vec3 normal, vec3 reflectance, float roughness, float skyLevel,
    vec3 metalFloor) {
    vec3 toEye = -normalize(view);
    vec3 reflected = mat3(gbufferModelViewInverse) * reflect(-toEye, normal);
    vec3 environment = prefilteredSky(reflected, roughness, skyColor, fogColor, far) * skyReflectionWeight(skyLevel);
    const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
    if (dot(environment, LUMA) < dot(metalFloor, LUMA)) environment = metalFloor;
    if (reflections() == REFLECTIONS_SCREEN_SPACE) {
        vec3 hit = screenSpaceReflection(depthtex1, colortex2, view, normal, roughness,
            vec2(viewWidth, viewHeight));
        if (hit.z > 0.0) environment = mix(environment, reflectToLinear(texture(colortex0, hit.xy).rgb), hit.z);
    }
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (reflections() == REFLECTIONS_RAY_TRACED && roughness <= SSR_ROUGHNESS_CUTOFF) {
        vec3 worldNormal = mat3(gbufferModelViewInverse) * normal;
        vec3 start = playerPositionOf(view) + worldNormal * 0.05;
        vec3 entered;
        float travelled;
        vec4 block = traceVoxels(cameraPosition + start - vec3(voxelOrigin(cameraPosition)), reflected, entered,
            travelled);
        if (block.a > 0.25) {
            const float NO_LIGHT = 0.5 / 16.0;
            float skyLevel = (block.a - 0.5) * 2.0;
            vec3 sky = surface_linear(texture(javaLightmap, vec2(NO_LIGHT, (skyLevel * 15.0 + 0.5) / 16.0)).rgb);
            vec3 point = start + reflected * travelled + entered * 0.05;
            vec3 light = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
            float lit = max(dot(entered, light), 0.0) * airVisibility(point);
            vec3 radiance = surface_linear(block.rgb) * sky * (SURFACE_DIRECT * lit + SURFACE_AMBIENT);
            float fade = 1.0 - (max(roughness, SSR_ROUGHNESS_FADE_START) - SSR_ROUGHNESS_FADE_START)
                / (SSR_ROUGHNESS_CUTOFF - SSR_ROUGHNESS_FADE_START);
            environment = mix(environment, radiance, fade);
        }
    }
#endif
    vec2 scale = splitSum(max(dot(normal, toEye), 0.0), roughness);
    return environment * (reflectance * scale.x + scale.y);
}

void main() {
    colour = texture(colortex0, texcoord);
    float depth = texture(depthtex0, texcoord).r;
    float behindDepth = texture(depthtex1, texcoord).r;
    vec3 player = playerPositionOf(viewPositionAt(texcoord, depth));
    vec3 direction = normalize(player);
    float reach = waterReach();
    float distance = depth < 1.0 ? length(player) : reach;
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    bool underwater = isEyeInWater == 1;
    // The water the camera is in, and a water surface gbuffers_water drew where its place has water.
    bool cameraWater = partOn(PART_WATER) && waterStated();
    vec4 water = texture(colortex5, texcoord);
    bool surface = partOn(PART_WATER) && water.a > 0.5;
    bool reflecting = reflections() != REFLECTIONS_OFF;
    const float NO_LIGHT = 0.5 / 16.0;

    vec4 surfaceAlbedo = texture(colortex1, texcoord);
    if (surfaceAlbedo.a > 0.5 && behindDepth < 1.0 && (partOn(PART_SUN_SHADOWS) || partOn(PART_PBR))) {
        vec4 surface = texture(colortex2, texcoord);
        vec4 material = partOn(PART_PBR) ? texture(colortex3, texcoord) : vec4(surface.xy, 0.0, 1.0);
        vec3 linearAlbedo = surface_linear(surfaceAlbedo.rgb);
        // The block light alone: Java's light map is not black where neither light reaches.
        vec3 metalFloor = max(surface_linear(texture(javaLightmap, vec2(surface.z, NO_LIGHT)).rgb)
            - surface_linear(texture(javaLightmap, vec2(NO_LIGHT)).rgb), 0.0) * material.z;
        float skyLevel = clamp((surface.w * 16.0 - 0.5) / 15.0, 0.0, 1.0);
        vec3 specular = indirectSpecular(viewPositionAt(texcoord, behindDepth), fromOctahedral(material.xy),
            mix(vec3(0.04), linearAlbedo, material.z), material.w, skyLevel, metalFloor);
        colour.rgb = surface_encoded(surface_linear(colour.rgb) + specular);
    }

    if (cameraWater || surface) {
        vec3 behindPlayer = playerPositionOf(viewPositionAt(texcoord, behindDepth));

        // Caustics multiply the directional light of a lit surface seen through a water surface from
        // above, or seen through no water surface from below one.
        vec3 direct = texture(colortex6, texcoord).rgb;
        if (behindDepth < 1.0 && surface != underwater && any(greaterThan(direct, vec3(0.0)))) {
            vec3 normal = fromOctahedral(texture(colortex2, texcoord).xy);
            float multiplier = causticsMultiplier(cameraPosition + behindPlayer,
                mat3(gbufferModelViewInverse) * normal, frameTimeCounter, caustics());
            colour.rgb = surface_encoded(surface_linear(colour.rgb) + direct * (multiplier - 1.0));
        }

        vec3 seen = srgbToLinear(colour.rgb);
        if (surface) {
            vec3 normal = fromOctahedral(water.xy);
            float facing = max(dot(normal, -direction), 0.0);
            if (underwater) {
                float through = waterTransmittance(facing, true);
                seen = seen * through + waterGlow(direction) * (1.0 - through);
            } else {
                float behind = behindDepth < 1.0 ? length(behindPlayer) : reach;
                WaterHere here;
                waterAt(cameraPosition + player, here);
                seen = throughWater(seen, player, behind - distance, here);
                float sunlit = partOn(PART_SUN_SHADOWS) ? airVisibility(player) : 1.0;
                float skyLight = clamp((water.z * 16.0 - 0.5) / 15.0, 0.0, 1.0);
                vec3 ambient;
                if (reflecting) {
                    ambient = indirectSpecular(viewPositionAt(texcoord, depth), mat3(gbufferModelView) * normal,
                        vec3(0.02), WATER_ROUGHNESS, skyLight, vec3(0.0));
                } else {
                    ambient = srgbToLinear(skyColor) * skyLight * (0.02 + 0.98 * pow(1.0 - facing, 5.0));
                }
                seen = seen * waterTransmittance(facing, false)
                    + directionalLight() * waterSunSpecular(normal, -direction, towardLight) * sunlit + ambient;
            }
        }
        if (underwater && cameraWater) seen = throughWater(seen, direction, distance);
        colour.rgb = linearToSrgb(seen);
    }

    if (depth >= 1.0 && !(cameraWater && underwater)) return;

    float renderStart = far - clamp(far / 10.0, 4.0, 64.0);
    float renderFog = linearFog(max(length(player.xz), abs(player.y)), renderStart, far);
    float fog = cameraWater && underwater ? renderFog : max(linearFog(distance, fogStart, fogEnd), renderFog);
    if (depth < 1.0) colour.rgb = mix(colour.rgb, fogColor, fog);

    vec4 density = airDensity();
    if (!partOn(PART_VOLUMETRIC_FOG) || isEyeInWater != 0 || density.x <= 0.0 || depth >= 1.0) return;

    bool shafts = partOn(PART_SUN_SHADOWS);
    vec3 directional = directionalLight() * henyeyGreenstein(airPhaseG(), dot(direction, towardLight));
    vec3 albedo = airAlbedo();
    vec3 ambient = airAmbient();
    float extinction = airExtinction() * density.x;
    float viewDepth = -viewPositionAt(texcoord, depth).z;
    float alongRay = distance / max(viewDepth, 1e-4);
    float end = min(viewDepth, sliceDepth((float(AIR_SLICES) - 0.5) / float(AIR_SLICES)));
    float offset = stepOffset(gl_FragCoord.xy);
    bool points = partOn(PART_POINT_LIGHTS);
    vec3 gridCorner = cameraPosition - vec3(voxelOrigin(cameraPosition));

    // The air is integrated in linear light, as Bedrock's volume is, so a little light scattered
    // in a dark place shows as much as it does in Bedrock's frame.
    float transmittance = 1.0;
    vec3 scattered = vec3(0.0);
    float from = 0.0;
    for (int k = 0; k < AIR_SLICES && from < end; k++) {
        float to = min(sliceDepth((float(k) + 0.5) / float(AIR_SLICES)), end);
        float stepLength = (to - from) * alongRay;
        vec3 point = direction * (mix(from, to, offset) * alongRay);
        float stepTransmittance = exp(-extinction * airShare(density, cameraPosition.y + point.y) * stepLength);
        float seen = shafts ? airVisibility(point) : 1.0;
        vec3 inScattered = directional * seen + ambient;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
        if (points) inScattered += pointScattered(gridCorner + point, direction, airPhaseG());
#endif
        scattered += transmittance * albedo * inScattered * (1.0 - stepTransmittance);
        transmittance *= stepTransmittance;
        from = to;
    }
    colour.rgb = surface_encoded(surface_linear(colour.rgb) * transmittance + scattered);
}
