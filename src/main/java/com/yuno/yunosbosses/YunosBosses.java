package com.yuno.yunosbosses;

import com.yuno.yunosbosses.block.ModBlocks;
import com.yuno.yunosbosses.component.ModEntityComponents;
import com.yuno.yunosbosses.domain.clash.DomainClashManager;
import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.ModEntities;
import com.yuno.yunosbosses.event.ModCommands;
import com.yuno.yunosbosses.event.ModEvents;
import com.yuno.yunosbosses.item.ModItemGroups;
import com.yuno.yunosbosses.item.ModItems;
import com.yuno.yunosbosses.item.custom.StaffItem;
import com.yuno.yunosbosses.network.*;
import com.yuno.yunosbosses.particle.ModParticles;
import com.yuno.yunosbosses.sound.BlackFlashSoundManager;
import com.yuno.yunosbosses.sound.ModSounds;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.spell.implementation.misc.ProjectionSorcery;
import com.yuno.yunosbosses.spell.implementation.offensive.CuttingMagicReelseiden;
import com.yuno.yunosbosses.unlock.UnlockManager;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.util.BlackFlash;
import com.yuno.yunosbosses.util.BossContributionTracker;
import com.yuno.yunosbosses.util.BossTotemTracker;
import com.yuno.yunosbosses.util.DelayedServerEffects;
import com.yuno.yunosbosses.util.SimpleDomainManager;
import com.yuno.yunosbosses.world.DomainFloorPersistentState;
import com.yuno.yunosbosses.world.ModEntitySpawns;
import com.yuno.yunosbosses.world.ModGameRules;
import com.yuno.yunosbosses.world.ModLootTableModifiers;
import net.fabricmc.api.ModInitializer;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.ActionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class YunosBosses implements ModInitializer {
	public static final String MOD_ID = "yunosbosses";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// This code runs as soon as Minecraft is in a mod-load-ready state.
		// However, some things (like resources) may still be uninitialized.
		// Proceed with mild caution.

		ModItemGroups.registerItemGroups();
		ModItems.registerModItems();
		ModSpells.registerModSpells();
		ModCommands.register();
		ModEntities.registerModEntities();
		ModParticles.registerParticles();
		ModSounds.registerSounds();
		ModEffects.registerEffects();
		ModEvents.registerEvents();
		ModBlocks.registerModBlocks();
		ModEntitySpawns.registerEntitySpawns();
		ModLootTableModifiers.registerLootTableModifiers();
		ModGameRules.register();
		UnlockManager.register();

		// Register payload types
		ModMessages.registerC2SPackets();
		BeamPayload.register();
		BarrierPayload.register();
		RemoveBarrierPayload.register();
		SimpleDomainPayload.register();
		FlameArrowChargePayload.register();
		FlameArrowReleasePayload.register();
		FlameShockwavePayload.register();
		PlayerAnimationPayload.register();
		DomainCutscenePayload.register();
		SpawnImagePayload.register();
		BlackFlashPayload.register();
		DomainClashStartPayload.register();
		DomainClashProgressPayload.register();
		DomainClashEndPayload.register();

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			DelayedServerEffects.tick();
			DomainClashManager.serverTick(server);

			for (ServerWorld world : server.getWorlds()) {
				BarrierManager.tick(world);
				SimpleDomainManager.tick(world);
			}
		});

		// Clean up any orphaned domain floors left behind by a hard server crash on the previous session
		ServerLifecycleEvents.SERVER_STARTED.register(DomainFloorPersistentState::cleanupOrphanedFloors);

		// Restore active domain blocks/entities and clear static state when a world or server stops
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			BarrierManager.onServerStopping(server);
			DomainClashManager.onServerStopping();
			SimpleDomainManager.clearServer();
			DelayedServerEffects.clear();
			BlackFlash.clearState();
			BlackFlashSoundManager.clearState();
			ProjectionSorcery.clearState();
			CuttingMagicReelseiden.clearState();
			StaffItem.clearState();
			UnlockManager.clearState();
			BossTotemTracker.clearAll();
			BossContributionTracker.clearAll();
		});

		// Stop block breaking when transformed
		AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) -> {
			var transformData = ModEntityComponents.TRANSFORMATION_DATA.get(player);
			if (transformData.isTransformed()) {
				return ActionResult.FAIL; // Cancels the block break
			}
			return ActionResult.PASS;
		});

		// Stop entity attacks when transformed or when sprinting with 10+ speed stacks
		AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
			var transformData = ModEntityComponents.TRANSFORMATION_DATA.get(player);
			if (transformData.isTransformed()) {
				return ActionResult.FAIL; // Cancels the vanilla hit
			}

			var spellData = ModEntityComponents.SPELL_DATA.get(player);
			if (player.isSprinting() && spellData.getSpeedStacks() >= 10) {
				return ActionResult.FAIL;
			}
			return ActionResult.PASS;
		});
	}
}
