package at.ioexception.mcaddon.clientgametest;

import at.ioexception.mcaddon.client.render.Submitted;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;

/**
 * A trim texture a pack ships repaints the game's trim of that name.
 *
 * The test pack's resource pack ships `textures/trims/coast.png`, which paints four by four texels
 * of the helmet's front, where the game's own coast leaves the head clear, and leaves clear the
 * band across the head the game's own draws. An armour stand wears a diamond helmet trimmed with
 * coast in iron, and the frames it is drawn in have to draw it over the coast and iron trim sprite,
 * holding the pack's texels rather than the game's.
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
            List<TextureAtlasSprite> sprites = context.computeOnClient(client -> Submitted.watched(stand).sprites());
            context.runOnClient(client -> Submitted.unwatch(stand));

            TextureAtlasSprite coast = sprites.stream()
                .filter(sprite -> sprite.contents().name().toString().equals(SPRITE)).findFirst().orElse(null);
            Assert.that(coast != null, () -> "An armour stand wearing a coast and iron trim was drawn over "
                + sprites.stream().map(sprite -> sprite.contents().name().toString()).distinct().toList()
                + " and never over " + SPRITE + ".");
            Assert.that(!coast.contents().isTransparent(0, 9, 12),
                "The coast trim is clear on the helmet's front, where the pack's texture paints it.");
            Assert.that(coast.contents().isTransparent(0, 20, 9),
                "The coast trim draws the band across the head, which the pack's texture leaves clear.");
        }
    }
}
