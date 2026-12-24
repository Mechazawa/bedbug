// The fragment half. Every program writes the colour Java draws (its lightmap and the shade of the
// way a face turns) to colortex0, so a pixel the deferred pass leaves alone looks as it does in
// Java. A program the deferred pass lights (LIT) also writes the albedo, which marks the pixel as
// lit, the normal and light levels the pass lights it with, and the surface its texture set states
// through Iris's labPBR maps, which Bedbug writes from the set as `_n` and `_s`. Geometry with no
// normal is left to Java's colour. Any other program clears the mark, or the deferred pass would light
// the surface behind it in its place: a lead, drawn untextured, then shows only its shadow. LIT and
// UNTEXTURED are tested with `#if defined`, because Iris lists a macro tested with `#ifdef` as a
// setting on the pack's settings screen. An untextured program takes Java's light map, as Java's
// lead does. Drawn after the translucent terrain (a translucent held item, the block outline, the
// world border, an alpha tested particle), a fragment also covers the translucent layer behind it by its alpha
// (`blend.<program>.colortex12` in shaders.properties), which the composite pass otherwise lays over
// it; at any other stage it writes nothing there.
uniform sampler2D gtexture;
uniform sampler2D lightmap;
uniform float alphaTestRef;
uniform int renderStage;
#include "/lib/common.glsl"
#if defined LIT
#include "/lib/surface.glsl"
uniform sampler2D normals;
uniform sampler2D specular;
uniform mat4 gbufferModelView;
#endif

in vec2 uv;
in vec2 lightCoord;
in vec4 tint;
in float occlusion;
flat in int addonBlock;
flat in int leafBlock;
in vec3 viewNormal;
in vec3 worldNormal;
in vec3 viewPosition;

#if defined LIT
/* RENDERTARGETS: 0,1,2,3,4,12,13 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 albedoOut;
layout(location = 2) out vec4 surfaceOut;
layout(location = 3) out vec4 materialOut;
layout(location = 4) out vec4 emissiveOut;
layout(location = 5) out vec4 translucentCover;
layout(location = 6) out vec4 translucentDistanceCover;
#else
/* RENDERTARGETS: 0,1,12,13 */
layout(location = 0) out vec4 colour;
layout(location = 1) out vec4 albedoOut;
layout(location = 2) out vec4 translucentCover;
layout(location = 3) out vec4 translucentDistanceCover;
#endif

bool afterTranslucentTerrain() {
    return renderStage == MC_RENDER_STAGE_HAND_TRANSLUCENT || renderStage == MC_RENDER_STAGE_OUTLINE
        || renderStage == MC_RENDER_STAGE_DEBUG || renderStage == MC_RENDER_STAGE_WORLD_BORDER
        || renderStage == MC_RENDER_STAGE_TRIPWIRE || renderStage == MC_RENDER_STAGE_PARTICLES;
}

