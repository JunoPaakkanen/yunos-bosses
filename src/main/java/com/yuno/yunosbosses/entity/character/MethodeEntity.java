package com.yuno.yunosbosses.entity.character;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.YunosBossEntity;
import com.yuno.yunosbosses.entity.goal.MethodeAttackGoal;
import com.yuno.yunosbosses.entity.goal.ability.DefensiveProjectileShieldAbility;
import com.yuno.yunosbosses.item.ModItems;
import com.yuno.yunosbosses.spell.ModSpells;
import com.yuno.yunosbosses.util.ActiveBarrier;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.util.BossCombatHelper;
import com.yuno.yunosbosses.util.DuoModeCheckHelper;
import com.yuno.yunosbosses.world.ModGameRules;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.goal.*;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.damage.DamageTypes;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ProjectileEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LocalDifficulty;
import net.minecraft.world.ServerWorldAccess;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animatable.manager.AnimatableManager;
import software.bernie.geckolib.animatable.processing.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.List;

public class MethodeEntity extends PathAwareEntity implements GeoEntity, YunosBossEntity {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    public static final int DEFENSIVE_MAGIC_COOLDOWN = 100; // 5 seconds (100 ticks)
    private int defensiveMagicCooldown = 0;
    private boolean difficultyInitialized = false;
    private int reinforcementBrokenTicks = 0;
    private MethodeAttackGoal attackGoal;

    public MethodeEntity(EntityType<? extends PathAwareEntity> entityType, World world) {
        super(entityType, world);

        // Equip Methode's Staff in the main hand (loot table / progression handles drops)
        this.equipStack(EquipmentSlot.MAINHAND, new ItemStack(ModItems.METHODE_STAFF));
        this.setEquipmentDropChance(EquipmentSlot.MAINHAND, 0.0F);
    }

    private final ServerBossBar bossBar = new ServerBossBar(
            this.getDisplayName(),
            BossBar.Color.BLUE, // The color of the boss bar
            BossBar.Style.PROGRESS // The style (e.g., PROGRESS, NOTCHED_6, NOTCHED_10, etc.)
    );

    public static DefaultAttributeContainer.Builder setAttributes() {
        return PathAwareEntity.createMobAttributes()
                .add(EntityAttributes.MAX_HEALTH, 150.0D) // 150 health
                .add(EntityAttributes.MOVEMENT_SPEED, 0.25D) // Movement speed
                .add(EntityAttributes.ATTACK_DAMAGE, 9.0D) // Attack damage
                .add(EntityAttributes.ARMOR, 10.0D)
                .add(EntityAttributes.FOLLOW_RANGE, 48.0D) // Aggro follow range
                .add(EntityAttributes.WATER_MOVEMENT_EFFICIENCY, 0.4);
    }

    public void applyDifficultyStats(boolean isDuo) {
        var maxHealthAttr = this.getAttributeInstance(EntityAttributes.MAX_HEALTH);
        if (maxHealthAttr != null) {
            double maxHp = isDuo ? 350.0D : 150.0D;
            maxHealthAttr.setBaseValue(maxHp);
            this.setHealth((float) maxHp);
        }
        var armorAttr = this.getAttributeInstance(EntityAttributes.ARMOR);
        if (armorAttr != null) {
            armorAttr.setBaseValue(isDuo ? 15.0D : 10.0D);
        }
        this.difficultyInitialized = true;
    }

    @Override
    public EntityData initialize(ServerWorldAccess world, LocalDifficulty difficulty, SpawnReason spawnReason, @Nullable EntityData entityData) {
        EntityData data = super.initialize(world, difficulty, spawnReason, entityData);
        applyDifficultyStats(world.toServerWorld().getGameRules().getBoolean(ModGameRules.DUO_BOSS_DIFFICULTY));
        return data;
    }

    @Override
    protected void writeCustomData(WriteView view) {
        super.writeCustomData(view);
        view.putBoolean("DifficultyInitialized", this.difficultyInitialized);
    }

