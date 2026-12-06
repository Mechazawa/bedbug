package at.ioexception.mcaddon.bedrock.hud;

import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.registry.ActiveAddons;
import net.minecraft.resources.Identifier;

/**
 * An add-on's own image that a script's waypoint is drawn with on the locator bar, at a share of the
 * dot's width and height.
 *
 * Java's waypoint packet carries a style and a colour and nothing else, so the picture travels as
 * the style `mcaddon:pack_texture/<width>/<height>/<namespace>/<path>`, the shares in thousandths
 * and the image as its converted resource. No style of that name is loaded, and the client draws
 * the image itself where Java would draw the style's dot.
 */
public record WaypointPicture(int width, int height, String namespace, String path) {
    private static final String PREFIX = "pack_texture/";
    private static final String TEXTURES = "textures/";
    private static final String PNG = ".png";

    /**
     * The picture a script's `CustomTexture` names, its shares between 0 and 1, or null where no
     * active add-on ships an image at that path.
     */
    public static WaypointPicture tryFrom(String bedrockPath, double width, double height) {
        Identifier image = ActiveAddons.active().texture(bedrockPath);
        if (image == null) return null;
        String path = image.getPath();
        return new WaypointPicture((int) Math.round(width * 1000), (int) Math.round(height * 1000),
            image.getNamespace(), path.substring(TEXTURES.length(), path.length() - PNG.length()));
    }

    /** The picture a waypoint style stands for, or null for a style that names a dot. */
    public static WaypointPicture tryFrom(Identifier style) {
        if (!style.getNamespace().equals("mcaddon") || !style.getPath().startsWith(PREFIX)) return null;
        String[] parts = style.getPath().substring(PREFIX.length()).split("/", 4);
        if (parts.length < 4) return null;
        return new WaypointPicture(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), parts[2], parts[3]);
    }

    public String style() {
        return "mcaddon:" + PREFIX + width + "/" + height + "/" + namespace + "/" + path;
    }

    public Identifier image() {
        return Platform.id(namespace, TEXTURES + path + PNG);
    }

    /** How many of the dot's `size` pixels the picture spans across. */
    public int across(int size) {
        return Math.round(size * width / 1000F);
    }

    /** How many of the dot's `size` pixels the picture spans down. */
    public int down(int size) {
        return Math.round(size * height / 1000F);
    }
}
