// What Bedrock's local exposure passes (LocalExposure, BilateralGrid and GaussianDownsample) share, over
// the scene light Java's frame stands for. GradePass documents the passes.
//
// The bilateral grid is a row of SLICES texels per cell across and one row of cells per texel down,
// each holding the share of the cell's samples in that slice and the share of the log luminance they
// carry, in sixteen bits each.

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
const int SLICES = 32; // LocalExposure.SLICES
// The log2 luminance the grid and the blur span, LuminanceRangeParams.
const float RANGE_LOW = -10.0; // EngineValues.LOCAL_LOG_LOW
const float RANGE_HIGH = 20.0; // EngineValues.LOCAL_LOG_HIGH
// EngineValues.LOCAL_*: how much of the base's distance from the average is kept, of the detail over the base,
// and the share of the Gaussian in the base: LocalExposureParams.
const float BASE_CONTRAST = 0.75; // EngineValues.LOCAL_BASE_CONTRAST
const float DETAIL = 1.0; // EngineValues.LOCAL_DETAIL
const float GAUSSIAN_SHARE = 0.4; // EngineValues.LOCAL_GAUSSIAN_SHARE

// The log luminance of `scene` over the grid's span, from 0 to 1.
float spanOf(vec3 scene) {
    float luminance = clamp(dot(scene, LUMA), exp2(RANGE_LOW), exp2(RANGE_HIGH));
    return (log2(luminance) - RANGE_LOW) / (RANGE_HIGH - RANGE_LOW);
}

float logOfSpan(float span) {
    return RANGE_LOW + span * (RANGE_HIGH - RANGE_LOW);
}

vec4 packPair(vec2 values) {
    vec2 steps = floor(clamp(values, 0.0, 1.0) * 65535.0 + 0.5);
    return vec4(floor(steps.x / 256.0), mod(steps.x, 256.0), floor(steps.y / 256.0), mod(steps.y, 256.0)) / 255.0;
}

vec2 unpackPair(vec4 stored) {
    vec4 bytes = floor(stored * 255.0 + 0.5);
    return vec2(bytes.r * 256.0 + bytes.g, bytes.b * 256.0 + bytes.a) / 65535.0;
}

