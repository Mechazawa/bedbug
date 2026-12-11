#version 330 compatibility

// The sun and the moon. While the sky scattering paints the sky, the sun's quad is drawn at the size
// Bedrock draws its own: half as wide as a quarter of its distance, where Java's is three tenths
// (SkyRenderer's SUN_SIZE of 30 at 100), so its disc spans the 7.15 degrees of Bedrock's. The quad is
// scaled about its axis, the way to the sun. Java builds every celestial quad from -1 to 1 on its own x
// and z and lays it into the sky with its pose (SkyRenderer.buildCelestialQuad), so `across` runs from
// -1 to 1 over it, where its texture coordinates span the sprite in the celestials atlas.

uniform int renderStage;
uniform vec3 sunPosition;

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/atmosphere.glsl"

const float BEDROCK_SUN_SHARE = 0.25 / 0.3;

out vec2 uv;
out vec4 tint;
out vec2 across;

void main() {
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    across = gl_Vertex.xz;
    vec4 corner = gl_ModelViewMatrix * gl_Vertex;
    if (renderStage == MC_RENDER_STAGE_SUN && atmosphere().horizon.w > 0.0) {
        vec3 axis = normalize(sunPosition);
        vec3 centre = axis * dot(corner.xyz, axis);
        corner.xyz = centre + (corner.xyz - centre) * BEDROCK_SUN_SHARE;
    }
    gl_Position = gl_ProjectionMatrix * corner;
}
