#version 330 compatibility

// Translucent terrain. Water, while the player has Water on and a pack states the water of its place, leaves the
// colour behind it alone and writes its surface for the composite pass, which draws the water the
// way Bedrock's water passes do: the normal its waves give it, or with no waves its texture's normal
// map, its light and its texture's roughness and reflectance (water.glsl's waterSurface). Everything
// else (ice, glass, water with Water off) is drawn over a frame the deferred pass already lit, so
// while that pass lights with Bedrock's light (bedrockLight) it is lit the same way as a rough
// dielectric: the sun or the moon, shadowed under Sun Shadows, and Bedrock's ambient light with Java's
// shade of the face. Lit by Java's light map instead, ice at night stood several times brighter than
// the ground around it, which the exposure then lifted into a glow. Otherwise it keeps Java's colours.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/water_biomes.glsl"
#include "/lib/common.glsl"
#include "/lib/water.glsl"
#include "/lib/surface.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/sky_reflection.glsl"
#include "/lib/shadow.glsl"

uniform sampler2D gtexture;
uniform sampler2D javaLightmap;
uniform mat4 gbufferModelView;
uniform mat4 gbufferModelViewInverse;
uniform vec3 shadowLightPosition;
uniform sampler2D normals;
uniform sampler2D specular;
uniform sampler2D lightmap;
uniform float alphaTestRef;
uniform vec3 cameraPosition;
uniform float frameTimeCounter;

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 worldNormal;
in vec3 playerPosition;
flat in int water;

/* RENDERTARGETS: 0,5 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 surfaceOut;

// The normal the water's texture set gives a face with no waves, through the face's tangent frame, as
// Bedrock's water surface buffer reads it: tilted by the map only while the map's mip level is under one,
// the tilt fading by the square of that level, so the water lies flat past a texel a pixel.
vec3 textureNormal(vec3 face) {
    vec2 texels = vec2(textureSize(normals, 0));
    vec2 acrossX = dFdx(uv) * texels;
    vec2 acrossY = dFdy(uv) * texels;
    float level = max(0.0, 0.5 * log2(max(dot(acrossX, acrossX), dot(acrossY, acrossY))));
    if (level > 1.0) return face;
    vec2 xy = texture(normals, uv).rg * 2.0 - 1.0;
    float z = sqrt(max(1.0 - dot(xy, xy), 1e-4));
    vec3 tilted = normalize(vec3(xy / z * (1.0 - level * level), 1.0));
    return surface_to_world(tilted, face, playerPosition, uv);
}

// The translucent texel lit as deferred.fsh lights an opaque one with no texture set, in linear light.
vec3 bedrockLit(vec3 albedo, vec3 face) {
    vec3 light = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    float facingLight = max(dot(face, light), 0.0);
    // No direct light where the sky light is nothing, as in deferred.fsh.
    float sunlit = floor(lightCoord.y * 16.0) > 0.0 ? 1.0 : 0.0;
    bool shadows = partOn(PART_SUN_SHADOWS);
    if (shadows && sunlit > 0.0) {
        vec3 player = blockyShadows()
            ? texelCentre(playerPosition, face, cameraPosition, 1.0 / shadowTexels()) : playerPosition;
        float viewDepth = -(gbufferModelView * vec4(playerPosition, 1.0)).z;
        sunlit = facingLight > 0.0 ? sunVisibility(player, face, light, facingLight, viewDepth, blockyShadows()) : 0.0;
    }
    const float NO_LIGHT = 0.5 / 16.0;
    vec3 javaSky = decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, 15.5 / 16.0)));
    vec3 sky = directionalHue(decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, lightCoord.y))), javaSky);
    vec3 sun = shadows ? directionalHue(javaSky, javaSky) : sky;
    vec3 direct = surface_direct(albedo, face, -normalize(playerPosition), light, vec3(0.0, 0.0, 1.0),
        sun * SURFACE_DIRECT * sunlit);
    vec3 block = surface_block_light(clamp((lightCoord.x * 16.0 - 0.5) / 15.0, 0.0, 1.0));
    float skyLevel = clamp((lightCoord.y * 16.0 - 0.5) / 15.0, 0.0, 1.0);
    SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
    return direct + albedo * surface_ambient(ambient, skyLevel, block) * pow(javaShade(face), 2.2);
}

void main() {
    // Worked out before any branch, since it reads how the texture point changes across the screen.
    vec3 textured = textureNormal(normalize(worldNormal));
    vec4 albedo = texture(gtexture, uv) * tint;
    WaterHere here;
    if (water == 0 || !partOn(PART_WATER) || !waterAt(cameraPosition + playerPosition, here)) {
        if (albedo.a < alphaTestRef) discard;
        vec3 face = normalize(worldNormal);
        colour = bedrockLight()
            ? vec4(encodeSrgb(clamp(bedrockLit(decodeGamma(albedo.rgb), face), 0.0, 1.0)), albedo.a)
            : vec4(albedo.rgb * texture(lightmap, lightCoord).rgb * javaShade(face), albedo.a);
        surfaceOut = vec4(0.0);
        return;
    }

    vec3 face = normalize(worldNormal);
    Waves settings = waves();
    vec3 normal = settings.enabled ? waveNormal(cameraPosition + playerPosition, face, frameTimeCounter, settings)
        : textured;

    // `_s` as gbuffer_fragment.glsl reads it, where the texture states one: a smoothness of nothing is
    // Iris's default for a texture with none, which leaves Mojang's water_still_grey means.
    vec4 smoothReflectEmit = texture(specular, uv);
    bool stated = smoothReflectEmit.r > 0.0;
    float roughness = stated ? (1.0 - smoothReflectEmit.r) * (1.0 - smoothReflectEmit.r) : WATER_ROUGHNESS;
    float stored = smoothReflectEmit.g * 255.0;
    float metalness = WATER_METALNESS;
    if (stated) metalness = stored >= 229.5 ? 1.0 : (stored <= 10.5 ? 0.0 : stored / 229.0);
    float reflectance = mix(SURFACE_DIELECTRIC, dot(decodeGamma(texture(gtexture, uv).rgb), SURFACE_LUMA), metalness);
    colour = vec4(0.0);
    surfaceOut = waterSurface(normal, lightCoord, roughness, reflectance);
}
