// The level above a level of the bloom pyramid past the first, as bloom_down.glsl drew it. The shader
// including this includes local_block.glsl and bloom.glsl first.

vec3 light(vec2 place) {
    return bloomAt(InSampler, place);
}

ivec2 above() {
    return textureSize(InSampler, 0);
}
