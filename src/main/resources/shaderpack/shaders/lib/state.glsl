// What the active add-ons state, written by Bedbug every client tick into one row of texels, each
// holding a float as its four bytes in memory order. VibrantPack.state names the slots.
uniform sampler2D vibrantState;

// The bits of slot 0, in the order VibrantVisuals declares its options.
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
    return (int(state(0)) & (1 << part)) != 0;
}

// The volumetric air: x max density per block, y zero density height, z max density height, w 1
// where uniform. No air has a max density of nothing.
vec4 airDensity() {
    return vec4(state(1), state(2), state(3), state(4));
}

vec3 airAlbedo() {
    return stateVec3(5);
}

float airPhaseG() {
    return state(8);
}

float airExtinction() {
    return state(9);
}

// The sun's or the moon's radiance, π times Java's sky light colour and factor.
vec3 directionalLight() {
    return stateVec3(10);
}

// The light the air takes from all around, VolumetricFogPass.ambient in linear light.
vec3 airAmbient() {
    return stateVec3(38);
}

// The water of the camera's biome, as WaterFrame holds it; slot 13 is 1 where a pack states any.
bool waterStated() {
    return state(13) > 0.5;
}

vec3 waterExtinction() {
    return stateVec3(14);
}

vec3 waterAlbedo() {
    return stateVec3(17);
}

float waterVolumeExtinction() {
    return state(20);
}

float waterReach() {
    return state(21);
}

// The water's Henyey-Greenstein asymmetry.
float waterPhaseG() {
    return state(41);
}

// The sky's light from all around the water scatters, per channel (WaterFrame.Light).
vec3 waterAmbient() {
    return stateVec3(118);
}

// The lowest block WaterLight's image holds, which holds 80 blocks from there in each axis.
vec3 waterLightCorner() {
    return stateVec3(123);
}

// The corner of the lattice WaterBiomes' map is centred on, x and z in blocks.
vec2 waterBiomesOrigin() {
    return vec2(state(217), state(218));
}

// Reflections.Mode, by its ordinal.
const int REFLECTIONS_OFF = 0;
const int REFLECTIONS_PROBE = 1;
const int REFLECTIONS_SCREEN_SPACE = 2;
const int REFLECTIONS_RAY_TRACED = 3;

int reflections() {
    return int(state(37) + 0.5);
}

// The numbers of the quality settings, from slot 56: the number of shadow cascades (shadow.glsl reads
// them), the air's depth slices, the block light quality, and the reflections' march steps, halvings
// and sky probe samples.
int airSlices() {
    return int(state(57) + 0.5);
}

// BlockLightQuality, by its ordinal.
const int BLOCK_LIGHT_STANDARD = 0;
const int BLOCK_LIGHT_VOLUMETRIC = 1;
const int BLOCK_LIGHT_POINT = 2;
const int BLOCK_LIGHT_SHADOWED = 3;

