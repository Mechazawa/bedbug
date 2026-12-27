#version 330 compatibility

out vec4 tint;
out vec3 viewPosition;
// While this pack draws, the stars are Bedrock's (StarField), four vertices a star, each star's alpha out
// of 255 in red of the texel of its index.
flat out float starAlpha;

uniform sampler2D starAlphas;

void main() {
    gl_Position = ftransform();
    tint = gl_Color;
    viewPosition = (gl_ModelViewMatrix * gl_Vertex).xyz;
    starAlpha = texelFetch(starAlphas, ivec2(gl_VertexID / 4, 0), 0).r;
}
