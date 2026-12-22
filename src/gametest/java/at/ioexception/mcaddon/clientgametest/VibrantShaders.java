package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.VibrantPack;
import at.ioexception.mcaddon.clientgametest.mixin.GradePassAccessor;
import at.ioexception.mcaddon.clientgametest.mixin.SkyPassAccessor;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/** Bedbug Vibrant chosen in Iris for the length of a test, and Iris's own choice put back after. */
public final class VibrantShaders implements AutoCloseable {
    /** Read by `IrisTimerMixin`, which holds the shader pack's clock there; NaN leaves it alone. */
    public static volatile float pinnedSeconds = Float.NaN;
    /** Read by `LightmapFlickerMixin`, which holds block light's flicker at nothing while it is true. */
    public static volatile boolean steadyLight;
    /** Read by `GradePassExposureMixin`, which holds the colour grade's exposure where it stands while it is true. */
    public static volatile boolean heldExposure;
    /** Read by `ParticleEngineMixin`, which drops smoke while it is true, keeping candle smoke out of a picture. */
    public static volatile boolean smokeless;

    private static final int SETTLING_TICKS = 5;
    private static final int SETTLING_READS = 10;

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

    // Whether the pack hands the grade its frame in more than eight bits a channel and past one. 26.1.2
    // has no sixteen bit target to read such a frame into, so there the light stops at one, in eight bits.
    //? if >=26.2 {
    static final boolean SCENE_LIGHT_PAST_ONE = true;
    //?} else {
    /*static final boolean SCENE_LIGHT_PAST_ONE = false;
    *///?}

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
        heldExposure = false;
        smokeless = false;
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
        return settled(point, this::middlePixel)[0];
    }

    /**
     * The pixels of one frame drawn with the view on `centre` at each of `points`, each read where that
     * frame shows the point, and settled as {@link #pixelAt} settles its pixel. Every pixel shares the
     * frame's exposure. A point the frame does not show fails the test.
     */
    int[] pixelsAt(Vec3 centre, List<Vec3> points) {
        return settled(centre, () -> pixelsShowing(centre, points));
    }

    private int[] settled(Vec3 point, Supplier<int[]> read) {
        Stage.lookAt(context, point);
        context.waitTicks(3);
        if (!context.computeOnClient(client -> ColourGrading.current().toneMaps())) return read.get();
        int[] pixels = afresh(read);
        for (int tries = 0; tries < SETTLING_READS; tries++) {
            context.waitTicks(SETTLING_TICKS);
            int[] last = pixels;
            int[] next = read.get();
            boolean still = IntStream.range(0, next.length).allMatch(index -> IntStream.of(0, 8, 16)
                .allMatch(shift -> Math.abs((next[index] >> shift & 0xFF) - (last[index] >> shift & 0xFF)) <= 1));
            if (still) return next;
            pixels = afresh(read);
        }
        return pixels;
    }

    private int[] afresh(Supplier<int[]> read) {
        exposeAfresh(context);
        return read.get();
    }

    /**
     * Draws the next frame with an exposure worked out from it alone, as `GradePass` exposes the frame
     * after a pause longer than it adapts across.
     */
    static void exposeAfresh(ClientGameTestContext context) {
        context.runOnClient(client -> GradePassAccessor.mcaddon$setLastExposed(0));
        context.waitTicks(1);
    }

    /** The middle pixel of the frame drawn now, as the one element of an array. */
    private int[] middlePixel() {
        AtomicReference<int[]> pixel = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                pixel.set(new int[] {image.getPixel(image.getWidth() / 2, image.getHeight() / 2)});
            }
        }));
        context.waitFor(client -> pixel.get() != null);
        return pixel.get();
    }

    /** The pixels of the frame drawn now where its projection puts each point, once it puts `centre` in the middle. */
    private int[] pixelsShowing(Vec3 centre, List<Vec3> points) {
        AtomicReference<int[]> pixels = new AtomicReference<>();
        context.runOnClient(client -> {
            Vec3 eye = Platform.mainCamera(client).position();
            Matrix4f toClip = SkyPassAccessor.mcaddon$inverseProjection().invert(new Matrix4f())
                .mul(SkyPassAccessor.mcaddon$inverseViewRotation().invert(new Matrix4f()));
            Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
                try (image) {
                    int width = image.getWidth();
                    int height = image.getHeight();
                    int[] middle = pixelOf(toClip, eye, centre, width, height);
                    Assert.that(Math.abs(middle[0] - width / 2) <= 1 && Math.abs(middle[1] - height / 2) <= 1,
                        () -> "the frame's projection puts the point looked at, " + centre + ", at pixel "
                            + middle[0] + ", " + middle[1] + " of " + width + " by " + height + ".");
                    pixels.set(points.stream().mapToInt(point -> {
                        int[] at = pixelOf(toClip, eye, point, width, height);
                        Assert.that(at[0] >= 0 && at[0] < width && at[1] >= 0 && at[1] < height,
                            () -> "the frame looking at " + centre + " does not show " + point + ".");
                        return image.getPixel(at[0], at[1]);
                    }).toArray());
                }
            });
        });
        context.waitFor(client -> pixels.get() != null);
        return pixels.get();
    }

    /**
     * Where the frame drawn with the view as it stands shows `point`, in a frame `width` by `height`:
     * the pixel across and down from the top left.
     */
    int[] placeOf(Vec3 point, int width, int height) {
        return context.computeOnClient(client -> {
            Matrix4f toClip = SkyPassAccessor.mcaddon$inverseProjection().invert(new Matrix4f())
                .mul(SkyPassAccessor.mcaddon$inverseViewRotation().invert(new Matrix4f()));
            return pixelOf(toClip, Platform.mainCamera(client).position(), point, width, height);
        });
    }

    private static int[] pixelOf(Matrix4f toClip, Vec3 eye, Vec3 point, int width, int height) {
        Vector4f clip = toClip.transform(new Vector4f((float) (point.x - eye.x), (float) (point.y - eye.y),
            (float) (point.z - eye.z), 1));
        Assert.that(clip.w > 0, () -> point + " lies behind the camera.");
        return new int[] {(int) Math.floor((clip.x / clip.w + 1) / 2 * width),
            (int) Math.floor((1 - clip.y / clip.w) / 2 * height)};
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
