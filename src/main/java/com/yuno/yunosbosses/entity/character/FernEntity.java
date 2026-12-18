package com.yuno.yunosbosses.entity.character;

import com.yuno.yunosbosses.effect.ModEffects;
import com.yuno.yunosbosses.entity.YunosBossEntity;
import com.yuno.yunosbosses.entity.goal.FernAttackGoal;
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
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.storage.ReadView;
import net.minecraft.storage.WriteView;
import net.minecraft.util.math.BlockPos;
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

public class FernEntity extends PathAwareEntity implements GeoEntity, YunosBossEntity {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    public static final int DEFENSIVE_MAGIC_COOLDOWN = 75; // 3.75 seconds (faster basic defensive magic than Methode)
    private int defensiveMagicCooldown = 0;
    private boolean difficultyInitialized = false;
    private int reinforcementBrokenTicks = 0;
    private boolean alternateAttackAnim = false;

    private final ServerBossBar bossBar = new ServerBossBar(
            this.getDisplayName(),
            BossBar.Color.PURPLE,
            BossBar.Style.PROGRESS
    );

    private FernAttackGoal attackGoal;

    public FernEntity(EntityType<? extends PathAwareEntity> entityType, World world) {
        super(entityType, world);

        // Equip Fern's Staff in the main hand
        this.equipStack(EquipmentSlot.MAINHAND, new ItemStack(ModItems.FERN_STAFF));
        this.setEquipmentDropChance(EquipmentSlot.MAINHAND, 0.0f);
    }

    public static DefaultAttributeContainer.Builder setAttributes() {
        return PathAwareEntity.createMobAttributes()
                .add(EntityAttributes.MAX_HEALTH, 200.0D)
                .add(EntityAttributes.MOVEMENT_SPEED, 0.25D)
                .add(EntityAttributes.ATTACK_DAMAGE, 8.0D)
                .add(EntityAttributes.ARMOR, 10.0D)
                .add(EntityAttributes.FOLLOW_RANGE, 48.0D)
                .add(EntityAttributes.WATER_MOVEMENT_EFFICIENCY, 0.5);
    }

