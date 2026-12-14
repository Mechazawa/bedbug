#version 330 compatibility

// Rain and snow. Bedrock's weather pass lights them with no facing and no shadow (weatherLight) while
// the deferred pass lights with Bedrock's light (bedrockLight), and they keep Java's colours otherwise.
// They are written apart from the frame, blended into colortex10 as premultiplied linear light and into
// colortex11 as their distance weighted the same way, so the composite pass fogs them and lays the air
// over them at their own distance before it lays them over the frame.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"

uniform sampler2D gtexture;
uniform sampler2D lightmap;
uniform sampler2D javaLightmap;

#include "/lib/bedrock_light.glsl"

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 viewPosition;

/* RENDERTARGETS: 10,11 */
layout(location = 0) out vec4 weather;
layout(location = 1) out vec4 weatherDistance;

void main() {
    vec4 albedo = texture(gtexture, uv) * tint;
    if (albedo.a <= 0.0) discard;
    vec3 lit = bedrockLight()
        ? weatherLight(decodeGamma(albedo.rgb), surface_block_light(lightLevel(lightCoord.x)))
        : decodeSrgb(albedo.rgb * texture(lightmap, lightCoord).rgb);
    weather = vec4(lit, albedo.a);
    weatherDistance = vec4(length(viewPosition), 0.0, 0.0, albedo.a);
}