    @Override
    protected void readCustomData(ReadView view) {
        super.readCustomData(view);
        this.difficultyInitialized = view.getBoolean("DifficultyInitialized", false);
    }

    @Override
    protected void initGoals() {
        // Prevent her from drowning when in water.
        this.goalSelector.add(0, new SwimGoal(this));

        // Randomly walk around when not fighting.
        this.goalSelector.add(3, new WanderAroundFarGoal(this, 1.0D));

        // Look at the player when nearby.
        this.goalSelector.add(4, new LookAtEntityGoal(this, PlayerEntity.class, 8.0F));

        // Look around randomly when idle.
        this.goalSelector.add(5, new LookAroundGoal(this));

        // Get revenge on any entity (mobs, iron golems, wolves, players) if she gets hit
        this.targetSelector.add(1, new RevengeGoal(this).setGroupRevenge());

        // Target hostile entities / golems attacking her or players
        this.targetSelector.add(2, new ActiveTargetGoal<>(this, LivingEntity.class, 10, true, false,
                (entity, serverWorld) -> entity != this && (entity instanceof PlayerEntity player ? (!player.isCreative() && !player.isSpectator()) : entity.getAttacking() == this)));

        // Move towards her targets to attack them.
        this.attackGoal = new MethodeAttackGoal(this, 2D);
        this.goalSelector.add(2, this.attackGoal);
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        if (target == this || (target != null && target.getUuid().equals(this.getUuid()))) {
            super.setTarget(null);
            return;
        }
        super.setTarget(target);
        if (target instanceof PlayerEntity) {
            this.setPersistent();
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>("controller", 5, state -> {
            if (state.isMoving()) {
                return state.setAndContinue(RawAnimation.begin().thenLoop("animation.methode.walk"));
            }
            return state.setAndContinue(RawAnimation.begin().thenLoop("animation.methode.idle"));
        })
        .triggerableAnim("attack", RawAnimation.begin().thenPlay("animation.methode.attack")));
    }

    public void triggerAttackAnim() {
        this.triggerAnim("controller", "attack");
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    @Override
    public boolean shouldRender(double distance) {
        double d = 128.0 * 5;
        return distance < d * d;
    }

    @Override
    public void onStartedTrackingBy(ServerPlayerEntity player) {
        super.onStartedTrackingBy(player);
        this.bossBar.addPlayer(player);
    }

    @Override
    public void onStoppedTrackingBy(ServerPlayerEntity player) {
        super.onStoppedTrackingBy(player);
        this.bossBar.removePlayer(player);
    }

    public int getDefensiveMagicCooldown() {
        return this.defensiveMagicCooldown;
    }

    public void setDefensiveMagicCooldown(int cooldown) {
        this.defensiveMagicCooldown = cooldown;
    }

    @Override
    protected void mobTick(ServerWorld world) {
        super.mobTick(world);
        if (!this.difficultyInitialized) {
            applyDifficultyStats(DuoModeCheckHelper.isDuoMode(world));
        }
        // Sets the progress to health percentage (0.0 to 1.0)
        this.bossBar.setPercent(this.getHealth() / this.getMaxHealth());

        if (this.reinforcementBrokenTicks > 0) {
            this.reinforcementBrokenTicks--;
            if (this.age % 4 == 0) {
                world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,
                        this.getX(), this.getY() + 1.0, this.getZ(),
                        2, 0.2, 0.4, 0.2, 0.05);
            }
        }

        // Always intercept incoming projectiles with Defensive Magic (works in Creative, Survival, Idle, etc.)
        handleDefensiveMagic(world);
    }

    @Override
    protected float modifyAppliedDamage(DamageSource source, float amount) {
        amount = super.modifyAppliedDamage(source, amount);

        if (source.isIn(DamageTypeTags.IS_EXPLOSION)) {
            // Multiplies damage by 0.10 (90% resistance)
            amount *= 0.10F;
        }

        if (source.isOf(DamageTypes.LAVA)) {
            // Reduce direct lava contact damage (70% resistance)
            amount *= 0.3F;
        }

        amount = BossCombatHelper.applyReinforcementAndCap(this, this, source, amount);
        return amount;
    }

