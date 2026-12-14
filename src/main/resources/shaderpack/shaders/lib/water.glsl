// Bedrock's water, read off WaterPrepass, DeferredWater and the caustics passes of its Vibrant
// Visuals shaders. Needs state.glsl, water_biomes.glsl and common.glsl.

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

// What gbuffers_water writes of a water surface in colortex5, which composite reads back: the normal
// (x and y, octahedral), the block and the sky light coordinates as two bytes of z, and the roughness
// and the reflectance as two bytes of w, the roughness's byte at least 128 so w marks the surface.
float waterBytes(float high, float low) {
    return (floor(clamp(high, 0.0, 1.0) * 255.0 + 0.5) * 256.0 + floor(clamp(low, 0.0, 1.0) * 255.0 + 0.5)) / 65535.0;
}

vec2 waterUnbytes(float stored) {
    float steps = floor(stored * 65535.0 + 0.5);
    return vec2(floor(steps / 256.0), mod(steps, 256.0)) / 255.0;
}

vec4 waterSurface(vec3 normal, vec2 lightCoord, float roughness, float reflectance) {
    return vec4(octahedral(normal), waterBytes(lightCoord.x, lightCoord.y),
        waterBytes((128.0 + clamp(roughness, 0.0, 1.0) * 127.0) / 255.0, reflectance));
}

float waterRoughnessOf(vec4 surface) {
    return (waterUnbytes(surface.w).x * 255.0 - 128.0) / 127.0;
}

uniform sampler2D causticsTexture;

// What the sun's light is multiplied by on a surface facing `normal` at `worldPosition` under water:
// the pattern projected straight down, `pow(2 r N.y, power) (power + 1)`. The pattern is the frame of
// the caustics strip shown now, read at the texel a point lies in, so its lines step across a face a
// texel at a time as Bedrock's do: a 32 texel frame at Bedrock's scale of 0.5 is 16 texels a block.
// The strip is a pack's own or Bedbug's (`tools/caustics/build.py`); with none read, nothing changes.
float causticsMultiplier(vec3 worldPosition, vec3 normal, float seconds, Caustics settings) {
    if (!settings.enabled || settings.frames <= 0.0) return 1.0;
    int side = textureSize(causticsTexture, 0).x;
    int frame = int(mod(floor(seconds / settings.frameLength), settings.frames));
    ivec2 texel = ivec2(floor(fract(worldPosition.xz * settings.scale) * float(side))) % side;
    float pattern = texelFetch(causticsTexture, ivec2(texel.x, frame * side + texel.y), 0).r;
    return pow(pattern * 2.0 * clamp(normal.y, 0.0, 1.0), settings.power) * (settings.power + 1.0);
}

uniform sampler2D waterBiomes;
uniform sampler2D waterTable;

// The water at a place in the world, blended across the biomes around it; false where none holds any.
bool waterAt(vec3 worldPosition, out WaterHere water) {
    WaterCells cells;
    water = WaterHere(vec3(0.0), vec3(0.0), 0.0);
    if (!waterCellsAround(waterBiomes, waterTable, worldPosition.xz, waterBiomesOrigin(), cells)) return false;
    water = waterOf(waterTable, cells);
    return true;
}

// The waves at a place: every number blended across the biomes around it as the water is, the octave
// count truncated after the blend, as Bedrock's water surface buffer blends its biome rows (FINDINGS-RE
// section 55.6). Whether there are waves at all is the camera's water's.
Waves wavesAt(vec3 worldPosition, Waves camera) {
    WaterCells cells;
    if (!waterCellsAround(waterBiomes, waterTable, worldPosition.xz, waterBiomesOrigin(), cells)) return camera;
    return Waves(camera.enabled, waterBlended(waterTable, cells, 8), waterBlended(waterTable, cells, 9),
        waterBlended(waterTable, cells, 10), waterBlended(waterTable, cells, 11),
        floor(waterBlended(waterTable, cells, 12)), waterBlended(waterTable, cells, 13),
        waterBlended(waterTable, cells, 14), waterBlended(waterTable, cells, 15), waterBlended(waterTable, cells, 16));
}
