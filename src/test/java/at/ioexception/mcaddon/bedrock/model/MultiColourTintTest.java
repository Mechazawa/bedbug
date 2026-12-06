package at.ioexception.mcaddon.bedrock.model;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How a `MULTI_COLOR_TINT` texture is split into the texels each of its two colours tints. */
class MultiColourTintTest {
    @Test
    void aTexelWithNoGreenIsItsRedInTheRedHalf() {
        MultiColourTint tint = tint(0x80C80000);
        assertEquals(0x80C8C8C8, tint.red().getRGB(0, 0));
        assertEquals(0, tint.green().getRGB(0, 0));
    }

    @Test
    void aTexelWithAnyGreenIsItsGreenInTheGreenHalf() {
        MultiColourTint tint = tint(0xFFC80164);
        assertEquals(0, tint.red().getRGB(0, 0));
        assertEquals(0xFF010101, tint.green().getRGB(0, 0));
    }

    private static MultiColourTint tint(int argb) {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, argb);
        return new MultiColourTint(image);
    }
}
