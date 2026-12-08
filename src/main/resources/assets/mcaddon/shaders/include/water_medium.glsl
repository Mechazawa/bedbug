// What the camera sees through the water it is in. The shader including this declares texCoord and
// fragColor first, in the form its version of the game compiles, and includes water_optics.glsl.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

layout(std140) uniform WaterMedium {
    mat4 InverseProjection;
    vec4 Extinction;
    vec4 Scattered;
    vec4 Depth;
};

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
    fragColor = vec4(clamp(encode(throughWater(frame.rgb, travelled(texCoord), Extinction.rgb, Scattered)), 0.0, 1.0),
        frame.a);
}
