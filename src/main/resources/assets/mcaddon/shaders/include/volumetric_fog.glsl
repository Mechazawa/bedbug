// Bedrock's volumetric air, over a frame Java has finished: Volumetric.Volume.shade is the same
// arithmetic and documents it. The shader including this declares texCoord and fragColor and includes
// transfer.glsl, volume.glsl and view_ray.glsl first.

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
    if (Density.w > 0.5 || abs(rise) < 1e-4) return Density.x * airShare(Density, (from + to) / 2.0) * length;
    float zero = Density.y - from;
    float full = Density.z - from;
    return Density.x * (rampIntegral(rise, zero, full) - rampIntegral(0.0, zero, full)) / rise * length;
}

void main() {
    vec4 colour = texture(InSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    if (depth == DepthAndEye.x) {
        fragColor = colour;
        return;
    }

    vec4 view = viewAt(InverseProjection, DepthAndEye.y > 0.5, texCoord, depth);
    vec3 position = view.xyz / view.w;
    float distance = length(position);
    vec3 direction = (InverseViewRotation * vec4(position / distance, 0.0)).xyz;
    float eye = DepthAndEye.z;
    // Volumetric.Volume.REACH: a pixel past the centre of the last slice sees the air to there.
    float volumeReach = airSliceDepth(95.5 / 96.0);
    float reach = -position.z > volumeReach ? distance * volumeReach / -position.z : distance;

    float transmittance = exp(-Extinction.x * along(eye, eye + direction.y * reach, reach));
    vec3 scattered = (Directional.rgb * henyeyGreenstein(AlbedoAndPhase.w, dot(direction, TowardLight.xyz))
        + Ambient.rgb)
        * AlbedoAndPhase.rgb * (1.0 - transmittance);
    // In linear light, as Bedrock's volume is integrated before its tone mapper, so the light a dark
    // place scatters shows as much as it does in Bedrock's frame.
    fragColor = vec4(encodeGamma(decodeGamma(colour.rgb) * transmittance + scattered), colour.a);
}
