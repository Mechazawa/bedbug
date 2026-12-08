// The sun's shadow map, distorted so its texels are smallest at the camera.
const int shadowMapResolution = 2048;
const float shadowDistance = 128.0;
const bool shadowHardwareFiltering = true;

uniform sampler2DShadow shadowtex0;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;

vec3 shadowDistort(vec3 clip) {
    float stretch = length(clip.xy) * 0.85 + 0.15;
    return vec3(clip.xy / stretch, clip.z * 0.5);
}

vec3 shadowPoint(vec3 playerPosition) {
    vec4 clip = shadowProjection * (shadowModelView * vec4(playerPosition, 1.0));
    return shadowDistort(clip.xyz / clip.w) * 0.5 + 0.5;
}

// How much of the directional light reaches a point, from a bilinear compare over three by three
// texels, the filter Bedrock's deferred shading runs over its cascades. The point is moved off its
// surface along the normal by more the further the surface turns from the light, as Bedrock's normal
// offset does, so a surface does not shadow itself.
float sunVisibility(vec3 playerPosition, vec3 worldNormal, float facingLight) {
    vec3 point = shadowPoint(playerPosition + worldNormal * (0.05 + 0.1 * (1.0 - facingLight)));
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return 1.0;
    float lit = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            lit += texture(shadowtex0, point + vec3(vec2(x, y) / float(shadowMapResolution), 0.0));
        }
    }
    return lit / 9.0;
}

// The same for a point in the air, which has no surface to leave: one compare.
float airVisibility(vec3 playerPosition) {
    vec3 point = shadowPoint(playerPosition);
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return 1.0;
    return texture(shadowtex0, point);
}
