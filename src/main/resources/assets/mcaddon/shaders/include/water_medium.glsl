// What the camera sees through the water it is in. The shader including this declares texCoord and
// fragColor first, in the form its version of the game compiles, and includes water_optics.glsl and
// water_light.glsl.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D LightSampler;
uniform sampler2D LightmapSampler;

layout(std140) uniform WaterMedium {
    mat4 InverseProjection;
    mat4 InverseViewRotation;
    // The extinction per channel and the reach.
    vec4 Extinction;
    // The albedo per channel and the volume's extinction.
    vec4 Albedo;
    // 1 where the depth buffer runs from nothing to one, and the water's asymmetry.
    vec4 Depth;
    // The way to the sun or the moon in world axes.
    vec4 Toward;
    // Its radiance.
    vec4 Sun;
    // The camera's place, modulo WaterLight's side.
    vec4 Camera;
};

vec4 viewAt(vec2 coordinate, float depth) {
    float clip = Depth.x > 0.5 ? depth : depth * 2.0 - 1.0;
    return InverseProjection * vec4(coordinate * 2.0 - 1.0, clip, 1.0);
}

// The distance from the eye to the surface a pixel shows, at most the reach.
float travelled(vec2 coordinate) {
    vec4 view = viewAt(coordinate, texture(DepthSampler, coordinate).r);
    if (abs(view.w) < 1e-6) return Extinction.w;
    float distance = length(view.xyz / view.w);
    if (isnan(distance) || isinf(distance)) return Extinction.w;
    return min(distance, Extinction.w);
}

void main() {
    vec4 frame = texture(InSampler, texCoord);
    float distance = travelled(texCoord);
    vec4 near = viewAt(texCoord, 0.5);
    vec3 direction = normalize((InverseViewRotation * vec4(near.xyz / near.w, 0.0)).xyz);
    vec2 here = waterLightLevels(LightSampler, Camera.xyz, vec2(1.0, 0.0));
    vec3 scattered = waterInScatter(LightSampler, LightmapSampler, Camera.xyz, vec3(0.0), direction, distance,
        Albedo.rgb, Albedo.w, Depth.y, Toward.xyz, Sun.rgb, waterJitter(gl_FragCoord.xy), here);
    vec3 seen = decode(frame.rgb) * exp(-Extinction.rgb * distance) + scattered;
    fragColor = vec4(clamp(encode(seen), 0.0, 1.0), frame.a);
}
