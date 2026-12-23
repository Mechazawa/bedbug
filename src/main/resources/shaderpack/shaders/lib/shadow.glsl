// The sun's shadow map as nested square rings round one centre, each with texels of its own size,
// a power of two of a block, so a ring is a uniform map like one of Bedrock's cascades. Across each
// axis the map holds ring 0 at 1/32 of a block out to 32 blocks from the centre, ring 1 at 1/16 out to
// 64 and ring 2 at 1/8 out to 128, 2048 texels either way: 4096 across in all. A point's place in the
// map is worked out per axis, so a ring's texels lie on a lattice of whole texels of its own in the
// light's frame. The centre stands on that lattice for the coarsest ring, and so for every ring: a
// point 1/8 of a block apart in the light's frame, which moves the centre by whole texels as the
// camera moves and leaves every shadow where it was. The shader including this declares
// gbufferModelViewInverse first (screen.glsl does), whose third column is the camera's back, and
// cloud_cells.glsl.
//
// An Iris that draws shadow cascades (IRIS_FEATURE_SHADOW_CASCADES, asked for in shaders.properties)
// draws Bedrock's four cascades instead, each into a tile of 2048 texels of the map with its own
// orthographic box round the sphere of its slice of view depth, its centre snapped to its own texels.
// The rings then go unused: a point is read in the first cascade whose box holds it.
const int shadowMapResolution = 4096;
const float shadowDistance = 128.0;
const bool shadowHardwareFiltering = true;
// shadowtex1 holds the same depths as shadowtex0 (shadow_water draws nothing) and is read as depths.
const bool shadowHardwareFiltering1 = false;

uniform sampler2DShadow shadowtex0;
uniform sampler2D shadowtex1;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
uniform ivec3 cameraPositionInt;
uniform vec3 cameraPositionFract;

const float SHADOW_FINEST_TEXEL = 1.0 / 32.0;
const float SHADOW_RING_REACH[3] = float[3](32.0, 64.0, 128.0);
const float SHADOW_COARSEST_TEXEL = 1.0 / 8.0;
// The lattice is laid from a world point on a grid of 1024 blocks near the camera, which keeps the
// arithmetic in floats exact enough; crossing a line of that grid moves the lattice once.
const int SHADOW_ANCHOR_BITS = 10;

#ifdef IRIS_FEATURE_SHADOW_CASCADES
// The cascade the shadow pass is drawing, and each cascade's projection after shadowModelView (depth
// from -1 to 1) and its tile of the map (corner and size, 0 to 1 across the map).
uniform int shadowCascade;
uniform int shadowCascadeCount;
uniform mat4 shadowCascadeProjection0;
uniform mat4 shadowCascadeProjection1;
uniform mat4 shadowCascadeProjection2;
uniform mat4 shadowCascadeProjection3;
uniform vec4 shadowCascadeArea0;
uniform vec4 shadowCascadeArea1;
uniform vec4 shadowCascadeArea2;
uniform vec4 shadowCascadeArea3;
// The part of each cascade's tile Iris drew, its low and high corner from 0 to 1 across the tile. An Iris
// that draws every tile whole and hands no bounds over leaves them at nothing, which is read as the whole tile.
uniform vec4 shadowCascadeBounds0;
uniform vec4 shadowCascadeBounds1;
uniform vec4 shadowCascadeBounds2;
uniform vec4 shadowCascadeBounds3;
// What a filter's taps and the normal offset reach past a point, in texels of a tile; Iris draws 12 past the view.
const float SHADOW_BOUNDS_INSET = 6.0 / 2048.0;

mat4 cascadeProjection(int cascade) {
    return cascade == 0 ? shadowCascadeProjection0 : cascade == 1 ? shadowCascadeProjection1
        : cascade == 2 ? shadowCascadeProjection2 : shadowCascadeProjection3;
}

vec4 cascadeArea(int cascade) {
    return cascade == 0 ? shadowCascadeArea0 : cascade == 1 ? shadowCascadeArea1
        : cascade == 2 ? shadowCascadeArea2 : shadowCascadeArea3;
}

vec4 cascadeBounds(int cascade) {
    vec4 bounds = cascade == 0 ? shadowCascadeBounds0 : cascade == 1 ? shadowCascadeBounds1
        : cascade == 2 ? shadowCascadeBounds2 : shadowCascadeBounds3;
    return bounds.z > bounds.x ? bounds : vec4(0.0, 0.0, 1.0, 1.0);
}

