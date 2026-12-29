// The light a translucent program hands on, shared by gbuffers_water and gbuffers_particles_translucent.
// Needs transfer.glsl, `isEyeInWater` and the program's outputs `colour`, `translucent` and
// `translucentDistance` (colortex0, 12 and 13).

// The light `lit`, linear, at `alpha` and `distance` blocks from the eye: into the translucent layer
// with the eye out of water, else blended into the frame.
void layOn(vec3 lit, float alpha, float distance) {
    if (isEyeInWater != 0) {
        colour = vec4(encodeSrgb(lit), alpha);
        return;
    }
    colour = vec4(0.0);
    translucent = vec4(lit, alpha);
    translucentDistance = vec4(distance, 0.0, 0.0, alpha);
}