int blockLightQuality() {
    return int(state(58) + 0.5);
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

int marchSteps() {
    return int(state(59) + 0.5);
}

int marchHalvings() {
    return int(state(60) + 0.5);
}

int probeSamples() {
    return int(state(61) + 0.5);
}

struct Waves {
    bool enabled;
    float depth, frequency, frequencyScaling, mixFactor, octaves, pull, shape, speed, speedScaling;
};

Waves waves() {
    return Waves(state(22) > 0.5, state(23), state(24), state(25), state(26), state(27), state(28), state(29),
        state(30), state(31));
}

struct Caustics {
    bool enabled;
    float frameLength, power, scale, frames;
};

// `frames` is the number of square frames in the caustics texture shown, a pack's own or Bedbug's,
// 0 where none could be read.
Caustics caustics() {
    return Caustics(state(32) > 0.5, state(33), state(34), state(35), state(36));
}

// `emissive.desaturation` of the lighting around the camera: how far a glowing pixel's light is mixed toward grey.
float emissiveDesaturation() {
    return state(43);
}

// The active packs' shadows/global.json: the cells a block is cut into along each side, which a
// surface is lit at the middle of, and whether a shadow is read with one compare.
float shadowTexels() {
    return state(44);
}

bool blockyShadows() {
    return state(45) > 0.5;
}

// Whether `final` hands the frame to the colour grade through encodeFrame (VibrantPack.encodesFrames).
bool frameEncoded() {
    return state(46) > 0.5;
}

// Bedrock's ambient terms: the sky ambient's colour (slots 111 to 113) and strength in lux, the camera's
// sky light as Bedrock eases it, and the ambient floor's colour (bytes over 255) and lux.
vec4 skyAmbient() {
    return vec4(state(111), state(112), state(113), state(47));
}

float cameraSky() {
    return state(48);
}

vec4 ambientFloor() {
    return vec4(stateVec3(49), state(52));
}

// Bedrock's directional light in Java's terms, as LightingDefinition.directional gives it: the colour
// of the sun or the moon, whichever is the light, times slot 62, its lux over 100, where Java's whole
// sky light at noon is Bedrock's 100 lux sun. `light` is Java's sky light at a level and `full` its
// whole sky light now, so a place Java's sky light reaches less takes less of it.
vec3 directionalHue(vec3 light, vec3 full) {
    const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
    vec3 hue = stateVec3(53);
    float fullLuminance = max(dot(full, LUMA), 1e-6);
    vec3 tint = dot(hue, LUMA) > 0.0 ? hue : full / fullLuminance;
    return tint * state(62) * (dot(light, LUMA) / fullLuminance);
}

// Whether the colour grade reads the frame as the scene light `generic` shows at the reference exposure
// (AutoExposure.REFERENCE), and that curve (post_chain.glsl's contrast, scale, offset, crosstalk), its
// cross saturation and the reference exposure.
bool gradeReadsScene() {
    return state(104) > 0.5;
}

vec4 genericCurveNumbers() {
    return vec4(state(105), state(106), state(107), state(108));
}

float genericCrossSaturation() {
    return state(109);
}

float referenceExposure() {
    return state(110);
}

// Bedrock's cloud colour at this moment and in this weather (CloudLight.colour).
vec3 cloudColour() {
    return stateVec3(114);
}

// Where the water fog the camera is in starts and ends, in blocks (PlayerFog.water); an end of nothing
// where no pack states one.
vec2 waterFogDistances() {
    return vec2(state(121), state(122));
}

// Where the fog Bedbug painted the frame with starts and ends, in blocks: the air fog blended down the
// fog stack and mixed toward the weather fog by the weather weight, or the lava or powder snow fog the
// camera is in. An end of nothing where the frame keeps the game's own fog.
vec2 paintedFogDistances() {
    return vec2(state(146), state(147));
}

// Where Bedrock starts to fog a cloud, as a share past 0.9 of this distance (CloudLight.fogReach).
float cloudFogReach() {
    return state(117);
}

// The under-water motes' ten layers (MoteDrift.slots): where `layer`'s field starts, each axis from
// nothing to 30 blocks, and the unit way it drifts, nothing where it stands still.
vec3 motePlace(int layer) {
    return stateVec3(157 + 6 * layer);
}

vec3 moteHeading(int layer) {
    return stateVec3(160 + 6 * layer);
}

// Whether the sky rows hold Bedrock's End sky (EndSky).
bool endSkyDrawn() {
    return state(219) > 0.5;
}

// Bedrock's StarsColor (StarsColour), 0.5 on a clear night and nothing by day or once the rain
// level reaches a third.
float starsColour() {
    return state(220);
}

// Whether the directional light is the End flash (VibrantPack). Bedrock cuts no flash where the sky
// light is nothing (DirectionalLightSkyLightHeuristicToggles is off in the End).
bool endFlashLight() {
    return state(221) > 0.5;
}

// The lighting term VibrantDebug draws in place of every lit pixel, its ordinal; nothing draws none.
const int DEBUG_SKY = 1;
const int DEBUG_AMBIENT = 2;
const int DEBUG_DIRECT = 3;
const int DEBUG_SPECULAR = 4;
const int DEBUG_ALBEDO = 5;
const int DEBUG_SUBSURFACE = 6;
const int DEBUG_PROBE = 7;
const int DEBUG_SPLIT = 8;

int debugTerm() {
    return int(state(229));
}

// The sky intensity of the lighting around the camera, which scales the sky probe (skyReflectionWeight).
float skyIntensity() {
    return state(230);
}
