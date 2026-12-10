// What Bedrock's volumes share, the air's and the water's: the phase of the light they scatter, and
// the air's depth slices and density ramp. Volumetric holds the same arithmetic in Java. The Bedbug
// Vibrant shader pack carries a copy of this file.

// Henyey-Greenstein with Bedrock's 1/(4 pi), at the cosine between the ray and the way to the light, the
// asymmetry clamped to 0.99 either way as Bedrock clamps it.
float henyeyGreenstein(float asymmetry, float cosine) {
    float g = clamp(asymmetry, -0.99, 0.99);
    float denominator = 1.0 + g * g - 2.0 * g * cosine;
    return (1.0 - g * g) / (4.0 * 3.14159265 * denominator * sqrt(denominator));
}

// The view depth `t` of the way through Bedrock's volume: 96 slices from 0.025 to 250 blocks spaced
// by exp(4t), the ultra settings of its renderer's volumetric_fog_configuration.
float airSliceDepth(float t) {
    return 0.025 + (250.0 - 0.025) * (exp(4.0 * t) - 1.0) / (exp(4.0) - 1.0);
}

// The share of the air's density at `height`. `density` holds x: the max density, y: the zero density
// height, z: the max density height, w: 1 where it is uniform. The ramp is at least one block tall.
float airSpan(vec4 density) {
    return max(1.0, density.y - density.z);
}

float airShare(vec4 density, float height) {
    if (density.w > 0.5) return 1.0;
    return clamp((density.y - height) / airSpan(density), 0.0, 1.0);
}