// The first cascade whose box holds a point of the player's space in the part of its tile that was drawn, or
// the count when none does.
int cascadeHolding(vec3 playerPosition) {
    vec4 lightView = shadowModelView * vec4(playerPosition, 1.0);
    for (int cascade = 0; cascade < shadowCascadeCount; cascade++) {
        vec3 clip = (cascadeProjection(cascade) * lightView).xyz;
        if (any(greaterThan(abs(clip), vec3(1.0)))) continue;
        vec4 bounds = cascadeBounds(cascade);
        vec2 within = clip.xy * 0.5 + 0.5;
        // A cascade drawn whole holds the point up to its edge; one drawn in part only inside what was drawn.
        if (bounds == vec4(0.0, 0.0, 1.0, 1.0) || (all(greaterThanEqual(within, bounds.xy + SHADOW_BOUNDS_INSET))
            && all(lessThanEqual(within, bounds.zw - SHADOW_BOUNDS_INSET)))) return cascade;
    }
    return shadowCascadeCount;
}

// A point of the player's space in cascade `cascade`'s tile of the map, as a map coordinate and a
// depth; (-1, -1, -1) outside its box, which every reader takes as lit.
vec3 cascadePoint(vec3 playerPosition, int cascade) {
    if (cascade >= shadowCascadeCount) return vec3(-1.0);
    vec3 clip = (cascadeProjection(cascade) * (shadowModelView * vec4(playerPosition, 1.0))).xyz;
    if (any(greaterThan(abs(clip), vec3(1.0)))) return vec3(-1.0);
    vec4 area = cascadeArea(cascade);
    return vec3(area.xy + (clip.xy * 0.5 + 0.5) * area.zw, clip.z * 0.5 + 0.5);
}

// A map coordinate held inside cascade `cascade`'s tile by half a texel, so a filter's tap never reads
// the tile beside it.
vec2 inCascadeTile(vec2 at, int cascade) {
    vec4 area = cascadeArea(cascade);
    float inset = 0.5 / float(shadowMapResolution);
    return clamp(at, area.xy + inset, area.xy + area.zw - inset);
}
#endif

vec3 viewForward() {
    return -gbufferModelViewInverse[2].xyz;
}

// The rings' centre in the light's view space: the camera moved ahead along the view by the middle of
// the first cascade's slice of view depth, as Bedrock centres its first cascade, then back onto the
// coarsest ring's lattice. The lattice is fixed in the world: a world point's place on it is its
// position from the anchor turned into the light's frame.
vec2 shadowRingCentre() {
    ivec3 anchor = (cameraPositionInt >> SHADOW_ANCHOR_BITS) << SHADOW_ANCHOR_BITS;
    vec3 ahead = viewForward() * state(148);
    vec2 centre = (mat3(shadowModelView) * (vec3(cameraPositionInt - anchor) + cameraPositionFract + ahead)).xy;
    return shadowModelView[3].xy + (mat3(shadowModelView) * ahead).xy - mod(centre, SHADOW_COARSEST_TEXEL);
}

// The texels from the centre a point `blocks` from it along one axis lies at, ring by ring. Past the
// last ring the outermost texel goes on, so a triangle reaching past the map stays straight.
float shadowRingTexels(float blocks) {
    float texels = 0.0;
    float inner = 0.0;
    float texel = SHADOW_FINEST_TEXEL;
    for (int ring = 0; ring < 3; ring++) {
        float outer = ring == 2 ? 1e9 : SHADOW_RING_REACH[ring];
        texels += clamp(blocks - inner, 0.0, outer - inner) / texel;
        inner = outer;
        texel *= 2.0;
    }
    return texels;
}

float shadowRingBlocks(float texels) {
    float blocks = 0.0;
    float inner = 0.0;
    float texel = SHADOW_FINEST_TEXEL;
    float passed = 0.0;
    for (int ring = 0; ring < 3; ring++) {
        float outer = ring == 2 ? 1e9 : SHADOW_RING_REACH[ring];
        float span = (outer - inner) / texel;
        blocks += clamp(texels - passed, 0.0, span) * texel;
        passed += span;
        inner = outer;
        texel *= 2.0;
    }
    return blocks;
}

// A point of the light's view space (in blocks) in the map's clip space: across by the rings, the
// light's clip depth halved, as the map holds more depth than Iris's projection gives it.
vec3 shadowClip(vec3 lightView) {
    vec2 fromCentre = lightView.xy - shadowRingCentre();
    vec2 texels = sign(fromCentre) * vec2(shadowRingTexels(abs(fromCentre.x)), shadowRingTexels(abs(fromCentre.y)));
    float depth = (shadowProjection * vec4(lightView, 1.0)).z;
    return vec3(texels / (0.5 * float(shadowMapResolution)), depth * 0.5);
}

