#version 330 compatibility

// Java's clouds lit as Bedrock's CloudsForwardPBR lights its own (cloud_light.glsl) while Sun Shadows
// or PBR lights the world. A face takes Bedrock's cloud colour and the shade Bedrock's mesh gives it
// in place of Java's vertex colour, which carries Java's own shade, and an alpha of one, as Bedrock
// draws its clouds with blending off, so a lit cloud hides the sky behind it whole. The face's
// way is worked out from the screen, so it holds whatever Java hands the vertex. Bedrock's image
// based light is about a fiftieth of an underside and left out. The light is not held to one, so the
// composite pass hands a bright underside to the grade at its own lux. colortex1's alpha marks the
// pixel a cloud and its red holds the share the composite pass fogs it by. Otherwise the clouds keep
// Java's colour. Java draws the clouds after the translucent terrain, so a cloud also clears the water
// surface gbuffers_water left in colortex5 behind it, or the composite pass draws that water over it,
// and the translucent blocks and particles behind it in colortex12 and colortex13.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/surface.glsl"
#include "/lib/common.glsl"
#include "/lib/cloud_light.glsl"

uniform sampler2D gtexture;
uniform sampler2D javaLightmap;
uniform float alphaTestRef;
uniform vec3 shadowLightPosition;
uniform vec3 cameraPosition;
uniform mat4 gbufferModelViewInverse;

#include "/lib/bedrock_light.glsl"

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 viewNormal;
in vec3 worldNormal;
in vec3 viewPosition;

/* RENDERTARGETS: 0,1,5,12,13 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 mark;
layout(location = 2) out vec4 waterSurfaceOut;
layout(location = 3) out vec4 translucent;
layout(location = 4) out vec4 translucentDistance;

void main() {
    vec4 java = texture(gtexture, uv) * tint;
    if (java.a < alphaTestRef) discard;
    colour = java;
    mark = vec4(0.0);
    waterSurfaceOut = vec4(0.0);
    translucent = vec4(0.0);
    translucentDistance = vec4(0.0);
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

    vec3 fullSky = skyLightAt(15.5 / 16.0);
    vec3 face = cloudColour() * cloudShade(normal);
    SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
    // The directional light in lux, Java's full sky light standing for SURFACE_SUN_LUX.
    vec3 direct = cloudDirect(face, normal, -way, light, fullSky * SURFACE_SUN_LUX, thickness, lightDepth);
    vec3 lit = face * surface_ambient(ambient, 1.0, vec3(0.0)) + direct * SURFACE_PER_LUX;
    colour = vec4(encodeSrgb(max(lit, 0.0)), 1.0);
    // Bedrock fogs a cloud from 0.9 of its reach, 960 blocks in clear weather, over one more reach.
    float fog = clamp(length(viewPosition) / cloudFogReach() - 0.9, 0.0, 1.0);
    mark = vec4(fog, 0.0, 0.0, CLOUD_MARK);
}
