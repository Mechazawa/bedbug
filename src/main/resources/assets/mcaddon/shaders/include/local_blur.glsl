// Bedrock's GaussianDownsample: the log luminance of the frame at a sixteenth of its size, blurred by
// a Gaussian of RADIUS texels of that size, its sigma half that. The shader including this includes
// post_chain.glsl, local_exposure.glsl and local_block.glsl first.

const int RADIUS = 12;

void main() {
    float spread = 0.5 * float(RADIUS * RADIUS);
    float sum = 0.0;
    float total = 0.0;
    for (int y = -RADIUS; y <= RADIUS; y++) {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            vec2 offset = vec2(x, y);
            float weight = exp(-dot(offset, offset) / spread);
            sum += weight * spanOf(sceneAt(clamp(texCoord + offset / Size.zw, 0.0, 1.0)));
            total += weight;
        }
    }
    fragColor = packPair(vec2(sum / total, 0.0));
}