// The light's view space across the map at a place of its clip space.
vec2 shadowLightViewAcross(vec2 clip) {
    vec2 texels = clip * (0.5 * float(shadowMapResolution));
    return sign(texels) * vec2(shadowRingBlocks(abs(texels.x)), shadowRingBlocks(abs(texels.y))) + shadowRingCentre();
}

vec3 shadowPoint(vec3 playerPosition) {
    return shadowClip((shadowModelView * vec4(playerPosition, 1.0)).xyz) * 0.5 + 0.5;
}

// Bedrock's pixel aligned shading (QuantizationParameters in its deferred and forward shaders): the
// point a surface is lit at moves to the middle of the cell of `cell` blocks it lies in, within the
// plane of its face, so each texel of a block's face takes one shadow and one light. `camera` is the
// camera's position, whose own part of the grid keeps the arithmetic small.
vec3 texelCentre(vec3 playerPosition, vec3 worldFace, vec3 camera, float cell) {
    vec3 toCentre = vec3(cell * 0.5) - mod(mod(camera, cell) + playerPosition, cell);
    return playerPosition + toCentre - worldFace * dot(toCentre, worldFace);
}

// The cascade of Shadow Quality whose numbers a point takes, as Bedrock picks it (FINDINGS-RE section
// 51.2): the first whose box holds the point. A box is centred on the camera plus its forward way times
// the middle of the cascade's slice of view depth and reaches its half width either side across the
// light, its half width beyond the centre along the way the light travels, and 256 blocks plus its
// half width the other way. On the rings only the bias, the slope and the filter follow the box; with
// Iris's cascades the box is the cascade's own and the point is read in its tile. A point no box holds
// takes the last cascade's numbers. `bias` and `slope` are in blocks of light space
// depth, `taps` the filter's taps across.
struct ShadowCascade {
    float bias;
    float slope;
    int taps;
    int index;
};

bool inShadowBox(vec3 playerPosition, vec3 centre, float halfWidth) {
    vec3 offset = mat3(shadowModelView) * (playerPosition - centre);
    float travelled = -offset.z;
    return max(abs(offset.x), abs(offset.y)) <= halfWidth && travelled <= halfWidth
        && travelled >= -(2.0 * shadowDistance + halfWidth);
}

ShadowCascade shadowCascadeAt(vec3 playerPosition) {
    const int FIRST = 126;
    const int BOXES = 148;
    int last = max(int(state(56) + 0.5), 1) - 1;
#ifdef IRIS_FEATURE_SHADOW_CASCADES
    int held = cascadeHolding(playerPosition);
    int index = min(held, last);
#else
    vec3 forward = viewForward();
    int index = 0;
    while (index < last && !inShadowBox(playerPosition, forward * state(BOXES + 2 * index),
        state(BOXES + 2 * index + 1))) index++;
    int held = index;
#endif
    int at = FIRST + 4 * index;
    return ShadowCascade(state(at + 1), state(at + 2), int(state(at + 3) + 0.5), held);
}

// A point of the player's space in the map for the cascade picked for it.
vec3 shadowPointIn(vec3 playerPosition, ShadowCascade cascade) {
#ifdef IRIS_FEATURE_SHADOW_CASCADES
    return cascadePoint(playerPosition, cascade.index);
#else
    return shadowPoint(playerPosition);
#endif
}

vec2 shadowTap(vec2 at, ShadowCascade cascade) {
#ifdef IRIS_FEATURE_SHADOW_CASCADES
    return inCascadeTile(at, cascade.index);
#else
    return at;
#endif
}

// Bedrock fades the shadow to lit by smoothstep(120, 128, -viewZ).
float shadowFade(float viewDepth) {
    return smoothstep(shadowDistance - 8.0, shadowDistance, viewDepth);
}

// Java's clouds (cloud_cells.glsl), as they shade the sun. Bedrock draws its clouds into a layer of its
// shadow cascades, an orthographic box 300.26 blocks either side of the camera plus 64 blocks along its
// forward way, and dims the light by min(1, max(f, 0.6)), f the share of its filter's taps no cloud
// covers (FINDINGS-RE section 51.2). Surfaces and the water's sun glint take 9 taps across, the air 4.
// Java's clouds are not in Iris's shadow pass, so the cells of Java's cloud texture are read where the
// way to the light crosses the slab. A cell's edge fades over `edge` blocks, the filter's taps across at
// the layer's texel.
const float CLOUD_SHADE = 0.6;
const float CLOUD_LAYER_HALF_WIDTH = 300.26;
const float CLOUD_LAYER_AHEAD = 64.0;

