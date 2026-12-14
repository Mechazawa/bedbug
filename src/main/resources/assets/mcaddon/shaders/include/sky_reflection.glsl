// What a surface reflects of Java's sky and of the sun, as Bedrock's image based lighting and its
// water surface work it out (DeferredIndirectSpecular, SpecularConvolution and DeferredWater). The
// water surface pass draws with it and the Bedbug Vibrant shader pack carries a copy of this file.
// Needs transfer.glsl, post_chain.glsl, sky_scattering.glsl and surface.glsl.

const float REFLECT_PI = 3.14159265;

// Bedrock draws water with Mojang's `water_still_grey` texture set (blocks.json names it for water). Water
// whose texture states no `_s` takes that set's mean roughness, 21.7 in 255, and its metalness, 18 in 255.
const float WATER_ROUGHNESS = 0.085;
const float WATER_METALNESS = 18.0 / 255.0;

// How much of the sky a surface reflects by its sky light from 0 to 1, as Bedrock weighs its sky
// probe: Bedrock reads its fade levels 15 and 12 against sixteen times the sky light, so the fade is
// whole from level 14.06 and nothing at 11.25 and below. The cube of the way between, times its
// indirect light multiplier of 0.5.
float skyReflectionWeight(float skyLevel) {
    float fade = clamp((skyLevel * 16.0 - 12.0) / 3.0, 0.0, 1.0);
    return fade * fade * fade * 0.5;
}

// The share of the sky Bedrock's probe keeps toward `direction` (SurfaceLight.probeFade), read from the
// Bedrock client 1.26.65.1. The probe is a cube: its upward face keeps the whole sky and its downward
// face a quarter, and each side face keeps the whole at and above its horizon row and fades by its row
// on the face to a quarter an eighth of the face from its foot.
float probeFade(vec3 direction) {
    float side = max(abs(direction.x), abs(direction.z));
    if (abs(direction.y) >= side) return direction.y > 0.0 ? 1.0 : 0.25;
    return max(0.25, min((direction.y / side + 1.0) * 0.5, 0.5) / 0.5);
}

// The share of the sun or the moon the probe keeps toward `direction`: the same fade with no floor,
// and nothing on the downward face.
float probeBodyFade(vec3 direction) {
    float side = max(abs(direction.x), abs(direction.z));
    if (abs(direction.y) >= side) return direction.y > 0.0 ? 1.0 : 0.0;
    return min((direction.y / side + 1.0) * 0.5, 0.5) / 0.5;
}

// The sky the probe holds toward `direction`, linear, with no sun or moon in it. Bedrock's probe holds
// its sky term at the true direction, below the horizon too (read from the Bedrock client 1.26.65.1),
// times the face's fade. Under that, Java's sky as Java paints it, its colour fogged toward the fog
// colour by the distance to the sky plane 16 blocks up over the render distance `reach` and the fog
// colour below the horizon, under Bedrock's term at the share the sky scattering paints, a lux of it
// being SURFACE_PER_LUX of linear light. The probe holds no clouds or stars. The colours are sRGB.
vec3 probeSky(vec3 direction, vec3 sky, vec3 fog, float reach, Atmosphere atmosphere) {
    float fogged = direction.y > 0.0 ? clamp(16.0 / (direction.y * reach), 0.0, 1.0) : 1.0;
    vec3 java = decodeGamma(mix(sky, fog, fogged));
    vec3 held = atmosphere.horizon.w <= 0.0 ? java
        : mix(java, skyRadiance(direction, atmosphere) * SURFACE_PER_LUX, atmosphere.horizon.w);
    return held * probeFade(direction);
}

// The half width of the sun's and the moon's core seen from the probe, per unit of distance, and the
// solid angle the core covers.
const float BODY_HALF_WIDTH = 0.0625;
const float BODY_SOLID_ANGLE = 4.0 * BODY_HALF_WIDTH * BODY_HALF_WIDTH;

// The probe's sun and moon, read from the Bedrock client 1.26.65.1: each body's texels decoded, times its
// colour and lux with none of the emissive multiplier the frame's sun takes, at the share the sky
// scattering paints. The sun's core is the rings the frame draws (sunRing). Decided here: the moon's
// core is lit evenly, since Bedrock's moon texture was not read.

// Which texel of a body's core `direction` falls on, as the ring counted in from the core's edge, or -1
// off the core. The core faces the way to the body `toward`, its sides along world Z and across it.
int probeBodyRing(vec3 direction, vec3 toward) {
    float facing = dot(direction, toward);
    if (facing <= 0.0) return -1;
    vec3 along = abs(toward.z) < 0.999 ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0);
    vec3 across = normalize(cross(toward, along));
    vec2 onCore = vec2(dot(direction, along), dot(direction, across)) / facing / BODY_HALF_WIDTH;
    ivec2 texel = ivec2(floor((onCore * 0.5 + 0.5) * 8.0));
    ivec2 inward = min(texel, 7 - texel);
    return min(inward.x, inward.y);
}

