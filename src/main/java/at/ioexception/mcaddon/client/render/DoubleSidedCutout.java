package at.ioexception.mcaddon.client.render;

import at.ioexception.mcaddon.client.integration.IrisIntegration;

/**
 * The cut out terrain drawn with both sides of each face while Bedbug Vibrant draws the world, as
 * Bedrock draws its alpha tested blocks with culling off (FINDINGS-RE 113.4): through a hole in a
 * leaf's near face the far face of the same block shows, its back turned toward the eye, where a
 * culled draw shows what lies behind the block. Sodium skips the faces turned away from the camera and
 * the pipeline culls back faces, so both are turned off for the cut out pass while it draws. The shadow
 * pass keeps Java's culling.
 */
public final class DoubleSidedCutout {
    private static boolean drawing;

    private DoubleSidedCutout() {
    }

    /** Called as Sodium starts drawing a terrain pass: whether that pass is drawn with both sides. */
    public static void startPass(boolean cutout) {
        drawing = applies(cutout);
    }

    /** Whether a terrain pass, the cut out one or another, is drawn with both sides now. */
    public static boolean applies(boolean cutout) {
        return cutout && VibrantPack.drawing() && !IrisIntegration.renderingShadowPass();
    }

    public static void endPass() {
        drawing = false;
    }

    /** Whether the pass being drawn keeps the faces a culled draw leaves out. */
    public static boolean drawing() {
        return drawing;
    }
}
