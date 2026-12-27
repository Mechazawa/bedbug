package at.ioexception.mcaddon.bedrock.pbr;

import at.ioexception.mcaddon.bedrock.Keyframes;
import org.joml.Vector3f;

/**
 * The light one texel of a physically based texture set reflects, in linear light, as the
 * Bedbug Vibrant shader pack shades a surface with `surface.glsl`.
 *
 * The direct term is the one Bedrock's forward PBR shaders give a directional light: GGX for the
 * distribution, Smith-Schlick with `k = a / 2` for the shadowing, Schlick for the Fresnel term, a
 * roughness of at least 0.05, and a reflectance of 0.04 for anything that is not metal. Java has no
 * light in lux, so the sun's light is Java's sky light at the texel times {@link #DIRECT}, and the
 * diffuse term is that times the albedo and the cosine. Bedrock's diffuse term and its GGX
 * distribution both carry `1/pi`, and the diffuse term here carries none, so the specular term is
 * multiplied by pi to keep the two in Bedrock's proportion.
 *
 * The ambient terms are Bedrock's `ActorForwardPBR`'s, read from the Bedrock client 1.26.65.1, in
 * lux and then carried into this frame by {@link #PER_LUX}. See {@link Ambient}. The ambient specular
 * is the sky probe, weighed by the sky light, or where brighter the floor mixed toward the block
 * light's specular share by its luminance times the metalness, times the split sum `F0 A + B`. The
 * probe stands in as Java's sky (`sky_reflection.glsl`).
 */
public final class SurfaceLight {
    /** The share of Java's sky light the sun gives a face turned to it. */
    public static final float DIRECT = 0.8f;
    /** The illuminance of Bedrock's vanilla sun at noon, which {@link #DIRECT} stands for. */
    public static final float SUN_LUX = 100;
    /**
     * The linear light here of one lux of Bedrock's ambient light. {@link #DIRECT} of Java's sky light
     * stands for Bedrock's {@link #SUN_LUX} sun, whose diffuse term carries `1/pi` where the one here
     * carries none, and Bedrock's ambient term carries no `1/pi` either.
     */
    public static final float PER_LUX = DIRECT * (float) Math.PI / SUN_LUX;
    /**
     * The lux a whole emissive channel gives a white texel: `DoDeferredShading`'s `EmissiveMultiplier`,
     * 64 pi (read from the Bedrock client 1.26.65.1).
     */
    public static final float EMISSIVE_LUX = 64 * (float) Math.PI;
    /** The luminous flux of one unit of block light emission, Mojang's calibration of a torch. */
    private static final double LUMENS_PER_EMISSION = 90.190359;

    private static final int ENVIRONMENT_SAMPLES = 16;
    private static final float PROBE_FADE_FLOOR = 0.25f;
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
     * The light at the texel, the sky probe and the light levels that reach it.
     *
     * @param sky     Java's light map at the texel's sky light and no block light, linear
     * @param fullSky Java's light map at full sky light and no block light, linear
     * @param skyLevel the texel's sky light from 0 to 1
     * @param block   Java's light map at the texel's block light and no sky light, less what it holds
     *     where no light reaches, linear
     * @param skyColour Java's sky colour, sRGB, which the probe reflects
     * @param fogColour Java's fog colour, sRGB
     * @param reach   the render distance in blocks
     * @param ambient the lighting file's ambient terms and the camera's sky light
     */
    public record Light(Vector3f sky, Vector3f fullSky, float skyLevel, Vector3f block, Vector3f skyColour,
        Vector3f fogColour, float reach, Ambient ambient) {
        /** Under a full sky with no block light, a sky and fog of `colour` and Mojang's own lighting. */
        public static Light open(Vector3f fullSky, Vector3f colour) {
            return new Light(fullSky, fullSky, 1, new Vector3f(), colour, colour, 128, Ambient.VANILLA);
        }
    }

