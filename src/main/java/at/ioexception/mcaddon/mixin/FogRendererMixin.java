package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.bedrock.fog.FogDefinition;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.PlayerFog;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;

//? if >=26 {
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
//?} else {
/*import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
*///?}

/**
 * Paints the fog a pack's `/fog` pushed onto this player's stack, or the camera biome's fog file
 * where its environment attributes cannot carry it, as `PlayerFog.paint` says.
 *
 * 26 gathers a frame's fog into one object and hands it back, so the colour and both distances are
 * written on the way out of the one call. Before that the fog lived in three static setters on the
 * render system, reached from two calls, which is why the injectors have two forms.
 *
 * Sodium copies the same object at the same return, and Iris hands the shader pack that copy as
 * `fogStart` and `fogEnd`. Two injectors of one priority at one return ran in either order from one
 * start of the game to the next, so the copy held the painted fog in some and Java's in others. A
 * priority under Mixin's default of 1000 makes this one run first, so the copy holds the painted fog.
 */
@Mixin(value = FogRenderer.class, priority = 900)
public abstract class FogRendererMixin {
    //? if >=26 {
    @Inject(method = "setupFog", at = @At("RETURN"))
    //? if >=26.4 {
    /*private void mcaddon$paintAddonFog(Camera camera, int renderDistance, DeltaTracker delta,
        float skyDarken, ClientLevel level, boolean bossFog, CallbackInfoReturnable<FogData> info) {
    *///?} else {
    private void mcaddon$paintAddonFog(Camera camera, int renderDistance, DeltaTracker delta,
        float skyDarken, ClientLevel level, CallbackInfoReturnable<FogData> info) {
    //?}
        FogData data = info.getReturnValue();
        FogDefinition.Medium drawn = new FogDefinition.Medium(data.color.x(), data.color.y(),
            data.color.z(), data.environmentalStart, data.environmentalEnd, false);
        boolean fireResistant = camera.entity() instanceof LivingEntity living
            && living.hasEffect(MobEffects.FIRE_RESISTANCE);
        //? if >=26.4 {
        /*net.minecraft.world.level.material.FogType medium = camera.getFogType();
        *///?} else {
        net.minecraft.world.level.material.FogType medium = camera.getFluidInCamera();
        //?}
        float weather = at.ioexception.mcaddon.client.render.WeatherWeights.atCamera(level,
            camera.blockPosition(), delta.getGameTimeDeltaPartialTick(false));
        FogDefinition.Medium paint = PlayerFog.paint(medium, level, camera.blockPosition(), fireResistant, weather,
            drawn);
        if (paint != null) {
            data.environmentalStart = paint.start();
            data.environmentalEnd = paint.end();
            data.renderDistanceStart = data.environmentalStart;
            data.renderDistanceEnd = data.environmentalEnd;
            data.color.set(paint.red(), paint.green(), paint.blue(), 1f);
        }
        PlayerFog.drawnTo(Math.min(data.environmentalEnd, data.renderDistanceEnd));
    }
    //?} else {
    /*@Inject(method = "setupFog", at = @At("RETURN"))
    private static void mcaddon$paintAddonFog(Camera camera, FogRenderer.FogMode mode,
        float renderDistance, boolean thick, float partialTick, CallbackInfo info) {
        FogDefinition fog = ClientSession.current().fog();
        if (fog == null || fog.air() == null) return;

        FogDefinition.Medium air = fog.air().inBlocks(PlayerFog.renderDistanceBlocks());
        RenderSystem.setShaderFogStart(air.start());
        RenderSystem.setShaderFogEnd(air.end());
    }

    @Inject(method = "levelFogColor", at = @At("RETURN"))
    private static void mcaddon$paintAddonFogColour(CallbackInfo info) {
        FogDefinition fog = ClientSession.current().fog();
        if (fog == null || fog.air() == null) return;

        RenderSystem.setShaderFogColor(fog.air().red(), fog.air().green(), fog.air().blue());
    }
    *///?}
}
