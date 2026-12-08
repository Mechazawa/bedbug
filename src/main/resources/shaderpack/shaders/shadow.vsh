#version 330 compatibility

#include "/lib/shadow.glsl"

out vec2 uv;
out vec4 tint;

void main() {
    gl_Position = ftransform();
    gl_Position.xyz = shadowDistort(gl_Position.xyz);
    uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
}
