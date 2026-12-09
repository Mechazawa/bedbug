// The light the water scatters toward the eye, as Bedrock's PopulateVolume lights each cell of its
// volume and its VolumeScattering walks a ray through the cells: per unit of the volume's extinction,
// albedo (sun phase visibility + ambient). The ambient light is Java's light map at the sky and block
// light of the place (WaterLight) over 4 pi. The sun reaches a place the includer's
// WATER_SUN_VISIBILITY(place, eyeOffset) lets it reach; waterSunTrace is the one without a shadow map.
// A place is a position in blocks, taken modulo WaterLight's side or not.

const int WATER_LIGHT_SIDE = 80;
const int WATER_LIGHT_TILES = 9;
const float WATER_LIGHT_PI = 3.14159265;
const int WATER_LIGHT_STEPS = 32;
const int WATER_SUN_CELLS = 32;

vec4 waterLightCell(sampler2D light, ivec3 cell) {
    // GLSL leaves the integer remainder of a negative number undefined, so the cell wraps by the
    // floored float modulo.
    ivec3 wrapped = ivec3(mod(vec3(cell), float(WATER_LIGHT_SIDE)));
    ivec2 tile = ivec2(wrapped.y % WATER_LIGHT_TILES, wrapped.y / WATER_LIGHT_TILES);
    return texelFetch(light, tile * WATER_LIGHT_SIDE + wrapped.xz, 0);
}

// The sky and the block light at a place from 0 to 1, between those of the eight blocks around it
// that are known and let light through, or `unknown` where none of them does.
vec2 waterLightLevels(sampler2D light, vec3 place, vec2 unknown) {
    vec3 from = place - 0.5;
    ivec3 base = ivec3(floor(from));
    vec3 past = from - vec3(base);
    vec2 levels = vec2(0.0);
    float total = 0.0;
    for (int corner = 0; corner < 8; corner++) {
        ivec3 side = ivec3(corner & 1, (corner >> 1) & 1, corner >> 2);
        vec3 share = mix(1.0 - past, past, vec3(side));
        vec4 cell = waterLightCell(light, base + side);
        if (cell.a < 0.5 || cell.b > 0.5) continue;
        float weight = share.x * share.y * share.z;
        levels += weight * cell.rg;
        total += weight;
    }
    return total > 0.0 ? levels / total : unknown;
}

// Java's light map at sky and block light from 0 to 1, in linear light, over 4 pi.
vec3 waterAmbient(sampler2D lightmap, vec2 levels) {
    vec3 encoded = texture(lightmap, (levels.yx * 15.0 + 0.5) / 16.0).rgb;
    vec3 linear = mix(encoded / 12.92, pow((encoded + 0.055) / 1.055, vec3(2.4)), step(0.04045, encoded));
    return linear / (4.0 * WATER_LIGHT_PI);
}

// Nothing where the block at a place has no sky light, which Bedrock's
// DirectionalLightSkyLightHeuristicToggles keeps the sun out of, else everything.
float waterSkyGate(sampler2D light, vec3 place) {
    vec4 cell = waterLightCell(light, ivec3(floor(place)));
    return cell.a > 0.5 && cell.r <= 0.0 ? 0.0 : 1.0;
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

// Bedrock's Henyey-Greenstein phase, with its 1/(4 pi), at the cosine between the ray and the way
// to the light.
float waterPhase(float g, float cosine) {
    float denominator = 1.0 + g * g - 2.0 * g * cosine;
    return (1.0 - g * g) / (4.0 * WATER_LIGHT_PI * denominator * sqrt(denominator));
}

#ifndef WATER_SUN_VISIBILITY
#define WATER_SUN_VISIBILITY(place, eyeOffset) waterSunTrace(waterLightSampler, place, waterToward)
#endif

// The light scattered toward the eye over `distance` blocks of water from `start` (a place) along the
// unit `direction`, starting `startOffset` from the eye, walked in steps spaced as Bedrock spaces its
// depth slices and placed within each step by `jitter`. `sun` is the radiance of the sun or the moon
// and `unknown` the light levels of a place WaterLight does not hold. Linear light.
vec3 waterInScatter(sampler2D waterLightSampler, sampler2D lightmap, vec3 start, vec3 startOffset, vec3 direction,
    float distance, vec3 albedo, float volumeExtinction, float g, vec3 waterToward, vec3 sun, float jitter,
    vec2 unknown) {
    vec3 directional = sun * waterPhase(g, dot(direction, waterToward));
    vec3 scattered = vec3(0.0);
    float transmittance = 1.0;
    float from = 0.0;
    for (int k = 0; k < WATER_LIGHT_STEPS; k++) {
        float to = distance * (exp(4.0 * float(k + 1) / float(WATER_LIGHT_STEPS)) - 1.0) / (exp(4.0) - 1.0);
        float along = mix(from, to, jitter);
        vec3 place = start + direction * along;
        vec3 eyeOffset = startOffset + direction * along;
        vec3 source = directional * WATER_SUN_VISIBILITY(place, eyeOffset)
            + waterAmbient(lightmap, waterLightLevels(waterLightSampler, place, unknown));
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
