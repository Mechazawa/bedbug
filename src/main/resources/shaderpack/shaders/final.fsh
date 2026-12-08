#version 330 compatibility

uniform sampler2D colortex0;

in vec2 texcoord;

layout(location = 0) out vec4 colour;

void main() {
    colour = vec4(texture(colortex0, texcoord).rgb, 1.0);
}
