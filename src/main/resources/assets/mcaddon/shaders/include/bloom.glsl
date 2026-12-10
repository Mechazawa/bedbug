// Bedrock's bloom (BloomBlend, FINDINGS-RE section 21.6): the scene light blurred at a quarter of the
// frame, of which EngineValues.BLOOM_INTENSITY is added back to the scene light before the local
// exposure. Its threshold is nothing, so every pixel feeds it.
//
// The blurred light is kept in sixteen bits a channel (eight on 26.1.2) as x / (1 + x), which holds
// the dark scene light finely and any bright one at all.

const float BLOOM_INTENSITY = 0.02;

vec4 packBloom(vec3 scene) {
    vec3 kept = max(scene, 0.0);
    return vec4(kept / (1.0 + kept), 1.0);
}

vec3 unpackBloom(vec4 stored) {
    vec3 share = min(stored.rgb, 0.9999);
    return share / (1.0 - share);
}
