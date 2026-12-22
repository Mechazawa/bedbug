// The light a face of Java's clouds shows, lit as Bedrock's CloudsForwardPBR lights its own
// (cloud_light.glsl), in linear light: the face takes Bedrock's cloud colour and the shade Bedrock's
// mesh gives it, the sky's ambient light of a face whole sky light reaches, and the directional light
// `sunLux` in lux coming from `light`. `world` is the face's place and `way` the way it is seen along.
// Needs state.glsl, surface.glsl and cloud_light.glsl first.
vec3 cloudFaceLight(vec3 world, vec3 way, vec3 normal, vec3 light, vec3 sunLux) {
    float thickness = cloudThroughSlab(world, way);
    float lightDepth = cloudThroughSlab(world + way * thickness * 0.5, light);
    vec3 face = cloudColour() * cloudShade(normal);
    SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
    vec3 direct = cloudDirect(face, normal, -way, light, sunLux, thickness, lightDepth);
    return face * surface_ambient(ambient, 1.0, vec3(0.0)) + direct * SURFACE_PER_LUX;
}
