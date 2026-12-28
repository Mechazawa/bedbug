package at.ioexception.mcaddon.mixin;

import at.ioexception.mcaddon.bedrock.camera.CameraPlacement;
import at.ioexception.mcaddon.client.ClientSession;
import at.ioexception.mcaddon.client.render.PlayerCamera;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets `/camera` and `/camerashake` move the camera the game has just set up for a frame.
 *
 * The camera works out where it belongs once a frame, and from 26 it then builds the frustum the
 * frame culls with from that placement. A view the server set is applied between the two, so the
 * frustum is built from the camera that is drawn. Before 26 that call is `setup` with arguments, and
 * the view is applied at its end.
 *
 * The setters are the game's own, so the forward vectors, the rotation quaternion and the matrices
 * derived from them all follow, which writing the fields would leave stale. A roll turns the
 * quaternion and the up and left vectors about the forward one. A camera placed this way counts as
 * set up, which is what lets a spare one stand in for the player's ears.
 */
@Mixin(Camera.class)
public abstract class CameraMixin implements PlayerCamera.Adjustable {
    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    private boolean detached;

    @Shadow
    private boolean initialized;

    @Shadow
    @Final
    private Quaternionf rotation;

    @Shadow
    @Final
    private Vector3f up;

    @Shadow
    @Final
    private Vector3f left;

    //? if >=26.4 {
    /*@Inject(method = "update",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;prepareCullFrustum()V"))
    private void mcaddon$applyAddonView(net.minecraft.client.DeltaTracker delta, CallbackInfo info) {
        ClientSession.current().camera.apply(this, delta.getGameTimeDeltaPartialTick(true));
    }
    *///?} else if >=26 {
    @Inject(method = "update", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/Camera;getViewRotationMatrix(Lorg/joml/Matrix4f;)Lorg/joml/Matrix4f;",
        ordinal = 0))
    private void mcaddon$applyAddonView(net.minecraft.client.DeltaTracker delta, CallbackInfo info) {
        ClientSession.current().camera.apply(this, delta.getGameTimeDeltaPartialTick(true));
    }
    //?} else {
    /*@Inject(method = "setup", at = @At("RETURN"))
    private void mcaddon$applyAddonView(net.minecraft.world.level.BlockGetter level,
        net.minecraft.world.entity.Entity entity, boolean thirdPerson, boolean reversed,
        float partialTick, CallbackInfo info) {
        ClientSession.current().camera.apply(this, partialTick);
    }
    *///?}

    @Override
    public CameraPlacement mcaddon$placement() {
        Camera camera = (Camera) (Object) this;
        //? if >=26 {
        return new CameraPlacement(camera.position(), camera.xRot(), camera.yRot(), detached);
        //?} else {
        /*return new CameraPlacement(camera.getPosition(), camera.getXRot(), camera.getYRot(), detached);
        *///?}
    }

    @Override
    public void mcaddon$placeAt(CameraPlacement placement) {
        setPosition(placement.position());
        setRotation(placement.yRot(), placement.xRot());
        if (placement.roll() != 0f) {
            rotation.rotateZ(-placement.roll() * Mth.DEG_TO_RAD);
            up.set(0f, 1f, 0f).rotate(rotation);
            left.set(-1f, 0f, 0f).rotate(rotation);
        }
        detached = placement.detached();
        initialized = true;
    }
}
