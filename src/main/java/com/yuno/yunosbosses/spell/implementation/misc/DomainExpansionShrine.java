package com.yuno.yunosbosses.spell.implementation.misc;

import com.yuno.yunosbosses.animation.ModAnimationIds;
import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.component.SpellComponent;
import com.yuno.yunosbosses.domain.clash.DomainClashManager;
import com.yuno.yunosbosses.entity.ModEntities;
import com.yuno.yunosbosses.entity.damage.ModDamageTypes;
import com.yuno.yunosbosses.entity.other.DomainShrineEntity;
import com.yuno.yunosbosses.entity.projectile.FlameArrowEntity;
import com.yuno.yunosbosses.item.custom.StaffItem;
import com.yuno.yunosbosses.network.FlameArrowChargePayload;
import com.yuno.yunosbosses.network.FlameArrowReleasePayload;
import com.yuno.yunosbosses.network.PlayerAnimationPayload;
import com.yuno.yunosbosses.particle.ModParticles;
import com.yuno.yunosbosses.sound.ModSounds;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.spell.SpellRarity;
import com.yuno.yunosbosses.util.ActiveBarrier;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.util.DelayedServerEffects;
import com.yuno.yunosbosses.util.SimpleDomainManager;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.particle.SimpleParticleType;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.GameRules;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class DomainExpansionShrine extends DomainExpansion {

    public static final Identifier SHRINE_TEXTURE = Identifier.of("yunosbosses", "textures/domain_expansion/shrine.png");
    private static final float ALT_CAST_TELEPORT_MANA = 10.0F;

    public DomainExpansionShrine(Identifier id, SpellRarity rarity) {
        super(id, castAnimation, rarity);
    }

    public static final Identifier castAnimation = ModAnimationIds.DOMAIN_EXPANSION_SHRINE_ANIM;


    @Override
    public Identifier getBarrierTexture() {
        return SHRINE_TEXTURE;
    }

    @Override
    public String getDomainDisplayName() {
        return "Malevolent Shrine";
    }

    public float getRadius(int chargeLevel, boolean isOpen) {
        if (isOpen) {
            return switch (chargeLevel) {
                case 2 -> 40.0F;
                case 3 -> 65.0F;
                default -> 25.0F;
            };
        } else {
            return switch (chargeLevel) {
                case 2 -> 24.0F;
                case 3 -> 32.0F;
                default -> 16.0F;
            };
        }
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff) {
        this.cast(world, caster, staff, 1);
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff, int chargeLevel) {
        if (world.isClient) return;

        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
            if (component.hasAltCastWindow(this)) {
                altCast(world, player, staff, 1);
                return;
            }
        }
        defaultCast(world, caster, staff, chargeLevel);
    }

    public void defaultCast(World world, LivingEntity caster, ItemStack staff, int chargeLevel) {
        if (!world.isClient && DomainClashManager.hasBurnout(caster.getUuid())) {
            int remainingSec = DomainClashManager.getBurnoutSeconds(caster.getUuid());
            if (caster instanceof PlayerEntity player) {
                player.sendMessage(Text.literal("\u00a7cCannot expand domain! Technique Burnout (" + remainingSec + "s remaining)\u00a7r"), true);
                world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                        SoundEvents.BLOCK_FIRE_EXTINGUISH, SoundCategory.PLAYERS, 1.0f, 0.8f);
            }
            return;
        }

        if (!world.isClient && DomainClashManager.hasDomainCastCooldown(caster.getUuid())) {
            int remainingSec = DomainClashManager.getDomainCastCooldownSeconds(caster.getUuid());
            if (caster instanceof PlayerEntity player) {
                player.sendMessage(Text.literal("\u00a7cDomain Expansion is on cooldown! (" + remainingSec + "s remaining)\u00a7r"), true);
                world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                        SoundEvents.BLOCK_FIRE_EXTINGUISH, SoundCategory.PLAYERS, 1.0f, 0.8f);
            }
            return;
        }

        if (!world.isClient && (DomainClashManager.isEntityClashing(caster.getUuid())
                || DomainClashManager.isEntityCastingPendingDomain(caster.getUuid()))) {
            return;
        }

        final boolean isOpenBarrier;
        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
            isOpenBarrier = player.isSneaking() && component.unlockedOpenDomain();
        } else {
            isOpenBarrier = isOpenBarrier();
        }

        if (chargeLevel == 3) {
            caster.getWorld().playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                    ModSounds.DOMAIN_EXPANSION_SHRINE_2, SoundCategory.NEUTRAL, 1.2f, 1.0f);
        } else {
            caster.getWorld().playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                    ModSounds.DOMAIN_EXPANSION_SHRINE_1, SoundCategory.NEUTRAL, 1.2f, 1.0f);
        }

        for (ServerPlayerEntity player : PlayerLookup.around((ServerWorld) world, caster.getPos(), 64)) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 110, 1));
        }

        startDomainExpansionCast(world, caster, getDomainDisplayName(), isOpenBarrier);

        float dynamicRadius = getRadius(chargeLevel, isOpenBarrier);

        DomainClashManager.registerDomainCast(
                (ServerWorld) world,
                caster,
                this,
                staff,
                dynamicRadius,
                isOpenBarrier,
                getDomainDisplayName(),
                chargeLevel,
                80,
                () -> finishDomainExpansionCast(world, caster, staff, dynamicRadius, isOpenBarrier, chargeLevel)
        );
    }

    public void altCast(World world, LivingEntity caster, ItemStack staff, int chargeLevel) {
        if (world.isClient) return;

        DomainShrineEntity targetShrine = null;
        for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS) {
            if (!barrier.isExpired()
                    && barrier.isInDimension(world.getRegistryKey())
                    && barrier.getOwnerUuid().equals(caster.getUuid())
                    && barrier.getDomainExpansion() == this) {
                Box searchBox = Box.from(barrier.getPosition()).expand(barrier.getRadius());
                List<DomainShrineEntity> shrines = world.getEntitiesByClass(
                        DomainShrineEntity.class,
                        searchBox,
                        Entity::isAlive
                );
                if (!shrines.isEmpty()) {
                    targetShrine = shrines.getFirst();
                    break;
                }
            }
        }

        if (targetShrine != null) {
            caster.requestTeleport(targetShrine.getX(), targetShrine.getY() + 6.6, targetShrine.getZ());
            caster.fallDistance = 0.0F;
            caster.setVelocity(Vec3d.ZERO);
            caster.velocityModified = true;
            world.playSound(null, targetShrine.getX(), targetShrine.getY() + 6.6, targetShrine.getZ(),
                    SoundEvents.ENTITY_PLAYER_TELEPORT, SoundCategory.PLAYERS, 1.0F, 1.2F);
        }

        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
            component.clearAltCastWindow(this);
        }
    }

    public static void triggerKaminoFinisher(World world, LivingEntity caster, ItemStack staff, int chargeLevel, ActiveBarrier barrier) {
        if (world.isClient) return;
        ServerWorld serverWorld = (ServerWorld) world;

        world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                ModSounds.FUGA, SoundCategory.PLAYERS, 2.8f, 0.96f);
        world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.PLAYERS, 2.0f, 0.72f);
        world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                SoundEvents.BLOCK_BLASTFURNACE_FIRE_CRACKLE, SoundCategory.PLAYERS, 2.2f, 0.82f);

        float potency = switch (chargeLevel) {
            case 2 -> 1.5F;
            case 3 -> 2.5F;
            default -> 1.0F;
        };
        if (staff.getItem() instanceof StaffItem staffItem) {
            potency *= staffItem.getPowerMultiplier();
        }
        final float finalPotency = potency;

        int chargeDurationTicks = 30;
        float domainRadius = barrier.getRadius();

        Identifier animId = ModAnimationIds.FLAME_ARROW_ANIM;
        FlameArrowChargePayload chargePayload = new FlameArrowChargePayload(
                caster.getUuid(),
                chargeDurationTicks,
                finalPotency,
                true,
                false
        );
        if (caster instanceof ServerPlayerEntity serverPlayer) {
            ServerPlayNetworking.send(serverPlayer, new PlayerAnimationPayload(caster.getUuid(), animId));
            ServerPlayNetworking.send(serverPlayer, chargePayload);
        }
        for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, caster.getPos(), 160)) {
            if (player != caster) {
                ServerPlayNetworking.send(player, new PlayerAnimationPayload(caster.getUuid(), animId));
                ServerPlayNetworking.send(player, chargePayload);
            }
        }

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
                Vec3d leftHand = eyePos.add(lookDir.multiply(0.92 + pushOut))
                        .add(rightDir.multiply(-0.26))
                        .add(upDir.multiply(-0.18));
                Vec3d fullPullPos = eyePos.add(lookDir.multiply(0.40))
                        .add(rightDir.multiply(0.24))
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

                // Dramatic atmospheric fuel-pull: pulverized domain dust, white ash & blazing embers streaming inward
                for (int p = 0; p < 10; p++) {
                    double pAngle = caster.getRandom().nextDouble() * Math.PI * 2.0;
                    double pDist = 3.5 + caster.getRandom().nextDouble() * 12.0;
                    double pY = (caster.getRandom().nextDouble() - 0.45) * 5.0;
                    Vec3d fuelOrigin = bowCenter.add(Math.cos(pAngle) * pDist, pY, Math.sin(pAngle) * pDist);
                    Vec3d suckVelocity = bowCenter.subtract(fuelOrigin).normalize().multiply(0.52);

                    if (p % 2 == 0) {
                        serverWorld.spawnParticles(ModParticles.FLAME_EMBER_PARTICLE,
                                fuelOrigin.x, fuelOrigin.y, fuelOrigin.z, 0,
                                suckVelocity.x, suckVelocity.y, suckVelocity.z, 0.42);
                    } else {
                        serverWorld.spawnParticles(ParticleTypes.WHITE_ASH,
                                fuelOrigin.x, fuelOrigin.y, fuelOrigin.z, 0,
                                suckVelocity.x, suckVelocity.y, suckVelocity.z, 0.28);
                    }
                }

                // Swirling updraft flames around caster's feet as furnace pressure peaks
                if (currentTick >= 8) {
                    for (int k = 0; k < 2; k++) {
                        double ringAngle = (currentTick * 0.45) + (k * Math.PI);
                        double ringRadius = 1.6 + (1.0 - drawProgress) * 1.4;
                        double fx = caster.getX() + Math.cos(ringAngle) * ringRadius;
                        double fz = caster.getZ() + Math.sin(ringAngle) * ringRadius;
                        serverWorld.spawnParticles(ParticleTypes.FLAME, fx, caster.getY() + 0.15, fz, 0, 0, 0.22, 0, 0.18);
                    }
                }

                // Escalating apocalyptic furnace audio curve (brief silent inhale ticks 27-29!)
                if (currentTick == 6 || currentTick == 12 || currentTick == 18) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.BLOCK_CAMPFIRE_CRACKLE, SoundCategory.PLAYERS, 1.3f, 0.95f + (currentTick * 0.025f));
                }
                if (currentTick == 15) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.BLOCK_BLASTFURNACE_FIRE_CRACKLE, SoundCategory.PLAYERS, 2.0f, 1.2f);
                }
                if (currentTick == 21) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.PLAYERS, 1.6f, 1.85f);
                }
                if (currentTick == 25) {
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.ITEM_FLINTANDSTEEL_USE, SoundCategory.PLAYERS, 1.4f, 1.25f);
                    world.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                            SoundEvents.ENTITY_BLAZE_SHOOT, SoundCategory.PLAYERS, 0.9f, 1.5f);
                }
            });
        }

        DelayedServerEffects.delay(chargeDurationTicks, () -> {
            if (!caster.isAlive()) return;
            Vec3d eyePos = caster.getEyePos();
            Vec3d lookDir = caster.getRotationVec(1.0F).normalize();
            Vec3d globalUp = new Vec3d(0, 1, 0);
            Vec3d rightDir = Math.abs(lookDir.y) > 0.99 ? new Vec3d(1, 0, 0) : lookDir.crossProduct(globalUp).normalize();
            Vec3d upDir = rightDir.crossProduct(lookDir).normalize();

            serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                    SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 3.6f, 1.35f);
            serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                    SoundEvents.ENTITY_ARROW_SHOOT, SoundCategory.PLAYERS, 2.8f, 0.45f);
            serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                    SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 3.6f, 0.85f);
            serverWorld.playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                    SoundEvents.ENTITY_WITHER_SHOOT, SoundCategory.PLAYERS, 2.0f, 0.65f);

            Vec3d muzzlePos = eyePos.add(lookDir.multiply(1.1)).add(rightDir.multiply(-0.18)).add(upDir.multiply(-0.14));
            FlameArrowReleasePayload releasePayload = new FlameArrowReleasePayload(
                    caster.getUuid(),
                    muzzlePos,
                    lookDir,
                    finalPotency,
                    true,
                    false
            );
            if (caster instanceof ServerPlayerEntity serverPlayer) {
                ServerPlayNetworking.send(serverPlayer, releasePayload);
            }
            for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, caster.getPos(), 160)) {
                if (player != caster) {
                    ServerPlayNetworking.send(player, releasePayload);
                }
            }

            serverWorld.spawnParticles(ModParticles.FLAME_SHOCKWAVE_PARTICLE, muzzlePos.x, muzzlePos.y, muzzlePos.z, 2, 0, 0, 0, 0);
            serverWorld.spawnParticles(ModParticles.FLAME_EMBER_PARTICLE, muzzlePos.x, muzzlePos.y, muzzlePos.z, 22, lookDir.x * 0.45, lookDir.y * 0.45, lookDir.z * 0.45, 0.25);

            Vec3d arrowSpawnPos = eyePos.add(lookDir.multiply(0.25));
            FlameArrowEntity arrow = new FlameArrowEntity(ModEntities.FLAME_ARROW, serverWorld, caster, finalPotency);
            arrow.setPosition(arrowSpawnPos.x, arrowSpawnPos.y, arrowSpawnPos.z);
            arrow.setVelocity(lookDir.multiply(2.3));
            arrow.setThermobaricFinisher(domainRadius);
            serverWorld.spawnEntity(arrow);
        });
    }

    @Override
    public Text getName() {
        return Text.translatable("yunosbosses.spell.domain_expansion_shrine");
    }

    @Override
    public boolean canBeCharged() {
        return true;
    }

    @Override
    public boolean canBeCharged(LivingEntity caster) {
        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
            if (component.hasAltCastWindow(this)) {
                return false;
            }
        }
        return canBeCharged();
    }

    @Override
    public float getManaCost(LivingEntity caster) {
        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
            if (component.hasAltCastWindow(this)) {
                return ALT_CAST_TELEPORT_MANA;
            }
        }
        return super.getManaCost(caster);
    }

    @Override
    public Text getManaCostTooltip(PlayerEntity player) {
        return Text.literal("Mana Cost: 250 (Domain) / 10 (Shrine Teleport)").formatted(Formatting.AQUA);
    }

    @Override
    public void appendVariantTooltips(PlayerEntity player, List<Text> tooltip) {
        boolean unlockedOpen = player != null && ModEntityComponents.SPELL_DATA.get(player).unlockedOpenDomain();
        if (unlockedOpen) {
            tooltip.add(Text.literal("\u2022 Sneak Cast: ").formatted(Formatting.GOLD)
                    .append(Text.literal("Expands an Open-Barrier Domain").formatted(Formatting.GRAY)));
        } else {
            tooltip.add(Text.literal("\u2022 Sneak Cast: ").formatted(Formatting.GOLD)
                    .append(Text.literal("Expands an Open-Barrier Domain ").formatted(Formatting.GRAY))
                    .append(Text.literal("(Locked)").formatted(Formatting.DARK_GRAY)));
        }
        tooltip.add(Text.literal("\u2022 Recast (Alt-Cast): ").formatted(Formatting.GOLD)
                .append(Text.literal("Teleports atop the central Shrine within 5s (10 Mana)").formatted(Formatting.GRAY)));
    }

    @Override
    public int getLifetimeTicks() {
        return 400;
    }

    @Override
    public int getLifetimeTicks(int chargeLevel) {
        return switch (chargeLevel) {
            case 2 -> 640; // 32 seconds
            case 3 -> 960; // 48 seconds
            default -> 400; // 20 seconds
        };
    }

    @Override
    public float getRadius() {
        return 25.0F;
    }

    @Override
    public void onDomainEffect(Entity affectedEntity, ActiveBarrier barrier) {
        if (affectedEntity instanceof LivingEntity living) {
            if (affectedEntity.age % 4 == 0) {
                ServerWorld serverWorld = (ServerWorld) affectedEntity.getWorld();
                Entity caster = serverWorld.getEntity(barrier.getOwnerUuid());

                // Exclude caster from sure-hit
                if (living.getUuid().equals(barrier.getOwnerUuid())) return;

                Vec3d center = barrier.getPosition();
                float radius = barrier.getRadius();
                double distToCenter = affectedEntity.getPos().distanceTo(center);

                // Lethal sure-hit tuned for ~10s survival with Prot 4 + Golden Apple:
                // Closed barrier: 2.0F per 4 ticks (10.0 raw DPS, 3.6 post-Prot4 DPS)
                // Open barrier: 2.6F at epicenter down to 1.8F at perimeter
                float damage;
                if (barrier.isOpenBarrier()) {
                    double distRatio = Math.max(0.0, Math.min(1.0, distToCenter / radius));
                    damage = (float) (2.6F - (distRatio * 0.8F));

                    if (distToCenter > 2.0 && distToCenter < radius) {
                        Vec3d inward = center.subtract(affectedEntity.getPos()).normalize().multiply(0.018);
                        affectedEntity.setVelocity(affectedEntity.getVelocity().add(inward.x, 0, inward.z));
                        affectedEntity.velocityModified = true;
                    }
                } else {
                    damage = 2.0F;
                }

                // Simple Domain protection check!
                if (SimpleDomainManager.isProtected(living)) {
                    SimpleDomainManager.onSureHitBlocked(serverWorld, living, damage);
                    return;
                }

                float pitch = 1.3f + (affectedEntity.getRandom().nextFloat() * 0.5f);
                affectedEntity.getWorld().playSound(null, affectedEntity.getX(), affectedEntity.getY(), affectedEntity.getZ(),
                        ModSounds.REELSEIDEN_HIT, SoundCategory.NEUTRAL, 1.0f, pitch);

                DamageSource source = ModDamageTypes.of(affectedEntity.getWorld(), ModDamageTypes.DOMAIN_EXPANSION, caster);

                living.timeUntilRegen = 0;
                affectedEntity.damage((ServerWorld) affectedEntity.getWorld(), source, damage);

                // Domain slashes charge the caster's Flame Arrow meter
                if (caster instanceof PlayerEntity player) {
                    SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
                    component.addMeter(ModSpells.SHRINE, 2);
                }

                SimpleParticleType[] particlePool = {
                        ModParticles.DISMANTLE_A_PARTICLE,
                        ModParticles.DISMANTLE_B_PARTICLE
                };

                Random rand = affectedEntity.getRandom();
                if (affectedEntity instanceof PlayerEntity) {
                    // Offset slashes tangentially around the torso/legs so first-person sightlines remain completely clear
                    double offsetAngle = rand.nextDouble() * Math.PI * 2.0;
                    double offsetDist = 0.45 + (rand.nextDouble() * 0.35);
                    double px = affectedEntity.getX() + Math.cos(offsetAngle) * offsetDist;
                    double py = affectedEntity.getY() + 0.35 + (rand.nextDouble() * 0.55);
                    double pz = affectedEntity.getZ() + Math.sin(offsetAngle) * offsetDist;

                    if (rand.nextBoolean()) {
                        serverWorld.spawnParticles(
                                ModParticles.SLASH_IMPACT_SCISSORS_PARTICLE,
                                px, py, pz,
                                1,
                                0.05, 0.05, 0.05,
                                0.0
                        );
                    } else {
                        SimpleParticleType particleType = particlePool[rand.nextInt(particlePool.length)];
                        serverWorld.spawnParticles(
                                particleType,
                                px, py, pz,
                                1,
                                0.08, 0.08, 0.08,
                                0.04
                        );
                    }

                    serverWorld.spawnParticles(
                            ParticleTypes.CRIT,
                            px, py, pz,
                            2,
                            0.12, 0.12, 0.12,
                            0.08
                    );
                } else {
                    Vec3d pos = affectedEntity.getBoundingBox().getCenter();
                    serverWorld.spawnParticles(
                            ModParticles.SLASH_IMPACT_SCISSORS_PARTICLE,
                            pos.x, pos.y, pos.z,
                            1,
                            0.15, 0.15, 0.15,
                            0.0
                    );

                    SimpleParticleType particleType = particlePool[rand.nextInt(particlePool.length)];
                    serverWorld.spawnParticles(
                            particleType,
                            pos.x, pos.y, pos.z,
                            1,
                            0.2, 0.2, 0.2,
                            0.05
                    );

                    serverWorld.spawnParticles(
                            ParticleTypes.CRIT,
                            pos.x, pos.y, pos.z,
                            2,
                            0.15, 0.15, 0.15,
                            0.1
                    );
                }
            }
        }
    }

    @Override
    public void onDomainCreated(ServerWorld world, LivingEntity caster, Vec3d barrierCenter) {
        Vec3d forwardVec = Vec3d.fromPolar(0.0F, caster.getYaw()).normalize();
        double spawnX = caster.getX() - (forwardVec.x * 1.5);
        double spawnY = caster.getY();
        double spawnZ = caster.getZ() - (forwardVec.z * 1.5);

        BlockPos shrineCenter = BlockPos.ofFloored(spawnX, spawnY, spawnZ);

        int clearRadius = 4;
        int clearHeight = 10;

        for (int x = -clearRadius; x <= clearRadius; x++) {
            for (int y = 0; y < clearHeight; y++) {
                for (int z = -clearRadius; z <= clearRadius; z++) {
                    if ((x * x) + (z * z) <= (clearRadius * clearRadius)) {
                        BlockPos targetPos = shrineCenter.add(x, y, z);
                        BlockState state = world.getBlockState(targetPos);

                        if (!state.isAir() && state.getHardness(world, targetPos) >= 0.0F) {
                            world.setBlockState(targetPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                        }
                    }
                }
            }
        }

        DomainShrineEntity shrine = new DomainShrineEntity(ModEntities.DOMAIN_SHRINE, world);
        shrine.refreshPositionAndAngles(spawnX, spawnY, spawnZ, caster.getYaw(), 0.0F);
        world.spawnEntity(shrine);

        for (int deg = 0; deg < 360; deg += 15) {
            double rad = Math.toRadians(deg);
            double px = spawnX + Math.cos(rad) * 4.5;
            double pz = spawnZ + Math.sin(rad) * 4.5;
            world.spawnParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, px, spawnY + 0.2, pz, 1, 0.1, 0.05, 0.1, 0.02);
            world.spawnParticles(ParticleTypes.POOF, px, spawnY + 0.2, pz, 2, 0.2, 0.1, 0.2, 0.05);
            world.spawnParticles(ParticleTypes.WHITE_ASH, px, spawnY + 0.5, pz, 3, 0.3, 0.3, 0.3, 0.04);
            world.spawnParticles(ParticleTypes.ASH, px, spawnY + 0.5, pz, 2, 0.3, 0.3, 0.3, 0.04);
        }

        if (caster instanceof PlayerEntity player) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(player);
            component.startAltCastWindow(this, 100);
        }
    }

    @Override
    public void onDomainRemoved(ServerWorld world, ActiveBarrier barrier) {
        Box searchBox = Box.from(barrier.getPosition()).expand(barrier.getRadius());

        List<DomainShrineEntity> shrines = world.getEntitiesByClass(
                DomainShrineEntity.class,
                searchBox,
                entity -> true
        );

        for (DomainShrineEntity shrine : shrines) {
            shrine.discard();
        }
    }

    private static final Map<Integer, int[][]> COLUMN_OFFSETS_CACHE = new ConcurrentHashMap<>();

    private static int[][] getOrCreateColumnOffsets(int radius) {
        return COLUMN_OFFSETS_CACHE.computeIfAbsent(radius, r -> {
            List<int[]> raw = new ArrayList<>();
            int rSq = r * r;
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + z * z <= rSq) {
                        raw.add(new int[]{x, z});
                    }
                }
            }
            int n = raw.size();
            int stride = 719;
            while (gcd(stride, n) != 1) {
                stride += 2;
            }

            int[][] permuted = new int[2][n];
            for (int i = 0; i < n; i++) {
                int[] coord = raw.get((i * stride) % n);
                permuted[0][i] = coord[0];
                permuted[1][i] = coord[1];
            }
            return permuted;
        });
    }

    private static int gcd(int a, int b) {
        while (b != 0) {
            int t = b;
            b = a % b;
            a = t;
        }
        return a;
    }

    private void spawnBlockPulverizeParticles(ServerWorld serverWorld, BlockPos targetPos, BlockState state,
                                              SimpleParticleType[] particlePool, Random rand) {
        serverWorld.spawnParticles(
                new BlockStateParticleEffect(ParticleTypes.BLOCK, state),
                targetPos.getX() + 0.5, targetPos.getY() + 0.5, targetPos.getZ() + 0.5,
                3, 0.2, 0.2, 0.2, 0.1
        );

        if (rand.nextInt(3) == 0) {
            serverWorld.spawnParticles(
                    ParticleTypes.POOF,
                    targetPos.getX() + 0.5, targetPos.getY() + 0.5, targetPos.getZ() + 0.5,
                    1, 0.1, 0.1, 0.1, 0.02
            );
        }

        if (rand.nextInt(3) == 0) {
            serverWorld.spawnParticles(
                    ParticleTypes.WHITE_ASH,
                    targetPos.getX() + 0.5, targetPos.getY() + 0.5, targetPos.getZ() + 0.5,
                    2, 0.15, 0.15, 0.15, 0.02
            );
        }

        if (rand.nextInt(2) == 0) {
            SimpleParticleType particleType = particlePool[rand.nextInt(particlePool.length)];
            serverWorld.spawnParticles(
                    particleType,
                    targetPos.getX() + 0.5, targetPos.getY() + 0.5, targetPos.getZ() + 0.5,
                    1, 0.2, 0.2, 0.2, 0.05
            );
        }
    }

    @Override
    public void onGlobalTick(World world, ActiveBarrier barrier) {
        if (world.isClient) return;

        ServerWorld serverWorld = (ServerWorld) world;

        int remainingTicks = barrier.getMaxTicks() - barrier.getCurrentTicks();
        if (remainingTicks <= 160 && !barrier.isFurnaceCueSent()) {
            barrier.setFurnaceCueSent(true);
            if (serverWorld.getPlayerByUuid(barrier.getOwnerUuid()) instanceof ServerPlayerEntity player) {
                world.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BLOCK_RESPAWN_ANCHOR_CHARGE, SoundCategory.PLAYERS, 1.2f, 1.4f);
                world.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BLOCK_BLASTFURNACE_FIRE_CRACKLE, SoundCategory.PLAYERS, 1.5f, 1.0f);
            }
        }

        Vec3d center = barrier.getPosition();
        float radius = barrier.getRadius();
        Random rand = world.getRandom();
        double floorY = center.getY() - 3.0;

        SimpleParticleType[] particlePool = {
                ModParticles.DISMANTLE_A_PARTICLE,
                ModParticles.DISMANTLE_B_PARTICLE
        };

        int spawnCount = Math.max(16, (int) (radius * 0.75f));
        for (int i = 0; i < spawnCount; i++) {
            double u = rand.nextDouble();
            double v = rand.nextDouble();

            double theta = u * 2.0 * Math.PI;
            double phi = Math.acos(2.0 * v - 1.0);

            double r = rand.nextDouble() * (radius - 1.0);

            double dx = r * Math.sin(phi) * Math.cos(theta);
            double dy = r * Math.sin(phi) * Math.sin(theta);
            double dz = r * Math.cos(phi);

            Vec3d spawnPos = center.add(dx, dy, dz);

            if (spawnPos.getY() >= floorY + 0.5) {
                int randomIndex = rand.nextInt(particlePool.length);
                SimpleParticleType particleType = particlePool[randomIndex];

                double vx = (rand.nextDouble() - 0.5) * 0.4;
                double vy = (rand.nextDouble() - 0.5) * 0.2;
                double vz = (rand.nextDouble() - 0.5) * 0.4;

                serverWorld.spawnParticles(
                        particleType,
                        spawnPos.x, spawnPos.y, spawnPos.z,
                        1,
                        vx, vy, vz,
                        0.15
                );
            }
        }

        int groundParticleCount = 5;
        DustParticleEffect fissureGlowDust = new DustParticleEffect(0xFF202E, 0.8f);
        for (int i = 0; i < groundParticleCount; i++) {
            double angle = rand.nextDouble() * 2.0 * Math.PI;
            double dist = 2.0 + rand.nextDouble() * (radius * 0.75 - 2.0);
            double gx = center.x + Math.cos(angle) * dist;
            double gz = center.z + Math.sin(angle) * dist;

            serverWorld.spawnParticles(
                    ParticleTypes.SMOKE,
                    gx, floorY + 0.25, gz,
                    1,
                    0.03, 0.05, 0.03,
                    0.01
            );

            if (rand.nextInt(2) == 0) {
                serverWorld.spawnParticles(
                        ModParticles.FLAME_EMBER_PARTICLE,
                        gx, floorY + 0.25, gz,
                        1,
                        0.03, 0.08, 0.03,
                        0.02
                );
            }

            serverWorld.spawnParticles(
                    fissureGlowDust,
                    gx, floorY + 0.2, gz,
                    1,
                    0.04, 0.04, 0.04,
                    0.0
            );
        }

        // Do NOT destroy blocks if MobGriefing is disabled
        if (!serverWorld.getGameRules().getBoolean(GameRules.DO_MOB_GRIEFING)) {
            return;
        }

        int radiusInt = Math.round(radius);
        int[][] offsets = getOrCreateColumnOffsets(radiusInt);
        int[] offsetsX = offsets[0];
        int[] offsetsZ = offsets[1];
        int totalColumns = offsetsX.length;

        int cursor = barrier.getDomainBlockCursor();
        int columnsToInspect = Math.min(totalColumns, Math.max(120, (int) (radius * 6.0f)));
        int maxBlocksThisTick = 400;

        int blocksBrokenThisTick = 0;
        int stepsProcessed = 0;

        for (int step = 0; step < columnsToInspect; step++) {
            if (blocksBrokenThisTick >= maxBlocksThisTick) {
                break;
            }
            stepsProcessed++;

            int idx = (cursor + step) % totalColumns;
            int colX = (int) Math.floor(center.x + offsetsX[idx]);
            int colZ = (int) Math.floor(center.z + offsetsZ[idx]);

            if (!serverWorld.isChunkLoaded(colX >> 4, colZ >> 4)) continue;

            BlockPos topPos = serverWorld.getTopPosition(Heightmap.Type.MOTION_BLOCKING, new BlockPos(colX, 0, colZ));
            int currentY = topPos.getY() - 1;

            if (currentY <= floorY) continue;

            int heightDiff = currentY - (int) floorY;
            int sliceDepth = Math.min(heightDiff, Math.max(8, heightDiff / 3));
            int blocksSlicedInColumn = 0;

            while (currentY > floorY && blocksSlicedInColumn < sliceDepth) {
                BlockPos targetPos = new BlockPos(colX, currentY, colZ);
                BlockState state = serverWorld.getBlockState(targetPos);

                if (!state.getFluidState().isEmpty()) {
                    serverWorld.setBlockState(targetPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                    currentY--;
                    blocksSlicedInColumn++;
                    blocksBrokenThisTick++;
                    if (blocksBrokenThisTick >= maxBlocksThisTick) break;
                    continue;
                }

                if (!state.isAir()) {
                    if (state.getHardness(serverWorld, targetPos) >= 0.0F) {
                        serverWorld.setBlockState(targetPos, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                        blocksBrokenThisTick++;
                        blocksSlicedInColumn++;

                        if (blocksSlicedInColumn == 1 || rand.nextInt(4) == 0) {
                            spawnBlockPulverizeParticles(serverWorld, targetPos, state, particlePool, rand);
                        }

                        if (blocksBrokenThisTick >= maxBlocksThisTick) break;
                    }
                    currentY--;
                } else {
                    currentY--;
                }
            }
        }

        barrier.setDomainBlockCursor((cursor + stepsProcessed) % totalColumns);

        if (blocksBrokenThisTick > 0 && barrier.getCurrentTicks() % 6 == 0) {
            serverWorld.playSound(null, center.x, floorY, center.z,
                    SoundEvents.BLOCK_STONE_BREAK, SoundCategory.BLOCKS, 1.4f, 0.75f + (rand.nextFloat() * 0.3f));
            serverWorld.playSound(null, center.x, floorY, center.z,
                    SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 1.2f, 0.85f + (rand.nextFloat() * 0.3f));
        }
    }
}
