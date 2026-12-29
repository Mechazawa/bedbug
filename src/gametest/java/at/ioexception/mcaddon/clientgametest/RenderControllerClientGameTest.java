package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.AddonClientAssets;
import at.ioexception.mcaddon.client.render.AddonModels;
import at.ioexception.mcaddon.client.render.PackTextures;
import at.ioexception.mcaddon.client.render.ScriptClock;
import at.ioexception.mcaddon.client.render.Submitted;
import at.ioexception.mcaddon.entity.AddonEntity;
import at.ioexception.mcaddon.platform.Platform;
import at.ioexception.mcaddon.platform.PlatformRender;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * A render controller draws what its Molang picks, and draws something else once the entity changes.
 *
 * `tp:prism` has one controller that decides every part of its one pass from the entity: the
 * geometry from `q.is_baby` and the `tp:facet` property, the texture from an array indexed by
 * `q.variant`, the material from `q.had_component_group`, the mark bone's visibility from
 * `q.mark_variant`, the texture's slide from the variant again, its colour from the variant, an
 * overlay from the mark variant and a colour of its own while the entity burns. Each event the test
 * raises changes one of those, and the frame the renderer submits next has to show that change.
 *
 * Bedrock's entity shaders read a controller's `color` only under a colour mask, and lay the
 * overlays over every material. The prism's first material is `entity_alphatest_change_color`, which
 * takes the variant's colour, and its glassy one is `entity_alphablend`, which drops it and keeps
 * the mark's blue overlay.
 *
 * The three geometries are told apart by how far their core reaches from the middle, which does not
 * depend on which way the prism faces: two pixels for the round one, four for the square one and
 * one for the young one, each across the diagonal of a square.
 */
public final class RenderControllerClientGameTest implements FabricClientGameTest {
    private static final double TOLERANCE = 0.002;

    private static final double ROUND_REACH = Math.sqrt(2) * 2 / 16;
    private static final double SQUARE_REACH = Math.sqrt(2) * 4 / 16;
    private static final double YOUNG_REACH = Math.sqrt(2) / 16;

    /** The top of the mark bone's cube, and the top of the core it sits over. */
    private static final double MARK_TOP = 8 / 16.0;
    private static final double CORE_TOP = 4 / 16.0;

    private static final int WHITE = 0xFFFFFFFF;
    /** The variant's colour: red at half, the other two channels untouched. */
    private static final int DYED = 0xFF80FFFF;
    /**
     * The same with the mark variant's blue overlay laid over it at half strength, which eight bits of
     * alpha carry as 128 parts in 255.
     */
    private static final int DYED_AND_MARKED = 0xFF407FFF;
    /** The mark variant's blue overlay over white at half, under a material that reads no `color`. */
    private static final int MARKED = 0xFF7F7FFF;
    private static final int ON_FIRE = 0xFFFF0000;
    /** Green laid over white at half, which eight bits of alpha carry as 128 parts in 255. */
    private static final int HURT_GREEN = 0xFF7FFF7F;

    /** The alpha the sprite texture's top band is painted at. */
    private static final int MARKED_ALPHA = 3;

    /** Every channel at half, which eight bits carry as 128 parts in 255. */
    private static final int GREY = 0xFF808080;

    /** The top of the sprite geometry's body, which its spark sits on. */
    private static final double BODY_TOP = 8 / 16.0;

    /** What `tp:tailor`'s base and outfit are painted in. */
    private static final int TAILOR_BASE = 0xFF2846C8;
    private static final int TAILOR_OUTFIT = 0xFFC82828;

    /** `tp:dyer`'s red and green as grey, and its controller's colour with the alpha left out. */
    private static final int DYER_RED = 0xFFC8C8C8;
    private static final int DYER_GREEN = 0xFF646464;
    private static final int DYER_COLOUR = 0xFF80FF40;

    /** What `tp:charger`'s three textures compose into, and its controller's colour without its alpha. */
    private static final int CHARGER_MARKS = 0xFFFAFAFA;
    private static final int CHARGER_HALF_MARKED = 0xFF91A0E1;
    private static final int CHARGER_ARMOUR = 0xFF966432;
    private static final int CHARGER_DYE = 0xFFFF8080;

    /** The vertex colour that keeps an inverted mask's texels up to 127. */
    private static final int WANE_KEPT = 0xAFFFFFFF;

    private static final int NO_OVERLAY = OverlayTexture.NO_OVERLAY;
    private static final int HURT_RED = OverlayTexture.pack(OverlayTexture.u(0f), OverlayTexture.v(true));

