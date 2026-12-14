package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.GradeUniforms;
import at.ioexception.mcaddon.bedrock.grading.ToneMapper;
import at.ioexception.mcaddon.client.render.ColourGrading;
import at.ioexception.mcaddon.client.render.VibrantSettings;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicReference;

/**
 * The grade a pack gives a biome is the grade the frame is drawn with.
 *
 * `tp:glade`'s client biome names `tp:glade_grade`, which tints the frame toward a 4000 K light,
 * desaturates its midtones and lifts its contrast. The player looks at a wall of orange concrete,
 * first in a plains biome, which no pack grades, and again after the ground around them became
 * `tp:glade`. The second frame's pixel has to be the first frame's pixel run through the glade's
 * grade, which is what reading the grade back and drawing it both have to get right.
 *
 * The option is off by default, as Bedrock grades only under Vibrant Visuals, so the test turns it on first
 * and turns it off again to read the ungraded wall.
 *
 * `tp:soot_fields` names no grade, so it takes the test pack's `color_grading/color_grading.json`,
 * whose `hable` tone mapper the wall's pixel is then read back through.
 *
 * Last the player looks up into a desert's noon sky, whose blue Java draws at full, brighter and more
 * saturated than `generic` shows anything. The test pack grades the desert with `generic` and a
 * little more contrast and saturation. The graded sky has to be the grade's arithmetic of the
 * ungraded one and stay Java's sky: no channel moves further than {@link #SKY_SHIFT}.
 */
