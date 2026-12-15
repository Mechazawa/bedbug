package at.ioexception.mcaddon.client.render;

/**
 * The sky light Bedrock's terrain mesher gives the corner of a block face (FINDINGS-RE section 86.2,
 * read from the Bedrock client 1.26.65.1): the highest of the face's own block and the four blocks
 * round the corner in the layer the face looks into, with no averaging. Java's smooth lighting, and
 * Sodium's, take the mean of those four, so under one layer of leaves a face reads the air under the
 * leaf (13) where Bedrock reads the leaf (14). A block that stops light holds no light, so it never
 * wins. Block light keeps Java's mean: section 86 reads only the sky.
 */
public final class CornerSkyLight {
    /** Where a packed light map coordinate keeps its sky level, sixteen times the level. */
    private static final int SKY = 0xFF0000;

    private CornerSkyLight() {
    }

    /**
     * `blended`, the packed light Sodium worked out for a corner from the four blocks round it, with its
     * sky the highest of `own` and those four while Bedbug Vibrant draws.
     */
    public static int corner(int blended, int own, int side, int otherSide, int diagonal, int front) {
        if (!VibrantPack.drawing()) return blended;
        int sky = Math.max(Math.max(own & SKY, front & SKY),
            Math.max(diagonal & SKY, Math.max(side & SKY, otherSide & SKY)));
        return blended & ~SKY | sky;
    }
}
