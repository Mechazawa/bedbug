// The sky probe, as Bedrock draws its own (FINDINGS-RE sections 67 and 92.1): the sky, then the sun and
// the moon, then the stars, then the clouds over them, none of these but the sky on the downward face.
// prepare.fsh blurs it once a frame as Bedrock's SpecularConvolution blurs its levels: PROBE_LEVELS
// octahedral maps of PROBE_SIZE texels a side in a row in colortex7, level k at a lookup of
// k / (PROBE_LEVELS - 1), each blurred with the Reflections quality's samples. A surface sharp enough to
// read the probe unblurred reads it whole (skyProbe).
//
// Needs state.glsl, transfer.glsl, surface.glsl, common.glsl, sky_scattering.glsl, atmosphere.glsl,
// sky_reflection.glsl, cloud_cells.glsl, cloud_light.glsl, cloud_face.glsl and bedrock_light.glsl first,
// and the pass's `skyColor`, `fogColor`, `far`, `cameraPosition`, `sunPosition`, `moonPosition`,
// `shadowLightPosition` and `gbufferModelViewInverse`.

uniform sampler2D probeStars;
uniform sampler2D probeMoon;

const int PROBE_SIZE = 32;
const int PROBE_LEVELS = 5;
const int MOON_TILE = 32;
// The most cells of the cloud grid a ray is walked through.
const int CLOUD_WALK = 64;

// What the probe is drawn from this frame: Java's sky colours and render distance, the sky rows, the
// camera's place, the ways to the sun and the moon where Java draws them, and the way to the sun or the
// moon, whichever lights the world, with its light in lux, which lights the clouds.
struct ProbeView {
    vec3 sky;
    vec3 fog;
    float reach;
    Atmosphere atmosphere;
    vec3 camera;
    vec3 sun;
    vec3 moon;
    vec3 light;
    vec3 lightLux;
};

ProbeView probeView() {
    mat3 toWorld = mat3(gbufferModelViewInverse);
    return ProbeView(skyColor, fogColor, far, atmosphere(), cameraPosition, normalize(toWorld * sunPosition),
        normalize(toWorld * moonPosition), normalize(toWorld * shadowLightPosition),
        skyLightAt(15.5 / 16.0) * SURFACE_SUN_LUX);
}

// The angle Java turns its stars by in radians, their mean light over the sphere, and the moon tile's
// mean texel in linear light (ProbeSky).
float starAngle() {
    return state(SLOT_PROBE_SKY);
}

float starMeanLight() {
    return state(SLOT_PROBE_SKY + 1);
}

vec3 moonTileMean() {
    return stateVec3(SLOT_PROBE_SKY + 2);
}

// `direction` in the frame Java lays its stars out in: Java turns them by -90 degrees about Y and then
// by its star angle about X, so this turns them back.
vec3 inStarFrame(vec3 direction) {
    vec3 turned = vec3(direction.z, direction.y, -direction.x);
    float c = cos(starAngle());
    float s = sin(starAngle());
    return vec3(turned.x, turned.y * c + turned.z * s, -turned.y * s + turned.z * c);
}

// The stars' light toward `direction`, read from StarMap's texel with no blur, as Bedrock draws its
// probe's stars: their alpha times StarsColor, which starsColour() is, times the face's fade with
// no floor (FINDINGS-RE section 92.1), in the probe's units.
vec3 probeStarLight(vec3 direction, Atmosphere atmosphere) {
    ivec2 size = textureSize(probeStars, 0);
    ivec2 texel = clamp(ivec2(octahedral(inStarFrame(direction)) * vec2(size)), ivec2(0), size - 1);
    vec2 bytes = round(texelFetch(probeStars, texel, 0).rg * 255.0);
    float light = (bytes.r * 256.0 + bytes.g) / 65535.0;
    return vec3(light * starsColour() * SURFACE_PER_LUX * probeBodyFade(direction) * atmosphere.horizon.w);
}

// The same blurred over the sphere: their mean light.
vec3 probeStarMean(vec3 direction, Atmosphere atmosphere) {
    return vec3(starMeanLight() * starsColour() * SURFACE_PER_LUX * probeBodyFade(direction)
        * atmosphere.horizon.w);
}

// What the moon's decoded texel is multiplied by, read from the Bedrock client 1.26.65.1: the moon's
// colour and lux with none of the emissive multiplier the frame's moon takes, so against its sky the
// probe's moon stands (1 + 10) times dimmer than the frame's.
vec3 probeMoonScale(Atmosphere atmosphere) {
    return atmosphere.moonColour.rgb * atmosphere.moonDirection.w * SURFACE_PER_LUX * atmosphere.horizon.w;
}

