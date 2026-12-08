// Bedrock's water, read off WaterPrepass, DeferredWater and the caustics passes of its Vibrant
// Visuals shaders. Needs state.glsl.

const float WATER_PI = 3.14159265;

vec3 srgbToLinear(vec3 encoded) {
    return mix(encoded / 12.92, pow((encoded + 0.055) / 1.055, vec3(2.4)), step(0.04045, encoded));
}

vec3 linearToSrgb(vec3 linear) {
    linear = clamp(linear, 0.0, 1.0);
    return mix(linear * 12.92, 1.055 * pow(linear, vec3(1.0 / 2.4)) - 0.055, step(0.0031308, linear));
}

// The waves' normal of a water face, in world axes. A sum of sines over the world's x and z in
// blocks, each octave turned 1.399 radians from the last, drawn into the larger ones by `pull`, with
// the gradient worked out exactly per octave. A top face takes the whole wave and a side face none.
vec3 waveNormal(vec3 worldPosition, vec3 face, float seconds, Waves settings) {
    float time = seconds * 0.5;
    vec2 position = worldPosition.xz;
    vec2 slope = vec2(0.0);
    float weights = 0.0;
    float weight = 1.0;
    float heading = 0.0;
    float frequency = settings.frequency;
    float speed = settings.speed;
    for (int octave = 0; octave < int(settings.octaves); octave++) {
        vec2 way = vec2(sin(heading), cos(heading));
        float phase = dot(way, position) * frequency + time * speed;
        float wave = sin(phase);
        float crest = cos(phase);
        float profile = pow(0.5 * (wave + 1.0), settings.shape);
        slope += -way * settings.depth * weight * frequency * settings.shape * crest * profile / (wave + 1.0001);
        weights += weight;
        position += way * -(weight * profile * crest) * settings.pull;
        weight = mix(weight, 0.0, settings.mixFactor);
        frequency *= settings.frequencyScaling;
        speed *= settings.speedScaling;
        heading += 1.399;
    }
    slope /= weights;
    return normalize(mix(face, normalize(vec3(slope.x, 1.0, slope.y)), face.y));
}

// How much of the light from above the surface comes through it, Bedrock's own fit: Schlick's term
// for water, and under water Snell's window, past which the surface reflects everything.
float waterTransmittance(float facing, bool fromBelow) {
    if (!fromBelow) return 0.98 - 0.98 * pow(1.0 - facing, 5.0);
    float bent = 1.7689 * (1.0 - facing * facing);
    return bent > 1.0 ? 0.0 : 0.98 - 0.98 * pow(1.0 - sqrt(1.0 - bent), 5.0);
}

vec2 causticsHash(vec2 cell) {
    return fract(sin(vec2(dot(cell, vec2(127.1, 311.7)), dot(cell, vec2(269.5, 183.3)))) * 43758.5453);
}

vec2 causticsPoint(vec2 cell, float cells, float cycle) {
    return cell + 0.5 + 0.4 * sin(2.0 * WATER_PI * (causticsHash(mod(cell, cells)) + cycle));
}

// The pattern this mod draws where a pack names no caustics texture, since Bedrock's own is not
// shipped: soft lines along the edges of five by five drifting cells over a faint floor, repeating
// every unit and going round once in `cycle`. The cell count, the floor and the mean of 0.07 are
// those of Bedrock's own texture, 64 frames of 32 by 32.
float ownCaustics(vec2 at, float cycle) {
    const float CELLS = 5.0;
    vec2 position = at * CELLS;
    vec2 cell = floor(position);
    vec2 owner = vec2(0.0);
    float nearest = 8.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 point = causticsPoint(cell + vec2(x, y), CELLS, cycle);
            float distance = length(position - point);
            if (distance < nearest) {
                nearest = distance;
                owner = point;
            }
        }
    }
    float edge = 8.0;
    for (int y = -2; y <= 2; y++) {
        for (int x = -2; x <= 2; x++) {
            vec2 point = causticsPoint(cell + vec2(x, y), CELLS, cycle);
            vec2 across = point - owner;
            if (dot(across, across) > 1e-8) {
                edge = min(edge, abs(dot(position - (point + owner) * 0.5, normalize(across))));
            }
        }
    }
    float width = edge / 0.035;
    return 0.02 + 0.45 * exp(-width * width);
}

uniform sampler2D causticsTexture;

// What the sun's light is multiplied by on a surface facing `normal` at `worldPosition` under water:
// the pattern projected straight down, `pow(2 r N.y, power) (power + 1)`.
float causticsMultiplier(vec3 worldPosition, vec3 normal, float seconds, Caustics settings) {
    if (!settings.enabled) return 1.0;
    vec2 at = fract(worldPosition.xz * settings.scale);
    float pattern;
    if (settings.frames > 0.0) {
        float frame = mod(floor(seconds / settings.frameLength), settings.frames);
        pattern = texture(causticsTexture, vec2(at.x, (frame + at.y) / settings.frames)).r;
    } else {
        pattern = ownCaustics(at, fract(seconds / (64.0 * settings.frameLength)));
    }
    return pow(pattern * 2.0 * clamp(normal.y, 0.0, 1.0), settings.power) * (settings.power + 1.0);
}

// Java's own water has no texture set; its roughness is the one Mojang's `water_still` set mostly
// holds, 48 in 255.
const float WATER_ROUGHNESS = 0.19;

// The sun's or the moon's light the surface reflects toward the eye per unit of its radiance:
// GGX, Smith-Schlick with k = a / 2 and Schlick's Fresnel term from water's 0.02.
float waterSunSpecular(vec3 normal, vec3 view, vec3 light) {
    float facingLight = max(dot(normal, light), 0.0);
    float facingView = max(dot(normal, view), 0.0);
    if (facingLight <= 0.0 || facingView <= 0.0) return 0.0;
    vec3 halfway = normalize(light + view);
    float facingHalf = max(dot(normal, halfway), 0.0);
    float alpha = WATER_ROUGHNESS * WATER_ROUGHNESS;
    float alphaSquared = alpha * alpha;
    float denominator = facingHalf * facingHalf * (alphaSquared - 1.0) + 1.0;
    float distribution = alphaSquared / (WATER_PI * denominator * denominator);
    float k = alpha / 2.0;
    float shadowing = facingView / (facingView * (1.0 - k) + k) * facingLight / (facingLight * (1.0 - k) + k);
    float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(view, halfway), 0.0), 5.0);
    return fresnel * distribution * shadowing / (4.0 * facingLight * facingView) * facingLight;
}

// The colour of what lies `distance` blocks beyond, through the water: dimmed per channel and lit
// by the light the water scatters, as WaterFrame.seen works it out. Linear light in and out.
vec3 throughWater(vec3 behind, float distance) {
    float travelled = min(distance, waterReach());
    return behind * exp(-waterExtinction() * travelled)
        + waterScattered() * (1.0 - exp(-waterVolumeExtinction() * travelled));
}
