package at.ioexception.mcaddon.client.screen;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;

/**
 * What a layer drawn over the heads-up display or a screen may do: fill a rectangle, write a line,
 * draw a mob and stretch a whole texture over a rectangle.
 */
public interface Painter {
    int width();

    int height();

    void fill(int left, int top, int right, int bottom, int argb);

    /** Writes one line with a shadow under it, in the game's own font. */
    void text(String line, int left, int top, int argb);

    /** Writes one line as {@link #text(String, int, int, int)} does, keeping the styles it carries. */
    void text(net.minecraft.util.FormattedCharSequence line, int left, int top, int argb);

    /**
     * Draws a mob standing in a box the way the inventory draws the player, turned to look at a
     * point `lookX` and `lookY` from the middle of the box.
     */
    void entity(LivingEntity entity, int left, int top, int right, int bottom, int size, float lookX,
        float lookY);

    /** Stretches the whole of a texture over a rectangle. */
    void image(Identifier texture, int left, int top, int width, int height);

    /** Draws an item's icon, 16 pixels square, the way a slot draws it. */
    void item(net.minecraft.world.item.ItemStack stack, int left, int top);

    /** Draws a layer of this mod's own over everything the heads-up display draws, every frame. */
    static void drawOverHud(Identifier id, java.util.function.Consumer<Painter> layer) {
        //? if >=26.4 {
        /*net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(id, graphics ->
            layer.accept(of(graphics)));
        *///?} elif >=26 {
        net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry.addLast(id, (graphics, delta) ->
            layer.accept(of(graphics)));
        //?} else {
        /*net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback.EVENT.register((graphics, delta) ->
            layer.accept(of(graphics)));
        *///?}
    }

    /** Something a screen draws among its widgets through a painter. */
    static net.minecraft.client.gui.components.Renderable renderable(
        java.util.function.Consumer<Painter> layer) {
        //? if >=26.4 {
        /*return graphics -> layer.accept(of(graphics));
        *///?} else {
        return (graphics, mouseX, mouseY, delta) -> layer.accept(of(graphics));
        //?}
    }

    //? if >=26 {
    /** Runs a layer against the graphics a widget is handed to draw with. */
    static void paint(net.minecraft.client.gui.GuiGraphicsExtractor graphics,
        java.util.function.Consumer<Painter> layer) {
        layer.accept(of(graphics));
    }

    private static Painter of(net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
        return new Painter() {
            @Override
            public int width() {
                return graphics.guiWidth();
            }

            @Override
            public int height() {
                return graphics.guiHeight();
            }

            @Override
            public void fill(int left, int top, int right, int bottom, int argb) {
                graphics.fill(left, top, right, bottom, argb);
            }

            @Override
            public void text(String line, int left, int top, int argb) {
                graphics.text(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            @Override
            public void text(net.minecraft.util.FormattedCharSequence line, int left, int top, int argb) {
                graphics.text(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            /**
             * 26.4 reads the point looked at from the pointer alone, so the turns the inventory works
             * out from it are worked out here. An add-on entity's render state is no living one, so
             * the turns are put on the entity while its state is made and taken off again after.
             */
            @Override
            public void entity(LivingEntity entity, int left, int top, int right, int bottom, int size,
                float lookX, float lookY) {
                //? if >=26.4 {
                /*float across = (float) Math.atan(-lookX / 40F) * 20F;
                float down = (float) Math.atan(-lookY / 40F) * 20F;
                org.joml.Quaternionf tilt = new org.joml.Quaternionf().rotateX(down * (float) (Math.PI / 180));
                float[] kept = {entity.yBodyRot, entity.yBodyRotO, entity.getYRot(), entity.yRotO, entity.getXRot(),
                    entity.xRotO, entity.yHeadRot, entity.yHeadRotO};
                entity.yBodyRot = entity.yBodyRotO = 180F + across;
                entity.setYRot(180F + 2F * across);
                entity.yRotO = entity.yHeadRot = entity.yHeadRotO = 180F + 2F * across;
                entity.setXRot(-down);
                entity.xRotO = -down;
                net.minecraft.client.renderer.entity.state.EntityRenderState state =
                    net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher()
                        .getRenderer(entity).createRenderState(entity, 1F);
                entity.yBodyRot = kept[0];
                entity.yBodyRotO = kept[1];
                entity.setYRot(kept[2]);
                entity.yRotO = kept[3];
                entity.setXRot(kept[4]);
                entity.xRotO = kept[5];
                entity.yHeadRot = kept[6];
                entity.yHeadRotO = kept[7];
                state.shadowPieces.clear();
                state.outlineColor = 0;
                if (state instanceof net.minecraft.client.renderer.entity.state.LivingEntityRenderState living) {
                    if (living.pose == net.minecraft.world.entity.Pose.FALL_FLYING) living.xRot = 0F;
                    living.boundingBoxHeight /= living.scale;
                    living.scale = 1F;
                }
                graphics.entity(state, size, new org.joml.Vector3f(0F, state.boundingBoxHeight / 2F + 0.0625F, 0F),
                    new org.joml.Quaternionf().rotateZ((float) Math.PI).mul(tilt), tilt, left, top, right, bottom);
                *///?} else {
                net.minecraft.client.gui.screens.inventory.InventoryScreen.extractEntityInInventoryFollowsMouse(
                    graphics, left, top, right, bottom, size, 0.0625F,
                    (left + right) / 2F + lookX, (top + bottom) / 2F + lookY, entity);
                //?}
            }

            @Override
            public void image(Identifier texture, int left, int top, int width, int height) {
                graphics.blit(texture, left, top, left + width, top + height, 0, 1, 0, 1);
            }

            @Override
            public void item(net.minecraft.world.item.ItemStack stack, int left, int top) {
                graphics.item(stack, left, top);
            }
        };
    }
    //?} else {
    /*private static Painter of(net.minecraft.client.gui.GuiGraphics graphics) {
        return new Painter() {
            @Override
            public int width() {
                return graphics.guiWidth();
            }

            @Override
            public int height() {
                return graphics.guiHeight();
            }

            @Override
            public void fill(int left, int top, int right, int bottom, int argb) {
                graphics.fill(left, top, right, bottom, argb);
            }

            @Override
            public void text(String line, int left, int top, int argb) {
                graphics.drawString(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            @Override
            public void text(net.minecraft.util.FormattedCharSequence line, int left, int top, int argb) {
                graphics.drawString(net.minecraft.client.Minecraft.getInstance().font, line, left, top, argb, true);
            }

            @Override
            public void entity(LivingEntity entity, int left, int top, int right, int bottom, int size,
                float lookX, float lookY) {
                //? if >=1.21 {
                net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(
                    graphics, left, top, right, bottom, size, 0.0625F,
                    (left + right) / 2F + lookX, (top + bottom) / 2F + lookY, entity);
                //?} else {
                /^net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventoryFollowsMouse(
                    graphics, (left + right) / 2, bottom, size, -lookX, -lookY, entity);
                ^///?}
            }

            @Override
            public void image(Identifier texture, int left, int top, int width, int height) {
                graphics.blit(texture, left, top, 0, 0, width, height, width, height);
            }

            @Override
            public void item(net.minecraft.world.item.ItemStack stack, int left, int top) {
                graphics.renderItem(stack, left, top);
            }
        };
    }
    *///?}
}
