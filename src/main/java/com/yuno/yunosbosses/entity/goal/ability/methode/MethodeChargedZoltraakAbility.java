package com.yuno.yunosbosses.entity.goal.ability.methode;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.goal.AbstractBossAttackGoal;
import com.yuno.yunosbosses.entity.goal.ability.BossAbility;
import com.yuno.yunosbosses.spell.ModSpells;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;

/**
 * Methode's Calculated Charged Zoltraak Follow-Up (Level 3 Killing Magic).
 * Punishes targets that are bound by her Golden Restraint / Hypnosis magic or retreating at long range.
 */
public class MethodeChargedZoltraakAbility implements BossAbility {
    private static final double MIN_DIST_SQ = 3.0 * 3.0;
    private static final double MAX_DIST_SQ = 38.0 * 38.0;
    private static final double LONG_RANGE_SQ = 18.0 * 18.0;

    private int cooldown = 0;

    @Override
    public void tick(MobEntity boss, LivingEntity target) {
        if (this.cooldown > 0) {
            this.cooldown--;
        }
    }

    @Override
    public boolean canUse(MobEntity boss, LivingEntity target, double distanceSq) {
        if (this.cooldown > 0 || boss.hasStatusEffect(ModEffects.FRAME_FREEZE) || target == null || !target.isAlive()) {
            return false;
        }
        if (distanceSq < MIN_DIST_SQ || distanceSq > MAX_DIST_SQ) {
            return false;
        }
        boolean targetRestrained = target.hasStatusEffect(ModEffects.RESTRAINED)
                || target.hasStatusEffect(StatusEffects.SLOWNESS)
                || target.hasStatusEffect(StatusEffects.DARKNESS)
                || target.hasStatusEffect(ModEffects.FRAME_FREEZE);
        boolean longRange = distanceSq >= LONG_RANGE_SQ;
        return targetRestrained || longRange;
    }

    @Override
    public int getWindupTicks() {
        return 13;
    }

    @Override
    public void tickWindup(MobEntity boss, LivingEntity target, int remainingWindup) {
        if (target != null && target.isAlive()) {
            AbstractBossAttackGoal.snapLook(boss, target);
        }
    }

    @Override
    public void execute(MobEntity boss, LivingEntity target) {
        if (boss.hasStatusEffect(ModEffects.FRAME_FREEZE)) return;
        if (target != null && target.isAlive()) {
            AbstractBossAttackGoal.snapLook(boss, target);
            boss.setTarget(target);
            boss.setAttacking(true);
            ModSpells.KILLING_MAGIC.cast(boss.getWorld(), boss, boss.getMainHandStack(), 3);
            this.cooldown = 70;
        }
    }

    @Override
    public int getRecoveryTicks() {
        return 18;
    }
}
