// Bedrock's ApplyLocalExposure over the scene light, from the filtered grid and the Gaussian of the log
// luminance the local exposure passes drew. The shader including this includes local_exposure.glsl first.

uniform sampler2D GridSampler;
uniform sampler2D BlurSampler;

vec2 gridAt(ivec2 cell, int slice, ivec2 cells) {
    ivec2 clamped = clamp(cell, ivec2(0), cells - 1);
    return unpackPair(texelFetch(GridSampler, ivec2(clamped.x * SLICES + clamp(slice, 0, SLICES - 1), clamped.y), 0));
}

// The filtered grid at a place and a log luminance, read as a three dimensional texture is read: linear
// between the centres of the cells and of the slices.
vec2 gridSample(vec2 place, float span) {
    ivec2 cells = ivec2(textureSize(GridSampler, 0).x / SLICES, textureSize(GridSampler, 0).y);
    vec2 at = place * vec2(cells) - 0.5;
    ivec2 corner = ivec2(floor(at));
    vec2 across = at - vec2(corner);
    float deep = span * float(SLICES) - 0.5;
    int slice = int(floor(deep));
    float down = deep - float(slice);
    vec2 value = vec2(0.0);
    for (int z = 0; z <= 1; z++) {
        for (int y = 0; y <= 1; y++) {
            for (int x = 0; x <= 1; x++) {
                float weight = (x == 1 ? across.x : 1.0 - across.x) * (y == 1 ? across.y : 1.0 - across.y)
                    * (z == 1 ? down : 1.0 - down);
                value += weight * gridAt(corner + ivec2(x, y), slice + z, cells);
            }
        }
    }
    return value;
}

// The scene light at `place` with the large differences of brightness about the adapted average
// pulled in, the detail kept: ApplyLocalExposure.
vec3 locallyExposed(vec3 scene, vec2 place, float adapted) {
    float span = spanOf(scene);
    float here = logOfSpan(span);
    float blurred = logOfSpan(unpackPair(texture(BlurSampler, place)).x);
    vec2 grid = gridSample(place, span);
    float base = grid.x * 65535.0 < 0.5 ? blurred : mix(logOfSpan(grid.y / grid.x), blurred, GAUSSIAN_SHARE);
    float average = log2(clamp(adapted, exp2(RANGE_LOW), exp2(RANGE_HIGH)));
    float exposed = average + BASE_CONTRAST * (base - average) + DETAIL * (here - base);
    return scene * exp2(exposed - here);
}
