#version 330 compatibility

// The cracks of a block being mined. Iris draws them after the deferred pass, over a frame already lit,
// so they go to colortex9 and the composite pass darkens the albedo by twice their grey, which is what
// Java's crumbling blend multiplies a target by.

uniform sampler2D gtexture;
uniform float alphaTestRef;

in vec2 uv;
in vec4 tint;

/* RENDERTARGETS: 9 */
layout(location = 0) out vec4 crackOut;

void main() {
    vec4 crack = texture(gtexture, uv) * tint;
    if (crack.a < alphaTestRef) discard;
    crackOut = vec4(crack.rgb, 1.0);
}
