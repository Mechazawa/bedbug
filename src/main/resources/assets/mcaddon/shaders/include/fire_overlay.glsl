// FireOverlay: the fire a burning player sees, Bedrock's camera-locked fire box (FINDINGS-RE 117.4). The
// shader including this declares texCoord and fragColor.

uniform sampler2D FireSampler;
uniform sampler2D HandDepthSampler;

layout(std140) uniform FireOverlay {
    // x, y: the hand projection's half extent across and up at a distance of one; w: the opacity of an
    // opaque texel
    vec4 Lens;
    // The fire texture's cell of the block atlas: u0, v0, u1, v1
    vec4 Sprite;
    // x, y: the depth Iris draws the hand at a distance d straight ahead of the eye, as x + y / d
    vec4 HandDepth;
};

// The box: a cube 1.4 blocks wide turned 45 degrees about the vertical, so its corners stand 0.7 sqrt 2 from
// the eye. The hand's projection looks only ahead and never reaches the floor, so two walls are drawn.
const float CORNER = 0.98995;
const float HEIGHT = 1.4;
const float TOP = 0.2;
const float DISCARD = 0.5;

void main() {
    vec3 ray = vec3((texCoord * 2.0 - 1.0) * Lens.xy, -1.0);
    vec3 hit = ray * (CORNER / (abs(ray.x) + 1.0));
    if (hit.y > TOP) discard;
    // Both walls carry the texture's left column at the corner straight ahead, so the left one is mirrored.
    vec2 uv = vec2(abs(hit.x) / CORNER, (TOP - hit.y) / HEIGHT);
    vec4 texel = textureLod(FireSampler, mix(Sprite.xy, Sprite.zw, clamp(uv, 0.0, 1.0)), 0.0);
    if (texel.a < DISCARD) discard;

    // The held item and arm hide the fire where they are nearer than the wall. A depth under the hand's
    // band, the world's or the cleared one, gives a distance under nothing.
    float handDistance = HandDepth.y / (texture(HandDepthSampler, texCoord).r - HandDepth.x);
    if (handDistance > 0.0 && handDistance < -hit.z) discard;

    fragColor = vec4(texel.rgb, texel.a * Lens.w);
}
