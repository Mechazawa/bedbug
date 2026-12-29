package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.Srgb;
import at.ioexception.mcaddon.bedrock.grading.AutoExposure;
import at.ioexception.mcaddon.bedrock.grading.BloomPyramid;
import at.ioexception.mcaddon.bedrock.grading.EngineValues;
import at.ioexception.mcaddon.bedrock.grading.ToneMapper;
import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.CameraSkyLight;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;


/**
 * Bedbug Vibrant lights a pack's block by its texture set.
 *
 * `tp:tilt` is a grey cube whose normal map turns every texel 70 degrees from its face. Its top face
 * at noon faces the sun, so with PBR on the mapped normal takes most of the sunlight off it against
 * light grey concrete beside it, where Java's colours keep its brightness. A block of the game's own,
 * white concrete, has no texture set, so with PBR on it is a rough dielectric lit by the sun and
 * Bedrock's sky ambient, its albedo read off Java's colours, as {@link SurfaceLight} works it out.
 *
 * Then the player stands in a closed room in front of a wall of `tp:gloss`, a smooth stone that is no
 * metal, with a niche in it and a light block at its mouth. No sky light reaches the niche, so its
 * side faces, seen at a grazing angle, reflect no sky, and are no brighter than the wall around it.
 *
 * `tp:bare` has no texture set, so its side faces are lit as its top is.
 *
 * `tp:ridge` carries a heightmap that steps the whole height at every edge of every texel, which
 * slopes a band a twelfth of a texel wide at each edge, so its top face shows less of the noon sun than
 * `tp:level`, the same grey with no heightmap. `tp:dyed`'s heightmap is one colour, (255, 128, 0),
 * which Bedrock's loader turns into no slope at all, so its top face shows what `tp:level`'s does.
 *
 * `tp:numeric` names its heightmap as a number and `tp:twofold` names both a heightmap and a normal
 * map, so Bedrock refuses each set whole and draws the block with the missing texture, magenta and
 * black.
 */
