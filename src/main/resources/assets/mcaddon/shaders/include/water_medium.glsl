// What the camera sees through the water it is in. WaterFrame.seen is the same arithmetic and
// documents it. The shader including this declares texCoord and fragColor first, in the form its
// version of the game compiles.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

layout(std140) uniform WaterMedium {
    mat4 InverseProjection;
    vec4 Extinction;
    vec4 Scattered;
    vec4 Depth;
};

vec3 decode(vec3 value) {
    return mix(pow((value + 0.055) / 1.055, vec3(2.4)), value / 12.92, lessThanEqual(value, vec3(0.04045)));
}

vec3 encode(vec3 value) {
    return mix(pow(abs(value), vec3(1.0 / 2.4)) * 1.055 - 0.055, value * 12.92, lessThanEqual(value, vec3(0.0031308)));
}

// The distance from the eye to the surface a pixel shows, at most the reach.
float travelled(vec2 coordinate) {
    float depth = texture(DepthSampler, coordinate).r;
    float clip = Depth.x > 0.5 ? depth : depth * 2.0 - 1.0;
    vec4 view = InverseProjection * vec4(coordinate * 2.0 - 1.0, clip, 1.0);
    if (abs(view.w) < 1e-6) return Extinction.w;
    float distance = length(view.xyz / view.w);
    if (isnan(distance) || isinf(distance)) return Extinction.w;
    return min(distance, Extinction.w);
}

void main() {
    vec4 frame = texture(InSampler, texCoord);
    float distance = travelled(texCoord);
    vec3 linear = decode(frame.rgb) * exp(-Extinction.rgb * distance)
        + Scattered.rgb * (1.0 - exp(-Scattered.w * distance));
    fragColor = vec4(clamp(encode(linear), 0.0, 1.0), frame.a);
}
