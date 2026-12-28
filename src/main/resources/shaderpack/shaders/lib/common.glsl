// Helpers every stage shares.

// The leaves' id in block.properties.
const int LEAVES = 10002;
// Every add-on block's id in block.properties, which VibrantPackFiles writes. Only an add-on block's
// sidecars carry Bedbug's own marks: a labPBR resource pack's `_n` holds ambient occlusion in blue and
// its `_s` porosity in blue under 65.
const int ADDON_BLOCK = 10200; // VibrantPackFiles.ADDON_BLOCK
// A block a lighting file decides, which VibrantPack names in block.properties as LIGHT_BLOCK, plus
// 100 times its flags, plus the index of its colour in pointLightColours: LIGHT_ADDON for an add-on
// block, LIGHT_POINT for a point light and LIGHT_TINTED for one whose static block light takes the colour.
const int LIGHT_BLOCK = 11000;
const int LIGHT_ADDON = 1;
const int LIGHT_POINT = 2;
const int LIGHT_TINTED = 4;
// How many colours pointLightColours holds; index 0 is none.
const int POINT_LIGHT_COLOURS = 64; // PointLightBlocks.COLOURS

// The flags of the block `id` stands for, none for a block no lighting file decides.
int lightFlags(int id) {
    return id >= LIGHT_BLOCK && id < LIGHT_BLOCK + 800 ? (id - LIGHT_BLOCK) / 100 : 0;
}

// The index of the colour of the block `id` stands for, 0 for a block no lighting file decides.
int lightColourIndex(int id) {
    return lightFlags(id) == 0 ? 0 : (id - LIGHT_BLOCK) % 100;
}

bool isAddonBlock(int id) {
    return id == ADDON_BLOCK || (lightFlags(id) & LIGHT_ADDON) != 0;
}

// Java's own shade of a face by the way it turns: 1 up, 0.5 down, 0.8 north and south, 0.6 east and
// west, mixed by the normal's squared parts for a face between them.
float javaShade(vec3 normal) {
    vec3 squared = normal * normal;
    return squared.x * 0.6 + squared.z * 0.8 + squared.y * (normal.y > 0.0 ? 1.0 : 0.5);
}

vec2 octahedral(vec3 normal) {
    normal /= abs(normal.x) + abs(normal.y) + abs(normal.z);
    vec2 folded = normal.z >= 0.0 ? normal.xy : (1.0 - abs(normal.yx)) * sign(normal.xy);
    return folded * 0.5 + 0.5;
}

vec3 fromOctahedral(vec2 encoded) {
    encoded = encoded * 2.0 - 1.0;
    vec3 normal = vec3(encoded, 1.0 - abs(encoded.x) - abs(encoded.y));
    if (normal.z < 0.0) normal.xy = (1.0 - abs(normal.yx)) * sign(normal.xy);
    return normalize(normal);
}

