package com.yuno.yunosbosses.spell.implementation.offensive;

import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.component.SpellComponent;
import com.yuno.yunosbosses.item.custom.StaffItem;
import com.yuno.yunosbosses.spell.SpellRarity;
import com.yuno.yunosbosses.util.DelayedServerEffects;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.List;

public class KillingMagicBarrage extends KillingMagic {
    // Zoltraak Barrage Constants
    private static final int BEAM_COUNT = 8;
    private static final int DELAY_BETWEEN_BEAMS = 2; // Every 2 ticks a new beam fires
    private static final float BASE_DAMAGE = 4.0F;
    private static final float BARRAGE_MANA = 70.0F;

    // Converging Zoltraak Alt-Cast Constants
    public static final int CONVERGING_WINDOW_TICKS = 20; // 1.0 second window
    public static final int MAX_CONVERGING_CIRCLES = 5;   // 2 initial + up to 3 recasts
    private static final float CONVERGING_INITIAL_MANA = 60.0F;
    private static final float CONVERGING_RECAST_MANA = 25.0F;
    private static final float CONVERGING_BEAM_DAMAGE = 12.0F;

    public KillingMagicBarrage(Identifier id, SpellRarity rarity) {
        super(id, rarity);
    }

    @Override
    public boolean canBeCharged() {
        return false;
    }

    @Override
    public int getCooldownTicks(LivingEntity caster) {
        return 40;
    }

