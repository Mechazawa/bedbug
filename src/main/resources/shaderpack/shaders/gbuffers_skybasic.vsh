#version 330 compatibility

out vec4 tint;
out vec3 viewPosition;

void main() {
    gl_Position = ftransform();
    tint = gl_Color;
    viewPosition = (gl_ModelViewMatrix * gl_Vertex).xyz;
}
