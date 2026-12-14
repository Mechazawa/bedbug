// A level of the bloom pyramid as the way up leaves it: the level as the way down drew it, plus the level
// below it through the up filter. The shader including this includes local_block.glsl, which declares
// InSampler, and bloom.glsl first.

uniform sampler2D LowerSampler;

void main() {
    vec3 own = unpackBloom(texelFetch(InSampler, ivec2(gl_FragCoord.xy), 0));
    fragColor = packBloom(own + bloomUp(LowerSampler, texCoord));
}