    /**
     * Bedrock's diffuse ambient light, read from the Bedrock client 1.26.65.1:
     * `max(B Bw + Sky.rgb Sky.w f(s), floor)` in lux. `B` is the block light and `Bw` is 5.625, 0.05
     * times 112.5. `Sky.rgb` is the classic sky colour of the biome temperature at the camera
     * ({@link #skyColour}) and `Sky.w` is 0.25 times the sky intensity times the sun's, the moon's and
     * the ambient lux the lighting file states at the time. `f(s)` is `mix(s^5, s^3, c)` at the sky
     * level `s`, `c` being the camera's sky light as Bedrock eases it. The floor is the ambient colour,
     * its bytes over 255, times its lux. While the camera is in water Bedrock puts the colour
     * {@link #underWater} gives in `Sky.rgb`'s place for the whole frame, which every surface and the
     * water's volume take, and keeps `Sky.w`.
     *
     * @param skyColour   `Sky.rgb`: the temperature's colour ({@link #skyColour}), or {@link #underWater}
     *                    while the camera is in water
     * @param skyStrength `Sky.w`, in lux
     * @param skyIntensity the lighting's `sky.intensity`, which scales the sky probe a surface reflects
     * @param floorColour the whole-world lighting's ambient colour, bytes over 255
     * @param floorLux    the whole-world lighting's ambient illuminance
     * @param cameraSky   the camera's sky light from 0 to 1, as Bedrock eases it
     */
    public record Ambient(Vector3f skyColour, float skyStrength, float skyIntensity, Vector3f floorColour,
        float floorLux, float cameraSky) {
        /** Mojang's own lighting at noon in the plains, with the camera under the open sky. */
        public static final Ambient VANILLA = new Ambient(skyColour(0.8f), 25.005f, 1, new Vector3f(1), 0.02f,
            15 / 16f);

        /** The weight a full sky light at the eye pushes the colour under water toward its own hue by. */
        private static final float UNDER_WATER_PUSH = 0.55f;
        /** The sky level the push is held to at the least, however dark the eye's block. */
        private static final int UNDER_WATER_LEAST_SKY = 2;
        /** The most Bedrock's sky darkening takes off the sky light, at night. */
        private static final int DARKEST = 11;

        /**
         * `Sky.rgb` while the camera is in water, one colour for the whole frame, read from the Bedrock
         * client 1.26.65.1: with `C` the water `fog_color` of the fog in
         * force, its bytes over 255, and `V` its brightest channel, `C b (1 - w) + C / V w`, at the
         * brightness `b` ({@link #underWaterBrightness}) and the push `w` ({@link #underWaterPush}). Both
         * steps keep the ratio of the channels, so the colour always has the fog colour's hue. A black
         * fog colour gives black: the `C / V` term is nothing where `V` is.
         */
        public static Vector3f underWater(Vector3f fogColour, float brightness, float push) {
            float brightest = Math.max(fogColour.x, Math.max(fogColour.y, fogColour.z));
            Vector3f hue = brightest > 0 ? new Vector3f(fogColour).div(brightest) : new Vector3f();
            return new Vector3f(fogColour).mul(brightness * (1 - push)).add(hue.mul(push));
        }

        /**
         * The brightness `b` the water fog colour is darkened by: `0.5 + 0.5 f / (4 - 3 f)` at
         * `f = max(s - D, k) / 15`, `s` and `k` being the sky and block light of the eye's block and `D`
         * the sky darkening ({@link #skyDarkening}).
         */
        public static float underWaterBrightness(int skyLevel, int blockLevel, int darkening) {
            float level = Math.max(Math.max(skyLevel - darkening, blockLevel), 0) / 15f;
            return 0.5f + 0.5f * level / (4 - 3 * level);
        }

        /**
         * The weight `w` the colour is pushed toward its own hue at full brightness by:
         * `0.55 max(s, 2) / 15`, times `(12 - D) / 13` where the sky darkening `D` is over 1.
         */
        public static float underWaterPush(int skyLevel, int darkening) {
            float factor = darkening <= 1 ? 1 : (12 - darkening) / 13f;
            return UNDER_WATER_PUSH * Math.max(skyLevel, UNDER_WATER_LEAST_SKY) / 15 * factor;
        }

        /**
         * Bedrock's sky darkening at this tick of Java's clock, a whole number from nought by day to
         * 11 at night: `floor(11 (1 - clamp(2 cos(2 pi kappa) + 0.5, 0, 1)))` at the sun's turn
         * `kappa` ({@link Keyframes#sunTurn}), read from the Bedrock client 1.26.65.1.
         */
        public static int skyDarkening(int ticks) {
            double day = Math.clamp(2 * Math.cos(2 * Math.PI * Keyframes.sunTurn(ticks)) + 0.5, 0, 1);
            return (int) Math.floor(DARKEST * (1 - day));
        }

        private static final float BLOCK = 5.625f;
        /** Bedrock's `BlockLightIndirectSpecularIntensity`. */
        private static final float BLOCK_SPECULAR = 0.1f;

        /**
         * The classic sky colour of a biome temperature, which Bedrock's sky ambient takes from the
         * biome at the camera (read from the Bedrock client 1.26.65.1) and Java once took for its own
         * biomes' skies: with `k` the temperature over 3, held to -1 and 1, the colour of hue
         * `0.62222 - 0.05 k`, saturation `0.5 + 0.1 k` and full value.
         */
        public static Vector3f skyColour(float temperature) {
            float k = Math.clamp(temperature / 3, -1f, 1f);
            float hue = (0.62222f - 0.05f * k) * 6;
            float saturation = 0.5f + 0.1f * k;
            int sector = (int) Math.floor(hue) % 6;
            float within = hue - (float) Math.floor(hue);
            float low = 1 - saturation;
            float falling = 1 - saturation * within;
            float rising = 1 - saturation * (1 - within);
            return switch (sector) {
                case 0 -> new Vector3f(1, rising, low);
                case 1 -> new Vector3f(falling, 1, low);
                case 2 -> new Vector3f(low, 1, rising);
                case 3 -> new Vector3f(low, falling, 1);
                case 4 -> new Vector3f(rising, low, 1);
                default -> new Vector3f(1, low, falling);
            };
        }

        /** The diffuse ambient light here, at the texel's sky level and block light. */
        public Vector3f diffuse(float skyLevel, Vector3f block) {
            float reach = (float) (Math.pow(skyLevel, 5) + (Math.pow(skyLevel, 3) - Math.pow(skyLevel, 5)) * cameraSky);
            return new Vector3f(skyColour).mul(skyStrength * reach).add(new Vector3f(block).mul(BLOCK)).max(floor())
                .mul(PER_LUX);
        }

        /**
         * The light a volume of air scatters evenly toward the eye per unit of its albedo, as Bedrock's
         * `PopulateVolume` takes it on PC, with no sky samples of its own: `Sky.rgb Sky.w` times the
         * camera's sky light over 16 for every cell, times the isotropic phase `1/(4 pi)`. Bedrock's
         * block light share needs those samples and its floor, `volumetric_fog_min_ambient_value`, is
         * nothing. The unit is the one the air's directional term is in, where a white surface lit by
         * Bedrock's noon sun alone is one: a lux is `pi / SUN_LUX` of it.
         */
        public Vector3f scattered(float cameraSkyLevel) {
            return new Vector3f(skyColour).mul(skyStrength * cameraSkyLevel / (4 * SUN_LUX));
        }

        /**
         * The light a metal throws back where no sky does, here: the floor mixed toward the block
         * light's specular share by that share's luminance in lux, times the metalness.
         */
        public Vector3f local(Vector3f block, float metalness) {
            Vector3f specular = new Vector3f(block).mul(BLOCK * BLOCK_SPECULAR);
            return floor().lerp(specular, Math.clamp(luminance(specular), 0, 1)).mul(metalness * PER_LUX);
        }

        private Vector3f floor() {
            return new Vector3f(floorColour).mul(floorLux);
        }
    }

