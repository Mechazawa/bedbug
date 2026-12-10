#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <mcaddon:transfer.glsl>
#include <mcaddon:surface.glsl>
#include <mcaddon:sky_reflection.glsl>

uniform sampler2D Sampler0;
uniform sampler2D NormalSampler;
uniform sampler2D MerSampler;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec4 overlayColor;
layout(location = 4) in vec2 texCoord0;
layout(location = 5) in vec3 surfacePosition;
layout(location = 6) in vec3 surfaceNormal;
layout(location = 7) in vec3 skyLight;
layout(location = 8) in vec3 blockLight;
layout(location = 9) in vec3 noLight;
layout(location = 10) in vec3 fullSky;
layout(location = 11) in float skyLevel;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(Sampler0, texCoord0);
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    color *= vertexColor * ColorModulator;
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);

    vec3 face = normalize(gl_FrontFacing ? surfaceNormal : -surfaceNormal);
    vec3 normal = surface_to_world(surface_normal(NormalSampler, texCoord0), face, surfacePosition, texCoord0);
    // SurfaceShading hands the direction of the light over in the first column of the texture matrix,
    // the emissive desaturation in its fourth component, Java's sky colour and the camera's eased sky
    // light in the second column, the ambient floor in the third and the sky intensity in the fourth.
    vec3 light = normalize(TextureMat[0].xyz);
    // The block light stands in for the lights near the entity, so the light Java's map holds where no
    // light reaches, which a lighting file's ambient colour sets, is taken out of it.
    vec3 block = max(decodeGamma(blockLight) - decodeGamma(noLight), 0.0);
    vec3 view = normalize(-surfacePosition);
    vec3 mer = texture(MerSampler, texCoord0).rgb;
    float roughness = max(mer.b, SURFACE_MIN_ROUGHNESS);
    vec3 skyReflected = prefilteredSky(reflect(-view, normal), roughness, TextureMat[1].xyz, FogColor.rgb,
        FogRenderDistanceEnd) * skyReflectionWeight(skyLevel);
    SurfaceAmbient ambient = SurfaceAmbient(TextureMat[3].x, TextureMat[2], TextureMat[1].w);
    vec3 lit = surface_light(decodeGamma(color.rgb), normal, view, light, mer, decodeGamma(skyLight),
        decodeGamma(fullSky), skyLevel, block, ambient, skyReflected,
        splitSum(max(dot(normal, view), 0.0), roughness), 1.0, TextureMat[0].w);
    // The texture is decoded as Bedrock decodes one, and the light is written as Java's sRGB frame.
    color.rgb = encodeSrgb(clamp(lit, 0.0, 1.0));

    fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
