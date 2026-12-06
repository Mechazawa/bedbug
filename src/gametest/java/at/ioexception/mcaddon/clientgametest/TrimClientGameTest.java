package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Submitted;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
//? if >=26.3 {
/*import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.resources.metadata.texture.PaletteMetadataSection;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
*///?} else {
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
//?}
import net.minecraft.world.entity.LivingEntity;

import java.util.List;
//? if >=26.3 {
/*import java.io.IOException;
import java.io.InputStream;
*///?}

/**
 * A trim texture a pack ships repaints the game's trim of that name.
 *
 * The test pack's resource pack ships `textures/trims/coast.png`, which paints four by four texels
 * of the helmet's front, where the game's own coast leaves the head clear, and leaves clear the
 * band across the head the game's own draws. An armour stand wears a diamond helmet trimmed with
 * coast in iron, and the frames it is drawn in have to draw it over the coast and iron trim sprite,
 * holding the pack's texels rather than the game's. From 26.3 a trim is a pattern texture coloured
 * through the palette its metadata names, drawn from a palette texture's slot, so the frames have to
 * draw the slot made of the coast pattern in iron's palette, and the pattern the game reads has to be
 * the pack's, naming the base palette.
 */
public final class TrimClientGameTest implements FabricClientGameTest {
    private static final String SPRITE = "minecraft:trims/entity/humanoid/coast_iron";
    private static final int WATCHED_TICKS = 5;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Worlds.waitForChunks(world);
            Stage.build(context, world, "creative");
            world.getServer().runCommand("summon minecraft:armor_stand 0.5 " + (Stage.FLOOR + 1) + " 3.5"
                + " {Rotation:[180f,0f],equipment:{head:{id:\"minecraft:diamond_helmet\",count:1,components:"
                + "{\"minecraft:trim\":{pattern:\"minecraft:coast\",material:\"minecraft:iron\"}}}}}");
            LivingEntity stand = Entities.waitForClientLiving(context, "minecraft:armor_stand");

            context.runOnClient(client -> Submitted.watch(stand));
            for (int tick = 0; tick < WATCHED_TICKS; tick++) context.waitTick();
            List<Object> mappings = context.computeOnClient(client -> Submitted.watched(stand).mappings());
            context.runOnClient(client -> Submitted.unwatch(stand));

            //? if >=26.3 {
            /*Object coast = context.computeOnClient(client -> client.getPalettedTextureManager().getOrPrepare(
                Identifier.withDefaultNamespace("trims/entity/humanoid/coast"),
                client.level.registryAccess().lookupOrThrow(Registries.TRIM_MATERIAL)
                    .getOrThrow(TrimMaterials.IRON).value().paletteId()));
            // A slot of a palette texture is a record; the missing texture's handle is not.
            Assert.that(coast instanceof Record, () -> "The coast pattern in iron's palette is the missing "
                + "texture, " + coast + ", so the game could not read the pack's pattern.");
            Assert.that(mappings.contains(coast), () -> "An armour stand wearing a coast and iron trim was drawn over "
                + mappings + " and never over the coast pattern in iron's palette, " + coast + ".");
            context.runOnClient(client -> {
                Identifier location = Identifier.withDefaultNamespace("textures/trims/entity/humanoid/coast.png");
                Resource pattern = client.getResourceManager().getResource(location)
                    .orElseThrow(() -> new AssertionError("No coast trim pattern at " + location + "."));
                try (InputStream stream = pattern.open(); NativeImage image = NativeImage.read(stream)) {
                    Assert.that(pattern.metadata().getSection(PaletteMetadataSection.TYPE)
                            .filter(palette -> palette.basePalette().getPath().equals("trim_base")).isPresent(),
                        "The pack's coast trim names no base palette, so no trim material colours it.");
                    Assert.that(image.getPixel(9, 12) >>> 24 != 0,
                        "The coast trim is clear on the helmet's front, where the pack's texture paints it.");
                    Assert.that(image.getPixel(20, 9) >>> 24 == 0,
                        "The coast trim draws the band across the head, which the pack's texture leaves clear.");
                } catch (IOException unreadable) {
                    throw new AssertionError("The coast trim could not be read.", unreadable);
                }
            });
            *///?} else {
            List<TextureAtlasSprite> sprites = mappings.stream().filter(TextureAtlasSprite.class::isInstance)
                .map(TextureAtlasSprite.class::cast).toList();
            TextureAtlasSprite coast = sprites.stream()
                .filter(sprite -> sprite.contents().name().toString().equals(SPRITE)).findFirst().orElse(null);
            Assert.that(coast != null, () -> "An armour stand wearing a coast and iron trim was drawn over "
                + sprites.stream().map(sprite -> sprite.contents().name().toString()).distinct().toList()
                + " and never over " + SPRITE + ".");
            Assert.that(!coast.contents().isTransparent(0, 9, 12),
                "The coast trim is clear on the helmet's front, where the pack's texture paints it.");
            Assert.that(coast.contents().isTransparent(0, 20, 9),
                "The coast trim draws the band across the head, which the pack's texture leaves clear.");
            //?}
        }
    }
}
