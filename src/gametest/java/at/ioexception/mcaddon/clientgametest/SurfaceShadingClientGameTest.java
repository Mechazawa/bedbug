package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.bedrock.pbr.SurfaceLight;
import at.ioexception.mcaddon.client.render.PackTextures;
import at.ioexception.mcaddon.client.render.SurfaceShading;
import at.ioexception.mcaddon.client.render.Submitted;
import at.ioexception.mcaddon.client.render.VibrantVisuals;
import at.ioexception.mcaddon.clientgametest.mixin.LightmapExtractorAccessor;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Vector3f;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A texture with a texture set is lit by its normal and combined maps while physically based shading
 * is on.
 *
 * `tp:burnish` is grey all over, rough and not metal by a uniform combined value, and its normal map
 * leaves the top half of each side of its body flat and tilts the bottom half up. It floats at the
 * player's eye height in front of them at noon. With the option off, Java's entity lighting lights
 * both halves of the side facing the player alike. With it on, the pass binds the set's two maps,
 * the flat half takes only the ambient share of the sky light, and the tilted half takes the sun as
 * well, by exactly as much more as {@link SurfaceLight} works out for the two normals. The ambient
 * share is Bedrock's: its sky's ambient light weighs 0.25 against a sun of one, so a face no sun
 * reaches keeps 0.2 of the light of a face turned to it.
 */
public final class SurfaceShadingClientGameTest implements FabricClientGameTest {
    /** How far above and below the middle of the frame the two halves are read, as a share of its height. */
    private static final double READ_OFFSET = 0.05;
    /** The share the ratio of the two halves may miss by: eight bit channels, a filtered lightmap. */
    private static final double RATIO_TOLERANCE = 0.12;
    private static final float GREY = 128 / 255f;
    /** `sky_light_indirect_contribution_multiplier` in Bedrock's `deferred_renderer.json`, over a sun of one. */
    private static final double BEDROCK_AMBIENT_SHARE = 0.25 / (1 + 0.25);

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("time set noon");
            world.getServer().runCommand("weather clear");
            context.runOnClient(client -> Platform.hideHud(client, true));
            double eye = context.computeOnClient(client -> client.player.getEyeY());
            world.getServer().runCommand(String.format(java.util.Locale.ROOT,
                "summon tp:burnish 0.5 %.4f 2.5 {NoAI:1b}", eye - 0.25));
            AddonEntity burnish = Entities.waitForClient(context, "tp:burnish");
            Identifier texture = context.computeOnClient(client ->
                PackTextures.of("tp:burnish", "textures/entity/burnish"));

            Frames.waitFor(context, burnish,
                frame -> !frame.geometry().isEmpty()
                    && frame.geometry().get(0).renderType() == Platform.renderType(texture, false, false, false),
                "with physically based shading off tp:burnish is not drawn with Java's own cutout.");
            double[] off = halves(context, world);
            Assert.near(off[1] / off[0], 1, RATIO_TOLERANCE,
                "the bottom half of tp:burnish over its top half with physically based shading off");

            context.runOnClient(client -> VibrantVisuals.PBR.option.set(true));
            Submitted shaded = Frames.waitFor(context, burnish,
                frame -> !frame.geometry().isEmpty()
                    && frame.geometry().get(0).renderType().toString().startsWith("RenderType[mcaddon_surface:"),
                "with physically based shading on tp:burnish is not drawn through the surface pipeline.");
            RenderType type = shaded.geometry().get(0).renderType();
            String setup = type.toString();
            Assert.that(setup.contains("NormalSampler=TextureBinding[location=tp:textures/entity/burnish_n.png")
                && setup.contains("MerSampler=TextureBinding[location=tp:textures/entity/burnish_mer.png")
                && setup.contains("Sampler0=TextureBinding[location=" + texture),
                "the surface pass binds " + setup + " where it has to bind burnish, burnish_n and burnish_mer.");

