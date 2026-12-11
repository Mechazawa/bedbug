// The two ways a colour is taken into linear light and back: the sRGB transfer of Java's frame
// (bedrock.Srgb), and the 2.2 power Bedrock decodes a colour texture with (SurfaceLight.linear); and how
// Java's light map is read at a light coordinate. The Bedbug Vibrant shader pack carries a copy of this
// file.

vec3 decodeSrgb(vec3 value) {
    return mix(pow((value + 0.055) / 1.055, vec3(2.4)), value / 12.92, lessThanEqual(value, vec3(0.04045)));
}

vec3 encodeSrgb(vec3 value) {
    return mix(pow(abs(value), vec3(1.0 / 2.4)) * 1.055 - 0.055, value * 12.92, lessThanEqual(value, vec3(0.0031308)));
}

vec3 decodeGamma(vec3 encoded) {
    return pow(max(encoded, vec3(0.0)), vec3(2.2));
}

vec3 encodeGamma(vec3 linear) {
    return pow(clamp(linear, 0.0, 1.0), vec3(1.0 / 2.2));
}

// The frame the Bedbug Vibrant pack hands the colour grade while the grade is on. Its colour is held
// as the frame's own value times a power of two that brings the pixel's brightest channel into the top
// half of eight bits, the power kept in alpha, so the darks the grade exposes up keep the precision the
// pack drew them with and a value above one (ToneMapper.topExposed) passes. GradePass reads it back
// with decodeFrame.
const float FRAME_LOWEST_POWER = -16.0;
const float FRAME_HIGHEST_POWER = 15.0;

vec4 encodeFrame(vec3 frame) {
    float peak = max(frame.r, max(frame.g, frame.b));
    float power = clamp(ceil(log2(max(peak, 1e-9))), FRAME_LOWEST_POWER, FRAME_HIGHEST_POWER);
    return vec4(frame * exp2(-power), (power - FRAME_LOWEST_POWER) / 255.0);
}

vec3 decodeFrame(vec4 stored) {
    return stored.rgb * exp2(floor(stored.a * 255.0 + 0.5) + FRAME_LOWEST_POWER);
}

// Java's light map at a light coordinate, as it stores it. The coordinate runs between the levels across
// a face, and the light map is read between its texels as Java's own terrain shader reads it: a read of
// the nearest texel would light a face in steps of one level, whose edges follow the level's contours.
vec3 lightmapAt(sampler2D lightmap, vec2 coord) {
    vec2 texel = clamp(coord * 16.0 - 0.5, 0.0, 15.0);
    ivec2 low = ivec2(floor(texel));
    ivec2 high = min(low + 1, ivec2(15));
    vec2 along = texel - vec2(low);
    vec3 lower = mix(texelFetch(lightmap, low, 0).rgb, texelFetch(lightmap, ivec2(high.x, low.y), 0).rgb, along.x);
    vec3 upper = mix(texelFetch(lightmap, ivec2(low.x, high.y), 0).rgb, texelFetch(lightmap, high, 0).rgb, along.x);
    return mix(lower, upper, along.y);
}