vec3 probeSunLight(Atmosphere atmosphere, vec3 texel) {
    return decodeGamma(texel) * atmosphere.sunColour.rgb * atmosphere.sunDirection.w * SURFACE_PER_LUX
        * atmosphere.horizon.w * probeBodyFade(atmosphere.sunDirection.xyz);
}

vec3 probeMoonLight(Atmosphere atmosphere) {
    return atmosphere.moonColour.rgb * atmosphere.moonDirection.w * SURFACE_PER_LUX
        * atmosphere.horizon.w * probeBodyFade(atmosphere.moonDirection.xyz);
}

// The probe toward `direction` with the sun's and the moon's cores in it, as a mirror sees it.
vec3 skyProbe(vec3 direction, vec3 sky, vec3 fog, float reach, Atmosphere atmosphere) {
    vec3 probe = probeSky(direction, sky, fog, reach, atmosphere);
    if (atmosphere.horizon.w <= 0.0) return probe;
    int sunRingAt = probeBodyRing(direction, atmosphere.sunDirection.xyz);
    if (sunRingAt >= 0) probe += probeSunLight(atmosphere, sunRing(sunRingAt));
    if (probeBodyRing(direction, atmosphere.moonDirection.xyz) >= 0) probe += probeMoonLight(atmosphere);
    return probe;
}

// A body's core blurred by the GGX lobe of `alpha` round `reflected`: its light over the solid angle it
// covers, weighed by the lobe's chance of reaching it, `D / 4` with the eye along `reflected`, and its
// facing, over `meanFacing`, the mean facing of the lobe's samples, as the convolution weighs them.
vec3 probeBodyLobe(vec3 reflected, vec3 toward, vec3 light, float alpha, float meanFacing) {
    float facing = dot(reflected, toward);
    if (facing <= 0.0) return vec3(0.0);
    float facingHalf = dot(reflected, normalize(reflected + toward));
    float alphaSquared = alpha * alpha;
    float denominator = facingHalf * facingHalf * (alphaSquared - 1.0) + 1.0;
    float distribution = alphaSquared / (REFLECT_PI * denominator * denominator);
    return light * BODY_SOLID_ANGLE * facing * distribution * 0.25 / max(meanFacing, 1e-3);
}

// The sun and the moon in the probe blurred at `alpha`.
vec3 probeBodies(vec3 reflected, float alpha, float meanFacing, Atmosphere atmosphere) {
    if (atmosphere.horizon.w <= 0.0) return vec3(0.0);
    vec3 sunMean = (28.0 * decodeGamma(sunRing(0)) + 20.0 * decodeGamma(sunRing(1))
        + 16.0 * decodeGamma(sunRing(2))) / 64.0;
    vec3 sun = atmosphere.sunColour.rgb * atmosphere.sunDirection.w * SURFACE_PER_LUX * atmosphere.horizon.w
        * probeBodyFade(atmosphere.sunDirection.xyz) * sunMean;
    return probeBodyLobe(reflected, atmosphere.sunDirection.xyz, sun, alpha, meanFacing)
        + probeBodyLobe(reflected, atmosphere.moonDirection.xyz, probeMoonLight(atmosphere), alpha, meanFacing);
}

float radicalInverse(uint bits) {
    bits = (bits << 16u) | (bits >> 16u);
    bits = ((bits & 0x55555555u) << 1u) | ((bits & 0xAAAAAAAAu) >> 1u);
    bits = ((bits & 0x33333333u) << 2u) | ((bits & 0xCCCCCCCCu) >> 2u);
    bits = ((bits & 0x0F0F0F0Fu) << 4u) | ((bits & 0xF0F0F0F0u) >> 4u);
    bits = ((bits & 0x00FF00FFu) << 8u) | ((bits & 0xFF00FF00u) >> 8u);
    return float(bits) * 2.3283064365386963e-10;
}

vec3 ggxHalfway(int index, int count, float alpha, vec3 normal) {
    vec2 xi = vec2(float(index) / float(count), radicalInverse(uint(index)));
    float phi = 2.0 * REFLECT_PI * xi.x;
    float cosTheta = sqrt((1.0 - xi.y) / (1.0 + (alpha * alpha - 1.0) * xi.y));
    float sinTheta = sqrt(1.0 - cosTheta * cosTheta);
    vec3 up = abs(normal.z) < 0.999 ? vec3(0.0, 0.0, 1.0) : vec3(1.0, 0.0, 0.0);
    vec3 tangent = normalize(cross(up, normal));
    vec3 bitangent = cross(normal, tangent);
    return tangent * (cos(phi) * sinTheta) + bitangent * (sin(phi) * sinTheta) + normal * cosTheta;
}

