package com.yuno.yunosbosses;

import com.yuno.yunosbosses.animation.ModAnimations;
import com.yuno.yunosbosses.config.HudConfig;
import com.yuno.yunosbosses.entity.ModEntities;
import com.yuno.yunosbosses.entity.client.*;
import com.yuno.yunosbosses.network.*;
import com.yuno.yunosbosses.particle.*;
import com.yuno.yunosbosses.render.*;
import com.yuno.yunosbosses.render.gui.AbilityHudOverlay;
import com.yuno.yunosbosses.event.ModKeybindings;
import com.yuno.yunosbosses.render.gui.DomainClashClient;
import com.yuno.yunosbosses.render.gui.DomainClashOverlay;
import com.yuno.yunosbosses.render.gui.DomainCutsceneManager;
import com.yuno.yunosbosses.render.gui.DomainCutsceneOverlay;
import com.yuno.yunosbosses.render.gui.FlameArrowHudOverlay;
import com.yuno.yunosbosses.render.gui.SpellChargeHudOverlay;
import com.yuno.yunosbosses.util.BeamManager;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.util.SimpleDomainManager;
import com.zigythebird.playeranim.animation.PlayerAnimationController;
import com.zigythebird.playeranim.api.PlayerAnimationAccess;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.particle.v1.ParticleFactoryRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.RegistryKey;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

public class YunosBossesClient implements ClientModInitializer {
    private static RegistryKey<World> lastClientDimension = null;

    private static void resetClientWorldState(MinecraftClient client) {
        BarrierManager.clearClientBarriers();
        SimpleDomainManager.clearClient();
        BeamManager.clear();
        FlameArrowClientHelper.clearAll();
        ProjectionSorceryRenderer.clear();
        BlackFlashRenderer.clear();
        BlackFlashClientHelper.reset();
        DomainCutsceneManager.cancelCutscene();
        DomainClashClient.reset();
        ShaderManager.flashTicks = 0;
        ShaderManager.kaminoFlashTicks = 0;
        ShaderManager.clearDomainShaders(client);
    }

