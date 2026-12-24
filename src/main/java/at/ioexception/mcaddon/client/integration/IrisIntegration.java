package at.ioexception.mcaddon.client.integration;

import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;

/** The questions this mod asks Iris, and the shader pack it chooses there. Loaded only while Iris is installed. */
public final class IrisIntegration {
    private IrisIntegration() {
    }

    public static boolean shaderPackInUse() {
        return IrisApi.getInstance().isShaderPackInUse();
    }

    public static boolean renderingShadowPass() {
        return IrisApi.getInstance().isRenderingShadowPass();
    }

    public static boolean packInUse(String name) {
        return shaderPackInUse() && name.equals(Iris.getCurrentPackName());
    }

    /** The shader pack chosen in Iris's config, which may be one Iris draws nothing with. */
    public static Optional<String> chosenPack() {
        return Iris.getIrisConfig().getShaderPackName();
    }

    /** Whether Iris's config has shaders on with `name`, which it draws with once a world is open. */
    public static boolean chosen(String name) {
        return shadersEnabled() && chosenPack().filter(name::equals).isPresent();
    }

    public static boolean shadersEnabled() {
        return Iris.getIrisConfig().areShadersEnabled();
    }

    /** Chooses `pack` in Iris's config, saves it and has Iris draw with it. */
    public static void choose(Optional<String> pack, boolean enabled) {
        try {
            Iris.getIrisConfig().setShaderPackName(pack.orElse(null));
            Iris.getIrisConfig().setShadersEnabled(enabled);
            Iris.getIrisConfig().save();
            Iris.reload();
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }

    /** Has Iris read its shader pack from disk again. */
    public static void reload() {
        try {
            Iris.reload();
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
    }
}
