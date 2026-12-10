// Bedrock's auto exposure over the scene light Java's frame stands for: BuildHistogram and
// CalculateAverage in one fragment, drawn into a single texel. AutoExposure is the same arithmetic
// and documents it. The shader including this declares texCoord and fragColor and includes
// post_chain.glsl first.

uniform sampler2D InSampler;
// The average this pass wrote last, encoded as post_chain.glsl says.
uniform sampler2D LastSampler;

layout(std140) uniform AutoExposure {
    vec4 Curve;
    // x: the curve's cross saturation, y: the reference exposure, z: seconds since the last average,
    // negative where there is none to adapt from, w: the adaptive time coefficient
    vec4 Frame;
    // x: the least log2 luminance, y: the span of log2 luminance, z and w: the quantiles averaged
    vec4 Histogram;
    // x: the light adaptation, y: the dark adaptation, z: the centre weight
    vec4 Adaptation;
};

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
const int ACROSS = 64;
const int DOWN = 36;
const float DARKEST = 0.00095;

void main() {
    float counts[256];
    for (int bin = 0; bin < 256; bin++) counts[bin] = 0.0;

    for (int y = 0; y < DOWN; y++) {
        for (int x = 0; x < ACROSS; x++) {
            vec3 shown = decodeSrgb(texture(InSampler, (vec2(x, y) + 0.5) / vec2(ACROSS, DOWN)).rgb);
            float luminance = dot(genericUncurve(shown, Curve, Frame.x) / Frame.y, LUMA);
            int bin = 0;
            if (luminance >= DARKEST) {
                bin = int(clamp((log2(luminance) - Histogram.x) / Histogram.y, 0.0, 1.0) * 254.0 + 1.0);
            }
            vec2 fromMiddle = (vec2(x, y) + 0.5) / vec2(ACROSS, DOWN) - 0.5;
            counts[bin] += floor(256.0 * exp(-Adaptation.z * dot(fromMiddle, fromMiddle))) / 256.0;
        }
    }

    float total = 0.0;
    for (int bin = 1; bin < 256; bin++) total += counts[bin];
    float low = total * Histogram.z;
    float high = total * Histogram.w;
    float below = 0.0;
    float weighted = 0.0;
    float taken = 0.0;
    for (int bin = 1; bin < 256; bin++) {
        float from = max(below, low);
        float share = max(min(below + counts[bin], high), from) - from;
        weighted += share * float(bin);
        taken += share;
        below += counts[bin];
    }
    float average = (weighted / max(taken, 1.0) - 1.0) * Histogram.y / 254.0 + Histogram.x;

    if (Frame.z >= 0.0) {
        float last = clamp(log2(max(decodeAverage(texelFetch(LastSampler, ivec2(0), 0)), DARKEST)),
            Histogram.x, Histogram.x + Histogram.y);
        float rate = average > last ? Adaptation.x : Adaptation.y;
        average = last + (average - last) * (1.0 - exp(-Frame.z * Frame.w * rate));
    }
    fragColor = encodeAverage(exp2(average));
}
