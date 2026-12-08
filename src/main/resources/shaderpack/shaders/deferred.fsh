#version 330 compatibility

// Lights what the opaque programs drew the way Bedrock's deferred shading does, with the sun's or
// the moon's shadow, while the player has Sun Shadows on. Anything else keeps Java's colour.

#include "/lib/state.glsl"
#include "/lib/screen.glsl"
#include "/lib/shadow.glsl"
#include "/lib/surface.glsl"

/*
const int colortex1Format = RGBA8;
const int colortex2Format = RGBA16;
const vec4 colortex1ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
*/

uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D javaLightmap;
uniform vec3 shadowLightPosition;

in vec2 texcoord;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

vec3 fromOctahedral(vec2 encoded) {
    encoded = encoded * 2.0 - 1.0;
    vec3 normal = vec3(encoded, 1.0 - abs(encoded.x) - abs(encoded.y));
    if (normal.z < 0.0) normal.xy = (1.0 - abs(normal.yx)) * sign(normal.xy);
    return normalize(normal);
}

void main() {
    colour = texture(colortex0, texcoord);
    vec4 albedo = texture(colortex1, texcoord);
    if (albedo.a < 0.5 || !partOn(PART_SUN_SHADOWS)) return;

    vec4 surface = texture(colortex2, texcoord);
    vec3 view = viewPositionAt(texcoord, texture(depthtex0, texcoord).r);
    vec3 normal = fromOctahedral(surface.xy);
    vec3 light = normalize(shadowLightPosition);
    float facingLight = max(dot(normal, light), 0.0);
    float sunlit = facingLight > 0.0
        ? sunVisibility(playerPositionOf(view), mat3(gbufferModelViewInverse) * normal, facingLight) : 0.0;

    const float NO_LIGHT = 0.5 / 16.0;
    vec3 sky = surface_linear(texture(javaLightmap, vec2(NO_LIGHT, surface.w)).rgb);
    vec3 block = surface_linear(texture(javaLightmap, vec2(surface.z, NO_LIGHT)).rgb);
    vec3 lit = surface_light(surface_linear(albedo.rgb), normal, normalize(-view), light, vec3(0.0, 0.0, 1.0),
        sky, block, sunlit);
    colour = vec4(surface_encoded(lit), colour.a);
}
