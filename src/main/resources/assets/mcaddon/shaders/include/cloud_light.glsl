// Bedrock's clouds under Vibrant Visuals: bedrock.pbr.CloudLight is the same arithmetic and documents
// it. The Bedbug Vibrant shader pack carries a copy of this file.

const float CLOUD_BOTTOM = 192.33; // CloudLight.BOTTOM
const float CLOUD_TOP = 196.33; // CloudLight.TOP
const float CLOUD_REACH = 16.0; // CloudLight.REACH
const float CLOUD_PHASE_G = 0.5; // CloudLight.PHASE_G
const float CLOUD_EXTINCTION = 0.0625; // CloudLight.EXTINCTION
const float CLOUD_WRAP = 0.307; // CloudLight.WRAP
const float CLOUD_PI = 3.14159265;

float cloudShade(vec3 normal) {
    vec3 size = abs(normal);
    if (size.y >= size.x && size.y >= size.z) return normal.y > 0.0 ? 1.0 : 191.0 / 255.0;
    return size.x >= size.z ? 235.0 / 255.0 : 1.0;
}

float cloudThroughSlab(vec3 from, vec3 way) {
    float run = way.y > 1e-4 ? (CLOUD_TOP - from.y) / way.y
        : way.y < -1e-4 ? (CLOUD_BOTTOM - from.y) / way.y : CLOUD_REACH;
    return clamp(run, 0.0, CLOUD_REACH);
}

vec3 cloudDirect(vec3 face, vec3 normal, vec3 toEye, vec3 light, vec3 sun, float thickness, float lightDepth) {
    float squared = CLOUD_PHASE_G * CLOUD_PHASE_G;
    float spread = 1.0 + squared + 2.0 * CLOUD_PHASE_G * dot(light, toEye);
    float phase = (1.0 - squared) / (4.0 * CLOUD_PI * spread * sqrt(spread));
    float scattered = phase * exp(-lightDepth * CLOUD_EXTINCTION)
        * (1.0 - smoothstep(0.0, CLOUD_REACH, thickness * 0.5));
    float facing = dot(normal, light);
    float wrapped = (1.0 + CLOUD_WRAP) * (1.0 + CLOUD_WRAP);
    float lambert = (max((facing + CLOUD_WRAP) / wrapped, 0.0) + max((-facing + CLOUD_WRAP) / wrapped, 0.0)
        * (1.0 - smoothstep(0.0, CLOUD_REACH, thickness))) / CLOUD_PI;
    return sun * (scattered + face * lambert);
}

// colortex1's alpha on a cloud pixel in the Bedbug Vibrant pack, apart from a lit pixel's 1.
const float CLOUD_MARK = 0.25;
