#version 330 compatibility
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
#extension GL_ARB_shader_image_load_store : require
#endif

// Lights what the opaque programs drew the way Bedrock's deferred shading does while the player has
// Sun Shadows, PBR or Point Lights on: with the sun's or the moon's shadow under Sun Shadows, by the
// surface a texture set states under PBR (its subsurface share included, from colortex4's green), and by
// every block shedding light near it under Point
// Lights, each at the middle of its texel. Anything else keeps Java's colour. The directional light's
// share of a lit pixel goes to colortex6 in linear light, for the caustics the composite pass lays under water.
//
// In the End, while the sky rows hold Bedrock's End sky, every sky pixel is that sky (endSkyRadiance),
// its texture read where Java's End sky cube lays it in the pixel's direction and decoded by the 2.2
// power, handed on as the sky is.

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
#include "/lib/end_sky.glsl"
#include "/lib/sky_reflection.glsl"

/*
const int colortex0Format = RGBA16F;
const int colortex1Format = RGBA8;
const int colortex2Format = RGBA16;
const int colortex3Format = RGBA16;
const int colortex4Format = RG8;
const int colortex5Format = RGBA16;
const vec4 colortex5ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
const int colortex6Format = RGB16F;
const vec4 colortex6ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
const vec4 colortex1ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
// The enchantment glint gbuffers_armor_glint lays down for the composite pass to light.
const int colortex8Format = RGB16F;
const vec4 colortex8ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
// The cracks of a block being mined, which gbuffers_damagedblock lays down for the composite pass to
// multiply the lit scene by, with their distance in alpha. White leaves the pixel as it is.
const int colortex9Format = RGBA16F;
const vec4 colortex9ClearColor = vec4(1.0, 1.0, 1.0, 1.0);
// Rain and snow, which gbuffers_weather lays down for the composite pass to fog and lay over the frame.
const int colortex10Format = RGBA16F;
const vec4 colortex10ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
const int colortex11Format = R16F;
const vec4 colortex11ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
// Translucent blocks and blended particles, which gbuffers_water and gbuffers_particles_translucent lay
// down the same way for the composite pass to fog and lay over the frame.
const int colortex12Format = RGBA16F;
const vec4 colortex12ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
const int colortex13Format = R16F;
const vec4 colortex13ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
// The screen space reflection's march of each pixel and its gap fills: the hit's place on screen and the
// confidence (composite, composite1), at a float's precision so a hit lands on its own texel.
const int colortex14Format = RGBA32F;
const int colortex15Format = RGBA32F;
*/

uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D colortex3;
uniform sampler2D colortex4;
uniform sampler2D javaLightmap;
uniform sampler2D endSkyTexture;
uniform vec3 shadowLightPosition;
uniform vec3 cameraPosition;

#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/light_walk.glsl"
#include "/lib/point_lights.glsl"
#include "/lib/bedrock_light.glsl"

in vec2 texcoord;

// The way a face looks, numbered from 1 for VibrantDebug's sky term: down, up, west, east, north, south.
float faceIndex(vec3 worldFace) {
    vec3 size = abs(worldFace);
    if (size.y >= max(size.x, size.z)) return worldFace.y < 0.0 ? 1.0 : 2.0;
    if (size.x >= size.z) return worldFace.x < 0.0 ? 3.0 : 4.0;
    return worldFace.z < 0.0 ? 5.0 : 6.0;
}

