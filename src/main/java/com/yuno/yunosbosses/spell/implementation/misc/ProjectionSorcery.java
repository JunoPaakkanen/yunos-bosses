package com.yuno.yunosbosses.spell.implementation.misc;

import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.component.SpellComponent;
import com.yuno.yunosbosses.effect.AntiTeleportEffect;
import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.character.NaoyaEntity;
import com.yuno.yunosbosses.network.SpawnImagePayload;
import com.yuno.yunosbosses.particle.ModParticles;
import com.yuno.yunosbosses.sound.ModSounds;
import com.yuno.yunosbosses.spell.InnateHudData;
import com.yuno.yunosbosses.spell.Spell;
import com.yuno.yunosbosses.spell.SpellRarity;
import com.yuno.yunosbosses.util.BlackFlash;
import com.yuno.yunosbosses.util.DelayedServerEffects;
import com.yuno.yunosbosses.util.WallSlamData;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ProjectionSorcery extends Spell {
    /*
    Projection Sorcery is a complex spell that by default projects multiple images of the caster's body in a straight line from the caster's position,
    in the caster's look direction. Their trajectory can vary, turning the camera after casting the spell can curve their trajectory in any direction.
    Once the images have been created, the caster has a total of 5 seconds to teleport through all of them.
    Recasting the spell will instantly teleport the caster to the next image. Failing to teleport through all images within the time limit
    will result in the caster being frozen for 2 seconds.
    After teleporting through all the images, you will receive a speed boost.
     */

    public static final int IMAGE_COUNT = 5;
    public static final int MAX_TICKS = 100; // 5 seconds
    public static final int INTERVAL_TICKS = 2; // 0.1s delay between frame spawns (2 ticks)

    // Per-entity cooldown tracking for high-speed ram (caster UUID + target UUID -> next allowed game tick)
    private record RamTargetKey(UUID casterUuid, UUID targetUuid) {}
    private static final Map<RamTargetKey, Long> RAM_COOLDOWNS = new ConcurrentHashMap<>();
    public static final int RAM_COOLDOWN_TICKS = 20; // 1.0 second cooldown per entity

    public static void clearState() {
        RAM_COOLDOWNS.clear();
    }

    public ProjectionSorcery(Identifier id, SpellRarity rarity) {
        super(id, true, rarity, true);
    }

    @Override
    public void cast(World world, LivingEntity caster, ItemStack staff) {
        if (world.isClient) return;

        if (caster.hasStatusEffect(ModEffects.ANTI_TELEPORT)) {
            AntiTeleportEffect.onTeleportBlocked(caster);
            return;
        }

        if (caster instanceof PlayerEntity) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(caster);
            if (component.hasAltCastWindow(this)) {
                // Alternative cast is active
                altCast(world, caster, staff);
            } else {
                // Default cast
                defaultCast(world, caster, staff);
            }
        }
    }

    public void defaultCast(World world, LivingEntity caster, ItemStack staff) {
        SpellComponent component = ModEntityComponents.SPELL_DATA.get(caster);

        int currentStacks = component.getSpeedStacks();
        double baseDistance = 1.5; // 1.5 blocks base distance between frames
        double frameDistance = baseDistance + (currentStacks * 0.25); // Scales up dynamically based on the number of speed stacks

        // Reset storage & start the alt cast window
        List<Vec3d> imagePositions = new ArrayList<>();
        component.setProjectionImages(imagePositions);
        component.setProjectionIndex(0);
        component.startAltCastWindow(this, MAX_TICKS);

        // Mutable references to keep track of the last spawned frame's position and trajectory direction
        final Vec3d[] lastPos = new Vec3d[]{ caster.getPos() };
        final Vec3d[] currentDir = new Vec3d[]{ caster.getRotationVec(1.0F) };
        final Vec3d[] lastCasterLook = new Vec3d[]{ caster.getRotationVec(1.0F) };

        for (int i = 0; i < IMAGE_COUNT; i++) {
            int delayTicks = i * INTERVAL_TICKS; // 0 ticks, 2 ticks, 4 ticks, 6 ticks, 8 ticks

            DelayedServerEffects.delay(delayTicks, () -> {
                // Ensure the caster is still alive/valid and that the cast window is still active
                if (!caster.isAlive() || caster.getWorld().isClient() || !component.hasAltCastWindow(this)) return;

                // Fetch current camera orientation at the EXACT moment this tick fires
                Vec3d casterLook = caster.getRotationVec(1.0F);
                Vec3d lookDelta = casterLook.subtract(lastCasterLook[0]);
                lastCasterLook[0] = casterLook;

                // Adjust current direction with the player's camera movement (if any)
                Vec3d travelDir = currentDir[0].add(lookDelta);
                if (travelDir.lengthSquared() > 1.0e-5) {
                    travelDir = travelDir.normalize();
                } else {
                    travelDir = casterLook;
                }

                // Calculate next frame position with collision checking & ricochet
                Vec3d[] outDir = new Vec3d[]{ travelDir };
                Vec3d nextFramePos = calculateFramePosition(world, caster, lastPos[0], travelDir, frameDistance, outDir);

                lastPos[0] = nextFramePos; // Update tracking pointer for the next frame in line
                currentDir[0] = outDir[0]; // Update direction so future frames follow the ricocheted trajectory

                // Save to the component list
                imagePositions.add(nextFramePos);

                // Dispatch packet to nearby clients for rendering
                broadcastFrameImage(world, caster, nextFramePos, MAX_TICKS);
            });
        }
    }

    public static void broadcastFrameImage(World world, LivingEntity caster, Vec3d pos, int lifetimeTicks) {
        if (!world.isClient && world instanceof ServerWorld serverWorld) {
            SpawnImagePayload payload = new SpawnImagePayload(caster.getId(), pos, lifetimeTicks);
            for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, pos, 64.0)) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    public static void broadcastFrameImage(World world, LivingEntity caster, Vec3d pos, int lifetimeTicks, float yaw, float pitch, float animOffsetTicks) {
        if (!world.isClient && world instanceof ServerWorld serverWorld) {
            SpawnImagePayload payload = new SpawnImagePayload(caster.getId(), pos, lifetimeTicks, true, yaw, pitch, animOffsetTicks);
            for (ServerPlayerEntity player : PlayerLookup.around(serverWorld, pos, 64.0)) {
                ServerPlayNetworking.send(player, payload);
            }
        }
    }

    public static void broadcastTrajectoryImages(World world, LivingEntity caster, List<Vec3d> trajectory, int lifetimeTicks) {
        if (world.isClient || trajectory.isEmpty()) return;
        Vec3d prevPos = caster.getPos();
        for (int i = 0; i < trajectory.size(); i++) {
            Vec3d pos = trajectory.get(i);
            Vec3d dir = pos.subtract(prevPos);
            float yaw = caster.getYaw();
            if (dir.x * dir.x + dir.z * dir.z > 1.0e-4) {
                yaw = (float) (MathHelper.atan2(dir.z, dir.x) * (180.0 / Math.PI)) - 90.0F;
            }
            float animOffsetTicks = i * 2.5F;
            broadcastFrameImage(world, caster, pos, lifetimeTicks, yaw, caster.getPitch(), animOffsetTicks);
            prevPos = pos;
        }
    }

    public static Vec3d calculateFramePosition(World world, LivingEntity caster, Vec3d startPos, Vec3d travelDir, double distance, Vec3d[] outDir) {
        Vec3d stepPos = startPos;
        Vec3d dir = travelDir;
        double remainingDist = distance;
        int maxBounces = 3;

        for (int bounce = 0; bounce < maxBounces && remainingDist > 0.001; bounce++) {
            // Raycast starting slightly elevated off current surface to avoid immediate collision with the ground beneath feet
            Vec3d rayStart = stepPos.add(0, 0.1, 0);
            Vec3d rayEnd = rayStart.add(dir.multiply(remainingDist));

            BlockHitResult hit = world.raycast(new RaycastContext(
                    rayStart,
                    rayEnd,
                    RaycastContext.ShapeType.COLLIDER,
                    RaycastContext.FluidHandling.NONE,
                    caster
            ));

            if (hit.getType() == HitResult.Type.BLOCK) {
                Vec3d hitPos = hit.getPos();
                Direction side = hit.getSide();
                Vec3d normal = new Vec3d(side.getOffsetX(), side.getOffsetY(), side.getOffsetZ());

                double traveled = rayStart.distanceTo(hitPos);
                remainingDist = Math.max(0.0, remainingDist - traveled);

                // Reflect direction off the solid surface normal: r = d - 2*(d . n)*n
                double dot = dir.dotProduct(normal);
                if (dot < 0) {
                    dir = dir.subtract(normal.multiply(2.0 * dot)).normalize();
                } else {
                    dir = normal;
                }

                // Place step position slightly off the hit surface along the normal
                stepPos = hitPos.add(normal.multiply(0.05));
            } else {
                stepPos = stepPos.add(dir.multiply(remainingDist));
                remainingDist = 0;
                break;
            }
        }

        // Safety check: ensure stepPos is not inside a solid block
        BlockPos blockPos = BlockPos.ofFloored(stepPos);
        if (world.getBlockState(blockPos).isSolidBlock(world, blockPos)) {
            stepPos = new Vec3d(stepPos.x, blockPos.getY() + 1.0, stepPos.z);
        }

        outDir[0] = dir;
        return stepPos;
    }

    public static List<Vec3d> createFlankingTrajectory(World world, LivingEntity caster, LivingEntity target, double radius, boolean clockwise, int frameCount) {
        List<Vec3d> positions = new ArrayList<>();
        Vec3d targetPos = target.getPos();
        Vec3d fromTarget = caster.getPos().subtract(targetPos);
        double currentAngle = Math.atan2(fromTarget.z, fromTarget.x);

        // Reverse of target's look direction (directly behind the target)
        Vec3d targetLook = target.getRotationVec(1.0F);
        Vec3d behindTargetDir = new Vec3d(-targetLook.x, 0, -targetLook.z);
        if (behindTargetDir.lengthSquared() < 1e-4) {
            behindTargetDir = new Vec3d(0, 0, 1);
        } else {
            behindTargetDir = behindTargetDir.normalize();
        }
        double endAngle = Math.atan2(behindTargetDir.z, behindTargetDir.x);

        double diff = endAngle - currentAngle;
        while (diff < -Math.PI) diff += 2 * Math.PI;
        while (diff > Math.PI) diff -= 2 * Math.PI;

        if (clockwise && diff < 0) diff += 2 * Math.PI;
        if (!clockwise && diff > 0) diff -= 2 * Math.PI;

        for (int i = 1; i <= frameCount; i++) {
            double fraction = (double) i / frameCount;
            double angle = currentAngle + (diff * fraction);
            double x = targetPos.x + Math.cos(angle) * radius;
            double z = targetPos.z + Math.sin(angle) * radius;
            double y = targetPos.y;

            BlockPos ground = BlockPos.ofFloored(x, y + 1.0, z);
            while (ground.getY() > targetPos.y - 4 && world.getBlockState(ground).isAir()) {
                ground = ground.down();
            }
            Vec3d pos = new Vec3d(x, ground.getY() + 1.0, z);
            positions.add(pos);
        }
        return positions;
    }

    public static List<Vec3d> createStraightTrajectory(World world, LivingEntity caster, Vec3d startPos, Vec3d direction, int frameCount, double distancePerFrame) {
        List<Vec3d> positions = new ArrayList<>();
        Vec3d lastPos = startPos;
        Vec3d currentDir = direction.lengthSquared() > 1e-4 ? direction.normalize() : new Vec3d(0, 0, 1);

        for (int i = 0; i < frameCount; i++) {
            Vec3d[] outDir = new Vec3d[]{ currentDir };
            Vec3d nextPos = calculateFramePosition(world, caster, lastPos, currentDir, distancePerFrame, outDir);
            positions.add(nextPos);
            lastPos = nextPos;
            currentDir = outDir[0];
        }
        return positions;
    }

    public void altCast(World world, LivingEntity caster, ItemStack staff) {
        SpellComponent component = ModEntityComponents.SPELL_DATA.get(caster);
        List<Vec3d> images = component.getProjectionImages();
        int currentIndex = component.getProjectionIndex();

        // If the next frame hasn't finished spawning yet, wait for it instead of destroying the window
        if (images.isEmpty() || currentIndex >= images.size()) {
            return;
        }

        Vec3d targetPos = images.get(currentIndex);

        // Teleport to target position
        caster.requestTeleport(targetPos.x, targetPos.y, targetPos.z);
        caster.fallDistance = 0.0F; // Reset fall distance so they don't take damage

        // Advance to the next image
        currentIndex++;
        component.setProjectionIndex(currentIndex);

        // Did the caster hit the final required image?
        if (currentIndex >= IMAGE_COUNT) {
            // Apply the Speed Boost reward
            ModEntityComponents.SPELL_DATA.get(caster).addSpeedStack();

            // Clean up
            component.clearAltCastWindow(this);
            component.setProjectionImages(new ArrayList<>());
            component.setProjectionIndex(0);
        }
    }

    public static void handleHighSpeedRam(PlayerEntity player, int speedStacks) {
        handleHighSpeedRam((LivingEntity) player, speedStacks);
    }

    public static void handleHighSpeedRam(LivingEntity caster, int speedStacks) {
        boolean isSprintingOrDashing = caster.isSprinting() || (caster instanceof NaoyaEntity naoya && naoya.isDashing());
        if (!isSprintingOrDashing || speedStacks < 10 || !caster.isAlive() || caster.isSpectator()) {
            return;
        }

        if (caster.getWorld() instanceof ServerWorld serverWorld) {
            long currentTick = serverWorld.getTime();
            boolean inDomain = (caster instanceof NaoyaEntity naoya) && naoya.isInOwnDomain();

            // Periodic cleanup of expired cooldown entries
            if (currentTick % 100 == 0) {
                RAM_COOLDOWNS.entrySet().removeIf(entry -> entry.getValue() <= currentTick);
            }

            double range = 1.5;
            Box damageBox = caster.getBoundingBox().expand(range, 0.5, range);
            List<LivingEntity> nearbyEntities = serverWorld.getEntitiesByClass(
                    LivingEntity.class,
                    damageBox,
                    entity -> entity != caster && entity.isAlive() && !entity.isTeammate(caster) && !entity.isSpectator()
            );

            float damage = 8.0F + (speedStacks - 10) * 2.0F;

            for (LivingEntity target : nearbyEntities) {
                RamTargetKey cooldownKey = new RamTargetKey(caster.getUuid(), target.getUuid());
                Long nextAllowedTick = RAM_COOLDOWNS.get(cooldownKey);
                if (nextAllowedTick != null && currentTick < nextAllowedTick) {
                    continue; // Cooldown for this specific entity is still active
                }

                DamageSource damageSource = caster instanceof PlayerEntity player
                        ? player.getDamageSources().playerAttack(player)
                        : caster.getDamageSources().mobAttack(caster);
                if (target.damage(serverWorld, damageSource, damage)) {
                    // Set per-entity cooldown
                    RAM_COOLDOWNS.put(cooldownKey, currentTick + RAM_COOLDOWN_TICKS);

                    // Spawn particles
                    serverWorld.spawnParticles(
                            ParticleTypes.EXPLOSION,
                            target.getX(), target.getY() + (target.getHeight() / 2.0), target.getZ(),
                            1,
                            0.1, 0.1, 0.1,
                            0.1
                    );

                    // Spawn impact / critical hit particles
                    serverWorld.spawnParticles(
                            ParticleTypes.CRIT,
                            target.getX(), target.getY() + (target.getHeight() / 2.0), target.getZ(),
                            15,
                            0.2, 0.3, 0.2,
                            0.1
                    );

                    // Enable wall slam damage if knocked into a wall
                    if (target instanceof WallSlamData data) {
                        data.yunos$setWallSlamTimer(inDomain ? 45 : 30);
                    }

                    // Apply push in sprint direction
                    Vec3d velocity = caster.getVelocity();
                    Vec3d horizDir = new Vec3d(velocity.x, 0, velocity.z);
                    if (horizDir.lengthSquared() <= 0.01) {
                        horizDir = new Vec3d(caster.getRotationVec(1.0F).x, 0, caster.getRotationVec(1.0F).z);
                    }
                    if (horizDir.lengthSquared() > 1e-4) {
                        double horizMult = inDomain ? 1.35 : 0.6;
                        double vertLift = inDomain ? 0.38 : 0.25;
                        Vec3d push = horizDir.normalize().multiply(horizMult);
                        target.setVelocity(target.getVelocity().add(push.x, vertLift, push.z));
                        target.velocityModified = true;
                    }
                }
            }
        }
    }

    public static float shatterFrame(LivingEntity entity, DamageSource source, float damage) {
        // Execute only on the server
        if (!entity.getWorld().isClient() && entity.getWorld() instanceof ServerWorld serverWorld) {
            double x = entity.getX();
            double y = entity.getY() + (entity.getHeight() / 2.0); // Center at torso height
            double z = entity.getZ();

            // Get the attacker safely (can be null or a non-LivingEntity such as TNT/falling block)
            LivingEntity attacker = (source != null && source.getAttacker() instanceof LivingEntity livingAttacker)
                    ? livingAttacker
                    : null;

            // Additional Black Flash chance (2%) upon shattering a frame
            if (attacker != null) {
                BlackFlash.blackFlashChance(attacker, entity, 0.02F);
            }

            // Play Frame Shatter sound effect (variation depends on damage)
            if (damage > entity.getMaxHealth() * 0.5F) {
                serverWorld.playSound(null, x, y, z, ModSounds.FRAME_SHATTER_FINISHER, SoundCategory.PLAYERS, 1.0F, 1.0F);
            }
            else if (damage > 0.0) {
                serverWorld.playSound(null, x, y, z, ModSounds.FRAME_SHATTER_FROM_DAMAGE, SoundCategory.PLAYERS, 1.0F, 1.0F);
            }
            else {
                serverWorld.playSound(null, x, y, z, ModSounds.FRAME_SHATTER, SoundCategory.PLAYERS, 1.0F, 1.0F);
            }

            // Spawn Frame Shatter particle
            serverWorld.spawnParticles(
                    ModParticles.FRAME_SHATTER_PARTICLE,
                    x, y, z,
                    1,
                    0.1, 0.1, 0.1,
                    0.1
            );

            // Layer bright critical hit stars
            serverWorld.spawnParticles(
                    ParticleTypes.CRIT,
                    x, y, z,
                    20,
                    0.2, 0.4, 0.2,
                    0.15
            );

            // Enable wall slamming damage
            if (entity instanceof WallSlamData data) {
                // During these 30 ticks the target will be able to take damage from slamming into a wall
                data.yunos$setWallSlamTimer(30);
            }

            // Damage the entity 150% if damage triggered frame shatter
            if (damage > 0.0) {
                damage *= 1.5F;
                return damage;
            }
            // Otherwise deal small damage
            return 5.0F;
        }
        return damage;
    }

    @Override
    public Text getName() {
        return Text.translatable("yunosbosses.spell.projection_sorcery");
    }

    @Override
    public boolean canBeCharged() {
        return false;
    }

    @Override
    public float getManaCost(LivingEntity caster) {
        if (caster instanceof PlayerEntity) {
            SpellComponent component = ModEntityComponents.SPELL_DATA.get(caster);
            if (component.hasAltCastWindow(this)) {
                return 3.0F; // Cost for alt cast
            }
        }
        return 20.0F; // Cost for default cast
    }

    @Override
    public Text getManaCostTooltip(PlayerEntity player) {
        return Text.literal("Mana Cost: 20 (+3 per frame step)").formatted(Formatting.AQUA);
    }

    @Override
    public void appendVariantTooltips(PlayerEntity player, List<Text> tooltip) {
        tooltip.add(Text.literal("\u2022 Recast (Alt-Cast): ").formatted(Formatting.GOLD)
                .append(Text.literal("Teleport through 5 projected frames within 5s (+1 Speed Stack; freezing penalty on fail)").formatted(Formatting.GRAY)));
        tooltip.add(Text.literal("\u2022 Passive (Frame Meter): ").formatted(Formatting.GOLD)
                .append(Text.literal("Melee hits build meter (+25%); at 100%, freezes hit entities").formatted(Formatting.GRAY)));
        tooltip.add(Text.literal("\u2022 Passive (10+ Speed): ").formatted(Formatting.GOLD)
                .append(Text.literal("Sprinting rams into enemies").formatted(Formatting.GRAY)));
    }

    @Override
    public InnateHudData getLeftInnateHudData(PlayerEntity player, SpellComponent component) {
        return new InnateHudData("Speed: " + component.getSpeedStacks() + "/15", 0xFF55FFFF);
    }

    @Override
    public InnateHudData getRightInnateHudData(PlayerEntity player, SpellComponent component) {
        return new InnateHudData("Frame: " + component.getMeter(this) + "%", 0xFF55FF55);
    }
}
