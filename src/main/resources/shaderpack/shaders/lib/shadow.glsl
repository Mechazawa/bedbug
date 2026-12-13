// The sun's shadow map, distorted so its texels are smallest at the camera.
const int shadowMapResolution = 2048;
const float shadowDistance = 128.0;
const bool shadowHardwareFiltering = true;

uniform sampler2DShadow shadowtex0;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;

vec3 shadowDistort(vec3 clip) {
    float stretch = length(clip.xy) * 0.85 + 0.15;
    return vec3(clip.xy / stretch, clip.z * 0.5);
}

vec3 shadowPoint(vec3 playerPosition) {
    vec4 clip = shadowProjection * (shadowModelView * vec4(playerPosition, 1.0));
    return shadowDistort(clip.xyz / clip.w) * 0.5 + 0.5;
}

// Bedrock's pixel aligned shading (QuantizationParameters in its deferred and forward shaders): the
// point a surface is lit at moves to the middle of the cell of `cell` blocks it lies in, within the
// plane of its face, so each texel of a block's face takes one shadow and one light. `camera` is the
// camera's position, whose own part of the grid keeps the arithmetic small.
vec3 texelCentre(vec3 playerPosition, vec3 worldFace, vec3 camera, float cell) {
    vec3 toCentre = vec3(cell * 0.5) - mod(mod(camera, cell) + playerPosition, cell);
    return playerPosition + toCentre - worldFace * dot(toCentre, worldFace);
}

// The cascade of Shadow Quality that reads the map at a view depth: the first whose reach holds
// it. Bedrock picks the first of its cascade boxes holding the point; Java has one map, and the boxes
// are built round slices of the view, so the slice decides here. `bias` and `slope` are in blocks of
// light space depth, `taps` the filter's taps across.
struct ShadowCascade {
    float bias;
    float slope;
    int taps;
};

ShadowCascade shadowCascade(float viewDepth) {
    const int FIRST = 126;
    int last = max(int(state(56) + 0.5), 1) - 1;
    int index = 0;
    while (index < last && viewDepth > state(FIRST + 4 * index)) index++;
    int at = FIRST + 4 * index;
    return ShadowCascade(state(at + 1), state(at + 2), int(state(at + 3) + 0.5));
}

// Bedrock fades the shadow to lit by smoothstep(120, 128, -viewZ).
float shadowFade(float viewDepth) {
    return smoothstep(shadowDistance - 8.0, shadowDistance, viewDepth);
}

// Java's clouds, as they shade the sun. Bedrock draws its clouds into a layer of its shadow cascades
// and dims the light by min(1, max(f, 0.6)), f the share of its filter's taps no cloud covers. Java's
// clouds are not in Iris's shadow pass, so the cells of Java's cloud texture are read where the way
// to the light crosses the slab: a texel is a cell of 12 blocks, one whose alpha is 10 or more holds a
// cloud, and the cells drift as CloudRenderer moves them. A cell's edge fades over the width
// VibrantPack hands on, the cloud filter's taps across.
uniform sampler2D cloudCells;

const float CLOUD_CELL = 12.0;
const float CLOUD_THICKNESS = 4.0;
const float CLOUD_SHADE = 0.6;

bool cloudsShade() {
    return state(142) > 0.5;
}

float cloudCellAt(ivec2 cell, ivec2 size) {
    return texelFetch(cloudCells, ivec2(mod(vec2(cell), vec2(size))), 0).a >= 10.0 / 255.0 ? 1.0 : 0.0;
}

float cloudCover(vec2 worldXZ) {
    ivec2 size = textureSize(cloudCells, 0);
    vec2 cell = vec2(worldXZ.x / CLOUD_CELL + state(143), (worldXZ.y + 3.96) / CLOUD_CELL) - 0.5;
    vec2 corner = floor(cell);
    vec2 across = clamp((fract(cell) - 0.5) * CLOUD_CELL / max(state(145), 1e-3) + 0.5, 0.0, 1.0);
    ivec2 at = ivec2(corner);
    float near = mix(cloudCellAt(at, size), cloudCellAt(at + ivec2(1, 0), size), across.x);
    float far = mix(cloudCellAt(at + ivec2(0, 1), size), cloudCellAt(at + ivec2(1, 1), size), across.x);
    return mix(near, far, across.y);
}

