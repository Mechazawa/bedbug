// What lies under a water surface the camera sees from the air, before the translucent layer is laid
// over it, and the surface itself where the pass draws it. The shader including this declares
// texCoord and fragColor first, in the form its version of the game compiles, and includes
// transfer.glsl, volume.glsl, view_ray.glsl, water_biomes.glsl, water_light.glsl and sky_reflection.glsl.
// With CLEAR_SURFACE defined it clears the translucent layer's pixels the pass drew the surface of.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D SurfaceDepthSampler;
uniform sampler2D TopsSampler;
uniform sampler2D BiomesSampler;
uniform sampler2D WaterSampler;
uniform sampler2D LightSampler;

layout(std140) uniform WaterSurface {
    mat4 InverseProjection;
    // The water's asymmetry, the reach, and the biome map's width in cells.
    vec4 Water;
    // 1 where the depth buffer runs from nothing to one, and the sky's light from all around the
    // water scatters, per channel.
    vec4 Depth;
    mat4 InverseView;
    // The camera's place within its block on x and z, its height, and the width of the tops texture.
    vec4 Camera;
    // The camera's block on x and z modulo that width, the height of the world's lowest block, and
    // the channel of SurfaceDepthSampler holding the depth.
    vec4 Origin;
    // The way to the sun or the moon in world axes, and the sky light at the camera from 0 to 1.
    vec4 Light;
    // The sun's or the moon's light, linear, and 1 where the pass draws the surface itself.
    vec4 Sun;
    // Java's sky colour, sRGB.
    vec4 Sky;
    vec4 FogColor;
    // Java's environmental fog start and end and its render distance fog start and end.
    vec4 FogDistances;
    // The radiance of the sun or the moon the water scatters, and the camera's place modulo
    // WaterLight's side.
    vec4 Scattered;
    vec4 LightPlace;
};

// Whether a point, a hundredth of a block past it along the ray, lies in the top block of one of
// the two highest runs of water of its column. `offset` is from the eye, in world axes.
bool inWaterTop(vec3 offset) {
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

// Whether the pixel shows the top of a run of water in front of what the main target holds, in a
// place whose water a pack states; if so, the surface's place from the eye in world axes, how far the
// ray runs through the water and that water.
bool waterSurfaceAt(vec2 coordinate, out vec3 offset, out float distance, out WaterHere water) {
    water = WaterHere(vec3(0.0), vec3(0.0), 0.0);
    offset = vec3(0.0);
    distance = 0.0;
    vec4 surface = viewAt(InverseProjection, Depth.x > 0.5, coordinate,
        texture(SurfaceDepthSampler, coordinate)[int(Origin.w)]);
    if (abs(surface.w) < 1e-6) return false;
    vec3 top = surface.xyz / surface.w;
    // Both ends are held to the reach, as Bedrock's WaterExtinction holds them.
    distance = Water.y - min(length(top), Water.y);
    vec4 under = viewAt(InverseProjection, Depth.x > 0.5, coordinate, texture(DepthSampler, coordinate).r);
    if (abs(under.w) >= 1e-6) {
        vec3 floorPoint = under.xyz / under.w;
        if (length(top) >= length(floorPoint) - 1e-3) return false;
        distance = min(length(floorPoint), Water.y) - min(length(top), Water.y);
    }
    offset = (InverseView * vec4(top, 0.0)).xyz;
    return inWaterTop(offset)
        && waterAround(BiomesSampler, WaterSampler, Origin.xy + Camera.xz + offset.xz, Water.z, water);
}

float linearFog(float distance, float start, float end) {
    return clamp((distance - start) / max(end - start, 1e-4), 0.0, 1.0);
}

// Java's fog at a point, as its terrain shader works it out.
float javaFog(vec3 offset) {
    float spherical = linearFog(length(offset), FogDistances.x, FogDistances.y);
    float cylindrical = linearFog(max(length(offset.xz), abs(offset.y)), FogDistances.z, FogDistances.w);
    return max(spherical, cylindrical) * FogColor.a;
}

// The sky a flat water surface reflects toward `toEye`, by the sky light at the camera.
vec3 waterSkyReflection(vec3 toEye) {
    const vec3 UP = vec3(0.0, 1.0, 0.0);
    vec3 environment = prefilteredSky(reflect(-toEye, UP), WATER_ROUGHNESS, Sky.rgb, FogColor.rgb, Water.y)
        * skyReflectionWeight(Light.w);
    vec2 scale = splitSum(max(toEye.y, 0.0), WATER_ROUGHNESS);
    return environment * (0.02 * scale.x + scale.y);
}

void main() {
    vec3 offset;
    float distance;
    WaterHere water;
#ifdef CLEAR_SURFACE
    if (!waterSurfaceAt(texCoord, offset, distance, water)) discard;
    fragColor = vec4(0.0);
#else
    vec4 frame = texture(InSampler, texCoord);
    fragColor = frame;
    if (!waterSurfaceAt(texCoord, offset, distance, water)) return;
    vec3 place = LightPlace.xyz + offset;
    vec3 seen = decodeSrgb(frame.rgb) * waterTransmitted(water.extinction, distance)
        + waterInScatter(LightSampler, place, offset, normalize(offset), distance, water.albedo,
            water.volumeExtinction, Water.x, Light.xyz, Scattered.rgb, waterJitter(gl_FragCoord.xy), Depth.yzw);
    if (Sun.w > 0.5) {
        vec3 toEye = -normalize(offset);
        seen = seen * waterTransmittance(max(toEye.y, 0.0), false)
            + Sun.rgb * waterSunSpecular(vec3(0.0, 1.0, 0.0), toEye, Light.xyz) + waterSkyReflection(toEye);
    }
    fragColor = vec4(mix(clamp(encodeSrgb(seen), 0.0, 1.0), FogColor.rgb, javaFog(offset)), frame.a);
#endif
}
