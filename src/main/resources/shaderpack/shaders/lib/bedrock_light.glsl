// The light Bedrock's deferred shading gives a surface, from Java's light map. Needs state.glsl,
// transfer.glsl, surface.glsl and common.glsl first, and the pass's `javaLightmap`.

// A light map coordinate as a level from nothing to one, read between the levels as the face's corners
// blend them.
float lightLevel(float coord) {
    return clamp((coord * 16.0 - 0.5) / 15.0, 0.0, 1.0);
}

// Java's sky light at the light map coordinate `skyCoord`, in the hue and at the luminance of
// Bedrock's directional light (directionalHue).
vec3 skyLightAt(float skyCoord) {
    const float NO_LIGHT = 0.5 / 16.0;
    vec3 full = decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, 15.5 / 16.0)));
    return directionalHue(decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, skyCoord))), full);
}

// The sun or the moon a surface at `skyCoord` takes. Under Sun Shadows the shadow map decides where it
// reaches, and it reaches there whole, as Bedrock's sun does. Without them the sky light is all that
// says how open a place is.
vec3 sunLightAt(float skyCoord) {
    return skyLightAt(partOn(PART_SUN_SHADOWS) ? 15.5 / 16.0 : skyCoord);
}

// Bedrock's ambient light (surface_ambient) with Java's shade of the face. `lightCoord` is the light
// map coordinate as the face's corners blend it, as Bedrock's G-buffer keeps the interpolated levels;
// the block level is read into Bedrock's own block light.
vec3 bedrockAmbient(vec2 lightCoord, vec3 worldFace) {
    SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
    return surface_ambient(ambient, lightLevel(lightCoord.y), surface_block_light(lightLevel(lightCoord.x))) * pow(javaShade(worldFace), 2.2);
}
