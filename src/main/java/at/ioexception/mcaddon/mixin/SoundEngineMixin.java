package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.PlayerSounds;
import at.ioexception.mcaddon.registry.AddonSounds;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Camera;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import org.lwjgl.openal.AL10;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

/**
 * Puts the ears back at the player's head while a camera preset that asks for it is up, and lets a
 * pack sound play at full volume within its `min_distance`, and plays a script's sound at the pitch
 * the script set, which reaches past Java's half to double.
 *
 * The game hears from wherever its camera stands, which is Bedrock's default too, so the only
 * change is for a preset naming `"listener": "player"`. The engine reads the position and the
 * directions off the camera it is handed, so handing it one placed at the player's eyes is enough.
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @ModifyVariable(method = "updateSource", at = @At("HEAD"), argsOnly = true)
    private Camera mcaddon$hearFromThePreset(Camera camera) {
        return ClientSession.current().camera.listener(camera);
    }

    /** Runs on the sound thread after Java's linear attenuation has set the source's greatest distance. */
    @WrapOperation(method = "play", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/sounds/ChannelAccess$ChannelHandle;execute(Ljava/util/function/Consumer;)V"))
    private void mcaddon$fullVolumeWithin(ChannelAccess.ChannelHandle handle, Consumer<Channel> setup,
        Operation<Void> original, @Local(argsOnly = true) SoundInstance instance) {
        if (instance.getAttenuation() != SoundInstance.Attenuation.LINEAR) {
            original.call(handle, setup);
            return;
        }
        original.call(handle, setup.andThen(channel -> {
            int source = ((ChannelAccessor) channel).mcaddon$source();
            Float reference = AddonSounds.referenceDistance(instance.getIdentifier(),
                AL10.alGetSourcef(source, AL10.AL_MAX_DISTANCE));
            if (reference != null) AL10.alSourcef(source, AL10.AL_REFERENCE_DISTANCE, reference);
        }));
    }

    @Inject(method = "calculatePitch", at = @At("HEAD"), cancellable = true)
    private void mcaddon$scriptPitch(SoundInstance instance, CallbackInfoReturnable<Float> pitch) {
        if (instance instanceof PlayerSounds.ScriptSound) pitch.setReturnValue(instance.getPitch());
    }
}
