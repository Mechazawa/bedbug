#version 330 compatibility

uniform mat4 gbufferModelViewInverse;
uniform int renderStage;
#include "/lib/common.glsl"

in vec2 mc_Entity;

out vec2 uv;
out vec2 lightCoord;
out vec4 tint;
out vec3 worldNormal;
out vec3 playerPosition;
flat out int water;
// One for an add-on block, whose sidecars carry Bedbug's marks (ADDON_BLOCK in common.glsl).
flat out int addonBlock;

void main() {
    gl_Position = ftransform();
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lightCoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    // The occlusion a terrain vertex brings in alpha (separateAo) goes back into the colour.
    if (renderStage == MC_RENDER_STAGE_TERRAIN_TRANSLUCENT) tint = vec4(gl_Color.rgb * gl_Color.a, 1.0);
    worldNormal = mat3(gbufferModelViewInverse) * (gl_NormalMatrix * gl_Normal);
    playerPosition = (gbufferModelViewInverse * (gl_ModelViewMatrix * gl_Vertex)).xyz;
    water = int(mc_Entity.x) == 10001 ? 1 : 0;
    addonBlock = isAddonBlock(int(mc_Entity.x + 0.5)) ? 1 : 0;
}
