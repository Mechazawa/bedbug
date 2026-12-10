#version 330 compatibility

// Java's sky: its colour, fogged toward the horizon by distance out to the render distance. Where the
// sky scattering option paints the sky, Bedrock's sky term in each pixel's direction is laid over it at
// the share it paints, and Java's band round the sun fades by that share, since the term holds the glow.
uniform vec3 fogColor;
uniform float far;
uniform int renderStage;
uniform mat4 gbufferModelViewInverse;

in vec4 tint;
in vec3 viewPosition;

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/sky_scattering.glsl"

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

// The rows VibrantPack writes from slot 64 on.
Atmosphere atmosphere() {
    vec4 rows[10];
    for (int row = 0; row < 10; row++) {
        rows[row] = vec4(state(64 + row * 4), state(65 + row * 4), state(66 + row * 4), state(67 + row * 4));
    }
    return Atmosphere(rows[0], rows[1], rows[2], rows[3], rows[4], rows[5], rows[6], rows[7], rows[8], rows[9]);
}

void main() {
    vec4 java = vec4(mix(tint.rgb, fogColor, clamp(length(viewPosition) / far, 0.0, 1.0)), tint.a);
    Atmosphere sky = atmosphere();
    float drawn = sky.horizon.w;
    if (drawn <= 0.0) {
        colour = java;
    } else if (renderStage == MC_RENDER_STAGE_SUNSET) {
        colour = vec4(tint.rgb, tint.a * (1.0 - drawn));
    } else if (renderStage == MC_RENDER_STAGE_SKY || renderStage == MC_RENDER_STAGE_VOID) {
        vec3 direction = normalize(mat3(gbufferModelViewInverse) * viewPosition);
        colour = vec4(mix(java.rgb, skyShown(direction, sky).rgb, drawn), java.a);
    } else {
        colour = java;
    }
}
