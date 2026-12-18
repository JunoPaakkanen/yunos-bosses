package com.yuno.yunosbosses.entity.goal.ability.methode;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.goal.AbstractBossAttackGoal;
import com.yuno.yunosbosses.entity.goal.ability.BossAbility;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.spell.implementation.offensive.KillingMagicBarrage;
import com.yuno.yunosbosses.util.DuoModeCheckHelper;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.world.World;

/**
 * Methode's Converging Zoltraak Pincer Ability.
 * Summons flanking magic circles around Methode that lock the target's current position and converge after 1 second.
 * Summons 2 circles normally, or 3-4 circles in Duo mode, forcing the target to dodge, place multiple directional shields,
 * or deploy a full-body Sphere Barrier.
 */
public class MethodeConvergingZoltraakAbility implements BossAbility {
    private static final double MIN_DIST_SQ = 4.0 * 4.0;
    private static final double MAX_DIST_SQ = 34.0 * 34.0;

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
        return distanceSq >= MIN_DIST_SQ && distanceSq <= MAX_DIST_SQ;
    }

    @Override
    public int getWindupTicks() {
        return 12;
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

            World world = boss.getWorld();
            boolean isDuo = DuoModeCheckHelper.isDuoMode(world);
            int circleCount = isDuo ? (3 + world.random.nextInt(2)) : 2; // 2 normally, 3-4 in Duo mode

            if (ModSpells.KILLING_MAGIC_BARRAGE instanceof KillingMagicBarrage barrage) {
                barrage.castConvergingBarrage(world, boss, boss.getMainHandStack(), target, circleCount, KillingMagicBarrage.CONVERGING_WINDOW_TICKS);
            }

            this.cooldown = isDuo ? 65 : 85;
        }
    }

    @Override
    public int getRecoveryTicks() {
        return 16;
    }
}
