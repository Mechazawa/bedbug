// The point a pixel's depth shows, from the eye in the view's own frame and before the divide by w.
// `zeroToOne` says the depth reaches clip space as it is, as 26.2 with GL_ARB_clip_control and 26.3 on
// store it; otherwise it reaches clip space as 2d - 1. The Bedbug Vibrant shader pack carries a copy of
// this file.
vec4 viewAt(mat4 inverseProjection, bool zeroToOne, vec2 coordinate, float depth) {
    return inverseProjection * vec4(coordinate * 2.0 - 1.0, zeroToOne ? depth : depth * 2.0 - 1.0, 1.0);
}
