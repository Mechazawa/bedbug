// Bedrock's physically based lighting of one texel. SurfaceLight.shade is the same arithmetic and
// documents it; surface_normal reads a texture set's normal map or heightmap. `sunlit` is how much
// of the directional light reaches the texel past the shadows, 1 where nothing casts any. The Bedbug
// Vibrant shader pack carries a copy of this file.

const float SURFACE_DIRECT = 0.8; // SurfaceLight.DIRECT
// The illuminance of Bedrock's vanilla sun, which SURFACE_DIRECT of Java's sky light stands for.
const float SURFACE_SUN_LUX = 100.0; // SurfaceLight.SUN_LUX
const float SURFACE_DIELECTRIC = 0.04; // SurfaceLight.DIELECTRIC
const float SURFACE_MIN_ROUGHNESS = 0.05; // SurfaceLight.MIN_ROUGHNESS
const float SURFACE_EPSILON = 1.0E-4; // SurfaceLight.EPSILON
const float SURFACE_PI = 3.14159265;
// The linear light here of one lux of Bedrock's ambient light: Bedrock's sun has a 1/pi in its diffuse
// term that SURFACE_DIRECT's lacks, and its ambient term has none.
const float SURFACE_PER_LUX = SURFACE_DIRECT * SURFACE_PI / SURFACE_SUN_LUX;
const vec3 SURFACE_LUMA = vec3(0.2126, 0.7152, 0.0722);
// The lux of a whole block light in Bedrock's ambient term.
const float SURFACE_BLOCK_AMBIENT_LUX = 5.625; // SurfaceLight.Ambient.BLOCK
// Bedrock's `BlockLightIndirectSpecularIntensity`.
const float SURFACE_BLOCK_SPECULAR = 0.1; // SurfaceLight.Ambient.BLOCK_SPECULAR

// The sky ambient's colour and strength in lux and the ambient floor (colour as bytes over 255, then
// lux), as SurfaceLight.Ambient holds them, and the camera's sky light from 0 to 1 as Bedrock eases it.
struct SurfaceAmbient {
    vec4 sky;
    vec4 floorLight;
    float cameraSky;
};

// Bedrock's diffuse ambient light, SurfaceLight.Ambient.diffuse: in lux
// max(block SURFACE_BLOCK_AMBIENT_LUX + Sky.rgb Sky.w mix(s^5, s^3, camera), floor).
vec3 surface_ambient(SurfaceAmbient ambient, float skyLevel, vec3 block) {
    float reach = mix(pow(skyLevel, 5.0), pow(skyLevel, 3.0), ambient.cameraSky);
    return max(block * SURFACE_BLOCK_AMBIENT_LUX + ambient.sky.rgb * ambient.sky.a * reach, ambient.floorLight.rgb * ambient.floorLight.a)
        * SURFACE_PER_LUX;
}

// Bedrock's block light where a vertex carries no light colour, from the block level `b` from 0 to 1:
// a warm curve whose red is b^2 (FINDINGS-RE section 11, read from the Bedrock client 1.26.65.1).
vec3 surface_block_light(float b) {
    float squared = b * b;
    return squared * vec3(1.0, 0.6 * (0.6 * squared + 0.4) + 0.4, 0.6 * squared * squared + 0.4);
}

vec3 surface_schlick(vec3 at, vec3 grazing, float cosine) {
    return at + (grazing - at) * pow(1.0 - cosine, 5.0);
}

// Bedrock's subsurface scattering (FINDINGS-RE section 52.3, read from the Bedrock client 1.26.65.1):
// a share s of the diffuse light wraps round the texel by 0.307, divided by (1 + 0.307)^2, and light
// from behind comes through at the share the shadow map's thickness lets through.
const float SURFACE_WRAP = 0.307; // SurfaceLight.Scattering.WRAP
const float SURFACE_WRAP_SPREAD = (1.0 + SURFACE_WRAP) * (1.0 + SURFACE_WRAP);