public final class ColourGradingClientGameTest implements FabricClientGameTest {
    private static final int PATIENCE = 100;
    /** One step of an eight bit channel either way, for the rounding on each side of the pass. */
    private static final int CHANNEL_TOLERANCE = 2;
    /** How far the desert's grade may move a channel of Java's noon sky, in eight bit steps. */
    private static final int SKY_SHIFT = 16;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("fill -3 120 3 3 124 3 minecraft:orange_concrete");
            // A biome another mod adds names no grade either, so it takes the pack's whole-world one.
            // The box covers the corners of the cell the camera stands in and stays under fillbiome's limit.
            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 minecraft:plains");
            // tp:glade's white ash drifts through the air, and a flake in front of a pixel read turns that frame's
            // colour a pale grey.
            ParticleStatus particles = context.computeOnClient(client -> client.options.particles().get());
            context.runOnClient(client -> {
                Platform.hideHud(client, true);
                client.options.particles().set(ParticleStatus.MINIMAL);
                client.particleEngine.clearParticles();
            });
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, true));
            context.waitTicks(5);

            GradeUniforms soot = context.computeOnClient(client -> VibrantSettings.active().grades()
                .of(client.level.registryAccess()
                .lookupOrThrow(Registries.BIOME).getOrThrow(ResourceKey.create(Registries.BIOME,
                    Platform.id("tp", "soot_fields")))));
            Assert.near(soot.value(GradeUniforms.CONTRAST + 1, 0), 1.2, 1e-4,
                "the midtone contrast of tp:soot_fields, which takes the pack's color_grading.json");

            Worlds.waitForClient(context, client -> ColourGrading.current().leavesFrameAlone(), PATIENCE,
                () -> "the player stands in plains, which no pack grades, and the frame is graded.");
            AutoExposureClientGameTest.Frame plainFrame = frame(context, world);
            int plain = plainFrame.centre();
            // The wall stands against the noon sky, a frame bright enough that auto exposure leaves it at
            // the reference, so the expected pixels do not hang on the adaptation's progress.
            Assert.that(plainFrame.average() >= AutoExposure.MAX_AVERAGE, () -> "the frame's average is "
                + plainFrame.average() + ", under the top clamp " + AutoExposure.MAX_AVERAGE + ".");

            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 tp:glade");
            Worlds.waitForClient(context, client -> Math.abs(midtoneContrast(ColourGrading.current()) - 1.3f) < 1e-4,
                PATIENCE, () -> {
                    net.minecraft.client.Minecraft client = net.minecraft.client.Minecraft.getInstance();
                    var biome = client.level.getBiome(client.player.blockPosition());
                    return "the player stands in tp:glade and the frame's midtone contrast is "
                        + midtoneContrast(ColourGrading.current()) + " where tp:glade_grade states 1.3. The client has "
                        + biome.getRegisteredName() + " there, which takes "
                        + midtoneContrast(VibrantSettings.active().grades().of(biome)) + ".";
                });
            assertGraded("tp:glade", plainFrame, frame(context, world).centre());

            world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 tp:soot_fields");
            Worlds.waitForClient(context, client -> ColourGrading.current().value(GradeUniforms.TONE_MAPPER, 0)
                == ToneMapper.HABLE.ordinal(), PATIENCE,
                () -> "the player stands in tp:soot_fields and the frame is not tone mapped with hable.");
            assertGraded("tp:soot_fields", plainFrame, frame(context, world).centre());

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, false));
            Worlds.waitForClient(context, client -> ColourGrading.current().leavesFrameAlone(), PATIENCE,
                () -> "the grading option is off and the frame is still graded.");
            int off = frame(context, world).centre();
            Assert.that(channelsWithin(off, plain), () -> "with the grading option off the wall in "
                + "tp:soot_fields is " + Integer.toHexString(off & 0xFFFFFF) + " where the ungraded wall is "
                + Integer.toHexString(plain & 0xFFFFFF) + ".");

            sky(context, world);
            context.runOnClient(client -> {
                Platform.hideHud(client, false);
                client.options.particles().set(particles);
            });
        }
    }

    /** Reads a desert's noon sky with the grading option off, then on. The option is off as this starts. */
    private static void sky(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("fillbiome -12 108 -12 19 136 19 minecraft:desert");
        ResourceKey<Biome> desert = ResourceKey.create(Registries.BIOME, Platform.id("minecraft", "desert"));
        Worlds.waitForClient(context, client -> client.level.getBiome(client.player.blockPosition()).is(desert),
            PATIENCE, () -> "the client never had a desert under the player.");
        Vec3 eye = context.computeOnClient(client -> client.player.getEyePosition());
        Stage.lookAt(context, eye.add(0, 25, -50));
        context.waitTicks(10);
        AutoExposureClientGameTest.Frame plainSky = frame(context, world);

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.COLOUR_GRADING, true));
        Worlds.waitForClient(context, client -> Math.abs(midtoneContrast(ColourGrading.current()) - 1.2f) < 1e-4
            && ColourGrading.current().value(GradeUniforms.TONE_MAPPER, 0) == ToneMapper.GENERIC.ordinal(),
            PATIENCE, () -> "the grading option is on in a desert and the frame does not take the test pack's "
                + "minecraft:desert_color_grading.");
        context.waitTicks(20);
        int graded = frame(context, world).centre();
        assertGraded("the desert's sky", plainSky, graded);
        int sky = plainSky.centre();
        for (int shift = 16; shift >= 0; shift -= 8) {
            int moved = Math.abs((graded >> shift & 0xFF) - (sky >> shift & 0xFF));
            Assert.that(moved <= SKY_SHIFT, () -> "the desert's grade moves Java's noon sky "
                + Integer.toHexString(sky & 0xFFFFFF) + " to " + Integer.toHexString(graded & 0xFFFFFF) + ".");
        }
    }

    /** The local exposure reads the ungraded frame round the middle pixel, as Bedrock's reads its scene. */
    private static void assertGraded(String biome, AutoExposureClientGameTest.Frame plainFrame, int graded) {
        int plain = plainFrame.centre();
        float[] shown = {(plain >> 16 & 0xFF) / 255f, (plain >> 8 & 0xFF) / 255f, (plain & 0xFF) / 255f};
        float[] wanted = ColourGrading.current().grade(shown[0], shown[1], shown[2], plainFrame.average(),
            plainFrame.surroundings(), plainFrame.bloom());
        int[] found = {graded >> 16 & 0xFF, graded >> 8 & 0xFF, graded & 0xFF};
        for (int channel = 0; channel < 3; channel++) {
            int expected = Math.round(wanted[channel] * 255);
            int channelIndex = channel;
            Assert.that(Math.abs(found[channel] - expected) <= CHANNEL_TOLERANCE, () -> "channel "
                + channelIndex + " of the wall in " + biome + " is " + found[channelIndex] + " where the grade makes "
                + expected + " of the ungraded " + Integer.toHexString(plain & 0xFFFFFF) + ", and the frame is "
                + Integer.toHexString(graded & 0xFFFFFF) + ".");
        }
    }

    private static boolean channelsWithin(int found, int expected) {
        return Math.abs((found >> 16 & 0xFF) - (expected >> 16 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found >> 8 & 0xFF) - (expected >> 8 & 0xFF)) <= CHANNEL_TOLERANCE
            && Math.abs((found & 0xFF) - (expected & 0xFF)) <= CHANNEL_TOLERANCE;
    }

    private static float midtoneContrast(GradeUniforms grade) {
        return grade.value(GradeUniforms.CONTRAST + 1, 0);
    }

    /** The pixel in the middle of a frame, and the average auto exposure takes of the whole frame. */

    /**
     * The last frame drawn at noon, read out of the main target the way the game's own screenshot
     * key reads it, so no frame is drawn outside the game's own loop.
     */
    private static AutoExposureClientGameTest.Frame frame(ClientGameTestContext context,
        TestSingleplayerContext world) {
        world.getServer().runCommand("time set noon");
        context.waitTicks(2);
        AtomicReference<AutoExposureClientGameTest.Frame> read = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                read.set(AutoExposureClientGameTest.Frame.of(image));
            }
        }));
        context.waitFor(client -> read.get() != null);
        return read.get();
    }
}