// The moon toward `direction`: the texel of tonight's tile, point sampled, the whole tile, halo
// included, laid over a quad of MOON_TILE_HALF_WIDTH as Java lays its moon's sprite, each axis of the
// texture running against a side of the quad (SkyRenderer.buildMoonPhases).
vec3 probeMoonLight(vec3 direction, vec3 moon, Atmosphere atmosphere) {
    vec2 onTile = onBodyQuad(direction, moon, MOON_TILE_HALF_WIDTH);
    if (any(greaterThan(abs(onTile), vec2(1.0)))) return vec3(0.0);
    ivec2 texel = clamp(ivec2(floor((1.0 - onTile) * 0.5 * float(MOON_TILE))), ivec2(0), ivec2(MOON_TILE - 1));
    return decodeGamma(texelFetch(probeMoon, texel, 0).rgb) * probeMoonScale(atmosphere) * probeBodyFade(direction);
}

// The cloud the ray from the camera along `direction` meets first, within the reach of Java's clouds:
// rgb its light, a 1 where one is met. Bedrock draws its clouds into the probe at the light the frame
// gives them, over whatever the probe held, with no face fade (FINDINGS-RE section 92.1), fogged toward
// the sky as the frame fogs them from 0.9 of their reach. Decided here: the ray walks the cells of
// Java's cloud texture on Bedrock's grid (cloud_cells.glsl) through the slab, so the probe holds the
// clouds Java draws, and a face the walk enters is lit as gbuffers_clouds lights it (cloudFaceLight).
vec4 probeCloud(vec3 direction, ProbeView view) {
    if (!cloudsDrawn() || onProbeDownFace(direction)) return vec4(0.0);
    float bottom = cloudBottom();
    float top = bottom + CLOUD_THICKNESS;
    vec3 eye = view.camera;
    float enter;
    float leave;
    vec3 normal;
    if (direction.y > 1e-4) {
        enter = (bottom - eye.y) / direction.y;
        leave = (top - eye.y) / direction.y;
        normal = vec3(0.0, -1.0, 0.0);
    } else if (direction.y < -1e-4) {
        enter = (top - eye.y) / direction.y;
        leave = (bottom - eye.y) / direction.y;
        normal = vec3(0.0, 1.0, 0.0);
    } else {
        if (eye.y < bottom || eye.y > top) return vec4(0.0);
        enter = 0.0;
        leave = 1e9;
        normal = vec3(0.0, 1.0, 0.0);
    }
    float across = length(direction.xz);
    if (across > 1e-5) leave = min(leave, cloudReach() / across);
    enter = max(enter, 0.0);
    if (leave <= enter) return vec4(0.0);

    ivec2 size = textureSize(cloudCells, 0);
    vec2 grid = cloudGrid((eye + direction * enter).xz);
    ivec2 cell = ivec2(floor(grid));
    ivec2 stepping = ivec2(sign(direction.xz));
    vec2 perCell = CLOUD_CELL / max(abs(direction.xz), vec2(1e-6));
    vec2 next = vec2(1e9);
    if (stepping.x != 0) next.x = enter + (float(cell.x + max(stepping.x, 0)) - grid.x) * CLOUD_CELL / direction.x;
    if (stepping.y != 0) next.y = enter + (float(cell.y + max(stepping.y, 0)) - grid.y) * CLOUD_CELL / direction.z;
    float at = enter;
    bool met = cloudCellAt(cell, size) > 0.5;
    for (int i = 0; i < CLOUD_WALK && !met; i++) {
        if (next.x < next.y) {
            at = next.x;
            next.x += perCell.x;
            cell.x += stepping.x;
            normal = vec3(-float(stepping.x), 0.0, 0.0);
        } else {
            at = next.y;
            next.y += perCell.y;
            cell.y += stepping.y;
            normal = vec3(0.0, 0.0, -float(stepping.y));
        }
        if (at >= leave) return vec4(0.0);
        met = cloudCellAt(cell, size) > 0.5;
    }
    if (!met) return vec4(0.0);
    vec3 lit = cloudFaceLight(eye + direction * at, direction, normal, view.light, view.lightLux);
    float fog = clamp(at / cloudFogReach() - 0.9, 0.0, 1.0);
    return vec4(mix(lit, probeSkyUnfaded(direction, view.sky, view.fog, view.reach, view.atmosphere), fog), 1.0);
}

