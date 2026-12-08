#version 330 compatibility

uniform sampler2D gtexture;

in vec2 uv;
in vec4 tint;

layout(location = 0) out vec4 colour;

void main() {
    colour = texture(gtexture, uv) * tint;
    if (colour.a < 0.1) discard;
}
