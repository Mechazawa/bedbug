// The scene light at a quarter of the frame: four bilinear reads cover the four by four pixels under
// each texel. The shader including this includes post_chain.glsl, local_exposure.glsl, local_block.glsl
// and bloom.glsl first.

void main() {
    vec2 pixel = 1.0 / vec2(textureSize(InSampler, 0));
    vec3 sum = vec3(0.0);
    for (int y = 0; y <= 1; y++) {
        for (int x = 0; x <= 1; x++) {
            sum += sceneAt(clamp(texCoord + (vec2(x, y) * 2.0 - 1.0) * pixel, 0.0, 1.0));
        }
    }
    fragColor = packBloom(sum / 4.0);
}
