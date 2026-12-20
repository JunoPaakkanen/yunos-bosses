package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.effect.AntiEscapeEffect;
import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.spell.Spell;
import com.yuno.yunosbosses.util.BlackFlash;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Arrays;

@Mixin(PlayerEntity.class)
public abstract class PlayerEntityMixin {

    @Inject(method = "attack", at = @At("HEAD"))
    private void yunosbosses$increaseMeterOnFullChargeAttack(Entity target, CallbackInfo ci) {
        PlayerEntity player = (PlayerEntity) (Object) this;
        if (player.getWorld().isClient() || player.hasStatusEffect(ModEffects.FRAME_FREEZE)) return;
        if (!(target instanceof LivingEntity livingTarget) || !livingTarget.isAlive() || !livingTarget.isAttackable()) return;

        // Check if the attack cooldown is fully charged
        if (player.getAttackCooldownProgress(0.5F) >= 0.9F) {
            var component = ModEntityComponents.SPELL_DATA.get(player);
            Spell[] equippedSpells = component.getEquippedSpells();
            if (Arrays.asList(equippedSpells).contains(ModSpells.PROJECTION_SORCERY)) {
                component.addMeter(ModSpells.PROJECTION_SORCERY, 25);
            }
        }
    }

    @Inject(method = "attack", at = @At("HEAD"))
    private void yunosbosses$blackFlashChanceOnFullChargeAttack(Entity target, CallbackInfo ci) {
        PlayerEntity player = (PlayerEntity) (Object) this;
        if (player.getWorld().isClient() || player.hasStatusEffect(ModEffects.FRAME_FREEZE)) return;
        if (!(target instanceof LivingEntity livingTarget) || !livingTarget.isAlive() || !livingTarget.isAttackable()) return;

        // Check if the attack cooldown is fully charged
        if (player.getAttackCooldownProgress(0.5F) >= 0.9F) {
            BlackFlash.blackFlashChance(player, livingTarget, 0.01F);
        }
    }

    @Inject(method = "checkGliding", at = @At("HEAD"), cancellable = true)
    private void yunosbosses$preventGliding(CallbackInfoReturnable<Boolean> cir) {
        PlayerEntity player = (PlayerEntity) (Object) this;
        if (player.hasStatusEffect(ModEffects.ANTI_ESCAPE)) {
            if (player.age % 20 == 0) {
                AntiEscapeEffect.onEscapeAttemptBlocked(player, "Elytra flight");
            }
            cir.setReturnValue(false);
        }
    }
}
