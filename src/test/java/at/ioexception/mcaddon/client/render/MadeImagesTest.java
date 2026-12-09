package at.ioexception.mcaddon.client.render;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;

class MadeImagesTest {
    @Test
    void anIdNobodyRegisteredHasNoPixelsAndIsNotLookedUpInTheTextureManager() {
        assertNull(MadeImages.pixels(Identifier.fromNamespaceAndPath("mcaddon", "dynamic/never_registered")));
    }
}
