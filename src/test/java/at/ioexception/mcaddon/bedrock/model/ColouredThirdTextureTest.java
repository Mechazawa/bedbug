package at.ioexception.mcaddon.bedrock.model;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * How a `COLOR_SECOND_TEXTURE` pass draws three textures: the second laid over the first by its
 * alpha, the third over both wherever it holds any alpha, and the alpha the first texture's.
 */
class ColouredThirdTextureTest {
    private static final int COAT = 0xFF2846C8;
    private static final int MARKS = 0xFFFAFAFA;
    private static final int ARMOUR = 0x80966432;

    @Test
    void laysTheSecondOverTheFirstByItsAlpha() {
        assertEquals(0xFF91A0E1, textures(COAT, 0x80FAFAFA, 0, true).composed().getRGB(0, 0));
    }

    @Test
    void drawsTheThirdWhereverItHoldsAlphaAndWeighsItsTintByThatAlpha() {
        ColouredThirdTexture textures = textures(COAT, MARKS, ARMOUR, true);
        assertEquals(0xFF966432, textures.composed().getRGB(0, 0));
        assertEquals(ARMOUR, textures.tintWeights().getRGB(0, 0));
    }

    @Test
    void anAlphaTestDropsAFaintFirstOnlyWhereTheSecondIsClear() {
        assertEquals(0, textures(0x402846C8, 0, ARMOUR, true).composed().getRGB(0, 0));
        assertEquals(0, textures(0x402846C8, 0, ARMOUR, true).tintWeights().getRGB(0, 0));
        assertEquals(MARKS, textures(0x402846C8, MARKS, 0, true).composed().getRGB(0, 0));
        assertEquals(COAT, textures(0x402846C8, 0, 0, false).composed().getRGB(0, 0));
    }

    @Test
    void readsAMissingTextureAsClear() {
        ColouredThirdTexture textures = new ColouredThirdTexture(image(COAT), null, null, true);
        assertEquals(COAT, textures.composed().getRGB(0, 0));
        assertEquals(0, textures.tintWeights().getRGB(0, 0));
    }

    private static ColouredThirdTexture textures(int first, int second, int third, boolean tested) {
        return new ColouredThirdTexture(image(first), image(second), image(third), tested);
    }

    private static BufferedImage image(int argb) {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, argb);
        return image;
    }
}
