// FireOverlay: the fire a burning player sees, Bedrock's camera-locked fire box (FINDINGS-RE 84.2). The
// shader including this declares texCoord and fragColor.

uniform sampler2D FireSampler;
uniform sampler2D HandDepthSampler;

layout(std140) uniform FireOverlay {
    // x, y: the hand projection's half extent across and up at a distance of one; z: the least depth
    // the held item and arm leave in HandDepthSampler; w: the opacity of an opaque texel
    vec4 Lens;
    // The fire texture's cell of the block atlas: u0, v0, u1, v1
    vec4 Sprite;
};

// The box: a square turned 45 degrees about the vertical, its corners a block from the eye, which puts
// its top edge on Bedrock's rows.
const float CORNER = 1.0;
const float WIDTH = 1.41421;
const float HEIGHT = 1.4;
const float TOP = 0.2;
const float FLOOR = -1.2;
const float DISCARD = 0.5;

void main() {
    vec3 ray = vec3((texCoord * 2.0 - 1.0) * Lens.xy, -1.0);
    vec3 hit = ray * (CORNER / (abs(ray.x) + abs(ray.z)));
    vec2 uv;
    if (hit.y < FLOOR) {
        hit = ray * (FLOOR / ray.y);
        uv = hit.xz / (2.0 * CORNER) + 0.5;
    } else {
        if (hit.y > TOP) discard;
        // Across a wall from the left as seen from the eye, and down from its top.
        vec2 outward = vec2(hit.x < 0.0 ? -1.0 : 1.0, hit.z < 0.0 ? -1.0 : 1.0);
        vec2 right = normalize(vec2(-outward.y, outward.x));
        uv = vec2(dot(hit.xz, right) / WIDTH + 0.5, (TOP - hit.y) / HEIGHT);
    }
    vec4 texel = textureLod(FireSampler, mix(Sprite.xy, Sprite.zw, clamp(uv, 0.0, 1.0)), 0.0);
    if (texel.a < DISCARD) discard;

    // The held item and arm hide the fire wherever they are drawn.
    if (texture(HandDepthSampler, texCoord).r > Lens.z) discard;

    fragColor = vec4(texel.rgb, texel.a * Lens.w);
}
