#version 330 compatibility

// Translucent terrain. Water, while the player has Water on and a pack states the water of its place, leaves the
// colour behind it alone and writes its surface for the composite pass, which draws the water the
// way Bedrock's water passes do: the normal its waves give it, or with no waves its texture's normal
// map, its light and its texture's roughness and reflectance (water.glsl's waterSurface). Everything
// else (ice, glass, water with Water off) is drawn over a frame the deferred pass already lit, so
// while that pass lights with Bedrock's light (bedrockLight) it is lit as Bedrock's forward pass
// lights translucent blocks (ForwardPBRTransparent): the sun or the moon, shadowed under Sun Shadows,
// Bedrock's ambient light with Java's shade of the face, the glow, and the ambient specular, all by
// the texture set under PBR and as a rough dielectric otherwise. Lit by Java's light map instead, ice
// at night stood several times brighter than the ground around it, which the exposure then lifted
// into a glow. Otherwise it keeps Java's colours.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/water_biomes.glsl"
#include "/lib/common.glsl"
#include "/lib/water.glsl"
#include "/lib/surface.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/atmosphere.glsl"
#include "/lib/sky_reflection.glsl"
uniform mat4 gbufferModelViewInverse;
#include "/lib/cloud_cells.glsl"
#include "/lib/shadow.glsl"

uniform sampler2D colortex7;
uniform sampler2D brdfTable;
uniform vec3 skyColor;
uniform vec3 fogColor;
uniform float far;
uniform sampler2D gtexture;
uniform sampler2D javaLightmap;
uniform mat4 gbufferModelView;
uniform vec3 shadowLightPosition;
uniform vec3 sunPosition;
uniform vec3 moonPosition;
uniform sampler2D normals;
uniform sampler2D specular;
uniform sampler2D lightmap;
uniform float alphaTestRef;
uniform vec3 cameraPosition;
uniform float frameTimeCounter;

#include "/lib/bedrock_light.glsl"
#include "/lib/cloud_light.glsl"
#include "/lib/cloud_face.glsl"
#include "/lib/probe.glsl"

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

void main() {
    // Worked out before any branch, since it reads how the texture point changes across the screen.
    vec3 textured = textureNormal(normalize(worldNormal));
    vec3 mapped = surface_to_world(surface_normal(normals, uv), normalize(worldNormal), playerPosition, uv);
    vec4 albedo = texture(gtexture, uv) * tint;
    WaterHere here;
    if (water == 0 || !partOn(PART_WATER) || !waterAt(cameraPosition + playerPosition, here)) {
        if (albedo.a < alphaTestRef) discard;
        vec3 face = normalize(worldNormal);
        if (!bedrockLight()) {
            colour = vec4(albedo.rgb * texture(lightmap, lightCoord).rgb * javaShade(face), albedo.a);
            surfaceOut = vec4(0.0);
            return;
        }
        // Lit as deferred.fsh lights an opaque texel, with its texture set under PBR, then the ambient
        // specular composite.fsh adds to an opaque one, with no screen space reflections, as Bedrock's
        // forward pass has none. `_s` is read as gbuffer_fragment.glsl reads it.
        vec3 mer = vec3(0.0, 0.0, 1.0);
        vec3 normal = face;
        if (partOn(PART_PBR)) {
            vec4 smoothReflectEmit = texture(specular, uv);
            float stored = smoothReflectEmit.g * 255.0;
            float rough = 1.0 - smoothReflectEmit.r;
            mer = vec3(stored >= 229.5 ? 1.0 : (stored <= 10.5 ? 0.0 : stored / 229.0),
                smoothReflectEmit.a * 255.0 >= 254.5 ? 0.0 : smoothReflectEmit.a, rough * rough);
            normal = mapped;
        }
        vec3 light = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
        vec3 player = blockyShadows()
            ? texelCentre(playerPosition, face, cameraPosition, 1.0 / shadowTexels()) : playerPosition;
        float viewDepth = -(gbufferModelView * vec4(playerPosition, 1.0)).z;
        float sunlit = sunReach(player, face, normal, light, viewDepth, lightCoord.y, cameraPosition + player, false);
        vec3 linearAlbedo = decodeGamma(albedo.rgb * javaShade(face));
        vec3 toEye = -normalize(playerPosition);
        vec3 lit = surface_direct(linearAlbedo, normal, toEye, light, mer, sunLightAt(lightCoord.y) * SURFACE_DIRECT,
            sunlit, vec2(0.0)) + linearAlbedo * (1.0 - mer.r) * bedrockAmbient(lightCoord)
            + surface_emission(linearAlbedo, mer.g, emissiveDesaturation());
        if (partOn(PART_SUN_SHADOWS) || partOn(PART_PBR)) {
            SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
            vec3 sky = storedSky(colortex7, reflect(-toEye, normal), mer.b, probeView())
                * skyReflectionWeight(lightLevel(lightCoord.y));
            vec3 environment = surface_environment(sky, ambient, surface_block_light(lightLevel(lightCoord.x)), mer.r);
            vec2 scale = splitSum(brdfTable, max(dot(normal, toEye), 0.0), mer.b);
            lit += environment * (mix(vec3(SURFACE_DIELECTRIC), linearAlbedo, mer.r) * scale.x + scale.y);
        }
        colour = vec4(encodeSrgb(max(lit, 0.0)), albedo.a);
        surfaceOut = vec4(0.0);
        return;
    }

    vec3 face = normalize(worldNormal);
    Waves settings = wavesAt(cameraPosition + playerPosition, waves());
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