// The probe toward `direction` with the stars blurred to their mean, as a sample of the convolution sees
// it, the clouds over them.
vec3 probeBackdrop(vec3 direction, ProbeView view) {
    vec4 cloud = probeCloud(direction, view);
    if (cloud.a > 0.0) return cloud.rgb;
    return probeSky(direction, view.sky, view.fog, view.reach, view.atmosphere)
        + probeStarMean(direction, view.atmosphere);
}

// The probe toward `direction` unblurred, as a mirror sees it.
vec3 skyProbe(vec3 direction, ProbeView view) {
    vec4 cloud = probeCloud(direction, view);
    if (cloud.a > 0.0) return cloud.rgb;
    vec3 probe = probeSky(direction, view.sky, view.fog, view.reach, view.atmosphere);
    if (view.atmosphere.horizon.w <= 0.0) return probe;
    int sunRingAt = probeBodyRing(direction, view.sun);
    if (sunRingAt >= 0) {
        probe += probeSunLight(view.atmosphere, decodeGamma(sunRing(sunRingAt))) * probeBodyFade(direction);
    }
    return probe + probeMoonLight(direction, view.moon, view.atmosphere) + probeStarLight(direction, view.atmosphere);
}

// The sun and the moon in the probe blurred at `alpha`, each by the lobe at its middle (probeBodyLobe):
// the sun's core and the moon's whole tile at their mean texel.
vec3 probeBodies(vec3 reflected, float alpha, float meanFacing, ProbeView view) {
    Atmosphere atmosphere = view.atmosphere;
    if (atmosphere.horizon.w <= 0.0) return vec3(0.0);
    vec3 sunMean = (28.0 * decodeGamma(sunRing(0)) + 20.0 * decodeGamma(sunRing(1))
        + 16.0 * decodeGamma(sunRing(2))) / 64.0;
    vec3 sun = probeSunLight(atmosphere, sunMean) * probeBodyFade(view.sun);
    vec3 moon = moonTileMean() * probeMoonScale(atmosphere) * probeBodyFade(view.moon);
    return probeBodyLobe(reflected, view.sun, sun, BODY_SOLID_ANGLE, alpha, meanFacing)
        + probeBodyLobe(reflected, view.moon, moon, MOON_TILE_SOLID_ANGLE, alpha, meanFacing);
}

// The GGX alpha a probe texel's own width stands for, which the sharpest stored level blurs the sun and
// the moon by, so each reaches the texels round it as well as the texel centre it covers.
const float PROBE_TEXEL_ALPHA = 0.06;

// The probe toward `reflected` blurred by GGX with `samples` samples, as Bedrock's convolution blurs
// the level a lookup of `lookup` reads. The sun and the moon are too small for the samples to find, so
// they are blurred by the lobe itself (probeBodies), and the stars to their mean.
vec3 convolvedSky(vec3 reflected, float lookup, ProbeView view, int samples) {
    if (lookup < 0.02) {
        return probeBackdrop(reflected, view) + probeBodies(reflected, PROBE_TEXEL_ALPHA, 1.0, view);
    }
    float alpha = lookup * lookup;
    vec3 sum = vec3(0.0);
    float weights = 0.0;
    for (int i = 0; i < samples; i++) {
        vec3 halfway = ggxHalfway(i, samples, alpha, reflected);
        vec3 toward = normalize(2.0 * dot(reflected, halfway) * halfway - reflected);
        float facing = max(dot(reflected, toward), 0.0);
        sum += probeBackdrop(toward, view) * facing;
        weights += facing;
    }
    return sum / max(weights, 0.001)
        + probeBodies(reflected, max(alpha, PROBE_TEXEL_ALPHA), weights / float(samples), view);
}

vec3 probeLevel(sampler2D probe, vec3 direction, int level) {
    vec2 within = clamp(octahedral(direction) * float(PROBE_SIZE), vec2(0.5), vec2(float(PROBE_SIZE) - 0.5));
    return texture(probe, (within + vec2(float(level * PROBE_SIZE), 0.0))
        / vec2(float(PROBE_SIZE * PROBE_LEVELS), float(PROBE_SIZE))).rgb;
}

// The blurred probe toward `reflected` at `roughness`, between the two levels its lookup lies on.
// A surface sharp enough to read the probe unblurred reads it whole.
vec3 storedSky(sampler2D probe, vec3 reflected, float roughness, ProbeView view) {
    float lookup = probeLookup(roughness);
    if (lookup < 0.02) return skyProbe(reflected, view);
    float level = lookup * float(PROBE_LEVELS - 1);
    int below = int(floor(level));
    int above = min(below + 1, PROBE_LEVELS - 1);
    return mix(probeLevel(probe, reflected, below), probeLevel(probe, reflected, above), level - float(below));
}