bool cloudsShade() {
    return state(142) > 0.5;
}

float surfaceCloudEdge() {
    return state(145);
}

float airCloudEdge() {
    return state(156);
}

float cloudCover(vec2 worldXZ, float edge) {
    ivec2 size = textureSize(cloudCells, 0);
    vec2 cell = cloudGrid(worldXZ) - 0.5;
    vec2 corner = floor(cell);
    vec2 across = clamp((fract(cell) - 0.5) * CLOUD_CELL / max(edge, 1e-3) + 0.5, 0.0, 1.0);
    ivec2 at = ivec2(corner);
    float near = mix(cloudCellAt(at, size), cloudCellAt(at + ivec2(1, 0), size), across.x);
    float far = mix(cloudCellAt(at + ivec2(0, 1), size), cloudCellAt(at + ivec2(1, 1), size), across.x);
    return mix(near, far, across.y);
}

// The light the clouds let through to `world` (`playerPosition` from the camera), read at `samples`
// points along the way to the light through the slab, the most covered deciding. A cell is 16 blocks
// across, so points no more than six blocks apart meet every cell the way crosses. A point outside the
// layer's box across the light takes no cloud shadow.
float cloudShadeAt(vec3 playerPosition, vec3 world, vec3 towardLight, int samples, float edge) {
    if (!cloudsShade() || towardLight.y <= 1e-3) return 1.0;
    vec2 across = (mat3(shadowModelView) * (playerPosition - viewForward() * CLOUD_LAYER_AHEAD)).xy;
    if (max(abs(across.x), abs(across.y)) > CLOUD_LAYER_HALF_WIDTH) return 1.0;
    float bottom = cloudBottom();
    float top = bottom + CLOUD_THICKNESS;
    if (world.y >= top) return 1.0;
    float from = max(bottom, world.y);
    vec2 slope = towardLight.xz / towardLight.y;
    int count = samples > 1 ? clamp(int(ceil(length(slope) * (top - from) / 6.0)) + 1, 2, samples) : 1;
    float cover = 0.0;
    for (int k = 0; k < count; k++) {
        float height = count > 1 ? mix(from, top, float(k) / float(count - 1)) : 0.5 * (from + top);
        cover = max(cover, cloudCover(world.xz + slope * (height - world.y), edge));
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
    vec3 offset = playerPosition + worldNormal * SHADOW_NORMAL_OFFSET * (1.0 - nl);
    ShadowCascade cascade = shadowCascadeAt(offset);
    float slopeCosine = max(nl, SHADOW_SLOPE_FLOOR);
    float bias = cascade.bias + cascade.slope * sqrt(1.0 - slopeCosine * slopeCosine) / slopeCosine;
    vec3 point = shadowPointIn(offset + towardLight * bias, cascade);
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
            lit += texture(shadowtex0, vec3(shadowTap(point.xy + offset / float(shadowMapResolution), cascade), point.z));
        }
    }
    return mix(lit / float(taps * taps), 1.0, fade);
}

// The same for a point in the air, which has no surface to leave: Bedrock's volume reads its cascades
// with an N.L of one, so no normal offset and the cascade's bias alone. It filters each froxel over
// several taps and frames; a march per pixel takes one bilinear compare a step, and its ordered
// offsets spread the samples over the pixels around. The clouds are read once, in the slab's middle,
// with the air's edge.
float airVisibility(vec3 playerPosition, float viewDepth, vec3 world, vec3 towardLight) {
    float clouds = cloudShadeAt(playerPosition, world, towardLight, 1, airCloudEdge());
    ShadowCascade cascade = shadowCascadeAt(playerPosition);
    vec3 point = shadowPointIn(playerPosition + towardLight * cascade.bias, cascade);
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return clouds;
    return mix(texture(shadowtex0, point), 1.0, shadowFade(viewDepth)) * clouds;
}

