package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.render.FlameArrowClientHelper;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "tiltViewWhenHurt", at = @At("TAIL"))
    private void yunosbosses$applyFlameArrowCameraRoll(MatrixStack matrices, float tickProgress, CallbackInfo ci) {
        float shakeRoll = FlameArrowClientHelper.getCameraShakeRoll(tickProgress);
        if (shakeRoll != 0.0f) {
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(shakeRoll));
        }
    }
}
