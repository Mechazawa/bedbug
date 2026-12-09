#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV1;
layout(location = 4) in ivec2 UV2;
layout(location = 5) in vec3 Normal;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec4 overlayColor;
layout(location = 4) out vec2 texCoord0;
layout(location = 5) out vec3 surfacePosition;
layout(location = 6) out vec3 surfaceNormal;
layout(location = 7) out vec3 skyLight;
layout(location = 8) out vec3 blockLight;
layout(location = 9) out vec3 noLight;
layout(location = 10) out vec3 fullSky;
layout(location = 11) out float skyLevel;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color;
    overlayColor = texelFetch(Sampler1, UV1, 0);
    texCoord0 = UV0;
    surfacePosition = Position;
    surfaceNormal = Normal;
    skyLight = sample_lightmap(Sampler2, ivec2(0, UV2.y)).rgb;
    blockLight = sample_lightmap(Sampler2, ivec2(UV2.x, 0)).rgb;
    noLight = sample_lightmap(Sampler2, ivec2(0)).rgb;
    fullSky = sample_lightmap(Sampler2, ivec2(0, 240)).rgb;
    skyLevel = clamp(float(UV2.y) / 240.0, 0.0, 1.0);
}
