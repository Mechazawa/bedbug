#version 330 compatibility
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
#extension GL_ARB_shader_image_load_store : require
#endif

// Translucent terrain. Water, while the player has Water on and a pack states the water of its place, leaves the
// colour behind it alone and writes its surface for the composite pass, which draws the water the
// way Bedrock's water passes do: the normal its waves give it, or with no waves its texture's normal
// map, its light and its texture's roughness and reflectance (water.glsl's waterSurface). Everything
// else (ice, glass, water with Water off), while the deferred pass lights with Bedrock's light
// (bedrockLight), is lit as Bedrock's forward pass lights translucent blocks (ForwardPBRTransparent,
// FINDINGS-RE sections 54 and 91): the sun or the moon, shadowed under Sun Shadows, with the wrap and
// the light from behind of the texture set's subsurface share, under Point Lights and Point Lights+
// every point light of its light cell by the same terms (the point light variant of that pass, sections
// 76.3 and 91.1), Bedrock's ambient light with Java's shade of the face, the glow, and the ambient
// specular, all by the texture set under PBR and as a rough dielectric otherwise. Bedrock fogs such a fragment and lays the air over it before it blends
// it over a frame already fogged at its own depth (section 91.4), so with the eye out of water it is
// written apart from the frame, blended into colortex12 as premultiplied linear light and into
// colortex13 as its distance weighted the same way, for the composite pass to fog at its own distance
// and lay over the frame. Otherwise it keeps Java's colours, laid down the same way.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/volume.glsl"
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
uniform int isEyeInWater;

#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/light_walk.glsl"
#include "/lib/point_lights.glsl"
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
flat in int addonBlock;

/* RENDERTARGETS: 0,5,12,13 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 surfaceOut;
layout(location = 2) out vec4 translucent;
layout(location = 3) out vec4 translucentDistance;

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

// The light `lit`, linear, at `alpha`: into the translucent layer with the eye out of water, else
// blended into the frame.
void layOn(vec3 lit, float alpha) {
    if (isEyeInWater != 0) {
        colour = vec4(encodeSrgb(lit), alpha);
        return;
    }
    colour = vec4(0.0);
    translucent = vec4(lit, alpha);
    translucentDistance = vec4(length(playerPosition), 0.0, 0.0, alpha);
}

void main() {
    // Worked out before any branch, since it reads how the texture point changes across the screen.
    vec3 textured = textureNormal(normalize(worldNormal));
    vec3 mapped = surface_to_world(surface_normal(normals, uv, addonBlock == 1), normalize(worldNormal),
        playerPosition, uv);
    vec4 albedo = texture(gtexture, uv) * tint;
    translucent = vec4(0.0);
    translucentDistance = vec4(0.0);
    WaterHere here;
    if (water == 0 || !partOn(PART_WATER) || !waterAt(cameraPosition + playerPosition, here)) {
        if (albedo.a < alphaTestRef) discard;
        vec3 face = normalize(worldNormal);
        surfaceOut = vec4(0.0);
        if (!bedrockLight()) {
            layOn(decodeSrgb(albedo.rgb * texture(lightmap, lightCoord).rgb * javaShade(face)), albedo.a);
            return;
        }
        // Lit as deferred.fsh lights an opaque texel, with its texture set under PBR, then the ambient
        // specular composite.fsh adds to an opaque one, with no screen space reflections, as Bedrock's
        // forward pass has none. `_s` is read as gbuffer_fragment.glsl reads it, except that the
        // metalness and the subsurface share are both kept, as Bedrock's forward pass keeps both. A
        // block texture no texture set describes faces the world's up (TextureSet.undescribed).
        vec3 mer = vec3(0.0, 0.0, 1.0);
        vec3 normal = face;
        float subsurface = 0.0;
        if (partOn(PART_PBR)) {
            vec4 smoothReflectEmit = texture(specular, uv);
            float stored = smoothReflectEmit.g * 255.0;
            float rough = 1.0 - smoothReflectEmit.r;
            mer = vec3(stored >= 229.5 ? 1.0 : (stored <= 10.5 ? 0.0 : stored / 229.0),
                smoothReflectEmit.a * 255.0 >= 254.5 ? 0.0 : smoothReflectEmit.a, rough * rough);
            subsurface = clamp((smoothReflectEmit.b * 255.0 - 65.0) / 190.0, 0.0, 1.0);
            normal = surface_undescribed(normals, uv) ? vec3(0.0, 1.0, 0.0) : mapped;
        }
        vec3 light = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
        vec3 player = blockyShadows()
            ? texelCentre(playerPosition, face, cameraPosition, 1.0 / shadowTexels()) : playerPosition;
        float viewDepth = -(gbufferModelView * vec4(playerPosition, 1.0)).z;
        bool scatters = subsurface > 0.0;
        float sunlit = sunReach(player, face, normal, light, viewDepth, lightCoord.y, cameraPosition + player,
            scatters);
        float through = scatters ? sunThrough(player, normal, light, lightCoord.y) : 0.0;
        vec3 linearAlbedo = decodeGamma(albedo.rgb * javaShade(face));
        vec3 toEye = -normalize(playerPosition);
        vec3 blockLight = surface_block_light(lightLevel(lightCoord.x));
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
        blockLight = staticBlockLight(cameraPosition + player - vec3(voxelOrigin(cameraPosition)), face,
            lightLevel(lightCoord.x));
#endif
        vec3 lit = surface_direct(linearAlbedo, normal, toEye, light, mer, sunLightAt(lightCoord.y) * SURFACE_DIRECT,
            sunlit, vec2(subsurface, through)) + linearAlbedo * (1.0 - mer.r) * bedrockAmbient(lightCoord, blockLight)
            + surface_emission(linearAlbedo, mer.g, emissiveDesaturation());
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
        if (partOn(PART_POINT_LIGHTS) && blockLightQuality() >= BLOCK_LIGHT_POINT) {
            lit += pointLit(cameraPosition + player - vec3(voxelOrigin(cameraPosition)), face, linearAlbedo,
                normal, toEye, mer, subsurface, lightCoord.x * 16.0 - 0.5, blockLightQuality() == BLOCK_LIGHT_SHADOWED);
        }
#endif
        if (partOn(PART_SUN_SHADOWS) || partOn(PART_PBR)) {
            SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
            vec3 sky = storedSky(colortex7, reflect(-toEye, normal), mer.b, probeView())
                * skyReflectionWeight(lightLevel(lightCoord.y), skyIntensity());
            vec3 environment = surface_environment(sky, ambient, blockLight, mer.r);
            vec2 scale = splitSum(brdfTable, max(dot(normal, toEye), 0.0), mer.b);
            lit += environment * (mix(vec3(SURFACE_DIELECTRIC), linearAlbedo, mer.r) * scale.x + scale.y);
        }
        layOn(max(lit, 0.0), albedo.a);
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
