// The sky probe, blurred once a frame by prepare.fsh as Bedrock's SpecularConvolution blurs its
// levels: PROBE_LEVELS octahedral maps of PROBE_SIZE texels a side in a row in colortex7, level k at
// a lookup of k / (PROBE_LEVELS - 1), each blurred with the Reflections quality's samples. Needs
// common.glsl and sky_reflection.glsl.

const int PROBE_SIZE = 32;
const int PROBE_LEVELS = 5;

vec3 probeLevel(sampler2D probe, vec3 direction, int level) {
    vec2 within = clamp(octahedral(direction) * float(PROBE_SIZE), vec2(0.5), vec2(float(PROBE_SIZE) - 0.5));
    return texture(probe, (within + vec2(float(level * PROBE_SIZE), 0.0))
        / vec2(float(PROBE_SIZE * PROBE_LEVELS), float(PROBE_SIZE))).rgb;
}

// The blurred probe toward `reflected` at `roughness`, between the two levels its lookup lies on.
// A surface sharp enough to read the probe unblurred reads the sky itself.
vec3 storedSky(sampler2D probe, vec3 reflected, float roughness, vec3 sky, vec3 fog, float reach,
    Atmosphere atmosphere) {
    float lookup = probeLookup(roughness);
    if (lookup < 0.02) return skyProbe(reflected, sky, fog, reach, atmosphere);
    float level = lookup * float(PROBE_LEVELS - 1);
    int below = int(floor(level));
    int above = min(below + 1, PROBE_LEVELS - 1);
    return mix(probeLevel(probe, reflected, below), probeLevel(probe, reflected, above), level - float(below));
}
