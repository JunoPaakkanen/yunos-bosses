package com.yuno.yunosbosses.event;

import com.yuno.yunosbosses.YunosBosses;
import com.yuno.yunosbosses.domain.clash.DomainClashManager;
import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.YunosBossEntity;
import com.yuno.yunosbosses.sound.BlackFlashSoundManager;
import com.yuno.yunosbosses.spell.implementation.offensive.CuttingMagicReelseiden;
import com.yuno.yunosbosses.unlock.UnlockManager;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.util.BlackFlash;
import com.yuno.yunosbosses.util.BossContributionTracker;
import com.yuno.yunosbosses.util.BossTotemTracker;
import com.yuno.yunosbosses.util.SimpleDomainManager;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.Box;

import java.util.List;
import java.util.UUID;

public class ModEvents {

    public static void registerEvents() {

        YunosBosses.LOGGER.info("Registering Mod Events for " + YunosBosses.MOD_ID);

        // Fail-safe cleanup: when an entity dies on the server, destroy any owned active domains
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity.getWorld() instanceof ServerWorld serverWorld) {
                BarrierManager.onOwnerDeath(entity, serverWorld);
            }
        });

        // Clean up per-entity static trackers when an entity is permanently removed (killed, discarded, despawned)
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            Entity.RemovalReason reason = entity.getRemovalReason();
            if (reason == null || !reason.shouldDestroy()) return;

            UUID uuid = entity.getUuid();
            if (entity instanceof YunosBossEntity) {
                BossContributionTracker.clearBoss(uuid);
                BossTotemTracker.clearBoss(uuid);
            }
            if (entity instanceof LivingEntity) {
                BlackFlash.clearEntity(uuid);
                BlackFlashSoundManager.clearEntity(uuid);
                CuttingMagicReelseiden.clearCaster(uuid);
            }
        });

        // Clean up active domains, domain clashes, pending casts, and simple domains when a player disconnects
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayerEntity player = handler.getPlayer();
            if (player == null) return;
            UUID uuid = player.getUuid();
            ServerWorld world = player.getWorld() instanceof ServerWorld sw ? sw : null;

            BarrierManager.destroyDomainsOwnedBy(uuid, server, world);
            DomainClashManager.handleEntityLeaveOrChangeWorld(uuid);
            SimpleDomainManager.removeForCaster(uuid, server);
            UnlockManager.clearPlayer(uuid);
            BlackFlash.clearEntity(uuid);
            BlackFlashSoundManager.clearEntity(uuid);
            CuttingMagicReelseiden.clearCaster(uuid);
        });

        // Clean up active domains, domain clashes, pending casts, and simple domains when a player switches dimensions
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> {
            if (player == null) return;
            UUID uuid = player.getUuid();

            BarrierManager.destroyDomainsOwnedBy(uuid, destination.getServer(), origin);
            DomainClashManager.handleEntityLeaveOrChangeWorld(uuid);
            SimpleDomainManager.removeForCaster(uuid, destination.getServer());
            UnlockManager.clearPlayer(uuid);
        });

        // Ensure bosses never target or spawncamp a respawned player
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (newPlayer.getWorld() instanceof ServerWorld serverWorld) {
                Box searchBox = newPlayer.getBoundingBox().expand(128.0);
                List<MobEntity> nearbyBosses = serverWorld.getEntitiesByClass(MobEntity.class, searchBox,
                        mob -> mob instanceof YunosBossEntity && (mob.getTarget() == newPlayer || mob.getTarget() == oldPlayer || mob.getAttacker() == newPlayer || mob.getAttacker() == oldPlayer));
                for (MobEntity boss : nearbyBosses) {
                    boss.setTarget(null);
                    boss.setAttacker(null);
                    boss.getNavigation().stop();
                }
            }
        });

        // Prevent left-clicking/attacking entirely when frozen
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (player.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
                return ActionResult.FAIL; // Cancels the attack block
            }
            return ActionResult.PASS;
        });

        // Prevent right-clicking items
        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (player.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
                return ActionResult.FAIL; // Cancels using items
            }
            return ActionResult.PASS;
        });

        // Prevent right-clicking blocks
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (player.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
                return ActionResult.FAIL; // Cancels block interaction
            }
            return ActionResult.PASS;
        });
    }
}