    /**
     * Bedrock's subsurface scattering of the directional light, read from the Bedrock client 1.26.65.1
     * (`DirectionalLightingPass` and the forward PBR shaders). With `NL` the signed cosine between the
     * normal and the light, a share `s` of the diffuse term wraps round the texel,
     * `mix(max(NL, 0), max((NL + w) / D, 0), s)` under the shadow and Fresnel's `1 - F`, and the light
     * from behind comes through as `T s max((w - NL) / D, 0)`, under neither. `w` is 0.307 and `D` is
     * `(1 + w)^2`. `T` is how much of the light from behind passes what lies between the texel and the
     * light, which the shader reads off the shadow map's thickness.
     *
     * @param share        the texture set's subsurface share, 0 to 1
     * @param transmission `T`, 0 to 1
     */
    public record Scattering(float share, float transmission) {
        public static final Scattering NONE = new Scattering(0, 1);
        public static final float WRAP = 0.307f;
        public static final float SPREAD = (1 + WRAP) * (1 + WRAP);

        /** The front term's cosine, before the shadow. */
        public float front(float signedFacing) {
            float wrapped = Math.max((signedFacing + WRAP) / SPREAD, 0);
            return Math.max(signedFacing, 0) * (1 - share) + wrapped * share;
        }

        /** The light from behind, as a share of the directional light. */
        public float back(float signedFacing) {
            return transmission * share * Math.max((WRAP - signedFacing) / SPREAD, 0);
        }
    }

