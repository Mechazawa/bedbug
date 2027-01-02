// What the active add-ons state, written by Bedbug every client tick into one row of texels, each
// holding a float as its four bytes in memory order, at the slots StateSlot lays out.
#include "/lib/slots.glsl"

uniform sampler2D vibrantState;

// The bits of SLOT_PARTS, in the order VibrantVisuals declares its options.
const int PART_COLOUR_GRADING = 0;
const int PART_SKY_SCATTERING = 1;
const int PART_VOLUMETRIC_FOG = 2;
const int PART_WATER = 3;
const int PART_PBR = 4;
const int PART_SUN_SHADOWS = 5;
const int PART_POINT_LIGHTS = 6;

float state(int slot) {
    uvec4 bytes = uvec4(round(texelFetch(vibrantState, ivec2(slot, 0), 0) * 255.0));
    return uintBitsToFloat(bytes.r | (bytes.g << 8u) | (bytes.b << 16u) | (bytes.a << 24u));
}

vec3 stateVec3(int slot) {
    return vec3(state(slot), state(slot + 1), state(slot + 2));
}

bool partOn(int part) {
    return (int(state(SLOT_PARTS)) & (1 << part)) != 0;
}

// The volumetric air: x max density per block, y zero density height, z max density height, w 1
// where uniform. No air has a max density of nothing.
vec4 airDensity() {
    return vec4(state(SLOT_AIR_DENSITY), state(SLOT_AIR_DENSITY + 1), state(SLOT_AIR_DENSITY + 2),
        state(SLOT_AIR_DENSITY + 3));
}

vec3 airAlbedo() {
    return stateVec3(SLOT_AIR_ALBEDO);
}

float airPhaseG() {
    return state(SLOT_AIR_PHASE_G);
}

float airExtinction() {
    return state(SLOT_AIR_EXTINCTION);
}

// The sun's or the moon's radiance, π times Java's sky light colour and factor.
vec3 directionalLight() {
    return stateVec3(SLOT_DIRECTIONAL_LIGHT);
}

// The light the air takes from all around, VolumetricFogPass.ambient in linear light.
vec3 airAmbient() {
    return stateVec3(SLOT_AIR_AMBIENT);
}

// The water of the camera's biome, as WaterFrame holds it.
bool waterStated() {
    return state(SLOT_WATER_STATED) > 0.5;
}

vec3 waterExtinction() {
    return stateVec3(SLOT_WATER_EXTINCTION);
}

vec3 waterAlbedo() {
    return stateVec3(SLOT_WATER_ALBEDO);
}

float waterVolumeExtinction() {
    return state(SLOT_WATER_VOLUME_EXTINCTION);
}

float waterReach() {
    return state(SLOT_WATER_REACH);
}

// The water's Henyey-Greenstein asymmetry.
float waterPhaseG() {
    return state(SLOT_WATER_PHASE_G);
}

// The sky's light from all around the water scatters, per channel (WaterFrame.Light).
vec3 waterAmbient() {
    return stateVec3(SLOT_WATER_AMBIENT);
}

// The lowest block WaterLight's image holds, which holds 80 blocks from there in each axis.
vec3 waterLightCorner() {
    return stateVec3(SLOT_WATER_LIGHT_CORNER);
}

// The corner of the lattice WaterBiomes' map is centred on, x and z in blocks.
vec2 waterBiomesOrigin() {
    return vec2(state(SLOT_WATER_BIOMES_ORIGIN), state(SLOT_WATER_BIOMES_ORIGIN + 1));
}

// Reflections.Mode, by its ordinal.
const int REFLECTIONS_OFF = 0;
const int REFLECTIONS_PROBE = 1;
const int REFLECTIONS_SCREEN_SPACE = 2;
const int REFLECTIONS_RAY_TRACED = 3;

int reflections() {
    return int(state(SLOT_REFLECTIONS) + 0.5);
}

// The numbers of the quality settings: the air's depth slices, the block light quality, and the
// reflections' march steps, halvings and sky probe samples. shadow.glsl reads the cascades.
int airSlices() {
    return int(state(SLOT_AIR_SLICES) + 0.5);
}

// BlockLightQuality, by its ordinal.
const int BLOCK_LIGHT_STANDARD = 0;
const int BLOCK_LIGHT_VOLUMETRIC = 1;
const int BLOCK_LIGHT_POINT = 2;
const int BLOCK_LIGHT_SHADOWED = 3;

