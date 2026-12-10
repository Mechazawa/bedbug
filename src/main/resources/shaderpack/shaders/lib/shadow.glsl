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

// Bedrock's pixel aligned shading (QuantizationParameters in its deferred and forward shaders): the
// point a surface is lit at moves to the middle of the cell of `cell` blocks it lies in, within the
// plane of its face, so each texel of a block's face takes one shadow and one light. `camera` is the
// camera's position, whose own part of the grid keeps the arithmetic small.
vec3 texelCentre(vec3 playerPosition, vec3 worldFace, vec3 camera, float cell) {
    vec3 toCentre = vec3(cell * 0.5) - mod(mod(camera, cell) + playerPosition, cell);
    return playerPosition + toCentre - worldFace * dot(toCentre, worldFace);
}

// How much of the directional light reaches a point, as Bedrock's deferred shading reads its first
// cascade: the point moved off its surface along the normal by 0.065 (1 - N.L) blocks, then as many
// bilinear compares a texel apart across and down as Shadow Quality names, laid out as Bedrock lays
// them. The shadow fades out over the
// last eight blocks of its reach. Bedrock's depth bias is in depth units of a cascade box no file
// gives the size of, so the point is moved a fixed SHADOW_DEPTH_BIAS toward the light in its place.
// Blocky shadows take one compare of the nearest texel instead, as Bedrock's do.
const float SHADOW_NORMAL_OFFSET = 0.065;
const float SHADOW_DEPTH_BIAS = 0.03;

float sunVisibility(vec3 playerPosition, vec3 worldNormal, vec3 towardLight, float facingLight, float viewDepth,
    bool blocky) {
    vec3 point = shadowPoint(playerPosition + worldNormal * SHADOW_NORMAL_OFFSET * (1.0 - facingLight)
        + towardLight * SHADOW_DEPTH_BIAS);
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return 1.0;
    float fadeStart = shadowDistance - min(0.1 * shadowDistance, 8.0);
    float fade = smoothstep(fadeStart, shadowDistance, viewDepth);
    if (blocky) {
        vec2 texel = (floor(point.xy * float(shadowMapResolution)) + 0.5) / float(shadowMapResolution);
        return mix(texture(shadowtex0, vec3(texel, point.z)), 1.0, fade);
    }
    int taps = max(shadowTaps(), 1);
    float lit = 0.0;
    for (int y = 0; y < taps; y++) {
        for (int x = 0; x < taps; x++) {
            vec2 offset = vec2(x, y) - float(taps / 2) + 0.5;
            lit += texture(shadowtex0, point + vec3(offset / float(shadowMapResolution), 0.0));
        }
    }
    return mix(lit / float(taps * taps), 1.0, fade);
}

// The same for a point in the air, which has no surface to leave: one compare.
float airVisibility(vec3 playerPosition) {
    vec3 point = shadowPoint(playerPosition);
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return 1.0;
    return texture(shadowtex0, point);
}
