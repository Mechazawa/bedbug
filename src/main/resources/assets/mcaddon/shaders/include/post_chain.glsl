// What the passes of Bedrock's post chain share: the `generic` tone mapper and its inverse, over the
// curve x: contrast, y: scale, z: offset, w: crosstalk, and a cross saturation (ToneMapper.GENERIC
// and ToneMapper.unmapGeneric are the same arithmetic and document it), and the adapted average
// exposure.glsl hands colour_grade.glsl: its log2 over a span of 32 stops in 24 bits, the high byte
// in red, the middle in green and the low in blue of an eight bit texel. A frame moves the average by
// `1 - exp(-seconds)` of the way to its target and a move under half a stored step is lost, so the
// precision decides how far short of its target the average of a fast client stops: at 24 bits a
// client drawing a thousand frames a second stops within a thousandth of a stop, where sixteen bits
// stop it up to a quarter of a stop short. Needs transfer.glsl.

const float AVERAGE_LOW = -16.0;
const float AVERAGE_SPAN = 32.0;
const float AVERAGE_STEPS = 16777215.0;

vec4 encodeAverage(float average) {
    float steps = floor(clamp((log2(average) - AVERAGE_LOW) / AVERAGE_SPAN, 0.0, 1.0) * AVERAGE_STEPS + 0.5);
    return vec4(floor(steps / 65536.0), mod(floor(steps / 256.0), 256.0), mod(steps, 256.0), 255.0) / 255.0;
}

float decodeAverage(vec4 stored) {
    vec3 bytes = floor(stored.rgb * 255.0 + 0.5);
    return exp2(AVERAGE_LOW + ((bytes.r * 256.0 + bytes.g) * 256.0 + bytes.b) / AVERAGE_STEPS * AVERAGE_SPAN);
}

vec3 genericCurve(vec3 colour, vec4 curve, float crossSaturation) {
    float peak = max(colour.r, max(colour.g, colour.b));
    if (peak <= 0.0) return vec3(0.0);
    float curved = pow(peak, curve.x);
    float mapped = curved / (curve.y * curved + curve.z);
    float white = pow(mapped, curve.w);
    return pow(mix(pow(colour / peak, vec3(1.0 / crossSaturation)), vec3(1.0), white), vec3(crossSaturation))
        * mapped;
}

// ToneMapper.GENERIC_TOP: the brightest a pixel of Java's frame is read as.
const float GENERIC_TOP = 0.8; // ToneMapper.GENERIC_TOP

// ToneMapper.topExposed: the exposed scene light white at GENERIC_TOP is read as. A value above one,
// which only the Bedbug Vibrant pack writes, is that many times this light over PAST_TOP.
float genericTopExposed(vec4 curve) {
    return pow(curve.z * GENERIC_TOP / (1.0 - curve.y * GENERIC_TOP), 1.0 / curve.x);
}

// ToneMapper.PAST_TOP: the frame value the pack hands the top itself on as, when it hands light past the
// top. It stays above one through the pack's sixteen bit float target and the frame encoding, so the
// top is never read back as exactly one, which is Java's own white.
const float PAST_TOP = 1.01; // ToneMapper.PAST_TOP

// Exposed scene light as the Bedbug Vibrant pack hands it to a grade reading its frame as scene light,
// in linear light: what generic shows of it up to the top, and light past the top as a value above one
// that genericUncurve reads back.
vec3 genericHandedOn(vec3 exposed, vec4 curve, float crossSaturation) {
    float top = genericTopExposed(curve);
    if (max(exposed.r, max(exposed.g, exposed.b)) > top) return exposed / top * PAST_TOP;
    return genericCurve(exposed, curve, crossSaturation);
}

vec3 genericUncurve(vec3 shown, vec4 curve, float crossSaturation) {
    float peak = max(shown.r, max(shown.g, shown.b));
    if (peak <= 0.0) return vec3(0.0);
    if (peak > 1.0) return shown / PAST_TOP * genericTopExposed(curve);
    float top = min(peak, GENERIC_TOP);
    float white = pow(top, curve.w);
    float exposed = pow(curve.z * top / (1.0 - curve.y * top), 1.0 / curve.x);
    vec3 ratio = clamp((pow(shown / peak, vec3(1.0 / crossSaturation)) - white) / max(1.0 - white, 1e-6), 0.0, 1.0);
    return pow(ratio, vec3(crossSaturation)) * exposed;
}

// Per channel, the share of what generic shows of the scene light genericUncurve reads `shown` as that
// `shown` holds: ToneMapper.beyondGeneric.
vec3 beyondGeneric(vec3 shown, vec4 curve, float crossSaturation) {
    if (max(shown.r, max(shown.g, shown.b)) > 1.0) return vec3(1.0);
    vec3 back = genericCurve(genericUncurve(shown, curve, crossSaturation), curve, crossSaturation);
    return mix(vec3(1.0), shown / max(back, vec3(1e-30)), greaterThan(back, vec3(0.0)));
}
