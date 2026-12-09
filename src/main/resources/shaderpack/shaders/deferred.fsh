#version 330 compatibility

// Lights what the opaque programs drew the way Bedrock's deferred shading does while the player has
// Sun Shadows, PBR or Point Lights on: with the sun's or the moon's shadow under Sun Shadows, by the
// surface a texture set states under PBR, and by every block shedding light near it under Point
// Lights, each at the middle of its texel. Anything else keeps Java's colour. The directional light's
// share of a lit pixel goes to colortex6 in linear light, for the caustics the composite pass lays under water.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/volume.glsl"
#include "/lib/view_ray.glsl"
#include "/lib/screen.glsl"
#include "/lib/shadow.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"

/*
const int colortex1Format = RGBA8;
const int colortex2Format = RGBA16;
const int colortex3Format = RGBA16;
const int colortex4Format = R8;
const int colortex6Format = RGB16F;
const vec4 colortex6ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
const vec4 colortex1ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
*/

uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D colortex3;
uniform sampler2D colortex4;
uniform sampler2D javaLightmap;
uniform vec3 shadowLightPosition;
uniform vec3 cameraPosition;

#include "/lib/voxels.glsl"
#include "/lib/light_cells.glsl"
#include "/lib/point_lights.glsl"

in vec2 texcoord;

/* RENDERTARGETS: 0,6 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 directOut;

void main() {
    colour = texture(colortex0, texcoord);
    directOut = vec4(0.0);
    vec4 albedo = texture(colortex1, texcoord);
    bool shadows = partOn(PART_SUN_SHADOWS);
    bool pbr = partOn(PART_PBR);
    bool points = partOn(PART_POINT_LIGHTS);
    if (albedo.a < 0.5 || !shadows && !pbr && !points) return;

    vec4 surface = texture(colortex2, texcoord);
    vec4 material = texture(colortex3, texcoord);
    vec3 viewPosition = viewPositionAt(texcoord, texture(depthtex0, texcoord).r);
    vec3 face = fromOctahedral(surface.xy);
    vec3 normal = pbr ? fromOctahedral(material.xy) : face;
    vec3 mer = pbr ? vec3(material.z, texture(colortex4, texcoord).r, material.w) : vec3(0.0, 0.0, 1.0);
    vec3 light = normalize(shadowLightPosition);
    float facingLight = max(dot(face, light), 0.0);
    // Bedrock gives a pixel no direct light where its sky light is nothing. A level of L sits at
    // (L + 0.5) / 16, so the floor of sixteen times it is the level whatever the target's rounding.
    float sunlit = floor(surface.w * 16.0) > 0.0 ? 1.0 : 0.0;
    mat3 toWorld = mat3(gbufferModelViewInverse);
    vec3 player = playerPositionOf(viewPosition);
    if (blockyShadows()) player = texelCentre(player, toWorld * face, cameraPosition, 1.0 / shadowTexels());
    if (shadows && sunlit > 0.0) {
        sunlit = facingLight > 0.0 ? sunVisibility(player, toWorld * normal, toWorld * light,
            max(dot(normal, light), 0.0), -viewPosition.z, blockyShadows()) : 0.0;
    }

    const float NO_LIGHT = 0.5 / 16.0;
    vec3 sky = decodeGamma(texture(javaLightmap, vec2(NO_LIGHT, surface.w)).rgb);
    vec3 fullSky = decodeGamma(texture(javaLightmap, vec2(NO_LIGHT, 15.5 / 16.0)).rgb);
    vec3 noLight = decodeGamma(texture(javaLightmap, vec2(NO_LIGHT)).rgb);
    vec3 block = decodeGamma(texture(javaLightmap, vec2(surface.z, NO_LIGHT)).rgb);
    vec3 linearAlbedo = decodeGamma(albedo.rgb);
    vec3 view = normalize(-viewPosition);
    // Under Sun Shadows the shadow map decides where the sun reaches, and it reaches there whole, as
    // Bedrock's sun does. Without it the sky light is all that says how open a place is.
    vec3 sun = shadows ? fullSky : sky;
    vec3 direct = surface_direct(linearAlbedo, normal, view, light, mer, sun * SURFACE_DIRECT * sunlit);
    directOut = vec4(direct, 1.0);
    // The ambient light keeps Java's shade of the face, over the vanilla lighting file's ambient floor of
    // 0.02 lux. Its sky share is Bedrock's: the sky's light at full level by the fifth power of the level,
    // so a cave darkens away from its openings as Bedrock's does. Its block share is Java's block light
    // less the light Java's map holds where neither light reaches, so a place no light reaches is dark;
    // under Point Lights, where the lights themselves give what Java's block light gave, it is Bedrock's
    // ambient weight of that.
    // The level as the face's corners blend it, as Bedrock's G-buffer keeps the interpolated level.
    float skyLevel = clamp((surface.w * 16.0 - 0.5) / 15.0, 0.0, 1.0);
    vec3 skyAmbient = fullSky * pow(skyLevel, 5.0) * SURFACE_AMBIENT;
    vec3 ambientLight = max(skyAmbient + (block - noLight) * (points ? SURFACE_BLOCK_AMBIENT : 1.0),
        vec3(0.02 * SURFACE_DIRECT / SURFACE_SUN_LUX));
    float shade = pow(javaShade(mat3(gbufferModelViewInverse) * face), 2.2);
    vec3 lit = direct + linearAlbedo * (1.0 - mer.r) * ambientLight * shade
        + surface_emission(linearAlbedo, mer.g, emissiveDesaturation());
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (points) {
        lit += pointLit(cameraPosition + player - vec3(voxelOrigin(cameraPosition)), linearAlbedo, toWorld * normal,
            -normalize(player), mer);
    }
#endif
    colour = vec4(encodeGamma(lit), colour.a);
}