    @Override
    public float getManaCost(LivingEntity caster) {
        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
            if (component.hasAltCastWindow(this)) {
                return CONVERGING_RECAST_MANA;
            }
            if (player.isSneaking()) {
                return CONVERGING_INITIAL_MANA;
            }
        }
        return BARRAGE_MANA;
    }

    @Override
    public Text getManaCostTooltip(PlayerEntity player) {
        return Text.literal("Mana Cost: 70 (Barrage) / 60 + 25 (Converging)").formatted(Formatting.AQUA);
    }

    @Override
    public void appendVariantTooltips(PlayerEntity player, List<Text> tooltip) {
        tooltip.add(Text.literal("• Normal Cast: ").formatted(Formatting.GOLD)
                .append(Text.literal("Fires a rapid 8-beam Zoltraak volley").formatted(Formatting.GRAY)));
        tooltip.add(Text.literal("• Sneak Cast: ").formatted(Formatting.GOLD)
                .append(Text.literal("Summons 2 flanking circles that converge after 1s").formatted(Formatting.GRAY)));
        tooltip.add(Text.literal("• Recast (During 1s Window): ").formatted(Formatting.GOLD)
                .append(Text.literal("Adds +1 converging circle per recast (Max 5 total)").formatted(Formatting.GRAY)));
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff) {
        this.cast(world, caster, staff, 1);
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff, int chargeLevel) {
        if (world.isClient) return;

        float damageMultiplier = 1.0F;
        if (staff.getItem() instanceof StaffItem staffItem) {
            damageMultiplier = staffItem.getPowerMultiplier();
        }

        // Player Converging Zoltraak Alt-Cast Logic (Sneak-Cast to open 1s window, Recast to add up to 3 extra circles)
        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);

            if (component.hasAltCastWindow(this)) {
                int currentCircles = component.getMeter(this);
                if (currentCircles >= MAX_CONVERGING_CIRCLES) {
                    return;
                }

                int remainingTicks = Math.max(2, component.getAltCastTicks(this));
                int newCircleIndex = currentCircles + 1; // 3, 4, or 5
                component.setMeter(this, newCircleIndex);

                caster.swingHand(Hand.MAIN_HAND, true);
                Vec3d lockedTargetPos = resolveLockedTargetPoint(world, caster);
                float convergingDamage = CONVERGING_BEAM_DAMAGE * damageMultiplier;

                spawnConvergingCircle(world, caster, lockedTargetPos, newCircleIndex, remainingTicks, convergingDamage);
                return;
            } else if (player.isSneaking()) {
                component.startAltCastWindow(this, CONVERGING_WINDOW_TICKS);
                component.setMeter(this, 2);

                caster.swingHand(Hand.MAIN_HAND, true);
                Vec3d lockedTargetPos = resolveLockedTargetPoint(world, caster);
                float convergingDamage = CONVERGING_BEAM_DAMAGE * damageMultiplier;

                // Spawn initial 2 flanking circles (Left = 1, Right = 2) that fire after 20 ticks (1 second)
                spawnConvergingCircle(world, caster, lockedTargetPos, 1, CONVERGING_WINDOW_TICKS, convergingDamage);
                spawnConvergingCircle(world, caster, lockedTargetPos, 2, CONVERGING_WINDOW_TICKS, convergingDamage);
                return;
            }
        }

        final float trueDamage = BASE_DAMAGE * damageMultiplier;

        // Visual hand swing
        caster.swingHand(Hand.MAIN_HAND, true);

        // Rapid machine-gun killing magic stream: 8 beams fired in rapid succession
        for (int i = 0; i < BEAM_COUNT; i++) {
            final int shotIndex = i;
            Runnable shotAction = () -> {
                if (!caster.isAlive()) return;

                Vec3d look = caster.getRotationVector().normalize();
                Vec3d tempUp = Math.abs(look.y) > 0.95 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
                Vec3d right = look.crossProduct(tempUp).normalize();
                Vec3d up = right.crossProduct(look).normalize();

                // Subtle lateral barrel jitter (beams shoot out in a tight rapid stream)
                double jitterX = (world.random.nextDouble() - 0.5) * 0.28;
                double jitterY = (world.random.nextDouble() - 0.5) * 0.28;
                Vec3d start = caster.getEyePos()
                        .add(look.multiply(0.85))
                        .add(right.multiply(jitterX))
                        .add(up.multiply(jitterY));

                // Target acquisition: track actual entity target if present, otherwise shoot toward current crosshair
                LivingEntity target = caster.getAttacking();
                if ((target == null || !target.isAlive()) && caster instanceof MobEntity mob) {
                    target = mob.getTarget();
                }

                Vec3d direction;
                if (target != null && target.isAlive()) {
                    Vec3d targetAim = target.getBoundingBox().getCenter();
                    Vec3d spread = right.multiply((world.random.nextDouble() - 0.5) * 0.15)
                            .add(up.multiply((world.random.nextDouble() - 0.5) * 0.15));
                    direction = targetAim.add(spread).subtract(start).normalize();
                } else {
                    Vec3d spread = right.multiply((world.random.nextDouble() - 0.5) * 0.04)
                            .add(up.multiply((world.random.nextDouble() - 0.5) * 0.04));
                    direction = look.add(spread).normalize();
                }

                // Rapid-fire audio cues per shot: crisp, high-frequency laser zaps
                world.playSound(null, start.x, start.y, start.z,
                        SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS, 0.85F, 1.95F);
                world.playSound(null, start.x, start.y, start.z,
                        SoundEvents.ENTITY_ILLUSIONER_CAST_SPELL, SoundCategory.PLAYERS, 1.2F, 1.9F);
                world.playSound(null, start.x, start.y, start.z,
                        SoundEvents.ITEM_TRIDENT_THROW, SoundCategory.PLAYERS, 0.9F, 1.8F);

                fireBeamTowardTarget(
                        world,
                        caster,
                        start,
                        direction,
                        32,       // maxRange
                        0,        // delay (0 ticks = instant beam creation per salvo shot)
                        6,        // durationTicks (fast 6-tick laser burst)
                        0.22F,    // beamRadius (thinner needle beam)
                        0.60F,    // damageRadius
                        trueDamage,
                        0.60F,    // tunnelRadius
                        1.1F,     // impactRadius
                        1.90F + (world.random.nextFloat() * 0.15F), // soundPitch
                        0.04F,    // knockbackHoriz (gentle suppression, keeps target in firing line)
                        0.0F,     // knockbackVert (no vertical launch)
                        true      // bypassInvulnerability so rapid salvo beams all register damage
                );
            };

            if (shotIndex == 0) {
                shotAction.run(); // Immediate shot 0
            } else {
                DelayedServerEffects.delay(shotIndex * DELAY_BETWEEN_BEAMS, shotAction);
            }
        }
    }

    /**
     * Used by bosses (e.g. Methode) to cast a multi-angle Converging Zoltraak pincer attack.
     * Immediately locks the target's current coordinate as each circle is spawned.
     */
    public void castConvergingBarrage(World world, LivingEntity caster, ItemStack staff, LivingEntity target, int circleCount, int delayTicks) {
        if (world.isClient) return;

        float damageMultiplier = 1.0F;
        if (staff.getItem() instanceof StaffItem staffItem) {
            damageMultiplier = staffItem.getPowerMultiplier();
        }
        float convergingDamage = CONVERGING_BEAM_DAMAGE * damageMultiplier;

        Vec3d lockedTargetPos = (target != null && target.isAlive())
                ? target.getBoundingBox().getCenter()
                : resolveLockedTargetPoint(world, caster);

        caster.swingHand(Hand.MAIN_HAND, true);

        int clampedCount = Math.max(2, Math.min(MAX_CONVERGING_CIRCLES, circleCount));
        for (int i = 1; i <= clampedCount; i++) {
            spawnConvergingCircle(world, caster, lockedTargetPos, i, delayTicks, convergingDamage);
        }
    }

    /**
     * Resolves and locks the world coordinate that a newly spawned converging circle will aim at.
     * Because this coordinate is locked at circle spawn time, moving away during the 1-second charge window allows dodging.
     */
    public Vec3d resolveLockedTargetPoint(World world, LivingEntity caster) {
        if (caster instanceof MobEntity mob && mob.getTarget() != null && mob.getTarget().isAlive()) {
            return mob.getTarget().getBoundingBox().getCenter();
        }

        double maxDist = 34.0;
        Vec3d eyePos = caster.getEyePos();
        Vec3d look = caster.getRotationVec(1.0F).normalize();
        Vec3d maxEnd = eyePos.add(look.multiply(maxDist));

        // 1. Check block raycast first to cap entity search distance
        BlockHitResult blockHit = world.raycast(new RaycastContext(
                eyePos,
                maxEnd,
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                caster
        ));

        double effectiveDist = maxDist;
        Vec3d finalPoint = eyePos.add(look.multiply(22.0));
        if (blockHit.getType() != HitResult.Type.MISS) {
            effectiveDist = eyePos.distanceTo(blockHit.getPos());
            finalPoint = blockHit.getPos();
        }

        // 2. Check entity raycast along sightline (with generous 0.6 expansion for smooth aim lock)
        Vec3d entitySearchEnd = eyePos.add(look.multiply(effectiveDist));
        Box searchBox = caster.getBoundingBox().stretch(look.multiply(effectiveDist)).expand(1.5);
        EntityHitResult entityHit = ProjectileUtil.raycast(
                caster,
                eyePos,
                entitySearchEnd,
                searchBox,
                entity -> !entity.isSpectator() && entity.isAlive() && entity.canHit() && entity != caster,
                effectiveDist * effectiveDist
        );

        if (entityHit != null && entityHit.getEntity() != null) {
            Entity hitEntity = entityHit.getEntity();
            return hitEntity.getBoundingBox().getCenter();
        }

        return finalPoint;
    }

    /**
     * Spawns a single converging magic circle around the caster aimed at the locked target coordinate.
     * Circle 1 & 2 spawn wide to the caster's left and right sides so a single frontal hex shield cannot block both.
     * Circles 3, 4, and 5 spawn at randomized flanking offsets around the caster.
     */
    private void spawnConvergingCircle(World world, LivingEntity caster, Vec3d lockedTargetPos,
                                       int circleNumber, int delayTicks, float trueDamage) {
        Vec3d eyePos = caster.getEyePos();
        Vec3d toTarget = lockedTargetPos.subtract(eyePos);
        Vec3d forward = toTarget.lengthSquared() > 0.001 ? toTarget.normalize() : caster.getRotationVector().normalize();
        Vec3d horizForward = new Vec3d(forward.x, 0, forward.z);
        if (horizForward.lengthSquared() < 0.001) {
            horizForward = new Vec3d(1, 0, 0);
        } else {
            horizForward = horizForward.normalize();
        }
        Vec3d right = horizForward.crossProduct(new Vec3d(0, 1, 0)).normalize();
        Vec3d up = new Vec3d(0, 1, 0);

        double sideOffset;
        double upOffset;
        double forwardOffset;

        switch (circleNumber) {
            case 1 -> {
                // Wide Left Pincer Circle
                sideOffset = -3.2;
                upOffset = 0.25;
                forwardOffset = 0.4;
            }
            case 2 -> {
                // Wide Right Pincer Circle
                sideOffset = 3.2;
                upOffset = 0.25;
                forwardOffset = 0.4;
            }
            case 3 -> {
                // randomized high-left / upper arc
                sideOffset = -1.8 - world.random.nextDouble() * 2.0;
                upOffset = 1.6 + world.random.nextDouble() * 1.1;
                forwardOffset = -0.2 + world.random.nextDouble() * 0.8;
            }
            case 4 -> {
                // randomized high-right / upper arc
                sideOffset = 1.8 + world.random.nextDouble() * 2.0;
                upOffset = 1.6 + world.random.nextDouble() * 1.1;
                forwardOffset = -0.2 + world.random.nextDouble() * 0.8;
            }
            default -> {
                // Circle 5: Overhead crown / randomized wide halo position
                sideOffset = (world.random.nextDouble() - 0.5) * 2.4;
                upOffset = 2.4 + world.random.nextDouble() * 0.9;
                forwardOffset = -0.3 + world.random.nextDouble() * 0.6;
            }
        }

        Vec3d circleStart = eyePos
                .add(right.multiply(sideOffset))
                .add(up.multiply(upOffset))
                .add(horizForward.multiply(forwardOffset));

        // Lock firing direction immediately toward the target's position at the moment this circle was spawned
        Vec3d firingDir = lockedTargetPos.subtract(circleStart).normalize();

        // Audio & particle cues for summoning the magic circle
        float pitch = 1.35F + (circleNumber * 0.12F);
        world.playSound(null, circleStart.x, circleStart.y, circleStart.z,
                SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.PLAYERS, 1.5F, pitch);
        world.playSound(null, circleStart.x, circleStart.y, circleStart.z,
                SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.PLAYERS, 1.2F, pitch + 0.15F);

        if (world instanceof ServerWorld sw) {
            sw.spawnParticles(ParticleTypes.END_ROD, circleStart.x, circleStart.y, circleStart.z,
                    8, 0.25, 0.25, 0.25, 0.04);
            sw.spawnParticles(ParticleTypes.ELECTRIC_SPARK, circleStart.x, circleStart.y, circleStart.z,
                    6, 0.2, 0.2, 0.2, 0.06);
        }

        fireBeamTowardTarget(
                world,
                caster,
                circleStart,
                firingDir,
                38,           // maxRange
                delayTicks,   // synced delay so all circles fire together when the 1s window ends
                16,           // durationTicks
                0.35F,        // beamRadius
                0.85F,        // damageRadius
                trueDamage,
                0.75F,        // tunnelRadius
                1.4F,         // impactRadius
                1.15F,        // soundPitch
                0.25F,        // knockbackHoriz
                0.06F,        // knockbackVert
                true          // bypassInvulnerability so all simultaneous converging beams register damage
        );
    }

    @Override
    public Text getName() {
        return Text.translatable("yunosbosses.spell.killing_magic_barrage");
    }
}
