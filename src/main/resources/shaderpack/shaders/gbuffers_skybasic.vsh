#version 330 compatibility

out vec4 tint;
out vec3 viewPosition;
// Bedrock's stars each carry an alpha from 178 to 254 out of 255. Java draws four vertices a star.
flat out float starAlpha;

void main() {
    gl_Position = ftransform();
    tint = gl_Color;
    viewPosition = (gl_ModelViewMatrix * gl_Vertex).xyz;
    uint star = uint(gl_VertexID / 4) * 747796405u + 2891336453u;
    star = ((star >> ((star >> 28u) + 4u)) ^ star) * 277803737u;
    starAlpha = (178.0 + float(((star >> 22u) ^ star) % 77u)) / 255.0;
}
