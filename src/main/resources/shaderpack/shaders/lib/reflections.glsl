// Bedrock's screen space reflections under Vibrant Visuals, read off ScreenSpaceReflections: the march
// composite runs for every pixel, whose hits composite2 lays over the sky probe. Needs state.glsl,
// screen.glsl and common.glsl, and the including pass's `far`.
//
// The march's steps and refinements are the Reflections quality's (Bedrock's PC presets), and its
// thickness, distance fade and roughness fade are the settings all of Bedrock's presets share. The
// edge fade's exponents and the ray's start 0.2 blocks off the surface are Bedrock's (read from the
// Bedrock client 1.26.65.1, where no preset file states them).

uniform float near;
uniform mat4 gbufferProjection;

const float SSR_STEP_PIXELS = 1.0;
// Under water the march strides this many of Bedrock's steps at once, and halves as many times more, so
// it covers the same stretch of the screen. Everything it finds there is seen through the water fog and
// the water's volume.
const int SSR_UNDER_WATER_STRIDE = 4;
const float SSR_THICKNESS = 0.025;
// A surface nearer than the ray by less than this may be the face of the block the ray is in.
const float SSR_ENTERED_BLOCKS = 1.0;
const float SSR_ORIGIN_OFFSET = 0.2;
const float SSR_EDGE_EXPONENT = 3.0;
const float SSR_DISTANCE_FADE_START = 0.75;
const float SSR_ROUGHNESS_CUTOFF = 0.4;
const float SSR_ROUGHNESS_FADE_START = 0.3;

// A linear depth of linearDepth01's, in blocks from the eye.
float blocksOf(float linear01) {
    return near + linear01 * (far - near);
}

float linearDepth01(float depth) {
    float ndc = depth * 2.0 - 1.0;
    return (2.0 * near * far / (far + near - ndc * (far - near)) - near) / (far - near);
}

vec3 viewToScreen(vec3 view) {
    vec4 clip = gbufferProjection * vec4(view, 1.0);
    return clip.xyz / clip.w * 0.5 + 0.5;
}

// Bedrock's linear march: the reflected ray's end points projected, stepped a fixed number of
// pixels along the screen, a hit where the scene lies in front of the ray and no further behind the
// last step in view than a share of its own depth, then halved down onto the surface. Bedrock
// compares against the last step whatever hid it, which loses a ray that crosses a surface while
// nearer geometry hides it on screen. A ray that goes out of view behind a surface less than a block
// in front of it is taken to have gone into that surface's block, as a ray skimming under a block's
// bottom face does, and is compared as Bedrock compares it until it is in view again: followed past
// that block, it would be found on whatever lies behind the block. The confidence is the least of the
// fades at the screen's edge, over the steps taken, for a hit's back face and by roughness. `strideSteps` steps of Bedrock's are taken
// as one. Answers the hit's place on screen and the confidence, below nothing for a miss.
vec3 screenSpaceReflection(sampler2D depths, sampler2D faces, vec3 view, vec3 normal, float roughness,
    vec2 screen, int strideSteps) {
    if (roughness > SSR_ROUGHNESS_CUTOFF) return vec3(0.0, 0.0, -1.0);
    vec3 direction = normalize(reflect(normalize(view), normal));
    vec3 origin = view + normal * SSR_ORIGIN_OFFSET;
    vec3 end = origin + direction;
    if (end.z > -near || origin.z > -near) return vec3(0.0, 0.0, -1.0);

    vec3 start = viewToScreen(origin);
    vec3 delta = viewToScreen(end) - start;
    vec2 deltaPixels = delta.xy * screen;
    vec3 stride = delta / max(max(abs(deltaPixels.x), abs(deltaPixels.y)), 1e-4) * SSR_STEP_PIXELS * float(strideSteps);
    vec3 toLow = abs(start / stride);
    vec3 toHigh = (1.0 - start) / stride;
    vec3 limit = vec3(stride.x < 0.0 ? toLow.x : toHigh.x, stride.y < 0.0 ? toLow.y : toHigh.y,
        stride.z < 0.0 ? toLow.z : toHigh.z);
    int steps = min(int(min(min(limit.x, limit.y), limit.z)), marchSteps() / strideSteps);

    // The ray's depth at the last step it stood in view. While nearer geometry hides the ray it stays
    // where the ray went out of view, so a surface seen past the edge of what hid it is a hit when the
    // ray's depth crossed that surface's while hidden. `entered`: the ray went into the block that
    // hides it.
    float inView = linearDepth01(start.z);
    bool hidden = false;
    bool entered = false;
    int hitStep = -1;
    vec3 hit = start;
    for (int i = 1; i <= steps; i++) {
        vec3 point = start + stride * float(i);
        float ray = linearDepth01(point.z);
        float scene = linearDepth01(texture(depths, point.xy).r);
        if (scene <= ray && inView <= scene * (1.0 + SSR_THICKNESS)) {
            hit = point;
            hitStep = i;
            break;
        }
        bool behind = scene < ray;
        if (behind && !hidden && !entered) entered = blocksOf(inView) - blocksOf(scene) < SSR_ENTERED_BLOCKS;
        if (!behind) entered = false;
        hidden = behind && !entered;
        if (!hidden) inView = ray;
    }
    if (hitStep < 1) return vec3(0.0, 0.0, -1.0);

    float travelled = float(hitStep);
    if (!hidden) {
        float low = float(hitStep - 1);
        float high = travelled;
        int halvings = marchHalvings() + int(log2(float(strideSteps)) + 0.5);
        for (int i = 0; i < halvings; i++) {
            float middle = (low + high) * 0.5;
            vec3 point = start + stride * middle;
            if (linearDepth01(point.z) > linearDepth01(texture(depths, point.xy).r)) {
                high = middle;
                hit = point;
                travelled = middle;
            } else {
                low = middle;
            }
        }
    } else {
        // Nothing to halve onto: the step before lay behind what hid the ray. The hit is the texel the
        // depth was read from, so its colour is not blended with the edge of what hid the ray.
        hit.xy = (floor(hit.xy * screen) + 0.5) / screen;
    }

    vec2 edge = abs(hit.xy * 2.0 - 1.0);
    edge = vec2(pow(edge.x, SSR_EDGE_EXPONENT * screen.x / screen.y), pow(edge.y, SSR_EDGE_EXPONENT));
    float edgeFade = (1.0 - edge.x) * (1.0 - edge.y);
    float distanceFade = 1.0 - smoothstep(SSR_DISTANCE_FADE_START, 1.0, travelled / float(max(steps, 1)));
    float facingFade = clamp(1.0 - dot(fromOctahedral(texelFetch(faces, ivec2(hit.xy * screen), 0).xy), direction), 0.0, 1.0);
    float roughnessFade = 1.0 - (max(roughness, SSR_ROUGHNESS_FADE_START) - SSR_ROUGHNESS_FADE_START)
        / (SSR_ROUGHNESS_CUTOFF - SSR_ROUGHNESS_FADE_START);
    return vec3(hit.xy, clamp(min(min(edgeFade, distanceFade), min(facingFade, roughnessFade)), 0.0, 1.0));
}
