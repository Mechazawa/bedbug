#version 330 compatibility

// Rain and snow. Bedrock's weather pass lights them with no facing and no shadow (weatherLight) while
// the deferred pass lights with Bedrock's light (bedrockLight), and they keep Java's colours otherwise.
// Their block light is that at the top of the column a drop falls on, faded with the height over it.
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
// WeatherColumns' image.
uniform sampler2D weatherColumns;
uniform mat4 gbufferModelViewInverse;
uniform ivec3 cameraPositionInt;
uniform vec3 cameraPositionFract;

#include "/lib/bedrock_light.glsl"

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 viewPosition;

// The block light Bedrock gives this fragment of a drop (FINDINGS-RE sections 63.7, 93.1 and 115.6):
// the warm curve of the level at the top of its column as the map quantises it (ColumnLight), whole up
// to half a block over it and gone 10.2 blocks above that.
vec3 columnBlockLight() {
    vec3 local = mat3(gbufferModelViewInverse) * viewPosition + gbufferModelViewInverse[3].xyz
        + cameraPositionFract;
    ivec3 block = cameraPositionInt + ivec3(floor(local));
    uvec4 column = uvec4(round(texelFetch(weatherColumns, block.xz & 63, 0) * 255.0));
    int top = int(column.r | ((column.g & 15u) << 8u)) - 2048;
    float above = float(cameraPositionInt.y - top) + local.y - 0.5;
    vec3 shares = vec3(column.a & 15u, column.a >> 4u, column.g >> 4u);
    vec3 light = 0.4 / 63.0 * float(column.b) * shares;
    return light * (1.0 - clamp(above * 25.0 / 255.0, 0.0, 1.0));
}

/* RENDERTARGETS: 10,11 */
layout(location = 0) out vec4 weather;
layout(location = 1) out vec4 weatherDistance;

void main() {
    vec4 albedo = texture(gtexture, uv) * tint;
    if (albedo.a <= 0.0) discard;
    vec3 lit = bedrockLight()
        ? weatherLight(decodeGamma(albedo.rgb), columnBlockLight())
        : decodeSrgb(albedo.rgb * texture(lightmap, lightCoord).rgb);
    weather = vec4(lit, albedo.a);
    weatherDistance = vec4(length(viewPosition), 0.0, 0.0, albedo.a);
}
