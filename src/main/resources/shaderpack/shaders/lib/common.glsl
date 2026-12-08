// Helpers every stage shares.

// Java's own shade of a face by the way it turns: 1 up, 0.5 down, 0.8 north and south, 0.6 east and
// west, mixed by the normal's squared parts for a face between them.
float javaShade(vec3 normal) {
    vec3 squared = normal * normal;
    return squared.x * 0.6 + squared.z * 0.8 + squared.y * (normal.y > 0.0 ? 1.0 : 0.5);
}

vec2 octahedral(vec3 normal) {
    normal /= abs(normal.x) + abs(normal.y) + abs(normal.z);
    vec2 folded = normal.z >= 0.0 ? normal.xy : (1.0 - abs(normal.yx)) * sign(normal.xy);
    return folded * 0.5 + 0.5;
}

vec3 fromOctahedral(vec2 encoded) {
    encoded = encoded * 2.0 - 1.0;
    vec3 normal = vec3(encoded, 1.0 - abs(encoded.x) - abs(encoded.y));
    if (normal.z < 0.0) normal.xy = (1.0 - abs(normal.yx)) * sign(normal.xy);
    return normalize(normal);
}

float henyeyGreenstein(float g, float cosine) {
    float denominator = 1.0 + g * g - 2.0 * g * cosine;
    return (1.0 - g * g) / (4.0 * 3.14159265 * denominator * sqrt(denominator));
}
