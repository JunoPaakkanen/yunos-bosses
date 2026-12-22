package com.yuno.yunosbosses.entity.projectile;

import com.yuno.yunosbosses.entity.damage.ModDamageTypes;
import com.yuno.yunosbosses.entity.other.DomainShrineEntity;
import com.yuno.yunosbosses.network.FlameShockwavePayload;
import com.yuno.yunosbosses.particle.ModParticles;
import com.yuno.yunosbosses.util.ActiveBarrier;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.util.DelayedServerEffects;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.data.DataTracker;
import net.minecraft.entity.data.TrackedData;
import net.minecraft.entity.data.TrackedDataHandlerRegistry;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.List;
import java.util.Optional;

public class FlameArrowEntity extends ProjectileEntity {
    private static final TrackedData<Float> POTENCY = DataTracker.registerData(FlameArrowEntity.class, TrackedDataHandlerRegistry.FLOAT);
    private static final TrackedData<Boolean> THERMOBARIC = DataTracker.registerData(FlameArrowEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    private static final TrackedData<Boolean> SINGLE_TARGET = DataTracker.registerData(FlameArrowEntity.class, TrackedDataHandlerRegistry.BOOLEAN);
    public static final double MAX_RANGE = 100.0; // Strictly max 100 blocks travel distance

    private boolean hasDetonated = false;
    private Vec3d startPos = null;

    // --- Thermobaric Domain Finisher (Kamino / Furnace) Fields ---
    private boolean isThermobaricFinisher = false;
    private float domainRadius = 0.0f;

    // --- Binding Vow Restriction Field ---
    // Under the Furnace Binding Vow outside the domain finisher window,
    // Flame Arrow loses all AOE and only affects a single target directly hit.
    private boolean singleTargetOnly = false;

    public FlameArrowEntity(EntityType<? extends ProjectileEntity> entityType, World world) {
        super(entityType, world);
        this.setNoGravity(true);
    }

    public FlameArrowEntity(EntityType<? extends ProjectileEntity> entityType, World world, LivingEntity owner, float potency) {
        super(entityType, world);
        this.setOwner(owner);
        this.setPotency(potency);
        this.setNoGravity(true);
    }

    @Override
    protected void initDataTracker(DataTracker.Builder builder) {
        builder.add(POTENCY, 1.0f);
        builder.add(THERMOBARIC, false);
        builder.add(SINGLE_TARGET, false);
    }

    public float getPotency() {
        return this.dataTracker.get(POTENCY);
    }

    public void setPotency(float potency) {
        this.dataTracker.set(POTENCY, potency);
    }

    public void setThermobaricFinisher(float domainRadius) {
        this.isThermobaricFinisher = true;
        this.domainRadius = domainRadius;
        this.dataTracker.set(THERMOBARIC, true);
    }

    public boolean isSingleTargetOnly() {
        return this.getWorld().isClient() ? this.dataTracker.get(SINGLE_TARGET) : this.singleTargetOnly;
    }

    public void setSingleTargetOnly(boolean singleTargetOnly) {
        this.singleTargetOnly = singleTargetOnly;
        this.dataTracker.set(SINGLE_TARGET, singleTargetOnly);
    }

    public boolean isThermobaricFinisher() {
        return this.getWorld().isClient() ? this.dataTracker.get(THERMOBARIC) : this.isThermobaricFinisher;
    }

    @Override
    public void tick() {
        super.tick();

        if (this.hasDetonated) return;

        // Record spawn/start position for range calculation
        if (this.startPos == null) {
            this.startPos = this.getPos();
        }

        // 1. Check Max Range (100 blocks max) or lifetime: detonate if reached
        double traveled = this.getPos().distanceTo(this.startPos);
        if (traveled >= MAX_RANGE || this.age > 55) {
            if (!this.getWorld().isClient()) {
                if (this.singleTargetOnly) {
                    directHitMiss(this.getPos());
                } else {
                    detonate(this.getPos());
                }
            } else {
                this.discard();
            }
            return;
        }

        Vec3d prevPos = this.getPos();
        Vec3d velocity = this.getVelocity();
        Vec3d newPos = prevPos.add(velocity);

        // Check if next step would exceed max range
        if (newPos.distanceTo(this.startPos) > MAX_RANGE) {
            Vec3d dir = velocity.normalize();
            double remaining = Math.max(0.0, MAX_RANGE - traveled);
            Vec3d clampPos = prevPos.add(dir.multiply(remaining));
            this.setPosition(clampPos.x, clampPos.y, clampPos.z);
            if (!this.getWorld().isClient()) {
                if (this.singleTargetOnly) {
                    directHitMiss(clampPos);
                } else {
                    detonate(clampPos);
                }
            } else {
                this.discard();
            }
            return;
        }

        // Only server executes collision & detonation logic
        if (!this.getWorld().isClient()) {
            // 2. Barrier Interception Check (Defensive Magic: Hex Shields and Spheres)
            Vec3d barrierHitPos = checkBarrierCollision(prevPos, newPos);
            if (barrierHitPos != null) {
                this.getWorld().playSound(null, barrierHitPos.x, barrierHitPos.y, barrierHitPos.z,
                        SoundEvents.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1.5F, 1.2F);
                if (this.singleTargetOnly) {
                    directHitMiss(barrierHitPos);
                } else {
                    detonate(barrierHitPos);
                }
                return;
            }

            // 3. Solid Block Collision Check along trajectory
            BlockHitResult blockHit = this.getWorld().raycast(new RaycastContext(
                    prevPos, newPos,
                    RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE,
                    this
            ));

            Vec3d maxTraveled = (blockHit.getType() != HitResult.Type.MISS) ? blockHit.getPos() : newPos;

            // 4. Swept Entity Collision Check along path
            EntityHitResult entityHit = findEntityCollision(prevPos, maxTraveled, velocity);

            if (entityHit != null) {
                this.onEntityHit(entityHit);
                return;
            }

            if (blockHit.getType() != HitResult.Type.MISS) {
                this.onBlockHit(blockHit);
                return;
            }
        }

        // 5. Update Position & Orientation
        this.setPosition(newPos.x, newPos.y, newPos.z);

        double hDist = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        this.setYaw((float) Math.toDegrees(Math.atan2(velocity.x, velocity.z)));
        this.setPitch((float) Math.toDegrees(Math.atan2(velocity.y, hDist)));

        // Spawn forced particle effects in flight
        spawnFlightParticles(prevPos, newPos, velocity);

        // Play periodic rushing supersonic flame-jet sound
        if (!this.getWorld().isClient() && this.age % 3 == 0) {
            float pitch = (this.isThermobaricFinisher ? 0.95f : 1.35f) + (this.random.nextFloat() * 0.25f);
            this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(),
                    SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS,
                    this.isThermobaricFinisher ? 2.4f : 1.6f, pitch);
            if (this.isThermobaricFinisher && this.age % 6 == 0) {
                this.getWorld().playSound(null, this.getX(), this.getY(), this.getZ(),
                        SoundEvents.ENTITY_BLAZE_SHOOT, SoundCategory.PLAYERS, 1.8f, 0.55f);
            }
        }
    }