    @Override
    public int getReinforcementBrokenTicks() {
        return this.reinforcementBrokenTicks;
    }

    @Override
    public void setReinforcementBrokenTicks(int ticks) {
        this.reinforcementBrokenTicks = ticks;
    }

    @Override
    public void breakReinforcement(int ticks, DamageSource source) {
        BossCombatHelper.executeReinforcementBreak(this, this, source, ticks);
    }

    /**
     * Attempts to deploy a spherical barrier (Charge Level 0 SphereBarrier) if attacked from multiple angles at once.
     * Shares the exact same cooldown with directional Defensive Magic.
     */
    public boolean deploySphereBarrier() {
        if (this.defensiveMagicCooldown > 0 || this.isDead() || !this.isAlive() || this.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            return false;
        }

        // Cast Charge Level 0 Sphere Barrier (2.5-block radius, 40-tick / 2s duration)
        ModSpells.SPHERE_BARRIER.cast(this.getWorld(), this, this.getMainHandStack(), 0);
        int cooldown = DuoModeCheckHelper.isDuoMode(this.getWorld()) ? 70 : DEFENSIVE_MAGIC_COOLDOWN;
        this.defensiveMagicCooldown = cooldown;
        return true;
    }

    /**
     * Checks whether incoming projectiles are arriving from multiple angles simultaneously (> 50 degree angle difference).
     */
    public boolean isShotFromMultipleAngles(List<ProjectileEntity> incomingProjectiles) {
        if (incomingProjectiles.size() < 2) return false;
        Vec3d eye = this.getEyePos();

        for (int i = 0; i < incomingProjectiles.size(); i++) {
            Vec3d v1 = incomingProjectiles.get(i).getPos().subtract(eye).normalize();
            for (int j = i + 1; j < incomingProjectiles.size(); j++) {
                Vec3d v2 = incomingProjectiles.get(j).getPos().subtract(eye).normalize();
                // Angle difference > 50 degrees (dot product < 0.65)
                if (v1.dotProduct(v2) < 0.65) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Attempts to raise Methode's Defensive Magic shield towards an incoming threat (projectile or beam).
     * If incoming threats arrive from multiple angles, deploys the omnidirectional SphereBarrier instead.
     * Returns true if a defensive barrier was successfully deployed.
     */
    public boolean tryDefendAgainst(Vec3d threatOrigin) {
        if (this.isDead() || !this.isAlive() || this.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            return false;
        }

        Vec3d toThreat = threatOrigin.subtract(this.getEyePos()).normalize();
        if (BarrierManager.hasActiveBarrierFor(this.getUuid(), toThreat, this.getWorld().getRegistryKey())) {
            return false;
        }

        // If Methode JUST raised a directional Hex Shield in the last 22 ticks and a second threat arrives from an uncovered angle
        // (e.g. a player's Converging Zoltraak pincer), upgrade her defense to a Sphere Barrier!
        for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS) {
            if (barrier.getOwnerUuid().equals(this.getUuid())
                    && !barrier.isExpired()
                    && barrier.isInDimension(this.getWorld().getRegistryKey())
                    && !barrier.getDirection().equals(Vec3d.ZERO)) {
                if (barrier.getCurrentTicks() <= 22 && barrier.getDirection().normalize().dotProduct(toThreat) <= 0.55) {
                    this.defensiveMagicCooldown = 0;
                    return deploySphereBarrier();
                }
            }
        }

        if (this.defensiveMagicCooldown > 0) {
            return false;
        }

        // Check if there are other incoming projectiles from conflicting angles
        if (this.getWorld() instanceof ServerWorld sw) {
            Box searchBox = this.getBoundingBox().expand(16.0);
            List<ProjectileEntity> incomingProjectiles = sw.getEntitiesByClass(
                    ProjectileEntity.class,
                    searchBox,
                    projectile -> DefensiveProjectileShieldAbility.isProjectileHeadingTowardsBoss(this, projectile)
            );

            if (!incomingProjectiles.isEmpty()) {
                for (ProjectileEntity p : incomingProjectiles) {
                    Vec3d toProj = p.getPos().subtract(this.getEyePos()).normalize();
                    if (toThreat.dotProduct(toProj) < 0.65) {
                        return deploySphereBarrier();
                    }
                }
            }
        }

        // Snap Methode's look directly towards the incoming threat
        double dx = toThreat.x;
        double dy = toThreat.y;
        double dz = toThreat.z;
        double horizDist = Math.sqrt(dx * dx + dz * dz);
        float targetYaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float targetPitch = (float) (-(Math.atan2(dy, horizDist) * (180.0 / Math.PI)));
        this.setHeadYaw(targetYaw);
        this.setBodyYaw(targetYaw);
        this.setYaw(targetYaw);
        this.setPitch(targetPitch);
        this.getLookControl().lookAt(threatOrigin.x, threatOrigin.y, threatOrigin.z, 360.0F, 360.0F);

        // Cast standard directional Hex Defensive Magic
        ModSpells.DEFENSIVE_MAGIC.cast(this.getWorld(), this, this.getMainHandStack());
        int cooldown = DuoModeCheckHelper.isDuoMode(this.getWorld()) ? 50 : DEFENSIVE_MAGIC_COOLDOWN; // Shorter cooldown in Duo mode
        this.defensiveMagicCooldown = cooldown;
        return true;
    }

    private void handleDefensiveMagic(ServerWorld world) {
        if (this.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            return;
        }

        // Enforce shield cooldown: decrement and return early if on practical cooldown
        if (this.defensiveMagicCooldown > 0) {
            this.defensiveMagicCooldown--;
            return;
        }

        // Search for incoming projectiles within 16 blocks
        double detectionRadius = 16.0;
        Box searchBox = this.getBoundingBox().expand(detectionRadius);
        List<ProjectileEntity> incomingProjectiles = world.getEntitiesByClass(
                ProjectileEntity.class,
                searchBox,
                projectile -> DefensiveProjectileShieldAbility.isProjectileHeadingTowardsBoss(this, projectile)
        );

        if (incomingProjectiles.isEmpty()) {
            return;
        }

        // If being shot at from multiple angles at once, deploy Charge Level 0 SphereBarrier
        if (isShotFromMultipleAngles(incomingProjectiles)) {
            deploySphereBarrier();
            return;
        }

        // Otherwise find the closest incoming projectile and raise directional hex shield
        ProjectileEntity closest = null;
        double closestDistSq = Double.MAX_VALUE;
        for (ProjectileEntity p : incomingProjectiles) {
            double d = p.squaredDistanceTo(this);
            if (d < closestDistSq) {
                closestDistSq = d;
                closest = p;
            }
        }

        if (closest != null) {
            tryDefendAgainst(closest.getPos());
        }
    }

    public MethodeAttackGoal getAttackGoal() {
        return this.attackGoal;
    }

    @Override
    public boolean damage(ServerWorld world, DamageSource source, float amount) {
        if (!this.hasStatusEffect(ModEffects.FRAME_FREEZE) && this.attackGoal != null && this.attackGoal.getRestraintCooldown() <= 0) {
            if (source.getAttacker() instanceof LivingEntity attacker && this.distanceTo(attacker) <= 4.5) {
                this.attackGoal.checkAndExecuteRestraintRepulsion();
            }
        }

        if (BossCombatHelper.isHeavySpell(source, amount)) {
            int duration = DuoModeCheckHelper.isDuoMode(world) ? 60 : 100;
            this.breakReinforcement(duration, source);
        }

        return super.damage(world, source, amount);
    }

    @Override
    public void onDeath(DamageSource damageSource) {
        super.onDeath(damageSource);
        this.bossBar.clearPlayers();
    }

    @Override
    public String getBossIdentifier() {
        return "methode";
    }

    @Override
    public boolean startRiding(Entity entity, boolean force) {
        return false;
    }
}
