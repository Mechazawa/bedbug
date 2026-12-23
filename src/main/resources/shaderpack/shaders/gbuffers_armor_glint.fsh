#version 330 compatibility

// The enchantment glint. Bedrock adds the square of the glint to the albedo before the albedo is decoded,
// so the glint is lit as the surface under it is (FINDINGS-RE section 65.7, read from the Bedrock client
// 1.26.65.1). Before 26.3 Java draws the glint as a pass of its own, which Iris draws after the deferred
// pass, so it goes to colortex8, which Java's glint blend squares and adds up, and the composite pass
// lights it with the light the albedo under it took. From 26.3 the surface's own pass adds it
// (gbuffer_fragment.glsl).

uniform sampler2D gtexture;
uniform float alphaTestRef;

in vec2 uv;
in vec4 tint;

/* RENDERTARGETS: 8 */
layout(location = 0) out vec4 glintOut;

void main() {
    vec4 glint = texture(gtexture, uv) * tint;
    if (glint.a < alphaTestRef) discard;
    glintOut = glint;
}
