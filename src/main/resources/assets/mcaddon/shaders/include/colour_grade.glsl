// Bedrock's ColorPostProcessing grade, exposure and tone mappers, over a frame Java has finished.
// GradeUniforms.grade, AutoExposure and ToneMapper are the same arithmetic and document the block. The shader
// including this declares texCoord and fragColor and includes post_chain.glsl first.

uniform sampler2D InSampler;
// The adapted average exposure.glsl wrote, encoded as post_chain.glsl says.
uniform sampler2D AverageSampler;

layout(std140) uniform ColourGrade {
    vec4 Contrast[3];
    vec4 Saturation[3];
    vec4 Gain[3];
    vec4 Offset[3];
    vec4 Gamma[3];
    vec4 Temperature[3];
    vec4 Misc;
    // x: the tone mapper (-1 for none), y: the least white point, z: the scene light of Java's white,
    // w: the exposure compensation
    vec4 ToneMapping;
    vec4 Curve;
    // x: the curve's cross saturation, y: the reference exposure, z and w: the clamps on the average
    vec4 Exposure;
};

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

vec3 band(vec4 shadows, vec4 midtones, vec4 highlights, float luminance, float average) {
    float shadowsEdge = average * Misc.z;
    float highlightsEdge = average * Misc.y;
    if (highlights.w != 0.0 && luminance >= highlightsEdge) return highlights.xyz;
    if (shadows.w != 0.0 && luminance <= shadowsEdge) return shadows.xyz;
    if (shadows.w != 0.0 && luminance < average) {
        return mix(shadows.xyz, midtones.xyz, (luminance - shadowsEdge) / (average - shadowsEdge));
    }
    if (highlights.w != 0.0 && luminance > average) {
        return mix(midtones.xyz, highlights.xyz, (luminance - average) / (highlightsEdge - average));
    }
    return midtones.xyz;
}

vec3 encode(vec3 value) {
    return mix(pow(abs(value), vec3(1.0 / 2.4)) * 1.055 - 0.055, value * 12.92, lessThanEqual(value, vec3(0.0031308)));
}

float hable(float value) {
    return (value * (value * 0.15 + 0.05) + 0.004) / (value * (value * 0.15 + 0.5) + 0.06) - 0.06666666;
}

vec3 hable(vec3 value) {
    return vec3(hable(value.r), hable(value.g), hable(value.b));
}

vec3 toneMap(vec3 colour, int mapper, float whiteSquared) {
    if (mapper == 5) return genericCurve(colour, Curve, Exposure.x);
    if (mapper == 0) return colour / (1.0 + colour);
    if (mapper == 1) return colour * (1.0 + colour / whiteSquared) / (1.0 + colour);
    if (mapper == 2) {
        float luminance = dot(colour, LUMA);
        if (luminance <= 0.0) return vec3(0.0);
        return colour * ((luminance * (1.0 + luminance / whiteSquared) / (1.0 + luminance)) / luminance);
    }
    if (mapper == 3) return hable(colour * 2.0) / hable(whiteSquared);
    vec3 aces = transpose(mat3(vec3(0.59719, 0.35458, 0.04823), vec3(0.07600, 0.90834, 0.01566),
        vec3(0.02840, 0.13383, 0.83777))) * colour;
    aces = (aces * (aces + 0.0245786) - 0.000090537) / (aces * (aces * 0.983729 + 0.4329510) + 0.238081);
    return clamp(transpose(mat3(vec3(1.60475, -0.53108, -0.07367), vec3(-0.10208, 1.10813, -0.00605),
        vec3(-0.00327, -0.07276, 1.07602))) * aces, 0.0, 1.0);
}

void main() {
    vec4 frame = texture(InSampler, texCoord);
    int mapper = int(ToneMapping.x);
    vec3 linear = decode(frame.rgb);
    float average = Misc.w;
    if (mapper >= 0) {
        linear = genericUncurve(linear, Curve, Exposure.x) / Exposure.y;
        average = clamp(decodeAverage(texelFetch(AverageSampler, ivec2(0), 0)), Exposure.z, Exposure.w);
    }
    float luminance = dot(linear, LUMA);

    vec3 colour = mat3(Temperature[0].xyz, Temperature[1].xyz, Temperature[2].xyz) * linear;

    float pivot = Misc.x * average;
    vec3 contrast = band(Contrast[0], Contrast[1], Contrast[2], luminance, average);
    colour = max(pivot * pow(max(colour, 0.0) / pivot, contrast), 0.0);

    vec3 saturation = band(Saturation[0], Saturation[1], Saturation[2], luminance, average);
    colour = max(mix(vec3(dot(colour, LUMA)), colour, saturation), 0.0);

    colour = max(colour * band(Gain[0], Gain[1], Gain[2], luminance, average), 0.0);
    colour = max(colour + average * band(Offset[0], Offset[1], Offset[2], luminance, average), 0.0);
    if (mapper >= 0) {
        float exposure = 0.18 / average * ToneMapping.w;
        float white = exposure * max(ToneMapping.z, ToneMapping.y);
        colour = toneMap(colour * exposure, mapper, white * white);
    }

    vec3 gamma = band(Gamma[0], Gamma[1], Gamma[2], dot(colour, LUMA), 0.18);
    fragColor = vec4(clamp(pow(encode(colour), 2.2 / gamma), 0.0, 1.0), frame.a);
}