    public void applyDifficultyStats(boolean isDuo) {
        var maxHealthAttr = this.getAttributeInstance(EntityAttributes.MAX_HEALTH);
        if (maxHealthAttr != null) {
            double maxHp = isDuo ? 450.0D : 200.0D;
            maxHealthAttr.setBaseValue(maxHp);
            this.setHealth((float) maxHp);
        }
        var armorAttr = this.getAttributeInstance(EntityAttributes.ARMOR);
        if (armorAttr != null) {
            armorAttr.setBaseValue(isDuo ? 14.0D : 10.0D);
        }
        var movementSpeedAttr = this.getAttributeInstance(EntityAttributes.MOVEMENT_SPEED);
        if (movementSpeedAttr != null) {
            movementSpeedAttr.setBaseValue(isDuo ? 0.28D : 0.25D);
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
        this.attackGoal = new FernAttackGoal(this, 1.75D);

        this.goalSelector.add(0, new SwimGoal(this));
        this.goalSelector.add(2, this.attackGoal);
        this.goalSelector.add(3, new WanderAroundFarGoal(this, 1.0D));
        this.goalSelector.add(4, new LookAtEntityGoal(this, PlayerEntity.class, 8.0F));
        this.goalSelector.add(5, new LookAroundGoal(this));

        this.targetSelector.add(1, new RevengeGoal(this).setGroupRevenge());
        this.targetSelector.add(2, new ActiveTargetGoal<>(this, LivingEntity.class, 10, true, false,
                (entity, serverWorld) -> entity != this && (entity instanceof PlayerEntity player ? (!player.isCreative() && !player.isSpectator()) : entity.getAttacking() == this)));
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
                return state.setAndContinue(RawAnimation.begin().thenLoop("animation.fern.walk"));
            }
            return state.setAndContinue(RawAnimation.begin().thenLoop("animation.fern.idle"));
        })
        .triggerableAnim("attack", RawAnimation.begin().thenPlay("animation.fern.attack"))
        .triggerableAnim("attack2", RawAnimation.begin().thenPlay("animation.fern.attack2"))
        .triggerableAnim("cast", RawAnimation.begin().thenPlay("cast")));
    }

    public void triggerAttackAnim() {
        this.triggerAnim("controller", this.alternateAttackAnim ? "attack2" : "attack");
        this.alternateAttackAnim = !this.alternateAttackAnim;
    }

    public void triggerCastAnim() {
        this.triggerAnim("controller", "cast");
    }

    public int getDefensiveMagicCooldown() {
        return this.defensiveMagicCooldown;
    }

    public void setDefensiveMagicCooldown(int cooldown) {
        this.defensiveMagicCooldown = cooldown;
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
                if (v1.dotProduct(v2) < 0.65) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * When attacked from multiple angles simultaneously, instead of deploying a Sphere Barrier like Methode,
     * Fern flicker-steps laterally out of the secondary angle while raising a tight directional hex shield
     * towards the primary threat.
     */
    public boolean evasiveFlickerShield(ServerWorld sw, Vec3d primaryThreatOrigin) {
        if (this.defensiveMagicCooldown > 0 || this.isDead() || !this.isAlive() || this.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            return false;
        }

        // 1. Spawn mana-flicker particles at old position
        sw.spawnParticles(ParticleTypes.PORTAL, this.getX(), this.getY() + 1.0, this.getZ(), 16, 0.3, 0.5, 0.3, 0.1);
        sw.spawnParticles(ParticleTypes.END_ROD, this.getX(), this.getY() + 1.0, this.getZ(), 10, 0.25, 0.4, 0.25, 0.05);
        sw.playSound(null, this.getX(), this.getY(), this.getZ(),
                SoundEvents.ENTITY_ILLUSIONER_MIRROR_MOVE, SoundCategory.HOSTILE, 1.3F, 1.5F);

        // 2. Sidestep 4.0 blocks perpendicular to the primary threat line
        Vec3d toThreat = primaryThreatOrigin.subtract(this.getPos());
        Vec3d horizDir = new Vec3d(toThreat.x, 0, toThreat.z);
        if (horizDir.lengthSquared() > 1e-4) {
            horizDir = horizDir.normalize();
        } else {
            horizDir = this.getRotationVec(1.0F);
        }
        Vec3d side = new Vec3d(-horizDir.z, 0, horizDir.x);
        if (this.getRandom().nextBoolean()) {
            side = side.multiply(-1.0);
        }

        Vec3d dodgePos = this.getPos().add(side.multiply(4.0));
        BlockPos floor = BlockPos.ofFloored(dodgePos);
        if (sw.getBlockState(floor).isSolidBlock(sw, floor)) {
            dodgePos = new Vec3d(dodgePos.x, floor.getY() + 1.0, dodgePos.z);
        }
        if (sw.getBlockState(BlockPos.ofFloored(dodgePos)).getCollisionShape(sw, BlockPos.ofFloored(dodgePos)).isEmpty()) {
            this.refreshPositionAndAngles(dodgePos.x, dodgePos.y, dodgePos.z, this.getYaw(), this.getPitch());
            this.fallDistance = 0.0F;
        }

        // 3. Snap look towards primary threat and deploy directional Hex Shield
        snapLookTowards(primaryThreatOrigin);
        this.triggerCastAnim();
        ModSpells.DEFENSIVE_MAGIC.cast(sw, this, this.getMainHandStack());
        this.defensiveMagicCooldown = DuoModeCheckHelper.isDuoMode(sw) ? 40 : DEFENSIVE_MAGIC_COOLDOWN;
        return true;
    }

    /**
     * Attempts to raise Fern's directional Hex Shield towards an incoming threat (projectile or beam).
     * If attacked from multiple conflicting angles, Fern executes an evasive flicker-step + hex shield.
     */
    public boolean tryDefendAgainst(Vec3d threatOrigin) {
        if (this.isDead() || !this.isAlive() || this.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            return false;
        }

        Vec3d toThreat = threatOrigin.subtract(this.getEyePos()).normalize();
        if (BarrierManager.hasActiveBarrierFor(this.getUuid(), toThreat, this.getWorld().getRegistryKey())) {
            return false;
        }

        if (this.getWorld() instanceof ServerWorld sw) {
            // If Fern JUST deployed a directional hex shield within the last 22 ticks and a second threat arrives from an uncovered angle,
            // execute her evasive flicker-step!
            for (ActiveBarrier barrier : BarrierManager.ACTIVE_BARRIERS) {
                if (barrier.getOwnerUuid().equals(this.getUuid())
                        && !barrier.isExpired()
                        && barrier.isInDimension(sw.getRegistryKey())
                        && !barrier.getDirection().equals(Vec3d.ZERO)) {
                    if (barrier.getCurrentTicks() <= 22 && barrier.getDirection().normalize().dotProduct(toThreat) <= 0.55) {
                        this.defensiveMagicCooldown = 0;
                        return evasiveFlickerShield(sw, threatOrigin);
                    }
                }
            }
        }

        if (this.defensiveMagicCooldown > 0) {
            return false;
        }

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
                        return evasiveFlickerShield(sw, threatOrigin);
                    }
                }
            }
        }

        snapLookTowards(threatOrigin);
        this.triggerCastAnim();
        ModSpells.DEFENSIVE_MAGIC.cast(this.getWorld(), this, this.getMainHandStack());
        this.defensiveMagicCooldown = DuoModeCheckHelper.isDuoMode(this.getWorld()) ? 40 : DEFENSIVE_MAGIC_COOLDOWN;
        return true;
    }

    private void snapLookTowards(Vec3d pos) {
        Vec3d toThreat = pos.subtract(this.getEyePos()).normalize();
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
        this.getLookControl().lookAt(pos.x, pos.y, pos.z, 360.0F, 360.0F);
    }

    private void handleDefensiveMagic(ServerWorld world) {
        if (this.hasStatusEffect(ModEffects.FRAME_FREEZE)) {
            return;
        }
        if (this.defensiveMagicCooldown > 0) {
            this.defensiveMagicCooldown--;
            return;
        }

        Box searchBox = this.getBoundingBox().expand(16.0);
        List<ProjectileEntity> incomingProjectiles = world.getEntitiesByClass(
                ProjectileEntity.class,
                searchBox,
                projectile -> DefensiveProjectileShieldAbility.isProjectileHeadingTowardsBoss(this, projectile)
        );

        if (incomingProjectiles.isEmpty()) {
            return;
        }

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
            if (isShotFromMultipleAngles(incomingProjectiles)) {
                evasiveFlickerShield(world, closest.getPos());
            } else {
                tryDefendAgainst(closest.getPos());
            }
        }
    }

    @Override
    protected float modifyAppliedDamage(DamageSource source, float amount) {
        amount = super.modifyAppliedDamage(source, amount);

        if (source.isIn(DamageTypeTags.IS_EXPLOSION)) {
            amount *= 0.10F;
        }

        if (source.isOf(DamageTypes.LAVA)) {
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

    @Override
    public boolean damage(ServerWorld world, DamageSource source, float amount) {
        if (BossCombatHelper.isHeavySpell(source, amount)) {
            int duration = DuoModeCheckHelper.isDuoMode(world) ? 60 : 100;
            this.breakReinforcement(duration, source);
        }

        return super.damage(world, source, amount);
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

    @Override
    protected void mobTick(ServerWorld world) {
        super.mobTick(world);
        if (!this.difficultyInitialized) {
            applyDifficultyStats(DuoModeCheckHelper.isDuoMode(world));
        }
        this.bossBar.setPercent(this.getHealth() / this.getMaxHealth());

        if (this.reinforcementBrokenTicks > 0) {
            this.reinforcementBrokenTicks--;
            if (this.age % 4 == 0) {
                world.spawnParticles(ParticleTypes.ELECTRIC_SPARK,
                        this.getX(), this.getY() + 1.0, this.getZ(),
                        2, 0.2, 0.4, 0.2, 0.05);
            }
        }

        handleDefensiveMagic(world);
    }

    @Override
    public void onDeath(DamageSource damageSource) {
        super.onDeath(damageSource);
        this.bossBar.clearPlayers();
    }

    @Override
    public String getBossIdentifier() {
        return "fern";
    }

    @Override
    public boolean startRiding(Entity entity, boolean force) {
        return false;
    }
}
