// Bedrock's GaussianDownsample: the log luminance of the bloom pyramid's fourth level, as the way down
// drew it, blurred by a Gaussian of RADIUS texels, its sigma half that. The shader including this includes
// post_chain.glsl, local_exposure.glsl, local_block.glsl and bloom.glsl first, and is handed the fourth
// level as InSampler.

const int RADIUS = 12;

void main() {
    ivec2 size = textureSize(InSampler, 0);
    ivec2 centre = ivec2(gl_FragCoord.xy);
    float spread = 0.5 * float(RADIUS * RADIUS);
    float sum = 0.0;
    float total = 0.0;
    for (int y = -RADIUS; y <= RADIUS; y++) {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            vec2 offset = vec2(x, y);
            float weight = exp(-dot(offset, offset) / spread);
            sum += weight * spanOf(unpackBloom(texelFetch(InSampler, clamp(centre + ivec2(x, y), ivec2(0), size - 1), 0)));
            total += weight;
        }
    }
    fragColor = packPair(vec2(sum / total, 0.0));
}