    /**
     * @param albedo the texel's colour times its tint, linear
     * @param normal the surface's normal, the normal map applied, unit length
     * @param view   toward the camera, unit length
     * @param light  toward the light, unit length
     * @param desaturation the whole-world lighting's `emissive.desaturation`
     */
    public static Vector3f shade(Vector3f albedo, Vector3f normal, Vector3f view, Vector3f light,
        float metalness, float emissive, float roughness, Scattering scattering, Light around, float desaturation) {
        Vector3f reflectance = new Vector3f(DIELECTRIC).lerp(albedo, metalness);
        Vector3f diffuseColour = new Vector3f(albedo).mul(1 - metalness);

        float signedFacing = normal.dot(light);
        float facingLight = Math.max(signedFacing, 0);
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

        Vector3f sun = new Vector3f(around.sky()).mul(DIRECT);
        float back = scattering.back(signedFacing);
        Vector3f diffuse = new Vector3f(1).sub(fresnel).mul(scattering.front(signedFacing))
            .add(back, back, back).mul(diffuseColour);
        Vector3f specular = new Vector3f(fresnel).mul((float) Math.PI * distribution * shadowing
            / (4 * facingLight * facingView + EPSILON) * facingLight);
        Vector3f direct = diffuse.add(specular).mul(sun);

        Vector3f ambientLight = around.ambient().diffuse(around.skyLevel(), around.block());
        Vector3f reflected = new Vector3f(view).negate().reflect(normal);
        Vector3f skyReflected = prefilteredSky(reflected, rough, around)
            .mul(skyReflectionWeight(around.skyLevel(), around.ambient().skyIntensity()));
        float[] split = BrdfTable.at(facingView, rough);
        Vector3f ambientSpecular = environment(skyReflected, around.ambient().local(around.block(), metalness))
            .mul(new Vector3f(reflectance).mul(split[0]).add(split[1], split[1], split[1]));
        Vector3f ambient = diffuseColour.mul(ambientLight).add(ambientSpecular);

        return direct.add(ambient).add(emission(albedo, emissive, desaturation));
    }

    /**
     * What the ambient specular reflects before the split sum, as `surface_environment` works it out:
     * the weighed sky probe, or the light a metal throws back where that is brighter.
     */
    static Vector3f environment(Vector3f skyReflected, Vector3f local) {
        return luminance(skyReflected) >= luminance(local) ? new Vector3f(skyReflected) : new Vector3f(local);
    }

    /**
     * How much of the sky a surface reflects at this sky light under a lighting of this sky intensity,
     * as `skyReflectionWeight` weighs it.
     */
    static float skyReflectionWeight(float skyLevel, float skyIntensity) {
        float fade = Math.clamp((skyLevel * 16 - 12) / 3, 0, 1);
        return fade * fade * fade * 0.5f * skyIntensity;
    }

    /** Java's sky toward `direction`, linear, as `skyProbe` paints it while the sky scattering paints nothing. */
    private static Vector3f skyProbe(Vector3f direction, Light around) {
        float fogged = direction.y > 0 ? Math.clamp(16 / (direction.y * around.reach()), 0, 1) : 1;
        return linear(new Vector3f(around.skyColour()).lerp(around.fogColour(), fogged)).mul(probeFade(direction));
    }

    /**
     * The share of the sky Bedrock's probe keeps toward `direction`, as `probeFade` in
     * `sky_reflection.glsl` works it out. Read from the Bedrock client 1.26.65.1: the probe is a cube
     * whose upward face keeps the whole sky and whose downward face a quarter, and each side face keeps
     * the whole above its horizon row, fading by its row on the face to a quarter an eighth of the face
     * from its foot.
     */
    public static float probeFade(Vector3f direction) {
        float side = Math.max(Math.abs(direction.x), Math.abs(direction.z));
        if (Math.abs(direction.y) >= side) return direction.y > 0 ? 1 : PROBE_FADE_FLOOR;
        float row = (direction.y / side + 1) / 2;
        return Math.max(PROBE_FADE_FLOOR, Math.min(row, 0.5f) / 0.5f);
    }

