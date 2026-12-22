package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.animation.ModAnimations;
import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.render.BlackFlashClientHelper;
import com.yuno.yunosbosses.render.FlameArrowClientHelper;
import com.zigythebird.playeranim.animation.PlayerAnimationController;
import com.zigythebird.playeranim.api.PlayerAnimationAccess;
import com.zigythebird.playeranimcore.animation.RawAnimation;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayerEntity.class)
public abstract class AbstractClientPlayerEntityMixin {

    @Unique
    private static final Identifier PROJECTION_SPEED_MODIFIER = Identifier.of("yunosbosses", "projection_speed_modifier");

    @Inject(method = "getFovMultiplier", at = @At("RETURN"), cancellable = true)
    private void yunosbosses$disableProjectionFovChange(CallbackInfoReturnable<Float> cir) {
        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) (Object) this;

        // Check if the synced movement attribute has the specific speed boost active
        EntityAttributeInstance speedAttr = player.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);

        if (speedAttr != null && speedAttr.getModifier(PROJECTION_SPEED_MODIFIER) != null) {
            // 1.30 FOV for sprinting, 1.15 otherwise
            float baseFov = player.isSprinting() ? 1.30F : 1.15F;
            cir.setReturnValue(baseFov);
        }

        // Apply Black Flash FOV punch / camera recoil
        float bfFovMultiplier = BlackFlashClientHelper.getFovMultiplier();
        if (bfFovMultiplier != 1.0F) {
            cir.setReturnValue(cir.getReturnValue() * bfFovMultiplier);
        }

        // Apply Flame Arrow draw zoom-in, release snap-out, and detonation shockwave FOV curve
        float flameFovMultiplier = FlameArrowClientHelper.getFovMultiplier();
        if (flameFovMultiplier != 1.0F) {
            cir.setReturnValue(cir.getReturnValue() * flameFovMultiplier);
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void yunosbosses$updateSprintAnimation(CallbackInfo ci) {
        AbstractClientPlayerEntity player = (AbstractClientPlayerEntity) (Object) this;
        var layer = PlayerAnimationAccess.getPlayerAnimationLayer(player, ModAnimations.SPRINT_SLOT);
        if (layer instanceof PlayerAnimationController controller) {
            var component = ModEntityComponents.SPELL_DATA.get(player);
            if (player.isSprinting() && component.getSpeedStacks() >= 10) {
                if (!controller.isActive()) {
                    RawAnimation anim = ModAnimations.getRunAnimation();
                    if (anim != null && !anim.getAnimationStages().isEmpty() && anim.getAnimationStages().getFirst().animation() != null) {
                        controller.triggerAnimation(anim);
                    }
                }
            } else if (controller.isActive()) {
                controller.stop();
            }
        }
    }
}
