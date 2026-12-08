// Bedrock's reflections under Vibrant Visuals, read off DeferredIndirectSpecular,
// ScreenSpaceReflections and SpecularConvolution: image based lighting from a probe of the sky,
// with screen space reflections laid over it where they find something. Needs screen.glsl,
// common.glsl and sky_reflection.glsl, and the including pass's `fogColor` and `far`.
//
// The march's steps, refinements, thickness, distance fade and roughness fade are Bedrock's ultra
// settings in its renderer's reflection configuration. The edge fade, the ray's origin offset and the
// probe's sample count are this pack's own, as no file states them.

uniform vec3 skyColor;
uniform float near;
uniform mat4 gbufferProjection;

const int SSR_STEPS = 800;
const float SSR_STEP_PIXELS = 1.0;
const int SSR_REFINEMENTS = 40;
const float SSR_THICKNESS = 0.025;
const float SSR_ORIGIN_OFFSET = 0.01;
const float SSR_EDGE_EXPONENT = 8.0;
const float SSR_DISTANCE_FADE_START = 0.75;
const float SSR_ROUGHNESS_CUTOFF = 0.4;
const float SSR_ROUGHNESS_FADE_START = 0.3;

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
// last step than a share of its own depth, then halved down onto the surface. The confidence is
// the least of the fades at the screen's edge, over the steps taken, for a hit's back face and by
// roughness. Answers the hit's place on screen and the confidence, below nothing for a miss.
vec3 screenSpaceReflection(sampler2D depths, sampler2D faces, vec3 view, vec3 normal, float roughness,
    vec2 screen) {
    if (roughness > SSR_ROUGHNESS_CUTOFF) return vec3(0.0, 0.0, -1.0);
    vec3 direction = normalize(reflect(normalize(view), normal));
    vec3 origin = view + normal * SSR_ORIGIN_OFFSET;
    vec3 end = origin + direction;
    if (end.z > -near || origin.z > -near) return vec3(0.0, 0.0, -1.0);

    vec3 start = viewToScreen(origin);
    vec3 delta = viewToScreen(end) - start;
    vec2 deltaPixels = delta.xy * screen;
    vec3 stride = delta / max(max(abs(deltaPixels.x), abs(deltaPixels.y)), 1e-4) * SSR_STEP_PIXELS;
    vec3 toLow = abs(start / stride);
    vec3 toHigh = (1.0 - start) / stride;
    vec3 limit = vec3(stride.x < 0.0 ? toLow.x : toHigh.x, stride.y < 0.0 ? toLow.y : toHigh.y,
        stride.z < 0.0 ? toLow.z : toHigh.z);
    int steps = min(int(min(min(limit.x, limit.y), limit.z)), SSR_STEPS);

    float previous = linearDepth01(start.z);
    int hitStep = -1;
    vec3 hit = start;
    for (int i = 1; i <= steps; i++) {
        vec3 point = start + stride * float(i);
        float ray = linearDepth01(point.z);
        float scene = linearDepth01(texture(depths, point.xy).r);
        if (scene <= ray && previous <= scene * (1.0 + SSR_THICKNESS)) {
            hit = point;
            hitStep = i;
            break;
        }
        previous = ray;
    }
    if (hitStep < 1) return vec3(0.0, 0.0, -1.0);

    float low = float(hitStep - 1);
    float high = float(hitStep);
    float travelled = high;
    for (int i = 0; i < SSR_REFINEMENTS; i++) {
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

    vec2 edge = abs(hit.xy * 2.0 - 1.0);
    edge = vec2(pow(edge.x, SSR_EDGE_EXPONENT * screen.x / screen.y), pow(edge.y, SSR_EDGE_EXPONENT));
    float edgeFade = (1.0 - edge.x) * (1.0 - edge.y);
    float distanceFade = 1.0 - smoothstep(SSR_DISTANCE_FADE_START, 1.0, travelled / float(max(steps, 1)));
    float facingFade = clamp(1.0 - dot(fromOctahedral(texture(faces, hit.xy).xy), direction), 0.0, 1.0);
    float roughnessFade = 1.0 - (max(roughness, SSR_ROUGHNESS_FADE_START) - SSR_ROUGHNESS_FADE_START)
        / (SSR_ROUGHNESS_CUTOFF - SSR_ROUGHNESS_FADE_START);
    return vec3(hit.xy, clamp(min(min(edgeFade, distanceFade), min(facingFade, roughnessFade)), 0.0, 1.0));
}