// The level of the probe Bedrock looks a roughness up at, `1 - (1 - r)^2`, from 0 to 1.
float probeLookup(float roughness) {
    return 1.0 - (1.0 - roughness) * (1.0 - roughness);
}

// The GGX alpha a probe texel's own width stands for, which the sharpest stored level blurs the sun and
// the moon by, so each core reaches the texels round it as well as the texel centre it covers.
const float PROBE_TEXEL_ALPHA = 0.06;

// The probe toward `reflected` blurred by GGX with `samples` samples, as Bedrock's convolution blurs
// the level a lookup of `lookup` reads. The sun's and the moon's cores are too small for the samples to
// find, so they are blurred by the lobe itself (probeBodies).
vec3 convolvedSky(vec3 reflected, float lookup, vec3 sky, vec3 fog, float reach, Atmosphere atmosphere,
    int samples) {
    if (lookup < 0.02) {
        return probeSky(reflected, sky, fog, reach, atmosphere)
            + probeBodies(reflected, PROBE_TEXEL_ALPHA, 1.0, atmosphere);
    }
    float alpha = lookup * lookup;
    vec3 sum = vec3(0.0);
    float weights = 0.0;
    for (int i = 0; i < samples; i++) {
        vec3 halfway = ggxHalfway(i, samples, alpha, reflected);
        vec3 toward = normalize(2.0 * dot(reflected, halfway) * halfway - reflected);
        float facing = max(dot(reflected, toward), 0.0);
        sum += probeSky(toward, sky, fog, reach, atmosphere) * facing;
        weights += facing;
    }
    return sum / max(weights, 0.001)
        + probeBodies(reflected, max(alpha, PROBE_TEXEL_ALPHA), weights / float(samples), atmosphere);
}

// Bedrock's split sum table (BrdfTable), `A` and `B` at this facing and roughness, read between the
// four nearest texels the way Bedrock's sampler reads it.
vec2 splitSum(sampler2D table, float facingView, float roughness) {
    vec2 place = clamp(vec2(facingView, 1.0 - roughness) * 256.0 - 0.5, vec2(0.0), vec2(255.0));
    ivec2 low = ivec2(floor(place));
    ivec2 high = min(low + 1, ivec2(255));
    vec2 share = place - vec2(low);
    vec2 upper = mix(texelFetch(table, low, 0).rg, texelFetch(table, ivec2(high.x, low.y), 0).rg, share.x);
    vec2 lower = mix(texelFetch(table, ivec2(low.x, high.y), 0).rg, texelFetch(table, high, 0).rg, share.x);
    return mix(upper, lower, share.y);
}

// How much of the light from above the surface comes through it, Bedrock's own fit: Schlick's term
// for water, and under water Snell's window, past which the surface reflects everything.
float waterTransmittance(float facing, bool fromBelow) {
    if (!fromBelow) return 0.98 - 0.98 * pow(1.0 - facing, 5.0);
    float bent = 1.7689 * (1.0 - facing * facing);
    return bent > 1.0 ? 0.0 : 0.98 - 0.98 * pow(1.0 - sqrt(1.0 - bent), 5.0);
}

// The sun's or the moon's light the surface reflects toward the eye per unit of its radiance:
// GGX, Smith-Schlick with k = a / 2 and Schlick's Fresnel term from water's 0.02, the roughness at
// least 0.05.
float waterSunSpecular(vec3 normal, vec3 view, vec3 light, float roughness) {
    float facingLight = max(dot(normal, light), 0.0);
    float facingView = max(dot(normal, view), 0.0);
    if (facingLight <= 0.0 || facingView <= 0.0) return 0.0;
    vec3 halfway = normalize(light + view);
    float facingHalf = max(dot(normal, halfway), 0.0);
    float alpha = max(roughness, 0.05) * max(roughness, 0.05);
    float alphaSquared = alpha * alpha;
    float denominator = facingHalf * facingHalf * (alphaSquared - 1.0) + 1.0;
    float distribution = alphaSquared / (REFLECT_PI * denominator * denominator);
    float k = alpha / 2.0;
    float shadowing = facingView / (facingView * (1.0 - k) + k) * facingLight / (facingLight * (1.0 - k) + k);
    float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(view, halfway), 0.0), 5.0);
    return fresnel * distribution * shadowing / (4.0 * facingLight * facingView + 1e-4) * facingLight;
}
