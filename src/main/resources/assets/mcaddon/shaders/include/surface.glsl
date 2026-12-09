// Bedrock's physically based lighting of one texel. SurfaceLight.shade is the same arithmetic and
// documents it; surface_normal reads a texture set's normal map or heightmap. `sunlit` is how much
// of the directional light reaches the texel past the shadows, 1 where nothing casts any. The Bedbug
// Vibrant shader pack carries a copy of this file.

// Bedrock weighs its sky's ambient light by 0.25 against the sun and its block light's by 0.05
// (deferred_renderer.json); as shares of Java's light map, which a face turned to the sun takes whole.
const float SURFACE_AMBIENT = 0.2;
const float SURFACE_DIRECT = 0.8;
const float SURFACE_BLOCK_AMBIENT = 0.04;
// The illuminance of Bedrock's vanilla sun, which SURFACE_DIRECT of Java's sky light stands for.
const float SURFACE_SUN_LUX = 100.0;
const float SURFACE_DIELECTRIC = 0.04;
const float SURFACE_MIN_ROUGHNESS = 0.05;
const float SURFACE_EPSILON = 1e-4;
const float SURFACE_PI = 3.14159265;

vec3 surface_schlick(vec3 at, vec3 grazing, float cosine) {
    return at + (grazing - at) * pow(1.0 - cosine, 5.0);
}

// The ambient light a surface reflects with no sky probe to reflect: Schlick's term with the
// roughness folded in, times the ambient light.
vec3 surface_ambient_reflection(vec3 albedo, vec3 normal, vec3 view, vec3 mer, vec3 ambientLight) {
    vec3 reflectance = mix(vec3(SURFACE_DIELECTRIC), albedo, mer.r);
    float rough = max(mer.b, SURFACE_MIN_ROUGHNESS);
    float facingView = max(dot(normal, view), 0.0);
    return surface_schlick(reflectance, max(vec3(1.0 - rough), reflectance), facingView) * ambientLight;
}

// The light the sun or the moon reflects off the texel, `sun` being its light where it reaches it.
vec3 surface_direct(vec3 albedo, vec3 normal, vec3 view, vec3 light, vec3 mer, vec3 sun) {
    float metalness = mer.r;
    vec3 reflectance = mix(vec3(SURFACE_DIELECTRIC), albedo, metalness);
    vec3 diffuseColour = albedo * (1.0 - metalness);

    float facingLight = max(dot(normal, light), 0.0);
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

    vec3 diffuse = (vec3(1.0) - fresnel) * diffuseColour * facingLight;
    vec3 specular = fresnel * (SURFACE_PI * distribution * shadowing
        / (4.0 * facingLight * facingView + SURFACE_EPSILON) * facingLight);
    return (diffuse + specular) * sun;
}

// The light a glowing texel gives off: its albedo mixed toward its Rec. 709 luminance by the
// desaturation of the whole-world lighting, times the emissive channel, in linear light. This is
// `DoDeferredShading`'s emissive term with an `emissive_brightness_multiplier` of 1.
vec3 surface_emission(vec3 albedo, float emissive, float desaturation) {
    float grey = dot(albedo, vec3(0.2126, 0.7152, 0.0722));
    return mix(albedo, vec3(grey), desaturation) * emissive;
}

vec3 surface_light(vec3 albedo, vec3 normal, vec3 view, vec3 light, vec3 mer, vec3 sky, vec3 block,
    float sunlit, float desaturation) {
    vec3 direct = surface_direct(albedo, normal, view, light, mer, sky * SURFACE_DIRECT * sunlit);
    vec3 ambientLight = max(sky * SURFACE_AMBIENT, block);
    vec3 reflected = surface_ambient_reflection(albedo, normal, view, mer, ambientLight);
    vec3 ambient = albedo * (1.0 - mer.r) * ambientLight + reflected;
    return direct + ambient + surface_emission(albedo, mer.g, desaturation);
}

// The light a block shedding `emission` gives a point `distanceSquared` blocks from its middle, as a
// share of the light map, as Bedrock's point lights fall off: 90.190359 lumens a unit of emission
// spread over the sphere, by the inverse square with Bedrock's window to nothing at `emission` blocks.
float surface_point_light(float emission, float distanceSquared) {
    float radiusSquared = emission * emission;
    if (distanceSquared >= radiusSquared) return 0.0;
    float reach = distanceSquared / (radiusSquared + SURFACE_EPSILON);
    float window = clamp(1.0 - reach * reach, 0.0, 1.0);
    float candela = 90.190359 * emission / (4.0 * SURFACE_PI);
    return candela * window * window / max(distanceSquared, 0.1) * SURFACE_DIRECT / SURFACE_SUN_LUX;
}

float surface_height(sampler2D normals, ivec2 texel) {
    ivec2 size = textureSize(normals, 0);
    return texelFetch(normals, clamp(texel, ivec2(0), size - 1), 0).a;
}

// A heightmap slopes the surface only within a twelfth of a texel of each edge between two texels,
// by the difference of their heights, as Bedrock's shaders read one; everywhere else it is flat.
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

// The normal in the frame of the texture: x along u, y along v, which runs down the image, and z out
// of the surface. The labPBR sidecar keeps a normal map's x and y and a heightmap in its alpha.
vec3 surface_normal(sampler2D normals, vec2 uv) {
    vec3 sloped = surface_height_normal(normals, uv);
    if (sloped.x != 0.0 || sloped.y != 0.0) return sloped;
    vec2 xy = texture(normals, uv).rg * 2.0 - 1.0;
    return vec3(xy, sqrt(max(1.0 - dot(xy, xy), 0.0)));
}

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

vec3 surface_linear(vec3 encoded) {
    return pow(max(encoded, vec3(0.0)), vec3(2.2));
}

vec3 surface_encoded(vec3 linear) {
    return pow(clamp(linear, 0.0, 1.0), vec3(1.0 / 2.2));
}
