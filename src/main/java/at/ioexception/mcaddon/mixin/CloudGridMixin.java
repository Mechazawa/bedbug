package at.ioexception.mcaddon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Draws Java's clouds on Bedrock's grid ({@code CloudGrid}) while Bedbug Vibrant draws the world: cells
 * of 16 blocks, rows from z 0, and a drift of 0.02 blocks a tick toward -x, where Java draws cells of 12
 * blocks, its rows 3.96 blocks off and a drift of 0.03. The texture comes round once every 800 ticks a
 * cell of its width. Without the pack Java's own grid stands. Before 26 there is no such class.
 */
@Pseudo
@Mixin(targets = "net.minecraft.client.renderer.CloudRenderer")
public abstract class CloudGridMixin {
    //? if >=26 {
    private static final String ARGUMENTS = "(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V";
    private static final String DRAW_26 = "render" + ARGUMENTS;
    private static final String DRAW_26_3 = "prepare" + ARGUMENTS;

    @org.spongepowered.asm.mixin.Unique
    private boolean mcaddonBedrockGrid;

    @org.spongepowered.asm.mixin.Shadow
    public abstract void markForRebuild();

    @org.spongepowered.asm.mixin.injection.Inject(method = {DRAW_26, DRAW_26_3},
        at = @org.spongepowered.asm.mixin.injection.At("HEAD"))
    private void mcaddon$chooseGrid(org.spongepowered.asm.mixin.injection.callback.CallbackInfo info) {
        boolean bedrock = at.ioexception.mcaddon.client.render.VibrantPack.drawing();
        // The mesh is kept by the cell the camera stands in, which the other grid may number alike.
        if (bedrock != mcaddonBedrockGrid) markForRebuild();
        mcaddonBedrockGrid = bedrock;
    }

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = {DRAW_26, DRAW_26_3},
        constant = @org.spongepowered.asm.mixin.injection.Constant(floatValue = 12.0f))
    private float mcaddon$cellSize(float java) {
        return mcaddonBedrockGrid ? at.ioexception.mcaddon.client.render.CloudGrid.CELL : java;
    }

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = {DRAW_26, DRAW_26_3},
        constant = @org.spongepowered.asm.mixin.injection.Constant(doubleValue = 12.0))
    private double mcaddon$cellBlocks(double java) {
        return mcaddonBedrockGrid ? at.ioexception.mcaddon.client.render.CloudGrid.CELL : java;
    }

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = {DRAW_26, DRAW_26_3},
        constant = @org.spongepowered.asm.mixin.injection.Constant(floatValue = 0.030000001f))
    private float mcaddon$drift(float java) {
        return mcaddonBedrockGrid ? at.ioexception.mcaddon.client.render.CloudGrid.DRIFT_PER_TICK : java;
    }

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = {DRAW_26, DRAW_26_3},
        constant = @org.spongepowered.asm.mixin.injection.Constant(doubleValue = 3.96f))
    private double mcaddon$rowOffset(double java) {
        return mcaddonBedrockGrid ? 0 : java;
    }

    @org.spongepowered.asm.mixin.injection.ModifyConstant(method = {DRAW_26, DRAW_26_3},
        constant = @org.spongepowered.asm.mixin.injection.Constant(longValue = 400L))
    private long mcaddon$ticksPerCell(long java) {
        return mcaddonBedrockGrid ? at.ioexception.mcaddon.client.render.CloudGrid.TICKS_PER_CELL : java;
    }
    //?}
}
