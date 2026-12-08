#version 330 compatibility

// Lights what the opaque programs drew the way Bedrock's deferred shading does while the player has
// Sun Shadows or PBR on: with the sun's or the moon's shadow under Sun Shadows, and by the surface a
// texture set states under PBR. Anything else keeps Java's colour. The directional light's share of a
// lit pixel goes to colortex6 in linear light, for the caustics the composite pass lays under water.

#include "/lib/state.glsl"
#include "/lib/screen.glsl"
#include "/lib/shadow.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"
#include "/lib/sky_reflection.glsl"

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
    if (albedo.a < 0.5 || !shadows && !pbr) return;

    vec4 surface = texture(colortex2, texcoord);
    vec4 material = texture(colortex3, texcoord);
    vec3 viewPosition = viewPositionAt(texcoord, texture(depthtex0, texcoord).r);
    vec3 face = fromOctahedral(surface.xy);
    vec3 normal = pbr ? fromOctahedral(material.xy) : face;
    vec3 mer = pbr ? vec3(material.z, texture(colortex4, texcoord).r, material.w) : vec3(0.0, 0.0, 1.0);
    vec3 light = normalize(shadowLightPosition);
    float facingLight = max(dot(face, light), 0.0);
    // Bedrock gives a pixel no direct light where its sky light is nothing.
    float skyLevel = clamp((surface.w * 16.0 - 0.5) / 15.0, 0.0, 1.0);
    float sunlit = skyLevel > 0.0 ? 1.0 : 0.0;
    if (shadows && sunlit > 0.0) {
        mat3 toWorld = mat3(gbufferModelViewInverse);
        sunlit = facingLight > 0.0 ? sunVisibility(playerPositionOf(viewPosition), toWorld * normal, toWorld * light,
            max(dot(normal, light), 0.0), -viewPosition.z) : 0.0;
    }

    const float NO_LIGHT = 0.5 / 16.0;
    vec3 sky = surface_linear(texture(javaLightmap, vec2(NO_LIGHT, surface.w)).rgb);
    vec3 block = surface_linear(texture(javaLightmap, vec2(surface.z, NO_LIGHT)).rgb);
    vec3 linearAlbedo = surface_linear(albedo.rgb);
    vec3 view = normalize(-viewPosition);
    // Under Sun Shadows the shadow map decides where the sun reaches, and it reaches there whole, as
    // Bedrock's sun does. Without it the sky light is all that says how open a place is.
    vec3 sun = shadows ? surface_linear(texture(javaLightmap, vec2(NO_LIGHT, 15.5 / 16.0)).rgb) : sky;
    vec3 direct = surface_direct(linearAlbedo, normal, view, light, mer, sun * SURFACE_DIRECT * sunlit);
    directOut = vec4(direct, 1.0);
    // The ambient light keeps Java's shade of the face, so a pixel no sun reaches keeps Java's colour.
    vec3 ambientLight = max(sky * SURFACE_AMBIENT, block);
    float shade = pow(javaShade(mat3(gbufferModelViewInverse) * face), 2.2);
    vec3 lit = direct + linearAlbedo * (1.0 - mer.r) * ambientLight * shade + surface_emission(linearAlbedo, mer.g, emissiveDesaturation());
    // Bedrock reflects the sky by skyReflectionWeight, and a metal at least its block light. The
    // composite pass does that from the sky probe and the screen while reflections are on.
    if (reflections() == REFLECTIONS_OFF) {
        vec3 metalFloor = max(block - surface_linear(texture(javaLightmap, vec2(NO_LIGHT)).rgb), 0.0) * mer.r;
        vec3 reflected = max(sky * SURFACE_AMBIENT * skyReflectionWeight(skyLevel), metalFloor);
        lit += surface_ambient_reflection(linearAlbedo, normal, view, mer, reflected);
    }
    colour = vec4(surface_encoded(lit), colour.a);
}
