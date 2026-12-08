#version 330 compatibility

// Java's fog over everything drawn, then the volumetric air the camera is in, as Bedrock's volume
// scattering integrates it: a march along each pixel's ray through the density ramp, lit by the
// directional light where the shadow map sees it (with Sun Shadows on, which casts light shafts)
// and by the fog colour from all around. VolumetricFogPass draws the same air in closed form when
// nothing casts a shadow.

#include "/lib/state.glsl"
#include "/lib/screen.glsl"
#include "/lib/shadow.glsl"

uniform sampler2D colortex0;
uniform vec3 fogColor;
uniform float fogStart;
uniform float fogEnd;
uniform float far;
uniform int isEyeInWater;
uniform vec3 cameraPosition;
uniform vec3 shadowLightPosition;

in vec2 texcoord;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

const float PI = 3.14159265;
const int AIR_STEPS = 32;

float linearFog(float distance, float start, float end) {
    return clamp((distance - start) / max(end - start, 1e-4), 0.0, 1.0);
}

float airShare(vec4 density, float height) {
    if (density.w > 0.5) return 1.0;
    if (density.y == density.z) return height <= density.y ? 1.0 : 0.0;
    return clamp((density.y - height) / (density.y - density.z), 0.0, 1.0);
}

float henyeyGreenstein(float g, float cosine) {
    float denominator = 1.0 + g * g - 2.0 * g * cosine;
    return (1.0 - g * g) / (4.0 * PI * denominator * sqrt(denominator));
}

// A four by four ordered offset, so the steps of neighbouring pixels interleave.
float stepOffset(vec2 pixel) {
    ivec2 cell = ivec2(pixel) & 3;
    const float order[16] = float[](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0,
        13.0, 5.0);
    return (order[cell.y * 4 + cell.x] + 0.5) / 16.0;
}

void main() {
    colour = texture(colortex0, texcoord);
    float depth = texture(depthtex0, texcoord).r;
    if (depth >= 1.0) return;

    vec3 player = playerPositionOf(viewPositionAt(texcoord, depth));
    float distance = length(player);
    float renderStart = far - clamp(far / 10.0, 4.0, 64.0);
    float fog = max(linearFog(distance, fogStart, fogEnd),
        linearFog(max(length(player.xz), abs(player.y)), renderStart, far));
    colour.rgb = mix(colour.rgb, fogColor, fog);

    vec4 density = airDensity();
    if (!partOn(PART_VOLUMETRIC_FOG) || isEyeInWater != 0 || density.x <= 0.0) return;

    bool shafts = partOn(PART_SUN_SHADOWS);
    vec3 direction = player / distance;
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    vec3 directional = directionalLight() * henyeyGreenstein(airPhaseG(), dot(direction, towardLight));
    vec3 albedo = airAlbedo();
    float extinction = airExtinction() * density.x;
    float stepLength = distance / float(AIR_STEPS);
    float offset = stepOffset(gl_FragCoord.xy);

    float transmittance = 1.0;
    vec3 scattered = vec3(0.0);
    for (int i = 0; i < AIR_STEPS; i++) {
        vec3 point = direction * ((float(i) + offset) * stepLength);
        float stepTransmittance = exp(-extinction * airShare(density, cameraPosition.y + point.y) * stepLength);
        float seen = shafts ? airVisibility(point) : 1.0;
        scattered += transmittance * albedo * (directional * seen + fogColor) * (1.0 - stepTransmittance);
        transmittance *= stepTransmittance;
    }
    colour.rgb = colour.rgb * transmittance + scattered;
}
