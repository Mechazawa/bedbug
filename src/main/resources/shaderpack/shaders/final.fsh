#version 330 compatibility

// Hands the frame to Java's main target, encoded for the colour grade while the grade is on
// (VibrantPack.encodesFrames), so the darks it exposes up keep their precision.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"

uniform sampler2D colortex0;

in vec2 texcoord;

layout(location = 0) out vec4 colour;

void main() {
    vec3 frame = texture(colortex0, texcoord).rgb;
    colour = partOn(PART_COLOUR_GRADING) ? encodeFrame(frame) : vec4(frame, 1.0);
}
