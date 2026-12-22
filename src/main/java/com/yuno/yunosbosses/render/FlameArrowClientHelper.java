package com.yuno.yunosbosses.render;

import com.yuno.yunosbosses.entity.projectile.FlameArrowEntity;
import com.yuno.yunosbosses.network.FlameShockwavePayload;
import com.yuno.yunosbosses.particle.ModParticles;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central client-side VFX & game-feel controller for the Flame Arrow / Kamino (Furnace) spell:
 * - 3D procedural glowing Flame Bow, taut bowstring & forging fire arrow aligned dead-on with crosshair
 * - Muzzle release shock-rings & bow shatter flash
 * - Persistent world-space plasma ribbon & twin corkscrew trails for flying arrows
 * - Multi-stage Kamino Fire Pillar layered with rich Minecraft flame, explosion, lava & smoke particles
 * - Razor-focused single-target piercing burst (Furnace Binding Vow, zero AOE)
 * - 3-axis trauma camera shake, dynamic FOV curve, HUD flash/vignette/letterbox state
 */
public class FlameArrowClientHelper {

    private static final Identifier BARRIER_WHITE_TEXTURE = Identifier.of("yunosbosses", "textures/effect/barrier_white.png");

    // --- Active World-Space VFX Collections ---
    private static final Map<UUID, ActiveCharge> ACTIVE_CHARGES = new HashMap<>();
    private static final List<ReleaseBurst> ACTIVE_RELEASES = new ArrayList<>();
    private static final Map<Integer, ArrowTrail> ACTIVE_TRAILS = new HashMap<>();
    private static final List<FlameDetonationEffect> ACTIVE_DETONATIONS = new CopyOnWriteArrayList<>();
    private static final List<DirectHitBurst> ACTIVE_DIRECT_HITS = new ArrayList<>();

    // --- Camera Shake (3-Axis Trauma System) ---
    private static float shakeTrauma = 0.0f;
    private static float prevShakeTrauma = 0.0f;
    private static float shakeFrequency = 1.0f;
    private static float shakeTime = 0.0f;

    // --- Dynamic FOV State ---
    private static float currentFovOffset = 0.0f; // Added to 1.0F
    private static float targetFovOffset = 0.0f;
    private static int fovPulseTicks = 0;
    private static int fovPulseMaxTicks = 1;
    private static float fovPulseStart = 0.0f;

    // --- HUD Overlay State ---
    private static float hudChargeVignette = 0.0f;
    private static float prevHudChargeVignette = 0.0f;
    private static float hudFlashIntensity = 0.0f;
    private static float prevHudFlashIntensity = 0.0f;
    private static int hudFlashAge = 0;
    private static int hudFlashDuration = 1;
    private static float hudFlashPeak = 0.0f;
    private static float hudLetterbox = 0.0f;
    private static float prevHudLetterbox = 0.0f;
    private static int hudLetterboxHoldTicks = 0;

    // =========================================================================
    // Registration & Lifecycle
    // =========================================================================

    public static void registerRenderer() {
        WorldRenderEvents.AFTER_ENTITIES.register(FlameArrowClientHelper::render);
    }

    public static void clearAll() {
        ACTIVE_CHARGES.clear();
        ACTIVE_RELEASES.clear();
        ACTIVE_TRAILS.clear();
        ACTIVE_DETONATIONS.clear();
        ACTIVE_DIRECT_HITS.clear();

        shakeTrauma = 0.0f;
        prevShakeTrauma = 0.0f;
        shakeTime = 0.0f;

        currentFovOffset = 0.0f;
        targetFovOffset = 0.0f;
        fovPulseTicks = 0;

        hudChargeVignette = 0.0f;
        prevHudChargeVignette = 0.0f;
        hudFlashIntensity = 0.0f;
        prevHudFlashIntensity = 0.0f;
        hudFlashAge = 0;
        hudFlashDuration = 1;
        hudFlashPeak = 0.0f;
        hudLetterbox = 0.0f;
        prevHudLetterbox = 0.0f;
        hudLetterboxHoldTicks = 0;
    }

    // =========================================================================
    // Network Event Entry Points
    // =========================================================================

    public static void onChargeStart(UUID casterUuid, int durationTicks, float potency, boolean isThermobaric, boolean singleTargetOnly) {
        ACTIVE_CHARGES.put(casterUuid, new ActiveCharge(casterUuid, Math.max(10, durationTicks), potency, isThermobaric, singleTargetOnly));

        MinecraftClient client = MinecraftClient.getInstance();
        if (isThermobaric && client.player != null) {
            Entity caster = findEntityByUuid(client.world, casterUuid);
            if (caster == null || caster.getPos().squaredDistanceTo(client.player.getPos()) <= 96.0 * 96.0) {
                hudLetterboxHoldTicks = Math.max(hudLetterboxHoldTicks, durationTicks + 22);
            }
        }
    }

