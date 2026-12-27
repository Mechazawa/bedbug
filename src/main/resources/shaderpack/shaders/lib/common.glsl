// Helpers every stage shares.

// The leaves' id in block.properties.
const int LEAVES = 10002;
// Every add-on block's id in block.properties, which VibrantPack writes. Only an add-on block's
// sidecars carry Bedbug's own marks: a labPBR resource pack's `_n` holds ambient occlusion in blue and
// its `_s` porosity in blue under 65.
const int ADDON_BLOCK = 10200;
// The point lights' ids, which VibrantPack writes too: a block of the game's is GAME_POINT_LIGHT and
// the index of its colour in pointLightColours, an add-on block ADDON_POINT_LIGHT and the index.
const int GAME_POINT_LIGHT = 10100;
const int ADDON_POINT_LIGHT = 10300;
// How many colours pointLightColours holds; index 0 is none.
const int POINT_LIGHT_COLOURS = 64;

bool isAddonBlock(int id) {
    return id == ADDON_BLOCK || id > ADDON_POINT_LIGHT && id < ADDON_POINT_LIGHT + POINT_LIGHT_COLOURS;
}

// The index of the colour of the point light block `id` stands for, or 0 for a block that is none.
int pointLightIndex(int id) {
    int index = id >= ADDON_POINT_LIGHT ? id - ADDON_POINT_LIGHT : id - GAME_POINT_LIGHT;
    return index >= 1 && index < POINT_LIGHT_COLOURS ? index : 0;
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