// The light the clouds let through to `world`, read at `samples` points along the way to the light
// through the slab, the most covered deciding. A cell is 12 blocks across, so points no more than six
// blocks apart meet every cell the way crosses.
float cloudShadeAt(vec3 world, vec3 towardLight, int samples) {
    if (!cloudsShade() || towardLight.y <= 1e-3) return 1.0;
    float bottom = state(144);
    float top = bottom + CLOUD_THICKNESS;
    if (world.y >= top) return 1.0;
    float from = max(bottom, world.y);
    vec2 slope = towardLight.xz / towardLight.y;
    int count = samples > 1 ? clamp(int(ceil(length(slope) * (top - from) / 6.0)) + 1, 2, samples) : 1;
    float cover = 0.0;
    for (int k = 0; k < count; k++) {
        float height = count > 1 ? mix(from, top, float(k) / float(count - 1)) : 0.5 * (from + top);
        cover = max(cover, cloudCover(world.xz + slope * (height - world.y)));
    }
    return max(1.0 - cover, CLOUD_SHADE);
}

// How much of the directional light reaches a point on a surface, as Bedrock's deferred shading reads
// its cascades. `shadowDirection` is the way the light travels, and nl = max(N . shadowDirection, 0),
// so a face turned toward the light takes nl = 0: the whole normal offset of 0.065 (1 - nl) blocks
// and the depth bias b + s tan(acos(max(nl, 0.04))) of its cascade, moved toward the light. Then as
// many bilinear compares a texel apart across and down as the cascade's filter takes, laid out as
// Bedrock lays them, or under blocky shadows one compare of the nearest texel.
const float SHADOW_NORMAL_OFFSET = 0.065;
const float SHADOW_SLOPE_FLOOR = 0.04;

float sunVisibility(vec3 playerPosition, vec3 worldNormal, vec3 towardLight, float viewDepth, bool blocky) {
    float nl = max(-dot(worldNormal, towardLight), 0.0);
    ShadowCascade cascade = shadowCascade(viewDepth);
    float slopeCosine = max(nl, SHADOW_SLOPE_FLOOR);
    float bias = cascade.bias + cascade.slope * sqrt(1.0 - slopeCosine * slopeCosine) / slopeCosine;
    vec3 point = shadowPoint(playerPosition + worldNormal * SHADOW_NORMAL_OFFSET * (1.0 - nl) + towardLight * bias);
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return 1.0;
    float fade = shadowFade(viewDepth);
    if (blocky) {
        vec2 texel = (floor(point.xy * float(shadowMapResolution)) + 0.5) / float(shadowMapResolution);
        return mix(texture(shadowtex0, vec3(texel, point.z)), 1.0, fade);
    }
    int taps = max(cascade.taps, 1);
    float lit = 0.0;
    for (int y = 0; y < taps; y++) {
        for (int x = 0; x < taps; x++) {
            vec2 offset = vec2(x, y) - float(taps / 2) + 0.5;
            lit += texture(shadowtex0, point + vec3(offset / float(shadowMapResolution), 0.0));
        }
    }
    return mix(lit / float(taps * taps), 1.0, fade);
}

// The same for a point in the air, which has no surface to leave: Bedrock's volume reads its cascades
// with an N.L of one, so no normal offset and the cascade's bias alone. It filters each froxel over
// several taps and frames; a march per pixel takes one bilinear compare a step, and its ordered
// offsets spread the samples over the pixels around. The clouds are read once, in the slab's middle.
float airVisibility(vec3 playerPosition, float viewDepth, vec3 world, vec3 towardLight) {
    float clouds = cloudShadeAt(world, towardLight, 1);
    vec3 point = shadowPoint(playerPosition + towardLight * shadowCascade(viewDepth).bias);
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return clouds;
    return mix(texture(shadowtex0, point), 1.0, shadowFade(viewDepth)) * clouds;
}

// How much of the directional light reaches a surface point, as Bedrock's deferred shading decides it:
// none where its sky light is nothing (DirectionalLightSkyLightHeuristicToggles), and under Sun Shadows
// none on a face turned from the light and otherwise what the shadow map and the clouds let through.
// A level of L sits at (L + 0.5) / 16 of `skyCoord`, so the floor of sixteen times it is the level
// whatever the target's rounding. The sun moves in the plane across east and west, so a face looking north or
// south lies in its plane, where a 16 bit encoding of the face normal gives the cosine either sign by
// up to 5e-5 depending on the view; such a face counts as turned toward the light, as Bedrock, which
// tests no face, lets its shadow map decide there.
float sunReach(vec3 playerPosition, vec3 worldFace, vec3 worldNormal, vec3 towardLight, float viewDepth,
    float skyCoord, vec3 world) {
    const float FACE_EDGE_ON = 1e-3;
    if (floor(skyCoord * 16.0) <= 0.0) return 0.0;
    if (!partOn(PART_SUN_SHADOWS)) return 1.0;
    if (dot(worldFace, towardLight) <= -FACE_EDGE_ON) return 0.0;
    return sunVisibility(playerPosition, worldNormal, towardLight, viewDepth, blockyShadows())
        * cloudShadeAt(world, towardLight, 8);
}
