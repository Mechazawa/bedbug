// Copies the frame aside for the grade's passes into a texture of sixteen bit floats a channel, read back
// out of the Bedbug Vibrant pack's encoding where the pack wrote the frame that way. The shader
// including this declares texCoord and fragColor and includes transfer.glsl first.

uniform sampler2D InSampler;

layout(std140) uniform FrameDecode {
    // x: 1 where the frame holds encodeFrame's encoding
    vec4 Encoding;
};

void main() {
    vec4 frame = texture(InSampler, texCoord);
    fragColor = Encoding.x > 0.5 ? vec4(decodeFrame(frame), 1.0) : frame;
}
