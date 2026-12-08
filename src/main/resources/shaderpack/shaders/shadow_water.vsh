#version 330 compatibility

// Water casts no shadow under Vibrant Visuals, so nothing of it reaches the shadow map.
void main() {
    gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
}