// The light the sun or the moon reflects off the texel, `sun` being its light. `sunlit` is how much of
// it reaches the texel past the shadows, and `scattering` the texel's subsurface share and how much
// of the light from behind comes through it (SurfaceLight.Scattering), which takes no shadow.
vec3 surface_direct(vec3 albedo, vec3 normal, vec3 view, vec3 light, vec3 mer, vec3 sun, float sunlit,
    vec2 scattering) {
    float metalness = mer.r;
    vec3 reflectance = mix(vec3(SURFACE_DIELECTRIC), albedo, metalness);
    vec3 diffuseColour = albedo * (1.0 - metalness);

    float signedFacing = dot(normal, light);
    float facingLight = max(signedFacing, 0.0);
    float facingView = max(dot(normal, view), 0.0);
    vec3 halfway = normalize(light + view);
    float facingHalf = max(dot(normal, halfway), 0.0);
    float viewHalf = max(dot(view, halfway), 0.0);

    float rough = max(mer.b, SURFACE_MIN_ROUGHNESS);
    float alpha = rough * rough;
    float alphaSquared = alpha * alpha;
    float denominator = facingHalf * facingHalf * (alphaSquared - 1.0) + 1.0;
    float distribution = alphaSquared / (SURFACE_PI * denominator * denominator);
    float k = alpha / 2.0;
    float shadowing = facingView / (facingView * (1.0 - k) + k + SURFACE_EPSILON)
        * facingLight / (facingLight * (1.0 - k) + k + SURFACE_EPSILON);
    vec3 fresnel = surface_schlick(reflectance, vec3(1.0), viewHalf);

    float front = sunlit * mix(facingLight, max((signedFacing + SURFACE_WRAP) / SURFACE_WRAP_SPREAD, 0.0),
        scattering.x);
    float back = scattering.y * scattering.x * max((SURFACE_WRAP - signedFacing) / SURFACE_WRAP_SPREAD, 0.0);
    vec3 diffuse = ((vec3(1.0) - fresnel) * front + back) * diffuseColour;
    vec3 specular = fresnel * (SURFACE_PI * distribution * shadowing
        / (4.0 * facingLight * facingView + SURFACE_EPSILON) * facingLight * sunlit);
    return (diffuse + specular) * sun;
}

// The lux a whole emissive channel gives a white texel: `DoDeferredShading`'s
// `EmissiveMultiplier`, 64 pi (read from the Bedrock client 1.26.65.1).
const float SURFACE_EMISSIVE_MULTIPLIER = 64.0; // SurfaceLight.EMISSIVE_MULTIPLIER
const float SURFACE_EMISSIVE_LUX = SURFACE_EMISSIVE_MULTIPLIER * SURFACE_PI;

// The light a glowing texel gives off: its albedo mixed toward its Rec. 709 luminance by the
// desaturation of the whole-world lighting, times the emissive channel and SURFACE_EMISSIVE_LUX, in
// linear light.
vec3 surface_emission(vec3 albedo, float emissive, float desaturation) {
    float grey = dot(albedo, vec3(0.2126, 0.7152, 0.0722));
    return mix(albedo, vec3(grey), desaturation) * emissive * SURFACE_EMISSIVE_LUX * SURFACE_PER_LUX;
}

// What a surface's ambient specular reflects before the split sum: the sky probe `skyReflected`,
// already weighed by the sky light, or where the light a metal throws back is brighter, that. The
// metal's light is the floor mixed toward the block light's specular share by that
// share's luminance in lux.
vec3 surface_environment(vec3 skyReflected, SurfaceAmbient ambient, vec3 block, float metalness) {
    vec3 specular = block * (SURFACE_BLOCK_AMBIENT_LUX * SURFACE_BLOCK_SPECULAR);
    vec3 local = mix(ambient.floorLight.rgb * ambient.floorLight.a, specular,
        clamp(dot(specular, SURFACE_LUMA), 0.0, 1.0)) * metalness * SURFACE_PER_LUX;
    return dot(skyReflected, SURFACE_LUMA) >= dot(local, SURFACE_LUMA) ? skyReflected : local;
}