    public static void onRelease(UUID casterUuid, Vec3d origin, Vec3d direction, float potency, boolean isThermobaric, boolean singleTargetOnly) {
        ACTIVE_CHARGES.remove(casterUuid);

        Vec3d safeDir = direction.lengthSquared() > 1e-6 ? direction.normalize() : new Vec3d(0, 0, 1);
        ACTIVE_RELEASES.add(new ReleaseBurst(origin, safeDir, potency, isThermobaric, singleTargetOnly));

        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player != null) {
            boolean isLocalCaster = client.player.getUuid().equals(casterUuid);
            double dist = client.player.getPos().distanceTo(origin);

            if (isLocalCaster) {
                // Snappy FOV pop-out + crisp upward pitch recoil + launch trauma!
                triggerFovPulse(isThermobaric ? 0.13f : 0.085f, isThermobaric ? 12 : 9);
                addCameraTrauma(isThermobaric ? 0.50f : 0.36f, 1.35f);
                triggerHudFlash(isThermobaric ? 0.32f : 0.18f, 9);

                // Crisp upward recoil kick (purely feels like unleashing tremendous bow tension)
                client.player.changeLookDirection(0.0, isThermobaric ? -22.0 : -14.0);
            } else if (dist < 24.0) {
                float prox = (float) (1.0 - (dist / 24.0));
                addCameraTrauma(prox * (isThermobaric ? 0.35f : 0.20f), 1.2f);
            }
        }
    }

    public static void onDetonation(Vec3d center, float maxRadius, float potency, byte impactType, Vec3d impactDirection) {
        MinecraftClient client = MinecraftClient.getInstance();
        Vec3d safeDir = impactDirection.lengthSquared() > 1e-6 ? impactDirection.normalize() : new Vec3d(0, -1, 0);

        if (impactType == FlameShockwavePayload.TYPE_DIRECT_HIT) {
            ACTIVE_DIRECT_HITS.add(new DirectHitBurst(center, safeDir, maxRadius, potency));

            if (client.player != null) {
                double dist = client.player.getPos().distanceTo(center);
                if (dist < 42.0) {
                    float prox = (float) Math.pow(MathHelper.clamp(1.0 - (dist / 42.0), 0.0, 1.0), 1.3);
                    addCameraTrauma(0.45f * prox, 1.6f);
                    triggerFovPulse(-0.07f * prox, 8);
                    triggerHudFlash(0.42f * prox, 10);
                    if (dist < 18.0) {
                        ShaderManager.triggerKaminoFlash(2);
                    }
                }
            }
            return;
        }

        boolean isThermobaric = (impactType == FlameShockwavePayload.TYPE_THERMOBARIC);
        FlameDetonationEffect detonation = new FlameDetonationEffect(center, maxRadius, potency, isThermobaric);
        ACTIVE_DETONATIONS.add(detonation);

        if (client.player != null) {
            double dist = client.player.getPos().distanceTo(center);
            double feelRange = isThermobaric ? Math.max(maxRadius * 3.8, 120.0) : Math.max(maxRadius * 3.5, 64.0);
            if (dist < feelRange) {
                float prox = (float) Math.pow(MathHelper.clamp(1.0 - (dist / feelRange), 0.0, 1.0), 0.85);
                addCameraTrauma((isThermobaric ? 1.0f : 0.72f) * prox, isThermobaric ? 0.85f : 1.05f);
                triggerFovPulse((isThermobaric ? -0.14f : -0.09f) * prox, isThermobaric ? 16 : 12);
                triggerHudFlash((isThermobaric ? 0.76f : 0.56f) * prox, isThermobaric ? 26 : 18);

                if (isThermobaric) {
                    hudLetterboxHoldTicks = Math.max(hudLetterboxHoldTicks, 48);
                    // 2-beat anime impact frame: 4 ticks negative invert -> 4 ticks solar furnace flash!
                    if (dist < Math.max(maxRadius * 3.0, 96.0)) {
                        ShaderManager.triggerThermobaricImpactFrames(4, 4);
                    }
                } else if (dist < Math.max(maxRadius * 2.2, 34.0)) {
                    // Crisp solar-burn impact frame for nearby standard Flame Arrow detonations
                    ShaderManager.triggerKaminoFlash(potency >= 1.5f ? 3 : 2);
                }
            }
        }
    }

    // =========================================================================
    // Camera Feel, FOV & HUD Query API
    // =========================================================================

    public static float getFovMultiplier() {
        return MathHelper.clamp(1.0f + currentFovOffset, 0.72f, 1.24f);
    }

    public static float getCameraShakeYaw(float tickProgress) {
        float t = MathHelper.lerp(tickProgress, prevShakeTrauma, shakeTrauma);
        if (t <= 0.001f) return 0.0f;
        float amp = t * t * 3.2f;
        float time = (shakeTime + tickProgress) * shakeFrequency;
        return amp * (MathHelper.sin(time * 2.13f) * 0.65f + MathHelper.sin(time * 4.71f) * 0.35f);
    }

    public static float getCameraShakePitch(float tickProgress) {
        float t = MathHelper.lerp(tickProgress, prevShakeTrauma, shakeTrauma);
        if (t <= 0.001f) return 0.0f;
        float amp = t * t * 2.6f;
        float time = (shakeTime + tickProgress) * shakeFrequency;
        return amp * (MathHelper.cos(time * 1.87f) * 0.65f + MathHelper.sin(time * 5.29f) * 0.35f);
    }

    public static float getCameraShakeRoll(float tickProgress) {
        float t = MathHelper.lerp(tickProgress, prevShakeTrauma, shakeTrauma);
        if (t <= 0.001f) return 0.0f;
        float amp = t * t * 2.1f;
        float time = (shakeTime + tickProgress) * shakeFrequency;
        return amp * (MathHelper.sin(time * 1.43f + 1.1f) * 0.70f + MathHelper.cos(time * 3.61f) * 0.30f);
    }

    public static float getHudChargeVignette(float tickProgress) {
        return MathHelper.lerp(tickProgress, prevHudChargeVignette, hudChargeVignette);
    }

    public static float getHudFlashIntensity(float tickProgress) {
        return MathHelper.lerp(tickProgress, prevHudFlashIntensity, hudFlashIntensity);
    }

    public static float getHudFlashProgress(float tickProgress) {
        if (hudFlashDuration <= 0) return 1.0f;
        return MathHelper.clamp((hudFlashAge + tickProgress) / hudFlashDuration, 0.0f, 1.0f);
    }

    public static float getHudLetterboxAmount(float tickProgress) {
        return MathHelper.lerp(tickProgress, prevHudLetterbox, hudLetterbox);
    }

    private static void addCameraTrauma(float amount, float frequency) {
        shakeTrauma = MathHelper.clamp(shakeTrauma + amount, 0.0f, 1.0f);
        shakeFrequency = MathHelper.lerp(0.5f, shakeFrequency, frequency);
    }

    private static void triggerFovPulse(float startOffset, int durationTicks) {
        fovPulseStart = startOffset;
        fovPulseTicks = Math.max(1, durationTicks);
        fovPulseMaxTicks = fovPulseTicks;
    }

    private static void triggerHudFlash(float peak, int durationTicks) {
        if (peak >= hudFlashIntensity * 0.85f) {
            hudFlashPeak = MathHelper.clamp(peak, 0.0f, 0.85f);
            hudFlashIntensity = hudFlashPeak;
            hudFlashAge = 0;
            hudFlashDuration = Math.max(4, durationTicks);
        }
    }

    // =========================================================================
    // Per-Tick Client Simulation
    // =========================================================================

    public static void tick(ClientWorld world) {
        MinecraftClient client = MinecraftClient.getInstance();
        UUID localUuid = client.player != null ? client.player.getUuid() : null;

        // 1. Update camera trauma decay
        prevShakeTrauma = shakeTrauma;
        shakeTime += 1.0f;
        if (shakeTrauma > 0.0f) {
            shakeTrauma = Math.max(0.0f, shakeTrauma - (0.042f + shakeTrauma * 0.035f));
        }

        // 2. Update active bow charges & local caster tension feel
        boolean localCharging = false;
        float localChargeVignetteTarget = 0.0f;
        float localChargeFovTarget = 0.0f;

        Iterator<Map.Entry<UUID, ActiveCharge>> chargeIt = ACTIVE_CHARGES.entrySet().iterator();
        while (chargeIt.hasNext()) {
            ActiveCharge charge = chargeIt.next().getValue();
            charge.age++;
            Entity casterEntity = findEntityByUuid(world, charge.casterUuid);
            if (charge.age > charge.durationTicks + 4 || (casterEntity != null && !casterEntity.isAlive())) {
                chargeIt.remove();
                continue;
            }

            if (casterEntity instanceof LivingEntity caster) {
                spawnClientChargeEmbers(world, caster, charge);
            }

            if (charge.casterUuid.equals(localUuid)) {
                localCharging = true;
                float norm = MathHelper.clamp((float) charge.age / (float) charge.durationTicks, 0.0f, 1.0f);
                float eased = norm * norm * (3.0f - 2.0f * norm);

                localChargeFovTarget = (charge.isThermobaric ? -0.17f : -0.12f) * eased;
                localChargeVignetteTarget = (charge.isThermobaric ? 0.92f : 0.64f) * eased;

                // Subtle escalating hand-strain tremor from tick 16..27, then breathless stillness ticks 28..30!
                if (charge.age >= 16 && charge.age <= charge.durationTicks - 3) {
                    float strain = (charge.age - 16.0f) / Math.max(1.0f, (charge.durationTicks - 19.0f));
                    float tremorCap = charge.isThermobaric ? 0.28f : 0.19f;
                    shakeTrauma = Math.max(shakeTrauma, strain * tremorCap);
                    shakeFrequency = 2.4f;
                } else if (charge.age > charge.durationTicks - 3) {
                    // Dead-still inhale before release snap
                    shakeTrauma *= 0.25f;
                }
            }
        }

        // 3. Update release bursts
        Iterator<ReleaseBurst> relIt = ACTIVE_RELEASES.iterator();
        while (relIt.hasNext()) {
            ReleaseBurst burst = relIt.next();
            burst.age++;
            if (burst.age >= burst.maxAge) {
                relIt.remove();
            }
        }

        // 4. Track flying FlameArrowEntities for persistent world-space plasma trails
        Set<Integer> liveArrowIds = new HashSet<>();
        for (Entity entity : world.getEntities()) {
            if (entity instanceof FlameArrowEntity arrow && arrow.isAlive()) {
                int id = arrow.getId();
                liveArrowIds.add(id);
                ArrowTrail trail = ACTIVE_TRAILS.computeIfAbsent(id,
                        k -> new ArrowTrail(arrow.getPotency(), arrow.isThermobaricFinisher(), arrow.isSingleTargetOnly()));
                trail.addSample(arrow.getPos());
            }
        }
        Iterator<Map.Entry<Integer, ArrowTrail>> trailIt = ACTIVE_TRAILS.entrySet().iterator();
        while (trailIt.hasNext()) {
            Map.Entry<Integer, ArrowTrail> entry = trailIt.next();
            ArrowTrail trail = entry.getValue();
            if (!liveArrowIds.contains(entry.getKey())) {
                trail.fading = true;
            }
            trail.tick();
            if (trail.isExpired()) {
                trailIt.remove();
            }
        }

        // 5. Update multi-stage detonations (updraft particles + shockwave-arrival camera punch!)
        float smolderVignette = 0.0f;
        for (FlameDetonationEffect det : ACTIVE_DETONATIONS) {
            det.tick(world);
            if (client.player != null) {
                double dist = client.player.getPos().distanceTo(det.center);
                // Detect when the primary ground shockwave front crosses the local player's position!
                if (!det.shockwaveCrossedPlayer && dist > 3.5 && dist <= det.maxRadius * 1.45) {
                    float waveRadius = det.getPrimaryShockwaveRadius(0.0f);
                    if (waveRadius >= dist) {
                        det.shockwaveCrossedPlayer = true;
                        float falloff = (float) MathHelper.clamp(1.0 - (dist / (det.maxRadius * 1.6)), 0.15, 1.0);
                        addCameraTrauma((det.isThermobaric ? 0.65f : 0.42f) * falloff, 0.9f);
                        triggerFovPulse((det.isThermobaric ? 0.08f : 0.05f) * falloff, 10);
                    }
                }
                // Warm smoldering atmospheric edge glow while standing near an active Kamino pillar
                if (dist < det.maxRadius * 2.0) {
                    float life = 1.0f - ((float) det.age / det.pillarLifetime);
                    float distFade = (float) (1.0 - (dist / (det.maxRadius * 2.0)));
                    smolderVignette = Math.max(smolderVignette, Math.max(0.0f, life) * distFade * (det.isThermobaric ? 0.65f : 0.35f));
                }
            }
        }
        ACTIVE_DETONATIONS.removeIf(FlameDetonationEffect::isExpired);

        // 6. Update single-target direct hit bursts
        Iterator<DirectHitBurst> dhIt = ACTIVE_DIRECT_HITS.iterator();
        while (dhIt.hasNext()) {
            DirectHitBurst burst = dhIt.next();
            burst.age++;
            if (burst.age >= burst.maxAge) {
                dhIt.remove();
            }
        }

        // 7. Smooth FOV blending
        if (fovPulseTicks > 0) {
            float progress = 1.0f - ((float) fovPulseTicks / (float) fovPulseMaxTicks);
            // Quick snap then smooth damped recovery
            float envelope = (1.0f - progress) * (1.0f - progress);
            targetFovOffset = fovPulseStart * envelope;
            fovPulseTicks--;
        } else if (localCharging) {
            targetFovOffset = localChargeFovTarget;
        } else {
            targetFovOffset = 0.0f;
        }
        currentFovOffset = MathHelper.lerp(0.32f, currentFovOffset, targetFovOffset);
        if (Math.abs(currentFovOffset) < 0.001f && targetFovOffset == 0.0f) {
            currentFovOffset = 0.0f;
        }

        // 8. Smooth HUD vignette, flash & letterbox updates
        prevHudChargeVignette = hudChargeVignette;
        float desiredVignette = Math.max(localChargeVignetteTarget, smolderVignette);
        hudChargeVignette = MathHelper.lerp(desiredVignette > hudChargeVignette ? 0.22f : 0.14f, hudChargeVignette, desiredVignette);
        if (hudChargeVignette < 0.002f && desiredVignette == 0.0f) hudChargeVignette = 0.0f;

        prevHudFlashIntensity = hudFlashIntensity;
        if (hudFlashIntensity > 0.001f) {
            hudFlashAge++;
            float p = MathHelper.clamp((float) hudFlashAge / (float) hudFlashDuration, 0.0f, 1.0f);
            hudFlashIntensity = hudFlashPeak * (float) Math.pow(1.0f - p, 2.2);
            if (p >= 1.0f) hudFlashIntensity = 0.0f;
        }

        prevHudLetterbox = hudLetterbox;
        if (hudLetterboxHoldTicks > 0) {
            hudLetterboxHoldTicks--;
            hudLetterbox = Math.min(1.0f, hudLetterbox + 0.14f);
        } else if (hudLetterbox > 0.0f) {
            hudLetterbox = Math.max(0.0f, hudLetterbox - 0.08f);
        }
    }

    private static void spawnClientChargeEmbers(ClientWorld world, LivingEntity caster, ActiveCharge charge) {
        if (charge.age < 3 || charge.age > charge.durationTicks) return;
        Vec3d eyePos = caster.getEyePos();
        Vec3d look = caster.getRotationVec(1.0f).normalize();
        Vec3d right = safeRight(look);
        Vec3d up = right.crossProduct(look).normalize();
        Vec3d focus = eyePos.add(look.multiply(1.15)).add(right.multiply(0.10)).add(up.multiply(-0.14));

        int count = charge.isThermobaric ? 4 : 2;
        for (int i = 0; i < count; i++) {
            double ang = world.random.nextDouble() * Math.PI * 2.0;
            double rad = (charge.isThermobaric ? 1.8 : 0.9) + world.random.nextDouble() * (charge.isThermobaric ? 2.4 : 0.9);
            Vec3d pos = focus
                    .add(right.multiply(Math.cos(ang) * rad))
                    .add(up.multiply(Math.sin(ang) * rad))
                    .add(look.multiply((world.random.nextDouble() - 0.25) * 0.8));
            Vec3d vel = focus.subtract(pos).normalize().multiply(charge.isThermobaric ? 0.28 : 0.16);
            world.addParticleClient(ModParticles.FLAME_EMBER_PARTICLE, pos.x, pos.y, pos.z, vel.x, vel.y, vel.z);
        }

        // Crisp vanilla Minecraft flame sparks flickering off the arrowhead while drawing
        if (charge.age % 2 == 0) {
            Vec3d sparkPos = focus.add(look.multiply(0.35))
                    .add(right.multiply((world.random.nextDouble() - 0.5) * 0.14))
                    .add(up.multiply((world.random.nextDouble() - 0.5) * 0.14));
            world.addParticleClient(charge.singleTargetOnly ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.SMALL_FLAME,
                    sparkPos.x, sparkPos.y, sparkPos.z,
                    (world.random.nextDouble() - 0.5) * 0.02,
                    0.02 + world.random.nextDouble() * 0.02,
                    (world.random.nextDouble() - 0.5) * 0.02);
        }
    }

    // =========================================================================
    // Master 3D World-Space Rendering (WorldRenderEvents.AFTER_ENTITIES)
    // =========================================================================

    private static void render(WorldRenderContext context) {
        if (ACTIVE_CHARGES.isEmpty() && ACTIVE_RELEASES.isEmpty() && ACTIVE_TRAILS.isEmpty()
                && ACTIVE_DETONATIONS.isEmpty() && ACTIVE_DIRECT_HITS.isEmpty()) {
            return;
        }

        MinecraftClient client = MinecraftClient.getInstance();
        ClientWorld world = client.world;
        if (world == null || context.consumers() == null) return;

        MatrixStack matrices = context.matrixStack();
        Camera camera = context.camera();
        Vec3d camPos = camera.getPos();
        float tickDelta = context.tickCounter().getTickProgress(false);

        // 1. In-hand 3D Flame Bow & Forging Arrow
        if (!ACTIVE_CHARGES.isEmpty()) {
            renderActiveCharges(matrices, context, world, client, camera, camPos, tickDelta);
        }

        // 2. Release Muzzle Shock-Cones & Flash
        if (!ACTIVE_RELEASES.isEmpty()) {
            renderReleaseBursts(matrices, context, camPos, tickDelta);
        }

        // 3. Persistent World-Space Flight Plasma Trails
        if (!ACTIVE_TRAILS.isEmpty()) {
            renderArrowTrails(matrices, context, camPos, tickDelta);
        }

        // 4. Multi-Stage Kamino / Furnace Detonations
        if (!ACTIVE_DETONATIONS.isEmpty()) {
            renderDetonations(matrices, context, camPos, tickDelta);
        }

        // 5. Single-Target Direct Hit Piercing Bursts
        if (!ACTIVE_DIRECT_HITS.isEmpty()) {
            renderDirectHitBursts(matrices, context, camPos, tickDelta);
        }
    }

    // =========================================================================
    // 1. 3D In-Hand Flame Bow, Bowstring & Forging Fire Arrow
    // =========================================================================

    private static void renderActiveCharges(MatrixStack matrices, WorldRenderContext context, ClientWorld world,
                                            MinecraftClient client, Camera camera, Vec3d camPos, float tickDelta) {
        VertexConsumer glow = context.consumers().getBuffer(RenderLayer.getLightning());
        UUID localUuid = client.player != null ? client.player.getUuid() : null;
        boolean firstPerson = !camera.isThirdPerson();

        for (ActiveCharge charge : ACTIVE_CHARGES.values()) {
            Entity entity = findEntityByUuid(world, charge.casterUuid);
            if (!(entity instanceof LivingEntity caster) || !caster.isAlive()) continue;

            float ageF = charge.age + tickDelta;
            float norm = MathHelper.clamp(ageF / charge.durationTicks, 0.0f, 1.0f);

            // Sync with flame_arrow.json keyframes: 0-5 ignition/form, 5-23 draw pullback, 23-30 full-draw hold
            float formProgress = MathHelper.clamp(ageF / 6.0f, 0.0f, 1.0f);
            float drawProgress;
            if (ageF <= 5.0f) {
                drawProgress = 0.0f;
            } else if (ageF <= 23.0f) {
                float raw = (ageF - 5.0f) / 18.0f;
                drawProgress = MathHelper.sin(raw * (float) (Math.PI * 0.5));
            } else {
                drawProgress = 1.0f;
            }

            boolean isLocalFirstPerson = firstPerson && charge.casterUuid.equals(localUuid);

            // In 1st-person, lock strictly to the live camera origin & crosshair ray so the arrow points dead-on at the crosshair!
            Vec3d anchorEye = isLocalFirstPerson ? camPos : caster.getCameraPosVec(tickDelta);
            Vec3d look = isLocalFirstPerson
                    ? Vec3d.fromPolar(camera.getPitch(), camera.getYaw()).normalize()
                    : caster.getRotationVec(tickDelta).normalize();
            Vec3d right = safeRight(look);
            Vec3d up = right.crossProduct(look).normalize();

            float bowScale = charge.isThermobaric ? 1.38f : (charge.singleTargetOnly ? 0.92f : 1.05f);
            if (isLocalFirstPerson) {
                bowScale *= 0.80f;
            }

            // Compute bow riser & collinear crosshair aim ray (nock -> riser -> arrowTip -> aimTarget all strictly collinear!)
            double pushOut = Math.min(1.0, ageF / 22.0) * 0.14;
            Vec3d aimTarget = anchorEye.add(look.multiply(36.0));
            Vec3d riserPos;
            if (isLocalFirstPerson) {
                // Framed cleanly below-right of sightline, arrow shaft converging directly into the center crosshair!
                riserPos = anchorEye
                        .add(look.multiply(0.92 + pushOut))
                        .add(right.multiply(0.14))
                        .add(up.multiply(-0.15));
            } else {
                riserPos = anchorEye
                        .add(look.multiply(0.92 + pushOut))
                        .add(right.multiply(0.06))
                        .add(up.multiply(-0.18));
            }

            Vec3d arrowDir = aimTarget.subtract(riserPos);
            if (arrowDir.lengthSquared() < 1e-5) {
                arrowDir = look;
            } else {
                arrowDir = arrowDir.normalize();
            }

            double drawDist = (isLocalFirstPerson ? 0.12 : 0.14) + (isLocalFirstPerson ? 0.42 : 0.48) * drawProgress;
            Vec3d nockPos = riserPos.subtract(arrowDir.multiply(drawDist));

            // Coherent high-tension micro-tremor at full draw (ticks 22..27) applied equally to riser & nock so aim stays dead-on!
            if (ageF >= 22.0f && ageF < charge.durationTicks - 2.0f) {
                double vib = Math.sin(ageF * 3.1) * (charge.isThermobaric ? 0.009 : 0.006);
                Vec3d jitter = up.multiply(vib).add(right.multiply(vib * 0.5));
                riserPos = riserPos.add(jitter);
                nockPos = nockPos.add(jitter);
            }

            // Subtle cant angle on the bow limbs that frames the view without blocking the center crosshair
            Vec3d bowUp = up.multiply(0.94).add(right.multiply(-0.34)).normalize();
            Vec3d bowBack = arrowDir.multiply(-1.0);

            // Palette by variant
            int coreR = 255, coreG = charge.singleTargetOnly ? 255 : 248, coreB = charge.singleTargetOnly ? 245 : 205;
            int midR = 255, midG = charge.singleTargetOnly ? 190 : 140, midB = charge.singleTargetOnly ? 85 : 20;
            int outerR = 255, outerG = charge.singleTargetOnly ? 110 : 48, outerB = charge.singleTargetOnly ? 30 : 8;

            matrices.push();
            matrices.translate(-camPos.x, -camPos.y, -camPos.z);
            Matrix4f mat = matrices.peek().getPositionMatrix();

            // 1A. Curved Incandescent Flame Bow Limbs (parabolic recurve bending backward with drawProgress!)
            float limbHalfSpan = (0.58f + 0.24f * drawProgress) * bowScale * formProgress;
            float limbCurveBack = (0.18f + 0.34f * drawProgress) * bowScale * formProgress;
            int limbSegs = 10;

            Vec3d upperTip = riserPos;
            Vec3d lowerTip = riserPos;

            for (int side = -1; side <= 1; side += 2) {
                Vec3d prevPt = riserPos;
                for (int s = 1; s <= limbSegs; s++) {
                    float t = (float) s / limbSegs;
                    float wave = MathHelper.sin(ageF * 0.75f + t * 5.0f + side) * 0.016f * bowScale;
                    // Elegant recurve S-bend profile
                    float along = t * limbHalfSpan;
                    float back = (t * t) * limbCurveBack - (float) Math.pow(t, 4) * (0.06f * bowScale);
                    Vec3d curPt = riserPos
                            .add(bowUp.multiply(side * along))
                            .add(bowBack.multiply(back))
                            .add(right.multiply(wave));

                    float taper = 1.0f - (t * 0.62f);
                    float wOuter = (0.072f + 0.025f * drawProgress) * bowScale * taper;
                    float wMid = wOuter * 0.56f;
                    float wCore = wOuter * 0.24f;

                    drawBillboardRibbonSeg(glow, mat, prevPt, curPt, camPos, wOuter, wOuter * 0.92f, outerR, outerG, outerB, 145, outerR, outerG, outerB, 130);
                    drawBillboardRibbonSeg(glow, mat, prevPt, curPt, camPos, wMid, wMid * 0.92f, midR, midG, midB, 215, midR, midG, midB, 200);
                    drawBillboardRibbonSeg(glow, mat, prevPt, curPt, camPos, wCore, wCore * 0.92f, coreR, coreG, coreB, 245, coreR, coreG, coreB, 235);

                    prevPt = curPt;
                }
                if (side == 1) upperTip = prevPt;
                else lowerTip = prevPt;
            }

            // 1B. Taut Blazing Bowstring (Upper Tip -> Nock -> Lower Tip)
            if (formProgress > 0.35f) {
                int strAlpha = (int) (MathHelper.clamp((formProgress - 0.35f) / 0.65f, 0.0f, 1.0f) * 235);
                float strGlowW = (0.026f + 0.012f * drawProgress) * bowScale;
                float strCoreW = strGlowW * 0.42f;
                drawBillboardRibbonSeg(glow, mat, upperTip, nockPos, camPos, strGlowW, strGlowW, midR, midG, midB, (int) (strAlpha * 0.72f), midR, midG, midB, (int) (strAlpha * 0.85f));
                drawBillboardRibbonSeg(glow, mat, upperTip, nockPos, camPos, strCoreW, strCoreW, coreR, coreG, coreB, strAlpha, coreR, coreG, coreB, strAlpha);

                drawBillboardRibbonSeg(glow, mat, lowerTip, nockPos, camPos, strGlowW, strGlowW, midR, midG, midB, (int) (strAlpha * 0.72f), midR, midG, midB, (int) (strAlpha * 0.85f));
                drawBillboardRibbonSeg(glow, mat, lowerTip, nockPos, camPos, strCoreW, strCoreW, coreR, coreG, coreB, strAlpha, coreR, coreG, coreB, strAlpha);
            }

            // 1C. Forging Incandescent Fire Arrow (stretches from Nock past Riser straight toward crosshair!)
            float arrowForwardExt = (0.30f + 0.56f * drawProgress) * bowScale * formProgress;
            Vec3d arrowTip = riserPos.add(arrowDir.multiply(arrowForwardExt));
            Vec3d arrowTail = nockPos.subtract(arrowDir.multiply(0.08 * bowScale * drawProgress));

            float shaftOuter = (0.052f + 0.042f * drawProgress) * bowScale;
            float shaftCore = shaftOuter * 0.38f;
            drawBillboardRibbonSeg(glow, mat, arrowTail, arrowTip, camPos, shaftOuter * 0.75f, shaftOuter * 0.95f, outerR, outerG, outerB, 175, midR, midG, midB, 225);
            drawBillboardRibbonSeg(glow, mat, arrowTail, arrowTip, camPos, shaftCore, shaftCore * 1.15f, coreR, coreG, coreB, 250, coreR, coreG, coreB, 255);

            // Sculpted Arrowhead Barbs in world space
            if (drawProgress > 0.10f) {
                Vec3d barbBase = arrowTip.subtract(arrowDir.multiply(0.24 * bowScale));
                Vec3d arrowRight = safeRight(arrowDir);
                Vec3d arrowUp = arrowRight.crossProduct(arrowDir).normalize();
                float barbSpread = (0.11f + 0.08f * drawProgress) * bowScale;

                Vec3d[] barbTips = {
                        barbBase.add(arrowRight.multiply(barbSpread)),
                        barbBase.subtract(arrowRight.multiply(barbSpread)),
                        barbBase.add(arrowUp.multiply(barbSpread)),
                        barbBase.subtract(arrowUp.multiply(barbSpread))
                };
                for (Vec3d bt : barbTips) {
                    drawBillboardRibbonSeg(glow, mat, arrowTip, bt, camPos, 0.032f * bowScale, 0.015f * bowScale,
                            coreR, coreG, coreB, 240, midR, midG, midB, 190);
                }
            }

            // 1D. Spinning Convergence Halo Rings around the Arrow Tip & Riser!
            float ringBaseRadius = (0.44f - 0.24f * drawProgress) * bowScale;
            Vec3d ringCenter = riserPos.add(arrowDir.multiply(0.18 * bowScale));
            Vec3d aRight = safeRight(arrowDir);
            Vec3d aUp = aRight.crossProduct(arrowDir).normalize();

            drawOrientedGlowRing(glow, mat, ringCenter, aRight, aUp, ringBaseRadius, 0.038f * bowScale, 24,
                    ageF * 0.22f, midR, midG, midB, (int) (195 * formProgress));
            drawOrientedGlowRing(glow, mat, ringCenter.add(arrowDir.multiply(0.14 * bowScale)), aRight, aUp,
                    ringBaseRadius * 0.62f, 0.025f * bowScale, 20, -ageF * 0.34f,
                    coreR, coreG, coreB, (int) (220 * formProgress));

            // 1E. Blinding Starburst Ignition Glint at Full Draw (ticks 20..30)!
            if (ageF >= 20.0f) {
                float glintT = MathHelper.clamp((ageF - 20.0f) / 10.0f, 0.0f, 1.0f);
                float glintSize = (0.20f + 0.45f * MathHelper.sin(glintT * (float) Math.PI)) * bowScale * (charge.isThermobaric ? 1.4f : 1.0f);
                int glintAlpha = (int) (MathHelper.clamp(glintT * 1.4f, 0.0f, 1.0f) * 245);
                drawStarburst(glow, mat, arrowTip, aRight, aUp, arrowDir, glintSize, glintSize * 0.14f, coreR, coreG, coreB, glintAlpha);
            }

            // 1F. Thermobaric Ground Ignition Aura Ring around caster's feet!
            if (charge.isThermobaric) {
                Vec3d feetCenter = new Vec3d(
                        MathHelper.lerp(tickDelta, caster.lastRenderX, caster.getX()),
                        MathHelper.lerp(tickDelta, caster.lastRenderY, caster.getY()) + 0.08,
                        MathHelper.lerp(tickDelta, caster.lastRenderZ, caster.getZ())
                );
                float groundRad = 1.6f + 1.8f * norm;
                drawHorizontalRing(glow, mat, feetCenter, groundRad, 0.22f, 36, midR, midG, midB, (int) (155 * formProgress));
                drawHorizontalRing(glow, mat, feetCenter.add(0, 0.04, 0), groundRad * 0.68f, 0.12f, 28, coreR, coreG, coreB, (int) (185 * formProgress));
            }

            matrices.pop();
        }
    }

    // =========================================================================
    // 2. Release Muzzle Shock-Cones & Flash Burst
    // =========================================================================

    private static void renderReleaseBursts(MatrixStack matrices, WorldRenderContext context, Vec3d camPos, float tickDelta) {
        VertexConsumer glow = context.consumers().getBuffer(RenderLayer.getLightning());

        matrices.push();
        matrices.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = matrices.peek().getPositionMatrix();

        for (ReleaseBurst burst : ACTIVE_RELEASES) {
            float p = MathHelper.clamp((burst.age + tickDelta) / burst.maxAge, 0.0f, 1.0f);
            float eased = 1.0f - (float) Math.pow(1.0f - p, 3);
            float fade = (1.0f - p) * (1.0f - p);

            Vec3d r = safeRight(burst.direction);
            Vec3d u = r.crossProduct(burst.direction).normalize();

            float scale = burst.isThermobaric ? 1.75f : (burst.singleTargetOnly ? 0.95f : 1.15f);

            // Expanding primary muzzle ring
            float rad1 = (0.25f + 1.65f * eased) * scale;
            drawOrientedGlowRing(glow, mat, burst.origin.add(burst.direction.multiply(0.35 * eased)),
                    r, u, rad1, 0.16f * scale * (1.0f - p * 0.5f), 28, p * 1.4f,
                    255, 225, 140, (int) (240 * fade));

            // Secondary slightly forward outer fiery ring
            float rad2 = (0.18f + 2.35f * eased) * scale;
            drawOrientedGlowRing(glow, mat, burst.origin.add(burst.direction.multiply(0.95 * eased)),
                    r, u, rad2, 0.22f * scale * (1.0f - p * 0.4f), 28, -p * 1.1f,
                    255, 95, 18, (int) (190 * fade));

            // Forward muzzle flash starburst
            if (p < 0.65f) {
                float flashFade = 1.0f - (p / 0.65f);
                drawStarburst(glow, mat, burst.origin, r, u, burst.direction,
                        (0.85f + 0.65f * eased) * scale, 0.11f * scale * flashFade,
                        255, 248, 210, (int) (245 * flashFade));
            }
        }

        matrices.pop();
    }

    // =========================================================================
    // 3. Persistent World-Space Plasma Ribbon Trails
    // =========================================================================

    private static void renderArrowTrails(MatrixStack matrices, WorldRenderContext context, Vec3d camPos, float tickDelta) {
        VertexConsumer glow = context.consumers().getBuffer(RenderLayer.getLightning());

        matrices.push();
        matrices.translate(-camPos.x, -camPos.y, -camPos.z);
        Matrix4f mat = matrices.peek().getPositionMatrix();

        for (ArrowTrail trail : ACTIVE_TRAILS.values()) {
            int n = trail.points.size();
            if (n < 2) continue;

            float globalFade = trail.fading
                    ? MathHelper.clamp(1.0f - ((trail.fadeAge + tickDelta) / ArrowTrail.MAX_FADE_TICKS), 0.0f, 1.0f)
                    : 1.0f;
            if (globalFade <= 0.01f) continue;

            float baseWidth = (trail.isThermobaric ? 0.82f : (trail.isSingleTarget ? 0.34f : 0.52f)) * (0.85f + trail.potency * 0.14f);
            float coreWidth = baseWidth * 0.34f;

            int coreR = 255, coreG = trail.isSingleTarget ? 255 : 246, coreB = trail.isSingleTarget ? 245 : 195;
            int outerR = 255, outerG = trail.isSingleTarget ? 145 : (trail.isThermobaric ? 82 : 96), outerB = trail.isSingleTarget ? 45 : 12;

            for (int i = 0; i < n - 1; i++) {
                Vec3d p0 = trail.points.get(i);
                Vec3d p1 = trail.points.get(i + 1);
                float t0 = (float) i / (float) (n - 1);
                float t1 = (float) (i + 1) / (float) (n - 1);

                // Smooth taper: narrow at oldest tail (t=0), full bright width near arrow head (t=1)
                float w0 = baseWidth * (t0 * t0) * globalFade;
                float w1 = baseWidth * (t1 * t1) * globalFade;
                int aOuter0 = (int) (t0 * 165 * globalFade);
                int aOuter1 = (int) (t1 * 185 * globalFade);

                drawBillboardRibbonSeg(glow, mat, p0, p1, camPos, w0, w1,
                        outerR, outerG, outerB, aOuter0, outerR, outerG, outerB, aOuter1);

                float cw0 = coreWidth * t0 * globalFade;
                float cw1 = coreWidth * t1 * globalFade;
                int aCore0 = (int) (t0 * 225 * globalFade);
                int aCore1 = (int) (t1 * 250 * globalFade);

                drawBillboardRibbonSeg(glow, mat, p0, p1, camPos, cw0, cw1,
                        coreR, coreG, coreB, aCore0, coreR, coreG, coreB, aCore1);
            }

            // Twin corkscrewing spiral plasma ribbons twisting around the wake!
            if (n >= 3) {
                int helices = trail.isThermobaric ? 2 : 1;
                for (int h = 0; h < helices; h++) {
                    float phase = h * (float) Math.PI;
                    Vec3d prevSpiral = null;
                    for (int i = 0; i < n; i++) {
                        Vec3d p = trail.points.get(i);
                        Vec3d tangent = (i < n - 1) ? trail.points.get(i + 1).subtract(p) : p.subtract(trail.points.get(i - 1));
                        if (tangent.lengthSquared() < 1e-6) continue;
                        tangent = tangent.normalize();
                        Vec3d r = safeRight(tangent);
                        Vec3d u = r.crossProduct(tangent).normalize();

                        float t = (float) i / (float) (n - 1);
                        float ang = (i * 1.15f) + phase + (trail.age * 0.35f);
                        float spiralRad = baseWidth * (0.55f + (1.0f - t) * 0.75f);
                        Vec3d curSpiral = p.add(r.multiply(Math.cos(ang) * spiralRad)).add(u.multiply(Math.sin(ang) * spiralRad));

                        if (prevSpiral != null) {
                            int alpha = (int) (t * 175 * globalFade);
                            float rw = baseWidth * 0.18f * t * globalFade;
                            drawBillboardRibbonSeg(glow, mat, prevSpiral, curSpiral, camPos, rw, rw,
                                    255, 165, 35, alpha, 255, 185, 55, alpha);
                        }
                        prevSpiral = curSpiral;
                    }
                }
            }
        }

        matrices.pop();
    }

    // =========================================================================
    // 4. Multi-Stage Kamino / Furnace Detonations
    //    Split into two sequential RenderLayer passes so we never hold two
    //    VertexConsumers open on VertexConsumerProvider.Immediate simultaneously.
    // =========================================================================

    private static void renderDetonations(MatrixStack matrices, WorldRenderContext context, Vec3d camPos, float tickDelta) {
        // PASS 1: Emissive Textured Flame Walls (pillar furnace sheath + expanding vertical shockwave walls)
        VertexConsumer bandConsumer = context.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(BARRIER_WHITE_TEXTURE));
        for (FlameDetonationEffect det : ACTIVE_DETONATIONS) {
            float ageF = det.age + tickDelta;

            matrices.push();
            matrices.translate(det.center.x - camPos.x, det.center.y - camPos.y, det.center.z - camPos.z);
            Matrix4f mat = matrices.peek().getPositionMatrix();

            if (ageF < det.pillarLifetime) {
                renderKaminoPillarTextured(bandConsumer, mat, det, ageF);
            }
            renderGroundShockwavesTextured(bandConsumer, mat, det, ageF);

            matrices.pop();
        }

        // PASS 2: Additive Incandescent Glow Layers (domes, flash lance, pillar core/shroud/helices/collars/crown, shockwave discs, cracks)
        VertexConsumer glow = context.consumers().getBuffer(RenderLayer.getLightning());
        for (FlameDetonationEffect det : ACTIVE_DETONATIONS) {
            float ageF = det.age + tickDelta;

            matrices.push();
            matrices.translate(det.center.x - camPos.x, det.center.y - camPos.y, det.center.z - camPos.z);
            Matrix4f mat = matrices.peek().getPositionMatrix();

            // 4A. Initial Blinding Ignition Core Sphere & Expanding Heat Dome (ticks 0..24 / 0..34)
            float domeLife = det.isThermobaric ? 34.0f : 22.0f;
            if (ageF < domeLife) {
                float dp = ageF / domeLife;
                float domeEase = 1.0f - (float) Math.pow(1.0f - dp, 3);
                float domeFade = (float) Math.pow(1.0f - dp, 1.5);
                float domeRadius = (1.6f + (det.maxRadius * (det.isThermobaric ? 0.52f : 0.48f)) * domeEase);

                // Outer crimson-orange furnace dome
                drawHemisphereShell(glow, mat, domeRadius, 18, 8, 255, 62, 10, (int) (145 * domeFade));
                // Inner molten solar-gold dome
                drawHemisphereShell(glow, mat, domeRadius * 0.72f, 16, 7, 255, 172, 34, (int) (190 * domeFade));
                // Blinding white-hot core sphere during the initial eruption
                if (dp < 0.45f) {
                    float coreFade = 1.0f - (dp / 0.45f);
                    drawHemisphereShell(glow, mat, domeRadius * 0.46f, 14, 6, 255, 250, 220, (int) (245 * coreFade));
                }
            }

            // 4B. Sky-Piercing Vertical Ignition Flash Lance (ticks 0..10)
            if (ageF < 11.0f) {
                float bp = ageF / 11.0f;
                float beamFade = (1.0f - bp) * (1.0f - bp);
                float beamHeight = det.pillarHeight * 1.85f;
                float beamRad = (det.isThermobaric ? 3.2f : 1.7f) * (1.0f - bp * 0.45f);
                drawVerticalCylinderGlow(glow, mat, 0.0f, beamHeight, beamRad, beamRad * 0.35f, 14,
                        255, 250, 220, (int) (245 * beamFade),
                        255, 195, 70, 0);
            }

            // 4C. Iconic Towering Kamino Pillar of Fire (Additive Core, Shroud, Helices, Collars & Crown)
            if (ageF < det.pillarLifetime) {
                renderKaminoPillarGlow(glow, mat, det, ageF);
            }

            // 4D. Ground-Skimming Blazing Shockwave Plasma Discs
            renderGroundShockwavesGlow(glow, mat, det, ageF);

            // 4E. Glowing Molten Ground Cracks / Heat Fissures
            if (ageF < det.fissureLifetime) {
                renderMoltenGroundCracks(glow, mat, det, ageF);
            }

            matrices.pop();
        }
    }

    private static void renderKaminoPillarTextured(VertexConsumer textured, Matrix4f mat,
                                                   FlameDetonationEffect det, float ageF) {
        float lifeP = MathHelper.clamp(ageF / det.pillarLifetime, 0.0f, 1.0f);
        float riseEase = MathHelper.clamp(ageF / (det.isThermobaric ? 7.0f : 5.0f), 0.0f, 1.0f);
        riseEase = 1.0f - (float) Math.pow(1.0f - riseEase, 3);
        float alphaEnv = (lifeP < 0.70f)
                ? 1.0f
                : (1.0f - ((lifeP - 0.70f) / 0.30f));
        alphaEnv = MathHelper.clamp(alphaEnv * alphaEnv, 0.0f, 1.0f);
        if (alphaEnv <= 0.01f) return;

        float currentHeight = det.pillarHeight * riseEase;
        float baseR = det.pillarBaseRadius * (1.0f + lifeP * 0.32f);
        float vScroll = -ageF * 0.14f; // Fast upward-roaring flame texture scroll!

        int vSteps = 12;
        int radialSegs = det.isThermobaric ? 24 : 18;

        for (int s = 0; s < vSteps; s++) {
            float t0 = (float) s / vSteps;
            float t1 = (float) (s + 1) / vSteps;
            float y0 = t0 * currentHeight;
            float y1 = t1 * currentHeight;

            float prof0 = computePillarProfile(t0, det.isThermobaric);
            float prof1 = computePillarProfile(t1, det.isThermobaric);

            float turb0 = 1.0f + 0.06f * MathHelper.sin(ageF * 0.55f - t0 * 8.0f);
            float turb1 = 1.0f + 0.06f * MathHelper.sin(ageF * 0.55f - t1 * 8.0f);

            float rMid0 = baseR * prof0 * turb0;
            float rMid1 = baseR * prof1 * turb1;

            float hFade0 = (t0 > 0.82f) ? MathHelper.clamp(1.0f - (t0 - 0.82f) / 0.18f, 0.0f, 1.0f) : 1.0f;
            float hFade1 = (t1 > 0.82f) ? MathHelper.clamp(1.0f - (t1 - 0.82f) / 0.18f, 0.0f, 1.0f) : 1.0f;

            // Layer 2: Textured upward-scrolling roaring solar-orange furnace wall (tuned so Minecraft particles pop clearly through)
            int midA0 = (int) (165 * alphaEnv * hFade0);
            int midA1 = (int) (165 * alphaEnv * hFade1);
            drawTaperedCylinderRingTextured(textured, mat, y0, y1, rMid0, rMid1, radialSegs,
                    t0 * 2.5f + vScroll, t1 * 2.5f + vScroll,
                    255, 132, 20, midA0,
                    255, 108, 16, midA1);
        }
    }

    private static void renderKaminoPillarGlow(VertexConsumer glow, Matrix4f mat,
                                               FlameDetonationEffect det, float ageF) {
        float lifeP = MathHelper.clamp(ageF / det.pillarLifetime, 0.0f, 1.0f);
        // Explosive rapid rise (first 12% of lifetime), roaring sustain, graceful dissipation
        float riseEase = MathHelper.clamp(ageF / (det.isThermobaric ? 7.0f : 5.0f), 0.0f, 1.0f);
        riseEase = 1.0f - (float) Math.pow(1.0f - riseEase, 3);
        float alphaEnv = (lifeP < 0.70f)
                ? 1.0f
                : (1.0f - ((lifeP - 0.70f) / 0.30f));
        alphaEnv = MathHelper.clamp(alphaEnv * alphaEnv, 0.0f, 1.0f);
        if (alphaEnv <= 0.01f) return;

        float currentHeight = det.pillarHeight * riseEase;
        float baseR = det.pillarBaseRadius * (1.0f + lifeP * 0.32f);

        int vSteps = 12;
        int radialSegs = det.isThermobaric ? 24 : 18;

        // Build sculpted hourglass-to-anvil pillar profile rings
        for (int s = 0; s < vSteps; s++) {
            float t0 = (float) s / vSteps;
            float t1 = (float) (s + 1) / vSteps;
            float y0 = t0 * currentHeight;
            float y1 = t1 * currentHeight;

            float prof0 = computePillarProfile(t0, det.isThermobaric);
            float prof1 = computePillarProfile(t1, det.isThermobaric);

            // Organic turbulent shimmer along the fire column
            float turb0 = 1.0f + 0.06f * MathHelper.sin(ageF * 0.55f - t0 * 8.0f);
            float turb1 = 1.0f + 0.06f * MathHelper.sin(ageF * 0.55f - t1 * 8.0f);

            float rOuter0 = baseR * prof0 * turb0 * 1.45f;
            float rOuter1 = baseR * prof1 * turb1 * 1.45f;

            float rCore0 = baseR * prof0 * 0.52f;
            float rCore1 = baseR * prof1 * 0.52f;

            // Height fade near very top of crown
            float hFade0 = (t0 > 0.82f) ? MathHelper.clamp(1.0f - (t0 - 0.82f) / 0.18f, 0.0f, 1.0f) : 1.0f;
            float hFade1 = (t1 > 0.82f) ? MathHelper.clamp(1.0f - (t1 - 0.82f) / 0.18f, 0.0f, 1.0f) : 1.0f;

            // Layer 1: Inner blinding white-gold incandescent plasma core
            int coreA0 = (int) (205 * alphaEnv * hFade0 * (1.0f - t0 * 0.45f));
            int coreA1 = (int) (205 * alphaEnv * hFade1 * (1.0f - t1 * 0.45f));
            drawTaperedCylinderRingGlow(glow, mat, y0, y1, rCore0, rCore1, radialSegs,
                    255, 245, 195, coreA0,
                    255, 225, 130, coreA1);

            // Layer 3: Wide crimson-scarlet billowing outer inferno shroud
            int outA0 = (int) (95 * alphaEnv * hFade0);
            int outA1 = (int) (95 * alphaEnv * hFade1);
            drawTaperedCylinderRingGlow(glow, mat, y0, y1, rOuter0, rOuter1, radialSegs,
                    230, 38, 6, outA0,
                    210, 28, 4, outA1);
        }

        // Layer 4: Ascending Counter-Rotating Helical Flame Ribbons corkscrewing up the pillar!
        int helixCount = det.isThermobaric ? 6 : 4;
        int helixSegs = 18;
        float ribbonW = det.isThermobaric ? 1.15f : 0.72f;
        for (int h = 0; h < helixCount; h++) {
            float dir = (h % 2 == 0) ? 1.0f : -1.0f;
            float baseAng = h * (float) (Math.PI * 2.0 / helixCount) + ageF * 0.16f * dir;
            for (int s = 0; s < helixSegs; s++) {
                float t0 = (float) s / helixSegs;
                float t1 = (float) (s + 1) / helixSegs;
                float y0 = t0 * currentHeight;
                float y1 = t1 * currentHeight;

                float rad0 = baseR * computePillarProfile(t0, det.isThermobaric) * 1.18f;
                float rad1 = baseR * computePillarProfile(t1, det.isThermobaric) * 1.18f;

                float a0 = baseAng + dir * t0 * 7.5f;
                float a1 = baseAng + dir * t1 * 7.5f;

                float x0 = MathHelper.cos(a0) * rad0, z0 = MathHelper.sin(a0) * rad0;
                float x1 = MathHelper.cos(a1) * rad1, z1 = MathHelper.sin(a1) * rad1;

                int ha0 = (int) (180 * alphaEnv * MathHelper.sin(t0 * (float) Math.PI));
                int ha1 = (int) (180 * alphaEnv * MathHelper.sin(t1 * (float) Math.PI));

                drawDoubleQuadGradient(glow, mat,
                        x0, y0 - ribbonW * 0.5f, z0,
                        x1, y1 - ribbonW * 0.5f, z1,
                        x1, y1 + ribbonW * 0.5f, z1,
                        x0, y0 + ribbonW * 0.5f, z0,
                        255, 195, 55, ha0,
                        255, 120, 18, ha1);
            }
        }

        // Layer 5: Climbing Horizontal Pressure / Condensation Collars ascending the fire column!
        int collarCount = det.isThermobaric ? 4 : 3;
        for (int c = 0; c < collarCount; c++) {
            float delay = c * (det.isThermobaric ? 8.0f : 6.0f);
            if (ageF < delay) continue;
            float cp = MathHelper.clamp((ageF - delay) / (det.pillarLifetime * 0.65f), 0.0f, 1.0f);
            if (cp >= 1.0f) continue;

            float collarY = cp * currentHeight * 0.96f;
            float collarR = baseR * computePillarProfile(cp, det.isThermobaric) * (1.25f + cp * 1.35f);
            float collarFade = (1.0f - cp) * alphaEnv;
            drawHorizontalRing(glow, mat, new Vec3d(0, collarY, 0), collarR,
                    (det.isThermobaric ? 1.45f : 0.90f) * (1.0f - cp * 0.3f), 32,
                    255, 225, 130, (int) (195 * collarFade));
        }

        // Layer 6: Flaring Fiery Mushroom / Anvil Crown atop the column!
        if (riseEase > 0.45f) {
            float crownT = MathHelper.clamp((riseEase - 0.45f) / 0.55f, 0.0f, 1.0f);
            float crownR = baseR * (det.isThermobaric ? 3.2f : 2.5f) * (0.55f + 0.65f * crownT + lifeP * 0.35f);
            float crownY = currentHeight * 0.94f;
            drawHorizontalRing(glow, mat, new Vec3d(0, crownY, 0), crownR, crownR * 0.48f, 36,
                    255, 125, 20, (int) (160 * alphaEnv * crownT));
            drawHorizontalRing(glow, mat, new Vec3d(0, crownY + 0.8f, 0), crownR * 0.72f, crownR * 0.35f, 32,
                    255, 210, 75, (int) (145 * alphaEnv * crownT));
        }
    }

    /**
     * Iconic Kamino / thermobaric fire column radial profile:
     * Wide molten base (t=0) -> cinched roaring furnace waist (t=0.32) -> flaring fiery crown (t=1.0).
     */
    private static float computePillarProfile(float t, boolean isThermobaric) {
        float baseFlare = 1.65f * (float) Math.pow(1.0f - Math.min(1.0f, t * 3.0f), 2);
        float waist = 0.88f;
        float topFlare = (isThermobaric ? 2.15f : 1.65f) * (float) Math.pow(Math.max(0.0f, (t - 0.42f) / 0.58f), 2.1);
        return waist + baseFlare + topFlare;
    }

    private static void renderGroundShockwavesTextured(VertexConsumer textured, Matrix4f mat,
                                                       FlameDetonationEffect det, float ageF) {
        int waveCount = det.isThermobaric ? 4 : 3;
        for (int w = 0; w < waveCount; w++) {
            float delay = w * (det.isThermobaric ? 3.5f : 3.0f);
            if (ageF < delay) continue;

            float duration = det.isThermobaric ? (30.0f + w * 4.0f) : (20.0f + w * 3.0f);
            float p = (ageF - delay) / duration;
            if (p >= 1.0f) continue;

            float eased = 1.0f - (float) Math.pow(1.0f - p, 2.7);
            float radius = 1.2f + (det.maxRadius * (1.0f + w * 0.08f) - 1.2f) * eased;
            float fade = (float) Math.pow(1.0f - p, 1.45);

            // Tall luminous vertical flame wall
            float bandH = (det.isThermobaric ? 4.4f : 2.6f) * (1.0f - w * 0.15f) * (1.0f - p * 0.35f);
            int r = 255;
            int g = (w == 0) ? 210 : (w == 1 ? 135 : 68);
            int b = (w == 0) ? 95 : 14;
            int alpha = (int) (210 * fade);

            drawTaperedCylinderRingTextured(textured, mat, 0.05f, 0.05f + bandH, radius, radius * 1.06f, 44,
                    0.0f, 1.0f, r, g, b, alpha, r, g / 2, 0, 0);
        }
    }

    private static void renderGroundShockwavesGlow(VertexConsumer glow, Matrix4f mat,
                                                  FlameDetonationEffect det, float ageF) {
        int waveCount = det.isThermobaric ? 4 : 3;
        for (int w = 0; w < waveCount; w++) {
            float delay = w * (det.isThermobaric ? 3.5f : 3.0f);
            if (ageF < delay) continue;

            float duration = det.isThermobaric ? (30.0f + w * 4.0f) : (20.0f + w * 3.0f);
            float p = (ageF - delay) / duration;
            if (p >= 1.0f) continue;

            float eased = 1.0f - (float) Math.pow(1.0f - p, 2.7);
            float radius = 1.2f + (det.maxRadius * (1.0f + w * 0.08f) - 1.2f) * eased;
            float fade = (float) Math.pow(1.0f - p, 1.45);

            // Ground-skimming blazing horizontal ring disc (blinding white-gold leading lip)
            float discWidth = (det.isThermobaric ? 2.6f : 1.5f) * (1.0f - p * 0.35f);
            drawHorizontalRing(glow, mat, new Vec3d(0, 0.14 + w * 0.03, 0), radius, discWidth, 44,
                    255, (w == 0) ? 235 : 155, (w == 0) ? 145 : 30, (int) (210 * fade));
        }
    }

    private static void renderMoltenGroundCracks(VertexConsumer glow, Matrix4f mat, FlameDetonationEffect det, float ageF) {
        float p = MathHelper.clamp(ageF / det.fissureLifetime, 0.0f, 1.0f);
        // Fast radial crack propagation during first 10% of lifetime, then cooling white -> orange -> ember red!
        float grow = MathHelper.clamp(ageF / 6.0f, 0.0f, 1.0f);
        float coolFade = (p < 0.25f) ? 1.0f : (1.0f - ((p - 0.25f) / 0.75f));
        if (coolFade <= 0.01f) return;

        int coreR = 255;
        int coreG = (int) MathHelper.lerp(p, 245, 72);
        int coreB = (int) MathHelper.lerp(p, 190, 8);
        int outerR = 245;
        int outerG = (int) MathHelper.lerp(p, 110, 18);
        int outerB = 6;

        for (GroundCrack crack : det.groundCracks) {
            int segs = crack.nodes.size() - 1;
            float visibleSegs = segs * grow;
            for (int i = 0; i < segs; i++) {
                if (i >= visibleSegs) break;
                float segGrow = MathHelper.clamp(visibleSegs - i, 0.0f, 1.0f);
                Vec3d p0 = crack.nodes.get(i);
                Vec3d p1 = p0.lerp(crack.nodes.get(i + 1), segGrow);

                float taper = 1.0f - ((float) i / segs) * 0.78f;
                float wOuter = crack.baseWidth * taper;
                float wCore = wOuter * 0.36f;

                int aOuter = (int) (175 * coolFade * taper);
                int aCore = (int) (235 * coolFade * taper);

                drawFlatGroundRibbon(glow, mat, p0, p1, 0.07f, wOuter, outerR, outerG, outerB, aOuter);
                drawFlatGroundRibbon(glow, mat, p0, p1, 0.085f, wCore, coreR, coreG, coreB, aCore);
            }
        }
    }

    // =========================================================================
    // 5. Single-Target Direct Hit Piercing Fireburst (Furnace Binding Vow - ZERO AOE)
    // =========================================================================

    private static void renderDirectHitBursts(MatrixStack matrices, WorldRenderContext context, Vec3d camPos, float tickDelta) {
        VertexConsumer glow = context.consumers().getBuffer(RenderLayer.getLightning());

        for (DirectHitBurst burst : ACTIVE_DIRECT_HITS) {
            float p = MathHelper.clamp((burst.age + tickDelta) / burst.maxAge, 0.0f, 1.0f);
            float eased = 1.0f - (float) Math.pow(1.0f - p, 3);
            float fade = (1.0f - p) * (1.0f - p);

            matrices.push();
            matrices.translate(burst.center.x - camPos.x, burst.center.y - camPos.y, burst.center.z - camPos.z);
            Matrix4f mat = matrices.peek().getPositionMatrix();

            // Compact blazing flash core sphere
            float coreRad = (0.35f + 1.45f * eased) * MathHelper.clamp(burst.maxRadius * 0.45f, 0.8f, 1.8f);
            drawFullSphereShell(glow, mat, coreRad * 0.55f, 12, 8, 255, 252, 235, (int) (250 * fade));
            drawFullSphereShell(glow, mat, coreRad, 12, 8, 255, 160, 40, (int) (175 * fade));

            // Razor-sharp perpendicular piercing shock-ring aligned with arrow flight vector
            Vec3d r = safeRight(burst.direction);
            Vec3d u = r.crossProduct(burst.direction).normalize();
            float ringRad = 0.4f + burst.maxRadius * 1.15f * eased;
            drawOrientedGlowRing(glow, mat, Vec3d.ZERO, r, u, ringRad, 0.22f * (1.0f - p * 0.5f), 28, p * 2.0f,
                    255, 238, 175, (int) (245 * fade));
            drawOrientedGlowRing(glow, mat, burst.direction.multiply(0.45 * eased), r, u, ringRad * 0.72f, 0.14f * (1.0f - p * 0.4f), 24, -p * 1.5f,
                    255, 130, 28, (int) (200 * fade));

            // 12 Blazing pierce spikes / speed streaks bursting outward
            for (Vec3d spikeDir : burst.spikeDirs) {
                float spikeLen = (0.6f + burst.maxRadius * 1.35f * eased);
                Vec3d start = spikeDir.multiply(0.15f * eased);
                Vec3d end = spikeDir.multiply(spikeLen);
                drawBillboardRibbonSeg(glow, mat, start, end, camPos.subtract(burst.center),
                        0.16f * fade, 0.01f,
                        255, 250, 225, (int) (245 * fade),
                        255, 120, 25, (int) (60 * fade));
            }

            matrices.pop();
        }
    }

    // =========================================================================
    // Low-Level Procedural Geometry Primitives
    // =========================================================================

    private static Vec3d safeRight(Vec3d forward) {
        Vec3d up = Math.abs(forward.y) > 0.98 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
        Vec3d cross = forward.crossProduct(up);
        return cross.lengthSquared() > 1e-6 ? cross.normalize() : new Vec3d(1, 0, 0);
    }

    private static Entity findEntityByUuid(ClientWorld world, UUID uuid) {
        if (world == null || uuid == null) return null;
        Entity player = world.getPlayerByUuid(uuid);
        if (player != null) return player;
        for (Entity e : world.getEntities()) {
            if (uuid.equals(e.getUuid())) return e;
        }
        return null;
    }

    private static void drawBillboardRibbonSeg(VertexConsumer buf, Matrix4f mat,
                                               Vec3d p0, Vec3d p1, Vec3d camPos,
                                               float width0, float width1,
                                               int r0, int g0, int b0, int a0,
                                               int r1, int g1, int b1, int a1) {
        if (a0 <= 0 && a1 <= 0) return;
        Vec3d seg = p1.subtract(p0);
        if (seg.lengthSquared() < 1e-7) return;
        Vec3d mid = p0.add(p1).multiply(0.5);
        Vec3d toCam = camPos.subtract(mid);
        Vec3d side = seg.crossProduct(toCam);
        if (side.lengthSquared() < 1e-7) {
            side = seg.crossProduct(new Vec3d(0, 1, 0));
            if (side.lengthSquared() < 1e-7) side = new Vec3d(1, 0, 0);
        }
        side = side.normalize();

        Vec3d o0 = side.multiply(width0 * 0.5);
        Vec3d o1 = side.multiply(width1 * 0.5);

        drawDoubleQuadGradient(buf, mat,
                (float) (p0.x - o0.x), (float) (p0.y - o0.y), (float) (p0.z - o0.z),
                (float) (p1.x - o1.x), (float) (p1.y - o1.y), (float) (p1.z - o1.z),
                (float) (p1.x + o1.x), (float) (p1.y + o1.y), (float) (p1.z + o1.z),
                (float) (p0.x + o0.x), (float) (p0.y + o0.y), (float) (p0.z + o0.z),
                r0, g0, b0, a0, r1, g1, b1, a1);
    }

    private static void drawFlatGroundRibbon(VertexConsumer buf, Matrix4f mat,
                                             Vec3d p0, Vec3d p1, float y, float width,
                                             int r, int g, int b, int a) {
        if (a <= 0) return;
        double dx = p1.x - p0.x;
        double dz = p1.z - p0.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-5) return;
        double nx = (-dz / len) * (width * 0.5);
        double nz = (dx / len) * (width * 0.5);

        drawDoubleQuadGradient(buf, mat,
                (float) (p0.x - nx), y, (float) (p0.z - nz),
                (float) (p1.x - nx), y, (float) (p1.z - nz),
                (float) (p1.x + nx), y, (float) (p1.z + nz),
                (float) (p0.x + nx), y, (float) (p0.z + nz),
                r, g, b, a, r, g, b, a);
    }

    private static void drawOrientedGlowRing(VertexConsumer buf, Matrix4f mat, Vec3d center,
                                             Vec3d right, Vec3d up, float radius, float thickness,
                                             int segs, float spinOffset,
                                             int r, int g, int b, int a) {
        if (a <= 0 || radius <= 0.001f) return;
        float rIn = Math.max(0.005f, radius - thickness * 0.5f);
        float rOut = radius + thickness * 0.5f;

        for (int i = 0; i < segs; i++) {
            float a0 = spinOffset + (float) (i * 2.0 * Math.PI / segs);
            float a1 = spinOffset + (float) ((i + 1) * 2.0 * Math.PI / segs);

            Vec3d d0 = right.multiply(Math.cos(a0)).add(up.multiply(Math.sin(a0)));
            Vec3d d1 = right.multiply(Math.cos(a1)).add(up.multiply(Math.sin(a1)));

            Vec3d in0 = center.add(d0.multiply(rIn));
            Vec3d out0 = center.add(d0.multiply(rOut));
            Vec3d out1 = center.add(d1.multiply(rOut));
            Vec3d in1 = center.add(d1.multiply(rIn));

            drawDoubleQuadGradient(buf, mat,
                    (float) in0.x, (float) in0.y, (float) in0.z,
                    (float) out0.x, (float) out0.y, (float) out0.z,
                    (float) out1.x, (float) out1.y, (float) out1.z,
                    (float) in1.x, (float) in1.y, (float) in1.z,
                    r, g, b, a, r, g, b, a / 3);
        }
    }

    private static void drawHorizontalRing(VertexConsumer buf, Matrix4f mat, Vec3d center,
                                           float radius, float width, int segs,
                                           int r, int g, int b, int a) {
        if (a <= 0 || radius <= 0.01f) return;
        float rIn = Math.max(0.01f, radius - width);
        float y = (float) center.y;
        float cx = (float) center.x;
        float cz = (float) center.z;

        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            drawDoubleQuadGradient(buf, mat,
                    cx + c0 * radius, y, cz + s0 * radius,
                    cx + c0 * rIn, y, cz + s0 * rIn,
                    cx + c1 * rIn, y, cz + s1 * rIn,
                    cx + c1 * radius, y, cz + s1 * radius,
                    r, g, b, a, r, g, b, 0);
        }
    }

    private static void drawStarburst(VertexConsumer buf, Matrix4f mat, Vec3d center,
                                      Vec3d right, Vec3d up, Vec3d forward,
                                      float size, float thickness,
                                      int r, int g, int b, int a) {
        if (a <= 0 || size <= 0.001f) return;
        Vec3d[] axes = {
                right,
                up,
                right.add(up).normalize(),
                right.subtract(up).normalize()
        };
        for (Vec3d axis : axes) {
            Vec3d perp = axis.crossProduct(forward);
            if (perp.lengthSquared() < 1e-6) perp = up;
            else perp = perp.normalize();

            Vec3d pPos = center.add(axis.multiply(size));
            Vec3d pNeg = center.subtract(axis.multiply(size));
            Vec3d wPos = center.add(perp.multiply(thickness));
            Vec3d wNeg = center.subtract(perp.multiply(thickness));

            drawDoubleQuadGradient(buf, mat,
                    (float) wPos.x, (float) wPos.y, (float) wPos.z,
                    (float) pPos.x, (float) pPos.y, (float) pPos.z,
                    (float) wNeg.x, (float) wNeg.y, (float) wNeg.z,
                    (float) pNeg.x, (float) pNeg.y, (float) pNeg.z,
                    r, g, b, a, r, g, b, a / 4);
        }
    }

    private static void drawHemisphereShell(VertexConsumer buf, Matrix4f mat, float radius,
                                            int lonSegs, int latSegs,
                                            int r, int g, int b, int a) {
        if (a <= 0 || radius <= 0.01f) return;
        for (int lat = 0; lat < latSegs; lat++) {
            float phi0 = (float) (lat * (Math.PI * 0.5) / latSegs);
            float phi1 = (float) ((lat + 1) * (Math.PI * 0.5) / latSegs);
            float y0 = MathHelper.sin(phi0) * radius;
            float y1 = MathHelper.sin(phi1) * radius;
            float rad0 = MathHelper.cos(phi0) * radius;
            float rad1 = MathHelper.cos(phi1) * radius;

            for (int lon = 0; lon < lonSegs; lon++) {
                float th0 = (float) (lon * 2.0 * Math.PI / lonSegs);
                float th1 = (float) ((lon + 1) * 2.0 * Math.PI / lonSegs);
                float c0 = MathHelper.cos(th0), s0 = MathHelper.sin(th0);
                float c1 = MathHelper.cos(th1), s1 = MathHelper.sin(th1);

                drawDoubleQuadGradient(buf, mat,
                        c0 * rad0, y0, s0 * rad0,
                        c0 * rad1, y1, s0 * rad1,
                        c1 * rad1, y1, s1 * rad1,
                        c1 * rad0, y0, s1 * rad0,
                        r, g, b, a, r, g, b, a);
            }
        }
    }

    private static void drawFullSphereShell(VertexConsumer buf, Matrix4f mat, float radius,
                                            int lonSegs, int latSegs,
                                            int r, int g, int b, int a) {
        if (a <= 0 || radius <= 0.01f) return;
        for (int lat = 0; lat < latSegs; lat++) {
            float phi0 = (float) (-Math.PI * 0.5 + lat * Math.PI / latSegs);
            float phi1 = (float) (-Math.PI * 0.5 + (lat + 1) * Math.PI / latSegs);
            float y0 = MathHelper.sin(phi0) * radius;
            float y1 = MathHelper.sin(phi1) * radius;
            float rad0 = MathHelper.cos(phi0) * radius;
            float rad1 = MathHelper.cos(phi1) * radius;

            for (int lon = 0; lon < lonSegs; lon++) {
                float th0 = (float) (lon * 2.0 * Math.PI / lonSegs);
                float th1 = (float) ((lon + 1) * 2.0 * Math.PI / lonSegs);
                float c0 = MathHelper.cos(th0), s0 = MathHelper.sin(th0);
                float c1 = MathHelper.cos(th1), s1 = MathHelper.sin(th1);

                drawDoubleQuadGradient(buf, mat,
                        c0 * rad0, y0, s0 * rad0,
                        c0 * rad1, y1, s0 * rad1,
                        c1 * rad1, y1, s1 * rad1,
                        c1 * rad0, y0, s1 * rad0,
                        r, g, b, a, r, g, b, a);
            }
        }
    }

    private static void drawVerticalCylinderGlow(VertexConsumer buf, Matrix4f mat,
                                                 float y0, float y1, float r0, float r1, int segs,
                                                 int cr0, int cg0, int cb0, int ca0,
                                                 int cr1, int cg1, int cb1, int ca1) {
        drawTaperedCylinderRingGlow(buf, mat, y0, y1, r0, r1, segs, cr0, cg0, cb0, ca0, cr1, cg1, cb1, ca1);
    }

    private static void drawTaperedCylinderRingGlow(VertexConsumer buf, Matrix4f mat,
                                                    float y0, float y1, float r0, float r1, int segs,
                                                    int cr0, int cg0, int cb0, int ca0,
                                                    int cr1, int cg1, int cb1, int ca1) {
        if (ca0 <= 0 && ca1 <= 0) return;
        for (int i = 0; i < segs; i++) {
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            drawDoubleQuadGradient(buf, mat,
                    c0 * r0, y0, s0 * r0,
                    c0 * r1, y1, s0 * r1,
                    c1 * r1, y1, s1 * r1,
                    c1 * r0, y0, s1 * r0,
                    cr0, cg0, cb0, ca0,
                    cr1, cg1, cb1, ca1);
        }
    }

    private static void drawTaperedCylinderRingTextured(VertexConsumer buf, Matrix4f mat,
                                                        float y0, float y1, float r0, float r1, int segs,
                                                        float v0, float v1,
                                                        int cr0, int cg0, int cb0, int ca0,
                                                        int cr1, int cg1, int cb1, int ca1) {
        if (ca0 <= 0 && ca1 <= 0) return;
        for (int i = 0; i < segs; i++) {
            float u0 = (float) i / segs * 4.0f;
            float u1 = (float) (i + 1) / segs * 4.0f;
            float a0 = (float) (i * 2.0 * Math.PI / segs);
            float a1 = (float) ((i + 1) * 2.0 * Math.PI / segs);
            float c0 = MathHelper.cos(a0), s0 = MathHelper.sin(a0);
            float c1 = MathHelper.cos(a1), s1 = MathHelper.sin(a1);

            float x00 = c0 * r0, z00 = s0 * r0;
            float x01 = c0 * r1, z01 = s0 * r1;
            float x11 = c1 * r1, z11 = s1 * r1;
            float x10 = c1 * r0, z10 = s1 * r0;

            // Front
            putVert(buf, mat, x00, y0, z00, u0, v0, cr0, cg0, cb0, ca0);
            putVert(buf, mat, x01, y1, z01, u0, v1, cr1, cg1, cb1, ca1);
            putVert(buf, mat, x11, y1, z11, u1, v1, cr1, cg1, cb1, ca1);
            putVert(buf, mat, x10, y0, z10, u1, v0, cr0, cg0, cb0, ca0);

            // Back
            putVert(buf, mat, x10, y0, z10, u1, v0, cr0, cg0, cb0, ca0);
            putVert(buf, mat, x11, y1, z11, u1, v1, cr1, cg1, cb1, ca1);
            putVert(buf, mat, x01, y1, z01, u0, v1, cr1, cg1, cb1, ca1);
            putVert(buf, mat, x00, y0, z00, u0, v0, cr0, cg0, cb0, ca0);
        }
    }

    private static void drawDoubleQuadGradient(VertexConsumer buf, Matrix4f mat,
                                               float x1, float y1, float z1,
                                               float x2, float y2, float z2,
                                               float x3, float y3, float z3,
                                               float x4, float y4, float z4,
                                               int rA, int gA, int bA, int aA,
                                               int rB, int gB, int bB, int aB) {
        putVert(buf, mat, x1, y1, z1, 0, 0, rA, gA, bA, aA);
        putVert(buf, mat, x2, y2, z2, 0, 1, rB, gB, bB, aB);
        putVert(buf, mat, x3, y3, z3, 1, 1, rB, gB, bB, aB);
        putVert(buf, mat, x4, y4, z4, 1, 0, rA, gA, bA, aA);

        putVert(buf, mat, x4, y4, z4, 1, 0, rA, gA, bA, aA);
        putVert(buf, mat, x3, y3, z3, 1, 1, rB, gB, bB, aB);
        putVert(buf, mat, x2, y2, z2, 0, 1, rB, gB, bB, aB);
        putVert(buf, mat, x1, y1, z1, 0, 0, rA, gA, bA, aA);
    }

    private static void putVert(VertexConsumer buf, Matrix4f mat, float x, float y, float z,
                                float u, float v, int r, int g, int b, int a) {
        buf.vertex(mat, x, y, z)
                .color(r, g, b, MathHelper.clamp(a, 0, 255))
                .texture(u, v)
                .overlay(OverlayTexture.DEFAULT_UV)
                .light(15728880)
                .normal(0.0f, 1.0f, 0.0f);
    }

    // =========================================================================
    // Data Models
    // =========================================================================

    private static class ActiveCharge {
        final UUID casterUuid;
        final int durationTicks;
        final float potency;
        final boolean isThermobaric;
        final boolean singleTargetOnly;
        int age = 0;

        ActiveCharge(UUID casterUuid, int durationTicks, float potency, boolean isThermobaric, boolean singleTargetOnly) {
            this.casterUuid = casterUuid;
            this.durationTicks = durationTicks;
            this.potency = potency;
            this.isThermobaric = isThermobaric;
            this.singleTargetOnly = singleTargetOnly;
        }
    }

    private static class ReleaseBurst {
        final Vec3d origin;
        final Vec3d direction;
        final float potency;
        final boolean isThermobaric;
        final boolean singleTargetOnly;
        final int maxAge;
        int age = 0;

        ReleaseBurst(Vec3d origin, Vec3d direction, float potency, boolean isThermobaric, boolean singleTargetOnly) {
            this.origin = origin;
            this.direction = direction;
            this.potency = potency;
            this.isThermobaric = isThermobaric;
            this.singleTargetOnly = singleTargetOnly;
            this.maxAge = isThermobaric ? 12 : 9;
        }
    }

    private static class ArrowTrail {
        static final int MAX_POINTS = 26;
        static final int MAX_FADE_TICKS = 14;

        final List<Vec3d> points = new ArrayList<>();
        final float potency;
        final boolean isThermobaric;
        final boolean isSingleTarget;
        int age = 0;
        boolean fading = false;
        int fadeAge = 0;

        ArrowTrail(float potency, boolean isThermobaric, boolean isSingleTarget) {
            this.potency = potency;
            this.isThermobaric = isThermobaric;
            this.isSingleTarget = isSingleTarget;
        }

        void addSample(Vec3d pos) {
            if (!points.isEmpty() && points.get(points.size() - 1).squaredDistanceTo(pos) < 0.02) {
                return;
            }
            points.add(pos);
            if (points.size() > MAX_POINTS) {
                points.remove(0);
            }
        }

        void tick() {
            age++;
            if (fading) {
                fadeAge++;
            }
        }

        boolean isExpired() {
            return fading && fadeAge >= MAX_FADE_TICKS;
        }
    }

    private static class GroundCrack {
        final List<Vec3d> nodes;
        final float baseWidth;

        GroundCrack(List<Vec3d> nodes, float baseWidth) {
            this.nodes = nodes;
            this.baseWidth = baseWidth;
        }
    }

    private static class FlameDetonationEffect {
        final Vec3d center;
        final float maxRadius;
        final float potency;
        final boolean isThermobaric;
        final float pillarHeight;
        final float pillarBaseRadius;
        final int pillarLifetime;
        final int fissureLifetime;
        final List<GroundCrack> groundCracks = new ArrayList<>();
        int age = 0;
        boolean shockwaveCrossedPlayer = false;

        FlameDetonationEffect(Vec3d center, float maxRadius, float potency, boolean isThermobaric) {
            this.center = center;
            this.maxRadius = maxRadius;
            this.potency = potency;
            this.isThermobaric = isThermobaric;
            this.pillarHeight = isThermobaric ? (42.0f + potency * 9.0f) : (26.0f + potency * 6.5f);
            this.pillarBaseRadius = isThermobaric ? (3.4f + potency * 0.65f) : (2.1f + potency * 0.45f);
            this.pillarLifetime = isThermobaric ? 76 : 52;
            this.fissureLifetime = isThermobaric ? 84 : 58;

            // Pre-generate procedural radial molten scorch fissures around ground zero
            Random rng = new Random(Double.doubleToLongBits(center.x) ^ Double.doubleToLongBits(center.z));
            int crackCount = isThermobaric ? 20 : 13;
            for (int c = 0; c < crackCount; c++) {
                double angle = (c * (Math.PI * 2.0 / crackCount)) + (rng.nextDouble() - 0.5) * 0.28;
                double totalLen = maxRadius * (0.45 + rng.nextDouble() * 0.50);
                int segs = isThermobaric ? 7 : 5;
                List<Vec3d> nodes = new ArrayList<>();
                nodes.add(Vec3d.ZERO);
                double curR = 0.0;
                double curAng = angle;
                for (int s = 1; s <= segs; s++) {
                    curR = totalLen * ((double) s / segs);
                    curAng += (rng.nextDouble() - 0.5) * 0.24;
                    nodes.add(new Vec3d(Math.cos(curAng) * curR, 0.0, Math.sin(curAng) * curR));
                }
                groundCracks.add(new GroundCrack(nodes, isThermobaric ? 0.52f : 0.34f));
            }
        }

        float getPrimaryShockwaveRadius(float tickDelta) {
            float duration = isThermobaric ? 30.0f : 20.0f;
            float p = MathHelper.clamp((age + tickDelta) / duration, 0.0f, 1.0f);
            float eased = 1.0f - (float) Math.pow(1.0f - p, 2.7);
            return 1.2f + (maxRadius - 1.2f) * eased;
        }

        void tick(ClientWorld world) {
            age++;
            if (world == null) return;

            float lifeP = MathHelper.clamp((float) age / pillarLifetime, 0.0f, 1.0f);
            float riseEase = MathHelper.clamp(age / (isThermobaric ? 7.0f : 5.0f), 0.0f, 1.0f);
            riseEase = 1.0f - (float) Math.pow(1.0f - riseEase, 3);
            float currentHeight = pillarHeight * riseEase;
            float currentBaseR = pillarBaseRadius * (1.0f + lifeP * 0.32f);

            // 1. Initial Explosive Minecraft Eruption Puffs (ticks 1..14)
            if (age <= 14) {
                if (age == 1 || age == 4 || (isThermobaric && age == 8)) {
                    int emitters = isThermobaric ? 4 : 2;
                    for (int i = 0; i < emitters; i++) {
                        double ang = world.random.nextDouble() * Math.PI * 2.0;
                        double dist = currentBaseR * (0.4 + world.random.nextDouble() * 1.6);
                        double y = 0.8 + world.random.nextDouble() * Math.min(currentHeight * 0.55, 10.0);
                        world.addParticleClient(ParticleTypes.EXPLOSION_EMITTER,
                                center.x + Math.cos(ang) * dist, center.y + y, center.z + Math.sin(ang) * dist,
                                0.0, 0.0, 0.0);
                    }
                }

                // Chunky vanilla EXPLOSION fireballs & LAVA fountains bursting outward from ground zero
                int burstCount = isThermobaric ? 7 : 4;
                for (int i = 0; i < burstCount; i++) {
                    double ang = world.random.nextDouble() * Math.PI * 2.0;
                    double dist = currentBaseR * (0.5 + world.random.nextDouble() * 1.9);
                    double y = 0.4 + world.random.nextDouble() * Math.max(3.0, currentHeight * 0.4);
                    world.addParticleClient(ParticleTypes.EXPLOSION,
                            center.x + Math.cos(ang) * dist, center.y + y, center.z + Math.sin(ang) * dist,
                            0.0, 0.0, 0.0);

                    double rx = Math.cos(ang);
                    double rz = Math.sin(ang);
                    world.addParticleClient(ParticleTypes.LAVA,
                            center.x + rx * (dist * 0.65), center.y + 0.6 + world.random.nextDouble() * 1.8, center.z + rz * (dist * 0.65),
                            rx * (0.35 + world.random.nextDouble() * 0.45),
                            0.35 + world.random.nextDouble() * 0.55,
                            rz * (0.35 + world.random.nextDouble() * 0.45));
                }
            }

            // 2. Live Expanding Ground Shockwave Rim (Minecraft flames, lava, smoke & popping explosions!)
            float primaryDur = isThermobaric ? 30.0f : 20.0f;
            if (age <= primaryDur) {
                float r = getPrimaryShockwaveRadius(0.0f);
                int pts = isThermobaric ? 32 : 20;
                for (int i = 0; i < pts; i++) {
                    double ang = (2.0 * Math.PI * i / pts) + (age * 0.14);
                    double rx = Math.cos(ang);
                    double rz = Math.sin(ang);
                    double px = center.x + rx * r;
                    double pz = center.z + rz * r;

                    world.addParticleClient(ParticleTypes.FLAME,
                            px, center.y + 0.25 + world.random.nextDouble() * 1.2, pz,
                            rx * 0.22, 0.08 + world.random.nextDouble() * 0.10, rz * 0.22);

                    if (i % 3 == 0) {
                        world.addParticleClient(ParticleTypes.LARGE_SMOKE,
                                px, center.y + 0.35 + world.random.nextDouble() * 0.8, pz,
                                rx * 0.10, 0.06 + world.random.nextDouble() * 0.06, rz * 0.10);
                    }
                    if (i % 5 == 0) {
                        world.addParticleClient(ParticleTypes.LAVA,
                                px, center.y + 0.4, pz,
                                rx * 0.18, 0.18 + world.random.nextDouble() * 0.22, rz * 0.18);
                    }
                }

                // Popping vanilla EXPLOSION puffs along the advancing ground shockwave!
                if (age % 2 == 0) {
                    int shockPuffs = isThermobaric ? 6 : 3;
                    for (int i = 0; i < shockPuffs; i++) {
                        double ang = world.random.nextDouble() * Math.PI * 2.0;
                        double px = center.x + Math.cos(ang) * r;
                        double pz = center.z + Math.sin(ang) * r;
                        world.addParticleClient(ParticleTypes.EXPLOSION,
                                px, center.y + 0.8 + world.random.nextDouble() * 1.6, pz,
                                0.0, 0.0, 0.0);
                    }
                }
            }

            // 3. Roaring Minecraft Flame, Explosion, Lava & Smoke Vortex Wrapped Around the Fire Pillar!
            if (age <= pillarLifetime) {
                float env = 1.0f - lifeP;

                // 3A. Dense Vanilla FLAME & SMALL_FLAME Licking Up the Sculpted Hourglass Pillar Surface
                int flameCount = Math.max(8, (int) ((isThermobaric ? 34 : 22) * (0.35f + 0.65f * env)));
                for (int i = 0; i < flameCount; i++) {
                    float t = world.random.nextFloat();
                    float surfaceR = currentBaseR * computePillarProfile(t, isThermobaric) * (0.88f + world.random.nextFloat() * 0.42f);
                    double ang = world.random.nextDouble() * Math.PI * 2.0;
                    double px = center.x + Math.cos(ang) * surfaceR;
                    double py = center.y + t * currentHeight;
                    double pz = center.z + Math.sin(ang) * surfaceR;

                    double vx = -Math.sin(ang) * 0.18 + Math.cos(ang) * 0.04;
                    double vz = Math.cos(ang) * 0.18 + Math.sin(ang) * 0.04;
                    double vy = 0.24 + world.random.nextDouble() * 0.34;
                    world.addParticleClient(i % 4 == 0 ? ParticleTypes.SMALL_FLAME : ParticleTypes.FLAME,
                            px, py, pz, vx, vy, vz);
                }

                // 3B. Continuous Chain-Reaction Vanilla EXPLOSION & Custom FLAME_EXPLOSION Puffs Inside & Around Column
                if (lifeP < 0.78f && (age % 2 == 0 || isThermobaric)) {
                    int expPuffs = isThermobaric ? 4 : 2;
                    for (int i = 0; i < expPuffs; i++) {
                        // Bias puffs toward base flare, mid column, and top mushroom crown
                        float t = (i == 0) ? (world.random.nextFloat() * 0.22f)
                                : ((i == 1) ? (0.78f + world.random.nextFloat() * 0.24f) : world.random.nextFloat());
                        float surfaceR = currentBaseR * computePillarProfile(Math.min(1.0f, t), isThermobaric)
                                * (0.70f + world.random.nextFloat() * 0.60f);
                        double ang = world.random.nextDouble() * Math.PI * 2.0;
                        double px = center.x + Math.cos(ang) * surfaceR;
                        double py = center.y + t * currentHeight;
                        double pz = center.z + Math.sin(ang) * surfaceR;

                        world.addParticleClient(ParticleTypes.EXPLOSION, px, py, pz, 0.0, 0.0, 0.0);
                        if (i % 2 == 0) {
                            world.addParticleClient(ModParticles.FLAME_EXPLOSION_PARTICLE, px, py, pz,
                                    Math.cos(ang) * 0.08, 0.10, Math.sin(ang) * 0.08);
                        }
                    }
                }

                // 3C. Billowing Minecraft LARGE_SMOKE & CAMPFIRE_COSY_SMOKE Mushroom Crown & Base Rim Plumes
                int smokeCount = isThermobaric ? 9 : 5;
                for (int i = 0; i < smokeCount; i++) {
                    boolean atCrown = (i < (smokeCount + 1) / 2);
                    double ang = world.random.nextDouble() * Math.PI * 2.0;
                    if (atCrown && riseEase > 0.35f) {
                        float crownR = currentBaseR * (isThermobaric ? 2.6f : 2.0f) * (0.45f + world.random.nextFloat() * 0.85f);
                        double px = center.x + Math.cos(ang) * crownR;
                        double py = center.y + currentHeight * (0.86 + world.random.nextDouble() * 0.18);
                        double pz = center.z + Math.sin(ang) * crownR;
                        world.addParticleClient(i % 2 == 0 ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.LARGE_SMOKE,
                                px, py, pz,
                                Math.cos(ang) * 0.12, 0.08 + world.random.nextDouble() * 0.08, Math.sin(ang) * 0.12);
                    } else {
                        float rimR = currentBaseR * (1.35f + world.random.nextFloat() * 1.45f);
                        double px = center.x + Math.cos(ang) * rimR;
                        double py = center.y + 0.4 + world.random.nextDouble() * 3.0;
                        double pz = center.z + Math.sin(ang) * rimR;
                        world.addParticleClient(ParticleTypes.LARGE_SMOKE,
                                px, py, pz,
                                Math.cos(ang) * 0.06, 0.10 + world.random.nextDouble() * 0.10, Math.sin(ang) * 0.06);
                    }
                }

                // 3D. Showering Vanilla LAVA Sparks + Updraft Embers & Ash
                int embers = Math.max(3, (int) ((isThermobaric ? 12 : 7) * (0.3f + 0.7f * env)));
                for (int i = 0; i < embers; i++) {
                    double ang = world.random.nextDouble() * Math.PI * 2.0;
                    double dist = currentBaseR * (0.5 + world.random.nextDouble() * 2.2);
                    double y = world.random.nextDouble() * currentHeight * 0.80;
                    double px = center.x + Math.cos(ang) * dist;
                    double pz = center.z + Math.sin(ang) * dist;
                    double vx = -Math.sin(ang) * 0.16;
                    double vz = Math.cos(ang) * 0.16;
                    double vy = 0.25 + world.random.nextDouble() * 0.35;
                    world.addParticleClient(ModParticles.FLAME_EMBER_PARTICLE, px, center.y + y, pz, vx, vy, vz);

                    if (i % 3 == 0 && lifeP < 0.72f) {
                        world.addParticleClient(ParticleTypes.LAVA,
                                center.x + Math.cos(ang) * (currentBaseR * 1.15),
                                center.y + 0.8 + world.random.nextDouble() * Math.min(currentHeight * 0.45, 9.0),
                                center.z + Math.sin(ang) * (currentBaseR * 1.15),
                                Math.cos(ang) * 0.22, 0.25 + world.random.nextDouble() * 0.25, Math.sin(ang) * 0.22);
                    }
                    if (isThermobaric && i % 3 == 0) {
                        world.addParticleClient(ParticleTypes.WHITE_ASH, px, center.y + y, pz, vx * 0.5, 0.12, vz * 0.5);
                    }
                }
            }

            // 4. Flickering Vanilla FLAME & SMOKE Wisps Rising from Glowing Ground Cracks
            if (age <= fissureLifetime && !groundCracks.isEmpty()) {
                int fissureSamples = isThermobaric ? 5 : 3;
                for (int i = 0; i < fissureSamples; i++) {
                    GroundCrack crack = groundCracks.get(world.random.nextInt(groundCracks.size()));
                    Vec3d node = crack.nodes.get(world.random.nextInt(crack.nodes.size()));
                    double px = center.x + node.x;
                    double pz = center.z + node.z;
                    world.addParticleClient(world.random.nextBoolean() ? ParticleTypes.FLAME : ParticleTypes.SMOKE,
                            px, center.y + 0.15, pz,
                            (world.random.nextDouble() - 0.5) * 0.03,
                            0.06 + world.random.nextDouble() * 0.06,
                            (world.random.nextDouble() - 0.5) * 0.03);
                }
            }
        }

        boolean isExpired() {
            return age >= Math.max(pillarLifetime, fissureLifetime) + 4;
        }
    }

    private static class DirectHitBurst {
        final Vec3d center;
        final Vec3d direction;
        final float maxRadius;
        final float potency;
        final int maxAge = 11;
        final List<Vec3d> spikeDirs = new ArrayList<>();
        int age = 0;

        DirectHitBurst(Vec3d center, Vec3d direction, float maxRadius, float potency) {
            this.center = center;
            this.direction = direction;
            this.maxRadius = maxRadius;
            this.potency = potency;

            Random rng = new Random(Double.doubleToLongBits(center.x) ^ Double.doubleToLongBits(center.y));
            for (int i = 0; i < 12; i++) {
                double theta = rng.nextDouble() * Math.PI * 2.0;
                double phi = Math.acos(2.0 * rng.nextDouble() - 1.0);
                Vec3d d = new Vec3d(Math.sin(phi) * Math.cos(theta), Math.sin(phi) * Math.sin(theta), Math.cos(phi));
                // Slight forward pierce bias
                spikeDirs.add(d.add(direction.multiply(0.35)).normalize());
            }
        }
    }
}
