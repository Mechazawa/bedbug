#version 330 compatibility

// Java's sky: its colour, fogged toward the horizon by distance out to the render distance.
uniform vec3 fogColor;
uniform float far;

in vec4 tint;
in vec3 viewPosition;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

void main() {
    colour = vec4(mix(tint.rgb, fogColor, clamp(length(viewPosition) / far, 0.0, 1.0)), tint.a);
}