// Bedrock's ActorForwardPBR: the sun, the diffuse ambient `albedo (1 - m) surface_ambient`, the
// ambient specular `surface_environment` times the split sum `split`, and the glow.
vec3 surface_light(vec3 albedo, vec3 normal, vec3 view, vec3 light, vec3 mer, vec3 sky, vec3 fullSky,
    float skyLevel, vec3 block, SurfaceAmbient ambient, vec3 skyReflected, vec2 split, float sunlit,
    float desaturation) {
    vec3 direct = surface_direct(albedo, normal, view, light, mer, sky * SURFACE_DIRECT, sunlit, vec2(0.0));
    vec3 ambientLight = surface_ambient(ambient, skyLevel, block);
    vec3 reflectance = mix(vec3(SURFACE_DIELECTRIC), albedo, mer.r);
    vec3 specular = surface_environment(skyReflected, ambient, block, mer.r) * (reflectance * split.x + split.y);
    return direct + albedo * (1.0 - mer.r) * ambientLight + specular + surface_emission(albedo, mer.g, desaturation);
}

// The light a block shedding `emission` gives a point whose squared distance from its middle is
// `distanceSquared` (the Manhattan distance, as Bedrock measures its point lights), as a share of the
// light map, as Bedrock's point lights fall off: an intensity of 4 pi emission^2 lux at a block
// (FINDINGS-RE 117.6.2), by the inverse square with Bedrock's window to nothing at the radius where
// the inverse square falls to one lux. Nearer than a block the light is held at what it gives a block
// off (SurfaceLight.NEAREST_SQUARED).
float surface_point_light(float emission, float distanceSquared) {
    float intensity = 4.0 * SURFACE_PI * emission * emission;
    if (distanceSquared >= intensity) return 0.0;
    float reach = distanceSquared / (intensity + SURFACE_EPSILON);
    float window = clamp(1.0 - reach * reach, 0.0, 1.0);
    return intensity * window * window / max(distanceSquared, 1.0) * SURFACE_DIRECT / SURFACE_SUN_LUX;
}

float surface_height(sampler2D normals, ivec2 texel) {
    ivec2 size = textureSize(normals, 0);
    return texelFetch(normals, clamp(texel, ivec2(0), size - 1), 0).a;
}

// A labPBR resource pack's heightmap, kept as heights in the sidecar's alpha, slopes the surface only
// within a twelfth of a texel of each edge between two texels, by the difference of their heights, as
// Bedrock's shaders read one; everywhere else it is flat. The neighbour across a sprite's border is the
// next sprite in the atlas. An add-on's heightmap reaches the shader as edge slopes instead, which
// TextureSet.normals works out with the neighbour wrapped inside the sprite, as Bedrock's loader does.
vec3 surface_height_normal(sampler2D normals, vec2 uv) {
    vec2 position = uv * vec2(textureSize(normals, 0)) - 0.5;
    ivec2 corner = ivec2(floor(position));
    vec2 within = fract(position);
    ivec2 acrossX = ivec2(clamp(vec2(within.x - 1.0 / 12.0, within.x + 1.0 / 12.0) * 2.0, 0.0, 1.0));
    ivec2 acrossY = ivec2(clamp(vec2(within.y - 1.0 / 12.0, within.y + 1.0 / 12.0) * 2.0, 0.0, 1.0));
    int row = corner.y + (within.y > 0.5 ? 1 : 0);
    int column = corner.x + (within.x > 0.5 ? 1 : 0);
    float slopeX = surface_height(normals, ivec2(corner.x + acrossX.x, row))
        - surface_height(normals, ivec2(corner.x + acrossX.y, row));
    float slopeY = surface_height(normals, ivec2(column, corner.y + acrossY.x))
        - surface_height(normals, ivec2(column, corner.y + acrossY.y));
    return normalize(vec3(slopeX, slopeY, 0.25));
}

