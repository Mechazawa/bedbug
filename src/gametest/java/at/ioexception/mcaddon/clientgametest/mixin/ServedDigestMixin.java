package at.ioexception.mcaddon.clientgametest.mixin;

import at.ioexception.mcaddon.clientgametest.ForeignBuildClientGameTest;
import at.ioexception.mcaddon.pack.PackSet;
import at.ioexception.mcaddon.registry.AddonRegistry;
import at.ioexception.mcaddon.sync.ServedArchives;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Has a server describe its archives as another build of this mod would, while a test asks it to. */
@Mixin(ServedArchives.class)
abstract class ServedDigestMixin {
    @Redirect(method = "entry", at = @At(value = "INVOKE",
        target = "Lat/ioexception/mcaddon/registry/AddonRegistry;"
            + "syncedDigest(Lat/ioexception/mcaddon/pack/PackSet;)Ljava/lang/String;"))
    private static String mcaddon$foreign(PackSet packs) {
        String own = AddonRegistry.syncedDigest(packs);
        return ForeignBuildClientGameTest.active ? new StringBuilder(own).reverse().toString() : own;
    }
}
