#version 330 compatibility

// The sky probe's levels for the frame, as lib/probe.glsl lays them out.

uniform vec3 skyColor;
uniform vec3 fogColor;
uniform float far;
uniform vec3 cameraPosition;
uniform vec3 shadowLightPosition;
uniform vec3 sunPosition;
uniform vec3 moonPosition;
uniform mat4 gbufferModelViewInverse;
uniform sampler2D javaLightmap;

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/atmosphere.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"
#include "/lib/sky_reflection.glsl"
#include "/lib/cloud_cells.glsl"
#include "/lib/cloud_light.glsl"
#include "/lib/cloud_face.glsl"
#include "/lib/bedrock_light.glsl"
#include "/lib/probe.glsl"

/*
const int colortex7Format = RGBA16F;
*/

/* RENDERTARGETS: 7 */
layout(location = 0) out vec4 probe;

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    int level = texel.x / PROBE_SIZE;
    if (level >= PROBE_LEVELS || texel.y >= PROBE_SIZE) discard;
    vec2 within = (vec2(texel.x - level * PROBE_SIZE, texel.y) + 0.5) / float(PROBE_SIZE);
    float lookup = float(level) / float(PROBE_LEVELS - 1);
    probe = vec4(convolvedSky(fromOctahedral(within), lookup, probeView(), probeSamples()), 1.0);
}
