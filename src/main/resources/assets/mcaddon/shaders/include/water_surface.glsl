// What lies under a water surface the camera sees from the air, before the translucent layer is laid
// over it. The shader including this declares texCoord and fragColor first, in the form its version
// of the game compiles, and includes water_optics.glsl.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D SurfaceDepthSampler;
uniform sampler2D TopsSampler;

layout(std140) uniform WaterSurface {
    mat4 InverseProjection;
    vec4 Extinction;
    vec4 Scattered;
    vec4 Depth;
    mat4 InverseView;
    // The camera's place within its block on x and z, its height, and the width of the tops texture.
    vec4 Camera;
    // The camera's block on x and z modulo that width, the height of the world's lowest block, and
    // the channel of SurfaceDepthSampler holding the depth.
    vec4 Origin;
};

// The point a depth shows, from the eye, in the view's own frame; w is 0 for a pixel nothing drew.
vec4 viewAt(vec2 coordinate, float depth) {
    float clip = Depth.x > 0.5 ? depth : depth * 2.0 - 1.0;
    return InverseProjection * vec4(coordinate * 2.0 - 1.0, clip, 1.0);
}

// Whether a point, a hundredth of a block past it along the ray, lies in the top block of one of
// the two highest runs of water of its column.
bool inWaterTop(vec3 view) {
    vec3 offset = (InverseView * vec4(view, 0.0)).xyz;
    offset += normalize(offset) * 0.01;
    // GLSL leaves the integer remainder of a negative number undefined, so the column wraps by
    // the floored float modulo.
    ivec2 texel = ivec2(mod(floor(Camera.xz + offset.xz) + Origin.xy, Camera.w));
    vec4 tops = floor(texelFetch(TopsSampler, texel, 0) * 255.0 + 0.5);
    float height = Camera.y + offset.y - Origin.z;
    float first = tops.r + tops.g * 256.0;
    float second = tops.b + tops.a * 256.0;
    return (first > 0.0 && height >= first - 1.0 && height <= first)
        || (second > 0.0 && height >= second - 1.0 && height <= second);
}

void main() {
    vec4 frame = texture(InSampler, texCoord);
    fragColor = frame;
    vec4 surface = viewAt(texCoord, texture(SurfaceDepthSampler, texCoord)[int(Origin.w)]);
    if (abs(surface.w) < 1e-6) return;
    vec3 top = surface.xyz / surface.w;
    vec4 under = viewAt(texCoord, texture(DepthSampler, texCoord).r);
    float distance = Extinction.w;
    if (abs(under.w) >= 1e-6) {
        vec3 floorPoint = under.xyz / under.w;
        if (length(top) >= length(floorPoint) - 1e-3) return;
        distance = min(length(floorPoint - top), Extinction.w);
    }
    if (!inWaterTop(top)) return;
    fragColor = vec4(throughWater(frame.rgb, distance, Extinction.rgb, Scattered), frame.a);
}
