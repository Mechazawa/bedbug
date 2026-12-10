#version 330 compatibility

// Java's clouds lit as Bedrock's CloudsForwardPBR lights its own (cloud_light.glsl) while Sun Shadows
// or PBR lights the world. A face takes Bedrock's cloud colour and the shade Bedrock's mesh gives it
// in place of Java's vertex colour, which carries Java's own shade, and Bedrock's alpha. The face's
// way is worked out from the screen, so it holds whatever Java hands the vertex. Bedrock's image
// based light is about a fiftieth of an underside and left out. Otherwise the clouds keep Java's colour.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/surface.glsl"
#include "/lib/cloud_light.glsl"

uniform sampler2D gtexture;
uniform sampler2D javaLightmap;
uniform float alphaTestRef;
uniform vec3 shadowLightPosition;
uniform vec3 cameraPosition;
uniform mat4 gbufferModelViewInverse;

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 viewNormal;
in vec3 worldNormal;
in vec3 viewPosition;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

void main() {
    vec4 java = texture(gtexture, uv) * tint;
    if (java.a < alphaTestRef) discard;
    colour = java;
    if (!partOn(PART_SUN_SHADOWS) && !partOn(PART_PBR)) return;

    mat3 toWorld = mat3(gbufferModelViewInverse);
    vec3 player = toWorld * viewPosition + gbufferModelViewInverse[3].xyz;
    vec3 world = player + cameraPosition;
    vec3 way = normalize(toWorld * viewPosition);
    vec3 normal = normalize(cross(dFdx(player), dFdy(player)));
    if (dot(normal, way) > 0.0) normal = -normal;
    vec3 light = normalize(toWorld * shadowLightPosition);
    float thickness = cloudThroughSlab(world, way);
    float lightDepth = cloudThroughSlab(world + way * thickness * 0.5, light);

    const float NO_LIGHT = 0.5 / 16.0;
    vec3 fullSky = directionalHue(decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, 15.5 / 16.0))));
    vec3 face = cloudColour() * cloudShade(normal);
    SurfaceAmbient ambient = SurfaceAmbient(skyIntensity(), ambientFloor(), cameraSky());
    // The directional light in lux, Java's full sky light standing for SURFACE_SUN_LUX.
    vec3 direct = cloudDirect(face, normal, -way, light, fullSky * SURFACE_SUN_LUX, thickness, lightDepth);
    vec3 lit = face * surface_ambient(ambient, fullSky, 1.0, vec3(0.0)) + direct * SURFACE_PER_LUX;
    colour = vec4(encodeGamma(lit), CLOUD_ALPHA);
}
