#version 330 compatibility

// The sun and the moon. While the sky scattering paints the sky, the sun is Bedrock's disc, read from
// the Bedrock client 1.26.65.1: the 8 by 8 core of a 32 by 32 texture of square rings laid over the
// quad, point sampled, its texels decoded by the 2.2 power and lit by the
// lighting's sun colour and illuminance times one and its emissive multiplier of 25, added to the sky.
// It reaches the grade as light past anything `generic` shows (genericHandedOn), exposed as the sky
// under it is; the glow round it is the grade's bloom and local exposure. Java's own sun texture is not
// read, so its glow is not drawn. The moon is Java's own tile of tonight's phase, the whole 32 by 32
// tile with its halo, as Bedrock lays its `moon_phases.png` tile of the same layout (FINDINGS-RE section
// 92.2): point sampled, its texels decoded by the 2.2 power and lit by the lighting's moon colour and
// illuminance times one and its emissive multiplier of 10, added to the sky's light.

uniform sampler2D gtexture;
uniform int renderStage;
uniform mat4 gbufferModelViewInverse;

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/post_chain.glsl"
#include "/lib/sky_scattering.glsl"
#include "/lib/atmosphere.glsl"

const float SUN_EMISSIVE_MULTIPLIER = 25.0;
const float MOON_EMISSIVE_MULTIPLIER = 10.0;
const int SUN_TEXELS = 32;
const int SUN_CORE_LOW = 12;
const int SUN_CORE_HIGH = 19;

in vec2 uv;
in vec4 tint;
in vec2 across;
in vec3 viewPosition;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

void main() {
    Atmosphere sky = atmosphere();
    if (renderStage == MC_RENDER_STAGE_MOON && sky.horizon.w > 0.0) {
        vec3 texel = texelFetch(gtexture, ivec2(uv * vec2(textureSize(gtexture, 0))), 0).rgb;
        vec3 moon = decodeGamma(texel) * sky.moonColour.rgb * sky.moonDirection.w * (1.0 + MOON_EMISSIVE_MULTIPLIER);
        vec3 light = skyRadiance(normalize(mat3(gbufferModelViewInverse) * viewPosition), sky);
        colour = vec4((skyLightOf(light + moon, sky) - skyLightOf(light, sky)) * sky.horizon.w, 1.0);
        return;
    }
    if (renderStage != MC_RENDER_STAGE_SUN || sky.horizon.w <= 0.0) {
        colour = texture(gtexture, uv) * tint;
        return;
    }
    ivec2 texel = clamp(ivec2(floor((across * 0.5 + 0.5) * float(SUN_TEXELS))), ivec2(0), ivec2(SUN_TEXELS - 1));
    ivec2 inward = min(texel - SUN_CORE_LOW, SUN_CORE_HIGH - texel);
    int ring = min(inward.x, inward.y);
    if (ring < 0) discard;
    vec3 disc = decodeGamma(sunRing(ring)) * sky.sunColour.rgb * sky.sunDirection.w
        * (1.0 + SUN_EMISSIVE_MULTIPLIER) * sky.zenith.w;
    colour = vec4(encodeSrgb(disc / genericTopExposed(sky.curve) * PAST_TOP * sky.horizon.w), 1.0);
}
