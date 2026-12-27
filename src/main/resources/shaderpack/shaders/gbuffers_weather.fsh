#version 330 compatibility

// Rain and snow. Bedrock's weather pass lights them with no facing and no shadow (weatherLight) while
// the deferred pass lights with Bedrock's light (bedrockLight), and they keep Java's colours otherwise.
// Their block light is that at the top of the column a drop falls on, faded with the height of the
// drop's head over it, one value for the whole drop.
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

// How far above this fragment the head of its drop is, in blocks. A drop of Java's is a run of drawn
// texels down the texture, and Java lays 4 blocks of height on the texture's height, v growing
// downward. A run longer than a block counts as a block.
float headAbove() {
    ivec2 size = textureSize(gtexture, 0);
    vec2 texel = fract(uv) * vec2(size);
    ivec2 at = ivec2(texel);
    int rows = 0;
    while (rows < size.y / 4 - 1
        && texelFetch(gtexture, ivec2(at.x, (at.y - rows - 1 + size.y) % size.y), 0).a > 0.0) {
        rows++;
    }
    return (float(rows) + fract(texel.y)) * 4.0 / float(size.y);
}

// The block light Bedrock gives a drop (FINDINGS-RE sections 63.7, 93.1, 115.6 and 117.9): the warm
// curve of the level at the top of its column as the map quantises it (ColumnLight), whole while the
// drop's head is up to half a block over it and gone 10.2 blocks above that.
vec3 columnBlockLight() {
    vec3 local = mat3(gbufferModelViewInverse) * viewPosition + gbufferModelViewInverse[3].xyz
        + cameraPositionFract;
    ivec3 block = cameraPositionInt + ivec3(floor(local));
    uvec4 column = uvec4(round(texelFetch(weatherColumns, block.xz & 63, 0) * 255.0));
    int top = int(column.r | ((column.g & 15u) << 8u)) - 2048;
    float above = float(cameraPositionInt.y - top) + local.y + headAbove() - 0.5;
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
