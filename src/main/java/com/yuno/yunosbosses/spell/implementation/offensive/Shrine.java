package com.yuno.yunosbosses.spell.implementation.offensive;

import com.yuno.yunosbosses.animation.ModAnimationIds;
import com.yuno.yunosbosses.binding_vow.BindingVowManager;
import com.yuno.yunosbosses.binding_vow.BloodForManaBindingVow;
import com.yuno.yunosbosses.binding_vow.ModBindingVows;
import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.component.SpellComponent;
import com.yuno.yunosbosses.entity.ModEntities;
import com.yuno.yunosbosses.entity.YunosBossEntity;
import com.yuno.yunosbosses.entity.damage.ModDamageTypes;
import com.yuno.yunosbosses.entity.other.DomainShrineEntity;
import com.yuno.yunosbosses.entity.projectile.FlameArrowEntity;
import com.yuno.yunosbosses.item.custom.StaffItem;
import com.yuno.yunosbosses.network.FlameArrowChargePayload;
import com.yuno.yunosbosses.network.FlameArrowReleasePayload;
import com.yuno.yunosbosses.network.PlayerAnimationPayload;
import com.yuno.yunosbosses.particle.ModParticles;
import com.yuno.yunosbosses.sound.ModSounds;
import com.yuno.yunosbosses.spell.InnateHudData;
import com.yuno.yunosbosses.spell.Spell;
import com.yuno.yunosbosses.spell.SpellRarity;
import com.yuno.yunosbosses.spell.implementation.misc.DomainExpansionShrine;
import com.yuno.yunosbosses.util.ActiveBarrier;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.util.BossCombatHelper;
import com.yuno.yunosbosses.util.DelayedServerEffects;
import com.yuno.yunosbosses.util.SpellCastHelper;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Shrine extends Spell {

    private static final float DISMANTLE_MANA = 50.0F;
    private static final float FLAME_ARROW_MANA = 80.0F;

    public Shrine(Identifier id, SpellRarity rarity) {
        super(id, true, rarity, true);
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff) {
        this.cast(world, caster, staff, 1);
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff, int chargeLevel) {
        if (world.isClient) return;

        SpellComponent component = ModEntityComponents.SPELL_DATA.get(caster);

        float potency = switch (chargeLevel) {
            case 2 -> 1.5F; // Charge level 2 = 150% potency
            case 3 -> 3.0F; // Charge level 3 = 300% potency
            default -> 1.0F; // Charge level 1 (Instant) = Base potency
        };

        if (caster.isSneaking()) {
            // Flame Arrow ALWAYS requires 100% meter to unlock!
            if (component.getMeter(this) < 100) {
                if (caster instanceof PlayerEntity player) {
                    player.sendMessage(Text.literal("\u00a7cDivine Flame is sealed! Requires 100% Open meter.\u00a7r"), true);
                    // Only refund Dismantle's base mana if Blood for Mana is not active
                    // (SpellCastHelper already blocks sneak-casting with <100% meter before deducting Flame Arrow mana)
                    if (!BindingVowManager.hasVow(player, BloodForManaBindingVow.ID)) {
                        ModEntityComponents.MANA.get(caster).addMana(DISMANTLE_MANA);
                    }
                }
                return;
            }

            // If this cast started as a charged Dismantle and transitioned into Flame Arrow mid-charge,
            // charge the remaining mana cost up to FLAME_ARROW_MANA; fall back to Dismantle if unaffordable.
            Float chargedManaSpent = StaffItem.getActiveReleaseManaSpent(caster.getUuid());
            if (chargedManaSpent != null && caster instanceof PlayerEntity player) {
                float remainingCost = FLAME_ARROW_MANA - chargedManaSpent;
                if (remainingCost > 0.0F && !SpellCastHelper.consumeManaOrHealth(player, remainingCost, false)) {
                    if (!player.isAlive()) {
                        return;
                    }
                    component.addMeter(this, 10);
                    fireDismantle(world, caster, staff, potency);
                    return;
                }
            }

            boolean hasFurnaceVow = BindingVowManager.hasVow(caster, ModBindingVows.FURNACE);

            ActiveBarrier activeBarrier = BarrierManager.getActiveDomainBarrier(caster.getUuid(), world.getRegistryKey());
            boolean insideShrineDomain = activeBarrier != null &&
                    activeBarrier.getDomainExpansion() instanceof DomainExpansionShrine &&
                    activeBarrier.getPosition().distanceTo(caster.getPos()) <= activeBarrier.getRadius();

            int remainingTicks = activeBarrier != null ? (activeBarrier.getMaxTicks() - activeBarrier.getCurrentTicks()) : 0;
            boolean isFinisherWindow = insideShrineDomain && remainingTicks <= 160 && remainingTicks > 0;

            component.setMeter(this, 0);

            // Flame Arrow and Kamino Finisher are never chargeable and always fire at Charge Level 1 (1.0F potency)
            if (hasFurnaceVow && isFinisherWindow) {
                // Thermobaric finisher unlocked with Furnace Binding Vow during the domain finisher window
                DomainExpansionShrine.triggerKaminoFinisher(world, caster, staff, 1, activeBarrier);
            } else {
                // With Furnace Vow outside the domain finisher window, Flame Arrow loses all AOE (single-target direct hit only).
                // Without Furnace Vow, it maintains its standard high-damage AOE whether inside or outside the domain.
                boolean singleTargetOnly = hasFurnaceVow;
                shootFlameArrow(world, caster, staff, 1.0F, singleTargetOnly);
            }
        } else {
            component.addMeter(this, 10);
            fireDismantle(world, caster, staff, potency);
        }
    }

    public void shootFlameArrow(World world, LivingEntity caster, ItemStack staff) {
        shootFlameArrow(world, caster, staff, 1.0F, false);
    }

    public void shootFlameArrow(World world, LivingEntity caster, ItemStack staff, float potency) {
        shootFlameArrow(world, caster, staff, potency, false);
    }

    public void shootFlameArrow(World world, LivingEntity caster, ItemStack staff, float potency, boolean singleTargetOnly) {
        if (world.isClient) return;
        ServerWorld serverWorld = (ServerWorld) world;

        // Fuga sound effect
        world.playSound(null, caster.getX(), caster.getY(), caster.getZ(), ModSounds.FUGA, SoundCategory.NEUTRAL, 1.15f, 1.0f + (caster.getRandom().nextFloat() * 0.16f - 0.08f));

        // Apply staff power multiplier if using a staff
        float finalPotency = potency;
        if (staff.getItem() instanceof StaffItem staffItem) {
            finalPotency *= staffItem.getPowerMultiplier();
        }
        final float effectivePotency = finalPotency;

        int chargeDurationTicks = 30;

        // 1. Trigger player drawing animation & client-side 3D Flame Bow/Arrow VFX across nearby clients and caster
        Identifier animId = ModAnimationIds.FLAME_ARROW_ANIM;
        FlameArrowChargePayload chargePayload = new FlameArrowChargePayload(
                caster.getUuid(),
                chargeDurationTicks,
                effectivePotency,
                false,
                singleTargetOnly
        );
        if (caster instanceof ServerPlayerEntity serverPlayer) {
            ServerPlayNetworking.send(serverPlayer, new PlayerAnimationPayload(caster.getUuid(), animId));
            ServerPlayNetworking.send(serverPlayer, chargePayload);
        }
        for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, caster.getPos(), 128)) {
            if (player != caster) {
                ServerPlayNetworking.send(player, new PlayerAnimationPayload(caster.getUuid(), animId));
                ServerPlayNetworking.send(player, chargePayload);
            }
        }

        // 2. Play initial fire ignition audio
        world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 1.4f, 0.68f);
        world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.BLOCK_BLASTFURNACE_FIRE_CRACKLE, SoundCategory.PLAYERS, 1.7f, 1.05f);

        // 3. Extended Drawing sequence: 30 ticks (subtle converging embers + escalating acoustic tension)
        for (int t = 1; t <= chargeDurationTicks; t++) {
            final int currentTick = t;
            DelayedServerEffects.delay(t, () -> {
                if (!caster.isAlive()) return;

                Vec3d eyePos = caster.getEyePos();
                Vec3d lookDir = caster.getRotationVec(1.0F);

                Vec3d globalUp = new Vec3d(0, 1, 0);
                Vec3d rightDir = Math.abs(lookDir.y) > 0.99 ? new Vec3d(1, 0, 0) : lookDir.crossProduct(globalUp).normalize();
                Vec3d upDir = rightDir.crossProduct(lookDir).normalize();

                double pushOut = Math.min(1.0, (double) currentTick / 22.0) * 0.14;
                Vec3d leftHand = eyePos.add(lookDir.multiply(0.88 + pushOut))
                        .add(rightDir.multiply(-0.26))
                        .add(upDir.multiply(-0.18));
                Vec3d fullPullPos = eyePos.add(lookDir.multiply(0.42))
                        .add(rightDir.multiply(0.22))
                        .add(upDir.multiply(-0.18));

                double drawProgress;
                if (currentTick <= 5) {
                    drawProgress = 0.0;
                } else if (currentTick <= 23) {
                    double raw = (double) (currentTick - 5) / 18.0;
                    drawProgress = Math.sin(raw * Math.PI / 2.0);
                } else {
                    drawProgress = 1.0;
                }

                Vec3d bowCenter = leftHand.lerp(fullPullPos, 0.35 * drawProgress);

                // Inward-spiraling ambient embers converging into the 3D rendered flame bow (lightweight so 1st-person view stays crisp)
                if (currentTick >= 4 && currentTick <= 28) {
                    int emberBursts = currentTick >= 20 ? 3 : 2;
                    for (int i = 0; i < emberBursts; i++) {
                        double angle = caster.getRandom().nextDouble() * Math.PI * 2.0;
                        double radius = 0.75 + caster.getRandom().nextDouble() * 1.1;
                        Vec3d spawnPos = bowCenter
                                .add(rightDir.multiply(Math.cos(angle) * radius))
                                .add(upDir.multiply(Math.sin(angle) * radius))
                                .add(lookDir.multiply((caster.getRandom().nextDouble() - 0.3) * 0.5));
                        Vec3d inwardVel = bowCenter.subtract(spawnPos).normalize().multiply(0.24);
                        serverWorld.spawnParticles(ModParticles.FLAME_EMBER_PARTICLE,
                                spawnPos.x, spawnPos.y, spawnPos.z, 0,
                                inwardVel.x, inwardVel.y, inwardVel.z, 0.28);
                    }
                }

                // Ground updraft heat embers around caster's feet at higher draw tension
                if (currentTick >= 12 && currentTick % 2 == 0) {
                    double feetAngle = caster.getRandom().nextDouble() * Math.PI * 2.0;
                    double feetDist = 0.8 + caster.getRandom().nextDouble() * 1.2;
                    double fx = caster.getX() + Math.cos(feetAngle) * feetDist;
                    double fz = caster.getZ() + Math.sin(feetAngle) * feetDist;
                    serverWorld.spawnParticles(ParticleTypes.FLAME, fx, caster.getY() + 0.1, fz, 0, 0.0, 0.16, 0.0, 0.15);
                }

                // Escalating furnace audio curve (brief silent inhale ticks 27-29 before release!)
                if (currentTick == 6 || currentTick == 12 || currentTick == 18) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.BLOCK_CAMPFIRE_CRACKLE, SoundCategory.PLAYERS, 1.0f, 1.05f + (currentTick * 0.025f));
                }
                if (currentTick == 16) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.BLOCK_BLASTFURNACE_FIRE_CRACKLE, SoundCategory.PLAYERS, 1.4f, 1.35f);
                }
                if (currentTick == 21) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.PLAYERS, 0.85f, 1.65f);
                }
                if (currentTick == 25) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.ITEM_FLINTANDSTEEL_USE, SoundCategory.PLAYERS, 1.0f, 1.35f);
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.ENTITY_BLAZE_SHOOT, SoundCategory.PLAYERS, 0.55f, 1.65f);
                }
            });
        }

        // 4. Launch at tick 30 (1.5s)!
        DelayedServerEffects.delay(chargeDurationTicks, () -> {
            if (!caster.isAlive()) return;
            launchFlameArrow(serverWorld, caster, effectivePotency, singleTargetOnly);
        });
    }

    public void launchFlameArrow(ServerWorld serverWorld, LivingEntity caster, float potency, boolean singleTargetOnly) {
        Vec3d eyePos = caster.getEyePos();
        Vec3d lookDir = caster.getRotationVec(1.0F).normalize();
        Vec3d globalUp = new Vec3d(0, 1, 0);
        Vec3d rightDir = Math.abs(lookDir.y) > 0.99 ? new Vec3d(1, 0, 0) : lookDir.crossProduct(globalUp).normalize();
        Vec3d upDir = rightDir.crossProduct(lookDir).normalize();

        // 1. Powerful layered launch sounds (sharp snap + heavy bow twang + roaring fire jet + supersonic air tear)
        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 2.4f, 1.48f);
        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.ENTITY_ARROW_SHOOT, SoundCategory.PLAYERS, 2.2f, 0.48f);
        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 2.8f, 0.95f);
        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.ENTITY_WITHER_SHOOT, SoundCategory.PLAYERS, 1.4f, 0.72f);

        // 2. Broadcast client release muzzle VFX + launch camera recoil & FOV snap-out
        Vec3d muzzlePos = eyePos.add(lookDir.multiply(1.05)).add(rightDir.multiply(-0.18)).add(upDir.multiply(-0.14));
        FlameArrowReleasePayload releasePayload = new FlameArrowReleasePayload(
                caster.getUuid(),
                muzzlePos,
                lookDir,
                potency,
                false,
                singleTargetOnly
        );
        if (caster instanceof ServerPlayerEntity serverPlayer) {
            ServerPlayNetworking.send(serverPlayer, releasePayload);
        }
        for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, caster.getPos(), 128)) {
            if (player != caster) {
                ServerPlayNetworking.send(player, releasePayload);
            }
        }

        // 3. Custom fiery muzzle particles forward
        serverWorld.spawnParticles(ModParticles.FLAME_SHOCKWAVE_PARTICLE, muzzlePos.x, muzzlePos.y, muzzlePos.z, 1, 0, 0, 0, 0);
        serverWorld.spawnParticles(ModParticles.FLAME_EMBER_PARTICLE, muzzlePos.x, muzzlePos.y, muzzlePos.z, 16, lookDir.x * 0.35, lookDir.y * 0.35, lookDir.z * 0.35, 0.18);
        serverWorld.spawnParticles(ParticleTypes.FLAME, muzzlePos.x, muzzlePos.y, muzzlePos.z, 12, lookDir.x * 0.45, lookDir.y * 0.45, lookDir.z * 0.45, 0.28);

        // 4. Spawn the Flame Arrow projectile directly along the sightline
        Vec3d arrowSpawnPos = eyePos.add(lookDir.multiply(0.2));
        FlameArrowEntity arrow = new FlameArrowEntity(ModEntities.FLAME_ARROW, serverWorld, caster, potency);
        arrow.setPosition(arrowSpawnPos.x, arrowSpawnPos.y, arrowSpawnPos.z);
        arrow.setVelocity(lookDir.multiply(2.1));
        arrow.setSingleTargetOnly(singleTargetOnly);
        serverWorld.spawnEntity(arrow);
    }

    /**
     * Sukuna's Kai Technique (Dismantle)
     * High-velocity razor-sharp flying crescent shockwave that cleaves through targets and the environment.
     */
    public void fireDismantle(World world, LivingEntity caster, ItemStack staff, float potency) {
        if (world.isClient) return;
        ServerWorld serverWorld = (ServerWorld) world;

        caster.swingHand(Hand.MAIN_HAND, true);

        if (potency >= 2.5F) {
            int slashCount = 4;
            fireSingleDismantle(serverWorld, caster, staff, potency, 0, slashCount); // Horizontal (-)
            DelayedServerEffects.delay(2, () -> {
                if (caster.isAlive()) fireSingleDismantle(serverWorld, caster, staff, potency, 1, slashCount); // Vertical (|)
            });
            DelayedServerEffects.delay(4, () -> {
                if (caster.isAlive()) fireSingleDismantle(serverWorld, caster, staff, potency, 2, slashCount); // Diagonal (/)
            });
            DelayedServerEffects.delay(6, () -> {
                if (caster.isAlive()) fireSingleDismantle(serverWorld, caster, staff, potency, 3, slashCount); // Diagonal (\)
            });
        } else if (potency >= 1.4F) {
            int slashCount = 2;
            fireSingleDismantle(serverWorld, caster, staff, potency, 2, slashCount); // Diagonal (/)
            DelayedServerEffects.delay(2, () -> {
                if (caster.isAlive()) fireSingleDismantle(serverWorld, caster, staff, potency, 3, slashCount); // Diagonal (\)
            });
        } else {
            int orientation = caster.getRandom().nextInt(4);
            fireSingleDismantle(serverWorld, caster, staff, potency, orientation, 1);
        }
    }

    public void fireSingleDismantle(ServerWorld serverWorld, LivingEntity caster, ItemStack staff, float potency, int orientation, int slashCount) {
        fireSingleDismantleTowards(serverWorld, caster, staff, caster.getRotationVec(1.0F), potency, orientation, slashCount);
    }

    public void fireSingleDismantleTowards(ServerWorld serverWorld, LivingEntity caster, ItemStack staff, Vec3d targetLookDir, float potency, int orientation, int slashCount) {
        Vec3d eyePos = caster.getEyePos();
        Vec3d lookDir = targetLookDir.normalize();

        Vec3d globalUp = new Vec3d(0, 1, 0);
        Vec3d rightDir = Math.abs(lookDir.y) > 0.99 ? new Vec3d(1, 0, 0) : lookDir.crossProduct(globalUp).normalize();
        Vec3d upDir = rightDir.crossProduct(lookDir).normalize();

        Vec3d slashAxis = switch (orientation) {
            case 0 -> rightDir; // Horizontal (-)
            case 1 -> upDir;    // Vertical (|)
            case 2 -> rightDir.add(upDir).normalize(); // Diagonal (/)
            case 3 -> rightDir.subtract(upDir).normalize(); // Diagonal (\)
            default -> rightDir;
        };

        float slashWidth = 5.5f * Math.min(potency, 2.2f);
        float maxDistance = 22.0f + (5.0f * potency);
        float baseDamage = 18.0f;
        float damageMultiplier = potency;
        if (staff.getItem() instanceof StaffItem staffItem) {
            damageMultiplier *= staffItem.getPowerMultiplier();
        }
        float trueDamage = (baseDamage * damageMultiplier) / slashCount;
        int penetrationDepth = Math.max(2, (int) (4 * potency));

        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.8f, 1.3f + (caster.getRandom().nextFloat() * 0.2f));
        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.ITEM_TRIDENT_THROW, SoundCategory.PLAYERS, 1.4f, 1.85f);
        serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                ModSounds.REELSEIDEN_HIT, SoundCategory.PLAYERS, 1.2f, 1.45f);

        Vec3d muzzlePos = eyePos.add(lookDir.multiply(0.8));
        serverWorld.spawnParticles(ParticleTypes.SWEEP_ATTACK, muzzlePos.x, muzzlePos.y, muzzlePos.z, 1, 0, 0, 0, 0);
        serverWorld.spawnParticles(ParticleTypes.ELECTRIC_SPARK, muzzlePos.x, muzzlePos.y, muzzlePos.z, 4, 0.1, 0.1, 0.1, 0.05);

        double stepDistance = 4.0;
        int totalSteps = (int) Math.ceil(maxDistance / stepDistance);

        Set<Entity> hitEntities = new HashSet<>();
        Set<BlockPos> brokenBlocks = new HashSet<>();
        boolean[] barrierBlocked = new boolean[]{false};

        for (int step = 0; step < totalSteps; step++) {
            final int currentStep = step;
            double startD = currentStep * stepDistance;
            double endD = Math.min(maxDistance, (currentStep + 1) * stepDistance);

            if (currentStep == 0) {
                executeSlashStep(serverWorld, caster, eyePos, lookDir, slashAxis, slashWidth, startD, endD,
                        trueDamage, penetrationDepth, hitEntities, brokenBlocks, barrierBlocked);
            } else {
                DelayedServerEffects.delay(currentStep, () -> {
                    if (!caster.isAlive() || barrierBlocked[0]) return;
                    executeSlashStep(serverWorld, caster, eyePos, lookDir, slashAxis, slashWidth, startD, endD,
                            trueDamage, penetrationDepth, hitEntities, brokenBlocks, barrierBlocked);
                });
            }
        }
    }

    private void executeSlashStep(ServerWorld serverWorld, LivingEntity caster, Vec3d eyePos, Vec3d lookDir,
                                  Vec3d slashAxis, float slashWidth, double startD, double endD,
                                  float trueDamage, int penetrationDepth,
                                  Set<Entity> hitEntities, Set<BlockPos> brokenBlocks, boolean[] barrierBlocked) {
        if (barrierBlocked[0]) return;

        double midD = (startD + endD) * 0.5;
        Vec3d centerPos = eyePos.add(lookDir.multiply(midD));

        serverWorld.playSound(null, centerPos.x, centerPos.y, centerPos.z,
                SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.2f, 1.4f + (float) (midD * 0.015));

        if (serverWorld.getRandom().nextFloat() < 0.55f) {
            serverWorld.playSound(null, centerPos.x, centerPos.y, centerPos.z,
                    SoundEvents.ITEM_TRIDENT_THROW, SoundCategory.PLAYERS, 0.7f, 1.95f);
        }

        int sampleCount = Math.max(16, (int) (slashWidth * 3.5));
        double curveDepth = 1.35;

        for (int i = 0; i <= sampleCount; i++) {
            double t = ((double) i / sampleCount - 0.5) * slashWidth;
            double normT = (2.0 * t) / slashWidth;
            double forwardCurve = (1.0 - (normT * normT)) * curveDepth;

            Vec3d bladePoint = centerPos.add(slashAxis.multiply(t)).add(lookDir.multiply(forwardCurve));

            serverWorld.spawnParticles(ParticleTypes.CRIT, bladePoint.x, bladePoint.y, bladePoint.z, 1, 0, 0, 0, 0);

            if (i % 2 == 0) {
                serverWorld.spawnParticles(ParticleTypes.ELECTRIC_SPARK, bladePoint.x, bladePoint.y, bladePoint.z, 1, 0.02, 0.02, 0.02, 0.01);
            }

            if (i % 4 == 0) {
                serverWorld.spawnParticles(ParticleTypes.SWEEP_ATTACK, bladePoint.x, bladePoint.y, bladePoint.z, 1, 0, 0, 0, 0);
            }

            if (i % 3 == 0) {
                Vec3d wakePos = bladePoint.subtract(lookDir.multiply(0.45));
                serverWorld.spawnParticles(ParticleTypes.WHITE_SMOKE, wakePos.x, wakePos.y, wakePos.z, 1,
                        -lookDir.x * 0.06, -lookDir.y * 0.06, -lookDir.z * 0.06, 0.02);
            }
        }

        int rayCount = Math.max(12, (int) (slashWidth * 3.0));
        int blocksBrokenThisStep = 0;

        for (int r = 0; r <= rayCount; r++) {
            if (barrierBlocked[0]) break;

            double offset = ((double) r / rayCount - 0.5) * slashWidth;
            double normR = (2.0 * offset) / slashWidth;
            double forwardCurve = (1.0 - (normR * normR)) * curveDepth;

            Vec3d rayStart = eyePos.add(slashAxis.multiply(offset)).add(lookDir.multiply(forwardCurve));
            int hitObjects = 0;

            for (double d = startD; d <= endD; d += 0.35) {
                Vec3d currentPos = rayStart.add(lookDir.multiply(d));

                boolean hitBarrier = false;
                for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS) {
                    if (barrier.isExpired() || !barrier.isInDimension(serverWorld.getRegistryKey())) {
                        continue;
                    }
                    boolean isSphere = barrier.getDirection().equals(Vec3d.ZERO);
                    if (!isSphere && barrier.getOwnerUuid().equals(caster.getUuid())) {
                        continue;
                    }

                    if (isSphere) {
                        double dist = currentPos.distanceTo(barrier.getPosition());
                        if (dist <= barrier.getRadius() + 0.5 && dist >= barrier.getRadius() - 0.5) {
                            hitBarrier = true;
                            break;
                        }
                    } else {
                        Box hexBox = Box.from(barrier.getPosition()).expand(0.8F);
                        if (hexBox.contains(currentPos)) {
                            hitBarrier = true;
                            break;
                        }
                    }
                }

                if (hitBarrier) {
                    serverWorld.playSound(null, currentPos.x, currentPos.y, currentPos.z,
                            SoundEvents.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1.2F, 1.5F);
                    serverWorld.spawnParticles(ParticleTypes.CRIT, currentPos.x, currentPos.y, currentPos.z, 4, 0.1, 0.1, 0.1, 0.1);
                    serverWorld.spawnParticles(ModParticles.DISMANTLE_B_PARTICLE, currentPos.x, currentPos.y, currentPos.z, 1, 0, 0, 0, 0);
                    barrierBlocked[0] = true;
                    break;
                }

                Box checkBox = new Box(currentPos.x - 0.45, currentPos.y - 0.45, currentPos.z - 0.45,
                        currentPos.x + 0.45, currentPos.y + 0.45, currentPos.z + 0.45);
                List<Entity> entitiesNear = serverWorld.getOtherEntities(caster, checkBox);

                for (Entity entity : entitiesNear) {
                    if (entity instanceof DomainShrineEntity) continue;

                    if (entity instanceof LivingEntity target && !hitEntities.contains(target)) {
                        hitEntities.add(target);

                        float multiplier = (hitObjects == 0) ? 1.0f : ((hitObjects == 1) ? 0.7f : 0.5f);
                        float finalDamage = trueDamage * multiplier;

                        if (caster instanceof YunosBossEntity) {
                            BossCombatHelper.applySignatureDamage(serverWorld, target, caster, finalDamage);
                        } else {
                            target.damage(serverWorld, ModDamageTypes.of(serverWorld, ModDamageTypes.CUTTING_MAGIC_SHALLOW, caster), finalDamage);
                        }

                        Vec3d targetCenter = target.getBoundingBox().getCenter();
                        serverWorld.spawnParticles(ModParticles.DISMANTLE_A_PARTICLE, targetCenter.x, targetCenter.y, targetCenter.z, 2, 0.2, 0.2, 0.2, 0);
                        serverWorld.spawnParticles(ModParticles.DISMANTLE_B_PARTICLE, targetCenter.x, targetCenter.y, targetCenter.z, 2, 0.2, 0.2, 0.2, 0);
                        serverWorld.spawnParticles(ModParticles.SLASH_IMPACT_SCISSORS_PARTICLE, targetCenter.x, targetCenter.y, targetCenter.z, 1, 0, 0, 0, 0);
                        serverWorld.spawnParticles(ParticleTypes.CRIT, targetCenter.x, targetCenter.y, targetCenter.z, 12, 0.25, 0.25, 0.25, 0.15);
                        serverWorld.spawnParticles(ParticleTypes.DAMAGE_INDICATOR, targetCenter.x, targetCenter.y, targetCenter.z, 5, 0.2, 0.2, 0.2, 0.1);

                        serverWorld.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                                ModSounds.REELSEIDEN_HIT, SoundCategory.PLAYERS, 1.4f, 1.15f + caster.getRandom().nextFloat() * 0.25f);
                        serverWorld.playSound(null, targetCenter.x, targetCenter.y, targetCenter.z,
                                SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 1.5f, 1.2f);

                        hitObjects++;
                    }
                }

                if (hitObjects >= penetrationDepth) break;

                BlockPos bPos = BlockPos.ofFloored(currentPos);
                if (!brokenBlocks.contains(bPos)) {
                    BlockState state = serverWorld.getBlockState(bPos);
                    if (!state.isAir() && state.getFluidState().isEmpty() && state.getHardness(serverWorld, bPos) >= 0.0F) {
                        brokenBlocks.add(bPos);
                        // Do NOT destroy blocks if MobGriefing is disabled
                        if (serverWorld.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) {
                            serverWorld.setBlockState(bPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                        }

                        serverWorld.spawnParticles(new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                                currentPos.x, currentPos.y, currentPos.z, 10, 0.25, 0.25, 0.25, 0.12);
                        serverWorld.spawnParticles(ParticleTypes.POOF, currentPos.x, currentPos.y, currentPos.z, 2, 0.2, 0.2, 0.2, 0.04);
                        serverWorld.spawnParticles(ParticleTypes.CRIT, currentPos.x, currentPos.y, currentPos.z, 2, 0.15, 0.15, 0.15, 0.05);

                        blocksBrokenThisStep++;
                        hitObjects++;
                    }
                }

                if (hitObjects >= penetrationDepth) break;
            }
        }

        if (blocksBrokenThisStep > 0) {
            serverWorld.playSound(null, centerPos.x, centerPos.y, centerPos.z,
                    SoundEvents.BLOCK_STONE_BREAK, SoundCategory.BLOCKS, 1.1f, 1.25f);
        }
    }

    @Override
    public Text getName() {
        return Text.translatable("yunosbosses.spell.shrine");
    }

    @Override
    public boolean canBeCharged() {
        return true;
    }

    @Override
    public boolean canBeCharged(LivingEntity caster) {
        return caster == null || !caster.isSneaking();
    }

    @Override
    public float getManaCost(LivingEntity caster) {
        if (caster != null && caster.isSneaking() && !caster.isUsingItem()) {
            return FLAME_ARROW_MANA;
        }
        return DISMANTLE_MANA;
    }

    @Override
    public Text getManaCostTooltip(PlayerEntity player) {
        return Text.literal("Mana Cost: 50 (Dismantle) / 80 (Flame Arrow)").formatted(Formatting.AQUA);
    }

    @Override
    public int getCooldownTicks(LivingEntity caster) {
        return 10;
    }

    @Override
    public void appendVariantTooltips(PlayerEntity player, List<Text> tooltip) {
        tooltip.add(Text.literal("\u2022 Normal Cast: ").formatted(Formatting.GOLD)
                .append(Text.literal("Fires Dismantle slashes (+10% Open meter)").formatted(Formatting.GRAY)));
        tooltip.add(Text.literal("\u2022 Sneak Cast: ").formatted(Formatting.GOLD)
                .append(Text.literal("Fires Divine Flame Arrow (Requires 100% Open meter)").formatted(Formatting.GRAY)));
    }

    @Override
    public InnateHudData getRightInnateHudData(PlayerEntity player, SpellComponent component) {
        boolean hasFurnaceVow = BindingVowManager.hasVow(player, ModBindingVows.FURNACE);
        int meter = component.getMeter(this);

        if (hasFurnaceVow) {
            ActiveBarrier activeBarrier;
            if (player.getWorld().isClient()) {
                activeBarrier = BarrierManager.getActiveClientBarrier(player.getUuid(), DomainExpansionShrine.SHRINE_TEXTURE);
            } else {
                ActiveBarrier serverBarrier = BarrierManager.getActiveDomainBarrier(player.getUuid(), player.getWorld().getRegistryKey());
                activeBarrier = (serverBarrier != null && serverBarrier.getDomainExpansion() instanceof DomainExpansionShrine)
                        ? serverBarrier : null;
            }
            if (activeBarrier != null) {
                int remaining = activeBarrier.getMaxTicks() - activeBarrier.getCurrentTicks();
                if (remaining <= 160 && remaining > 0) {
                    if (remaining > 135) {
                        return new InnateHudData("Furnace: Open", 0xFFFF2200);
                    } else {
                        int secondsLeft = (remaining + 19) / 20;
                        int color = meter >= 100 ? 0xFFFF2200 : 0xFFFF8800;
                        return new InnateHudData("Furnace: " + meter + "% (" + secondsLeft + "s)", color);
                    }
                }
            }
            int color = meter >= 100 ? 0xFFFF5500 : 0xFFFF8800;
            return new InnateHudData("Furnace: " + meter + "%", color);
        }

        int color = meter >= 100 ? 0xFFFF5500 : 0xFFFF8800;
        return new InnateHudData("Open: " + meter + "%", color);
    }
}