            double[] on = halves(context, world);
            float sunAngle = context.computeOnClient(client -> SurfaceShading.sunAngle());
            Vector3f light = SurfaceLight.lightDirection(sunAngle);
            Vector3f view = new Vector3f(0, 0, -1);
            Vector3f flat = new Vector3f(0, 0, -1);
            Vector3f tilted = new Vector3f(0, 1, -1).normalize();
            SurfaceLight.Light around = around(context);
            double wanted = luminance(shade(tilted, light, view, around)) / luminance(shade(flat, light, view, around));
            Assert.that(wanted > 1.5, "the sun at an angle of " + sunAngle + " lights the tilted half by only "
                + wanted + " times the flat one, which tells nothing apart.");
            Assert.near(on[1] / on[0] / wanted, 1, RATIO_TOLERANCE,
                "the bottom half of tp:burnish over its top half with physically based shading on, over the "
                    + wanted + " SurfaceLight works out (top " + on[0] + ", bottom " + on[1] + ")");
            // The flat half takes the ambient light: the sky's diffuse share and the sky it reflects.
            Vector3f flatAmbient = shade(flat, light, view, around);
            Assert.near(on[0] / luminance(flatAmbient), 1, RATIO_TOLERANCE, "the flat half of tp:burnish,"
                + " which no sun reaches at noon, over the " + luminance(flatAmbient) + " SurfaceLight works out with"
                + " Bedrock's diffuse share of " + BEDROCK_AMBIENT_SHARE + " of the light at full sky and its ambient"
                + " specular (top " + on[0] + ")");
            Assert.that(on[0] < off[0], "the flat half of tp:burnish takes only the ambient light with physically"
                + " based shading on, and it is " + on[0] + " where Java's lighting gives " + off[0] + ".");

            unlit(context, world, burnish, texture);
            glint(context, world, eye, light, sunAngle);

