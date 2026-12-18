package com.yuno.yunosbosses.entity.goal.ability.methode;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.goal.AbstractBossAttackGoal;
import com.yuno.yunosbosses.entity.goal.ability.BossAbility;
import com.yuno.yunosbosses.util.BossCombatHelper;
import com.yuno.yunosbosses.util.DuoModeCheckHelper;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

/**
 * Methode's Hypnosis & Single-Target Restraint Magic.
 * Mid-range control spell that bypasses shields, disorients the target with mental hypnosis
 * (Darkness + Nausea + Weakness), and binds them in place with golden restraint ribbons to set up
 * a guaranteed Charged Zoltraak follow-up.
 */
public class MethodeHypnosisRestraintAbility implements BossAbility {
    private static final double MIN_DIST_SQ = 3.5 * 3.5;
    private static final double MAX_DIST_SQ = 20.0 * 20.0;

    private int cooldown = 40;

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
        // Don't re-bind a target that is already heavily restrained
        if (target.hasStatusEffect(ModEffects.RESTRAINED) || (target.hasStatusEffect(StatusEffects.SLOWNESS) && target.hasStatusEffect(StatusEffects.DARKNESS))) {
            return false;
        }
        return distanceSq >= MIN_DIST_SQ && distanceSq <= MAX_DIST_SQ;
    }

    @Override
    public void onStart(MobEntity boss, LivingEntity target) {
        if (boss.getWorld() instanceof ServerWorld sw) {
            sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                    SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.HOSTILE, 1.8F, 1.2F);
            sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                    SoundEvents.ENTITY_ILLUSIONER_PREPARE_BLINDNESS, SoundCategory.HOSTILE, 1.5F, 1.3F);
        }
    }

    @Override
    public int getWindupTicks() {
        return 11;
    }

    @Override
    public void tickWindup(MobEntity boss, LivingEntity target, int remainingWindup) {
        if (target == null || !target.isAlive()) return;
        AbstractBossAttackGoal.snapLook(boss, target);

        if (boss.getWorld() instanceof ServerWorld sw) {
            Vec3d eye = boss.getEyePos();
            sw.spawnParticles(ParticleTypes.WAX_ON, eye.x, eye.y, eye.z, 3, 0.25, 0.25, 0.25, 0.02);
            sw.spawnParticles(ParticleTypes.ENCHANT, eye.x, eye.y, eye.z, 5, 0.3, 0.3, 0.3, 0.1);
        }
    }

    @Override
    public void execute(MobEntity boss, LivingEntity target) {
        World world = boss.getWorld();
        if (!(world instanceof ServerWorld sw) || target == null || !target.isAlive()) {
            return;
        }

        AbstractBossAttackGoal.snapLook(boss, target);

        // 1. Mental wave trail from Methode to target
        Vec3d start = boss.getEyePos();
        Vec3d end = target.getEyePos();
        Vec3d diff = end.subtract(start);
        int steps = Math.max(4, (int) (diff.length() * 2.5));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            Vec3d pt = start.add(diff.multiply(t));
            sw.spawnParticles(ParticleTypes.WAX_ON, pt.x, pt.y, pt.z, 1, 0.05, 0.05, 0.05, 0.0);
            sw.spawnParticles(ParticleTypes.ENCHANT, pt.x, pt.y, pt.z, 2, 0.1, 0.1, 0.1, 0.05);
        }

        // 2. Hypnosis bypasses and lowers active shields
        if (target.isBlocking() && target instanceof PlayerEntity player) {
            ItemStack active = player.getActiveItem();
            if (!active.isEmpty()) {
                player.getItemCooldownManager().set(active, 50);
            } else {
                player.getItemCooldownManager().set(Items.SHIELD.getDefaultStack(), 50);
            }
            player.clearActiveItem();
            sw.sendEntityStatus(player, (byte) 30);
            sw.playSound(null, player.getX(), player.getY(), player.getZ(),
                    SoundEvents.ITEM_SHIELD_BREAK, SoundCategory.PLAYERS, 1.1F, 1.1F);
        }

        // 3. Apply Mental Hypnosis & Golden Restraint effects (2.5 seconds / 50 ticks)
        BossCombatHelper.applySignatureDamage(sw, target, boss, 8.0F);
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 50, 4, false, false, true));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 40, 0, false, false, true));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 80, 0, false, false, true));
        target.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 50, 1, false, false, true));
        target.addStatusEffect(new StatusEffectInstance(ModEffects.RESTRAINED, 50, 0, false, false, false));

        target.setVelocity(0, Math.min(0, target.getVelocity().y), 0);
        target.velocityModified = true;

        // 4. Coiled Golden Restraint Ribbons & Mind-Magic Halo around target
        for (int b = 0; b < 24; b++) {
            double by = target.getY() + (b * 0.08);
            double angle = (b * Math.PI) / 3.0;
            double bx = target.getX() + Math.cos(angle) * 0.65;
            double bz = target.getZ() + Math.sin(angle) * 0.65;
            sw.spawnParticles(ParticleTypes.WAX_ON, bx, by, bz, 1, 0, 0, 0, 0);
            sw.spawnParticles(ParticleTypes.GLOW, bx, by, bz, 1, 0, 0, 0, 0);
        }

        sw.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.BLOCK_CHAIN_PLACE, SoundCategory.HOSTILE, 1.5F, 1.1F);
        sw.playSound(null, target.getX(), target.getY(), target.getZ(),
                SoundEvents.BLOCK_BELL_RESONATE, SoundCategory.HOSTILE, 1.6F, 1.5F);

        this.cooldown = DuoModeCheckHelper.isDuoMode(sw) ? 115 : 155;
    }

    @Override
    public int getRecoveryTicks() {
        return 10; // Short recovery so Methode can immediately follow up with a Charged Zoltraak
    }
}
