// The blocks around the camera as the shadow pass writes them, for the ray traced reflections: one
// texel a block in a grid of 128 by 64 by 128 centred on the block the camera is in, holding the
// mean colour of the block's texture and, in alpha, a half plus half its sky light, so an empty
// block is clear. A texel is packed into one integer with the alpha in its top byte. Every vertex of
// a block writes it, with the colour and light of its own corner, so the largest value is kept: any
// other writer would leave the block a different colour from one frame to the next.
const ivec3 VOXEL_GRID = ivec3(128, 64, 128);

uint packVoxel(vec4 texel) {
    uvec4 bytes = uvec4(clamp(texel, 0.0, 1.0) * 255.0 + 0.5);
    return bytes.r | bytes.g << 8u | bytes.b << 16u | bytes.a << 24u;
}

vec4 unpackVoxel(uint bits) {
    return vec4(uvec4(bits, bits >> 8u, bits >> 16u, bits >> 24u) & 255u) / 255.0;
}

ivec3 voxelOrigin(vec3 camera) {
    return ivec3(floor(camera)) - VOXEL_GRID / 2;
}

#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D voxelSampler;

const int VOXEL_STEPS = 96;

// Walks the grid from `start` (in blocks from the grid's corner) along `direction` one block face at
// a time. Answers the block the ray first enters as a texel, with the face it came in through as
// `entered`, or a clear texel where it leaves the grid or runs out of steps.
vec4 traceVoxels(vec3 start, vec3 direction, out vec3 entered, out float travelled) {
    ivec3 cell = ivec3(floor(start));
    ivec3 stepTo = ivec3(sign(direction));
    vec3 across = abs(1.0 / max(abs(direction), vec3(1e-6)));
    vec3 next = (vec3(stepTo) * (vec3(cell) - start) + (vec3(stepTo) * 0.5 + 0.5)) * across;
    entered = vec3(0.0);
    travelled = 0.0;
    for (int i = 0; i < VOXEL_STEPS; i++) {
        if (next.x < next.y && next.x < next.z) {
            travelled = next.x;
            next.x += across.x;
            cell.x += stepTo.x;
            entered = vec3(-float(stepTo.x), 0.0, 0.0);
        } else if (next.y < next.z) {
            travelled = next.y;
            next.y += across.y;
            cell.y += stepTo.y;
            entered = vec3(0.0, -float(stepTo.y), 0.0);
        } else {
            travelled = next.z;
            next.z += across.z;
            cell.z += stepTo.z;
            entered = vec3(0.0, 0.0, -float(stepTo.z));
        }
        if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, VOXEL_GRID))) break;
        vec4 block = unpackVoxel(texelFetch(voxelSampler, cell, 0).r);
        if (block.a > 0.25) return block;
    }
    return vec4(0.0);
}
#endif
