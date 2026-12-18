package com.yuno.yunosbosses.entity.goal.ability;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.spell.Spell;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;

import java.util.function.Supplier;

public class SpellCastAbility implements BossAbility {
    private final double minDistanceSq;
    private final double maxDistanceSq;
    private final int windupTicks;
    private final int recoveryTicks;
    private final int abilityCooldownTicks;
    private final int chargeLevel;
    private final Supplier<Spell> spellSupplier;
    private int currentCooldown = 0;

    public SpellCastAbility(double maxDistance, int windupTicks, int recoveryTicks, Supplier<Spell> spellSupplier) {
        this(0.0, maxDistance, windupTicks, recoveryTicks, 0, 1, spellSupplier);
    }

    public SpellCastAbility(double minDistance, double maxDistance, int windupTicks, int recoveryTicks, Supplier<Spell> spellSupplier) {
        this(minDistance, maxDistance, windupTicks, recoveryTicks, 0, 1, spellSupplier);
    }

    public SpellCastAbility(double minDistance, double maxDistance, int windupTicks, int recoveryTicks, int abilityCooldownTicks, Supplier<Spell> spellSupplier) {
        this(minDistance, maxDistance, windupTicks, recoveryTicks, abilityCooldownTicks, 1, spellSupplier);
    }

    public SpellCastAbility(double minDistance, double maxDistance, int windupTicks, int recoveryTicks, int abilityCooldownTicks, int chargeLevel, Supplier<Spell> spellSupplier) {
        this.minDistanceSq = minDistance * minDistance;
        this.maxDistanceSq = maxDistance * maxDistance;
        this.windupTicks = windupTicks;
        this.recoveryTicks = recoveryTicks;
        this.abilityCooldownTicks = abilityCooldownTicks;
        this.chargeLevel = chargeLevel;
        this.spellSupplier = spellSupplier;
    }

    @Override
    public void tick(MobEntity boss, LivingEntity target) {
        if (this.currentCooldown > 0) {
            this.currentCooldown--;
        }
    }

    @Override
    public boolean canUse(MobEntity boss, LivingEntity target, double distanceSq) {
        if (this.currentCooldown > 0 || boss.hasStatusEffect(ModEffects.FRAME_FREEZE)) return false;
        return distanceSq >= minDistanceSq && distanceSq <= maxDistanceSq;
    }

    @Override
    public int getWindupTicks() {
        return windupTicks;
    }

    @Override
    public int getRecoveryTicks() {
        return recoveryTicks;
    }

    @Override
    public void execute(MobEntity boss, LivingEntity target) {
        if (boss.hasStatusEffect(ModEffects.FRAME_FREEZE)) return;
        if (target != null && target.isAlive()) {
            boss.setTarget(target);
            boss.setAttacking(true);
            spellSupplier.get().cast(boss.getWorld(), boss, boss.getMainHandStack(), this.chargeLevel);
            this.currentCooldown = this.abilityCooldownTicks;
        }
    }
}
