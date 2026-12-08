// How a colour is seen through water. WaterFrame.seen is the same arithmetic and documents it.

vec3 decode(vec3 value) {
    return mix(pow((value + 0.055) / 1.055, vec3(2.4)), value / 12.92, lessThanEqual(value, vec3(0.04045)));
}

vec3 encode(vec3 value) {
    return mix(pow(abs(value), vec3(1.0 / 2.4)) * 1.055 - 0.055, value * 12.92, lessThanEqual(value, vec3(0.0031308)));
}

// The colour of a surface `distance` blocks away, through water dimming each channel by
// `extinction` and scattering `scattered.rgb` toward the eye at the volume extinction `scattered.w`.
vec3 throughWater(vec3 colour, float distance, vec3 extinction, vec4 scattered) {
    vec3 linear = decode(colour) * exp(-extinction * distance)
        + scattered.rgb * (1.0 - exp(-scattered.w * distance));
    return clamp(encode(linear), 0.0, 1.0);
}