int blockLightQuality() {
    return int(state(SLOT_BLOCK_LIGHT_QUALITY) + 0.5);
}

// Whether deferred relights the surfaces with Bedrock's light, a sun of SURFACE_DIRECT of Java's sky
// light.
bool bedrockLight() {
    return partOn(PART_SUN_SHADOWS) || partOn(PART_PBR)
        || partOn(PART_POINT_LIGHTS) && blockLightQuality() >= BLOCK_LIGHT_POINT;
}

// Whether the volumetric air scatters point lights: under Volumetric Lights and above, while the air
// is drawn.
bool airTakesPointLights() {
    return partOn(PART_POINT_LIGHTS) && partOn(PART_VOLUMETRIC_FOG);
}

// Whether shadowcomp1 walks the grid from every point light: whenever the air takes point lights, and
// whenever they light surfaces, which take the walk's answer where Java's block light cannot tell.
bool pointLightsWalked() {
    return airTakesPointLights() || partOn(PART_POINT_LIGHTS) && blockLightQuality() >= BLOCK_LIGHT_POINT;
}

// Whether the active packs name a colour for any block's static block light (PointLightBlocks).
bool lightsTinted() {
    return state(SLOT_TINTED_LIGHTS) > 0.5;
}

// Whether the shadow pass marks the blocks that stop light and shadowcomp1 walks the grid: for the point
// lights, and for the blocks whose static block light takes a colour.
bool gridWalked() {
    return pointLightsWalked() || lightsTinted();
}

int marchSteps() {
    return int(state(SLOT_MARCH_STEPS) + 0.5);
}

int marchHalvings() {
    return int(state(SLOT_MARCH_HALVINGS) + 0.5);
}

int probeSamples() {
    return int(state(SLOT_PROBE_SAMPLES) + 0.5);
}

struct Waves {
    bool enabled;
    float depth, frequency, frequencyScaling, mixFactor, octaves, pull, shape, speed, speedScaling;
};

Waves waves() {
    const int W = SLOT_WAVES;
    return Waves(state(W) > 0.5, state(W + 1), state(W + 2), state(W + 3), state(W + 4), state(W + 5),
        state(W + 6), state(W + 7), state(W + 8), state(W + 9));
}

struct Caustics {
    bool enabled;
    float frameLength, power, scale, frames;
};

// `frames` is the number of square frames in the caustics texture shown, a pack's own or Bedbug's,
// 0 where none could be read.
Caustics caustics() {
    const int C = SLOT_CAUSTICS;
    return Caustics(state(C) > 0.5, state(C + 1), state(C + 2), state(C + 3), state(C + 4));
}

// `emissive.desaturation` of the lighting around the camera: how far a glowing pixel's light is mixed toward grey.
float emissiveDesaturation() {
    return state(SLOT_EMISSIVE_DESATURATION);
}

// The active packs' shadows/global.json: the cells a block is cut into along each side, which a
// surface is lit at the middle of, and whether a shadow is read with one compare.
float shadowTexels() {
    return state(SLOT_SHADOW_TEXELS);
}

bool blockyShadows() {
    return state(SLOT_BLOCKY_SHADOWS) > 0.5;
}

// Whether `final` hands the frame to the colour grade through encodeFrame (VibrantState.encodesFrames).
bool frameEncoded() {
    return state(SLOT_FRAME_ENCODED) > 0.5;
}

// Bedrock's ambient terms: the sky ambient's colour and strength in lux, the camera's
// sky light as Bedrock eases it, and the ambient floor's colour (bytes over 255) and lux.
vec4 skyAmbient() {
    return vec4(stateVec3(SLOT_SKY_COLOUR), state(SLOT_SKY_STRENGTH));
}

float cameraSky() {
    return state(SLOT_CAMERA_SKY);
}

vec4 ambientFloor() {
    return vec4(stateVec3(SLOT_AMBIENT_FLOOR), state(SLOT_AMBIENT_FLOOR + 3));
}

// Bedrock's directional light in Java's terms, as LightingDefinition.directional gives it: the colour
// of the sun or the moon, whichever is the light, times its lux over 100, where Java's whole
// sky light at noon is Bedrock's 100 lux sun. `light` is Java's sky light at a level and `full` its
// whole sky light now, so a place Java's sky light reaches less takes less of it.
vec3 directionalHue(vec3 light, vec3 full) {
    const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
    vec3 hue = stateVec3(SLOT_DIRECTIONAL_HUE);
    float fullLuminance = max(dot(full, LUMA), 1e-6);
    vec3 tint = dot(hue, LUMA) > 0.0 ? hue : full / fullLuminance;
    return tint * state(SLOT_DIRECTIONAL_BRIGHTNESS) * (dot(light, LUMA) / fullLuminance);
}

