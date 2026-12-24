package at.ioexception.mcaddon.client.render;

import net.minecraft.resources.Identifier;

/**
 * The cut out terrain drawn with both sides of each face while Bedbug Vibrant draws the world, as
 * Bedrock draws its leaves with culling off (FINDINGS-RE 113.4): through a hole in a leaf's near face
 * the far face of the same block shows, its back turned toward the eye, where a culled draw shows what
 * lies behind the block. Sodium leaves out the faces turned away from the camera and the pipeline
 * culls back faces, so both are turned off for Sodium's cut out pass. The pack discards the back face
 * of every cut out block but a leaf.
 */
public final class DoubleSidedCutout {
    private static boolean drawing;

    private DoubleSidedCutout() {
    }

    /** Called as Sodium starts drawing a terrain pass: whether that pass is drawn with both sides. */
    public static void startPass(boolean cutout) {
        drawing = applies(cutout);
    }

    public static void endPass() {
        drawing = false;
    }

    /** Whether the pass being drawn keeps the faces a culled draw leaves out. */
    public static boolean drawing() {
        return drawing;
    }

    /** Whether a terrain pass, the cut out one or another, is drawn with both sides now. */
    public static boolean applies(boolean cutout) {
        return cutout && VibrantPack.drawing();
    }

    /**
     * Whether Iris builds the pipeline named so with no culling: Sodium's cut out terrain while Iris
     * loads Bedbug Vibrant.
     */
    public static boolean builtWithoutCulling(Identifier pipeline) {
        return "sodium".equals(pipeline.getNamespace()) && pipeline.getPath().contains("cutout")
            && VibrantPack.chosen();
    }
}
