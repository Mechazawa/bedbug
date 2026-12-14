// Bedrock's ColorPostProcessing grade, exposure and tone mappers, over a frame Java has finished.
// GradeUniforms.grade, AutoExposure and ToneMapper are the same arithmetic and document the block, and
// local_exposure.glsl lays Bedrock's local exposure over the scene light first. The shader including
// this declares texCoord and fragColor and includes post_chain.glsl, local_exposure.glsl,
// grade_block.glsl, local_exposure_apply.glsl and bloom.glsl first.

uniform sampler2D InSampler;
// The adapted average exposure.glsl wrote, encoded as post_chain.glsl says.
uniform sampler2D AverageSampler;
// The bloom pyramid's first level as the way up left it, packed as bloom.glsl says.
uniform sampler2D BloomSampler;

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
    vec3 linear = decodeSrgb(frame.rgb);
    float average = Misc.w;
    if (mapper >= 0) {
        float adapted = decodeAverage(texelFetch(AverageSampler, ivec2(0), 0));
        // BloomBlend comes after ApplyLocalExposure, so the bloom takes none of the local exposure.
        linear = locallyExposed(sceneLight(frame.rgb), texCoord, adapted)
            + BLOOM_INTENSITY * bloomUp(BloomSampler, texCoord);
        average = clamp(adapted, Exposure.z, Exposure.w);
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
        colour = toneMap(colour * exposure, mapper, white * white)
            * beyondGeneric(decodeSrgb(frame.rgb), Curve, Exposure.x);
    }

    vec3 gamma = band(Gamma[0], Gamma[1], Gamma[2], dot(colour, LUMA), 0.18);
    // A tone mapped frame leaves as Bedrock's post chain hands it to the screen, with the plain power of
    // the gamma (ColorGrading_Misc2.x set), which lifts the darkest pixels over the sRGB curve.
    vec3 encoded = mapper >= 0 ? pow(max(colour, 0.0), 1.0 / gamma) : pow(encodeSrgb(colour), 2.2 / gamma);
    fragColor = vec4(clamp(encoded, 0.0, 1.0), frame.a);
}
