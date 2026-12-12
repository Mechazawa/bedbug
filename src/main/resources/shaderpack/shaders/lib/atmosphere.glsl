// The sky VibrantPack writes from slot 64 on, as sky_scattering.glsl's Atmosphere. Needs state.glsl
// and sky_scattering.glsl.

Atmosphere atmosphere() {
    vec4 rows[10];
    for (int row = 0; row < 10; row++) {
        rows[row] = vec4(state(64 + row * 4), state(65 + row * 4), state(66 + row * 4), state(67 + row * 4));
    }
    return Atmosphere(rows[0], rows[1], rows[2], rows[3], rows[4], rows[5], rows[6], rows[7], rows[8], rows[9]);
}

// The sky in a direction of length one as this pack hands it on, sRGB: as the grade reads scene light
// while it reads the frame that way, and as `generic` shows it otherwise.
vec3 skyOf(vec3 direction, Atmosphere sky) {
    return gradeReadsScene() ? skyHandedOn(direction, sky) : skyShown(direction, sky).rgb;
}
