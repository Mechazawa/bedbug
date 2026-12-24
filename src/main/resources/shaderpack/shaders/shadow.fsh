#version 330 compatibility

#include "/lib/state.glsl"
uniform mat4 gbufferModelViewInverse;
#include "/lib/cloud_cells.glsl"
#include "/lib/shadow.glsl"

uniform sampler2D gtexture;
uniform mat4 shadowProjectionInverse;
uniform int entityId;
uniform bool firstPersonCamera;

in vec2 uv;
in vec4 tint;

layout(location = 0) out vec4 colour;

// The player the camera belongs to (entity.properties).
const int CURRENT_PLAYER = 20001;
// The mob Java draws with a translucent gel round an opaque core (entity.properties). Bedrock casts
// only the core (FINDINGS-RE 105), and the gel's texels are the translucent ones.
const int GEL_MOB = 20002;
const float OPAQUE_ALPHA = 0.99;
// In first person the player casts only from an orthographic box 1.0923 blocks either side across the
// light round a point 0.71 blocks under the eye, reaching 9.97 blocks from that point toward the light
// and 1.097 away from it (FINDINGS-RE sections 62.7, 62.8 and 73.2).
const float FIRST_PERSON_HALF_WIDTH = 1.0923;
const float FIRST_PERSON_BELOW_EYE = 0.71;
const float FIRST_PERSON_TOWARD_LIGHT = 9.97;
const float FIRST_PERSON_AWAY_FROM_LIGHT = 1.097;

// Whether this fragment of the first person player lies outside that box. The test is made on the
// fragment's own place, as the map's rings bend what a varying would carry across a triangle.
bool outsideFirstPersonBox() {
    vec2 clip = gl_FragCoord.xy / float(shadowMapResolution) * 2.0 - 1.0;
    float depth = (shadowProjectionInverse * vec4(0.0, 0.0, (gl_FragCoord.z * 2.0 - 1.0) * 2.0, 1.0)).z;
    vec3 view = vec3(shadowLightViewAcross(clip), depth);
    // Shadow view space looks along the light, so a place nearer the light has the larger z.
    vec3 offset = view - (shadowModelView * vec4(0.0, -FIRST_PERSON_BELOW_EYE, 0.0, 1.0)).xyz;
    return any(greaterThan(abs(offset.xy), vec2(FIRST_PERSON_HALF_WIDTH)))
        || offset.z > FIRST_PERSON_TOWARD_LIGHT || offset.z < -FIRST_PERSON_AWAY_FROM_LIGHT;
}

void main() {
    if (entityId == CURRENT_PLAYER && firstPersonCamera && outsideFirstPersonBox()) discard;
    colour = texture(gtexture, uv) * tint;
    if (colour.a < 0.1 || entityId == GEL_MOB && colour.a < OPAQUE_ALPHA) discard;
}
