// The light Bedrock's deferred shading gives a surface, from Java's light map. Needs state.glsl,
// transfer.glsl, surface.glsl and common.glsl first, and the pass's `javaLightmap`.

// A light map coordinate as a level from nothing to one, read between the levels as the face's corners
// blend them.
float lightLevel(float coord) {
    return clamp((coord * 16.0 - 0.5) / 15.0, 0.0, 1.0);
}

// Java's sky light at the light map coordinate `skyCoord`, in the colour and at the lux of
// Bedrock's directional light (directionalHue).
vec3 skyLightAt(float skyCoord) {
    const float NO_LIGHT = 0.5 / 16.0;
    vec3 full = decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, 15.5 / 16.0)));
    return directionalHue(decodeGamma(lightmapAt(javaLightmap, vec2(NO_LIGHT, skyCoord))), full);
}

// The sun, the moon or the End flash a surface at `skyCoord` takes. Under Sun Shadows the shadow map
// decides where it reaches, and it reaches there whole, as Bedrock's sun does. Without them the sky
// light is all that says how open a place is, except for the End flash, which no sky light cuts.
vec3 sunLightAt(float skyCoord) {
    return skyLightAt(partOn(PART_SUN_SHADOWS) || endFlashLight() ? 15.5 / 16.0 : skyCoord);
}

// The same with the static block light `block` a surface takes (staticBlockLight).
vec3 bedrockAmbient(vec2 lightCoord, vec3 block) {
    SurfaceAmbient ambient = SurfaceAmbient(skyAmbient(), ambientFloor(), cameraSky());
    return surface_ambient(ambient, lightLevel(lightCoord.y), block);
}

// Bedrock's ambient light (surface_ambient). `lightCoord` is the light map coordinate as the face's
// corners blend it, as Bedrock's G-buffer keeps the interpolated levels; the block level is read into
// Bedrock's own block light.
vec3 bedrockAmbient(vec2 lightCoord) {
    return bedrockAmbient(lightCoord, surface_block_light(lightLevel(lightCoord.x)));
}

// The light Bedrock's weather pass gives rain, snow and the under-water motes (FINDINGS-RE section 63.7,
// read from the Bedrock client 1.26.65.1), linear: the sky ambient whole, with no sky light of the place
// and no camera sky light, plus `block` (as surface_block_light gives it), at least the ambient floor,
// and the directional light, which takes the albedo a second time, with no facing and no shadow.
vec3 weatherLight(vec3 albedo, vec3 block) {
    vec4 sky = skyAmbient();
    vec4 floorLight = ambientFloor();
    vec3 ambient = max(block * SURFACE_BLOCK_AMBIENT_LUX + sky.rgb * sky.a, floorLight.rgb * floorLight.a) * SURFACE_PER_LUX;
    return albedo * (ambient + SURFACE_DIRECT * directionalLight() * albedo);
}
