// A level of the bloom pyramid drawn from the level above it: half the light at the middle and an eighth
// of each of four diagonal taps three texels of the level read off. The shader including this includes
// bloom.glsl first and defines `vec3 light(vec2 place)`, the level above at a place, and `ivec2 above()`,
// that level's size.

void main() {
    vec2 texel = 3.0 / vec2(above());
    vec3 sum = 0.5 * light(texCoord);
    sum += 0.125 * (light(texCoord + vec2(-1.0, -1.0) * texel) + light(texCoord + vec2(1.0, -1.0) * texel)
        + light(texCoord + vec2(-1.0, 1.0) * texel) + light(texCoord + vec2(1.0, 1.0) * texel));
    fragColor = packBloom(sum);
}
