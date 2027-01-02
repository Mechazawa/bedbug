#version 330 compatibility

// The screen space reflection's march of every pixel, as Bedrock's SSRRayMarch marches each pixel once
// from the G-buffer the water surface overwrote (FINDINGS-RE 33.2): the water surface gbuffers_water
// drew, by its normal turned toward the eye from below, else the surface the deferred pass lit, by its
// mapped normal. Writes the hit's place on screen and the march's confidence, below nothing for a miss
// or for a pixel with nothing to march, which composite1 fills from the pixels above and below.

uniform sampler2D depthtex1;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D colortex3;
uniform sampler2D colortex5;
uniform float viewWidth;
uniform float viewHeight;
uniform float far;
uniform int isEyeInWater;
uniform mat4 gbufferModelView;

#include "/lib/state.glsl"
#include "/lib/view_ray.glsl"
#include "/lib/screen.glsl"
#include "/lib/common.glsl"
#include "/lib/water_biomes.glsl"
#include "/lib/water.glsl"
#include "/lib/reflections.glsl"

in vec2 texcoord;

/* RENDERTARGETS: 14 */
layout(location = 0) out vec4 marched;

void main() {
    marched = vec4(0.0, 0.0, -1.0, 0.0);
    int choice = reflections();
    if (choice != REFLECTIONS_SCREEN_SPACE && choice != REFLECTIONS_RAY_TRACED) return;
    ivec2 texel = ivec2(gl_FragCoord.xy);
    vec2 screen = vec2(viewWidth, viewHeight);
    int stride = isEyeInWater == 1 ? SSR_UNDER_WATER_STRIDE : 1;
    vec4 water = texelFetch(colortex5, texel, 0);
    if (partOn(PART_WATER) && water.a > 0.5) {
        vec3 view = viewPositionAt(texcoord, texture(depthtex0, texcoord).r);
        vec3 normal = mat3(gbufferModelView) * fromOctahedral(water.xy);
        if (isEyeInWater == 1 && dot(normal, view) > 0.0) normal = -normal;
        marched.xyz = screenSpaceReflection(depthtex1, colortex2, view, normal, waterRoughnessOf(water), screen,
            stride);
        return;
    }
    float behindDepth = texture(depthtex1, texcoord).r;
    if (texelFetch(colortex1, texel, 0).a > 0.5 && behindDepth < 1.0 && (partOn(PART_SUN_SHADOWS) || partOn(PART_PBR))) {
        vec4 material = partOn(PART_PBR) ? texelFetch(colortex3, texel, 0)
            : vec4(texelFetch(colortex2, texel, 0).xy, 0.0, 1.0);
        marched.xyz = screenSpaceReflection(depthtex1, colortex2, viewPositionAt(texcoord, behindDepth),
            fromOctahedral(material.xy), material.w, screen, stride);
    }
}
