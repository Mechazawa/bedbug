package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.VibrantPack;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;

/** Bedbug Vibrant chosen in Iris for the length of a test, and Iris's own choice put back after. */
final class VibrantShaders implements AutoCloseable {
    private final ClientGameTestContext context;
    private final Optional<String> previousPack;
    private final boolean previouslyEnabled;

    private VibrantShaders(ClientGameTestContext context) {
        this.context = context;
        this.previousPack = context.computeOnClient(client -> Iris.getIrisConfig().getShaderPackName());
        this.previouslyEnabled = context.computeOnClient(client -> Iris.getIrisConfig().areShadersEnabled());
        choose(VibrantPack.NAME, true);
        Assert.that(context.computeOnClient(client -> Iris.getStoredError().isEmpty()),
            () -> VibrantPack.NAME + " failed to load: " + context.computeOnClient(client -> Iris.getStoredError()));
        Assert.that(context.computeOnClient(client -> VibrantPack.NAME.equals(Iris.getCurrentPackName())
                && IrisApi.getInstance().isShaderPackInUse()),
            () -> "Iris draws with " + context.computeOnClient(client -> Iris.getCurrentPackName())
                + " where " + VibrantPack.NAME + " was chosen.");
    }

    /** Whether Iris is installed; without it there is no shader pack to test. */
    static boolean available() {
        return FabricLoader.getInstance().isModLoaded("iris");
    }

    static VibrantShaders choose(ClientGameTestContext context) {
        return new VibrantShaders(context);
    }

    @Override
    public void close() {
        choose(previousPack.orElse(null), previouslyEnabled);
    }

    private void choose(String pack, boolean enabled) {
        context.runOnClient(client -> {
            try {
                Iris.getIrisConfig().setShaderPackName(pack);
                Iris.getIrisConfig().setShadersEnabled(enabled);
                Iris.getIrisConfig().save();
                Iris.reload();
            } catch (IOException failed) {
                throw new UncheckedIOException(failed);
            }
        });
        context.waitTicks(2);
    }
}
