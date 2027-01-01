#version 330 compatibility

// Bedrock's two gap fills of the screen space reflection's march (FINDINGS-RE 33.2), in one pass: a
// miss whose texels straight above and below are both hits becomes their mean, place on screen and
// confidence. The first fill takes a neighbour that missed from the texel two away, the second takes
// the first fill's texels one away, so a gap of up to three rows between two hits is filled. Nothing
// is filled across, and nothing is weighed by roughness or confidence. A march breaks its reflection
// into rows of hits and misses where each row's ray meets the edge of what it reflects in another
// place, as a ray skimming the underside of a block does; the fills close those rows.

uniform sampler2D colortex14;
uniform float viewHeight;

/* RENDERTARGETS: 15 */
layout(location = 0) out vec4 filled;

vec3 marched(ivec2 texel) {
    return texel.y < 0 || texel.y >= int(viewHeight) ? vec3(0.0, 0.0, -1.0) : texelFetch(colortex14, texel, 0).xyz;
}

// A miss with a hit on either side becomes their mean; anything else stays as it is.
vec3 between(vec3 own, vec3 above, vec3 below) {
    return own.z < 0.0 && above.z >= 0.0 && below.z >= 0.0 ? (above + below) * 0.5 : own;
}

// The first fill at `texel`: each neighbour that missed is read from the texel two away.
vec3 firstFill(ivec2 texel) {
    vec3 above = marched(texel + ivec2(0, 1));
    vec3 below = marched(texel - ivec2(0, 1));
    return between(marched(texel), above.z < 0.0 ? marched(texel + ivec2(0, 2)) : above,
        below.z < 0.0 ? marched(texel - ivec2(0, 2)) : below);
}

void main() {
    ivec2 texel = ivec2(gl_FragCoord.xy);
    filled = vec4(between(firstFill(texel), firstFill(texel + ivec2(0, 1)), firstFill(texel - ivec2(0, 1))), 0.0);
}
