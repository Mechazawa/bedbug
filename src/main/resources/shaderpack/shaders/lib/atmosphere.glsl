// The sky VibrantPack writes into SLOT_SKY, as sky_scattering.glsl's Atmosphere. Needs state.glsl
// and sky_scattering.glsl.

Atmosphere atmosphere() {
    vec4 rows[10];
    for (int row = 0; row < 10; row++) {
        int at = SLOT_SKY + row * 4;
        rows[row] = vec4(state(at), state(at + 1), state(at + 2), state(at + 3));
    }
    return Atmosphere(rows[0], rows[1], rows[2], rows[3], rows[4], rows[5], rows[6], rows[7], rows[8], rows[9]);
}

// Light of the sky in Bedrock's scene units, before the exposure, as this pack hands the sky on, sRGB:
// as the grade reads scene light while it reads the frame that way, and as `generic` shows it otherwise.
vec3 skyLightOf(vec3 light, Atmosphere sky) {
    vec3 exposed = light * sky.zenith.w;
    return encodeSrgb(gradeReadsScene() ? genericHandedOn(exposed, sky.curve, sky.curveSaturation.x)
        : genericCurve(exposed, sky.curve, sky.curveSaturation.x));
}

// The sky in a direction of length one as this pack hands it on.
vec3 skyOf(vec3 direction, Atmosphere sky) {
    return skyLightOf(skyRadiance(direction, sky), sky);
}

// Bedrock's End sky in a direction of length one, in its scene units before the exposure, read from the
// Bedrock client 1.26.65.1: the sky term lit by the End flash in place of the sun (skyRadiance), held
// at no less than the zenith colour mixed toward the horizon colour by the rayleigh term's height, all
// times the End sky texture's texel in linear light. Bedrock fogs that toward this light by the fog
// share of the cube's faces, which lie past any fog's end, so the fog share is whole.
vec3 endSkyRadiance(vec3 direction, Atmosphere sky, vec3 texel) {
    float height = 1.0 - skyBlend(sky.stops.x - sky.stops.w, sky.stops.y, direction.y);
    vec3 base = mix(sky.zenith.rgb, sky.horizon.rgb, height * height * height);
    return max(base, skyRadiance(direction, sky)) * texel;
}

