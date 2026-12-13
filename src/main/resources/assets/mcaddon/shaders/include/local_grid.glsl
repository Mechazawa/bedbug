// Bedrock's BuildBilateralGrid as a gather: each texel of the grid sums the texels of its cell in the
// bloom pyramid's second level, each split between the two slices either side of its log luminance. A
// texel at x lies in cell int(cells (x + 0.5) / width), and the same down. The shader including this
// includes post_chain.glsl, local_exposure.glsl, local_block.glsl and bloom.glsl first, and is handed the
// second level as InSampler.

// The cell a texel of a level `size` texels long lies in, of `cells` cells.
int cellOf(int texel, int size, float cells) {
    return int(cells * (float(texel) + 0.5) / float(size));
}

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    int slice = texel.x % SLICES;
    ivec2 cell = ivec2(texel.x / SLICES, texel.y);
    ivec2 size = textureSize(InSampler, 0);
    ivec2 first = max(ivec2(floor(vec2(cell) * vec2(size) / Size.xy)) - 1, ivec2(0));
    ivec2 last = min(ivec2(ceil(vec2(cell + 1) * vec2(size) / Size.xy)), size - 1);
    vec2 sums = vec2(0.0);
    float count = 0.0;
    for (int y = first.y; y <= last.y; y++) {
        if (cellOf(y, size.y, Size.y) != cell.y) continue;
        for (int x = first.x; x <= last.x; x++) {
            if (cellOf(x, size.x, Size.x) != cell.x) continue;
            float span = spanOf(unpackBloom(texelFetch(InSampler, ivec2(x, y), 0)));
            float deep = span * float(SLICES);
            int lower = clamp(int(deep), 0, SLICES - 2);
            float upper = clamp(deep - float(lower), 0.0, 1.0);
            float weight = slice == lower ? 1.0 - upper : slice == lower + 1 ? upper : 0.0;
            sums += weight * vec2(1.0, span);
            count += 1.0;
        }
    }
    fragColor = packPair(sums / max(count, 1.0));
}