// How much of the directional light reaches a surface point, as Bedrock's deferred shading decides it:
// none where its sky light is nothing (DirectionalLightSkyLightHeuristicToggles) unless the light is
// the End flash, and under Sun Shadows
// none on a face turned from the light and otherwise what the shadow map and the clouds let through.
// A level of L sits at (L + 0.5) / 16 of `skyCoord`, so the floor of sixteen times it is the level
// whatever the target's rounding. The sun moves in the plane across east and west, so a face looking north or
// south lies in its plane, where a 16 bit encoding of the face normal gives the cosine either sign by
// up to 5e-5 depending on the view; such a face counts as turned toward the light, as Bedrock, which
// tests no face, lets its shadow map decide there.
// A texel that scatters light under its surface takes no face test: the wrap of its diffuse term
// reaches past the edge-on cosine, and Bedrock lets the shadow map decide.
float sunReach(vec3 playerPosition, vec3 worldFace, vec3 worldNormal, vec3 towardLight, float viewDepth,
    float skyCoord, vec3 world, bool scatters) {
    const float FACE_EDGE_ON = 1e-3;
    if (!endFlashLight() && floor(skyCoord * 16.0) <= 0.0) return 0.0;
    if (!partOn(PART_SUN_SHADOWS)) return 1.0;
    if (!scatters && dot(worldFace, towardLight) <= -FACE_EDGE_ON) return 0.0;
    return sunVisibility(playerPosition, worldNormal, towardLight, viewDepth, blockyShadows())
        * cloudShadeAt(playerPosition, world, towardLight, 8, surfaceCloudEdge());
}

// How much of the directional light coming from behind a texel passes through what lies between it and
// the light, as Bedrock's subsurface scattering reads its cascades (FINDINGS-RE sections 52.3 and 91.2):
// at the receiver's light depth after the snap and the normal offset and with no depth bias, each texel
// of a bilinear gather lets through 1 - smoothstep(0, 1, t) of it, t being the occluder's thickness in
// blocks, so nothing passes a block or more. As many gathers as the filter of the first cascade whose
// box holds the point takes compares, at the shadow's own tap positions, and the mean of them. Under
// blocky shadows that is one gather, still mixed bilinearly over its four texels where the shadow
// compares one. Not faded with distance, no cloud shade, all of it outside the map and without Sun
// Shadows, and none where the sky light is nothing. Under shadow cascades the texels read stay in the
// cascade's tile.
float sunThroughTexel(ivec2 texel, float receiver, float blocksPerDepth, ivec4 tile) {
    ivec2 clamped = clamp(texel, tile.xy, tile.zw);
    float occluder = texelFetch(shadowtex1, clamped, 0).r;
    return 1.0 - smoothstep(0.0, 1.0, clamp((receiver - occluder) * blocksPerDepth, 0.0, 1.0));
}

float sunThrough(vec3 playerPosition, vec3 worldNormal, vec3 towardLight, float skyCoord) {
    if (!endFlashLight() && floor(skyCoord * 16.0) <= 0.0) return 0.0;
    if (!partOn(PART_SUN_SHADOWS)) return 1.0;
    float nl = max(-dot(worldNormal, towardLight), 0.0);
    vec3 offset = playerPosition + worldNormal * SHADOW_NORMAL_OFFSET * (1.0 - nl);
    ShadowCascade cascade = shadowCascadeAt(offset);
    vec3 point = shadowPointIn(offset, cascade);
    if (any(lessThan(point, vec3(0.0))) || any(greaterThan(point, vec3(1.0)))) return 1.0;
#ifdef IRIS_FEATURE_SHADOW_CASCADES
    // A map depth is half the cascade's clip depth plus a half; the texels read stay in its tile.
    float blocksPerDepth = 2.0 / abs(cascadeProjection(cascade.index)[2][2]);
    vec4 area = cascadeArea(cascade.index) * float(shadowMapResolution);
    ivec4 tile = ivec4(ivec2(area.xy), ivec2(area.xy + area.zw) - 1);
#else
    // A map depth is a quarter of the light's clip depth (shadowClip halves it) plus a half.
    float blocksPerDepth = 4.0 / abs(shadowProjection[2][2]);
    ivec4 tile = ivec4(0, 0, shadowMapResolution - 1, shadowMapResolution - 1);
#endif
    int taps = blockyShadows() ? 1 : max(cascade.taps, 1);
    float through = 0.0;
    for (int y = 0; y < taps; y++) {
        for (int x = 0; x < taps; x++) {
            vec2 tap = vec2(x, y) - float(taps / 2) + 0.5;
            vec2 at = point.xy * float(shadowMapResolution) + tap - 0.5;
            ivec2 corner = ivec2(floor(at));
            vec2 within = fract(at);
            float near = mix(sunThroughTexel(corner, point.z, blocksPerDepth, tile),
                sunThroughTexel(corner + ivec2(1, 0), point.z, blocksPerDepth, tile), within.x);
            float far = mix(sunThroughTexel(corner + ivec2(0, 1), point.z, blocksPerDepth, tile),
                sunThroughTexel(corner + ivec2(1, 1), point.z, blocksPerDepth, tile), within.x);
            through += mix(near, far, within.y);
        }
    }
    return through / float(taps * taps);
}