/* RENDERTARGETS: 0,6 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 directOut;

void main() {
    colour = texelFetch(colortex0, ivec2(gl_FragCoord.xy), 0);
    directOut = vec4(0.0);
    float depth = texture(depthtex0, texcoord).r;
    vec3 viewPosition = viewPositionAt(texcoord, depth);
    vec3 player = playerPositionOf(viewPosition);
    if (endSkyDrawn() && depth >= 1.0) {
        vec3 direction = normalize(player);
        vec3 texel = decodeGamma(texture(endSkyTexture, endSkyPlace(direction)).rgb);
        Atmosphere sky = atmosphere();
        colour = vec4(skyLightOf(endSkyRadiance(direction, sky, texel), sky), 1.0);
        return;
    }
    vec4 albedo = texelFetch(colortex1, ivec2(gl_FragCoord.xy), 0);
    bool pbr = partOn(PART_PBR);
    bool points = partOn(PART_POINT_LIGHTS) && blockLightQuality() >= BLOCK_LIGHT_POINT;
    if (albedo.a < 0.5 || !bedrockLight()) return;

    vec4 surface = texelFetch(colortex2, ivec2(gl_FragCoord.xy), 0);
    vec4 material = texelFetch(colortex3, ivec2(gl_FragCoord.xy), 0);
    vec3 face = fromOctahedral(surface.xy);
    vec3 normal = pbr ? fromOctahedral(material.xy) : face;
    vec2 emissiveSubsurface = texelFetch(colortex4, ivec2(gl_FragCoord.xy), 0).rg;
    // A whole emission comes only from a burning entity's fire (gbuffer_fragment.glsl), which glows
    // with no texture set, so it glows with PBR off too.
    vec3 mer = pbr ? vec3(material.z, emissiveSubsurface.r, material.w)
        : vec3(0.0, emissiveSubsurface.r > 0.999 ? 1.0 : 0.0, 1.0);
    float subsurface = pbr ? emissiveSubsurface.g : 0.0;
    vec3 light = normalize(shadowLightPosition);
    mat3 toWorld = mat3(gbufferModelViewInverse);
    if (blockyShadows()) player = texelCentre(player, toWorld * face, cameraPosition, 1.0 / shadowTexels());
    float sunlit = sunReach(player, toWorld * face, toWorld * normal, toWorld * light, -viewPosition.z, surface.w,
        cameraPosition + player, subsurface > 0.0);
    float through = subsurface > 0.0 ? sunThrough(player, toWorld * normal, toWorld * light, surface.w) : 0.0;

    vec3 linearAlbedo = decodeGamma(albedo.rgb);
    vec3 view = normalize(-viewPosition);
    vec3 direct = surface_direct(linearAlbedo, normal, view, light, mer, sunLightAt(surface.w) * SURFACE_DIRECT, sunlit,
        vec2(subsurface, through));
    directOut = vec4(direct, 1.0);
    vec3 blockLight = surface_block_light(lightLevel(surface.z));
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    vec3 gridPoint = cameraPosition + player - vec3(voxelOrigin(cameraPosition));
    blockLight = staticBlockLight(gridPoint, toWorld * face, lightLevel(surface.z));
#endif
    vec3 lit = direct + linearAlbedo * (1.0 - mer.r) * bedrockAmbient(surface.zw, blockLight)
        + surface_emission(linearAlbedo, mer.g, emissiveDesaturation());
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (points) {
        lit += pointLit(gridPoint, toWorld * face, linearAlbedo,
            toWorld * normal, -normalize(player), mer, subsurface, surface.z * 16.0 - 0.5,
            blockLightQuality() == BLOCK_LIGHT_SHADOWED);
    }
#endif
    // VibrantDebug: one term in place of the lit pixel. A plain number stands as that many lux, which
    // the composite pass hands on as it hands on any lit pixel. The terms of the indirect specular are
    // the composite pass's, and the pixel keeps its light here, which its reflections read.
    int term = debugTerm();
    float skyLevel = lightLevel(surface.w);
    if (term == DEBUG_SKY) {
        lit = vec3(skyLevel, skyReflectionWeight(skyLevel, skyIntensity()),
            subsurface > 0.0 ? faceIndex(toWorld * face) : 0.0) * SURFACE_PER_LUX;
    } else if (term == DEBUG_AMBIENT) {
        lit = bedrockAmbient(surface.zw, blockLight);
    } else if (term == DEBUG_DIRECT) {
        lit = surface_direct(vec3(1.0), normal, view, light, mer, sunLightAt(surface.w) * SURFACE_DIRECT, sunlit,
            vec2(subsurface, through));
    } else if (term == DEBUG_ALBEDO) {
        lit = linearAlbedo * SURFACE_PER_LUX;
    } else if (term == DEBUG_SUBSURFACE) {
        lit = vec3(sunlit, through, subsurface) * SURFACE_PER_LUX;
    }
    colour = vec4(encodeSrgb(max(lit, 0.0)), colour.a);
}
