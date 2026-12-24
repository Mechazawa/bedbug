// The vertex half of every program drawing the world, before and after the deferred pass.
uniform mat4 gbufferModelViewInverse;
uniform int renderStage;
#include "/lib/common.glsl"

in vec4 mc_Entity;

out vec2 uv;
out vec2 lightCoord;
out vec4 tint;
// The terrain's ambient occlusion alone, which a tint mask keeps apart from the biome's colour.
out float occlusion;
// One for an add-on block's terrain, whose sidecars carry Bedbug's marks.
flat out int addonBlock;
// One for a leaf's terrain, the one cut out block whose faces are drawn from both sides.
flat out int leafBlock;
out vec3 viewNormal;
out vec3 worldNormal;
out vec3 viewPosition;

void main() {
    gl_Position = ftransform();
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lightCoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    occlusion = 1.0;
    addonBlock = 0;
    leafBlock = 0;
#if defined FACING_CAMERA // not #ifdef, which Iris lists as a setting of the pack
    // A particle carries no normal of its own. It faces the camera, as Bedrock's particle quads do.
    viewNormal = vec3(0.0, 0.0, 1.0);
#else
    viewNormal = gl_NormalMatrix * gl_Normal;
#endif
    worldNormal = mat3(gbufferModelViewInverse) * viewNormal;
    // A terrain vertex brings its occlusion in alpha (separateAo), which goes back into the colour.
    // Bedrock's mesher writes an opaque block's colour as tint x shade x occlusion and a leaf's as
    // tint x (shade x occlusion)^0.8 (FINDINGS-RE 87.7). The fragment multiplies the shade in, so a
    // leaf's colour carries (shade x occlusion)^-0.2 on top: per vertex, as Bedrock's mesher bakes it.
    if (renderStage == MC_RENDER_STAGE_TERRAIN_SOLID || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT
        || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED) {
        occlusion = gl_Color.a;
        addonBlock = int(mc_Entity.x + 0.5) == ADDON_BLOCK ? 1 : 0;
        leafBlock = int(mc_Entity.x + 0.5) == LEAVES ? 1 : 0;
        float leafLift = int(mc_Entity.x + 0.5) == LEAVES
            ? pow(max(javaShade(normalize(worldNormal)) * occlusion, 1e-3), -0.2) : 1.0;
        tint = vec4(gl_Color.rgb * occlusion * leafLift, 1.0);
    }
    viewPosition = (gl_ModelViewMatrix * gl_Vertex).xyz;
}
