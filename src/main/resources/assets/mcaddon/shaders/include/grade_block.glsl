// The uniform block of Bedrock's ColorPostProcessing grade, which GradeUniforms writes and documents,
// and the scene light a pixel of Java's finished frame stands for (AutoExposure.scene). The shader
// including this includes post_chain.glsl first.

layout(std140) uniform ColourGrade {
    vec4 Contrast[3];
    vec4 Saturation[3];
    vec4 Gain[3];
    vec4 Offset[3];
    vec4 Gamma[3];
    vec4 Temperature[3];
    vec4 Misc;
    // x: the tone mapper (-1 for none), y: the least white point, z: the white point, w: the exposure
    // compensation
    vec4 ToneMapping;
    vec4 Curve;
    // x: the curve's cross saturation, y: the reference exposure, z and w: the clamps on the average
    vec4 Exposure;
};

// Only a grade with a tone mapper reads the frame as scene light.
vec3 sceneLight(vec3 frame) {
    return genericUncurve(decodeSrgb(frame), Curve, Exposure.x) / Exposure.y;
}
