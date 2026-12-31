// HandDepth: the bits of each texel of the depth FireOverlay kept, as four bytes from the lowest. The
// shader including this declares fragColor.

uniform sampler2D HandDepthSampler;

layout(std140) uniform HandDepthProbe {
    // x: one, so the block is read
    vec4 Scale;
};

void main() {
    uint bits = floatBitsToUint(texelFetch(HandDepthSampler, ivec2(gl_FragCoord.xy), 0).r);
    fragColor = vec4(uvec4(bits, bits >> 8u, bits >> 16u, bits >> 24u) & 255u) / 255.0 * Scale.x;
}