    @Override
    public void onInitializeClient() {
        // Load client HUD preferences (mana bar & spell overlay position/scale)
        HudConfig.load();

        // Register keybindings
        ModKeybindings.register();

        // Register Renderers
        KillingMagicRenderer.register();
        DefensiveMagicRenderer.register();
        ProjectionSorceryRenderer.register();
        BlackFlashRenderer.register();
        DomainClashRenderer.register();
        FlameArrowClientHelper.registerRenderer();

        // Register Entity Renderers
        EntityRendererRegistry.register(ModEntities.UBEL, UbelRenderer::new);
        EntityRendererRegistry.register(ModEntities.METHODE, MethodeRenderer::new);
        EntityRendererRegistry.register(ModEntities.NAOYA, NaoyaRenderer::new);
        EntityRendererRegistry.register(ModEntities.FERN, FernRenderer::new);
        EntityRendererRegistry.register(ModEntities.SLASH_PROJECTILE, SlashProjectileRenderer::new);
        EntityRendererRegistry.register(ModEntities.FLAME_ARROW, FlameArrowRenderer::new);
        EntityRendererRegistry.register(ModEntities.SEVERED_TORSO, SeveredTorsoRenderer::new);
        EntityRendererRegistry.register(ModEntities.USELESS_CHICKEN, UselessChickenRenderer::new);
        EntityRendererRegistry.register(ModEntities.DOMAIN_SHRINE, DomainShrineRenderer::new);
        EntityRendererRegistry.register(ModEntities.DOMAIN_TCMP_EYE, DomainTcmpEyeRenderer::new);

        // Register particle factories
        ParticleFactoryRegistry.getInstance().register(ModParticles.SLASH_IMPACT_SCISSORS_PARTICLE, SlashImpactScissorsParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.LAPSE_BLUE_PARTICLE, LapseBlueParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.REVERSAL_RED_PARTICLE, ReversalRedParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.DISMANTLE_A_PARTICLE, DismantleAParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.DISMANTLE_B_PARTICLE, DismantleBParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.FRAME_SHATTER_PARTICLE, FrameShatterParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.FLAME_EXPLOSION_PARTICLE, FlameExplosionParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.FLAME_EMBER_PARTICLE, FlameEmberParticle.Factory::new);
        ParticleFactoryRegistry.getInstance().register(ModParticles.FLAME_SHOCKWAVE_PARTICLE, FlameShockwaveParticle.Factory::new);

        // Register animations
        ModAnimations.registerAnimations();

        // Register custom HUD
        HudRenderCallback.EVENT.register(new FlameArrowHudOverlay());
        HudRenderCallback.EVENT.register(new AbilityHudOverlay());
        HudRenderCallback.EVENT.register(new DomainCutsceneOverlay());
        HudRenderCallback.EVENT.register(new DomainClashOverlay());
        HudRenderCallback.EVENT.register(new SpellChargeHudOverlay());

        // Register shader manager
        ShaderManager.register();

        // Clear all client-side barrier, effect, and shader state on disconnect
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            client.execute(() -> {
                lastClientDimension = null;
                resetClientWorldState(client);
            });
        });

        // Client tick event that runs 20 times per second
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.world != null) {
                RegistryKey<World> currentDimension = client.world.getRegistryKey();
                if (lastClientDimension != null && !lastClientDimension.equals(currentDimension)) {
                    resetClientWorldState(client);
                }
                lastClientDimension = currentDimension;

                boolean isFrozen = client.world.getTickManager().isFrozen();
                boolean isPaused = client.isPaused();
                if (!isFrozen && !isPaused) {
                    BeamManager.tick();
                    BarrierManager.tick(client.world);
                    SimpleDomainManager.tickClient();
                    FlameArrowClientHelper.tick(client.world);
                    DomainCutsceneManager.tick();
                    DomainClashClient.tick();
                    DomainAtmosphereRenderer.tick(client);
                    BlackFlashRenderer.tick();
                    BlackFlashClientHelper.tick();
                }
            }
        });

        // Receivers

        // Receiver for Beams
        ClientPlayNetworking.registerGlobalReceiver(BeamPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                BeamManager.addBeam(
                        payload.ownerUuid(),
                        payload.start(),
                        payload.range(),
                        payload.chargeTicks(),
                        payload.durationTicks(),
                        payload.radius(),
                        payload.useCustomStart(),
                        payload.direction()
                );
            });
        });

        // Receiver for Barriers
        ClientPlayNetworking.registerGlobalReceiver(BarrierPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                // Add to a client-side list of barriers for the renderer to draw
                BarrierManager.addBarrier(payload.ownerUuid(), payload.position(), payload.direction(), payload.maxTicks(), payload.texture(), payload.radius(), true);
            });
        });

        // Receiver for Barrier Removal
        ClientPlayNetworking.registerGlobalReceiver(RemoveBarrierPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                BarrierManager.removeBarrierClient(payload.ownerUuid());

                if (DomainCutsceneManager.casterUuid != null && DomainCutsceneManager.casterUuid.equals(payload.ownerUuid())) {
                    DomainCutsceneManager.cancelCutscene();
                }

                ShaderManager.clearDomainShaders(context.client());
            });
        });

        // Receiver for Simple Domain outer edge circle
        ClientPlayNetworking.registerGlobalReceiver(SimpleDomainPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                if (payload.active()) {
                    SimpleDomainManager.addClientSimpleDomain(payload.casterUuid(), payload.center(), payload.radius(), payload.durationTicks());
                } else {
                    SimpleDomainManager.removeClientSimpleDomain(payload.casterUuid());
                }
            });
        });

        // Receiver for Flame Arrow 3D Bow Charge VFX & Camera Tension
        ClientPlayNetworking.registerGlobalReceiver(FlameArrowChargePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                FlameArrowClientHelper.onChargeStart(
                        payload.casterUuid(),
                        payload.durationTicks(),
                        payload.potency(),
                        payload.isThermobaric(),
                        payload.singleTargetOnly()
                );
            });
        });

        // Receiver for Flame Arrow Release Muzzle Burst & Launch Recoil
        ClientPlayNetworking.registerGlobalReceiver(FlameArrowReleasePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                FlameArrowClientHelper.onRelease(
                        payload.casterUuid(),
                        payload.origin(),
                        payload.direction(),
                        payload.potency(),
                        payload.isThermobaric(),
                        payload.singleTargetOnly()
                );
            });
        });

        // Receiver for Flame Arrow Multi-Stage Kamino Detonations & Single-Target Direct Hits
        ClientPlayNetworking.registerGlobalReceiver(FlameShockwavePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                FlameArrowClientHelper.onDetonation(
                        payload.center(),
                        payload.maxRadius(),
                        payload.potency(),
                        payload.impactType(),
                        payload.impactDirection()
                );
            });
        });

        // Receiver for Player Animations
        ClientPlayNetworking.registerGlobalReceiver(PlayerAnimationPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                if (context.client().world != null) {
                    PlayerEntity player = context.client().world.getPlayerByUuid(payload.playerUuid());

                    if (player instanceof AbstractClientPlayerEntity clientPlayer) {
                        // Get the animation identifier sent by the server
                        Identifier animId = payload.animationId();

                        var layer = PlayerAnimationAccess.getPlayerAnimationLayer(clientPlayer, ModAnimations.ANIM_SLOT);
                        if (layer instanceof PlayerAnimationController controller) {
                            controller.triggerAnimation(animId);
                        }
                    }
                }
            });
        });

        // Receiver for Domain Cutscenes
        ClientPlayNetworking.registerGlobalReceiver(DomainCutscenePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                DomainCutsceneManager.startCutscene(payload.casterUuid(), payload.domainName(), payload.durationTicks(), payload.isOpenBarrier());
            });
        });

        // Receiver for Domain Clash Start
        ClientPlayNetworking.registerGlobalReceiver(DomainClashStartPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                DomainClashClient.startClash(payload);
            });
        });

        // Receiver for Domain Clash Progress
        ClientPlayNetworking.registerGlobalReceiver(DomainClashProgressPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                DomainClashClient.updateProgress(payload);
            });
        });

        // Receiver for Domain Clash End
        ClientPlayNetworking.registerGlobalReceiver(DomainClashEndPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                DomainClashClient.endClash(payload);
            });
        });

        // Receiver for Projection Sorcery image rendering
        ClientPlayNetworking.registerGlobalReceiver(SpawnImagePayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                // Look up the entity on the client's side using the ID from the packet
                if (context.client().world != null) {
                    Entity entity = context.client().world.getEntityById(payload.entityId());

                    if (entity instanceof LivingEntity livingCaster) {
                        ProjectionSorceryRenderer.addImage(
                                livingCaster,
                                payload.position(),
                                payload.ticks(),
                                payload.hasCustomOrientation(),
                                payload.yaw(),
                                payload.pitch(),
                                payload.animOffsetTicks()
                        );
                    }
                }
            });
        });

        // Receiver for Black Flash visual and camera effects
        ClientPlayNetworking.registerGlobalReceiver(BlackFlashPayload.ID, (payload, context) -> {
            context.client().execute(() -> {
                BlackFlashClientHelper.handleBlackFlashPacket(
                        new Vec3d(payload.x(), payload.y(), payload.z()),
                        payload.attackerUuid(),
                        payload.targetUuid(),
                        payload.isFinisher(),
                        payload.chainCount()
                );
            });
        });
    }
}
