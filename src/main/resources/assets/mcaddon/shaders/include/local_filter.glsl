// Bedrock's FilterBilateralGrid: each slice of the grid blurred across the cells by a Gaussian of
// radius RADIUS cells, its sigma half that, the sums divided by the Gaussian's weight. The shader
// including this includes post_chain.glsl, local_exposure.glsl and local_block.glsl first, and reads
// the unfiltered grid through InSampler.

const int RADIUS = 6;

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    int slice = texel.x % SLICES;
    ivec2 cell = ivec2(texel.x / SLICES, texel.y);
    ivec2 cells = ivec2(Size.xy);
    ivec2 low = clamp(cell - RADIUS, ivec2(0), cells - 1);
    ivec2 high = clamp(cell + RADIUS, ivec2(0), cells - 1);
    float spread = 0.5 * float(RADIUS * RADIUS);
    vec2 sums = vec2(0.0);
    float total = 0.0;
    for (int y = low.y; y <= high.y; y++) {
        for (int x = low.x; x <= high.x; x++) {
            vec2 offset = vec2(x - cell.x, y - cell.y);
            float weight = exp(-dot(offset, offset) / spread);
            sums += weight * unpackPair(texelFetch(InSampler, ivec2(x * SLICES + slice, y), 0));
            total += weight;
        }
    }
    fragColor = packPair(sums / total);
}
