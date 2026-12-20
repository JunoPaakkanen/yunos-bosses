package com.yuno.yunosbosses.mixin;

import com.yuno.yunosbosses.effect.AntiTeleportEffect;
import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.util.WallSlamData;
import com.yuno.yunosbosses.util.HitstopData;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.network.packet.s2c.play.PositionFlag;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.TeleportTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(Entity.class)
public abstract class EntityMixin implements WallSlamData, HitstopData {

    @Shadow
    public boolean horizontalCollision;

    @Inject(method = "teleportTo", at = @At("HEAD"), cancellable = true)
    private void yunosbosses$cancelTeleportTo(TeleportTarget target, CallbackInfoReturnable<Entity> cir) {
        if (!AntiTeleportEffect.isBypassing() && (Object) this instanceof LivingEntity living && living.hasStatusEffect(ModEffects.ANTI_TELEPORT)) {
            AntiTeleportEffect.onTeleportBlocked(living);
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "teleport(Lnet/minecraft/server/world/ServerWorld;DDDLjava/util/Set;FFZ)Z", at = @At("HEAD"), cancellable = true)
    private void yunosbosses$cancelServerTeleport(ServerWorld world, double destX, double destY, double destZ, Set<PositionFlag> flags, float yaw, float pitch, boolean resetCamera, CallbackInfoReturnable<Boolean> cir) {
        if (!AntiTeleportEffect.isBypassing() && (Object) this instanceof LivingEntity living && living.hasStatusEffect(ModEffects.ANTI_TELEPORT)) {
            AntiTeleportEffect.onTeleportBlocked(living);
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "requestTeleport", at = @At("HEAD"), cancellable = true)
    private void yunosbosses$cancelRequestTeleport(double destX, double destY, double destZ, CallbackInfo ci) {
        if (!AntiTeleportEffect.isBypassing() && (Object) this instanceof LivingEntity living && living.hasStatusEffect(ModEffects.ANTI_TELEPORT)) {
            AntiTeleportEffect.onTeleportBlocked(living);
            ci.cancel();
        }
    }

    @Inject(method = "requestTeleportAndDismount", at = @At("HEAD"), cancellable = true)
    private void yunosbosses$cancelRequestTeleportAndDismount(double destX, double destY, double destZ, CallbackInfo ci) {
        if (!AntiTeleportEffect.isBypassing() && (Object) this instanceof LivingEntity living && living.hasStatusEffect(ModEffects.ANTI_TELEPORT)) {
            AntiTeleportEffect.onTeleportBlocked(living);
            ci.cancel();
        }
    }

    @Inject(method = "requestTeleportOffset", at = @At("HEAD"), cancellable = true)
    private void yunosbosses$cancelRequestTeleportOffset(double destX, double destY, double destZ, CallbackInfo ci) {
        if (!AntiTeleportEffect.isBypassing() && (Object) this instanceof LivingEntity living && living.hasStatusEffect(ModEffects.ANTI_TELEPORT)) {
            AntiTeleportEffect.onTeleportBlocked(living);
            ci.cancel();
        }
    }

    @Unique
    private int yunos$wallSlamTimer = 0;

    @Override
    public int yunos$getWallSlamTimer() { return this.yunos$wallSlamTimer; }

    @Override
    public void yunos$setWallSlamTimer(int ticks) { this.yunos$wallSlamTimer = ticks; }

    @Inject(method = "tick", at = @At("TAIL"))
    private void yunos$decrementTimer(CallbackInfo ci) {
        if (this.yunos$wallSlamTimer > 0) {
            this.yunos$wallSlamTimer--;
        }
    }

    @Inject(method = "move", at = @At("TAIL"))
    private void detectWallSlam(MovementType type, Vec3d movement, CallbackInfo ci) {
        // Only apply wall slam to living entities on the server
        if ((Object) this instanceof LivingEntity living && living.getWorld() instanceof ServerWorld serverWorld) {

            // --- WALL SLAM ---
            if (this.horizontalCollision && this.yunos$getWallSlamTimer() > 0) {
                double velocitySq = movement.horizontalLengthSquared();

                // Check if moving fast enough (adjust 0.02 as needed)
                if (velocitySq > 0.02) {
                    float speed = (float) Math.sqrt(velocitySq);

                    // Damage calculation
                    float damage = speed * 11.0f;

                    living.damage(serverWorld, living.getDamageSources().flyIntoWall(), damage);

                    // Explosion sound
                    serverWorld.playSound(null, living.getX(), living.getY(), living.getZ(),
                            SoundEvents.ENTITY_GENERIC_EXPLODE, SoundCategory.HOSTILE, 1.0f, 1.2f);

                    // Explosion particles
                    serverWorld.spawnParticles(ParticleTypes.EXPLOSION,
                            living.getX(), living.getY() + 1.0, living.getZ(),
                            3,
                            0.3, 0.3, 0.3,
                            0.0);

                    this.yunos$wallSlamTimer = 0;
                }
            }
        }
    }

    @Unique
    private int yunos$hitstopTicks = 0;

    @Override
    public int yunos$getHitstopTicks() { return this.yunos$hitstopTicks; }

    @Override
    public void yunos$setHitstopTicks(int ticks) { this.yunos$hitstopTicks = ticks; }

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void yunos$handleHitstopTick(CallbackInfo ci) {
        if (this.yunos$hitstopTicks > 0) {
            this.yunos$hitstopTicks--;

            // Lock movement and suspend gravity
            Entity entity = (Entity) (Object) this;
            entity.setVelocity(Vec3d.ZERO);
            entity.velocityDirty = true;
            entity.fallDistance = 0.0F;

            // Completely freeze entity logic (AI, physics, animations) during hitstop
            ci.cancel();
        }
    }
}
