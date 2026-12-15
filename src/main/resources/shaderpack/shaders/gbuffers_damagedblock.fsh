#version 330 compatibility

// The cracks of a block being mined. Iris draws them after the deferred pass, over a frame already lit,
// so they go to colortex9 and the composite pass multiplies the lit scene by them. As Bedrock's crack
// pass (FINDINGS-RE 84.1), the texel is taken as stored, with no vertex colour, and one under half
// alpha is dropped.

uniform sampler2D gtexture;

in vec2 uv;

/* RENDERTARGETS: 9 */
layout(location = 0) out vec4 crackOut;

void main() {
    vec4 crack = texture(gtexture, uv);
    if (crack.a < 0.5) discard;
    crackOut = vec4(crack.rgb, 1.0);
}
