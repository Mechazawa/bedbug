#version 330 compatibility

// The cracks of a block being mined. Iris draws them after the deferred pass, over a frame already lit,
// so they go to colortex9 and the composite pass multiplies the lit scene by them. As Bedrock's crack
// pass (FINDINGS-RE 84.1), the texel is taken as stored, with no vertex colour, and one under half
// alpha is dropped. Its distance goes in alpha: the composite pass leaves a translucent block out where
// the crack lies on it, as Bedrock's crack writes its depth before the translucent blocks are drawn.

uniform sampler2D gtexture;

in vec2 uv;
in vec3 viewPosition;

/* RENDERTARGETS: 9 */
layout(location = 0) out vec4 crackOut;

void main() {
    vec4 crack = texture(gtexture, uv);
    if (crack.a < 0.5) discard;
    crackOut = vec4(crack.rgb, length(viewPosition));
}
