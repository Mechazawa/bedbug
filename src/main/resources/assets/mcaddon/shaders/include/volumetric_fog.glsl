// Bedrock's volumetric air, over a frame Java has finished: Volumetric.Volume.shade is the same
// arithmetic and documents it. The shader including this declares texCoord and fragColor and includes
// surface.glsl first.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

layout(std140) uniform VolumetricFog {
    mat4 InverseProjection;
    mat4 InverseViewRotation;
    // x: the depth of a pixel nothing was drawn into, y: 1 where depth is clip depth, z: eye height
    vec4 DepthAndEye;
    // x: max density, y: zero density height, z: max density height, w: 1 where uniform
    vec4 Density;
    // rgb: albedo, w: Henyey-Greenstein g
    vec4 AlbedoAndPhase;
    // x: extinction per unit of density
    vec4 Extinction;
    vec4 Directional;
    vec4 TowardLight;
    vec4 Ambient;
};

const float PI = 3.14159265;
// Volumetric.Volume.REACH
const float REACH = 0.025 + (250.0 - 0.025) * (exp(4.0 * 95.5 / 96.0) - 1.0) / (exp(4.0) - 1.0);

float share(float height) {
    if (Density.w > 0.5) return 1.0;
    if (Density.y == Density.z) return height <= Density.y ? 1.0 : 0.0;
    return clamp((Density.y - height) / (Density.y - Density.z), 0.0, 1.0);
}

float rampIntegral(float at, float zero, float full) {
    if (zero == full) return min(at, zero);
    float sign = 1.0;
    if (full > zero) {
        at = -at;
        zero = -zero;
        full = -full;
        sign = -1.0;
    }
    if (at <= full) return sign * at;
    float span = zero - full;
    if (at >= zero) return sign * (full + span / 2.0);
    float above = zero - at;
    return sign * (full + (span * span - above * above) / (2.0 * span));
}

float along(float from, float to, float length) {
    float rise = to - from;
    if (Density.w > 0.5 || abs(rise) < 1e-4) return Density.x * share((from + to) / 2.0) * length;
    float zero = Density.y - from;
    float full = Density.z - from;
    return Density.x * (rampIntegral(rise, zero, full) - rampIntegral(0.0, zero, full)) / rise * length;
}

float phase(float cosine) {
    float g = AlbedoAndPhase.w;
    float denominator = 1.0 + g * g - 2.0 * g * cosine;
    return (1.0 - g * g) / (4.0 * PI * denominator * sqrt(denominator));
}

void main() {
    vec4 colour = texture(InSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    if (depth == DepthAndEye.x) {
        fragColor = colour;
        return;
    }

    float clipDepth = DepthAndEye.y > 0.5 ? depth : depth * 2.0 - 1.0;
    vec4 view = InverseProjection * vec4(texCoord * 2.0 - 1.0, clipDepth, 1.0);
    vec3 position = view.xyz / view.w;
    float distance = length(position);
    vec3 direction = (InverseViewRotation * vec4(position / distance, 0.0)).xyz;
    float eye = DepthAndEye.z;
    float reach = -position.z > REACH ? distance * REACH / -position.z : distance;

    float transmittance = exp(-Extinction.x * along(eye, eye + direction.y * reach, reach));
    vec3 scattered = (Directional.rgb * phase(dot(direction, TowardLight.xyz)) + Ambient.rgb)
        * AlbedoAndPhase.rgb * (1.0 - transmittance);
    // In linear light, as Bedrock's volume is integrated before its tone mapper, so the light a dark
    // place scatters shows as much as it does in Bedrock's frame.
    fragColor = vec4(surface_encoded(surface_linear(colour.rgb) * transmittance + scattered), colour.a);
}
