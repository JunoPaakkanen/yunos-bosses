package com.yuno.yunosbosses.entity.goal.ability.fern;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.character.FernEntity;
import com.yuno.yunosbosses.entity.goal.AbstractBossAttackGoal;
import com.yuno.yunosbosses.entity.goal.ability.BossAbility;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.util.DuoModeCheckHelper;
import net.minecraft.block.BlockState;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

/**
 * Fern's Stealth / Mana Concealment Snipe (Bushwhack).
 * Fern conceals her mana (turns briefly invisible in a puff of mana mist), teleports 15-22 blocks
 * away to an elevated or flanking sniper angle, and charges a Level 2 or Level 3 Killing Magic beam.
 */
public class FernStealthSnipeAbility implements BossAbility {
    private static final double MIN_DIST_SQ = 6.0 * 6.0;
    private static final double MAX_DIST_SQ = 38.0 * 38.0;

    private int cooldown = 100;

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
        // Trigger when below 85% HP, when line of sight is obstructed, or when target is at long range (>= 13 blocks)
        boolean lowOrMidHp = boss.getHealth() <= boss.getMaxHealth() * 0.85F;
        boolean obstructed = !boss.canSee(target);
        boolean longRange = distanceSq >= 13.0 * 13.0;
        return lowOrMidHp || obstructed || longRange;
    }

    @Override
    public void onStart(MobEntity boss, LivingEntity target) {
        World world = boss.getWorld();
        if (!(world instanceof ServerWorld sw) || target == null) return;

        // 1. Mana concealment vanish effect at old position
        sw.spawnParticles(ParticleTypes.LARGE_SMOKE, boss.getX(), boss.getY() + 1.0, boss.getZ(),
                18, 0.35, 0.5, 0.35, 0.03);
        sw.spawnParticles(ParticleTypes.PORTAL, boss.getX(), boss.getY() + 1.0, boss.getZ(),
                24, 0.4, 0.6, 0.4, 0.15);
        sw.spawnParticles(ParticleTypes.END_ROD, boss.getX(), boss.getY() + 1.0, boss.getZ(),
                10, 0.3, 0.5, 0.3, 0.04);
        sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.ENTITY_ILLUSIONER_MIRROR_MOVE, SoundCategory.HOSTILE, 1.6F, 0.9F);

        // Conceal mana/presence briefly with Invisibility
        boss.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, 26, 0, false, false, false));

        // 2. Reposition to a sniper vantage point (15-22 blocks from target with clear line of sight)
        Vec3d sniperPos = findSniperVantagePoint(sw, boss, target);
        if (sniperPos != null) {
            boss.getNavigation().stop();
            boss.refreshPositionAndAngles(sniperPos.x, sniperPos.y, sniperPos.z, boss.getYaw(), boss.getPitch());
            boss.fallDistance = 0.0F;
        }

        AbstractBossAttackGoal.snapLook(boss, target);
        if (boss instanceof FernEntity fern) {
            fern.triggerCastAnim();
        }

        // 3. Sniper charge audio cue at new location so attentive players can locate her
        sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.HOSTILE, 1.8F, 1.6F);
        sw.playSound(null, boss.getX(), boss.getY(), boss.getZ(),
                SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.HOSTILE, 1.6F, 1.4F);
    }

    @Override
    public int getWindupTicks() {
        return 18; // 0.9s sniper charge telegraph
    }

    @Override
    public void tickWindup(MobEntity boss, LivingEntity target, int remainingWindup) {
        if (target == null || !target.isAlive()) return;
        AbstractBossAttackGoal.snapLook(boss, target);

        // Reveal Fern right before the charged Zoltraak fires as her mana spikes
        if (remainingWindup == 6) {
            boss.removeStatusEffect(StatusEffects.INVISIBILITY);
        }

        if (boss.getWorld() instanceof ServerWorld sw) {
            Vec3d look = boss.getRotationVec(1.0F).normalize();
            Vec3d muzzle = boss.getEyePos().add(look.multiply(1.1));
            sw.spawnParticles(ParticleTypes.END_ROD, muzzle.x, muzzle.y, muzzle.z,
                    3, 0.15, 0.15, 0.15, 0.02);
            sw.spawnParticles(ParticleTypes.ELECTRIC_SPARK, muzzle.x, muzzle.y, muzzle.z,
                    4, 0.2, 0.2, 0.2, 0.05);
        }
    }

    @Override
    public void execute(MobEntity boss, LivingEntity target) {
        boss.removeStatusEffect(StatusEffects.INVISIBILITY);
        World world = boss.getWorld();

        if (target != null && target.isAlive()) {
            AbstractBossAttackGoal.snapLook(boss, target);
            boss.setTarget(target);
            boss.setAttacking(true);

            boolean isDuo = DuoModeCheckHelper.isDuoMode(world);
            float hpRatio = boss.getHealth() / boss.getMaxHealth();
            int chargeLevel = (hpRatio <= 0.45F || (isDuo && hpRatio <= 0.65F)) ? 3 : 2;

            ModSpells.KILLING_MAGIC.cast(world, boss, boss.getMainHandStack(), chargeLevel);
        }

        this.cooldown = DuoModeCheckHelper.isDuoMode(world) ? 180 : 260;
    }

    @Override
    public int getRecoveryTicks() {
        return 16;
    }

    @Override
    public void stop(MobEntity boss) {
        boss.removeStatusEffect(StatusEffects.INVISIBILITY);
    }

    private Vec3d findSniperVantagePoint(ServerWorld world, MobEntity boss, LivingEntity target) {
        Vec3d targetLook = target.getRotationVec(1.0F);
        double baseAngle = Math.atan2(targetLook.z, targetLook.x) + Math.PI; // Prefer behind or flanking angles

        for (int attempt = 0; attempt < 20; attempt++) {
            double angleOffset = (boss.getRandom().nextDouble() - 0.5) * Math.PI * 1.4;
            double angle = baseAngle + angleOffset;
            double dist = 15.0 + boss.getRandom().nextDouble() * 7.0; // 15 to 22 blocks

            int x = (int) Math.floor(target.getX() + Math.cos(angle) * dist);
            int z = (int) Math.floor(target.getZ() + Math.sin(angle) * dist);
            int baseY = target.getBlockY();

            // Prefer slightly elevated ground (+4 down to -2)
            for (int dy = 4; dy >= -3; dy--) {
                BlockPos groundPos = new BlockPos(x, baseY + dy - 1, z);
                BlockPos feetPos = groundPos.up();
                BlockPos headPos = feetPos.up();

                BlockState groundState = world.getBlockState(groundPos);
                if (!groundState.isSolidBlock(world, groundPos)) continue;
                if (!world.getBlockState(feetPos).getCollisionShape(world, feetPos).isEmpty()) continue;
                if (!world.getBlockState(headPos).getCollisionShape(world, headPos).isEmpty()) continue;
                if (!world.getFluidState(feetPos).isEmpty() || !world.getFluidState(headPos).isEmpty()) continue;

                Vec3d candidateEye = new Vec3d(x + 0.5, feetPos.getY() + boss.getStandingEyeHeight(), z + 0.5);
                HitResult hit = world.raycast(new RaycastContext(
                        candidateEye,
                        target.getEyePos(),
                        RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE,
                        boss
                ));
                if (hit.getType() == HitResult.Type.MISS) {
                    return new Vec3d(x + 0.5, feetPos.getY(), z + 0.5);
                }
            }
        }
        return null;
    }
}
