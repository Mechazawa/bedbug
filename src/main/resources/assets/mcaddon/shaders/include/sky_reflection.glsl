// What a surface reflects of Java's sky and of the sun, as Bedrock's image based lighting and its
// water surface work it out (DeferredIndirectSpecular, SpecularConvolution and DeferredWater). The
// water surface pass draws with it and the Bedbug Vibrant shader pack carries a copy of this file.
// Needs transfer.glsl, post_chain.glsl, sky_scattering.glsl and surface.glsl.

const float REFLECT_PI = 3.14159265;
const int ENVIRONMENT_SAMPLES = 16;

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

// The probe: the sky toward `direction`, linear, as Bedrock's sky probe holds what its sky pass draws.
// Java's sky as Java paints it, its colour fogged toward the fog colour by the distance to the sky plane
// 16 blocks up over the render distance `reach` and the fog colour below the horizon, under Bedrock's
// sky term at the share the sky scattering paints, a lux of it being SURFACE_PER_LUX of linear light.
// It holds no sun, moon, stars or clouds. The colours are sRGB.
//
// With the camera in water the probe holds the sky Bedrock swaps in under water above the horizon, and
// below it a flat multiple of that sky's light toward the horizon (curveSaturation.y).
vec3 skyProbe(vec3 direction, vec3 sky, vec3 fog, float reach, Atmosphere atmosphere) {
    float ground = atmosphere.curveSaturation.y;
    if (ground > 0.0 && direction.y < 0.0) {
        vec2 across = length(direction.xz) > 1e-3 ? normalize(direction.xz) : vec2(1.0, 0.0);
        return skyRadiance(vec3(across.x, 0.0, across.y), atmosphere) * ground * SURFACE_PER_LUX;
    }
    float fogged = direction.y > 0.0 ? clamp(16.0 / (direction.y * reach), 0.0, 1.0) : 1.0;
    vec3 java = decodeGamma(mix(sky, fog, fogged));
    if (atmosphere.horizon.w <= 0.0) return java;
    // Bedrock's probe pass works the sky term out with the view direction's height held at 0.1 or more
    // (ClampViewVectors), so below the horizon it holds the sky just over it.
    vec3 clamped = vec3(direction.x, max(direction.y, 0.1), direction.z);
    return mix(java, skyRadiance(clamped, atmosphere) * SURFACE_PER_LUX, atmosphere.horizon.w);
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

// The probe toward `reflected` blurred by GGX with `samples` samples, as Bedrock's convolution blurs
// the level a lookup of `lookup` reads.
vec3 convolvedSky(vec3 reflected, float lookup, vec3 sky, vec3 fog, float reach, Atmosphere atmosphere,
    int samples) {
    if (lookup < 0.02) return skyProbe(reflected, sky, fog, reach, atmosphere);
    float alpha = lookup * lookup;
    vec3 sum = vec3(0.0);
    float weights = 0.0;
    for (int i = 0; i < samples; i++) {
        vec3 halfway = ggxHalfway(i, samples, alpha, reflected);
        vec3 toward = normalize(2.0 * dot(reflected, halfway) * halfway - reflected);
        float facing = max(dot(reflected, toward), 0.0);
        sum += skyProbe(toward, sky, fog, reach, atmosphere) * facing;
        weights += facing;
    }
    return sum / max(weights, 0.001);
}

// The probe toward `reflected` at `roughness`. The sky is a smooth function, so the convolution is
// taken per pixel here, with 16 samples.
vec3 prefilteredSky(vec3 reflected, float roughness, vec3 sky, vec3 fog, float reach, Atmosphere atmosphere) {
    return convolvedSky(reflected, probeLookup(roughness), sky, fog, reach, atmosphere, ENVIRONMENT_SAMPLES);
}

// The split sum's `A` and `B`, Bedrock's BRDF table worked out for one pixel.
vec2 splitSum(float facingView, float roughness) {
    float alpha = roughness * roughness;
    vec3 view = vec3(sqrt(1.0 - facingView * facingView), 0.0, facingView);
    float k = alpha * 0.5;
    vec2 sum = vec2(0.0);
    for (int i = 0; i < ENVIRONMENT_SAMPLES; i++) {
        vec3 halfway = ggxHalfway(i, ENVIRONMENT_SAMPLES, alpha, vec3(0.0, 0.0, 1.0));
        vec3 light = 2.0 * dot(view, halfway) * halfway - view;
        float facingLight = clamp(light.z, 0.0, 1.0);
        float viewHalf = clamp(dot(view, halfway), 0.0, 1.0);
        if (facingLight <= 0.0) continue;
        // The shadowing's view term over the facing it is divided by, so a surface seen edge on or
        // from behind takes the table's value at nought rather than nought over nought.
        float visible = facingLight / (facingLight * (1.0 - k) + k + 1e-4) * viewHalf
            / (clamp(halfway.z, 0.0, 1.0) * (facingView * (1.0 - k) + k + 1e-4));
        float fresnel = pow(1.0 - viewHalf, 5.0);
        sum += vec2(1.0 - fresnel, fresnel) * visible;
    }
    return sum / float(ENVIRONMENT_SAMPLES);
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
