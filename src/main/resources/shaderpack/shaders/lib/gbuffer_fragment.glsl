// The fragment half. Every program writes the colour Java draws (its lightmap and the shade of the
// way a face turns) to colortex0, so a pixel the deferred pass leaves alone looks as it does in
// Java. A program the deferred pass lights (LIT) also writes the albedo, which marks the pixel as
// lit, the normal and light levels the pass lights it with, and the surface its texture set states
// through Iris's labPBR maps, which Bedbug writes from the set as `_n` and `_s`. Geometry with no
// normal, such as a particle, is left to Java's colour.
uniform sampler2D gtexture;
uniform sampler2D lightmap;
uniform float alphaTestRef;
#ifdef LIT
#include "/lib/surface.glsl"
uniform sampler2D normals;
uniform sampler2D specular;
#endif

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in vec3 viewNormal;
in vec3 worldNormal;
in vec3 viewPosition;

#ifdef LIT
/* RENDERTARGETS: 0,1,2,3,4 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 albedoOut;
layout(location = 2) out vec4 surfaceOut;
layout(location = 3) out vec4 materialOut;
layout(location = 4) out vec4 emissiveOut;
#else
/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 colour;
#endif

// Java's own shade of a face by the way it turns: 1 up, 0.5 down, 0.8 north and south, 0.6 east and
// west, mixed by the normal's squared parts for a face between them.
float javaShade(vec3 normal) {
    vec3 squared = normal * normal;
    return squared.x * 0.6 + squared.z * 0.8 + squared.y * (normal.y > 0.0 ? 1.0 : 0.5);
}

vec2 octahedral(vec3 normal) {
    normal /= abs(normal.x) + abs(normal.y) + abs(normal.z);
    vec2 folded = normal.z >= 0.0 ? normal.xy : (1.0 - abs(normal.yx)) * sign(normal.xy);
    return folded * 0.5 + 0.5;
}

void main() {
#ifdef UNTEXTURED
    vec4 albedo = tint;
#else
    vec4 albedo = texture(gtexture, uv) * tint;
#endif
    if (albedo.a < alphaTestRef) discard;
#ifdef LIT
    bool faced = dot(viewNormal, viewNormal) > 1e-6;
    colour = vec4(albedo.rgb * texture(lightmap, lightCoord).rgb
        * (faced ? javaShade(normalize(worldNormal)) : 1.0), albedo.a);
    albedoOut = vec4(albedo.rgb, faced ? 1.0 : 0.0);
    vec3 face = faced ? normalize(viewNormal) : vec3(0.0, 0.0, 1.0);
    surfaceOut = vec4(octahedral(face), lightCoord);

    // `_s` holds labPBR's smoothness, reflectance and emission, which TextureSet.specular wrote from
    // Bedrock's metalness, emissive and roughness: a reflectance of 230 or more is a metal, one of
    // 10 or less no metal at all, and an emission of 255 none.
    vec4 smoothReflectEmit = texture(specular, uv);
    float reflectance = smoothReflectEmit.g * 255.0;
    float metalness = reflectance >= 229.5 ? 1.0 : (reflectance <= 10.5 ? 0.0 : reflectance / 229.0);
    float roughness = (1.0 - smoothReflectEmit.r) * (1.0 - smoothReflectEmit.r);
    vec3 mapped = surface_to_world(surface_normal(normals, uv), face, viewPosition, uv);
    materialOut = vec4(octahedral(mapped), metalness, roughness);
    emissiveOut = vec4(smoothReflectEmit.a * 255.0 >= 254.5 ? 0.0 : smoothReflectEmit.a, 0.0, 0.0, 1.0);
#else
    colour = albedo;
#endif
}
