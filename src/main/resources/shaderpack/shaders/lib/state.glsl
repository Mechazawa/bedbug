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
