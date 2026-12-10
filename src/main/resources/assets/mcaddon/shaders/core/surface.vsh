#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>
#moj_import <minecraft:sample_lightmap.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform sampler2D Sampler1;
uniform sampler2D Sampler2;

out float sphericalVertexDistance;
out float cylindricalVertexDistance;
out vec4 vertexColor;
out vec4 overlayColor;
out vec2 texCoord0;
out vec3 surfacePosition;
out vec3 surfaceNormal;
out vec3 skyLight;
out vec3 blockLight;
out vec3 noLight;
out vec3 fullSky;
out float skyLevel;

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
