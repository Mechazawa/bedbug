#version 330 compatibility

// The enchantment glint. Bedrock adds the glint to the albedo before the albedo is decoded, so it is lit
// as the surface under it is (FINDINGS-RE section 65.7, read from the Bedrock client 1.26.65.1): the
// glint is written to colortex1 as well as to the colour, and the deferred pass lights it with the rest
// of the albedo. Java's glint blend adds the square of what is written, which is the square Bedrock
// takes of the glint.

uniform sampler2D gtexture;
uniform float alphaTestRef;

in vec2 uv;
in vec4 tint;

/* RENDERTARGETS: 0,1 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 albedoOut;

void main() {
    vec4 glint = texture(gtexture, uv) * tint;
    if (glint.a < alphaTestRef) discard;
    colour = glint;
    albedoOut = glint;
}
