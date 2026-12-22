#version 330 compatibility

// The sun and the moon. While the sky scattering paints the sky, each quad is drawn at the size Bedrock
// draws its own: the sun's half as wide as a quarter of its distance and the moon's a sixth (FINDINGS-RE
// sections 29.2 and 92.2), where Java's are three tenths and a fifth (SkyRenderer's SUN_SIZE of 30 and
// MOON_SIZE of 20 at 100), so the sun's disc spans the 7.15 degrees of Bedrock's and the moon's 4.77.
// The quad is scaled about its axis, the way to the body. Java builds every celestial quad from -1 to 1
// on its own x and z and lays it into the sky with its pose (SkyRenderer.buildCelestialQuad), so
// `across` runs from -1 to 1 over it, where its texture coordinates span the sprite in the celestials
// atlas.

uniform int renderStage;
uniform vec3 sunPosition;
uniform vec3 moonPosition;

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/atmosphere.glsl"

const float BEDROCK_SUN_SHARE = 0.25 / 0.3;
const float BEDROCK_MOON_SHARE = (56.0 / 336.0) / 0.2;

out vec2 uv;
out vec4 tint;
out vec2 across;
out vec3 viewPosition;

void main() {
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    across = gl_Vertex.xz;
    vec4 corner = gl_ModelViewMatrix * gl_Vertex;
    bool sun = renderStage == MC_RENDER_STAGE_SUN;
    if ((sun || renderStage == MC_RENDER_STAGE_MOON) && atmosphere().horizon.w > 0.0) {
        vec3 axis = normalize(sun ? sunPosition : moonPosition);
        vec3 centre = axis * dot(corner.xyz, axis);
        corner.xyz = centre + (corner.xyz - centre) * (sun ? BEDROCK_SUN_SHARE : BEDROCK_MOON_SHARE);
    }
    viewPosition = corner.xyz;
    gl_Position = gl_ProjectionMatrix * corner;
}