    private Vec3d checkBarrierCollision(Vec3d from, Vec3d to) {
        Entity owner = this.getOwner();
        RegistryKey<World> dimension = this.getWorld().getRegistryKey();

        for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS) {
            if (barrier.isExpired() || !barrier.isInDimension(dimension)) {
                continue;
            }
            boolean isSphere = barrier.getDirection().equals(Vec3d.ZERO);

            if (!isSphere && owner != null && barrier.getOwnerUuid().equals(owner.getUuid())) {
                continue;
            }

            if (this.isThermobaricFinisher && owner != null && barrier.getOwnerUuid().equals(owner.getUuid())) {
                continue;
            }

            if (isSphere) {
                Vec3d center = barrier.getPosition();
                double radius = barrier.getRadius();
                double d1 = from.distanceTo(center);
                double d2 = to.distanceTo(center);

                if ((d1 > radius && d2 <= radius) || (d1 < radius && d2 >= radius) ||
                        (d2 >= radius - 0.5 && d2 <= radius + 0.5)) {
                    Vec3d dir = to.subtract(center).normalize();
                    return center.add(dir.multiply(radius));
                }
            } else {
                Box hexBox = Box.from(barrier.getPosition()).expand(0.9);
                if (hexBox.contains(from)) {
                    return from;
                }
                Optional<Vec3d> rayHit = hexBox.raycast(from, to);
                if (rayHit.isPresent()) {
                    return rayHit.get();
                }
            }
        }
        return null;
    }

    private EntityHitResult findEntityCollision(Vec3d from, Vec3d to, Vec3d velocity) {
        Box sweepBox = new Box(
                Math.min(from.x, to.x), Math.min(from.y, to.y), Math.min(from.z, to.z),
                Math.max(from.x, to.x), Math.max(from.y, to.y), Math.max(from.z, to.z)
        ).expand(1.5);

        List<Entity> candidates = this.getWorld().getOtherEntities(this, sweepBox, this::canHit);

        Entity closestEntity = null;
        Vec3d closestPoint = null;
        double closestDistSq = Double.MAX_VALUE;

        Vec3d segment = to.subtract(from);
        double segLenSq = segment.lengthSquared();

        for (Entity candidate : candidates) {
            Box candidateBox = candidate.getBoundingBox().expand(0.40);

            if (candidateBox.contains(from)) {
                return new EntityHitResult(candidate, from);
            }

            Optional<Vec3d> hit = candidateBox.raycast(from, to);
            if (hit.isPresent()) {
                double distSq = from.squaredDistanceTo(hit.get());
                if (distSq < closestDistSq) {
                    closestDistSq = distSq;
                    closestEntity = candidate;
                    closestPoint = hit.get();
                }
            } else if (segLenSq > 1e-6) {
                Vec3d center = candidate.getBoundingBox().getCenter();
                double t = Math.max(0.0, Math.min(1.0, center.subtract(from).dotProduct(segment) / segLenSq));
                Vec3d proj = from.add(segment.multiply(t));

                double hitRadius = Math.max(candidate.getWidth(), candidate.getHeight()) * 0.5 + 0.40;
                if (candidateBox.contains(proj) || proj.distanceTo(center) <= hitRadius) {
                    double distSq = from.squaredDistanceTo(proj);
                    if (distSq < closestDistSq) {
                        closestDistSq = distSq;
                        closestEntity = candidate;
                        closestPoint = proj;
                    }
                }
            }
        }

        if (closestEntity != null) {
            return new EntityHitResult(closestEntity, closestPoint != null ? closestPoint : closestEntity.getBoundingBox().getCenter());
        }
        return null;
    }

    private void spawnFlightParticles(Vec3d prevPos, Vec3d newPos, Vec3d velocity) {
        World world = this.getWorld();
        if (velocity.lengthSquared() < 1e-6) return;
        Vec3d dir = velocity.normalize();

        Vec3d globalUp = new Vec3d(0, 1, 0);
        Vec3d rightDir = Math.abs(dir.y) > 0.99 ? new Vec3d(1, 0, 0) : dir.crossProduct(globalUp).normalize();
        Vec3d upDir = rightDir.crossProduct(dir).normalize();

        boolean thermobaric = this.isThermobaricFinisher();
        boolean singleTarget = this.isSingleTargetOnly();
        int steps = thermobaric ? 9 : 6;

        for (int i = 0; i <= steps; i++) {
            double fraction = (double) i / steps;
            Vec3d pt = prevPos.lerp(newPos, fraction);

            if (world instanceof ServerWorld serverWorld) {
                spawnForcedParticles(serverWorld, ParticleTypes.FLAME, pt.x, pt.y, pt.z, 2, 0.04, 0.04, 0.04, 0.015);
                if (singleTarget) {
                    spawnForcedParticles(serverWorld, ParticleTypes.SOUL_FIRE_FLAME, pt.x, pt.y, pt.z, 2, 0.02, 0.02, 0.02, 0.01);
                } else {
                    spawnForcedParticles(serverWorld, ModParticles.FLAME_EMBER_PARTICLE, pt.x, pt.y, pt.z, 1,
                            -dir.x * 0.18, -dir.y * 0.18, -dir.z * 0.18, 0.09);
                }

                if (this.random.nextFloat() < (thermobaric ? 0.50f : 0.25f)) {
                    spawnForcedParticles(serverWorld, ParticleTypes.LAVA, pt.x, pt.y, pt.z, 1, 0.03, 0.03, 0.03, 0.0);
                }

                // Double opposing helical ember streams trailing around the 3D plasma wake
                double spiralAngle = (this.age * 1.15) + (fraction * Math.PI * 2.0);
                double spiralRadius = (thermobaric ? 0.55 : (singleTarget ? 0.24 : 0.38)) + (getPotency() * 0.05);
                Vec3d spiralOffset = rightDir.multiply(Math.cos(spiralAngle) * spiralRadius)
                        .add(upDir.multiply(Math.sin(spiralAngle) * spiralRadius));
                Vec3d spiralPt = pt.add(spiralOffset);
                spawnForcedParticles(serverWorld, ParticleTypes.SMALL_FLAME, spiralPt.x, spiralPt.y, spiralPt.z, 1, 0.01, 0.01, 0.01, 0.005);

                if (thermobaric) {
                    Vec3d oppPt = pt.subtract(spiralOffset);
                    spawnForcedParticles(serverWorld, ModParticles.FLAME_EMBER_PARTICLE, oppPt.x, oppPt.y, oppPt.z, 1, 0.02, 0.02, 0.02, 0.04);
                }
            } else {
                // Local client micro-sparks to complement the 3D world-space ribbon trail
                if (i % 2 == 0) {
                    world.addParticleClient(ModParticles.FLAME_EMBER_PARTICLE, pt.x, pt.y, pt.z,
                            -dir.x * 0.12 + (this.random.nextDouble() - 0.5) * 0.06,
                            -dir.y * 0.12 + (this.random.nextDouble() - 0.5) * 0.06,
                            -dir.z * 0.12 + (this.random.nextDouble() - 0.5) * 0.06);
                }
            }
        }

        if (this.age % 2 == 0 && world instanceof ServerWorld serverWorld) {
            spawnForcedParticles(serverWorld, ModParticles.FLAME_SHOCKWAVE_PARTICLE, newPos.x, newPos.y, newPos.z, 1, 0, 0, 0, 0);
        }
    }

    @Override
    protected void onEntityHit(EntityHitResult entityHitResult) {
        super.onEntityHit(entityHitResult);
        if (!this.getWorld().isClient()) {
            if (this.singleTargetOnly) {
                directHitEntity(entityHitResult);
            } else {
                detonate(entityHitResult.getPos());
            }
        }
    }

    @Override
    protected void onBlockHit(BlockHitResult blockHitResult) {
        super.onBlockHit(blockHitResult);
        if (!this.getWorld().isClient()) {
            if (this.singleTargetOnly) {
                directHitMiss(blockHitResult.getPos());
            } else {
                detonate(blockHitResult.getPos());
            }
        }
    }

    @Override
    protected void onCollision(HitResult hitResult) {
        super.onCollision(hitResult);
        if (!this.getWorld().isClient() && !this.hasDetonated) {
            if (this.singleTargetOnly) {
                if (hitResult.getType() == HitResult.Type.ENTITY) {
                    directHitEntity((EntityHitResult) hitResult);
                } else {
                    directHitMiss(hitResult.getPos());
                }
            } else {
                detonate(hitResult.getPos());
            }
        }
    }

    /**
     * Executes a single-target direct incinerating impact under the Furnace Binding Vow.
     * Absolutely zero AOE: only damages and affects the entity hit directly, with no surrounding damage or ground fire.
     */
    public void directHitEntity(EntityHitResult entityHitResult) {
        if (this.hasDetonated) return;
        this.hasDetonated = true;

        if (this.getWorld().isClient()) {
            this.discard();
            return;
        }

        ServerWorld serverWorld = (ServerWorld) this.getWorld();
        Entity hitEntity = entityHitResult.getEntity();

        if (hitEntity instanceof LivingEntity target && canHit(target)) {
            Vec3d hitPos = entityHitResult.getPos();
            float potency = getPotency();

            // Barrier shielding check
            if (!isShieldedByBarrier(hitPos, target)) {
                float baseDamage = 75.0F;
                float damage = baseDamage * potency;
                Entity owner = this.getOwner();
                DamageSource source = ModDamageTypes.of(serverWorld, ModDamageTypes.FIRE_MAGIC, owner != null ? owner : this);
                target.damage(serverWorld, source, damage);
                target.setOnFireFor((int) (15 + potency * 10));

                Vec3d kbDir = this.getVelocity().normalize();
                if (kbDir.lengthSquared() < 0.001) {
                    kbDir = new Vec3d(0, 0.5, 0);
                }
                Vec3d kb = kbDir.multiply(2.0).add(0, 0.4, 0);
                target.setVelocity(kb);
                target.velocityModified = true;
            } else {
                serverWorld.spawnParticles(ParticleTypes.CRIT, target.getX(), target.getEyeY(), target.getZ(), 8, 0.3, 0.3, 0.3, 0.15);
                serverWorld.playSound(null, target.getX(), target.getY(), target.getZ(),
                        SoundEvents.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1.3f, 1.1f);
            }

            // Concentrated direct incinerating impact audio (razor pierce + incandescent snap)
            serverWorld.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 5.5f, 1.35f);
            serverWorld.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 6.5f, 0.9f);
            serverWorld.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 4.5f, 0.75f);
            serverWorld.playSound(null, target.getX(), target.getY(), target.getZ(),
                    SoundEvents.ITEM_TRIDENT_THUNDER, SoundCategory.PLAYERS, 3.2f, 1.45f);

            // Send razor-focused localized piercing VFX packet (purely visual, ZERO AOE gameplay)
            double targetY = target.getY() + target.getHeight() * 0.5;
            Vec3d impactCenter = new Vec3d(target.getX(), targetY, target.getZ());
            Vec3d impactDir = this.getVelocity().lengthSquared() > 1e-4 ? this.getVelocity().normalize() : new Vec3d(0, 0, 1);
            FlameShockwavePayload directPayload = new FlameShockwavePayload(
                    impactCenter,
                    2.6f + potency * 0.6f,
                    potency,
                    FlameShockwavePayload.TYPE_DIRECT_HIT,
                    impactDir
            );
            for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, impactCenter, 128.0)) {
                ServerPlayNetworking.send(player, directPayload);
            }

            // Localized direct-hit particles directly on victim's center (no ground destruction, no area shockwave)
            spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION, target.getX(), targetY, target.getZ(), 5, 0.35, 0.35, 0.35, 0.0);
            spawnForcedParticles(serverWorld, ParticleTypes.FLAME, target.getX(), targetY, target.getZ(), 22, 0.35, 0.45, 0.35, 0.14);
            spawnForcedParticles(serverWorld, ModParticles.FLAME_EXPLOSION_PARTICLE, target.getX(), targetY, target.getZ(), 12, 0.4, 0.4, 0.4, 0.08);
            spawnForcedParticles(serverWorld, ModParticles.FLAME_EMBER_PARTICLE, target.getX(), targetY, target.getZ(), 32, 0.5, 0.5, 0.5, 0.22);
            spawnForcedParticles(serverWorld, ParticleTypes.LAVA, target.getX(), targetY, target.getZ(), 14, 0.3, 0.3, 0.3, 0.08);
        } else {
            directHitMiss(entityHitResult.getPos());
            return;
        }

        this.discard();
    }

    /**
     * Handles misses, wall impacts, and barrier collisions under single-target mode.
     * Absolutely zero AOE: extinguishes with a small localized flame puff and no area damage.
     */
    public void directHitMiss(Vec3d pos) {
        if (this.hasDetonated) return;
        this.hasDetonated = true;

        if (this.getWorld().isClient()) {
            this.discard();
            return;
        }

        ServerWorld serverWorld = (ServerWorld) this.getWorld();
        serverWorld.playSound(null, pos.x, pos.y, pos.z,
                SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 2.5f, 1.2f);
        serverWorld.playSound(null, pos.x, pos.y, pos.z,
                SoundEvents.BLOCK_FIRE_EXTINGUISH, SoundCategory.PLAYERS, 2.0f, 1.4f);

        spawnForcedParticles(serverWorld, ParticleTypes.FLAME, pos.x, pos.y, pos.z, 14, 0.25, 0.25, 0.25, 0.08);
        spawnForcedParticles(serverWorld, ParticleTypes.SMOKE, pos.x, pos.y, pos.z, 8, 0.2, 0.2, 0.2, 0.03);
        spawnForcedParticles(serverWorld, ModParticles.FLAME_EMBER_PARTICLE, pos.x, pos.y, pos.z, 14, 0.2, 0.2, 0.2, 0.12);

        this.discard();
    }

    public void detonate(Vec3d hitPos) {
        if (this.hasDetonated) return;
        this.hasDetonated = true;

        if (this.getWorld().isClient()) {
            this.discard();
            return;
        }

        ServerWorld serverWorld = (ServerWorld) this.getWorld();
        float potency = getPotency();
        boolean thermobaric = this.isThermobaricFinisher;
        double pillarHeight = thermobaric ? (36.0 + (potency * 8.0)) : (22.0 + (potency * 6.0));
        double basePillarRadius = (thermobaric ? 2.4 : 1.5) + (potency * 0.5);

        // 1. Audio: Layered multi-beat apocalyptic furnace detonation
        float volumeMultiplier = thermobaric ? 1.55f : 1.05f;
        serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 12.0f * volumeMultiplier, 0.52f);
        serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.ITEM_FIRECHARGE_USE, SoundCategory.PLAYERS, 10.0f * volumeMultiplier, 0.42f);
        serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.ENTITY_DRAGON_FIREBALL_EXPLODE, SoundCategory.PLAYERS, 10.0f * volumeMultiplier, 0.58f);
        serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.PLAYERS, 8.5f * volumeMultiplier, 0.72f);

        // Staggered seismic bass shockwave, roaring furnace updraft & chunky Minecraft follow-up blasts
        DelayedServerEffects.delay(4, () -> {
            serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                    SoundEvents.ENTITY_WARDEN_SONIC_BOOM, SoundCategory.PLAYERS,
                    (thermobaric ? 10.0f : 6.0f), thermobaric ? 0.42f : 0.55f);
            serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                    SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS,
                    (thermobaric ? 11.0f : 7.0f), 0.34f);

            // Second-wave vanilla Minecraft explosions climbing up the fire pillar & mushroom top
            spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION_EMITTER,
                    hitPos.x, hitPos.y + pillarHeight * 0.35, hitPos.z, thermobaric ? 6 : 3, 2.8, 3.0, 2.8, 0.0);
            spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION,
                    hitPos.x, hitPos.y + pillarHeight * 0.75, hitPos.z, thermobaric ? 24 : 14, 4.2, 3.2, 4.2, 0.0);
            spawnForcedParticles(serverWorld, ParticleTypes.FLAME,
                    hitPos.x, hitPos.y + 4.0, hitPos.z, thermobaric ? 65 : 38, basePillarRadius * 1.4, 4.0, basePillarRadius * 1.4, 0.22);
            spawnForcedParticles(serverWorld, ParticleTypes.LARGE_SMOKE,
                    hitPos.x, hitPos.y + pillarHeight * 0.90, hitPos.z, thermobaric ? 36 : 20, 5.2, 2.2, 5.2, 0.08);
        });
        DelayedServerEffects.delay(13, () -> {
            serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                    SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.PLAYERS,
                    (thermobaric ? 9.0f : 5.5f), 0.52f);
            serverWorld.playSound(null, hitPos.x, hitPos.y, hitPos.z,
                    SoundEvents.BLOCK_BLASTFURNACE_FIRE_CRACKLE, SoundCategory.PLAYERS,
                    (thermobaric ? 8.0f : 5.0f), 0.55f);

            // Third-wave billowing smoke & lingering firebursts around the crown
            spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION,
                    hitPos.x, hitPos.y + pillarHeight * 0.92, hitPos.z, thermobaric ? 18 : 10, 5.0, 2.0, 5.0, 0.0);
            spawnForcedParticles(serverWorld, ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    hitPos.x, hitPos.y + pillarHeight, hitPos.z, thermobaric ? 32 : 18, 5.8, 1.8, 5.8, 0.06);
        });

        // 2. Base Explosion Dome: Chunky vanilla Minecraft explosion clouds & flames visible up to 512 blocks
        int domeSparks = thermobaric ? 14 : 8;
        spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION_EMITTER, hitPos.x, hitPos.y + 0.8, hitPos.z, domeSparks, 2.4, 0.8, 2.4, 0.0);
        spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION_EMITTER, hitPos.x, hitPos.y + 4.2, hitPos.z, domeSparks / 2, 2.6, 1.4, 2.6, 0.0);
        spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION, hitPos.x, hitPos.y + 2.0, hitPos.z, thermobaric ? 34 : 20, 4.2, 2.0, 4.2, 0.0);
        spawnForcedParticles(serverWorld, ParticleTypes.LARGE_SMOKE, hitPos.x, hitPos.y + 1.8, hitPos.z, thermobaric ? 42 : 24, 3.8, 1.5, 3.8, 0.10);
        spawnForcedParticles(serverWorld, ModParticles.FLAME_EXPLOSION_PARTICLE, hitPos.x, hitPos.y + 1.0, hitPos.z, thermobaric ? 34 : 18, 2.8, 1.2, 2.8, 0.14);

        // 3. Colossal Vertical Pillar of Fire & Rolling Clouds (paired with client 3D Kamino Pillar mesh)
        for (double yOffset = 0; yOffset <= pillarHeight; yOffset += 0.85) {
            double expansion = Math.max(0, (yOffset - 12.0) / Math.max(1.0, pillarHeight - 12.0)) * (thermobaric ? 5.5 : 3.8);
            double radius = basePillarRadius + expansion;

            int count = Math.max(6, (int) (radius * (thermobaric ? 6 : 5)));
            for (int i = 0; i < count; i++) {
                double angle = (2 * Math.PI * i) / count;
                double px = hitPos.x + Math.cos(angle) * radius * (0.8 + serverWorld.random.nextDouble() * 0.4);
                double pz = hitPos.z + Math.sin(angle) * radius * (0.8 + serverWorld.random.nextDouble() * 0.4);

                spawnForcedParticles(serverWorld, ParticleTypes.FLAME, px, hitPos.y + yOffset, pz, 1, 0, 0.42, 0, 0.09);

                if (serverWorld.random.nextFloat() < (thermobaric ? 0.38f : 0.24f)) {
                    spawnForcedParticles(serverWorld, ParticleTypes.LAVA, px, hitPos.y + yOffset, pz, 1, 0, 0.18, 0, 0.02);
                }
            }

            if (yOffset % 2.4 < 0.85) {
                spawnForcedParticles(serverWorld, ModParticles.FLAME_EXPLOSION_PARTICLE, hitPos.x, hitPos.y + yOffset, hitPos.z,
                        thermobaric ? 4 : 2, radius * 0.45, 0.3, radius * 0.45, 0.08);
                spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION, hitPos.x, hitPos.y + yOffset, hitPos.z,
                        thermobaric ? 3 : 2, radius * 0.65, 0.6, radius * 0.65, 0.0);
            }

            spawnForcedParticles(serverWorld, ParticleTypes.CAMPFIRE_COSY_SMOKE, hitPos.x, hitPos.y + yOffset, hitPos.z,
                    thermobaric ? 3 : 2, 0.9, 0.2, 0.9, 0.06);
        }

        spawnForcedParticles(serverWorld, ParticleTypes.EXPLOSION_EMITTER, hitPos.x, hitPos.y + pillarHeight, hitPos.z,
                thermobaric ? 8 : 4, 4.5, 1.5, 4.5, 0.0);
        spawnForcedParticles(serverWorld, ParticleTypes.LARGE_SMOKE, hitPos.x, hitPos.y + pillarHeight, hitPos.z,
                thermobaric ? 40 : 22, 5.0, 1.6, 5.0, 0.09);
        spawnForcedParticles(serverWorld, ModParticles.FLAME_EXPLOSION_PARTICLE, hitPos.x, hitPos.y + pillarHeight, hitPos.z,
                thermobaric ? 32 : 16, 4.0, 1.5, 4.0, 0.15);
        spawnForcedParticles(serverWorld, ModParticles.FLAME_SHOCKWAVE_PARTICLE, hitPos.x, hitPos.y + pillarHeight, hitPos.z,
                thermobaric ? 8 : 4, 1.5, 0.2, 1.5, 0.0);

        // 4. Expanding Horizontal Fiery Shockwave Rings + Multi-Stage Client Detonation Packet
        spawnForcedParticles(serverWorld, ModParticles.FLAME_SHOCKWAVE_PARTICLE, hitPos.x, hitPos.y + 0.3, hitPos.z,
                thermobaric ? 12 : 6, 1.0, 0.1, 1.0, 0.08);

        float maxShockwaveRadius = thermobaric
                ? Math.max(this.domainRadius, 25.0f)
                : (7.0f + (potency * 4.0f));

        Vec3d impactDir = this.getVelocity().lengthSquared() > 1e-4 ? this.getVelocity().normalize() : new Vec3d(0, -1, 0);
        FlameShockwavePayload shockwavePayload = new FlameShockwavePayload(
                hitPos,
                maxShockwaveRadius + 2.5f,
                potency,
                thermobaric ? FlameShockwavePayload.TYPE_THERMOBARIC : FlameShockwavePayload.TYPE_STANDARD,
                impactDir
        );
        for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, hitPos, 256.0)) {
            ServerPlayNetworking.send(player, shockwavePayload);
        }

        double ringStep = thermobaric ? 2.8 : 1.7;
        for (double r = 1.5; r <= maxShockwaveRadius; r += ringStep) {
            int ringPoints = (int) (r * (thermobaric ? 8 : 11));
            for (int i = 0; i < ringPoints; i++) {
                double angle = (2 * Math.PI * i) / ringPoints;
                double rx = Math.cos(angle);
                double rz = Math.sin(angle);
                double px = hitPos.x + rx * r;
                double pz = hitPos.z + rz * r;

                spawnForcedParticles(serverWorld, ParticleTypes.FLAME, px, hitPos.y + 0.3, pz, 0, rx * 0.5, 0.08, rz * 0.5, 0.55);
                if (r > 3.0 && i % 4 == 0) {
                    spawnForcedParticles(serverWorld, ParticleTypes.LAVA, px, hitPos.y + 0.5, pz, 1, 0.1, 0.1, 0.1, 0.05);
                }
            }
        }

        // 5. Blazing Cinders & Embers raining and billowing around the crater
        int emberCount = thermobaric
                ? (int) (140 + potency * 60)
                : (int) (70 + potency * 35);
        for (int i = 0; i < emberCount; i++) {
            double rx = (serverWorld.random.nextDouble() - 0.5) * (maxShockwaveRadius * 1.5);
            double rz = (serverWorld.random.nextDouble() - 0.5) * (maxShockwaveRadius * 1.5);
            double ry = serverWorld.random.nextDouble() * 12.0;
            double vx = (rx / maxShockwaveRadius) * 0.3;
            double vy = 0.2 + serverWorld.random.nextDouble() * 0.4;
            double vz = (rz / maxShockwaveRadius) * 0.3;

            spawnForcedParticles(serverWorld, ModParticles.FLAME_EMBER_PARTICLE,
                    hitPos.x + rx, hitPos.y + ry, hitPos.z + rz,
                    1, vx, vy, vz, 0.2);

            if (thermobaric && i % 2 == 0) {
                spawnForcedParticles(serverWorld, ParticleTypes.WHITE_ASH,
                        hitPos.x + rx, hitPos.y + ry, hitPos.z + rz,
                        1, 0.05, -0.05, 0.05, 0.02);
            }
        }

        // 6. Devastating Area Damage & Severe Knockback
        float baseDamage = thermobaric ? 110.0f : 75.0f;
        float totalDamage = baseDamage * potency;
        double effectRadius = thermobaric
                ? Math.max(this.domainRadius, 25.0f)
                : (6.5 + (potency * 3.5));

        Box hitArea = new Box(hitPos.x - effectRadius, hitPos.y - effectRadius, hitPos.z - effectRadius,
                hitPos.x + effectRadius, hitPos.y + effectRadius, hitPos.z + effectRadius);

        List<LivingEntity> targets = serverWorld.getEntitiesByClass(LivingEntity.class, hitArea,
                e -> e.isAlive() && e != this.getOwner());

        for (LivingEntity target : targets) {
            double dist = target.getBoundingBox().getCenter().distanceTo(hitPos);
            if (dist <= effectRadius) {
                if (isShieldedByBarrier(hitPos, target)) {
                    serverWorld.spawnParticles(ParticleTypes.CRIT, target.getX(), target.getEyeY(), target.getZ(), 8, 0.3, 0.3, 0.3, 0.15);
                    serverWorld.playSound(null, target.getX(), target.getY(), target.getZ(),
                            SoundEvents.ITEM_SHIELD_BLOCK, SoundCategory.PLAYERS, 1.3f, 1.1f);
                    continue;
                }

                float falloff = (float) Math.max(thermobaric ? 0.55 : 0.40, 1.0 - (dist / effectRadius));
                float finalDamage = totalDamage * falloff;

                Entity owner = this.getOwner();
                DamageSource source = ModDamageTypes.of(serverWorld, ModDamageTypes.FIRE_MAGIC, owner != null ? owner : this);
                target.damage(serverWorld, source, finalDamage);

                target.setOnFireFor((int) ((thermobaric ? 25 : 15) + potency * 10));

                Vec3d kbDir = target.getBoundingBox().getCenter().subtract(hitPos);
                if (kbDir.lengthSquared() < 0.001) {
                    kbDir = new Vec3d(0, 1, 0);
                } else {
                    kbDir = kbDir.normalize();
                }
                double kbMult = thermobaric ? 2.8 : 2.0;
                Vec3d kb = kbDir.multiply(kbMult).add(0, 0.8, 0);
                target.setVelocity(kb);
                target.velocityModified = true;
            }
        }

        // 7. Scorched Ground & Fire Ignition
        int fireRadius = (int) ((thermobaric ? 7 : 3) + potency * (thermobaric ? 4 : 2));
        BlockPos centerBlock = BlockPos.ofFloored(hitPos);
        for (int dx = -fireRadius; dx <= fireRadius; dx++) {
            for (int dz = -fireRadius; dz <= fireRadius; dz++) {
                if ((dx * dx) + (dz * dz) <= fireRadius * fireRadius) {
                    if (serverWorld.random.nextFloat() < (thermobaric ? 0.45f : 0.65f)) {
                        BlockPos targetGround = serverWorld.getTopPosition(Heightmap.Type.MOTION_BLOCKING, centerBlock.add(dx, 0, dz));
                        if (serverWorld.getBlockState(targetGround).isAir() &&
                                serverWorld.getBlockState(targetGround.down()).isSolidBlock(serverWorld, targetGround.down())) {
                            serverWorld.setBlockState(targetGround, Blocks.FIRE.getDefaultState());
                        }
                    }
                }
            }
        }

        this.discard();
    }

    public static boolean isShieldedByBarrier(Vec3d explosionPos, LivingEntity target) {
        Vec3d targetCenter = target.getBoundingBox().getCenter();
        Vec3d toTarget = targetCenter.subtract(explosionPos);
        double distToTarget = toTarget.length();
        if (distToTarget < 0.01) return false;
        Vec3d dir = toTarget.normalize();
        RegistryKey<World> dimension = target.getWorld().getRegistryKey();

        for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS) {
            if (barrier.isExpired() || !barrier.isInDimension(dimension)) {
                continue;
            }
            boolean isSphere = barrier.getDirection().equals(Vec3d.ZERO);

            if (isSphere) {
                double barrierRadius = barrier.getRadius();
                double explosionDist = explosionPos.distanceTo(barrier.getPosition());
                double targetDist = targetCenter.distanceTo(barrier.getPosition());

                if (targetDist < barrierRadius && explosionDist >= barrierRadius - 0.5) {
                    return true;
                }
                if (targetDist > barrierRadius && explosionDist <= barrierRadius + 0.5) {
                    return true;
                }
            } else {
                Box hexBox = Box.from(barrier.getPosition()).expand(0.9);
                Optional<Vec3d> hit = hexBox.raycast(explosionPos, targetCenter);
                if (hit.isPresent() && hit.get().distanceTo(explosionPos) < distToTarget) {
                    return true;
                }

                Vec3d shieldPos = barrier.getPosition();
                Vec3d shieldNormal = barrier.getDirection().normalize();
                double explosionSide = explosionPos.subtract(shieldPos).dotProduct(shieldNormal);
                double targetSide = targetCenter.subtract(shieldPos).dotProduct(shieldNormal);

                if (explosionSide >= -0.25 && targetSide < 0.25) {
                    double denom = dir.dotProduct(shieldNormal);
                    if (Math.abs(denom) > 1e-5) {
                        double t = shieldPos.subtract(explosionPos).dotProduct(shieldNormal) / denom;
                        if (t >= 0.0 && t <= distToTarget) {
                            Vec3d planeIntersection = explosionPos.add(dir.multiply(t));
                            if (planeIntersection.distanceTo(shieldPos) <= 1.4) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    private <T extends ParticleEffect> void spawnForcedParticles(ServerWorld serverWorld, T particle,
                                                                 double x, double y, double z, int count,
                                                                 double deltaX, double deltaY, double deltaZ, double speed) {
        serverWorld.spawnParticles(particle, true, true, x, y, z, count, deltaX, deltaY, deltaZ, speed);
    }

    @Override
    protected boolean canHit(Entity entity) {
        if (entity == this) return false;
        if (entity == this.getOwner()) return false;
        if (entity instanceof DomainShrineEntity) return false;
        if (entity.isSpectator()) return false;
        return entity.isAlive();
    }

    @Override
    public void writeCustomData(WriteView nbt) {
        super.writeCustomData(nbt);
        nbt.putFloat("Potency", this.getPotency());
        nbt.putBoolean("ThermobaricFinisher", this.isThermobaricFinisher);
        nbt.putBoolean("SingleTargetOnly", this.singleTargetOnly);
        nbt.putFloat("DomainRadius", this.domainRadius);
        if (this.startPos != null) {
            nbt.putDouble("StartX", this.startPos.x);
            nbt.putDouble("StartY", this.startPos.y);
            nbt.putDouble("StartZ", this.startPos.z);
        }
    }

    @Override
    public void readCustomData(ReadView nbt) {
        super.readCustomData(nbt);
        this.setPotency(nbt.getFloat("Potency", 1.0f));
        this.isThermobaricFinisher = nbt.getBoolean("ThermobaricFinisher", false);
        this.singleTargetOnly = nbt.getBoolean("SingleTargetOnly", false);
        this.dataTracker.set(THERMOBARIC, this.isThermobaricFinisher);
        this.dataTracker.set(SINGLE_TARGET, this.singleTargetOnly);
        this.domainRadius = nbt.getFloat("DomainRadius", 0.0f);
        double sx = nbt.getDouble("StartX", Double.NaN);
        if (!Double.isNaN(sx)) {
            this.startPos = new Vec3d(sx, nbt.getDouble("StartY", 0.0), nbt.getDouble("StartZ", 0.0));
        }
    }
}
