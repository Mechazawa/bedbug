#version 330 compatibility

// Bedrock's blended chunk layer, water included, casts no sun shadow, so nothing translucent reaches
// the shadow map.
void main() {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}
