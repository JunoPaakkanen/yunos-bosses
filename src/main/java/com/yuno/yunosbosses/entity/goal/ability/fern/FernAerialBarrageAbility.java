package com.yuno.yunosbosses.entity.goal.ability.fern;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.character.FernEntity;
import com.yuno.yunosbosses.entity.goal.AbstractBossAttackGoal;
import com.yuno.yunosbosses.entity.goal.ability.BossAbility;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.util.DuoModeCheckHelper;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Fern's Aerial Hover Barrage (Flight Magic).
 * Fern levitates 4-6 blocks into the air and hovers while raining down an angled
 * Killing Magic Barrage from above to bypass low terrain cover.
 */
public class FernAerialBarrageAbility implements BossAbility {
    private static final double MIN_DIST_SQ = 4.0 * 4.0;
    private static final double MAX_DIST_SQ = 26.0 * 26.0;
    private static final int HOVER_DURATION_TICKS = 22; // Covers the 10-beam barrage (20 ticks)

    private int cooldown = 60;
    private int hoverTicks = 0;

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
    public void onStart(MobEntity boss, LivingEntity target) {
        this.hoverTicks = 0;
        World world = boss.getWorld();

        // Ascend into the air using Flight Magic
        boss.addStatusEffect(new StatusEffectInstance(StatusEffects.LEVITATION, 14, 4, false, false, false));
        boss.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 85, 0, false, false, false));
        boss.setVelocity(boss.getVelocity().x * 0.3, 0.58, boss.getVelocity().z * 0.3);
        boss.velocityModified = true;

        if (world instanceof ServerWorld sw) {
            sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                    SoundEvents.ENTITY_ILLUSIONER_MIRROR_MOVE, SoundCategory.HOSTILE, 1.5F, 1.4F);
            sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                    SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.HOSTILE, 1.2F, 1.7F);
            sw.spawnParticles(ParticleTypes.CLOUD, boss.getX(), boss.getY(), boss.getZ(),
                    16, 0.4, 0.1, 0.4, 0.08);
            sw.spawnParticles(ParticleTypes.END_ROD, boss.getX(), boss.getY() + 0.5, boss.getZ(),
                    14, 0.35, 0.35, 0.35, 0.06);
        }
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
        if (boss.getWorld() instanceof ServerWorld sw) {
            sw.spawnParticles(ParticleTypes.END_ROD, boss.getX(), boss.getY(), boss.getZ(),
                    2, 0.25, 0.1, 0.25, 0.02);
        }
    }

    @Override
    public void execute(MobEntity boss, LivingEntity target) {
        this.hoverTicks = 0;
        boss.removeStatusEffect(StatusEffects.LEVITATION);
        boss.setVelocity(0, 0.02, 0);
        boss.velocityModified = true;
        boss.fallDistance = 0.0F;

        if (boss instanceof FernEntity fern) {
            fern.triggerCastAnim();
        }

        if (target != null && target.isAlive()) {
            AbstractBossAttackGoal.snapLook(boss, target);
            boss.setTarget(target);
            boss.setAttacking(true);
            ModSpells.KILLING_MAGIC_BARRAGE.cast(boss.getWorld(), boss, boss.getMainHandStack());
        }

        this.cooldown = DuoModeCheckHelper.isDuoMode(boss.getWorld()) ? 170 : 230;
    }

    @Override
    public boolean isMultiTickExecution() {
        return true;
    }

    @Override
    public boolean tickExecution(MobEntity boss, LivingEntity target) {
        if (boss.hasStatusEffect(ModEffects.FRAME_FREEZE) || target == null || !target.isAlive()) {
            return true;
        }

        this.hoverTicks++;
        AbstractBossAttackGoal.snapLook(boss, target);

        // Hold aerial hover position while raining down the barrage
        Vec3d vel = boss.getVelocity();
        boss.setVelocity(vel.x * 0.2, 0.01, vel.z * 0.2);
        boss.velocityModified = true;
        boss.fallDistance = 0.0F;

        if (boss.getWorld() instanceof ServerWorld sw && this.hoverTicks % 3 == 0) {
            sw.spawnParticles(ParticleTypes.END_ROD, boss.getX(), boss.getY() + 0.1, boss.getZ(),
                    3, 0.3, 0.05, 0.3, 0.01);
        }

        return this.hoverTicks >= HOVER_DURATION_TICKS;
    }

    @Override
    public int getRecoveryTicks() {
        return 10;
    }

    @Override
    public void stop(MobEntity boss) {
        boss.removeStatusEffect(StatusEffects.LEVITATION);
        this.hoverTicks = 0;
    }
}
