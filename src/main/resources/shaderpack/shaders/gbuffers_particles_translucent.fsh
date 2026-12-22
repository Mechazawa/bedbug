#version 330 compatibility

// Blended particles, which Iris draws over a frame the deferred pass already lit. Bedrock's forward
// particle pass gives a blended particle no normal, so the sun and the moon reach none of it: it takes
// Bedrock's ambient light and the glow its texture set states, nothing else (FINDINGS-RE sections 70.5
// to 70.7, read from the Bedrock client 1.26.65.1). Without Bedrock's light it keeps Java's colours.
// Like the translucent blocks (gbuffers_water) it is written apart from the frame with the eye out of
// water, into colortex12 and colortex13, for the composite pass to fog and lay over the frame at its
// own distance.

#include "/lib/state.glsl"
#include "/lib/transfer.glsl"
#include "/lib/common.glsl"
#include "/lib/surface.glsl"

uniform sampler2D gtexture;
uniform sampler2D javaLightmap;
uniform sampler2D lightmap;
uniform sampler2D specular;
uniform float alphaTestRef;
uniform int isEyeInWater;

#include "/lib/bedrock_light.glsl"

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 viewPosition;

/* RENDERTARGETS: 0,12,13 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 translucent;
layout(location = 2) out vec4 translucentDistance;

// The light `lit`, linear, at `alpha`: into the translucent layer with the eye out of water, else
// blended into the frame.
void layOn(vec3 lit, float alpha) {
    if (isEyeInWater != 0) {
        colour = vec4(encodeSrgb(lit), alpha);
        return;
    }
    colour = vec4(0.0);
    translucent = vec4(lit, alpha);
    translucentDistance = vec4(length(viewPosition), 0.0, 0.0, alpha);
}

void main() {
    vec4 albedo = texture(gtexture, uv) * tint;
    if (albedo.a < alphaTestRef) discard;
    translucent = vec4(0.0);
    translucentDistance = vec4(0.0);
    if (!bedrockLight()) {
        layOn(decodeSrgb(albedo.rgb * texture(lightmap, lightCoord).rgb), albedo.a);
        return;
    }
    // `_s` alpha as gbuffer_fragment.glsl reads it: 255 is no emission.
    float emission = texture(specular, uv).a;
    float emissive = emission * 255.0 >= 254.5 ? 0.0 : emission;
    vec3 linearAlbedo = decodeGamma(albedo.rgb);
    vec3 lit = linearAlbedo * bedrockAmbient(lightCoord)
        + surface_emission(linearAlbedo, emissive, emissiveDesaturation());
    layOn(max(lit, 0.0), albedo.a);
}
