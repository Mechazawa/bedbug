// SkyPass: Bedrock's sky in the direction of each pixel. The shader including this declares
// texCoord and fragColor and includes transfer.glsl, view_ray.glsl, post_chain.glsl and
// sky_scattering.glsl first.

layout(std140) uniform SkyScattering {
    mat4 InverseProjection;
    mat4 InverseViewRotation;
    vec4 Zenith;
    vec4 Horizon;
    vec4 Stops;
    vec4 Terms;
    vec4 SunDirection;
    vec4 SunColour;
    vec4 MoonDirection;
    vec4 MoonColour;
    vec4 Curve;
    vec4 CurveSaturation;
};

void main() {
    vec4 view = viewAt(InverseProjection, true, texCoord, 0.5);
    vec3 direction = normalize((InverseViewRotation * vec4(view.xyz / view.w, 0.0)).xyz);
    fragColor = skyShown(direction, Atmosphere(Zenith, Horizon, Stops, Terms, SunDirection, SunColour,
        MoonDirection, MoonColour, Curve, CurveSaturation));
}