// A heightmap texel in its edge form, which TextureSet.normals marks by a blue under one in an add-on's
// `_n` (a labPBR resource pack keeps ambient occlusion there): the
// slopes at its left, right, bottom and top edges in red, green, blue and alpha. Each slopes the
// surface only within a twelfth of a texel of its own edge, and a slope under 0.005 is flat, as
// Bedrock's shaders read the form (FINDINGS-RE 53.6).
vec3 surface_edge_normal(vec4 edges, vec2 within) {
    float slopeX = (within.x >= 11.0 / 12.0 ? 2.0 * edges.g - 1.0 : 0.0)
        - (within.x <= 1.0 / 12.0 ? 2.0 * edges.r - 1.0 : 0.0);
    float slopeY = (within.y >= 11.0 / 12.0 ? 2.0 * edges.b - 1.0 : 0.0)
        - (within.y <= 1.0 / 12.0 ? 2.0 * edges.a - 1.0 : 0.0);
    if (abs(slopeX) < 0.005) slopeX = 0.0;
    if (abs(slopeY) < 0.005) slopeY = 0.0;
    return normalize(vec3(slopeX, slopeY, 0.25));
}

// The normal in the frame of the texture: x along u, y along v, which runs down the image, and z out
// of the surface. The labPBR sidecar keeps a normal map's x and y and a heightmap in its alpha.
// `edges` reads Bedbug's edge form mark, which only an add-on's sidecar carries.
vec3 surface_normal(sampler2D normals, vec2 uv, bool edges) {
    vec2 position = uv * vec2(textureSize(normals, 0));
    vec4 own = texelFetch(normals, clamp(ivec2(floor(position)), ivec2(0), textureSize(normals, 0) - 1), 0);
    if (edges && own.b < 254.5 / 255.0) return surface_edge_normal(own, fract(position));
    vec3 sloped = surface_height_normal(normals, uv);
    if (sloped.x != 0.0 || sloped.y != 0.0) return sloped;
    vec2 xy = texture(normals, uv).rg * 2.0 - 1.0;
    return vec3(xy, sqrt(max(1.0 - dot(xy, xy), 0.0)));
}

// A block texture no texture set describes, whose `_n` TextureSet.undescribed writes with red and
// green of nothing and a whole blue. Read at the full size: a smaller mip level need not keep the mark.
bool surface_undescribed(sampler2D normals, vec2 uv) {
    vec3 mark = textureLod(normals, uv, 0.0).rgb;
    return max(mark.r, mark.g) < 0.02 && mark.b > 254.5 / 255.0;
}

// A pass with no screen to take derivatives on, such as a compute pass, defines SURFACE_NO_DERIVATIVES.
#ifndef SURFACE_NO_DERIVATIVES
// Turns a normal from the texture's frame into the frame `position` is in, from how the position and
// the texture point change across the screen, since the entity vertex carries no tangent.
vec3 surface_to_world(vec3 normal, vec3 face, vec3 position, vec2 uv) {
    vec3 dpx = dFdx(position);
    vec3 dpy = dFdy(position);
    vec2 duvx = dFdx(uv);
    vec2 duvy = dFdy(uv);
    vec3 perpendicularY = cross(dpy, face);
    vec3 perpendicularX = cross(face, dpx);
    vec3 alongU = perpendicularY * duvx.x + perpendicularX * duvy.x;
    vec3 alongV = perpendicularY * duvx.y + perpendicularX * duvy.y;
    float scale = inversesqrt(max(max(dot(alongU, alongU), dot(alongV, alongV)), 1e-20));
    return normalize(mat3(alongU * scale, alongV * scale, face) * normal);
}
#endif