    /** The probe toward `reflected` blurred by GGX, as `prefilteredSky` blurs it. */
    static Vector3f prefilteredSky(Vector3f reflected, float roughness, Light around) {
        float lookup = 1 - (1 - roughness) * (1 - roughness);
        if (lookup < 0.02f) return skyProbe(reflected, around);
        float alpha = lookup * lookup;
        Vector3f sum = new Vector3f();
        float weights = 0;
        for (int index = 0; index < ENVIRONMENT_SAMPLES; index++) {
            Vector3f halfway = ggxHalfway(index, alpha, reflected);
            Vector3f toward = new Vector3f(halfway).mul(2 * reflected.dot(halfway)).sub(reflected).normalize();
            float facing = Math.max(reflected.dot(toward), 0);
            sum.add(skyProbe(toward, around).mul(facing));
            weights += facing;
        }
        return sum.div(Math.max(weights, 0.001f));
    }

    private static Vector3f ggxHalfway(int index, float alpha, Vector3f normal) {
        float phi = (float) (2 * Math.PI * index / ENVIRONMENT_SAMPLES);
        float xi = Integer.toUnsignedLong(Integer.reverse(index)) * 2.3283064365386963e-10f;
        float cosTheta = (float) Math.sqrt((1 - xi) / (1 + (alpha * alpha - 1) * xi));
        float sinTheta = (float) Math.sqrt(1 - cosTheta * cosTheta);
        Vector3f up = Math.abs(normal.z) < 0.999f ? new Vector3f(0, 0, 1) : new Vector3f(1, 0, 0);
        Vector3f tangent = new Vector3f(up).cross(normal).normalize();
        Vector3f bitangent = new Vector3f(normal).cross(tangent);
        return tangent.mul((float) Math.cos(phi) * sinTheta).add(bitangent.mul((float) Math.sin(phi) * sinTheta))
            .add(new Vector3f(normal).mul(cosTheta));
    }

    private static float luminance(Vector3f colour) {
        return 0.2126f * colour.x + 0.7152f * colour.y + 0.0722f * colour.z;
    }

    /**
     * The squared distance nearer than which a point light gives no more. Bedrock's shader holds it at
     * 0.1, which a torch standing on a floor, half a block from the floor under it, turns into a hot spot
     * four times as bright as a block off. Bedrock on PC draws no point lights, so here the floor is the
     * light a block off, decided here.
     */
    public static final float NEAREST_SQUARED = 1;

    /**
     * The light a block shedding `emission` gives a point `offset` from its middle, as a share of
     * Java's light map, as `surface_point_light` works it out: Bedrock's point light, its flux spread
     * evenly over the sphere and falling by the inverse square, with the window `(1 - (d / r)^4)^2`
     * that takes it to nothing at a radius of `emission` blocks, in lux over the {@link #SUN_LUX} that
     * {@link #DIRECT} stands for. The distance `d` is the Manhattan distance, as Bedrock's
     * `ManhattanDistAttenuationEnabled` is 1 (read from the Bedrock client 1.26.65.1). Nearer than
     * {@link #NEAREST_SQUARED} the light is held at what it gives there.
     */
    public static float pointLight(float emission, Vector3f offset) {
        float manhattan = Math.abs(offset.x) + Math.abs(offset.y) + Math.abs(offset.z);
        float distanceSquared = manhattan * manhattan;
        float radiusSquared = emission * emission;
        if (distanceSquared >= radiusSquared) return 0;
        float reach = distanceSquared / (radiusSquared + EPSILON);
        float window = Math.clamp(1 - reach * reach, 0, 1);
        double candela = LUMENS_PER_EMISSION * emission / (4 * Math.PI);
        return (float) (candela * window * window / Math.max(distanceSquared, NEAREST_SQUARED)) * DIRECT / SUN_LUX;
    }

    /**
     * The light a glowing texel gives off: its albedo mixed toward its Rec. 709 luminance by
     * `desaturation`, times the emissive channel and {@link #EMISSIVE_LUX}. This is `DoDeferredShading`'s
     * emissive term.
     */
    public static Vector3f emission(Vector3f albedo, float emissive, float desaturation) {
        Vector3f grey = new Vector3f(0.2126f * albedo.x + 0.7152f * albedo.y + 0.0722f * albedo.z);
        return new Vector3f(albedo).lerp(grey, desaturation).mul(emissive * EMISSIVE_LUX * PER_LUX);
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

    /** The same for each channel of `encoded`, in place. */
    public static Vector3f linear(Vector3f encoded) {
        return encoded.set(linear(encoded.x), linear(encoded.y), linear(encoded.z));
    }

    public static float encoded(float linear) {
        return (float) Math.pow(Math.clamp(linear, 0, 1), 1 / 2.2);
    }
}
