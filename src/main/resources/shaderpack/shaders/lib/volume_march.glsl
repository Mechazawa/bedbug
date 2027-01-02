// The march through the volume the camera is in (camera_volume.glsl), shared by composite.csh, which
// stores the end of every step for a tile, and composite2.fsh, which marches its own pixel where custom
// images are unavailable. Needs camera_volume.glsl, shadow.glsl, surface.glsl, water_light.glsl and,
// with custom images, voxels.glsl, light_walk.glsl and point_lights.glsl first, and the including pass's
// `eyeBrightness` and `shadowLightPosition`. An includer storing the steps defines CAMERA_VOLUME_STORE and
// a `storeVolumeStep(int k, vec4 volume)` that every invocation reaches for every step.

// The light the air scatters per unit of its extinction at `point` from the eye, `viewDepth` blocks of
// view depth off, its point lights `points` times over (none at nothing).
vec3 airSource(vec3 point, float viewDepth, vec3 direction, vec3 directional, vec3 ambient, vec3 towardLight,
    bool shafts, float points) {
    float seen = shafts ? airVisibility(point, viewDepth, cameraPosition + point, towardLight) : 1.0;
    vec3 source = directional * seen + ambient;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    // A sample inside a block that stops light scatters none of it. The step a surface ends part way
    // through is sampled where the step lies, inside the block or past it, and the walks that light
    // the air leave the block they start in out, so a sample in a wall would take the light of a lamp
    // behind the wall onto the wall's face.
    vec3 inGrid = cameraPosition - vec3(voxelOrigin(cameraPosition)) + point;
    ivec3 block = ivec3(floor(inGrid));
    bool inGridBounds = all(greaterThanEqual(block, ivec3(0))) && all(lessThan(block, VOXEL_GRID));
    if (points > 0.0 && !(inGridBounds && imageLoad(lightStops, block).r != 0u)) {
        source += points * pointScattered(inGrid, direction, airPhaseG());
    }
#endif
    return source;
}

// The volume along the ray through `pixel` from the eye to `viewEnd` blocks of view depth, the last step
// ending there: the light it scatters toward the eye (rgb, linear) and the share of what lies beyond that
// comes through (a). Each step is sampled `offset` of the way through it. Of `turns` marches whose mean
// is kept, the one of `turn` takes the air's point lights at steps turn, turn + turns and so on, each
// `turns` times over, which gives the mean the point lights of one sample a step. Under
// CAMERA_VOLUME_STORE the end of each step is handed to storeVolumeStep.
vec4 marchCameraVolume(vec2 pixel, float viewEnd, float offset, int turn, int turns) {
    bool air = airDrawn();
    vec3 direction = normalize(playerPositionOf(viewPositionAt(pixel / vec2(viewWidth, viewHeight), 0.5)));
    float alongRay = 1.0 / max(dot(direction, mat3(gbufferModelViewInverse) * vec3(0.0, 0.0, -1.0)), 1e-4);
    vec3 towardLight = normalize(mat3(gbufferModelViewInverse) * shadowLightPosition);
    int slices = volumeSlices();

    vec4 density = airDensity();
    vec3 albedo;
    vec3 ambient;
    vec3 directional;
    float extinction;
    if (air) {
        // Bedrock's air takes no sun while the camera has no sky light, and the End flash wherever it is.
        // The air keeps Bedrock's ratio to the surfaces, which deferred lights by SURFACE_DIRECT of the
        // sun.
        float airUnit = bedrockLight() ? SURFACE_DIRECT : 1.0;
        directional = eyeBrightness.y > 0 || endFlashLight()
            ? directionalLight() * henyeyGreenstein(airPhaseG(), dot(direction, towardLight)) * airUnit
            : vec3(0.0);
        albedo = airAlbedo();
        ambient = airAmbient() * airUnit;
        extinction = airExtinction() * density.x;
    } else {
        directional = SURFACE_DIRECT * directionalLight()
            * henyeyGreenstein(waterPhaseG(), dot(direction, towardLight));
        albedo = waterAlbedo();
        ambient = waterAmbient();
        extinction = waterVolumeExtinction();
    }
    // The shadow map is read only where it can dim a light.
    bool lit = any(greaterThan(directional, vec3(0.0)));
    bool points = air && partOn(PART_POINT_LIGHTS);

    // The volume is integrated in linear light, as Bedrock's is, so a little light scattered in a dark
    // place shows as much as it does in Bedrock's frame.
    vec3 scattered = vec3(0.0);
    float transmittance = 1.0;
    float from = air ? volumeStepEnd(-1) : 0.0;
    for (int k = 0; k < slices && from < viewEnd; k++) {
        float to = min(volumeStepEnd(k), viewEnd);
        float at = mix(from, to, offset);
        vec3 point = direction * (at * alongRay);
        vec3 source;
        float stepTransmittance;
        if (air) {
            // Bedrock's PopulateVolume takes the air away by the distance fog at each froxel.
            stepTransmittance = exp(-extinction * airShare(density, cameraPosition.y + point.y)
                * (1.0 - distanceFog(point)) * (to - from));
            source = airSource(point, at, direction, directional, ambient, towardLight,
                lit && partOn(PART_SUN_SHADOWS), points && k % turns == turn ? float(turns) : 0.0);
        } else {
            stepTransmittance = exp(-extinction * (to - from));
            vec3 waterToward = towardLight;
            source = (lit ? directional * WATER_SUN_VISIBILITY(cameraPosition + point, point) : vec3(0.0))
                + ambient;
        }
        scattered += transmittance * albedo * source * (1.0 - stepTransmittance);
        transmittance *= stepTransmittance;
#ifdef CAMERA_VOLUME_STORE
        storeVolumeStep(k, vec4(scattered, transmittance));
#endif
        from = to;
    }
    return vec4(scattered, transmittance);
}
