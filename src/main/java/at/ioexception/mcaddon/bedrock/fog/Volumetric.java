package at.ioexception.mcaddon.bedrock.fog;

import at.ioexception.mcaddon.bedrock.water.WaterOptics;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.DoubleStream;

/**
 * The `volumetric` block of a fog file: for each medium Bedrock names (`air`, `water`), how dense the
 * fog is, how much light it scatters and absorbs, and which way it scatters.
 *
 * A density is per block, so a medium's extinction per block is its density times its coefficients.
 */
public record Volumetric(Map<String, Density> density, Map<String, Coefficients> coefficients,
    Map<String, Float> henyeyGreensteinG) {

    private static final Vector3fc LUMA = new Vector3f(0.2126f, 0.7152f, 0.0722f);
    /** The air's asymmetry while no fog states one, read from the Bedrock client 1.26.65.1. */
    public static final float AIR_G = 0.75f;

    /**
     * How dense a medium is at a height.
     *
     * As read from the Bedrock client 1.26.65.1 (`HeightFogScaleBias`), the share of `max_density` at height `y`
     * is {@code clamp((zero - y) / max(1, zero - max), 0, 1)}, `zero` and `max` being
     * `zero_density_height` and `max_density_height`: full at and below `max_density_height`, nothing
     * at and above `zero_density_height`. Two equal heights, as Mojang's own files state 320 for both,
     * or a `zero_density_height` under `max_density_height`, make a ramp one block tall just under
     * `zero_density_height`. A medium stating `uniform`, or no height at all, is as dense everywhere.
     */
    public record Density(float maxDensity, boolean uniform, float zeroDensityHeight, float maxDensityHeight) {

        /** The lowest and highest height a file may state, read from the Bedrock client 1.26.65.1. */
        private static final float LOWEST_HEIGHT = -64;
        private static final float HIGHEST_HEIGHT = 320;

        static Density tryFrom(JsonObject block) {
            if (block == null) return null;

            boolean heights = block.has("zero_density_height") && block.has("max_density_height");
            return new Density((float) Json.number(block, "max_density", 0f),
                !heights || block.has("uniform") && block.get("uniform").getAsBoolean(),
                height(block, "zero_density_height"), height(block, "max_density_height"));
        }

        private static float height(JsonObject block, String field) {
            return Math.clamp((float) Json.number(block, field, 0f), LOWEST_HEIGHT, HIGHEST_HEIGHT);
        }

        /**
         * The density record blended down Bedrock's fog stack (read from the Bedrock client 1.26.65.1):
         * one entry per place of the biome layer, null where no fog there states it, which takes
         * `fallback`. The density and both heights are each the mean over the places. A place stating a
         * `uniform` density is left out of the heights, and the blend is uniform only where every place
         * is: decided here, as the client's handling of `uniform` in the blend was not read.
         */
        public static Density layered(List<Density> places, Density fallback) {
            List<Density> stated = places.stream().map(given -> given == null ? fallback : given).toList();
            float density = (float) stated.stream().mapToDouble(Density::maxDensity).average().orElse(0);
            List<Density> ramps = stated.stream().filter(given -> !given.uniform()).toList();
            if (ramps.isEmpty()) return new Density(density, true, 0, 0);
            return new Density(density, false,
                (float) ramps.stream().mapToDouble(Density::zeroDensityHeight).average().orElseThrow(),
                (float) ramps.stream().mapToDouble(Density::maxDensityHeight).average().orElseThrow());
        }

        /**
         * This record moved `share` of the way to `other`. A uniform record takes the other's heights,
         * so it adds no ramp of its own, and the result is uniform only where both are.
         */
        public Density mix(Density other, float share) {
            float density = lerp(maxDensity, other.maxDensity, share);
            if (uniform && other.uniform) return new Density(density, true, 0, 0);

            Density from = uniform ? other : this;
            Density to = other.uniform ? this : other;
            return new Density(density, false, lerp(from.zeroDensityHeight, to.zeroDensityHeight, share),
                lerp(from.maxDensityHeight, to.maxDensityHeight, share));
        }

        /** The share of `max_density` at this height, from nothing to one. */
        public float share(float height) {
            if (uniform) return 1f;
            return Math.clamp((zeroDensityHeight - height) / span(), 0f, 1f);
        }

        private float span() {
            return Math.max(1f, zeroDensityHeight - maxDensityHeight);
        }

        /**
         * The density summed along a straight path `length` blocks long that runs from height `from`
         * to height `to`, each block weighed by a weight that runs in a straight line from `weightFrom`
         * to `weightTo` along the path.
         */
        public float along(float from, float to, float length, float weightFrom, float weightTo) {
            float rise = to - from;
            if (uniform || Math.abs(rise) < 1e-4f) {
                return maxDensity * share((from + to) / 2) * length * (weightFrom + weightTo) / 2;
            }

            // The share is a straight line between the ramp's two ends and so is the weight, so
            // Simpson's rule is exact on each piece between them.
            float[] cuts = {0, Math.clamp((zeroDensityHeight - span() - from) / rise, 0f, 1f),
                Math.clamp((zeroDensityHeight - from) / rise, 0f, 1f), 1};
            Arrays.sort(cuts);
            double sum = 0;
            for (int i = 0; i + 1 < cuts.length; i++) {
                float start = cuts[i];
                float end = cuts[i + 1];
                if (end <= start) continue;
                float middle = (start + end) / 2;
                sum += (end - start) / 6 * (weighedShare(from, rise, start, weightFrom, weightTo)
                    + 4 * weighedShare(from, rise, middle, weightFrom, weightTo)
                    + weighedShare(from, rise, end, weightFrom, weightTo));
            }
            return (float) (maxDensity * sum * length);
        }

        private float weighedShare(float from, float rise, float part, float weightFrom, float weightTo) {
            return share(from + rise * part) * lerp(weightFrom, weightTo, part);
        }

        JsonObject encode() {
            JsonObject json = new JsonObject();
            json.addProperty("max_density", maxDensity);
            json.addProperty("uniform", uniform);
            json.addProperty("zero_density_height", zeroDensityHeight);
            json.addProperty("max_density_height", maxDensityHeight);
            return json;
        }

        static Density decode(JsonObject json) {
            return new Density((float) Json.numberWithoutReport(json, "max_density", 0f),
                json.get("uniform").getAsBoolean(),
                (float) Json.numberWithoutReport(json, "zero_density_height", 0f),
                (float) Json.numberWithoutReport(json, "max_density_height", 0f));
        }
    }

    /**
     * How much light a medium scatters and absorbs per unit of density, per channel.
     *
     * As read from the Bedrock client 1.26.65.1: the volume's extinction is one channel, the Rec. 709 luminance
     * of both coefficients summed, and the albedo is per channel, each channel's scattering over that
     * channel's scattering and absorption, nothing where that sum is under `WaterOptics.LEAST`.
     */
    public record Coefficients(Vector3fc scattering, Vector3fc absorption) {

        static Coefficients tryFrom(JsonObject block) {
            if (block == null) return null;

            return new Coefficients(rgb(block.get("scattering")), rgb(block.get("absorption")));
        }

        public float extinction() {
            return perChannel().dot(LUMA);
        }

        /** The scattering and absorption summed in each channel. */
        public Vector3f perChannel() {
            return new Vector3f(scattering).add(absorption);
        }

        /** The share of the light lost on the way that is scattered toward the eye, per channel. */
        public Vector3f albedo() {
            Vector3f sum = perChannel();
            return new Vector3f(share(scattering.x(), sum.x), share(scattering.y(), sum.y),
                share(scattering.z(), sum.z));
        }

        private static float share(float scattered, float lost) {
            return lost < WaterOptics.LEAST ? 0 : scattered / lost;
        }

        JsonObject encode() {
            JsonObject json = new JsonObject();
            json.add("scattering", array(scattering));
            json.add("absorption", array(absorption));
            return json;
        }

        static Coefficients decode(JsonObject json) {
            return tryFrom(json);
        }

        private static JsonArray array(Vector3fc value) {
            JsonArray array = new JsonArray();
            array.add(value.x());
            array.add(value.y());
            array.add(value.z());
            return array;
        }

        private static Vector3fc rgb(JsonElement value) {
            if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() < 3) return new Vector3f();

            JsonArray channels = value.getAsJsonArray();
            return new Vector3f((float) Json.number(channels.get(0), 0), (float) Json.number(channels.get(1), 0),
                (float) Json.number(channels.get(2), 0));
        }
    }

    /**
     * The Henyey-Greenstein phase function for light leaving at `cosine` to the way it came, per
     * steradian, at the asymmetry `g`, which Bedrock clamps to 0.99 either way for the air and the
     * water alike. Bedrock's `PopulateVolume` evaluates it with the view ray and the light's
     * direction (`volume.glsl`).
     */
    public static float henyeyGreenstein(float asymmetry, float cosine) {
        float g = Math.clamp(asymmetry, -0.99f, 0.99f);
        float denominator = 1 + g * g - 2 * g * cosine;
        return (float) ((1 - g * g) / (4 * Math.PI * denominator * Math.sqrt(denominator)));
    }

    /**
     * The distance fog over a ray from the eye, which Bedrock's `PopulateVolume` takes the air away by:
     * each froxel holds `1 - f` of its in-scatter and its extinction, `f` the distance fog at its
     * distance (read from the Bedrock client 1.26.65.1). The fog is the composite's: a straight ramp
     * from `start` to `end` blocks of distance from the eye, and the edge of the render distance, a ramp
     * from `edgeStart` to `edgeEnd` over the larger of the distance across the ground and the height,
     * whichever is thicker.
     */
    public record DistanceFade(float start, float end, float edgeStart, float edgeEnd) {
        /** A fog that never thickens, which leaves the air whole. */
        public static final DistanceFade NONE = new DistanceFade(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE,
            Float.MAX_VALUE);

        /**
         * The fog the pack draws at a render distance of `renderDistance` blocks: the fog distances
         * Bedbug painted, or none, and the edge, which starts a tenth of the render distance short of
         * it, at least 4 and at most 64 blocks.
         */
        public static DistanceFade of(FogDefinition.Medium painted, float renderDistance) {
            float edgeStart = renderDistance - Math.clamp(renderDistance / 10, 4f, 64f);
            return painted == null ? new DistanceFade(Float.MAX_VALUE, Float.MAX_VALUE, edgeStart, renderDistance)
                : new DistanceFade(painted.start(), painted.end(), edgeStart, renderDistance);
        }

        /** The fog at `ray` blocks along a ray rising `rise` a block. */
        public float share(float ray, float rise) {
            return Math.max(ramp(ray, start, end), ramp(ray * across(rise), edgeStart, edgeEnd));
        }

        /**
         * The distances along a ray rising `rise` a block where the fog bends: where either ramp starts or
         * ends, and where the two ramps cross. Between two of them the fog is a straight line.
         */
        DoubleStream kinks(float rise) {
            float across = across(rise);
            double sphereSlope = 1.0 / Math.max(end - start, 1e-4f);
            double edgeSlope = across / Math.max(edgeEnd - edgeStart, 1e-4f);
            double crossing = (edgeStart / Math.max(edgeEnd - edgeStart, 1e-4f) - start * sphereSlope)
                / (edgeSlope - sphereSlope);
            return DoubleStream.of(start, end, edgeStart / across, edgeEnd / across, crossing)
                .filter(Double::isFinite);
        }

        /** How far across the ground or up a block of a ray rising `rise` reaches, whichever is more. */
        private static float across(float rise) {
            return Math.max((float) Math.sqrt(Math.max(0, 1 - rise * rise)), Math.abs(rise));
        }

        private static float ramp(float distance, float from, float to) {
            return Math.clamp((distance - from) / Math.max(to - from, 1e-4f), 0f, 1f);
        }
    }

    /**
     * One medium whole: where the fog is and what it does to the light crossing it.
     *
     * A path through it keeps `exp(-tau)` of what lies behind it, `tau` being the extinction summed
     * along the path. The light it scatters toward the eye is the same at every point of the path, so
     * the scattered light reaching the eye is that light times `1 - exp(-tau)`, whatever the density
     * does on the way. That is the closed form of Bedrock's `VolumeScattering` march.
     */
    public record Volume(Density density, Coefficients coefficients, float henyeyGreensteinG) {

        /**
         * How far along the view axis the air reaches, in blocks. Bedrock's volume is 96 slices from
         * 0.025 to 250 blocks of view depth spaced by `exp(4t)` (`near_plane`, `far_plane` and
         * `depth_slices` of its renderer's `volumetric_fog_configuration.pc.ultra.json`), and a pixel past
         * the centre of the last slice reads that slice (`DeferredShading`).
         */
        public static final float REACH = sliceDepth(95.5f / 96);
        /**
         * Where Bedrock's `VolumeScattering` starts counting the air, the centre of a slice half a slice
         * before the first, a little behind the eye. Each step is the view depth between two slice
         * centres, whatever the angle of the ray.
         */
        public static final float START = sliceDepth(-0.5f / 96);

        private static float sliceDepth(float share) {
            return (float) (0.025 + (250 - 0.025) * Math.expm1(4 * share) / Math.expm1(4));
        }

        /**
         * What a place whose fogs state no air takes from the bottom of Bedrock's fog stack, read from
         * the Bedrock client 1.26.65.1: a density of 0.05 under a zero density height of 500, a grey
         * scattering of 0.02, no absorption and an asymmetry of {@link #AIR_G}, a haze of 0.001 a block.
         */
        public static final Volume FALLBACK_AIR = new Volume(new Density(0.05f, false, 500, 500),
            new Coefficients(new Vector3f(0.02f), new Vector3f()), AIR_G);
        /**
         * The weather's density record at the bottom of the stack. The client uploads 0.004 a block in
         * full rain where no fog states any air or weather, with the air's albedo of one. Decided here:
         * that is a density of 0.2 under the air's coefficients, as the client's split of the two was
         * not read.
         */
        public static final Density FALLBACK_WEATHER = new Density(0.2f, false, 500, 500);

        /**
         * One medium blended down Bedrock's fog stack (read from the Bedrock client 1.26.65.1): each list
         * holds one entry per place of the biome layer, the setting of the first fog there that states it,
         * or null where none does, which takes `fallback`'s. The density record
         * ({@link Density#layered}), the scattering, the absorption and the asymmetry are each the mean
         * over the places, and the extinction and the albedo are worked out from them after.
         */
        public static Volume layered(List<Density> densities, List<Coefficients> coefficients,
            List<Float> asymmetries, Volume fallback) {
            Vector3f scattering = coefficients.stream()
                .map(given -> (given == null ? fallback.coefficients : given).scattering())
                .collect(Vector3f::new, Vector3f::add, Vector3f::add).div(Math.max(1, coefficients.size()));
            Vector3f absorption = coefficients.stream()
                .map(given -> (given == null ? fallback.coefficients : given).absorption())
                .collect(Vector3f::new, Vector3f::add, Vector3f::add).div(Math.max(1, coefficients.size()));
            float asymmetry = (float) asymmetries.stream()
                .mapToDouble(given -> given == null ? fallback.henyeyGreensteinG : given)
                .average().orElse(fallback.henyeyGreensteinG);
            return new Volume(Density.layered(densities, fallback.density),
                new Coefficients(scattering, absorption), asymmetry);
        }

        /** Whether this medium dims anything: a density and some scattering or absorption. */
        public boolean dims() {
            return density.maxDensity() > 0 && coefficients.extinction() > 0;
        }

        /** This medium with `other` in place of its density record. */
        public Volume withDensity(Density other) {
            return new Volume(other, coefficients, henyeyGreensteinG);
        }

        /**
         * This medium moved `share` of the way to `target`, each setting on its own, as Bedrock eases
         * its volumetric settings once a frame.
         */
        public Volume toward(Volume target, float share) {
            Coefficients light = new Coefficients(
                new Vector3f(coefficients.scattering()).lerp(target.coefficients.scattering(), share),
                new Vector3f(coefficients.absorption()).lerp(target.coefficients.absorption(), share));
            return new Volume(density.mix(target.density, share), light,
                lerp(henyeyGreensteinG, target.henyeyGreensteinG, share));
        }

        /**
         * The extinction summed along a ray from the eye at height `eyeHeight`, rising `rise` a block of
         * ray and covering `alongRay` blocks of ray a block of view depth, to `viewDepth` blocks of view
         * depth: counted by view depth from {@link #START} to no further than {@link #REACH}, as
         * Bedrock's `VolumeScattering` steps, each block taking `1 - f` of the air, `f` the distance fog
         * at its distance from the eye.
         */
        public float opticalDepth(float eyeHeight, float rise, float alongRay, float viewDepth, DistanceFade fade) {
            float end = Math.min(viewDepth, REACH);
            // The fade is a straight line between its kinks, so each piece between them is summed whole.
            double[] depths = DoubleStream.concat(DoubleStream.of(START, end),
                    fade.kinks(rise).map(ray -> ray / alongRay).filter(depth -> depth > START && depth < end))
                .sorted().toArray();
            float sum = 0;
            for (int i = 0; i + 1 < depths.length; i++) {
                float from = (float) depths[i];
                float to = (float) depths[i + 1];
                sum += density.along(eyeHeight + rise * alongRay * from, eyeHeight + rise * alongRay * to,
                    to - from, 1 - fade.share(from * alongRay, rise), 1 - fade.share(to * alongRay, rise));
            }
            return coefficients.extinction() * sum;
        }

        /**
         * A surface seen through the medium: `surface` dimmed by the path, plus the light the path
         * scatters toward the eye. `directional` is the radiance of the sun or moon, which reaches the
         * eye through the phase function, and `ambient` a radiance arriving evenly from all around,
         * which any phase function scatters whole.
         *
         * @param directionHeight the rise of the view ray per block
         * @param viewDepth how far the surface lies along the view axis, which {@link #REACH} bounds and
         *     which measures the air the path crosses
         * @param cosineToLight the cosine between the view ray and the way to the light
         * @param fade the distance fog, which takes the air away as it thickens
         */
        public Vector3f shade(Vector3fc surface, float eyeHeight, float directionHeight, float distance,
            float viewDepth, float cosineToLight, Vector3fc directional, Vector3fc ambient, DistanceFade fade) {
            float transmittance = (float) Math.exp(-opticalDepth(eyeHeight, directionHeight, distance / viewDepth,
                viewDepth, fade));
            Vector3f scattered = new Vector3f(directional).mul(henyeyGreenstein(henyeyGreensteinG, cosineToLight))
                .add(ambient).mul(coefficients.albedo()).mul(1 - transmittance);
            return new Vector3f(surface).mul(transmittance).add(scattered);
        }
    }

    static Volumetric tryFrom(JsonObject block) {
        if (block == null) return null;

        Map<String, Float> phase = new LinkedHashMap<>();
        JsonObject asymmetry = block.getAsJsonObject("henyey_greenstein_g");
        if (asymmetry != null) {
            asymmetry.entrySet().forEach(entry -> {
                JsonElement value = entry.getValue();
                if (value.isJsonObject()) value = value.getAsJsonObject().get("henyey_greenstein_g");
                if (value != null && !value.isJsonNull()) phase.put(entry.getKey(), (float) Json.number(value, 0));
            });
        }
        return new Volumetric(media(block.getAsJsonObject("density"), Density::tryFrom),
            media(block.getAsJsonObject("media_coefficients"), Coefficients::tryFrom), phase);
    }

    /**
     * The medium Bedrock would draw, or null where it would draw nothing: no density stated, a density
     * of nothing, or neither scattering nor absorption. Air stating no `henyey_greenstein_g` takes
     * {@link #AIR_G}; any other medium stating none scatters evenly.
     */
    public Volume volume(String medium) {
        Density stated = density.get(medium);
        Coefficients light = coefficients.get(medium);
        if (stated == null || light == null || stated.maxDensity() <= 0 || light.extinction() <= 0) return null;

        return new Volume(stated, light, henyeyGreensteinG.getOrDefault(medium, "air".equals(medium) ? AIR_G : 0f));
    }

    /** The `henyey_greenstein_g` stated for a medium, or null where none is, density or not. */
    public Float statedAsymmetry(String medium) {
        return henyeyGreensteinG.get(medium);
    }

    /** Every medium any of the three parts names. */
    public Set<String> media() {
        Set<String> named = new LinkedHashSet<>(density.keySet());
        named.addAll(coefficients.keySet());
        named.addAll(henyeyGreensteinG.keySet());
        return named;
    }

    JsonObject encode() {
        JsonObject json = new JsonObject();
        json.add("density", encode(density, Density::encode));
        json.add("media_coefficients", encode(coefficients, Coefficients::encode));
        JsonObject phase = new JsonObject();
        henyeyGreensteinG.forEach(phase::addProperty);
        json.add("henyey_greenstein_g", phase);
        return json;
    }

    static Volumetric decode(JsonObject json) {
        if (json == null) return null;

        Map<String, Float> phase = new LinkedHashMap<>();
        json.getAsJsonObject("henyey_greenstein_g").entrySet()
            .forEach(entry -> phase.put(entry.getKey(), entry.getValue().getAsFloat()));
        return new Volumetric(media(json.getAsJsonObject("density"), Density::decode),
            media(json.getAsJsonObject("media_coefficients"), Coefficients::decode), phase);
    }

    private static <T> JsonObject encode(Map<String, T> media, Function<T, JsonObject> encoder) {
        JsonObject json = new JsonObject();
        media.forEach((medium, value) -> json.add(medium, encoder.apply(value)));
        return json;
    }

    private static float lerp(float from, float to, float share) {
        return from + (to - from) * share;
    }

    private static <T> Map<String, T> media(JsonObject block, Function<JsonObject, T> reader) {
        Map<String, T> media = new LinkedHashMap<>();
        if (block == null) return media;

        block.entrySet().stream().filter(entry -> entry.getValue().isJsonObject())
            .forEach(entry -> media.put(entry.getKey(), reader.apply(entry.getValue().getAsJsonObject())));
        return media;
    }
}