void main() {
    // While the pack draws, the cut out terrain is drawn with culling off (DoubleSidedCutout), as Bedrock
    // draws its leaves, and the back of a leaf face is lit with its normal turned toward the eye (FINDINGS-RE
    // 113.2). Every other cut out block keeps Java's culling: a crossed plant carries a quad for each side.
    bool backFace = !gl_FrontFacing && (renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT
        || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT_MIPPED);
    if (backFace && leafBlock == 0) discard;
    // Only an add-on block's sidecars carry Bedbug's marks (ADDON_BLOCK in common.glsl). An entity is not
    // told apart: Iris draws every submit under the id of the entity that made it, the items and armour
    // the entity wears included.
    bool fromAddon = addonBlock == 1;
#if defined UNTEXTURED
    vec4 albedo = tint;
#else
    vec4 texel = texture(gtexture, uv);
    vec4 albedo = texel * tint;
#endif
#if defined LIT && !defined UNTEXTURED
    // A tint mask (AlphaMaskedTint): an `_s` blue of 1 to 64 holds the texture's alpha a, and the
    // texel is Bedrock's mix(t, t x tint, a) at an alpha of one (FINDINGS-RE 53.3). The tint carries
    // the occlusion, so mix(t, t x c, a) x occlusion is t x mix(occlusion, tint, a).
    float tintMask = fromAddon
        ? texelFetch(specular, ivec2(uv * vec2(textureSize(specular, 0))), 0).b * 255.0 : 0.0;
    if (tintMask > 0.5 && tintMask < 64.5) {
        albedo = vec4(texel.rgb * mix(vec3(occlusion), tint.rgb, (tintMask - 1.0) / 63.0), 1.0);
    }
#endif
    if (albedo.a < alphaTestRef) discard;
    // From 26.3 Java draws the enchantment glint in the pass of the surface it lies on, where Iris hands
    // it to the program through mc_sampleGlint. Java and Bedrock both add its square to the colour, and
    // Bedrock adds it to the albedo before the albedo is decoded, so it is lit as the surface under it
    // (FINDINGS-RE section 65.7). Before 26.3 the glint is a pass of its own (gbuffers_armor_glint).
    vec3 glint = vec3(0.0);
#if defined IRIS_INLINE_GLINT
    if (mc_hasGlint()) {
        glint = mc_sampleGlint();
        glint *= glint;
    }
#endif
    translucentCover = vec4(0.0, 0.0, 0.0, afterTranslucentTerrain() ? albedo.a : 0.0);
    translucentDistanceCover = translucentCover;
#if defined LIT
    // The fire on a burning entity, whose vertex colour FlameMarkMixin gives an alpha of 254: Bedrock
    // draws it alpha tested at half, with no texture set, so it glows whole and is fully rough.
    bool flame = abs(tint.a * 255.0 - 254.0) < 0.25;
    if (flame && albedo.a < 0.5) discard;
    bool faced = dot(viewNormal, viewNormal) > 1e-6;
    // Bedrock's G-buffer albedo is the texture times a vertex colour holding the shade of the face and
    // its occlusion, before the colour is decoded, so every light the deferred pass adds takes the shade.
    vec3 shaded = albedo.rgb * (faced ? javaShade(normalize(worldNormal)) : 1.0);
    colour = vec4(shaded * texture(lightmap, lightCoord).rgb + glint, albedo.a);
    shaded = min(shaded + glint, vec3(1.0));
    albedoOut = vec4(shaded, faced ? 1.0 : 0.0);
    vec3 face = faced ? normalize(viewNormal) : vec3(0.0, 0.0, 1.0);
    if (backFace) face = -face;
    surfaceOut = vec4(octahedral(face), lightCoord);

    // `_s` holds labPBR's smoothness, reflectance and emission, which TextureSet.specular wrote from
    // Bedrock's metalness, emissive and roughness: a reflectance of 230 or more is a metal, one of
    // 10 or less no metal at all, and an emission of 255 none.
    // Its blue is the subsurface share s as 65 + 190 s, anything under 65 none. Bedrock's G-buffer keeps
    // the metalness and the share in one byte, the larger winning and the share winning a tie, so a
    // texel keeps only one of the two.
    vec4 smoothReflectEmit = texture(specular, uv);
    float reflectance = smoothReflectEmit.g * 255.0;
    float metalness = reflectance >= 229.5 ? 1.0 : (reflectance <= 10.5 ? 0.0 : reflectance / 229.0);
    float roughness = (1.0 - smoothReflectEmit.r) * (1.0 - smoothReflectEmit.r);
    float subsurface = clamp((smoothReflectEmit.b * 255.0 - 65.0) / 190.0, 0.0, 1.0);
    if (subsurface > 0.0 && subsurface >= metalness) metalness = 0.0;
    else subsurface = 0.0;
    // A block texture no texture set describes carries an `_n` of red and green nothing
    // (TextureSet.undescribed): Bedrock lights it facing the world's up on every face.
    vec3 mapped = surface_to_world(surface_normal(normals, uv, fromAddon), face, viewPosition, uv);
    if (surface_undescribed(normals, uv)) mapped = mat3(gbufferModelView) * vec3(0.0, 1.0, 0.0);
    float emission = smoothReflectEmit.a * 255.0 >= 254.5 ? 0.0 : smoothReflectEmit.a;
    if (flame) {
        metalness = 0.0;
        roughness = 1.0;
        subsurface = 0.0;
        emission = 1.0;
        mapped = face;
    }
    materialOut = vec4(octahedral(mapped), metalness, roughness);
    emissiveOut = vec4(emission, subsurface, 0.0, 1.0);
#else
#if defined UNTEXTURED
    colour = vec4(albedo.rgb * texture(lightmap, lightCoord).rgb + glint, albedo.a);
#else
    colour = vec4(albedo.rgb + glint, albedo.a);
#endif
    albedoOut = vec4(0.0);
#endif
}
