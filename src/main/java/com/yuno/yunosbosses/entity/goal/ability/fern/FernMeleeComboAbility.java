package com.yuno.yunosbosses.entity.goal.ability.fern;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.character.FernEntity;
import com.yuno.yunosbosses.entity.goal.AbstractBossAttackGoal;
import com.yuno.yunosbosses.entity.goal.ability.BossAbility;
import com.yuno.yunosbosses.spell.ModSpells;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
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
 * Fern's Close-Quarters 1-2 Left/Right Punch Combo into Point-Blank Zoltraak Blast.
 * - Windup (15 ticks / 0.75s): Plays first punch animation; lands Punch 1 at 0.75s.
 * - Execution Tick 15 (+0.75s): Plays second (flipped) punch animation; lands Punch 2 at 0.75s with shield-break & knockback.
 * - Execution Tick 23 (+0.4s): Fires a point-blank Zoltraak beam while backstepping to re-establish range.
 */
public class FernMeleeComboAbility implements BossAbility {
    private static final double MAX_START_DISTANCE_SQ = 3.5 * 3.5;
    private static final double HIT_REACH_SQ = 4.6 * 4.6;
    private static final int PUNCH_WINDUP_TICKS = 15; // 0.75s matches punch keyframe in fern.animation.json
    private static final int SECOND_PUNCH_TICK = 15;  // 0.75s for second punch animation
    private static final int BLAST_FOLLOWUP_TICK = 23;

    private int executionTick = 0;

    @Override
    public boolean canUse(MobEntity boss, LivingEntity target, double distanceSq) {
        if (boss.hasStatusEffect(ModEffects.FRAME_FREEZE) || target == null || !target.isAlive()) {
            return false;
        }
        return distanceSq <= MAX_START_DISTANCE_SQ;
    }

    @Override
    public void onStart(MobEntity boss, LivingEntity target) {
        this.executionTick = 0;
        if (boss instanceof FernEntity fern) {
            // Trigger first punch animation (e.g., right punch)
            fern.triggerAttackAnim();
        }
    }

    @Override
    public int getWindupTicks() {
        return PUNCH_WINDUP_TICKS;
    }

    @Override
    public void tickWindup(MobEntity boss, LivingEntity target, int remainingWindup) {
        if (target == null || !target.isAlive()) return;
        AbstractBossAttackGoal.snapLook(boss, target);

        // Slight forward step during windup if target is backing away
        double distSq = boss.squaredDistanceTo(target);
        if (distSq > 2.0 * 2.0 && distSq <= 4.5 * 4.5) {
            Vec3d toTarget = target.getPos().subtract(boss.getPos());
            Vec3d horiz = new Vec3d(toTarget.x, 0, toTarget.z);
            if (horiz.lengthSquared() > 1e-4) {
                horiz = horiz.normalize();
                boss.setVelocity(horiz.x * 0.18, boss.getVelocity().y, horiz.z * 0.18);
                boss.velocityModified = true;
            }
        }
    }

    @Override
    public void execute(MobEntity boss, LivingEntity target) {
        this.executionTick = 0;
        World world = boss.getWorld();
        if (!(world instanceof ServerWorld sw) || target == null || !target.isAlive()) {
            return;
        }

        AbstractBossAttackGoal.snapLook(boss, target);

        // --- PUNCH 1 IMPACT (at 0.75s mark of first animation) ---
        if (boss.squaredDistanceTo(target) <= HIT_REACH_SQ) {
            DamageSource source = sw.getDamageSources().mobAttack(boss);
            target.damage(sw, source, 6.0F);
            target.hurtTime = 0;
            target.timeUntilRegen = 0; // Reset invulnerability frames so Punch 2 and Blast can combo cleanly

            double dx = boss.getX() - target.getX();
            double dz = boss.getZ() - target.getZ();
            target.takeKnockback(0.35F, dx, dz);
            target.velocityModified = true;

            sw.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.HOSTILE, 1.0F, 1.15F);
            sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                    SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.HOSTILE, 0.9F, 1.2F);

