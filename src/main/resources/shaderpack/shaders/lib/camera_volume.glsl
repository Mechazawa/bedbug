// The volume the camera is in, as Bedrock keeps its volume: per froxel, a tile of VOLUME_TILE by
// VOLUME_TILE pixels by one depth slice, built once a frame by composite.csh and read back by every pixel
// of composite2.fsh at its own view depth. In the air the slices are the ones Volumetric Fog Quality names
// (airSliceDepth); in water a pack states they are WATER_SLICES spaced the same way out to the render
// distance, where the water reaches. Needs state.glsl and volume.glsl first, and the including pass's
// `viewWidth`, `viewHeight`, `isEyeInWater`, `far`, `fogStart` and `fogEnd`.
//
// cameraVolume holds, for each tile and slice k, the light the volume scatters toward the eye from the
// eye to the end of the march's step k (rgb, linear) and the share of what lies beyond that comes
// through (a). The slices of a tile lie VOLUME_COLUMNS across and up to VOLUME_ROWS down, each a block of
// tiles the size of the screen's tiles.
const int VOLUME_TILE = 8;
const int VOLUME_COLUMNS = 12;
const int VOLUME_ROWS = 8;
const int WATER_SLICES = 96;

ivec2 volumeTiles() {
    return (ivec2(viewWidth, viewHeight) + VOLUME_TILE - 1) / VOLUME_TILE;
}

ivec2 volumeTexel(ivec2 tile, int slice) {
    return tile + ivec2(slice % VOLUME_COLUMNS, slice / VOLUME_COLUMNS) * volumeTiles();
}

// Whether the air is drawn at all: Volumetric Fog on, the camera out of water and air with a density.
bool airDrawn() {
    return partOn(PART_VOLUMETRIC_FOG) && isEyeInWater == 0 && airDensity().x > 0.0;
}

// Whether the camera is in water a pack states, which the Water part draws.
bool cameraWaterDrawn() {
    return isEyeInWater == 1 && partOn(PART_WATER) && waterStated();
}

int volumeSlices() {
    return airDrawn() ? max(airSlices(), 1) : WATER_SLICES;
}

// The view depth at which the march's step `k` ends, -1 being where the first starts. The air's steps
// run from slice centre to slice centre, from half a slice before the first, as Bedrock's
// VolumeScattering steps; the water's run from the eye.
float volumeStepEnd(int k) {
    float slices = float(volumeSlices());
    if (airDrawn()) return airSliceDepth((float(k) + 0.5) / slices);
    return waterReach() * (exp(4.0 * float(k + 1) / slices) - 1.0) / (exp(4.0) - 1.0);
}

// The step end `viewDepth` lies at, fractional, volumeStepEnd undone.
float volumeStep(float viewDepth) {
    float slices = float(volumeSlices());
    if (airDrawn()) {
        float t = log(1.0 + max(viewDepth - 0.025, -0.025) * (exp(4.0) - 1.0) / (250.0 - 0.025)) / 4.0;
        return t * slices - 0.5;
    }
    return log(1.0 + max(viewDepth, 0.0) * (exp(4.0) - 1.0) / max(waterReach(), 1e-3)) / 4.0 * slices - 1.0;
}

// The view depth past which a pixel sees no more of the volume: in the air the centre of the last
// slice, as Volumetric.Volume.REACH at Ultra, where the sky lies.
float volumeFar() {
    return volumeStepEnd(volumeSlices() - 1);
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
