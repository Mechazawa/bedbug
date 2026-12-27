#version 330 compatibility

// Java's sky: its colour, fogged toward the horizon by distance out to the render distance. Where the
// sky scattering option paints the sky, Bedrock's sky term in each pixel's direction is laid over it at
// the share it paints, and Java's band round the sun fades by that share, since the term holds the glow.
// A star there is Bedrock's, read from the Bedrock client 1.26.65.1: its alpha times StarsColor, added
// to the sky's light with no texture and no in-scatter, at the place Bedrock's field puts it. Java turns the
// stars by the sun's angle, and adds a star onto the sky already drawn, so the star hands on the sky with it
// less the sky alone.
uniform vec3 fogColor;
uniform float far;
uniform int renderStage;
uniform mat4 gbufferModelViewInverse;

in vec4 tint;
in vec3 viewPosition;
flat in float starAlpha;

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/atmosphere.glsl"

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

void main() {
    vec4 java = vec4(mix(tint.rgb, fogColor, clamp(length(viewPosition) / far, 0.0, 1.0)), tint.a);
    Atmosphere sky = atmosphere();
    float drawn = sky.horizon.w;
    if (drawn <= 0.0) {
        colour = java;
    } else if (renderStage == MC_RENDER_STAGE_SUNSET) {
        colour = vec4(tint.rgb, tint.a * (1.0 - drawn));
    } else if (renderStage == MC_RENDER_STAGE_STARS) {
        if (starsColour() == 0.0) discard;
        vec3 direction = normalize(mat3(gbufferModelViewInverse) * viewPosition);
        vec3 light = skyRadiance(direction, sky);
        vec3 star = skyLightOf(light + starAlpha * starsColour(), sky) - skyLightOf(light, sky);
        colour = vec4(star * drawn + java.rgb * java.a * (1.0 - drawn), 1.0);
    } else if (renderStage == MC_RENDER_STAGE_SKY || renderStage == MC_RENDER_STAGE_VOID) {
        vec3 direction = normalize(mat3(gbufferModelViewInverse) * viewPosition);
        colour = vec4(mix(java.rgb, skyOf(direction, sky), drawn), java.a);
    } else {
        colour = java;
    }
}
