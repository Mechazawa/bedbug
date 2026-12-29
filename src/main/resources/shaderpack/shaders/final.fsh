#version 330 compatibility

// Hands the frame to Java's main target, encoded for the colour grade while the grade is on
// (VibrantState.encodesFrames), so the darks it exposes up keep their precision.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"

uniform sampler2D colortex0;

in vec2 texcoord;

layout(location = 0) out vec4 colour;

void main() {
    vec3 frame = texelFetch(colortex0, ivec2(gl_FragCoord.xy), 0).rgb;
    colour = frameEncoded() ? encodeFrame(frame) : vec4(frame, 1.0);
}
