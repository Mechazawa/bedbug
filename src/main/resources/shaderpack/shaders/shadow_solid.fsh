#version 330 compatibility

// Solid terrain draws every texel, so no fragment is discarded and the depth test can run before the
// fragment shader. The colour is written for the shadow framebuffer's attachment and read by nothing.
in vec4 tint;

layout(location = 0) out vec4 colour;

void main() {
    colour = tint;
}