            Vec3d hitPos = target.getEyePos().subtract(0, 0.25, 0);
            sw.spawnParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 8, 0.2, 0.2, 0.2, 0.1);
            sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, hitPos.x, hitPos.y, hitPos.z, 1, 0, 0, 0, 0);
        } else {
            sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                    SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.HOSTILE, 0.8F, 1.2F);
        }

        // Immediately trigger the alternating second punch animation (e.g., left punch)
        if (boss instanceof FernEntity fern) {
            fern.triggerAttackAnim();
        }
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
        World world = boss.getWorld();
        if (!(world instanceof ServerWorld sw)) {
            return true;
        }

        this.executionTick++;
        AbstractBossAttackGoal.snapLook(boss, target);

        // Keep stepping into the target during the second punch windup
        if (this.executionTick < SECOND_PUNCH_TICK) {
            double distSq = boss.squaredDistanceTo(target);
            if (distSq > 1.8 * 1.8 && distSq <= 4.8 * 4.8) {
                Vec3d toTarget = target.getPos().subtract(boss.getPos());
                Vec3d horiz = new Vec3d(toTarget.x, 0, toTarget.z);
                if (horiz.lengthSquared() > 1e-4) {
                    horiz = horiz.normalize();
                    boss.setVelocity(horiz.x * 0.20, boss.getVelocity().y, horiz.z * 0.20);
                    boss.velocityModified = true;
                }
            }
        }

        // --- PUNCH 2 IMPACT (at 0.75s mark of second punch animation) ---
        if (this.executionTick == SECOND_PUNCH_TICK) {
            if (boss.squaredDistanceTo(target) <= HIT_REACH_SQ) {
                // Break shield if target is blocking the second heavy punch
                if (target.isBlocking() && target instanceof PlayerEntity player) {
                    ItemStack activeItem = player.getActiveItem();
                    if (!activeItem.isEmpty()) {
                        player.getItemCooldownManager().set(activeItem, 60);
                    } else {
                        player.getItemCooldownManager().set(Items.SHIELD.getDefaultStack(), 60);
                    }
                    player.clearActiveItem();
                    sw.sendEntityStatus(player, (byte) 30);
                    sw.playSound(null, player.getX(), player.getY(), player.getZ(),
                            SoundEvents.ITEM_SHIELD_BREAK, SoundCategory.PLAYERS, 1.2F, 1.0F);
                }

                DamageSource source = sw.getDamageSources().mobAttack(boss);
                target.damage(sw, source, 8.0F);
                target.hurtTime = 0;
                target.timeUntilRegen = 0;

                // Heavy knockback to create spacing for the follow-up Zoltraak blast
                double dx = boss.getX() - target.getX();
                double dz = boss.getZ() - target.getZ();
                target.takeKnockback(1.55F, dx, dz);
                target.addVelocity(0, 0.15, 0);
                target.velocityModified = true;

                sw.playSound(null, target.getX(), target.getY(), target.getZ(),
                        SoundEvents.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.HOSTILE, 1.2F, 1.0F);
                sw.playSound(null, target.getX(), target.getY(), target.getZ(),
                        SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.HOSTILE, 1.1F, 1.1F);

                Vec3d hitPos = target.getEyePos().subtract(0, 0.25, 0);
                sw.spawnParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 12, 0.25, 0.25, 0.25, 0.15);
                sw.spawnParticles(ParticleTypes.SWEEP_ATTACK, hitPos.x, hitPos.y, hitPos.z, 1, 0, 0, 0, 0);
            } else {
                sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                        SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.HOSTILE, 0.8F, 1.1F);
            }

            // Begin charging point-blank Zoltraak follow-up using her spell cast animation
            if (boss instanceof FernEntity fern) {
                fern.triggerCastAnim();
            }
            sw.spawnParticles(ParticleTypes.END_ROD, boss.getX(), boss.getEyeY() - 0.2, boss.getZ(),
                    10, 0.25, 0.25, 0.25, 0.05);
        }

        // --- POINT-BLANK ZOLTRAAK FOLLOW-UP & BACKSTEP ---
        if (this.executionTick >= BLAST_FOLLOWUP_TICK) {
            AbstractBossAttackGoal.snapLook(boss, target);
            ModSpells.KILLING_MAGIC.cast(sw, boss, boss.getMainHandStack(), 1);

            // Backstep away from the target to re-establish Fern's artillery range
            Vec3d away = boss.getPos().subtract(target.getPos());
            Vec3d horizAway = new Vec3d(away.x, 0, away.z);
            if (horizAway.lengthSquared() > 1e-4) {
                horizAway = horizAway.normalize();
                boss.setVelocity(horizAway.x * 0.65, 0.22, horizAway.z * 0.65);
                boss.velocityModified = true;
            }
            return true;
        }

        return false;
    }

    @Override
    public int getRecoveryTicks() {
        return 12;
    }

    @Override
    public void stop(MobEntity boss) {
        this.executionTick = 0;
    }
}
