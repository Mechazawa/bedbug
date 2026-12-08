package at.ioexception.mcaddon.bedrock.pbr;

import org.joml.Vector3f;

/**
 * The light one texel of a physically based texture set reflects, in linear light, as the game shades
 * an add-on entity with `surface.glsl` while physically based shading is on.
 *
 * The direct term is the one Bedrock's forward PBR shaders give a directional light: GGX for the
 * distribution, Smith-Schlick with `k = a / 2` for the shadowing, Schlick for the Fresnel term, a
 * roughness of at least 0.05, and a reflectance of 0.04 for anything that is not metal. Java has no
 * light in lux, so the sun's light is Java's sky light at the texel times {@link #DIRECT}, and the
 * diffuse term is that times the albedo and the cosine. Bedrock's diffuse term and its GGX
 * distribution both carry `1/pi`, and the diffuse term here carries none, so the specular term is
 * multiplied by pi to keep the two in Bedrock's proportion.
 *
 * The ambient term is the brighter of Java's block light and {@link #AMBIENT} times its sky light,
 * which with the direct term adds up to what Java's own entity lighting gives a face turned to the
 * light: 0.4 and 0.6. A metal takes it as reflection rather than as diffuse light, weighed by
 * Schlick's Fresnel term with the roughness folded in, since Java has no sky to reflect.
 */
public final class SurfaceLight {
    /** Java's entity lighting gives a face turned away from every light this share of the light. */
    public static final float AMBIENT = 0.4f;
    /** And this share more for a face turned to the light. */
    public static final float DIRECT = 0.6f;

    private static final float DIELECTRIC = 0.04f;
    private static final float MIN_ROUGHNESS = 0.05f;
    private static final float EPSILON = 1e-4f;

    private SurfaceLight() {
    }

    /**
     * The direction the light comes from, out of Java's sun angle in degrees: the sun while it is
     * above the horizon, the moon opposite it while it is not.
     *
     * Java draws the sun turned by the angle about X and then a quarter turn about Y, so at an angle
     * of nothing it stands overhead and it sets in the west, toward negative X.
     */
    public static Vector3f lightDirection(float sunAngle) {
        double radians = Math.toRadians(sunAngle);
        Vector3f sun = new Vector3f((float) -Math.sin(radians), (float) Math.cos(radians), 0);
        return sun.y >= 0 ? sun : sun.negate();
    }

    /**
     * @param albedo the texel's colour times its tint, linear
     * @param normal the surface's normal, the normal map applied, unit length
     * @param view   toward the camera, unit length
     * @param light  toward the light, unit length
     * @param sky    Java's light map at the texel's sky light and no block light, linear
     * @param block  Java's light map at the texel's block light and no sky light, linear
     * @param desaturation the whole-world lighting's `emissive.desaturation`
     */
    public static Vector3f shade(Vector3f albedo, Vector3f normal, Vector3f view, Vector3f light,
        float metalness, float emissive, float roughness, Vector3f sky, Vector3f block,
        float desaturation) {
        Vector3f reflectance = new Vector3f(DIELECTRIC).lerp(albedo, metalness);
        Vector3f diffuseColour = new Vector3f(albedo).mul(1 - metalness);

        float facingLight = Math.max(normal.dot(light), 0);
        float facingView = Math.max(normal.dot(view), 0);
        Vector3f half = new Vector3f(light).add(view).normalize();
        float facingHalf = Math.max(normal.dot(half), 0);
        float viewHalf = Math.max(view.dot(half), 0);

        float rough = Math.max(roughness, MIN_ROUGHNESS);
        float alpha = rough * rough;
        float alphaSquared = alpha * alpha;
        float denominator = facingHalf * facingHalf * (alphaSquared - 1) + 1;
        float distribution = alphaSquared / ((float) Math.PI * denominator * denominator);
        float k = alpha / 2;
        float shadowing = facingView / (facingView * (1 - k) + k + EPSILON)
            * facingLight / (facingLight * (1 - k) + k + EPSILON);
        Vector3f fresnel = schlick(reflectance, new Vector3f(1), viewHalf);

        Vector3f sun = new Vector3f(sky).mul(DIRECT);
        Vector3f diffuse = new Vector3f(1).sub(fresnel).mul(diffuseColour).mul(facingLight);
        Vector3f specular = new Vector3f(fresnel).mul((float) Math.PI * distribution * shadowing
            / (4 * facingLight * facingView + EPSILON) * facingLight);
        Vector3f direct = diffuse.add(specular).mul(sun);

        Vector3f ambientLight = new Vector3f(sky).mul(AMBIENT).max(block);
        Vector3f reflected = schlick(reflectance,
            new Vector3f(1 - rough).max(reflectance), facingView).mul(ambientLight);
        Vector3f ambient = new Vector3f(diffuseColour).mul(ambientLight).add(reflected);

        return direct.add(ambient).add(emission(albedo, emissive, desaturation));
    }

    /**
     * The light a glowing texel gives off: its albedo mixed toward its Rec. 709 luminance by
     * `desaturation`, times the emissive channel. This is `DoDeferredShading`'s emissive term with
     * the `emissive_brightness_multiplier` of 1 that `deferred_renderer.json` states.
     */
    public static Vector3f emission(Vector3f albedo, float emissive, float desaturation) {
        Vector3f grey = new Vector3f(0.2126f * albedo.x + 0.7152f * albedo.y + 0.0722f * albedo.z);
        return new Vector3f(albedo).lerp(grey, desaturation).mul(emissive);
    }

    /** Schlick's approximation, from `at` straight on toward `grazing` at a grazing angle. */
    private static Vector3f schlick(Vector3f at, Vector3f grazing, float cosine) {
        float weight = (float) Math.pow(1 - cosine, 5);
        return new Vector3f(grazing).sub(at).mul(weight).add(at);
    }

    /** The gamma Bedrock decodes a colour texture with. */
    public static float linear(float encoded) {
        return (float) Math.pow(Math.max(encoded, 0), 2.2);
    }

    public static float encoded(float linear) {
        return (float) Math.pow(Math.clamp(linear, 0, 1), 1 / 2.2);
    }
}
