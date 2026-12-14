// Where Java's End sky cube lays its texture in a direction: six faces, each holding the texture 16
// times across, turned as SkyRenderer.buildEndSky turns them. Bedbug leaves the cube undrawn while the
// pack draws Bedrock's End sky (EndSkyMixin), and lays the texture itself.
vec2 endSkyPlace(vec3 direction) {
    vec3 reach = abs(direction);
    vec2 across;
    if (reach.y >= reach.x && reach.y >= reach.z) {
        vec3 face = direction / reach.y;
        across = direction.y < 0.0 ? face.xz : vec2(face.x, -face.z);
    } else if (reach.z >= reach.x) {
        vec3 face = direction / reach.z;
        across = direction.z < 0.0 ? vec2(face.x, -face.y) : face.xy;
    } else {
        vec3 face = direction / reach.x;
        across = direction.x > 0.0 ? face.yz : vec2(-face.y, face.z);
    }
    return fract((across + 1.0) * 8.0);
}
