package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.util.IrisCompat;
import com.zigythebird.playeranim.accessors.IAnimatedPlayer;
import com.zigythebird.playeranim.animation.PlayerAnimManager;
import com.zigythebird.playeranimcore.api.firstPerson.FirstPersonMode;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
public class WorldRendererMixin {

    @Unique
    private boolean yunosbosses$managedFirstPersonPass;

    @Inject(method = "renderEntity", at = @At("HEAD"))
    private void yunosbosses$syncFirstPersonPassStart(Entity entity, double cameraX, double cameraY, double cameraZ,
                                                      float tickProgress, MatrixStack matrices,
                                                      VertexConsumerProvider vertexConsumers, CallbackInfo ci) {
        Camera camera = MinecraftClient.getInstance().gameRenderer.getCamera();
        if (entity != camera.getFocusedEntity() || !(entity instanceof IAnimatedPlayer animatedPlayer)) {
            return;
        }

        PlayerAnimManager manager = animatedPlayer.playerAnimLib$getAnimManager();
        if (manager == null || !manager.isActive() || manager.getFirstPersonMode() != FirstPersonMode.THIRD_PERSON_MODEL) {
            return;
        }

        // Player Animation Library sets FirstPersonMode.firstPersonPass once in getEntitiesToRender() and clears it
        // after renderEntity(). When Iris shaders are active, the shadow pass renders the local player via
        // WorldRenderer#renderEntity() BEFORE the main camera pass, clearing the flag early so the main pass renders
        // the full third-person player model (including the head) around the first-person camera.
        // Recomputing the flag per renderEntity() call — and disabling it during Iris's shadow pass — fixes both
        // the main first-person camera view and the player's shadow across PAL 1.0.12 and 1.1.x.
        boolean shouldBeFirstPerson = !camera.isThirdPerson()
                && (!(entity instanceof LivingEntity living) || !living.isSleeping())
                && !IrisCompat.isRenderingShadowPass();

        this.yunosbosses$managedFirstPersonPass = true;
        FirstPersonMode.setFirstPersonPass(shouldBeFirstPerson);
    }

    @Inject(method = "renderEntity", at = @At("RETURN"))
    private void yunosbosses$syncFirstPersonPassEnd(Entity entity, double cameraX, double cameraY, double cameraZ,
                                                    float tickProgress, MatrixStack matrices,
                                                    VertexConsumerProvider vertexConsumers, CallbackInfo ci) {
        if (!this.yunosbosses$managedFirstPersonPass) {
            return;
        }
        Camera camera = MinecraftClient.getInstance().gameRenderer.getCamera();
        if (entity != camera.getFocusedEntity()) {
            return;
        }
        this.yunosbosses$managedFirstPersonPass = false;
        FirstPersonMode.setFirstPersonPass(false);
    }
}
