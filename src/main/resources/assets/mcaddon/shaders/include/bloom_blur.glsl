// The quarter frame's scene light blurred by a Gaussian of RADIUS texels, its sigma half that. Bedrock's
// pyramid stops at a quarter of the frame and its blur is not published, so the width is decided here:
// 6 texels of a quarter frame, 24 pixels. The shader including this includes local_block.glsl and
// bloom.glsl first.

const int RADIUS = 12;

void main() {
    ivec2 size = textureSize(InSampler, 0);
    ivec2 centre = ivec2(texCoord * vec2(size));
    float spread = 0.5 * float(RADIUS * RADIUS);
    vec3 sum = vec3(0.0);
    float total = 0.0;
    for (int y = -RADIUS; y <= RADIUS; y++) {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            vec2 offset = vec2(x, y);
            float weight = exp(-dot(offset, offset) / spread);
            sum += weight * unpackBloom(texelFetch(InSampler, clamp(centre + ivec2(x, y), ivec2(0), size - 1), 0));
            total += weight;
        }
    }
    fragColor = packBloom(sum / total);
}