            context.runOnClient(client -> VibrantVisuals.PBR.option.set(false));
            Frames.waitFor(context, burnish,
                frame -> frame.geometry().get(0).renderType() == Platform.renderType(texture, false, false, false),
                "with physically based shading off again tp:burnish is still drawn through the surface pipeline.");
            context.runOnClient(client -> Platform.hideHud(client, false));
        }
    }

    /**
     * A closed box of black concrete takes every light away from `tp:burnish`. What Java's light map
     * holds there is the floor a lighting file's ambient colour sets, which Bedrock's ambient light of
     * a few hundredths of a lux does not reach, so with physically based shading on the burnish is no
     * brighter than Java draws it.
     */
    private static void unlit(ClientGameTestContext context, TestSingleplayerContext world, AddonEntity burnish,
        Identifier texture) {
        String box = "fill -3 " + Stage.FLOOR + " -3 3 " + (Stage.FLOOR + 5) + " 5 ";
        world.getServer().runCommand(box + "minecraft:black_concrete hollow");
        context.waitTicks(10);
        double[] on = halves(context, world);
        context.runOnClient(client -> VibrantVisuals.PBR.option.set(false));
        Frames.waitFor(context, burnish,
            frame -> frame.geometry().get(0).renderType() == Platform.renderType(texture, false, false, false),
            "with physically based shading off tp:burnish is still drawn through the surface pipeline.");
        double[] off = halves(context, world);
        context.runOnClient(client -> VibrantVisuals.PBR.option.set(true));
        world.getServer().runCommand(box + "minecraft:air");
        world.getServer().runCommand("fill -3 " + Stage.FLOOR + " -3 3 " + Stage.FLOOR + " 5 minecraft:stone");
        Assert.that(on[0] <= off[0], "in a box no light reaches the flat half of tp:burnish is " + on[0]
            + " with physically based shading on, against " + off[0] + " in Java's lighting.");
    }

    /**
     * `tp:glint` is a dark orange that glows at full strength. Its emission is the albedo mixed toward
     * its luminance by the whole-world lighting's desaturation of 0.15, so the green over the red of
     * the pixel the surface pass draws is the one {@link SurfaceLight} works out with that
     * desaturation, and not the one it works out with none.
     */
    private static void glint(ClientGameTestContext context, TestSingleplayerContext world, double eye,
        Vector3f light, float sunAngle) {
        Entities.discardAll(context, world.getServer(), "tp:burnish");
        world.getServer().runCommand(String.format(java.util.Locale.ROOT,
            "summon tp:glint 0.5 %.4f 2.5 {NoAI:1b}", eye - 0.25));
        AddonEntity glint = Entities.waitForClient(context, "tp:glint");
        Frames.waitFor(context, glint,
            frame -> !frame.geometry().isEmpty()
                && frame.geometry().get(0).renderType().toString().startsWith("RenderType[mcaddon_surface:"),
            "with physically based shading on tp:glint is not drawn through the surface pipeline.");
        world.getServer().runCommand("time set noon");
        context.waitTicks(3);
        AtomicReference<Integer> read = new AtomicReference<>();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                read.set(image.getPixel(image.getWidth() / 2, image.getHeight() / 2));
            }
        }));
        context.waitFor(client -> read.get() != null);
        int pixel = read.get();
        Vector3f seen = new Vector3f(SurfaceLight.linear((pixel >> 16 & 0xFF) / 255f),
            SurfaceLight.linear((pixel >> 8 & 0xFF) / 255f), SurfaceLight.linear((pixel & 0xFF) / 255f));

        Vector3f albedo = new Vector3f(SurfaceLight.linear(120 / 255f), SurfaceLight.linear(60 / 255f),
            SurfaceLight.linear(20 / 255f));
        Vector3f view = new Vector3f(0, 0, -1);
        SurfaceLight.Light around = around(context);
        Vector3f desaturated = SurfaceLight.shade(albedo, view, view, light, 0, 1, 1, around, 0.15f);
        Vector3f plain = SurfaceLight.shade(albedo, view, view, light, 0, 1, 1, around, 0);
        double wantedRatio = desaturated.y / desaturated.x;
        double plainRatio = plain.y / plain.x;
        Assert.that(wantedRatio / plainRatio > 1.05, "a desaturation of 0.15 moves the green over red of tp:glint"
            + " from " + plainRatio + " to " + wantedRatio + ", which tells nothing apart.");
        Assert.near(seen.y / seen.x / wantedRatio, 1, 0.03, "the green over the red of tp:glint with physically"
            + " based shading on at a sun angle of " + sunAngle + ", over the " + wantedRatio + " SurfaceLight"
            + " works out with the emissive desaturation (" + plainRatio + " with none; pixel "
            + Integer.toHexString(pixel & 0xFFFFFF) + ")");
    }

    /**
     * The light map's texel, in linear light, at full sky light and no block light, which is
     * the light the surface pipeline reads, worked out as Java's `lightmap.fsh` works it out.
     */
    private static Vector3f fullSky(ClientGameTestContext context) {
        return context.computeOnClient(client -> {
            LightmapRenderState state = new LightmapRenderState();
            var extractor = ((LightmapExtractorAccessor) client.gameRenderer).mcaddon$lightmapExtractor();
            extractor.tick();
            extractor.extract(state, 0f);
            Vector3f texel = new Vector3f(state.skyLightColor).mul(state.skyFactor).add(state.ambientColor)
                .sub(state.darknessEffectScale, state.darknessEffectScale, state.darknessEffectScale);
            texel.set(Math.clamp(texel.x, 0f, 1f), Math.clamp(texel.y, 0f, 1f), Math.clamp(texel.z, 0f, 1f));
            float inverted = 1 - Math.max(texel.x, Math.max(texel.y, texel.z));
            float scaled = 1 - inverted * inverted * inverted * inverted;
            Vector3f lifted = new Vector3f(texel).mul(scaled / Math.max(1e-6f, 1 - inverted));
            texel.lerp(lifted, state.brightness);
            return SurfaceLight.linear(texel);
        });
    }

    private static Vector3f shade(Vector3f normal, Vector3f light, Vector3f view, SurfaceLight.Light around) {
        Vector3f albedo = new Vector3f(SurfaceLight.linear(GREY));
        return SurfaceLight.shade(albedo, normal, view, light, 0, 0, 1, around, 0);
    }

    /**
     * The light at the camera under the open sky with no block light: Java's light map at full sky,
     * and Java's sky and fog colours, which the ambient specular reflects, over the render distance.
     */
    private static SurfaceLight.Light around(ClientGameTestContext context) {
        Vector3f fullSky = fullSky(context);
        return context.computeOnClient(client -> new SurfaceLight.Light(fullSky, fullSky, 1, new Vector3f(),
            srgb(SurfaceShading.atCamera(net.minecraft.world.attribute.EnvironmentAttributes.SKY_COLOR, 0)),
            srgb(SurfaceShading.atCamera(net.minecraft.world.attribute.EnvironmentAttributes.FOG_COLOR, 0)),
            client.options.getEffectiveRenderDistance() * 16f));
    }

    private static Vector3f srgb(int rgb) {
        return new Vector3f((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f);
    }

    private static double luminance(Vector3f linear) {
        return 0.2126 * linear.x + 0.7152 * linear.y + 0.0722 * linear.z;
    }

    /** The linear luminance of the frame above and below its middle, the top half first. */
    private static double[] halves(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("time set noon");
        context.waitTicks(3);
        AtomicReference<double[]> read = new AtomicReference<>();
        AtomicBoolean done = new AtomicBoolean();
        context.runOnClient(client -> Screenshot.takeScreenshot(Platform.mainRenderTarget(client), image -> {
            try (image) {
                int x = image.getWidth() / 2;
                int offset = (int) Math.round(image.getHeight() * READ_OFFSET);
                read.set(new double[] {
                    linearLuminance(image.getPixel(x, image.getHeight() / 2 - offset)),
                    linearLuminance(image.getPixel(x, image.getHeight() / 2 + offset))});
            }
            done.set(true);
        }));
        context.waitFor(client -> done.get());
        return read.get();
    }

    private static double linearLuminance(int argb) {
        return luminance(new Vector3f(SurfaceLight.linear((argb >> 16 & 0xFF) / 255f),
            SurfaceLight.linear((argb >> 8 & 0xFF) / 255f), SurfaceLight.linear((argb & 0xFF) / 255f)));
    }
}
