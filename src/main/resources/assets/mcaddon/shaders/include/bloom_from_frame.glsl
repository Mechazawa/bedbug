// The level above the bloom pyramid's first: the scene light of the frame. The shader including this
// includes local_block.glsl first.

vec3 light(vec2 place) {
    return sceneAt(clamp(place, 0.0, 1.0));
}

ivec2 above() {
    return textureSize(InSampler, 0);
}
