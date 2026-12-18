package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.effect.ModEffects;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class ClientInputMixin extends Input {

    @Inject(method = "tick", at = @At("TAIL"))
    private void yunosbosses$paralyzeMovementInput(CallbackInfo ci) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) {
            return;
        }
        if (client.player.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            this.playerInput = PlayerInput.DEFAULT;
            this.movementVector = Vec2f.ZERO;
        } else if (client.player.hasStatusEffect(ModEffects.RESTRAINED)) {
            this.playerInput = new PlayerInput(
                    this.playerInput.forward(),
                    this.playerInput.backward(),
                    this.playerInput.left(),
                    this.playerInput.right(),
                    false,
                    this.playerInput.sneak(),
                    this.playerInput.sprint()
            );
        }
    }
}
