// Bedrock's deferred shading sky term in one direction, exposed and shown through `generic`:
// AtmosphereDefinition.Sky.scatter and AtmosphereDefinition.displayed are the same arithmetic and
// document it. The rows are the ones AtmosphereDefinition.Sky.write lays out. Needs transfer.glsl and
// post_chain.glsl. The Bedbug Vibrant shader pack carries a copy of this file.

struct Atmosphere {
    // rgb: the zenith colour in linear light, w: what the light is exposed by
    vec4 zenith;
    // rgb: the horizon colour in linear light, w: the share of Java's sky this sky is drawn over
    vec4 horizon;
    // min, start, mie_start, max
    vec4 stops;
    // rayleigh, sun mie, moon mie, glare shape
    vec4 terms;
    // xyz: the way to the light, w: its illuminance
    vec4 sunDirection;
    vec4 sunColour;
    vec4 moonDirection;
    vec4 moonColour;
    vec4 curve;
    // x: the curve's cross saturation, y: 1 while this is the sky Bedrock swaps in under water, z: 1 while
    // the camera is in lava or powder snow, where Bedrock fogs toward the fog colour
    vec4 curveSaturation;
};

// GLSL's smoothstep, written out because edges given the wrong way round are undefined in GLSL.
float skyBlend(float from, float to, float value) {
    if (from == to) return value < from ? 0.0 : 1.0;
    float place = clamp((value - from) / (to - from), 0.0, 1.0);
    return place * place * (3.0 - 2.0 * place);
}

float skyLobe(float cosine, float shape) {
    float base = max(cosine, 0.0);
    float glare = clamp(base == 0.0 && shape == 0.0 ? 1.0 : pow(base, shape), 0.0, 1.0);
    float spread = 1.81 - glare * 1.8;
    return glare * 0.0361 / (spread * sqrt(spread));
}

// The sRGB texel of Bedrock's sun's 8 by 8 core `ring` texels in from its edge: the outer ring, the
// second, the middle four by four.
vec3 sunRing(int ring) {
    if (ring == 0) return vec3(255.0, 213.0, 73.0) / 255.0;
    if (ring == 1) return vec3(255.0, 255.0, 170.0) / 255.0;
    return vec3(255.0, 255.0, 215.0) / 255.0;
}

// The sky's light toward a direction of length one, in Bedrock's scene units, before the exposure.
vec3 skyRadiance(vec3 direction, Atmosphere sky) {
    const float INVERSE_FOUR_PI = 0.0795774715;
    float rayleighHeight = 1.0 - skyBlend(sky.stops.x - sky.stops.w, sky.stops.y, direction.y);
    float mieHeight = 1.0 - skyBlend(sky.stops.x - sky.stops.w, sky.stops.z - sky.stops.w, direction.y);
    rayleighHeight *= rayleighHeight * rayleighHeight;
    mieHeight *= mieHeight * mieHeight;
    float sunCosine = dot(direction, sky.sunDirection.xyz);
    float moonCosine = dot(direction, sky.moonDirection.xyz);
    float phase = sky.sunDirection.w * 0.75 * (1.0 + sunCosine * sunCosine)
        + sky.moonDirection.w * 0.75 * (1.0 + moonCosine * moonCosine);
    vec3 rayleigh = mix(sky.zenith.rgb, sky.horizon.rgb, rayleighHeight) * sky.terms.x * INVERSE_FOUR_PI * phase;
    vec3 mie = sky.horizon.rgb * mieHeight * INVERSE_FOUR_PI
        * (sky.sunColour.rgb * skyLobe(sunCosine, sky.terms.w) * sky.sunDirection.w * sky.terms.y
        + sky.moonColour.rgb * skyLobe(moonCosine, sky.terms.w) * sky.moonDirection.w * sky.terms.z);

    return max(rayleigh + mie, vec3(0.0));
}

// The sky seen in a direction of length one, as sRGB, its alpha the share drawn.
vec4 skyShown(vec3 direction, Atmosphere sky) {
    vec3 light = skyRadiance(direction, sky) * sky.zenith.w;
    return vec4(encodeSrgb(genericCurve(light, sky.curve, sky.curveSaturation.x)), sky.horizon.w);
}

// The sky as the Bedbug Vibrant pack hands it to a grade reading its frame as scene light: the light
// past the top `generic` shows passes as a value above one (genericHandedOn), as it does for every
// other pixel the pack hands on, so the glow round a high sun keeps its light.
vec3 skyHandedOn(vec3 direction, Atmosphere sky) {
    vec3 light = skyRadiance(direction, sky) * sky.zenith.w;
    return encodeSrgb(genericHandedOn(light, sky.curve, sky.curveSaturation.x));
}
