package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.platform.PlatformClient;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ARGB;

/**
 * The block atlas's mip levels as Bedrock builds them while the Bedbug Vibrant pack is chosen: each
 * level's alpha the plain mean of the four texels above it. Java scales the alpha of a cut out
 * texture's levels to keep the coverage of level 0, so a leaf's holes stay open at every distance,
 * where Bedrock's box filter closes them from level 2 on. The colour stays Java's. The atlas is
 * built as the resources load, so choosing the pack or leaving it loads them again.
 */
public final class BlockAtlasMips {
    /** Whether the block atlas stitched last takes Bedrock's alpha, null before the first one. */
    private static volatile Boolean built;
    /**
     * Whether the atlas follows the pack choice. The client game tests start with it off
     * (`-Dmcaddon.atlasFollowsPack=false`), so the atlas stays Java's: every test choosing the pack
     * would load the resources twice. A test of the atlas turns it on.
     */
    private static volatile boolean following = !"false".equals(System.getProperty("mcaddon.atlasFollowsPack"));

    private BlockAtlasMips() {
    }

    /** A sprite told, before its levels are made, that it is stitched into the block atlas. */
    public interface Sprite {
        void mcaddon$markOnBlockAtlas();
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(BlockAtlasMips::follow);
    }

    /** Takes the pack choice for the block atlas about to be stitched. */
    public static void atlasStitching() {
        built = wanted();
    }

    /** Whether the block atlas stitched last takes Bedrock's alpha. */
    public static boolean boxFilters() {
        return Boolean.TRUE.equals(built);
    }

    /** Whether the block atlas stitched last holds the alpha the pack choice asks for. A load may still be up. */
    public static boolean follows() {
        return Boolean.valueOf(wanted()).equals(built);
    }

    /** Sets whether the atlas follows the pack choice, and answers what it was set to before. */
    public static boolean following(boolean on) {
        boolean before = following;
        following = on;
        return before;
    }

    private static boolean wanted() {
        return following && VibrantPack.chosen();
    }

    /** Gives each level below the first the mean alpha of the four texels above it, keeping its colour. */
    public static void boxFilterAlpha(NativeImage[] levels) {
        for (int level = 1; level < levels.length; level++) {
            NativeImage above = levels[level - 1];
            NativeImage image = levels[level];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int alpha = (ARGB.alpha(above.getPixel(2 * x, 2 * y))
                        + ARGB.alpha(above.getPixel(2 * x + 1, 2 * y))
                        + ARGB.alpha(above.getPixel(2 * x, 2 * y + 1))
                        + ARGB.alpha(above.getPixel(2 * x + 1, 2 * y + 1))) / 4;
                    image.setPixel(x, y, ARGB.color(alpha, image.getPixel(x, y)));
                }
            }
        }
    }

    /**
     * A load that fails never completes its future, so a load in progress is told by its overlay,
     * which the game's recovery load holds as well.
     */
    private static void follow(Minecraft client) {
        if (PlatformClient.overlay(client) != null || built == null || follows()) return;
        client.reloadResourcePacks();
    }
}
