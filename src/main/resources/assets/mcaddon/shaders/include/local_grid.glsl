// Bedrock's BuildBilateralGrid as a gather: each texel of the grid sums the samples of its cell, each
// sample split between the two slices either side of its log luminance. The cell is sampled on a
// grid of CELL by CELL, as Bedrock's cells span CELL texels of the frame at a quarter of its size.
// The shader including this includes post_chain.glsl, local_exposure.glsl and local_block.glsl first.

const int CELL = 32;

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    int slice = texel.x % SLICES;
    vec2 cell = vec2(texel.x / SLICES, texel.y);
    vec2 sums = vec2(0.0);
    for (int y = 0; y < CELL; y++) {
        for (int x = 0; x < CELL; x++) {
            vec2 place = (cell + (vec2(x, y) + 0.5) / float(CELL)) / Size.xy;
            float span = spanOf(sceneAt(place));
            float deep = span * float(SLICES);
            int lower = clamp(int(deep), 0, SLICES - 2);
            float upper = clamp(deep - float(lower), 0.0, 1.0);
            float weight = slice == lower ? 1.0 - upper : slice == lower + 1 ? upper : 0.0;
            sums += weight * vec2(1.0, span);
        }
    }
    fragColor = packPair(sums / float(CELL * CELL));
}
