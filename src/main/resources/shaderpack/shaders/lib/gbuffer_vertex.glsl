// The vertex half of every program drawing the world, before and after the deferred pass.
uniform mat4 gbufferModelViewInverse;

out vec2 uv;
out vec2 lightCoord;
out vec4 tint;
out vec3 viewNormal;
out vec3 worldNormal;
out vec3 viewPosition;

void main() {
    gl_Position = ftransform();
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lightCoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
#if defined FACING_CAMERA // not #ifdef, which Iris lists as a setting of the pack
    // A particle carries no normal of its own. It faces the camera, as Bedrock's particle quads do.
    viewNormal = vec3(0.0, 0.0, 1.0);
#else
    viewNormal = gl_NormalMatrix * gl_Normal;
#endif
    worldNormal = mat3(gbufferModelViewInverse) * viewNormal;
    viewPosition = (gl_ModelViewMatrix * gl_Vertex).xyz;
}
