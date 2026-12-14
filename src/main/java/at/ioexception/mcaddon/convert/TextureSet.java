package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * One `*.texture_set.json`, which is how a Bedrock pack describes a physically based surface.
 *
 * A set names its layers by bare file name, relative to the directory the set itself is in, so every
 * name here is already resolved to a pack-relative path without its extension.
 *
 * @param combined        metalness, emissive, roughness and subsurface packed into one image's four channels
 * @param uniformCombined the same written in the set itself as one value for every texel, as a
 *     one texel image, or null where the set names an image or nothing
 */
public record TextureSet(String colour, String normal, String heightmap, String combined,
    BufferedImage uniformCombined) {
    /** The suffix of the labPBR normal sidecar. */
    public static final String NORMAL = "_n";

    /** Null for a file that is not a texture set, which is what the caller skips. */
    public static TextureSet tryFrom(BedrockPack pack, Path file) {
        try {
            JsonObject body = Json.parseObject(file).getAsJsonObject("minecraft:texture_set");
            if (body == null) return null;

            String relative = pack.relative(file).toString().replace('\\', '/');
            String directory = relative.substring(0, relative.lastIndexOf('/') + 1);

            JsonElement combined = body.has("metalness_emissive_roughness")
                ? body.get("metalness_emissive_roughness") : body.get("metalness_emissive_roughness_subsurface");
            BufferedImage uniform = uniform(combined);

            return new TextureSet(
                resolve(directory, Json.text(body, "color", null)),
                resolve(directory, Json.text(body, "normal", null)),
                resolve(directory, Json.text(body, "heightmap", null)),
                uniform == null && combined != null && combined.isJsonPrimitive()
                    ? resolve(directory, combined.getAsString()) : null,
                uniform);
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.warn("Could not read {}.", file.getFileName());
            return null;
        }
    }

    /**
     * A layer written as values rather than named: an array of channels from 0 to 255, or a hex
     * string, `#RRGGBB` for three channels and `#AARRGGBB` for four. Null for an image's name.
     */
    private static BufferedImage uniform(JsonElement value) {
        if (value == null) return null;

        int[] channels;
        if (value.isJsonArray()) {
            channels = new int[value.getAsJsonArray().size()];
            for (int i = 0; i < channels.length; i++) channels[i] = (int) Json.number(value.getAsJsonArray().get(i), 0);
        } else if (value.isJsonPrimitive() && value.getAsString().startsWith("#")) {
            String hex = value.getAsString().substring(1);
            channels = new int[hex.length() / 2];
            for (int i = 0; i < channels.length; i++) {
                channels[i] = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            }
            // ARGB puts the fourth channel first.
            if (channels.length == 4) channels = new int[] {channels[1], channels[2], channels[3], channels[0]};
        } else {
            return null;
        }
        if (channels.length < 3) return null;

        boolean subsurface = channels.length > 3;
        BufferedImage image = new BufferedImage(1, 1,
            subsurface ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, (subsurface ? channels[3] : 0xFF) << 24 | channels[0] << 16 | channels[1] << 8
            | channels[2]);
        return image;
    }

    private static String resolve(String directory, String name) {
        return name == null ? null : directory + name;
    }

    /** The layers that are not the colour one, which no Java texture should be written for. */
    public Set<String> auxiliary() {
        Set<String> auxiliary = new LinkedHashSet<>();
        for (String layer : new String[] {normal, heightmap, combined}) {
            if (layer != null) auxiliary.add(layer);
        }
        return auxiliary;
    }

    /** A set's images, decoded once, because each of them feeds more than one output. */
    public record Layers(BufferedImage colour, BufferedImage normal, BufferedImage heightmap,
        BufferedImage combined) {
        /**
         * The part of every layer that lies under a region of the colour image, each map scaled by its
         * size over the colour image's, as the sidecars scale them. A set whose colour image is
         * not held is read as having maps of its own size, and a map of one texel stands for every region.
         */
        public Layers crop(int x, int y, int width, int height) {
            return new Layers(region(colour, x, y, width, height), region(normal, x, y, width, height),
                region(heightmap, x, y, width, height), region(combined, x, y, width, height));
        }

        private BufferedImage region(BufferedImage map, int x, int y, int width, int height) {
            if (map == null || map.getWidth() * map.getHeight() == 1) return map;

            int referenceWidth = colour == null ? map.getWidth() : colour.getWidth();
            int referenceHeight = colour == null ? map.getHeight() : colour.getHeight();
            int left = x * map.getWidth() / referenceWidth;
            int top = y * map.getHeight() / referenceHeight;
            int right = (x + width) * map.getWidth() / referenceWidth;
            int bottom = (y + height) * map.getHeight() / referenceHeight;
            BufferedImage part = new BufferedImage(right - left, bottom - top, BufferedImage.TYPE_INT_ARGB);
            part.getGraphics().drawImage(map.getSubimage(left, top, right - left, bottom - top), 0, 0, null);
            return part;
        }
    }

    public Layers layers(BedrockPack pack) {
        return new Layers(read(pack, colour), read(pack, normal), read(pack, heightmap),
            uniformCombined != null ? uniformCombined : read(pack, combined));
    }

    /**
     * The glowing pixels of the colour texture, on their own and with everything else transparent.
     *
     * This is the one part of a physically based set vanilla Java can show without a shader pack: a
     * copy drawn again at full brightness. Null when the set has no emissive pixels to speak of.
     *
     * @param desaturation how far toward its own grey each pixel's light is mixed, in linear light,
     *     as Bedrock's lighting does with the emissive term
     */
    public static BufferedImage emissiveLayer(Layers layers, int threshold, float desaturation) {
        BufferedImage base = layers.colour();
        BufferedImage map = layers.combined();
        if (base == null || map == null) return null;

        BufferedImage glow = new BufferedImage(base.getWidth(), base.getHeight(),
            BufferedImage.TYPE_INT_ARGB);
        boolean any = false;

        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) {
                if ((sample(map, base, x, y) >> 8 & 0xFF) < threshold) continue;
                glow.setRGB(x, y, desaturated(base.getRGB(x, y), desaturation));
                any = true;
            }
        }
        return any ? glow : null;
    }

    private static int desaturated(int argb, float desaturation) {
        if (desaturation <= 0) return argb;

        double[] linear = {Srgb.decode((argb >> 16 & 0xFF) / 255f), Srgb.decode((argb >> 8 & 0xFF) / 255f),
            Srgb.decode((argb & 0xFF) / 255f)};
        double grey = 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2];
        int mixed = argb & 0xFF000000;
        for (int channel = 0; channel < 3; channel++) {
            double value = linear[channel] + (grey - linear[channel]) * desaturation;
            mixed |= Math.round(Math.clamp(Srgb.encode((float) value), 0f, 1f) * 255) << (16 - channel * 8);
        }
        return mixed;
    }


    /**
     * The same surface written the way Iris and OptiFine shader packs read one.
     *
     * Those loaders take physically based data from two images named after the colour texture rather
     * than from any API, so a pack converted into that layout lights correctly under any labPBR
     * shader pack with nothing else installed. Nothing is lost that Bedrock stored: `_n` carries the
     * normal, the ambient occlusion and the height, and `_s` carries smoothness, metalness,
     * subsurface scattering and emission.
     */
    public static List<Sidecar> shaderSidecars(Layers layers) {
        BufferedImage base = layers.colour();
        if (base == null) return List.of();

        List<Sidecar> sidecars = new ArrayList<>();
        if (layers.normal() != null || layers.heightmap() != null) {
            sidecars.add(new Sidecar(NORMAL, normals(base, layers.normal(), layers.heightmap())));
        }
        if (layers.combined() != null) sidecars.add(new Sidecar("_s", specular(base, layers.combined())));
        return sidecars;
    }

    /**
     * The `_n` of a block texture no texture set describes: red and green of nothing, which no normal
     * map holds, so Bedbug Vibrant lights such a block facing straight up on every face. Bedrock gives
     * a block texture with no set the world's up as its normal, a roughness of one and no metalness,
     * emission or subsurface (FINDINGS-RE sections 53.4 and 55.5, read from the Bedrock client 1.26.65.1);
     * Iris's default `_s` already reads as that surface.
     */
    public static Sidecar undescribed(BufferedImage colour) {
        BufferedImage marked = new BufferedImage(colour.getWidth(), colour.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < colour.getHeight(); y++) {
            for (int x = 0; x < colour.getWidth(); x++) marked.setRGB(x, y, 0xFF0000FF);
        }
        return new Sidecar(NORMAL, marked);
    }

    /** One shader-pack image and the suffix its name has to carry for a loader to find it. */
    public record Sidecar(String suffix, BufferedImage image) {
    }

    /** `_n`: the normal in red and green, ambient occlusion in blue, and the height in alpha. */
    private static BufferedImage normals(BufferedImage base, BufferedImage normalMap, BufferedImage height) {
        BufferedImage result = new BufferedImage(base.getWidth(), base.getHeight(),
            BufferedImage.TYPE_INT_ARGB);

        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) {
                int facing = normalMap == null ? 0x7F7F : sample(normalMap, base, x, y) >> 8 & 0xFFFF;
                int alpha = height == null ? 255 : sample(height, base, x, y) >> 16 & 0xFF;
                result.setRGB(x, y, alpha << 24 | (facing & 0xFFFF) << 8 | 255);
            }
        }
        return result;
    }

    /**
     * `_s`: perceptual smoothness, the reflectance of the surface, subsurface scattering, emission.
     *
     * labPBR reads green above 229 as a metal and below it as a dielectric's reflectance, and reads
     * an alpha of 255 as "not emissive" rather than as the brightest possible, so neither channel is
     * a straight copy of what Bedrock stores. Only a whole metal is written as one: Bedrock lights a
     * texel of metalness 0.52 half as a metal, and Bedbug Vibrant reads any other green back as that
     * share.
     */
    private static BufferedImage specular(BufferedImage base, BufferedImage map) {
        BufferedImage result = new BufferedImage(base.getWidth(), base.getHeight(),
            BufferedImage.TYPE_INT_ARGB);
        boolean scatters = map.getColorModel().hasAlpha();

        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) {
                int packed = sample(map, base, x, y);
                int metalness = packed >> 16 & 0xFF;
                int emissive = packed >> 8 & 0xFF;
                int roughness = packed & 0xFF;
                int subsurface = scatters ? packed >>> 24 : 0;

                int smoothness = (int) Math.round(255 * (1 - Math.sqrt(roughness / 255.0)));
                int reflectance = metalness == 255 ? 255 : Math.max(10, metalness * 229 / 255);
                int scattering = subsurface == 0 ? 0 : 65 + subsurface * 190 / 255;
                int emission = emissive == 0 ? 255 : Math.min(254, emissive);
                result.setRGB(x, y,
                    emission << 24 | smoothness << 16 | reflectance << 8 | scattering);
            }
        }
        return result;
    }

    /**
     * One pixel of a map, taken where the colour texture's pixel sits.
     *
     * A pack is free to ship its maps at a different resolution from the colour layer, so the
     * coordinate is scaled rather than used directly.
     */
    private static int sample(BufferedImage map, BufferedImage base, int x, int y) {
        return map.getRGB(x * map.getWidth() / base.getWidth(),
            y * map.getHeight() / base.getHeight());
    }

    private static BufferedImage read(BedrockPack pack, String path) {
        if (path == null) return null;

        Path png = pack.file(path + ".png");
        Path targa = pack.file(path + ".tga");

        try {
            if (Files.isRegularFile(png)) return ImageIO.read(png.toFile());
            if (Files.isRegularFile(targa)) return TgaReader.read(Files.readAllBytes(targa));
            return null;
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.warn("Could not read the texture {}.", path);
            return null;
        }
    }

    /** Every set a pack ships, so a caller can walk them once and use each for several things. */
    public static List<TextureSet> readAll(BedrockPack pack) {
        List<TextureSet> sets = new ArrayList<>();
        for (Path file : pack.list("textures", ".texture_set.json")) {
            TextureSet set = tryFrom(pack, file);
            if (set != null && set.colour() != null) sets.add(set);
        }
        return sets;
    }
}
