#version 330 compatibility

// Translucent terrain. Water, while the player has Water on and a pack states the water of its place, leaves the
// colour behind it alone and writes its surface for the composite pass, which draws the water the
// way Bedrock's water passes do: the normal its waves give it and its sky light. Everything else is
// drawn in Java's colours.

#include "/lib/state.glsl"
#include "/lib/water_biomes.glsl"
#include "/lib/water.glsl"
#include "/lib/common.glsl"

/*
const int colortex5Format = RGBA16;
const vec4 colortex5ClearColor = vec4(0.0, 0.0, 0.0, 0.0);
*/

uniform sampler2D gtexture;
uniform sampler2D lightmap;
uniform float alphaTestRef;
uniform vec3 cameraPosition;
uniform float frameTimeCounter;

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 worldNormal;
in vec3 playerPosition;
flat in int water;

/* RENDERTARGETS: 0,5 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 surfaceOut;

void main() {
    vec4 albedo = texture(gtexture, uv) * tint;
    WaterHere here;
    if (water == 0 || !partOn(PART_WATER) || !waterAt(cameraPosition + playerPosition, here)) {
        if (albedo.a < alphaTestRef) discard;
        colour = vec4(albedo.rgb * texture(lightmap, lightCoord).rgb * javaShade(normalize(worldNormal)), albedo.a);
        surfaceOut = vec4(0.0);
        return;
    }

    vec3 face = normalize(worldNormal);
    Waves settings = waves();
    vec3 normal = settings.enabled ? waveNormal(cameraPosition + playerPosition, face, frameTimeCounter, settings)
        : face;
    colour = vec4(0.0);
    surfaceOut = vec4(octahedral(normal), lightCoord.y, 1.0);
}
