// Bedrock's bloom (FINDINGS-RE section 48.4): a pyramid of six levels of the scene light from half the
// frame down, each drawn from the one above it (bloom_down.glsl), then from the smallest up, each level
// adding the level below it read through the up filter (bloom_up.glsl). The grade reads level one through
// the up filter once more and adds EngineValues.BLOOM_INTENSITY of it after the local exposure. Its
// threshold is nothing, so every pixel feeds it. bedrock.grading.Bloom is the same arithmetic.
//
// A level keeps each texel as three mantissas over a shared exponent in alpha, which holds the dark scene
// light and the sun's disc alike, in sixteen bits a channel and in the eight bits 26.1.2 offers. A level
// is read only through texelFetch, so every filter mixes unpacked light.

const float BLOOM_INTENSITY = 0.02; // EngineValues.BLOOM_INTENSITY
const float EXPONENT_BIAS = 128.0;

vec4 packBloom(vec3 scene) {
    vec3 kept = max(scene, 0.0);
    float brightest = max(kept.r, max(kept.g, kept.b));
    if (brightest < exp2(-EXPONENT_BIAS)) return vec4(0.0);
    float exponent = clamp(ceil(log2(brightest)), -EXPONENT_BIAS, 255.0 - EXPONENT_BIAS);
    return vec4(min(kept / exp2(exponent), 1.0), (exponent + EXPONENT_BIAS) / 255.0);
}

vec3 unpackBloom(vec4 stored) {
    if (stored.a <= 0.0) return vec3(0.0);
    return stored.rgb * exp2(floor(stored.a * 255.0 + 0.5) - EXPONENT_BIAS);
}

// A level at `place`, linear between the centres of its four nearest texels and clamped to its edge.
vec3 bloomAt(sampler2D level, vec2 place) {
    ivec2 size = textureSize(level, 0);
    vec2 at = place * vec2(size) - 0.5;
    ivec2 corner = ivec2(floor(at));
    vec2 across = at - vec2(corner);
    vec3 rows[2];
    for (int y = 0; y <= 1; y++) {
        vec3 left = unpackBloom(texelFetch(level, clamp(corner + ivec2(0, y), ivec2(0), size - 1), 0));
        vec3 right = unpackBloom(texelFetch(level, clamp(corner + ivec2(1, y), ivec2(0), size - 1), 0));
        rows[y] = mix(left, right, across.x);
    }
    return mix(rows[0], rows[1], across.y);
}

// The up filter over the level `lower` at `place`: 0.166 of four diagonal taps a texel of that level off
// and 0.083 of four diagonal taps two texels off, with no tap at the middle.
vec3 bloomUp(sampler2D lower, vec2 place) {
    vec2 texel = 1.0 / vec2(textureSize(lower, 0));
    vec3 near = bloomAt(lower, place + vec2(-1.0, -1.0) * texel) + bloomAt(lower, place + vec2(1.0, -1.0) * texel)
        + bloomAt(lower, place + vec2(-1.0, 1.0) * texel) + bloomAt(lower, place + vec2(1.0, 1.0) * texel);
    vec3 far = bloomAt(lower, place + vec2(-2.0, -2.0) * texel) + bloomAt(lower, place + vec2(2.0, -2.0) * texel)
        + bloomAt(lower, place + vec2(-2.0, 2.0) * texel) + bloomAt(lower, place + vec2(2.0, 2.0) * texel);
    return 0.166 * near + 0.083 * far;
}
