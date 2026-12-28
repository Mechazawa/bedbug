// The light the water scatters toward the eye, as Bedrock's PopulateVolume lights each cell of its
// volume and its VolumeScattering walks a ray through the cells: per unit of the volume's extinction,
// albedo (sun phase visibility + ambient). The ambient light is the sky's from all around at the
// camera's sky level, in Bedrock's sky ambient colour of the moment (SurfaceLight.Ambient.scattered). The sun reaches
// a place the includer's WATER_SUN_VISIBILITY(place, eyeOffset) lets it reach; waterSunTrace is the
// one without a shadow map.
// A place is a position in the world in blocks. WaterLight's image holds the blocks of the 80 a side
// from state.glsl's waterLightCorner(); a block outside them is not known.
// Needs volume.glsl and state.glsl.

const int WATER_LIGHT_SIDE = 80; // WaterLight.SIDE
const int WATER_LIGHT_TILES = 9; // WaterLight.TILES
const int WATER_LIGHT_STEPS = 32;
const int WATER_SUN_CELLS = 32;
// Bedrock's water_extinction_distance_shift, which its deferred lighting configuration sets to 0.
const float WATER_EXTINCTION_SHIFT = 0.0;

// What lies `distance` blocks behind water of this extinction keeps of its light, per channel, seen
// through a water surface: Bedrock's WaterExtinction pass.
vec3 waterTransmitted(vec3 extinction, float distance) {
    return exp(-extinction * (distance + WATER_EXTINCTION_SHIFT));
}

// What lies `depth` blocks of view depth off keeps of its light seen from within the water: the
// volume's grey transmittance alone, counted by view depth as the volume counts it. With the eye in
// water Bedrock's WaterExtinction pass leaves the scene alone (read from the Bedrock client 1.26.65.1,
// FINDINGS-RE section 21.5), so the water's colour there is the light its volume scatters.
vec3 waterTransmittedWithin(float volumeExtinction, float depth) {
    return vec3(exp(-volumeExtinction * depth));
}

vec4 waterLightCell(sampler2D light, ivec3 cell) {
    // The image holds each block at its place modulo its side, so a block outside the side it holds
    // would read the block a side away.
    ivec3 fromCorner = cell - ivec3(floor(waterLightCorner() + 0.5));
    if (any(lessThan(fromCorner, ivec3(0))) || any(greaterThanEqual(fromCorner, ivec3(WATER_LIGHT_SIDE)))) {
        return vec4(0.0);
    }
    // GLSL leaves the integer remainder of a negative number undefined, so the cell wraps by the
    // floored float modulo.
    ivec3 wrapped = ivec3(mod(vec3(cell), float(WATER_LIGHT_SIDE)));
    ivec2 tile = ivec2(wrapped.y % WATER_LIGHT_TILES, wrapped.y / WATER_LIGHT_TILES);
    return texelFetch(light, tile * WATER_LIGHT_SIDE + wrapped.xz, 0);
}

// Nothing where the block at a place has no sky light, which Bedrock's
// DirectionalLightSkyLightHeuristicToggles keeps the sun out of, else everything. It keeps the End
// flash out of no block.
float waterSkyGate(sampler2D light, vec3 place) {
    vec4 cell = waterLightCell(light, ivec3(floor(place)));
    return !endFlashLight() && cell.a > 0.5 && cell.r <= 0.0 ? 0.0 : 1.0;
}

// Whether the sun reaches a place: walked toward it block by block, nothing where a block on the
// way stops its light, everything where the walk reaches a block whose sky light is whole, which
// Java gives only a block open to the sky straight above. A block not known lets it through.
float waterSunTrace(sampler2D light, vec3 place, vec3 toward) {
    if (waterSkyGate(light, place) <= 0.0) return 0.0;
    ivec3 cell = ivec3(floor(place));
    vec3 stepping = sign(toward);
    vec3 crossing = 1.0 / max(abs(toward), vec3(1e-6));
    vec3 next = (stepping * (vec3(cell) - place) + stepping * 0.5 + 0.5) * crossing;
    for (int i = 0; i < WATER_SUN_CELLS; i++) {
        vec4 block = waterLightCell(light, cell);
        if (block.a < 0.5) return 1.0;
        if (block.b > 0.5) return 0.0;
        if (block.r > 14.5 / 15.0) return 1.0;
        if (next.x < next.y && next.x < next.z) {
            cell.x += int(stepping.x);
            next.x += crossing.x;
        } else if (next.y < next.z) {
            cell.y += int(stepping.y);
            next.y += crossing.y;
        } else {
            cell.z += int(stepping.z);
            next.z += crossing.z;
        }
    }
    return 0.0;
}

#ifndef WATER_SUN_VISIBILITY
#define WATER_SUN_VISIBILITY(place, eyeOffset) waterSunTrace(waterLightSampler, place, waterToward)
#endif

// The light scattered toward the eye over the water from `start` (a place) along the unit
// `direction`, starting `startOffset` from the eye: `depth` blocks of view depth, `alongRay` blocks of
// ray to a block of view depth. The volume counts its water by view depth, as Bedrock's VolumeScattering
// steps through its depth slices, so water seen off the middle of the frame is no deeper than water
// seen straight ahead at the same depth. It is walked in steps spaced as Bedrock spaces its slices and
// placed within each step by `jitter`. `sun` is the radiance of the sun or the moon and `ambient` the
// sky's light from all around, per channel. Linear light.
vec3 waterInScatter(sampler2D waterLightSampler, vec3 start, vec3 startOffset, vec3 direction,
    float depth, float alongRay, vec3 albedo, float volumeExtinction, float g, vec3 waterToward, vec3 sun,
    float jitter, vec3 ambient) {
    vec3 directional = sun * henyeyGreenstein(g, dot(direction, waterToward));
    // The sun's reach is asked only where there is a sun to reach.
    bool lit = any(greaterThan(directional, vec3(0.0)));
    vec3 scattered = vec3(0.0);
    float transmittance = 1.0;
    float from = 0.0;
    for (int k = 0; k < WATER_LIGHT_STEPS; k++) {
        float to = depth * (exp(4.0 * float(k + 1) / float(WATER_LIGHT_STEPS)) - 1.0) / (exp(4.0) - 1.0);
        float along = mix(from, to, jitter) * alongRay;
        vec3 place = start + direction * along;
        vec3 eyeOffset = startOffset + direction * along;
        vec3 source = (lit ? directional * WATER_SUN_VISIBILITY(place, eyeOffset) : vec3(0.0)) + ambient;
        float stepTransmittance = exp(-volumeExtinction * (to - from));
        scattered += transmittance * albedo * source * (1.0 - stepTransmittance);
        transmittance *= stepTransmittance;
        from = to;
    }
    return scattered;
}

// A four by four ordered offset from 0 to 1, so the steps of neighbouring pixels interleave.
float waterJitter(vec2 pixel) {
    ivec2 cell = ivec2(pixel) & 3;
    const float order[16] = float[](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0,
        13.0, 5.0);
    return (order[cell.y * 4 + cell.x] + 0.5) / 16.0;
}
