package at.ioexception.mcaddon.bedrock;

import at.ioexception.mcaddon.McAddon;
import at.ioexception.mcaddon.convert.ConvertedPack;
import at.ioexception.mcaddon.pack.BedrockPack;
import at.ioexception.mcaddon.util.Json;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * A resource pack's `shadows/global.json`: how Vibrant Visuals stylises the sun's shadows.
 *
 * Read from the Bedrock client 1.26.65.1 (`QuantizationParameters`, measured on a running game):
 * under `blocky_shadows` Bedrock reads the shadow map with one compare of the nearest texel, a hard
 * edge, and lights a surface at the middle of the cell of `1 / texelSize` blocks it lies in, within
 * the plane of its face, so a shadow's edge steps a cell at a time. Under `soft_shadows` it does
 * neither. With no such file at all it draws blocky shadows at 16 texels a block. A file that leaves
 * the style out is soft, as Mojang's page says, and a `texel_size` left out is 16.
 *
 * @param blocky    `shadow_style` is `blocky_shadows`
 * @param texelSize the cells a block is cut into along each side
 */
public record ShadowStyle(boolean blocky, int texelSize) {
    /** The style with no `shadows/global.json` in any pack. */
    public static final ShadowStyle DEFAULT = new ShadowStyle(true, 16);
    /** The style a file stating neither field gives. */
    static final ShadowStyle STATED_NOTHING = new ShadowStyle(false, 16);
    private static final String FILE = "shadows/global.json";

    /** The style the last of `packs` stating one gives, as a later pack's settings win. */
    public static ShadowStyle of(List<ConvertedPack> packs) {
        return packs.stream().map(converted -> of(converted.pack())).flatMap(Optional::stream)
            .reduce((earlier, later) -> later).orElse(DEFAULT);
    }

    /** The pack's own style, or nothing where it ships no such file or one that does not read. */
    public static Optional<ShadowStyle> of(BedrockPack pack) {
        if (!pack.has(FILE)) return Optional.empty();
        return pack.parsed(ShadowStyle.class.getName(), () -> {
            try {
                JsonObject settings = Json.parseObject(pack.file(FILE)).getAsJsonObject("minecraft:shadow_settings");
                if (settings == null) return Optional.empty();
                boolean blocky = "blocky_shadows".equals(Json.text(settings, "shadow_style", "soft_shadows"));
                int texelSize = (int) Json.number(settings, "texel_size", STATED_NOTHING.texelSize);
                return Optional.of(new ShadowStyle(blocky, Math.clamp(texelSize, 1, 1024)));
            } catch (IOException | RuntimeException error) {
                McAddon.LOGGER.warn("Could not read {} of {}: {}", FILE, pack.displayName(), error.toString());
                return Optional.empty();
            }
        });
    }
}
