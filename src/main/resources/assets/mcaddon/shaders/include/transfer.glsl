// The two ways a colour of Java's frame is taken into linear light and back: the sRGB transfer
// (bedrock.Srgb), and the 2.2 power Bedrock decodes a colour texture with (SurfaceLight.linear), which
// the surface shading, the volumetric air and the Bedbug Vibrant pack use. The Bedbug Vibrant shader
// pack carries a copy of this file.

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
// as the frame's own value times a power of two that raises the pixel's brightest channel into the top
// half of eight bits, the power kept in alpha, so the darks the grade exposes up keep the precision the
// pack drew them with. GradePass reads it back with decodeFrame.
const float FRAME_LOWEST_POWER = -16.0;

vec4 encodeFrame(vec3 frame) {
    float peak = max(frame.r, max(frame.g, frame.b));
    float power = clamp(ceil(log2(max(peak, 1e-9))), FRAME_LOWEST_POWER, 0.0);
    return vec4(frame * exp2(-power), (power - FRAME_LOWEST_POWER) / 255.0);
}

vec3 decodeFrame(vec4 stored) {
    return stored.rgb * exp2(floor(stored.a * 255.0 + 0.5) + FRAME_LOWEST_POWER);
}
