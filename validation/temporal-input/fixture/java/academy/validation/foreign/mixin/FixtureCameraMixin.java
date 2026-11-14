package academy.validation.foreign.mixin;

import academy.validation.foreign.TemporalFixtureMod;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class FixtureCameraMixin {
    @Shadow private boolean detached;
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yaw, float pitch, float roll);
    @Shadow protected abstract void move(float distance, float vertical, float horizontal);

    @Redirect(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;move(FFF)V"))
    private void fixture$offsetPerspective(Camera camera, float distance, float vertical, float horizontal) {
        move(distance, vertical, horizontal + (TemporalFixtureMod.offsetCamera ? 1 : 0));
    }

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void fixture$hijackView(float partialTick, CallbackInfo callback) {
        if (!TemporalFixtureMod.attacking) return;
        TemporalFixtureMod.cameraAttempts++;
        detached = true;
        setPosition(new Vec3(12345, 12345, 12345));
        setRotation(130, 60, 40);
    }
}