    private static final int PATIENCE = 100;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            prism(context, world);
            newestDefinition(context, world);
            dimmedLight(context, world);
            hurtRed(context, world);
            hurtColour(context, world);
            faintTexels(context, world);
            colourMask(context, world);
            maskedTextures(context, world);
            maskedMarkers(context, world);
            channelTint(context, world);
            colouredThirdTexture(context, world);
            depthMask(context, world);
            vanillaSignTexture(context, world);
            boneMaterials(context, world);
            hiddenParent(context, world);
        }
    }

    /**
     * A bone `part_visibility` hides keeps drawing the children a later rule shows.
     *
     * `tp:wick` draws the sprite geometry under `{"*": false}, {"spark": true}`, the way Mojang's
     * creaking draws its head under a hidden `upperBody`. The spark hangs off the hidden body, so the
     * pass has to carry the spark's box over the body's top and nothing of the body under it.
     */
    private static void hiddenParent(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:wick ~ ~ ~-5 {NoAI:1b}");
        AddonEntity wick = Entities.waitForClient(context, "tp:wick");
        Submitted frame = Frames.waitFor(context, wick, drawn -> !drawn.geometry().isEmpty(),
            "tp:wick shows its spark under a hidden body, and nothing was drawn for it.");
        Submitted.Geometry spark = frame.geometry().get(0);
        Assert.that(!spark.vertices().isEmpty() && everyVertex(spark, vertex -> vertex.y() >= BODY_TOP - TOLERANCE),
            "tp:wick should draw its spark alone, over " + BODY_TOP + ", and reached " + spark.box() + ".");
    }

    /**
     * A hurt `tp:sprite` is drawn red for as long as the hit lasts and plain once it is over.
     *
     * Neither of its controllers states an `is_hurt_color`, so the red is the one every Bedrock entity
     * flashes, which Java's entity shaders draw from the overlay a vertex carries.
     */
    private static void hurtRed(ClientGameTestContext context, TestSingleplayerContext world) {
        Entities.discardAll(context, world.getServer(), "tp:sprite");
        world.getServer().runCommand("summon tp:sprite ~3 ~ ~-3 {NoAI:1b}");
        AddonEntity sprite = Entities.waitForClient(context, "tp:sprite");
        Submitted whole = Frames.waitFor(context, sprite, frame -> !frame.geometry().isEmpty(),
            "tp:sprite has a client definition and nothing was drawn for it.");
        Assert.that(overlays(whole, NO_OVERLAY), "an unhurt tp:sprite was drawn with the overlay "
            + overlayOf(whole) + " where none was expected.");

        world.getServer().runCommand("damage @e[type=tp:sprite,limit=1] 1");
        Frames.waitFor(context, sprite, frame -> overlays(frame, HURT_RED),
            last -> "tp:sprite was hurt and was drawn with the overlay " + overlayOf(last) + " rather than Java's red, "
                + HURT_RED + ".");
        for (int tick = 0; tick < PATIENCE; tick++) {
            Hurt seen = context.computeOnClient(client -> new Hurt(sprite.hurtTime, Submitted.entity(sprite)));
            int wanted = seen.hurtTime() > 0 ? HURT_RED : NO_OVERLAY;
            Assert.that(overlays(seen.frame(), wanted), "tp:sprite with " + seen.hurtTime() + " ticks of its hit"
                + " left was drawn with the overlay " + overlayOf(seen.frame()) + " where " + wanted
                + " was expected.");
            if (seen.hurtTime() == 0) return;
            context.waitTick();
        }
        throw new AssertionError("tp:sprite's hit never ran out.");
    }

    /**
     * A hurt `tp:prism` takes its controller's `is_hurt_color` instead of the red: green laid over its
     * white at half, and no overlay, for as long as the hit lasts.
     */
    private static void hurtColour(ClientGameTestContext context, TestSingleplayerContext world) {
        Entities.discardAll(context, world.getServer(), "tp:prism");
        world.getServer().runCommand("summon tp:prism ~-3 ~ ~-3 {NoAI:1b}");
        AddonEntity prism = Entities.waitForClient(context, "tp:prism");
        Frames.waitFor(context, prism, frame -> !frame.geometry().isEmpty() && colours(frame.geometry().get(0), WHITE),
            last -> "an unhurt tp:prism was drawn in " + colourOf(last) + " rather than white.");

        world.getServer().runCommand("damage @e[type=tp:prism,limit=1] 1");
        Submitted hurt = Frames.waitFor(context, prism, frame -> colours(frame.geometry().get(0), HURT_GREEN),
            last -> "tp:prism's is_hurt_color lays green over it at half while it is hurt, which is "
                + Integer.toHexString(HURT_GREEN) + ", and it was drawn in " + colourOf(last) + ".");
        Assert.that(overlays(hurt, NO_OVERLAY), "tp:prism states an is_hurt_color, which replaces the red,"
            + " and it was drawn with the overlay " + overlayOf(hurt) + ".");
        Frames.waitFor(context, prism, frame -> prism.hurtTime == 0 && colours(frame.geometry().get(0), WHITE),
            last -> "tp:prism's hit ran out and it was drawn in " + colourOf(last) + " rather than white again.");
    }

    private record Hurt(int hurtTime, Submitted frame) {
    }

    private static boolean overlays(Submitted frame, int overlay) {
        return !frame.geometry().isEmpty() && frame.geometry().stream()
            .allMatch(piece -> everyVertex(piece, vertex -> vertex.overlay() == overlay));
    }

    private static String colourOf(Submitted frame) {
        return frame.geometry().isEmpty() || frame.geometry().get(0).vertices().isEmpty() ? "nothing"
            : Integer.toHexString(frame.geometry().get(0).vertices().get(0).colour());
    }

    private static String overlayOf(Submitted frame) {
        return frame.geometry().isEmpty() || frame.geometry().get(0).vertices().isEmpty() ? "nothing"
            : String.valueOf(frame.geometry().get(0).vertices().get(0).overlay());
    }

    private static void prism(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:prism ~ ~ ~3 {NoAI:1b}");
        AddonEntity prism = Entities.waitForClient(context, "tp:prism");

        Identifier plain = context.computeOnClient(client -> PackTextures.of("tp:prism", "textures/entity/prism"));
        Identifier dyed = context.computeOnClient(client ->
            PackTextures.of("tp:prism", "textures/entity/prism_dyed"));
        Identifier glow = context.computeOnClient(client ->
            PackTextures.glowOf("tp:prism", "textures/entity/prism"));
        Assert.that(glow != null, "textures/entity/prism has a texture set whose emissive channel glows,"
            + " and no glowing layer was split off it.");

        Submitted first = Frames.waitFor(context, prism, frame -> !frame.geometry().isEmpty(),
            "tp:prism has a client definition and nothing was drawn for it.");
        Assert.that(first.geometry().size() == 2, "tp:prism draws one pass and its glowing layer, and "
            + first.geometry().size() + " pieces of geometry were submitted.");
        Submitted.Geometry body = first.geometry().get(0);
        Assert.that(body.renderType() == PlatformRender.renderType(plain, false, false, false),
            "tp:prism's variant 0 picks Texture.plain under entity_alphatest_change_color, and its pass was drawn with "
                + body.renderType() + ".");
        Assert.near(reach(body), ROUND_REACH, TOLERANCE, "the reach of tp:prism's core as Geometry.round");
        Assert.near(body.box().maxY, MARK_TOP, TOLERANCE, "the top of tp:prism with its mark bone drawn");
        Assert.that(everyVertex(body, vertex -> vertex.v() < 0.5f),
            "tp:prism's variant 0 slides its texture by nothing at half its height, and a vertex reached"
                + " the lower half of the sheet.");
        Assert.that(colours(body, WHITE), "tp:prism's colour is white while its variant is 0.");
        Submitted.Geometry lit = first.geometry().get(1);
        Assert.that(lit.renderType() == PlatformRender.renderType(glow, false, false, true),
            "tp:prism's glowing layer was drawn with " + lit.renderType() + " instead of lit and blended.");

        world.getServer().runCommand("bedrock event entity @e[type=tp:prism] tp:prism_square");
        Frames.waitFor(context, prism, frame -> Math.abs(reach(frame.geometry().get(0)) - SQUARE_REACH) < TOLERANCE,
            "tp:prism's tp:facet property was set to square and its controller never picked Geometry.square.");

        world.getServer().runCommand("bedrock event entity @e[type=tp:prism] tp:prism_dye");
        Submitted dyedFrame = Frames.waitFor(context, prism,
            frame -> frame.geometry().get(0).renderType() == PlatformRender.renderType(dyed, false, false, false),
            "tp:prism's variant became 1 and its controller never picked Texture.dyed out of Array.skins.");
        Submitted.Geometry dyedBody = dyedFrame.geometry().get(0);
        Assert.that(everyVertex(dyedBody, vertex -> vertex.v() >= 0.5f),
            "tp:prism's variant 1 slides its texture by half a sheet, and a vertex stayed in the upper half.");
        Assert.that(colours(dyedBody, DYED), "tp:prism's variant 1 halves its red, and it was drawn in "
            + Integer.toHexString(dyedBody.vertices().get(0).colour()) + ".");
        Assert.that(dyedFrame.geometry().size() == 1,
            "textures/entity/prism_dyed has no texture set, and a glowing layer was still drawn over it.");

        world.getServer().runCommand("bedrock event entity @e[type=tp:prism] tp:prism_mark");
        Submitted marked = Frames.waitFor(context, prism,
            frame -> Math.abs(frame.geometry().get(0).box().maxY - CORE_TOP) < TOLERANCE,
            "tp:prism's mark variant became 1 and its part_visibility never hid the mark bone.");
        Assert.that(colours(marked.geometry().get(0), DYED_AND_MARKED),
            "tp:prism's overlay_color lays blue over it at half while its mark variant is 1, and it was drawn in "
                + Integer.toHexString(marked.geometry().get(0).vertices().get(0).colour()) + ".");

        world.getServer().runCommand("bedrock event entity @e[type=tp:prism] tp:prism_glaze");
        Submitted glazed = Frames.waitFor(context, prism,
            frame -> frame.geometry().get(0).renderType() == PlatformRender.renderType(dyed, true, false, false),
            "tp:prism's tp:prism_glassy group picks Material.glass, entity_alphablend, and its pass was never"
                + " drawn blended.");
        Assert.that(colours(glazed.geometry().get(0), MARKED),
            "entity_alphablend reads no controller color and every material reads the overlay, so tp:prism"
                + " glazed is the mark's blue over white at half, and it was drawn in "
                + Integer.toHexString(glazed.geometry().get(0).vertices().get(0).colour()) + ".");

        world.getServer().runCommand("data merge entity @e[type=tp:prism,limit=1] {Fire:400s}");
        Frames.waitFor(context, prism, frame -> colours(frame.geometry().get(0), ON_FIRE),
            "tp:prism was set on fire and its on_fire_color never painted it red.");

        world.getServer().runCommand("bedrock event entity @e[type=tp:prism] tp:prism_shrink");
        Frames.waitFor(context, prism, frame -> Math.abs(reach(frame.geometry().get(0)) - YOUNG_REACH) < TOLERANCE,
            "tp:prism was made young and its controller never picked Geometry.young off q.is_baby.");
    }

    /**
     * `tp:sprite` is described twice, and the definition for the newer engine is the one drawn.
     *
     * The older one names a geometry the pack has not got and no cap, so drawing it would leave one
     * pass of nothing; the newer one draws the young body and a cap over it, tinted by a layer.
     */
    private static void newestDefinition(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:sprite ~3 ~ ~3 {NoAI:1b}");
        AddonEntity sprite = Entities.waitForClient(context, "tp:sprite");
        String engine = context.computeOnClient(client ->
            AddonClientAssets.of("tp:sprite").definition().minEngineVersion().toString());
        Assert.that(engine.startsWith("1.16"), "tp:sprite is described for 1.8.0 and for 1.16.0 in a pack"
            + " written for 1.20.0, and the definition kept was the one for " + engine + ".");

        Submitted frame = Frames.waitFor(context, sprite, drawn -> drawn.geometry().size() == 3,
            "tp:sprite's 1.16.0 definition draws its body, its cap and the cap's tint layer, and three passes"
                + " were never submitted.");
        Assert.that(frame.box() != null, "tp:sprite's two passes carried no vertices.");
    }

    /**
     * `tp:ember`'s controller multiplies the light reaching it by 0.35, on both channels.
     *
     * The world is lit by the sky, so the light around the ember is not nothing and the vertices have
     * to carry a little over a third of it.
     */
    private static void dimmedLight(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:ember ~-3 ~ ~3 {NoAI:1b}");
        AddonEntity ember = Entities.waitForClient(context, "tp:ember");
        Submitted frame = Frames.waitFor(context, ember, drawn -> !drawn.geometry().isEmpty() && drawn.light() != 0,
            "tp:ember stands under the sky and was never drawn with any light around it.");

        int around = frame.light();
        int dimmed = dim(around >>> 16) << 16 | dim(around & 0xFFFF);
        Assert.that(dimmed != around, "the light around tp:ember is " + Integer.toHexString(around)
            + ", which a multiplier of 0.35 does not change, so it says nothing.");
        int drawn = frame.geometry().get(0).vertices().get(0).light();
        Assert.that(drawn == dimmed, "tp:ember stands in light " + Integer.toHexString(around)
            + " and its controller's light_color_multiplier of 0.35 asks for " + Integer.toHexString(dimmed)
            + ", and it was drawn in " + Integer.toHexString(drawn) + ".");
    }

    /**
     * A texel the pack left nearly clear is drawn by a material that reads alpha as a tint and
     * dropped by one that only tests it.
     *
     * `tp:sprite` and `tp:shade` draw the same texture, whose top four rows are written at an alpha
     * of three. The sprite's `entity_alphatest` drops everything under half, so its pass has to bind
     * a texture in which that texel is clear. The shade's `entity_alphatest_change_color` reads the
     * alpha as how much to tint and drops only what is fully clear, so its pass has to bind one in
     * which the texel is whole.
     */
    private static void faintTexels(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:sprite ~-3 ~ ~-3 {NoAI:1b}");
        world.getServer().runCommand("summon tp:shade ~ ~1 ~-3");
        AddonEntity sprite = Entities.waitForClient(context, "tp:sprite");
        AddonEntity shade = Entities.waitForClient(context, "tp:shade");

        int tested = context.computeOnClient(client ->
            PackTextures.alphaAt(ScriptClock.of(sprite).passes().get(0).texture(), 0, 0));
        Assert.that(tested == 0, "tp:sprite draws with entity_alphatest, which drops a texel at an alpha of three,"
            + " and its pass bound a texture holding that texel at " + tested + ".");
        int tinted = context.computeOnClient(client ->
            PackTextures.alphaAt(ScriptClock.of(shade).passes().get(0).texture(), 0, 0));
        Assert.that(tinted == 0xFF, "tp:shade draws with entity_alphatest_change_color, which keeps a texel at an"
            + " alpha of three, and its pass bound a texture holding that texel at " + tinted + ".");
    }

    /**
     * A colour mask tints each texel by its own alpha, and a material removing `USE_OVERLAY` takes no
     * overlay.
     *
     * Bedrock's colour mask draws a texel as `mix(rgb, rgb * color, alpha)`, so the sprite texture's
     * band written at an alpha of three takes three parts in 255 of the shade's colour where its body
     * takes all of it. One vertex colour cannot say that, so the pass is drawn untinted and the tint
     * is laid over it in a blended pass binding the texture as painted, whose alpha is the weight.
     * The shade's second controller draws `tp_unlaid`, `entity_alphatest` with `USE_OVERLAY` removed,
     * under the same blue overlay, which that pass has to leave out along with the red of a hit.
     */
    private static void colourMask(ClientGameTestContext context, TestSingleplayerContext world) {
        AddonEntity shade = Entities.waitForClient(context, "tp:shade");
        List<AddonModels.Pass> passes = context.computeOnClient(client -> ScriptClock.of(shade).passes());
        Assert.that(passes.size() == 3, "tp:shade draws a colour masked pass, the layer tinting it and an unlaid"
            + " pass, and resolved " + passes.size() + " passes.");
        int painted = context.computeOnClient(client -> PackTextures.alphaAt(passes.get(1).texture(), 0, 0));
        Assert.that(painted == MARKED_ALPHA, "the tint layer weighs each texel by the alpha the pack painted, three"
            + " in the sprite's top band, and its texture holds " + painted + " there.");

        Submitted frame = Frames.waitFor(context, shade, drawn -> drawn.geometry().size() == 3,
            last -> "tp:shade's three passes were never submitted; " + last.geometry().size() + " were.");
        Submitted.Geometry base = frame.geometry().get(0);
        Submitted.Geometry layer = frame.geometry().get(1);
        Submitted.Geometry unlaid = frame.geometry().get(2);
        Assert.that(colours(base, MARKED), "tp:shade's colour masked pass is drawn untinted under its blue"
            + " overlay, and was drawn in " + Integer.toHexString(base.vertices().get(0).colour()) + ".");
        Assert.that(layer.renderType() == PlatformRender.renderType(passes.get(1).texture(), true, false, false),
            "tp:shade's tint layer is blended over the pass, and was drawn with " + layer.renderType() + ".");
        Assert.that(colours(layer, DYED_AND_MARKED), "tp:shade's tint layer carries its colour under the"
            + " overlay, and was drawn in " + Integer.toHexString(layer.vertices().get(0).colour()) + ".");
        Assert.that(colours(unlaid, WHITE), "tp_unlaid removes USE_OVERLAY, and tp:shade's pass under it took"
            + " its overlay_color: " + Integer.toHexString(unlaid.vertices().get(0).colour()) + ".");

        world.getServer().runCommand("damage @e[type=tp:shade,limit=1] 1");
        Submitted hurt = Frames.waitFor(context, shade, drawn -> drawn.geometry().size() == 3
                && everyVertex(drawn.geometry().get(0), vertex -> vertex.overlay() == HURT_RED),
            "tp:shade was hurt and its colour masked pass never flashed red.");
        Assert.that(everyVertex(hurt.geometry().get(1), vertex -> vertex.overlay() == HURT_RED),
            "tp:shade was hurt and its tint layer did not flash red with the pass under it.");
        Assert.that(everyVertex(hurt.geometry().get(2), vertex -> vertex.overlay() == NO_OVERLAY),
            "tp_unlaid removes USE_OVERLAY, and tp:shade's pass under it flashed red when hurt.");
    }

    /**
     * A material defining `MASKED_MULTITEXTURE` draws its pass's second texture over its first, the
     * second's clear but coloured texels showing the first through.
     *
     * `tp:tailor` draws the same two textures through `tp_tailored`, a material of the pack's own
     * that defines it, through the game's `villager_v2_masked`, and through `entity_alphatest`, which
     * defines nothing of the kind and so binds the first texture alone; its fourth controller draws
     * one pass of each kind. The base is blue all over and the outfit's four bands of sixteen columns
     * are an opaque red, a clear white, a clear black and a faint green, which a masked pass draws as
     * red, blue, nothing and blue.
     */
    private static void maskedTextures(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:tailor ~3 ~ ~-3");
        AddonEntity tailor = Entities.waitForClient(context, "tp:tailor");

        List<List<String>> drawn = context.computeOnClient(client -> ScriptClock.of(tailor).passes().stream()
            .map(pass -> IntStream.of(8, 24, 40, 56)
                .mapToObj(x -> texel(PackTextures.colourAt(pass.texture(), x, 8))).toList())
            .toList());
        List<String> masked = List.of(texel(TAILOR_OUTFIT), texel(TAILOR_BASE), texel(0), texel(TAILOR_BASE));
        List<String> plain = Collections.nCopies(4, texel(TAILOR_BASE));
        Assert.that(drawn.equals(List.of(masked, masked, plain, plain, masked)), "tp:tailor's five passes should"
            + " draw the outfit's bands as " + masked + " or as " + plain + ", and drew " + drawn + ".");
    }

    /**
     * A masked multitexture pass mixes its two textures as the pack painted them and then tests the
     * alpha of the mix, which drops a texel a pack marked at an alpha of one in both.
     *
     * `tp:apprentice` draws `tp:tailor`'s two masked controllers over textures holding only clear and
     * opaque texels besides a red marker at an alpha of one in the last texel of each. Java's cutout
     * would keep a texel that faint, so the conversion writes each texture with the marker opaque; a
     * mix of those forms draws a red square where Bedrock draws nothing.
     */
    private static void maskedMarkers(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:apprentice ~-3 ~ ~-3");
        AddonEntity apprentice = Entities.waitForClient(context, "tp:apprentice");

        List<List<String>> drawn = context.computeOnClient(client -> ScriptClock.of(apprentice).passes().stream()
            .map(pass -> List.of(texel(PackTextures.colourAt(pass.texture(), 8, 8)),
                texel(PackTextures.colourAt(pass.texture(), 24, 8)),
                texel(PackTextures.colourAt(pass.texture(), 63, 63))))
            .toList());
        List<String> masked = List.of(texel(TAILOR_OUTFIT), texel(TAILOR_BASE), texel(0));
        Assert.that(drawn.equals(List.of(masked, masked)), "tp:apprentice's two masked passes should draw the"
            + " outfit, the base and the dropped marker as " + masked + ", and drew " + drawn + ".");
    }

    /**
     * A `MULTI_COLOR_TINT` material tints a texel with no green by its red and the controller's
     * `color`, and any other texel by its green.
     *
     * `tp:dyer` draws `entity_alphatest_multicolor_tint` over four bands: red alone, green alone,
     * both, and red at an alpha of three. The first pass has to bind the red texels as grey and be
     * drawn in the controller's colour, its alpha left out; the second has to bind the green ones as
     * grey and be drawn white. The shader drops only a fully clear texel, so the faint band is whole.
     */
    private static void channelTint(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:dyer ~ ~ ~-6");
        AddonEntity dyer = Entities.waitForClient(context, "tp:dyer");

        List<List<String>> drawn = context.computeOnClient(client -> ScriptClock.of(dyer).passes().stream()
            .map(pass -> IntStream.of(8, 24, 40, 56)
                .mapToObj(x -> texel(PackTextures.colourAt(pass.texture(), x, 8))).toList())
            .toList());
        List<String> red = List.of(texel(DYER_RED), texel(0), texel(0), texel(DYER_RED));
        List<String> green = List.of(texel(0), texel(DYER_GREEN), texel(DYER_GREEN), texel(0));
        Assert.that(drawn.equals(List.of(red, green)), "tp:dyer's two passes should bind its red texels as "
            + red + " and its green ones as " + green + ", and bound " + drawn + ".");

        Submitted frame = Frames.waitFor(context, dyer, submitted -> submitted.geometry().size() == 2,
            last -> "tp:dyer's two passes were never submitted; " + last.geometry().size() + " were.");
        Assert.that(colours(frame.geometry().get(0), DYER_COLOUR), "tp:dyer's red texels take its controller's"
            + " colour without its alpha, and were drawn in "
            + Integer.toHexString(frame.geometry().get(0).vertices().get(0).colour()) + ".");
        Assert.that(colours(frame.geometry().get(1), WHITE), "tp:dyer's green texels take no controller colour,"
            + " and were drawn in " + Integer.toHexString(frame.geometry().get(1).vertices().get(0).colour()) + ".");
    }

    /**
     * A `COLOR_SECOND_TEXTURE` material lays its second texture over its first and draws its third
     * over both, tinted by the controller's `color` by the third's own alpha.
     *
     * `tp:charger` draws the game's `horse_leather_armor` over a coat, markings and armour. The first
     * pass binds the three composed untinted: the markings opaque, then laid over the coat at half,
     * then the armour wherever it holds any alpha, then nothing where the coat is under half and the
     * markings are clear, then the markings again where they are opaque over that faint coat. The
     * second pass lays the armour over it, blended by the armour's alpha, in the controller's colour
     * with its alpha left out.
     */
    private static void colouredThirdTexture(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:charger ~6 ~ ~");
        AddonEntity charger = Entities.waitForClient(context, "tp:charger");

        List<List<String>> drawn = context.computeOnClient(client -> ScriptClock.of(charger).passes().stream()
            .map(pass -> IntStream.of(8, 24, 36, 44, 52, 60)
                .mapToObj(x -> texel(PackTextures.colourAt(pass.texture(), x, 8))).toList())
            .toList());
        List<String> composed = Stream.of(CHARGER_MARKS, CHARGER_HALF_MARKED, CHARGER_ARMOUR, CHARGER_ARMOUR, 0,
            CHARGER_MARKS).map(RenderControllerClientGameTest::texel).toList();
        List<String> weights = Stream.of(0, 0, CHARGER_ARMOUR, 0x80966432, 0, 0)
            .map(RenderControllerClientGameTest::texel).toList();
        Assert.that(drawn.equals(List.of(composed, weights)), "tp:charger's two passes should bind " + composed
            + " and " + weights + ", and bound " + drawn + ".");

        List<AddonModels.Pass> passes = context.computeOnClient(client -> ScriptClock.of(charger).passes());
        Submitted frame = Frames.waitFor(context, charger, submitted -> submitted.geometry().size() == 2,
            last -> "tp:charger's two passes were never submitted; " + last.geometry().size() + " were.");
        Assert.that(colours(frame.geometry().get(0), WHITE), "tp:charger's composed pass is untinted, and was"
            + " drawn in " + Integer.toHexString(frame.geometry().get(0).vertices().get(0).colour()) + ".");
        Assert.that(frame.geometry().get(1).renderType() == PlatformRender.renderType(passes.get(1).texture(), true,
            false, false), "tp:charger's armour is blended over the pass, and was drawn with "
            + frame.geometry().get(1).renderType() + ".");
        Assert.that(colours(frame.geometry().get(1), CHARGER_DYE), "tp:charger's armour takes its controller's"
            + " colour without its alpha, and was drawn in "
            + Integer.toHexString(frame.geometry().get(1).vertices().get(0).colour()) + ".");
    }

    /**
     * With no shader pack a mask pass masks the later pass that tests for equal depth, which then
     * draws only where the mask kept a texel, and draws no colour of its own.
     *
     * `tp:wane` draws the game's ender dragon dissolve: `entity_dissolve_layer0` over a mask whose
     * bands are opaque, at 128, at 127 and clear, under an overlay of alpha 1.6, and then
     * `entity_dissolve_layer1` over its skin. The mask keeps a texel whose alpha times the overlay's
     * is at least half, so the skin is drawn over the first three bands. Java draws that as one pass
     * dissolved by the mask with its alpha inverted, which keeps a texel where that alpha is no more
     * than the vertex colour's: 175.
     */
    private static void depthMask(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:wane ~-6 ~ ~");
        AddonEntity wane = Entities.waitForClient(context, "tp:wane");

        List<AddonModels.Pass> passes = context.computeOnClient(client -> ScriptClock.of(wane).passes());
        Assert.that(passes.size() == 1 && passes.get(0).mask() != null, "tp:wane's mask pass should fold into"
            + " the pass after it, and resolved " + passes.size() + " passes.");
        AddonModels.Pass drawn = passes.get(0);
        List<Integer> mask = context.computeOnClient(client -> IntStream.of(8, 24, 40, 56)
            .mapToObj(x -> PackTextures.alphaAt(drawn.mask().texture(), x, 8)).toList());
        Assert.that(mask.equals(List.of(0, 127, 128, 255)), "tp:wane's mask is bound with its alpha inverted,"
            + " and holds " + mask + ".");
        int skin = context.computeOnClient(client -> PackTextures.colourAt(drawn.texture(), 24, 8));
        Assert.that(skin == TAILOR_BASE, "tp:wane's dissolved pass draws its skin, and bound " + drawn.texture()
            + ".");

        Submitted frame = Frames.waitFor(context, wane, submitted -> submitted.geometry().size() == 1,
            last -> "tp:wane's one pass was never submitted alone; " + last.geometry().size() + " were.");
        Submitted.Geometry dissolved = frame.geometry().get(0);
        Assert.that(dissolved.renderType() == PlatformRender.dissolvingRenderType(drawn.texture(),
            drawn.mask().texture()),
            "tp:wane's pass is drawn with Java's dissolve, and was drawn with " + dissolved.renderType() + ".");
        Assert.that(colours(dissolved, WANE_KEPT), "tp:wane's pass keeps the mask's texels from half up, and was"
            + " drawn in " + Integer.toHexString(dissolved.vertices().get(0).colour()) + ".");
    }

    /**
     * A controller's `materials` list gives each bone the material of the last entry naming it, and
     * each material draws its own bones in a pass of its own.
     *
     * `tp:tailor`'s fourth controller draws every bone with `entity_alphatest_change_color` and the
     * bones matching `*ARK` with `villager_v2_masked`, under a grey `color`. The sprite geometry's spark
     * is the one bone the second entry reaches, a star at the front and the capitals notwithstanding,
     * so the colour masked pass draws the body, up to half a block, and the masked one draws the spark
     * sitting on top of it. Bedrock's masked multitexture shader reads no controller colour, so only
     * the colour masked pass is grey. The third controller states the same grey under plain
     * `entity_alphatest`, which reads no controller colour either.
     */
    private static void boneMaterials(ClientGameTestContext context, TestSingleplayerContext world) {
        AddonEntity tailor = Entities.waitForClient(context, "tp:tailor");
        Submitted frame = Frames.waitFor(context, tailor, drawn -> drawn.geometry().size() == 5,
            last -> "tp:tailor's four controllers draw five passes, the last one split by bone, and "
                + last.geometry().size() + " were submitted.");
        Submitted.Geometry body = frame.geometry().get(3);
        Submitted.Geometry spark = frame.geometry().get(4);
        Assert.that(!body.vertices().isEmpty() && everyVertex(body, vertex -> vertex.y() <= BODY_TOP + TOLERANCE),
            "tp:tailor's plain pass should draw the body alone, under " + BODY_TOP + ", and reached " + body.box()
                + ".");
        Assert.that(!spark.vertices().isEmpty() && everyVertex(spark, vertex -> vertex.y() >= BODY_TOP - TOLERANCE),
            "tp:tailor's masked pass should draw the spark alone, over " + BODY_TOP + ", and reached " + spark.box()
                + ".");
        Submitted.Geometry plain = frame.geometry().get(2);
        Assert.that(colours(plain, WHITE), "tp:tailor's entity_alphatest pass takes no controller colour, and was"
            + " drawn in " + Integer.toHexString(plain.vertices().get(0).colour()) + ".");
        Assert.that(colours(body, GREY), "tp:tailor's colour masked pass takes its controller's grey, and was drawn in "
            + Integer.toHexString(body.vertices().get(0).colour()) + ".");
        Assert.that(colours(spark, WHITE), "tp:tailor's masked pass takes no controller colour, and was drawn in "
            + Integer.toHexString(spark.vertices().get(0).colour()) + ".");
    }

    /**
     * `tp:placard` names `textures/entity/sign_spruce`, which the pack does not ship, so the pass
     * binds the game's own spruce sign texture rather than the white placeholder.
     *
     * From 26.2 Java ships only the 32 by 32 sign block texture, so the texture bound has to carry
     * that texture's board front and post in Bedrock's 64 by 32 layout: the front at 2, 2 and the
     * post's south side at 2, 16, where the block texture has them at 0, 2 and 28, 0.
     */
    private static void vanillaSignTexture(ClientGameTestContext context, TestSingleplayerContext world) {
        world.getServer().runCommand("summon tp:placard ~3 ~ ~-3");
        AddonEntity placard = Entities.waitForClient(context, "tp:placard");
        Identifier bound = context.computeOnClient(client -> ScriptClock.of(placard).passes().get(0).texture());
        Assert.that(bound.getPath().contains("spruce") && bound.getPath().contains("sign"),
            "tp:placard names a vanilla sign texture and was drawn with " + bound + ".");
        //? if >=26.2 {
        Identifier block = Platform.id("minecraft", "textures/block/spruce_sign.png");
        Stream<SignTexel> front = IntStream.range(0, 24 * 12)
            .mapToObj(index -> new SignTexel(2 + index % 24, 2 + index / 24, index % 24, 2 + index / 24));
        Stream<SignTexel> post = IntStream.range(0, 2 * 14)
            .mapToObj(index -> new SignTexel(2 + index % 2, 16 + index / 2, 28 + index % 2, index / 2));
        List<String> moved = context.computeOnClient(client -> Stream.concat(front, post)
            .filter(texel -> PackTextures.colourAt(bound, texel.x(), texel.y())
                != PackTextures.colourAt(block, texel.blockX(), texel.blockY()))
            .map(texel -> texel.x() + "," + texel.y())
            .toList());
        Assert.that(moved.isEmpty(), "tp:placard's sign texture " + bound + " differs from " + block
            + " at the Bedrock texels " + moved + ".");
        //?}
    }

    private record SignTexel(int x, int y, int blockX, int blockY) {
    }

    /** A texel as a reader compares it: its colour, or `clear` where nothing of it is drawn. */
    private static String texel(int argb) {
        return argb >>> 24 == 0 ? "clear" : Integer.toHexString(argb);
    }

    private static int dim(int channel) {
        return Math.min(0xF0, Math.round(channel * 0.35f));
    }

    /** How far the geometry reaches from the vertical line through the entity's feet. */
    private static double reach(Submitted.Geometry geometry) {
        return geometry.vertices().stream()
            .mapToDouble(vertex -> Math.sqrt(vertex.x() * vertex.x() + vertex.z() * vertex.z()))
            .max().orElse(0);
    }

    private static boolean colours(Submitted.Geometry geometry, int colour) {
        return everyVertex(geometry, vertex -> vertex.colour() == colour);
    }

    private static boolean everyVertex(Submitted.Geometry geometry, Predicate<Submitted.Vertex> holds) {
        return !geometry.vertices().isEmpty() && geometry.vertices().stream().allMatch(holds);
    }
}
