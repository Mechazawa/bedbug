package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

/** Bedbug Vibrant chosen in Iris for the length of a test, and Iris's own choice put back after. */
public final class VibrantShaders implements AutoCloseable {
    /** Read by `IrisTimerMixin`, which holds the shader pack's clock there; NaN leaves it alone. */
    public static volatile float pinnedSeconds = Float.NaN;
    /** Read by `LightmapFlickerMixin`, which holds block light's flicker at nothing while it is true. */
    public static volatile boolean steadyLight;

    private static final int SETTLING_TICKS = 5;
    private static final int SETTLING_READS = 10;
    /** Longer than `GradePass` adapts across, so the first frame after it exposes afresh. */
    private static final long EXPOSURE_PAUSE_MILLIS = 1200;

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
        pinnedSeconds = Float.NaN;
        steadyLight = false;
        choose(previousPack.orElse(null), previouslyEnabled);
    }

    /**
     * The middle pixel of a frame drawn with the view on `point`, read out of the main target. An
     * exposed frame adapts to a new view by wall clock time over seconds, and a client test ticks at
     * whatever pace the machine draws, so such a pixel is read from a frame whose exposure starts afresh,
     * which is the exposure the adaptation ends at. It is read again a few ticks later, and once more
     * afresh until the two agree, so a view whose blocks or light were still settling is not read early.
     */
    int pixelAt(Vec3 point) {
        Stage.lookAt(context, point);
        context.waitTicks(3);
        if (!context.computeOnClient(client -> ColourGrading.current().toneMaps())) return middlePixel();
        int pixel = afresh();
        for (int tries = 0; tries < SETTLING_READS; tries++) {
            context.waitTicks(SETTLING_TICKS);
            int last = pixel;
            int next = middlePixel();
            boolean still = IntStream.of(0, 8, 16).allMatch(shift -> Math.abs((next >> shift & 0xFF)
                - (last >> shift & 0xFF)) <= 1);
            if (still) return next;
            pixel = afresh();
        }
        return pixel;
    }

    private int afresh() {
        exposeAfresh(context);
        return middlePixel();
    }

    /** Draws the next frame after a pause long enough that its exposure is worked out from it alone. */
    static void exposeAfresh(ClientGameTestContext context) {
        try {
            Thread.sleep(EXPOSURE_PAUSE_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
        context.waitTicks(1);
    }

    private int middlePixel() {
        AtomicInteger pixel = new AtomicInteger();
        AtomicBoolean read = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                pixel.set(image.getPixel(image.getWidth() / 2, image.getHeight() / 2));
            }
            read.set(true);
        }));
        context.waitFor(client -> read.get());
        return pixel.get();
    }

    /**
     * The pixels `points` fall on in one frame drawn with the view on `aim`, once the exposure has
     * settled, as ARGB; a point off the frame reads as 0.
     */
    int[] seenAt(Vec3 aim, List<Vec3> points) {
        Stage.lookAt(context, aim);
        context.waitTicks(SETTLING_TICKS * SETTLING_READS / 4);
        int[] pixels = frame();
        int[] size = context.computeOnClient(client -> new int[] {Platform.mainRenderTarget(client).width,
            Platform.mainRenderTarget(client).height});
        return points.stream().mapToInt(point -> {
            float[] at = context.computeOnClient(client -> Platform.onScreen(point, size[0], size[1]));
            if (at == null || at[0] < 0 || at[1] < 0 || at[0] >= size[0] || at[1] >= size[1]) return 0;
            return pixels[(int) at[1] * size[0] + (int) at[0]];
        }).toArray();
    }

    /** Every pixel of the frame drawn now, read out of the main target as ARGB, row by row. */
    int[] frame() {
        AtomicReference<int[]> pixels = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                int[] read = new int[image.getWidth() * image.getHeight()];
                for (int y = 0; y < image.getHeight(); y++) {
                    for (int x = 0; x < image.getWidth(); x++) {
                        read[y * image.getWidth() + x] = image.getPixel(x, y);
                    }
                }
                pixels.set(read);
            }
        }));
        context.waitFor(client -> pixels.get() != null);
        return pixels.get();
    }

    /** The pixels of a square `size` across in the middle of the frame drawn now, as ARGB, row by row. */
    int[] middle(int size) {
        AtomicReference<int[]> pixels = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                int left = (image.getWidth() - size) / 2;
                int top = (image.getHeight() - size) / 2;
                pixels.set(IntStream.range(0, size * size)
                    .map(index -> image.getPixel(left + index % size, top + index / size)).toArray());
            }
        }));
        context.waitFor(client -> pixels.get() != null);
        return pixels.get();
    }

    static double luminance(int pixel) {
        return 0.2126 * (pixel >> 16 & 0xFF) + 0.7152 * (pixel >> 8 & 0xFF) + 0.0722 * (pixel & 0xFF);
    }

    /**
     * The linear luminance of a pixel. A frame the colour grade tone maps leaves with the plain 2.2
     * power, as Bedrock's does, and any other with the sRGB curve.
     */
    static double linearLuminance(int pixel, boolean toneMapped) {
        double[] channels = {(pixel >> 16 & 0xFF) / 255.0, (pixel >> 8 & 0xFF) / 255.0, (pixel & 0xFF) / 255.0};
        for (int index = 0; index < channels.length; index++) {
            channels[index] = toneMapped ? Math.pow(channels[index], 2.2) : Srgb.decode((float) channels[index]);
        }
        return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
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
