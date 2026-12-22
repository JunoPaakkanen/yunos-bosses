package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.render.FlameArrowClientHelper;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    private float yaw;

    @Shadow
    private float pitch;

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "update", at = @At("RETURN"))
    private void yunosbosses$applyFlameArrowCameraShake(BlockView area, Entity focusedEntity, boolean thirdPerson, boolean inverseView, float tickProgress, CallbackInfo ci) {
        float shakeYaw = FlameArrowClientHelper.getCameraShakeYaw(tickProgress);
        float shakePitch = FlameArrowClientHelper.getCameraShakePitch(tickProgress);
        if (shakeYaw != 0.0f || shakePitch != 0.0f) {
            this.setRotation(this.yaw + shakeYaw, Math.max(-90.0f, Math.min(90.0f, this.pitch + shakePitch)));
        }
    }
}
