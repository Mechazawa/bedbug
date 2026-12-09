// Bedrock's deferred shading sky term in the direction of each pixel: AtmosphereDefinition.Sky.scatter
// and AtmosphereDefinition.displayed are the same arithmetic and document it. The shader including
// this declares texCoord and fragColor and includes post_chain.glsl first.

layout(std140) uniform SkyScattering {
    mat4 InverseProjection;
    mat4 InverseViewRotation;
    // rgb: the zenith colour in linear light, w: what the light is exposed by
    vec4 Zenith;
    // rgb: the horizon colour in linear light, w: the share of Java's sky this sky is drawn over
    vec4 Horizon;
    // min, start, mie_start, max
    vec4 Stops;
    // rayleigh, sun mie, moon mie, glare shape
    vec4 Terms;
    // xyz: the way to the light, w: its illuminance
    vec4 SunDirection;
    vec4 SunColour;
    vec4 MoonDirection;
    vec4 MoonColour;
    vec4 Curve;
    // x: the curve's cross saturation
    vec4 CurveSaturation;
};

const float INVERSE_FOUR_PI = 0.0795774715;

// GLSL's smoothstep, written out because edges given the wrong way round are undefined in GLSL.
float blend(float from, float to, float value) {
    if (from == to) return value < from ? 0.0 : 1.0;
    float place = clamp((value - from) / (to - from), 0.0, 1.0);
    return place * place * (3.0 - 2.0 * place);
}

float lobe(float cosine) {
    float base = max(cosine, 0.0);
    float glare = clamp(base == 0.0 && Terms.w == 0.0 ? 1.0 : pow(base, Terms.w), 0.0, 1.0);
    float spread = 1.81 - glare * 1.8;
    return glare * 0.0361 / (spread * sqrt(spread));
}

vec3 encoded(vec3 linear) {
    vec3 low = linear * 12.92;
    vec3 high = 1.055 * pow(linear, vec3(1.0 / 2.4)) - 0.055;
    return mix(high, low, vec3(lessThanEqual(linear, vec3(0.0031308))));
}

void main() {
    vec4 view = InverseProjection * vec4(texCoord * 2.0 - 1.0, 0.5, 1.0);
    vec3 direction = normalize((InverseViewRotation * vec4(view.xyz / view.w, 0.0)).xyz);

    float rayleighHeight = 1.0 - blend(Stops.x - Stops.w, Stops.y, direction.y);
    float mieHeight = 1.0 - blend(Stops.x - Stops.w, Stops.z - Stops.w, direction.y);
    rayleighHeight *= rayleighHeight * rayleighHeight;
    mieHeight *= mieHeight * mieHeight;
    float sunCosine = dot(direction, SunDirection.xyz);
    float moonCosine = dot(direction, MoonDirection.xyz);
    float phase = SunDirection.w * 0.75 * (1.0 + sunCosine * sunCosine)
        + MoonDirection.w * 0.75 * (1.0 + moonCosine * moonCosine);
    vec3 rayleigh = mix(Zenith.rgb, Horizon.rgb, rayleighHeight) * Terms.x * INVERSE_FOUR_PI * phase;
    vec3 mie = Horizon.rgb * mieHeight * INVERSE_FOUR_PI
        * (SunColour.rgb * lobe(sunCosine) * SunDirection.w * Terms.y
        + MoonColour.rgb * lobe(moonCosine) * MoonDirection.w * Terms.z);

    vec3 light = max(rayleigh + mie, vec3(0.0)) * Zenith.w;
    fragColor = vec4(encoded(genericCurve(light, Curve, CurveSaturation.x)), Horizon.w);
}
