package at.ioexception.mcaddon.convert;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.imageio.ImageIO;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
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
 * @param refused         a set Bedrock's schema refuses, which keeps none of its layers: its texture
 *     draws as the missing texture with no maps (FINDINGS-RE 106.3)
 */
public record TextureSet(String colour, String normal, String heightmap, String combined,
    BufferedImage uniformCombined, boolean refused) {
    /** The suffix of the labPBR normal sidecar. */
    public static final String NORMAL = "_n";
    private static final String SET_SUFFIX = ".texture_set.json";

    public TextureSet(String colour, String normal, String heightmap, String combined,
        BufferedImage uniformCombined) {
        this(colour, normal, heightmap, combined, uniformCombined, false);
    }

    /** Null for a file that is not a texture set, which is what the caller skips. */
    public static TextureSet tryFrom(BedrockPack pack, Path file) {
        try {
            JsonObject body = Json.parseObject(file).getAsJsonObject("minecraft:texture_set");
            if (body == null) return null;

            String relative = pack.relative(file).toString().replace('\\', '/');
            String directory = relative.substring(0, relative.lastIndexOf('/') + 1);
            String refusal = refusal(body);
            if (refusal != null) {
                pack.gaps().unloaded(relative + " (" + refusal + ")");
                return new TextureSet(relative.substring(0, relative.length() - SET_SUFFIX.length()),
                    null, null, null, null, true);
            }

            JsonElement combined = body.has("metalness_emissive_roughness")
                ? body.get("metalness_emissive_roughness") : body.get("metalness_emissive_roughness_subsurface");
            BufferedImage uniform = uniform(combined);

            return new TextureSet(
                resolve(directory, Json.text(body, "color", null)),
                resolve(directory, Json.text(body, "normal", null)),
                resolve(directory, imageName(body.get("heightmap"))),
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

    /**
     * Bedrock's content error for a set its schema refuses, or null for one it takes. A heightmap is
     * written as a string, and a set may not name both a heightmap and a normal map (FINDINGS-RE
     * 106.1 and 106.3). The set is then refused whole, its colour layer included.
     */
    private static String refusal(JsonObject body) {
        JsonElement heightmap = body.get("heightmap");
        if (heightmap == null) return null;
        if (body.has("normal")) return "TextureSet contains both `heightmap` AND `normal` layers";
        boolean string = heightmap.isJsonPrimitive() && heightmap.getAsJsonPrimitive().isString();
        return string ? null : "heightmap: unknown child schema option type. Allowed types: 'string'";
    }

    /**
     * The image a heightmap names, or null for a hex value, which passes the schema as a string and
     * reaches no slot of the record: the face keeps its own normal (FINDINGS-RE 98.3). Decided here,
     * as 106 read only a number: a hex value keeps the rest of the set.
     */
    private static String imageName(JsonElement layer) {
        if (layer == null) return null;
        String name = layer.getAsString();
        return name.startsWith("#") ? null : name;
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
     *
     * @param edgeSlopes whether a heightmap is written as Bedrock's edge slopes, which Bedbug Vibrant
     *     reads on an add-on block only; elsewhere it is written as labPBR heights
     */
    public static List<Sidecar> shaderSidecars(Layers layers, boolean edgeSlopes) {
        BufferedImage base = layers.colour();
        if (base == null) return List.of();

        List<Sidecar> sidecars = new ArrayList<>();
        if (layers.normal() != null || layers.heightmap() != null) {
            sidecars.add(new Sidecar(NORMAL, normals(base, layers.normal(), layers.heightmap(), edgeSlopes)));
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

    /**
     * What Bedrock draws in place of a refused set's texture: four 8 by 8 quadrants of magenta
     * (252, 0, 255) and black (FINDINGS-RE 106.3). Decided here, as the finding names no order: the
     * magenta quadrants are the top right and bottom left, where Java's own missing texture has them.
     */
    public static BufferedImage missingTexture() {
        BufferedImage missing = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) missing.setRGB(x, y, x < 8 ^ y < 8 ? 0xFC00FF : 0);
        }
        return missing;
    }

    /** One shader-pack image and the suffix its name has to carry for a loader to find it. */
    public record Sidecar(String suffix, BufferedImage image) {
    }

    /**
     * `_n`: the normal in red and green, ambient occlusion in blue, and the height in alpha.
     *
     * Bedrock keeps no heightmap pixels: its loader turns the heightmap into the edge form of
     * FINDINGS-RE 53.6, each texel the slopes at its top, right, bottom and left edges, each slope the
     * texel's height less its neighbour's across that edge, the neighbour taken from the other side of
     * the same image where the edge is the image's own (FINDINGS-RE 106.2). So a heightmap of one
     * height is flat, and a sprite never reads the sprite beside it in the atlas. Bedbug writes the
     * same slopes: left, right, bottom and top in red, green, blue and alpha, the bottom held under 255,
     * which marks the edge form against every normal map Bedbug writes. Bedbug Vibrant reads the mark
     * on an add-on block only, since a labPBR resource pack keeps ambient occlusion in that blue, so
     * any other texture keeps the heights in alpha over a flat normal, which the pack reads as labPBR
     * heights.
     */
    private static BufferedImage normals(BufferedImage base, BufferedImage normalMap, BufferedImage height,
        boolean edgeSlopes) {
        int width = base.getWidth();
        int tall = base.getHeight();
        BufferedImage result = new BufferedImage(width, tall, BufferedImage.TYPE_INT_ARGB);
        int[][] heights = height == null ? null : heights(base, height);

        for (int y = 0; y < tall; y++) {
            for (int x = 0; x < width; x++) {
                if (heights == null) {
                    int facing = normalMap == null ? 0x7F7F : sample(normalMap, base, x, y) >> 8 & 0xFFFF;
                    result.setRGB(x, y, 0xFF000000 | facing << 8 | 255);
                    continue;
                }
                int own = heights[y][x];
                if (!edgeSlopes) {
                    result.setRGB(x, y, own << 24 | 0x7F7F << 8 | 255);
                    continue;
                }
                int top = edgeSlope(own, heights[(y + tall - 1) % tall][x]);
                int right = edgeSlope(own, heights[y][(x + 1) % width]);
                int bottom = edgeSlope(own, heights[(y + 1) % tall][x]);
                int left = edgeSlope(own, heights[y][(x + width - 1) % width]);
                result.setRGB(x, y, top << 24 | left << 16 | right << 8 | Math.min(bottom, 254));
            }
        }
        return result;
    }

    /**
     * The heightmap's height under each texel of the colour image. Decided here, as Bedrock's choice
     * is not read (FINDINGS-RE 106.5): a coloured heightmap is read by its red, the channel Bedrock's
     * shaders read a grey height by (FINDINGS-RE 53.6).
     */
    private static int[][] heights(BufferedImage base, BufferedImage height) {
        int[][] heights = new int[base.getHeight()][base.getWidth()];
        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) heights[y][x] = sample(height, base, x, y) >> 16 & 0xFF;
        }
        return heights;
    }

    /**
     * One edge's byte, `trunc((s / 2 + 0.5) x 255)` for the step `s` in heights of 0 to 1, which for
     * heights in bytes is half the step plus 127.5, rounded down.
     */
    private static int edgeSlope(int own, int neighbour) {
        return (own - neighbour + 255) / 2;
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
            if (Files.isRegularFile(png)) return withGreyKept(ImageIO.read(png.toFile()));
            if (Files.isRegularFile(targa)) return TgaReader.read(Files.readAllBytes(targa));
            return null;
        } catch (IOException | RuntimeException error) {
            McAddon.LOGGER.warn("Could not read the texture {}.", path);
            return null;
        }
    }

    /**
     * A grey image as the same values in red, green and blue. Java reads a grey PNG in a linear grey
     * colour space and `getRGB` turns a value of 100 into 168, where Bedrock reads the stored byte.
     */
    private static BufferedImage withGreyKept(BufferedImage image) {
        if (image == null || image.getColorModel().getColorSpace().getType() != ColorSpace.TYPE_GRAY) return image;

        Raster raster = image.getRaster();
        int highest = (1 << raster.getSampleModel().getSampleSize(0)) - 1;
        boolean alpha = raster.getNumBands() > 1;
        BufferedImage argb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int grey = raster.getSample(x, y, 0) * 255 / highest;
                int opacity = alpha ? raster.getSample(x, y, 1) * 255 / highest : 255;
                argb.setRGB(x, y, opacity << 24 | grey << 16 | grey << 8 | grey);
            }
        }
        return argb;
    }

    /** Every set a pack ships, so a caller can walk them once and use each for several things. */
    public static List<TextureSet> readAll(BedrockPack pack) {
        List<TextureSet> sets = new ArrayList<>();
        for (Path file : pack.list("textures", SET_SUFFIX)) {
            TextureSet set = tryFrom(pack, file);
            if (set != null && set.colour() != null) sets.add(set);
        }
        return sets;
    }
}
