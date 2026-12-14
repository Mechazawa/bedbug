#version 330 compatibility

// Blended particles, which Iris draws over a frame the deferred pass already lit. Bedrock's forward
// particle pass gives a blended particle no normal, so the sun and the moon reach none of it: it takes
// Bedrock's ambient light and the glow its texture set states, nothing else (FINDINGS-RE sections 70.5
// to 70.7, read from the Bedrock client 1.26.65.1). Without Bedrock's light it keeps Java's colours.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/common.glsl"
#include "/lib/surface.glsl"

uniform sampler2D gtexture;
uniform sampler2D javaLightmap;
uniform sampler2D lightmap;
uniform sampler2D specular;
uniform float alphaTestRef;

#include "/lib/bedrock_light.glsl"

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;

/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;

void main() {
    vec4 albedo = texture(gtexture, uv) * tint;
    if (albedo.a < alphaTestRef) discard;
    if (!bedrockLight()) {
        colour = vec4(albedo.rgb * texture(lightmap, lightCoord).rgb, albedo.a);
        return;
    }
    // `_s` alpha as gbuffer_fragment.glsl reads it: 255 is no emission.
    float emission = texture(specular, uv).a;
    float emissive = emission * 255.0 >= 254.5 ? 0.0 : emission;
    vec3 linearAlbedo = decodeGamma(albedo.rgb);
    vec3 lit = linearAlbedo * bedrockAmbient(lightCoord)
        + surface_emission(linearAlbedo, emissive, emissiveDesaturation());
    colour = vec4(encodeSrgb(max(lit, 0.0)), albedo.a);
}
