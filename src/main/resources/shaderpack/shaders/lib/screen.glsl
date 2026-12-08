// What a full screen pass reads of the frame the world was drawn into.
uniform sampler2D depthtex0;
uniform mat4 gbufferProjectionInverse;
uniform mat4 gbufferModelViewInverse;

vec3 viewPositionAt(vec2 coord, float depth) {
    vec4 view = gbufferProjectionInverse * vec4(vec3(coord, depth) * 2.0 - 1.0, 1.0);
    return view.xyz / view.w;
}

// Relative to the camera, in world axes.
vec3 playerPositionOf(vec3 view) {
    return mat3(gbufferModelViewInverse) * view + gbufferModelViewInverse[3].xyz;
}