public final class BlockPbrClientGameTest implements FabricClientGameTest {
    /**
     * A face turned 70 degrees from a sun near the zenith keeps under this share of its light against
     * flat light grey concrete, which is dark enough that `generic` shows it below its top, in the
     * light the pack lit them with, over what their albedos give. The test pack's noon sun of 80 lux
     * falls on it at cos 70, 0.34, beside a sky ambient of about 10 lux, so it keeps (27 + 10) /
     * (80 + 10), 0.41, which the local exposure of a view centred on it lifts to about 0.5.
     */
    private static final double TILTED = 0.7;
    /** The most of `tp:level`'s light `tp:ridge`'s edge sloped top face may show. */
    private static final double EDGE_SLOPED = 0.92;
    /** How far `tp:dyed`'s flat top face may stray from `tp:level`'s light. */
    private static final double FLAT_TOLERANCE = 0.03;
    /** Points read across and along each face in {@link #edges}, a count no texel or band divides. */
    private static final int FACE_POINTS = 37;
    /** The share a channel of the concrete may miss by in linear light: eight bit channels, a filtered lightmap. */
    private static final double PLAIN_TOLERANCE = 0.06;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!VibrantShaders.available()) return;
        try (TestSingleplayerContext world = context.worldBuilder().create();
             VibrantShaders shaders = VibrantShaders.choose(context)) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("gamerule advance_time false");
            world.getServer().runCommand("setblock 0 " + (Stage.FLOOR + 1) + " 2 tp:tilt");
            world.getServer().runCommand("setblock 2 " + (Stage.FLOOR + 1) + " 2 minecraft:white_concrete");
            world.getServer().runCommand("setblock -2 " + (Stage.FLOOR + 1) + " 2 minecraft:light_gray_concrete");
            context.runOnClient(client -> PlatformRender.hideHud(client, true));
            Worlds.waitForChunks(world);
            Vec3 tilt = new Vec3(0.5, Stage.FLOOR + 2, 2.5);
            Vec3 plain = new Vec3(2.5, Stage.FLOOR + 2, 2.5);
            Vec3 grey = new Vec3(-1.5, Stage.FLOOR + 2, 2.5);

            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));
            double tiltOff = VibrantShaders.linearLuminance(shaders.pixelAt(tilt), false);
            double greyOff = VibrantShaders.linearLuminance(shaders.pixelAt(grey), false);
            int plainOff = shaders.pixelAt(plain);
            context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
            double tiltOn = luminance(lit(shaders.pixelAt(tilt)));
            double greyOn = luminance(lit(shaders.pixelAt(grey)));
            Vector3f plainSeen = lit(shaders.pixelAt(plain)).sub(bloomInTheMiddle(context));
            Vector3f plainWanted = litConcrete(context, plainOff, plain);
            // The glow is read near the top of `generic`, which 26.1.2 cuts at one.
            if (VibrantShaders.SCENE_LIGHT_PAST_ONE) glow(context, world, shaders);
            undescribed(context, world);
            edges(context, world, shaders);
            niche(context, world, shaders);
            world.getServer().runCommand("gamerule advance_time true");

            // PBR exposes the frame, so the tilted face is weighed against the concrete beside it.
            double tiltShare = tiltOn / greyOn;
            double javaShare = tiltOff / greyOff;
            Assert.that(tiltShare < javaShare * TILTED, () -> "with PBR on tp:tilt's top face is " + tiltShare
                + " of light grey concrete's brightness against " + javaShare + " in Java's colours, though its normal"
                + " map turns it from the sun.");
            for (int channel = 0; channel < 3; channel++) {
                int at = channel;
                Assert.near(plainSeen.get(at) / plainWanted.get(at), 1, PLAIN_TOLERANCE, "channel " + at + " of white"
                    + " concrete, which has no texture set, with PBR on (" + plainSeen + ", "
                    + Integer.toHexString(plainOff & 0xFFFFFF) + " in Java's colours), over the " + plainWanted
                    + " SurfaceLight works out");
            }
        }
    }

    /**
     * `tp:glow` is an orange block that glows at full strength and `tp:dull` is the same orange with no
     * emission, so what the first shows over the second is the glow alone. That is the albedo mixed
     * toward its luminance by the whole-world lighting's desaturation of 0.15, as {@link SurfaceLight}
     * works it out, which has a different green over red than the albedo itself. Both are read before
     * the colour grade, whose bloom lends each block the colour of the other and of the floor round them.
     */
    private static void glow(ClientGameTestContext context, TestSingleplayerContext world, VibrantShaders shaders) {
        world.getServer().runCommand("setblock 4 " + (Stage.FLOOR + 1) + " 2 tp:glow");
        world.getServer().runCommand("setblock 6 " + (Stage.FLOOR + 1) + " 2 tp:dull");
        Worlds.waitForChunks(world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
        Vector3f lit = ungraded(context, new Vec3(4.5, Stage.FLOOR + 2, 2.5));
        Vector3f unlit = ungraded(context, new Vec3(6.5, Stage.FLOOR + 2, 2.5));
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));

        Vector3f albedo = new Vector3f(SurfaceLight.linear(160 / 255f), SurfaceLight.linear(80 / 255f),
            SurfaceLight.linear(20 / 255f));
        float emissive = 254 / 255f;
        Vector3f wanted = SurfaceLight.emission(albedo, emissive, 0.15f);
        Vector3f plain = SurfaceLight.emission(albedo, emissive, 0);
        Vector3f seen = lit.sub(unlit);
        Assert.that(wanted.y / wanted.x / (plain.y / plain.x) > 1.2, () -> "a desaturation of 0.15 barely moves the"
            + " green over red of tp:glow, which tells nothing apart.");
        Assert.near(seen.y / seen.x / (wanted.y / wanted.x), 1, 0.1, "the green over the red that tp:glow shows"
            + " over tp:dull under Bedbug Vibrant with PBR on, over the " + wanted.y / wanted.x + " SurfaceLight"
            + " works out with the emissive desaturation (" + plain.y / plain.x + " with none; seen " + seen + ")");
        // PBR exposes the frame, whose local term keeps three quarters of the stops between the glowing
        // block and its surroundings, and the glow is read back near the flat top of `generic`, where a
        // shift of the frame's exposure by a few hundredths moves it by a tenth, so its strength is held
        // to about a half.
        Assert.near(seen.x / wanted.x, 1, 0.5, "the red that tp:glow shows over tp:dull under Bedbug Vibrant"
            + " with PBR on (seen " + seen + ", wanted " + wanted + ")");
    }

    /**
     * `tp:bare` is grey stone whose texture no texture set describes, which Bedrock lights facing the
     * world's up on every face. With the sun near the zenith its west face, lit by its own facing, takes
     * little of the sun and keeps about an eighth of its top's light (0.12 measured). Lit facing up it
     * takes the sun the top takes, under the shade Java gives a west face (0.6) and the occlusion the
     * floor lays on its lower half (0.28 measured).
     */
    private static void undescribed(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("time set 5000");
        world.getServer().runCommand("setblock 4 " + (Stage.FLOOR + 1) + " 0 tp:bare");
        Worlds.waitForChunks(world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
        Vector3f top = ungraded(context, new Vec3(4.5, Stage.FLOOR + 2, 0.5));
        Vector3f west = ungraded(context, new Vec3(3.999, Stage.FLOOR + 1.5, 0.5));
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));
        world.getServer().runCommand("time set noon");

        double share = luminance(west) / luminance(top);
        Assert.that(share > 0.2, () -> "tp:bare's west face shows " + share + " of its top face's light under"
            + " Bedbug Vibrant with PBR on (west " + west + ", top " + top + "), though a block texture no"
            + " texture set describes is lit facing up on every face.");
    }

    /**
     * The mean light of `tp:ridge`'s and `tp:dyed`'s top faces over `tp:level`'s, with PBR on, each set
     * into the floor in front of the player and read before the colour grade at a grid of points on
     * the face. Every edge of the ridge's heightmap slopes its band a whole one, 76 degrees, and the
     * bands cover 1 - (5/6)^2, 0.31, of the face, so a noon sun near the zenith leaves the face about
     * 0.8 of the level one's light. The dyed heightmap is one height everywhere, so its face matches the
     * level one; read as its raw colours in the edge form it would slope three edges of every texel.
     * Then the refused sets' top faces show the missing texture.
     */
    private static void edges(ClientGameTestContext context, TestSingleplayerContext world, VibrantShaders shaders) {
        world.getServer().runCommand("setblock -1 " + Stage.FLOOR + " -3 tp:ridge");
        world.getServer().runCommand("setblock 1 " + Stage.FLOOR + " -3 tp:level");
        world.getServer().runCommand("setblock 3 " + Stage.FLOOR + " -3 tp:dyed");
        world.getServer().runCommand("setblock -3 " + Stage.FLOOR + " -3 tp:numeric");
        world.getServer().runCommand("setblock 5 " + Stage.FLOOR + " -3 tp:twofold");
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " -1.5");
        context.waitFor(client -> client.player.getZ() == -1.5);
        Worlds.waitForChunks(world);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
        double ridge = faceLight(context, shaders, -1);
        double level = faceLight(context, shaders, 1);
        double dyed = faceLight(context, shaders, 3);
        Vector3f numeric = faceColour(context, shaders, -3);
        Vector3f twofold = faceColour(context, shaders, 5);
        Vector3f northWest = cornerColour(context, shaders, -3, 0.25);
        Vector3f northEast = cornerColour(context, shaders, -3, 0.75);
        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, false));
        for (int x = -3; x <= 5; x += 2) {
            world.getServer().runCommand("setblock " + x + " " + Stage.FLOOR + " -3 minecraft:stone");
        }
        world.getServer().runCommand("tp @a 0.5 " + (Stage.FLOOR + 1) + " 0.5");
        context.waitFor(client -> client.player.getZ() == 0.5);

        double share = ridge / level;
        Assert.that(share < EDGE_SLOPED, () -> "tp:ridge's top face shows " + share + " of tp:level's light under"
            + " Bedbug Vibrant with PBR on (" + ridge + " against " + level + "), though its heightmap steps the"
            + " whole height at every edge of every texel.");
        Assert.near(dyed / level, 1, FLAT_TOLERANCE, "tp:dyed's top face over tp:level's light under Bedbug"
            + " Vibrant with PBR on, though a heightmap of one colour slopes nothing");
        missing("tp:numeric", numeric);
        missing("tp:twofold", twofold);
        Assert.that(northWest.x > 4 * northEast.x, () -> "tp:numeric's top face shows " + northWest
            + " in its north west quarter and " + northEast + " in its north east one, though Bedrock's missing"
            + " texture is magenta top left and black top right.");
    }

    /** The scene light a quarter in from the north edge of that top face, `across` from its west edge. */
    private static Vector3f cornerColour(ClientGameTestContext context, VibrantShaders shaders, int x,
        double across) {
        return ungraded(context, new Vec3(x + across, Stage.FLOOR + 1, -2.75));
    }

    /** A face drawn with the missing texture, magenta and black, holds next to no green. */
    private static void missing(String block, Vector3f seen) {
        Assert.that(seen.y < 0.25 * seen.x && seen.z > 0.8 * seen.x, () -> block + "'s top face shows " + seen
            + " under Bedbug Vibrant with PBR on, though Bedrock refuses its texture set and draws the block with"
            + " the missing texture, magenta and black.");
    }

    /** The mean luminance of the scene light of the top face of the block at `x`, -3 in the floor. */
    static double faceLight(ClientGameTestContext context, VibrantShaders shaders, int x) {
        Vector3f colour = faceColour(context, shaders, x);
        return 0.2126 * colour.x + 0.7152 * colour.y + 0.0722 * colour.z;
    }

    /** The mean scene light of the top face of the block at `x`, -3 in the floor. */
    private static Vector3f faceColour(ClientGameTestContext context, VibrantShaders shaders, int x) {
        Stage.lookAt(context, new Vec3(x + 0.5, Stage.FLOOR + 1, -2.5));
        context.waitTicks(10);
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        Vector3f sum = new Vector3f();
        for (int across = 0; across < FACE_POINTS; across++) {
            for (int along = 0; along < FACE_POINTS; along++) {
                Vec3 point = new Vec3(x + 0.2 + 0.6 * across / (FACE_POINTS - 1.0), Stage.FLOOR + 1,
                    -2.8 + 0.6 * along / (FACE_POINTS - 1.0));
                int[] pixel = shaders.placeOf(point, frame.width(), frame.height());
                float[] scene = frame.sceneAt(pixel[0], pixel[1]);
                sum.add(scene[0], scene[1], scene[2]);
            }
        }
        return sum.div(FACE_POINTS * FACE_POINTS);
    }



    /**
     * What white concrete's top face at `point` shows with PBR on: a rough dielectric whose albedo is
     * Java's colour over Java's light map at full sky, lit at noon under the open sky.
     */
    private static Vector3f litConcrete(ClientGameTestContext context, int javaPixel, Vec3 point) {
        SurfaceLight.Light around = JavaLight.around(context);
        Vector3f albedo = linear(javaPixel).div(around.fullSky());
        Vec3 eye = context.computeOnClient(client -> client.player.getEyePosition());
        Vector3f view = new Vector3f((float) (eye.x - point.x), (float) (eye.y - point.y), (float) (eye.z - point.z))
            .normalize();
        Vector3f light = SurfaceLight.lightDirection(context.computeOnClient(client -> CameraSkyLight.sunAngle()));
        return SurfaceLight.shade(albedo, new Vector3f(0, 1, 0), view, light, 0, 0, 1, SurfaceLight.Scattering.NONE,
            around, 0);
    }

    /**
     * The light the pack lit a pixel of the exposed noon frame with, linear. The pack hands the grade its
     * lit light as the scene light `generic` shows at the reference exposure, and a noon frame's average
     * is over the top clamp, so the grade exposes it at the reference again: unmapping `generic` gives
     * the scene light at the reference, which is the lit light over a lux of it. The grade's bloom adds
     * the light round the pixel to it.
     */
    private static Vector3f lit(int pixel) {
        Vector3f shown = linear(pixel);
        float[] scene = ToneMapper.unmapGeneric(new float[] {shown.x, shown.y, shown.z});
        return new Vector3f(scene[0], scene[1], scene[2]).mul(SurfaceLight.PER_LUX / AutoExposure.REFERENCE);
    }

    /**
     * The light the grade's bloom adds to the middle of the frame drawn now, in the units {@link #lit}
     * reads: `BloomPyramid` over the frame as the grade reads it.
     */
    private static Vector3f bloomInTheMiddle(ClientGameTestContext context) {
        UngradedFrame.Frame frame = UngradedFrame.next(context);
        float[] topFirst = new float[frame.pixels().length];
        int row = frame.width() * 3;
        for (int y = 0; y < frame.height(); y++) {
            System.arraycopy(frame.pixels(), (frame.height() - 1 - y) * row, topFirst, y * row, row);
        }
        float[] bloom = new BloomPyramid(topFirst, frame.width(), frame.height()).bloom(0.5f, 0.5f);
        return new Vector3f(bloom[0], bloom[1], bloom[2]).mul(EngineValues.BLOOM_INTENSITY * SurfaceLight.PER_LUX);
    }

    /** The light the pack lit the point in the middle of the view with, read before the colour grade. */
    static Vector3f ungraded(ClientGameTestContext context, Vec3 point) {
        Stage.lookAt(context, point);
        context.waitTicks(10);
        float[] shown = UngradedFrame.middle(context);
        float[] scene = ToneMapper.unmapGeneric(new float[] {Srgb.decode(shown[0]), Srgb.decode(shown[1]),
            Srgb.decode(shown[2])});
        return new Vector3f(scene[0], scene[1], scene[2]).mul(SurfaceLight.PER_LUX / AutoExposure.REFERENCE);
    }

    private static double luminance(Vector3f colour) {
        return 0.2126 * colour.x + 0.7152 * colour.y + 0.0722 * colour.z;
    }

    private static Vector3f linear(int pixel) {
        return new Vector3f(SurfaceLight.linear((pixel >> 16 & 0xFF) / 255f),
            SurfaceLight.linear((pixel >> 8 & 0xFF) / 255f), SurfaceLight.linear((pixel & 0xFF) / 255f));
    }

    private static void niche(ClientGameTestContext context, TestSingleplayerContext world, VibrantShaders shaders) {
        int floor = Stage.FLOOR + 1;
        world.getServer().runCommand("fill -4 " + floor + " -7 4 " + (floor + 6) + " 3 minecraft:stone hollow");
        world.getServer().runCommand("fill -3 " + (floor + 1) + " -6 3 " + (floor + 5) + " -5 tp:gloss");
        world.getServer().runCommand("fill 0 " + (floor + 2) + " -5 0 " + (floor + 3) + " -5 minecraft:air");
        world.getServer().runCommand("setblock 0 " + (floor + 2) + " -4 minecraft:light");
        world.getServer().runCommand("tp @a 0.5 " + (floor + 1) + " 1.5");
        context.waitFor(client -> client.player.getZ() == 1.5);
        Worlds.waitForChunks(world);
        Vec3 inner = new Vec3(0.01, floor + 2.5, -4.6);
        Vec3 outer = new Vec3(1.5, floor + 2.5, -4);

        context.runOnClient(client -> VibrantParts.set(VibrantVisuals.PBR, true));
        double innerOn = VibrantShaders.luminance(shaders.pixelAt(inner));
        double outerOn = VibrantShaders.luminance(shaders.pixelAt(outer));
        context.runOnClient(client -> {
            VibrantParts.set(VibrantVisuals.PBR, false);
            PlatformRender.hideHud(client, false);
        });
        world.getServer().runCommand("fill -4 " + floor + " -7 4 " + (floor + 6) + " 3 minecraft:air");

        Assert.that(innerOn <= outerOn, () -> "with PBR on the side of a niche in tp:gloss is " + innerOn
            + " bright against " + outerOn + " for the wall around it, though no sky light reaches it.");
    }
}