// Whether the colour grade reads the frame as the scene light `generic` shows at the reference exposure
// (AutoExposure.REFERENCE), and that curve (post_chain.glsl's contrast, scale, offset, crosstalk), its
// cross saturation and the reference exposure.
bool gradeReadsScene() {
    return state(SLOT_GRADE_READS_SCENE) > 0.5;
}

vec4 genericCurveNumbers() {
    return vec4(state(SLOT_GENERIC_CURVE), state(SLOT_GENERIC_CURVE + 1), state(SLOT_GENERIC_CURVE + 2),
        state(SLOT_GENERIC_CURVE + 3));
}

float genericCrossSaturation() {
    return state(SLOT_GENERIC_CROSS_SATURATION);
}

float referenceExposure() {
    return state(SLOT_REFERENCE_EXPOSURE);
}

// Bedrock's cloud colour at this moment and in this weather (CloudLight.colour).
vec3 cloudColour() {
    return stateVec3(SLOT_CLOUD_COLOUR);
}

// Where the water fog the camera is in starts and ends, in blocks (PlayerFog.water); an end of nothing
// where no pack states one.
// Bedrock's underground fog colour in the sky's units: the sky under water's horizon times the
// whole-world ambient illuminance, nothing while the camera is not in water.
vec3 undergroundFog() {
    return vec3(state(SLOT_UNDERGROUND_FOG), state(SLOT_UNDERGROUND_FOG + 1), state(SLOT_UNDERGROUND_FOG + 2));
}

vec2 waterFogDistances() {
    return vec2(state(SLOT_WATER_FOG), state(SLOT_WATER_FOG + 1));
}

// Where the fog Bedbug painted the frame with starts and ends, in blocks: the air fog blended down the
// fog stack and mixed toward the weather fog by the weather weight, or the lava or powder snow fog the
// camera is in. An end of nothing where the frame keeps the game's own fog.
vec2 paintedFogDistances() {
    return vec2(state(SLOT_PAINTED_FOG), state(SLOT_PAINTED_FOG + 1));
}

// Where Bedrock starts to fog a cloud, as a share past 0.9 of this distance (CloudLight.fogReach).
float cloudFogReach() {
    return state(SLOT_CLOUD_FOG_REACH);
}

// The under-water motes' MOTE_LAYERS layers (MoteDrift.slots): where `layer`'s field starts, each axis from
// nothing to 30 blocks, and the unit way it drifts, nothing where it stands still.
vec3 motePlace(int layer) {
    return stateVec3(SLOT_MOTES + MOTE_SLOTS_PER_LAYER * layer);
}

vec3 moteHeading(int layer) {
    return stateVec3(SLOT_MOTES + MOTE_SLOTS_PER_LAYER * layer + 3);
}

// Whether the sky rows hold Bedrock's End sky (EndSky).
bool endSkyDrawn() {
    return state(SLOT_END_SKY) > 0.5;
}

// Bedrock's StarsColor (StarsColour), 0.5 on a clear night and nothing by day or once the rain
// level reaches a third.
float starsColour() {
    return state(SLOT_STARS_COLOUR);
}

// Whether the directional light is the End flash (VibrantPack). Bedrock cuts no flash where the sky
// light is nothing (DirectionalLightSkyLightHeuristicToggles is off in the End).
bool endFlashLight() {
    return state(SLOT_END_FLASH_LIGHT) > 0.5;
}

// The lighting term VibrantDebug draws in place of every lit pixel, or its check of the motes, its
// ordinal; nothing draws none.
const int DEBUG_SKY = 1;
const int DEBUG_AMBIENT = 2;
const int DEBUG_DIRECT = 3;
const int DEBUG_SPECULAR = 4;
const int DEBUG_ALBEDO = 5;
const int DEBUG_SUBSURFACE = 6;
const int DEBUG_PROBE = 7;
const int DEBUG_SPLIT = 8;
const int DEBUG_MOTES = 9;

int debugTerm() {
    return int(state(SLOT_DEBUG_TERM));
}

// The sky intensity of the lighting around the camera, which scales the sky probe (skyReflectionWeight).
float skyIntensity() {
    return state(SLOT_SKY_INTENSITY);
}
