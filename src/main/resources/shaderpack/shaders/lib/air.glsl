// The volumetric air the camera is in, as Bedrock keeps its volume: per froxel, a tile of
// AIR_TILE by AIR_TILE pixels by one of airSlices() depth slices, built once a frame by composite.csh and
// read back by every pixel of composite.fsh at its own view depth. Needs state.glsl and volume.glsl
// first, and the including pass's `viewWidth`, `viewHeight`, `isEyeInWater`, `far`, `fogStart` and
// `fogEnd`.
//
// airVolume holds, for each tile and slice k, the light the air scatters toward the eye from the eye to
// the end of the march's step k, the centre of slice k (rgb, linear), and the share of what lies beyond
// that comes through (a). The slices of a tile lie AIR_COLUMNS across and up to AIR_ROWS down, each a
// block of tiles the size of the screen's tiles.
const int AIR_TILE = 8;
const int AIR_COLUMNS = 12;
const int AIR_ROWS = 8;

ivec2 airTiles() {
    return (ivec2(viewWidth, viewHeight) + AIR_TILE - 1) / AIR_TILE;
}

ivec2 airVolumeTexel(ivec2 tile, int slice) {
    return tile + ivec2(slice % AIR_COLUMNS, slice / AIR_COLUMNS) * airTiles();
}

// The view depth past which a pixel sees no more air: the centre of the volume's last slice, as
// Volumetric.Volume.REACH at Ultra. The sky lies there.
float airFar() {
    int slices = max(airSlices(), 1);
    return airSliceDepth((float(slices) - 0.5) / float(slices));
}

// Whether the air is drawn at all: Volumetric Fog on, the camera out of water and air with a density.
bool airDrawn() {
    return partOn(PART_VOLUMETRIC_FOG) && isEyeInWater == 0 && airDensity().x > 0.0;
}

float linearFog(float distance, float start, float end) {
    return clamp((distance - start) / max(end - start, 1e-4), 0.0, 1.0);
}

// Java's distance fog at `player` from the eye, in the air: the fog Bedbug painted, which reaches the
// pack only through its state since Iris hands on its own copy of the game's fog, and the edge of the
// render distance, whichever is thicker (Volumetric.DistanceFade). Where Bedbug painted none, Java's
// environmental fog at its defaults, 0 to 1024 blocks, is what a biome no pack fogs gets, and Bedrock
// fogs such a biome near the render distance, which the edge covers. Left in, it adds a hundredth of
// the fog colour every ten blocks, which the exposure lifts into a haze over every dark place. Java
// can hand on a start a fraction of a block over nothing and an end a little over 1024 in the world
// after a fogged one, which is still that default.
float renderEdgeFog(vec3 player) {
    return linearFog(max(length(player.xz), abs(player.y)), far - clamp(far / 10.0, 4.0, 64.0), far);
}

float distanceFog(vec3 player) {
    vec2 painted = paintedFogDistances();
    float distance = length(player);
    float environmental = painted.y > 0.0 ? linearFog(distance, painted.x, painted.y)
        : fogStart <= 1.0 && fogEnd >= 1000.0 ? 0.0 : linearFog(distance, fogStart, fogEnd);
    return max(environmental, renderEdgeFog(player));
}

// A four by four ordered offset, so the steps of neighbouring tiles or pixels interleave.
float stepOffset(vec2 cell) {
    ivec2 at = ivec2(cell) & 3;
    const float order[16] = float[](0.0, 8.0, 2.0, 10.0, 12.0, 4.0, 14.0, 6.0, 3.0, 11.0, 1.0, 9.0, 15.0, 7.0,
        13.0, 5.0);
    return (order[at.y * 4 + at.x] + 0.5) / 16.0;
}

// Where `viewDepth` lies among the boundaries the march steps between: the step k ends at the centre of
// slice k, airSliceDepth((k + 0.5) / slices), and the first starts at the centre of a slice half a slice
// before the first, at -1.
float airBoundary(float viewDepth, int slices) {
    float t = log(1.0 + max(viewDepth - 0.025, -0.025) * (exp(4.0) - 1.0) / (250.0 - 0.025)) / 4.0;
    return t * float(slices) - 0.5;
}
