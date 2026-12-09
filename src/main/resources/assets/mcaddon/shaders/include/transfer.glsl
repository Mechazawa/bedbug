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
