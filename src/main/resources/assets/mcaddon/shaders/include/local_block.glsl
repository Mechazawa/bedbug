// The uniform block the local exposure passes read, which GradePass writes. The shader including this
// declares texCoord and fragColor and includes post_chain.glsl and local_exposure.glsl first.

// The frame, copied aside before the grade.
uniform sampler2D InSampler;

layout(std140) uniform LocalExposure {
    vec4 Curve;
    // x: the curve's cross saturation, y: the reference exposure
    vec4 Frame;
    // x and y: the bilateral grid's cells across and down, z and w: the blurred log luminance's texels
    // across and down
    vec4 Size;
};

// The scene light of the frame at `place`, as AutoExposure.scene reads a pixel.
vec3 sceneAt(vec2 place) {
    return genericUncurve(decodeSrgb(texture(InSampler, place).rgb), Curve, Frame.x) / Frame.y;
}
