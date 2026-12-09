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
