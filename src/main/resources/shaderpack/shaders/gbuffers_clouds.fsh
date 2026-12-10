#version 330 compatibility

// Java's clouds lit as Bedrock's CloudsForwardPBR lights its own while Sun Shadows or PBR lights the
// world: the sky's ambient light, the directional light scattered forward through the cloud's
// thickness (Henyey-Greenstein, g 0.5, dimmed by 0.0625 a block toward the light and faded over 16
// blocks of view thickness), and a Lambert term wrapped by 0.307 on both sides. The cloud layer is
// the 4 block slab from 192.33 up, and a ray's thickness is measured through the slab alone, as
// Java keeps no cells of its clouds a shader can read. Bedrock's image based light is left out.
// Otherwise the clouds keep Java's colour.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/surface.glsl"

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

const float CLOUD_BOTTOM = 192.33;
const float CLOUD_TOP = 196.33;
const float CLOUD_REACH = 16.0;
const float CLOUD_PHASE_G = 0.5;
const float CLOUD_EXTINCTION = 0.0625;
const float CLOUD_WRAP = 0.307;

// Bedrock's `CloudColor`, white at an alpha of 0.9 by day, read from the Bedrock client 1.26.65.1.
// The colour its mesh gives each face is not known and is taken as white.
const vec4 CLOUD_COLOUR = vec4(1.0, 1.0, 1.0, 0.9);

// How far a ray from `from` along `way` runs inside the cloud slab, at most CLOUD_REACH.
float throughSlab(vec3 from, vec3 way) {
    float run = way.y > 1e-4 ? (CLOUD_TOP - from.y) / way.y
        : way.y < -1e-4 ? (CLOUD_BOTTOM - from.y) / way.y : CLOUD_REACH;
    return clamp(run, 0.0, CLOUD_REACH);
}

void main() {
    vec4 java = texture(gtexture, uv) * tint;
    if (java.a < alphaTestRef) discard;
    colour = java;
    if (!partOn(PART_SUN_SHADOWS) && !partOn(PART_PBR)) return;

    vec4 cloud = CLOUD_COLOUR;
    mat3 toWorld = mat3(gbufferModelViewInverse);
    vec3 world = toWorld * viewPosition + gbufferModelViewInverse[3].xyz + cameraPosition;
    vec3 way = normalize(toWorld * viewPosition);
    vec3 light = normalize(toWorld * shadowLightPosition);
    float thickness = throughSlab(world, way);
    float lightDepth = throughSlab(world + way * thickness * 0.5, light);

    const float NO_LIGHT = 0.5 / 16.0;
    vec3 javaSky = decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, 15.5 / 16.0)));
    vec3 fullSky = directionalHue(javaSky, javaSky);
    // The directional light in lux, Java's full sky light standing for SURFACE_SUN_LUX.
    vec3 sun = fullSky * SURFACE_SUN_LUX;
    float g2 = CLOUD_PHASE_G * CLOUD_PHASE_G;
    float spread = 1.0 + g2 + 2.0 * CLOUD_PHASE_G * dot(light, -way);
    float phase = (1.0 - g2) / (4.0 * SURFACE_PI * spread * sqrt(spread));
    vec3 scattered = sun * phase * exp(-lightDepth * CLOUD_EXTINCTION)
        * (1.0 - smoothstep(0.0, CLOUD_REACH, thickness * 0.5));
    float facing = dot(worldNormal, worldNormal) > 1e-6 ? dot(normalize(worldNormal), light) : 0.0;
    float wrapped = (1.0 + CLOUD_WRAP) * (1.0 + CLOUD_WRAP);
    vec3 lambert = sun * cloud.rgb / SURFACE_PI * (max((facing + CLOUD_WRAP) / wrapped, 0.0)
        + max((-facing + CLOUD_WRAP) / wrapped, 0.0) * (1.0 - smoothstep(0.0, CLOUD_REACH, thickness)));
    SurfaceAmbient ambient = SurfaceAmbient(skyIntensity(), ambientFloor(), cameraSky());
    vec3 lit = cloud.rgb * surface_ambient(ambient, fullSky, 1.0, vec3(0.0))
        + (scattered + lambert) * SURFACE_PER_LUX;
    colour = vec4(encodeSrgb(clamp(lit, 0.0, 1.0)), cloud.a);
}
