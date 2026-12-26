package com.yuno.yunosbosses.spell.implementation.misc;

import com.yuno.yunosbosses.block.ModBlocks;
import com.yuno.yunosbosses.effect.AntiTeleportEffect;
import com.yuno.yunosbosses.network.BarrierPayload;
import com.yuno.yunosbosses.network.DomainCutscenePayload;
import com.yuno.yunosbosses.network.PlayerAnimationPayload;
import com.yuno.yunosbosses.spell.Spell;
import com.yuno.yunosbosses.spell.SpellRarity;
import com.yuno.yunosbosses.util.ActiveBarrier;
import com.yuno.yunosbosses.util.BarrierManager;
import com.yuno.yunosbosses.world.DomainFloorPersistentState;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public abstract class DomainExpansion extends Spell {

    private static final int DOMAIN_REPLACE_FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE | Block.SKIP_DROPS;
    private static final int DOMAIN_RESTORE_FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    public DomainExpansion(Identifier id, Identifier castAnimation, SpellRarity rarity) {
        super(id, true, rarity);
        this.castAnimation = castAnimation;
    }

    public abstract Identifier getBarrierTexture();

    /**
     * Display name of the domain used for cutscenes and domain clash overlays.
     */
    public String getDomainDisplayName() {
        return getName().getString();
    }

    /**
     * Barrier texture to use when casting in closed/contained mode.
     */
    public Identifier getClosedBarrierTexture() {
        return getBarrierTexture();
    }

    public abstract int getLifetimeTicks();
    public abstract int getLifetimeTicks(int chargeLevel);

    public abstract float getRadius();
    public abstract void onDomainEffect(Entity affectedEntity, ActiveBarrier barrier);

    /**
     * Whether this domain defaults to an Open Barrier domain (e.g. Malevolent Shrine).
     * Open barrier domains do not confine entities with physical wall collision physics,
     * allowing entities to attempt an escape while enforcing binding vows (such as extended radius/lethality).
     */
    public boolean isOpenBarrier() {
        return false;
    }

    /**
     * The floor block type to construct within this domain.
     */
    public Block getDomainFloorBlock() {
        return ModBlocks.DOMAIN_FLOOR;
    }

    /**
     * Whether this domain expansion should instantly clear/destroy all blocks within its interior
     * upon activation to eliminate visual clutter.
     */
    public boolean shouldClearBlocksInside() {
        return false;
    }

    // Default mana cost
    public float manaCost = 250.0F;
    protected Identifier castAnimation;

    @Override
    public float getManaCost(LivingEntity caster) {
        return manaCost;
    }

    public float getRadius(int chargeLevel) {
        return switch (chargeLevel) {
            case 2 -> 30.0F; // Charge Level 2
            case 3 -> 50.0F; // Charge Level 3
            default -> 20.0F; // Charge Level 1 (Instant / Base)
        };
    }

    public void startDomainExpansionCast(World world, LivingEntity caster, String domainName, boolean isOpenBarrier) {
        int durationTicks = caster.isPlayer() ? 40 : 60;
        startDomainExpansionCast(world, caster, domainName, isOpenBarrier, durationTicks);
    }

    public void startDomainExpansionCast(World world, LivingEntity caster, String domainName, boolean isOpenBarrier, int durationTicks) {
        for (ServerPlayerEntity player : PlayerLookup.around((ServerWorld) world, caster.getPos(), 64)) {
            // 3D Player Animation
            ServerPlayNetworking.send(player, getDomainCastAnimation(caster, castAnimation));

            // 2D Cutscene
            ServerPlayNetworking.send(player, new DomainCutscenePayload(caster.getUuid(), domainName, durationTicks, isOpenBarrier));
        }
    }

    public void startDomainExpansionCast(World world, LivingEntity caster, String domainName) {
        startDomainExpansionCast(world, caster, domainName, isOpenBarrier());
    }

    public void finishDomainExpansionCast(World world, LivingEntity caster, ItemStack staff, float radius) {
        finishDomainExpansionCast(world, caster, staff, radius, isOpenBarrier(), 1);
    }

    public void finishDomainExpansionCast(World world, LivingEntity caster, ItemStack staff, float radius, boolean isOpenBarrier, int chargeLevel) {
        if (!world.isClient) {
            Vec3d pos = caster.getPos().add(0, 2, 0); // Center of the sphere

            Identifier texture = isOpenBarrier ? getBarrierTexture() : getClosedBarrierTexture();
            // Get dynamic lifetime
            int lifetime = getLifetimeTicks(chargeLevel);

            // Create the floor and persist its bounds + replaced blocks for restoration & crash recovery
            UUID floorRecordId = createDomainFloor(world, caster, radius);

            // Domain creation hook
            onDomainCreated((ServerWorld) world, caster, pos);

            // Create the barrier bound to the caster's current dimension
            ActiveBarrier activeBarrier = new ActiveBarrier(
                    caster.getUuid(), pos, Vec3d.ZERO, lifetime, radius, texture,
                    this::onDomainEffect, this, isOpenBarrier, world.getRegistryKey()
            );
            activeBarrier.setFloorRecordId(floorRecordId);
            if (!isOpenBarrier) {
                // Record all entities currently inside the domain as captured
                Box box = new Box(pos.subtract(radius + 2.0, radius + 2.0, radius + 2.0), pos.add(radius + 2.0, radius + 2.0, radius + 2.0));
                for (Entity e : ((ServerWorld) world).getOtherEntities(caster, box)) {
                    if (e.getPos().distanceTo(pos) <= (radius + 1.5)) {
                        activeBarrier.capturePlayer(e.getUuid());
                    }
                }
            }
            BarrierManager.ACTIVE_BARRIERS.add(activeBarrier);

            // Broadcast to ALL nearby players so they can see the barrier and animation
            double broadcastRange = Math.max(64.0, radius + 32.0);
            for (ServerPlayerEntity player : PlayerLookup.around((ServerWorld) world, pos, broadcastRange)) {
                ServerPlayNetworking.send(player, new BarrierPayload(caster.getUuid(), pos, Vec3d.ZERO, lifetime, texture, radius));
            }
        }
    }

    // Hooks used for custom domain logic upon creation and removal
    public void onDomainCreated(ServerWorld world, LivingEntity caster, Vec3d barrierCenter) {}

    public void onDomainRemoved(ServerWorld world, ActiveBarrier barrier) {}

    public void onGlobalTick(World world, ActiveBarrier barrier) {
        // Implement this method to perform any global tick logic, for entity-specific logic use onDomainEffect() instead
    }

    /**
     * Returns {@code true} if the block at {@code pos} must never be overwritten by domain floor
     * placement or interior clearing (unbreakable blocks, block entities such as chests/furnaces/spawners,
     * and existing active domain floor blocks).
     */
    private static boolean isProtectedFromDomainReplace(World world, BlockPos pos, BlockState state) {
        if (state.getHardness(world, pos) < 0.0f) {
            return true;
        }
        if (state.hasBlockEntity()) {
            return true;
        }
        return state.isOf(ModBlocks.DOMAIN_FLOOR) || state.isOf(ModBlocks.DOMAIN_FLOOR_VOID);
    }

    public UUID createDomainFloor(World world, LivingEntity caster, double radius) {
        // Establish the Center and the fixed Floor Height
        BlockPos centerPos = caster.getBlockPos();
        int floorY = centerPos.getY() - 1;

        double blockRadiusSq = (radius + 0.5) * (radius + 0.5);
        int loopRadius = (int) Math.ceil(radius + 1);

        BlockState floorState = getDomainFloorBlock().getDefaultState();
        BlockState airState = Blocks.AIR.getDefaultState();

        // Collect all non-air blocks that will be replaced BEFORE mutating the world,
        // so both normal teardown and hard-crash recovery restore the original terrain.
        Map<Long, BlockState> savedBlocks = new HashMap<>();
        List<BlockPos> blocksToClear = new ArrayList<>();
        List<BlockPos> floorPositionsToPlace = new ArrayList<>();
        BlockPos.Mutable mutablePos = new BlockPos.Mutable();

        // --- SCAN 1: OPTIONAL INSTANT INTERIOR BLOCK CLEARING (e.g., Time Cell Moon Palace) ---
        // Scan top-down so clearing removes upper blocks before supporting blocks beneath them.
        if (shouldClearBlocksInside()) {
            Vec3d barrierCenter = caster.getPos().add(0, 2, 0);
            double sphereRadiusSq = (radius + 0.5) * (radius + 0.5);
            int minX = (int) Math.floor(barrierCenter.x - radius - 1.0);
            int maxX = (int) Math.ceil(barrierCenter.x + radius + 1.0);
            int minY = Math.max(floorY + 1, world.getBottomY()); // Never destroy blocks below the floor or world bottom
            int maxY = Math.min((int) Math.ceil(barrierCenter.y + radius + 1.0), world.getTopYInclusive());
            int minZ = (int) Math.floor(barrierCenter.z - radius - 1.0);
            int maxZ = (int) Math.ceil(barrierCenter.z + radius + 1.0);

            for (int y = maxY; y >= minY; y--) {
                for (int x = minX; x <= maxX; x++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        double dx = (x + 0.5) - barrierCenter.x;
                        double dy = (y + 0.5) - barrierCenter.y;
                        double dz = (z + 0.5) - barrierCenter.z;
                        if ((dx * dx) + (dy * dy) + (dz * dz) <= sphereRadiusSq) {
                            mutablePos.set(x, y, z);
                            BlockState state = world.getBlockState(mutablePos);
                            if (!state.isAir() && !isProtectedFromDomainReplace(world, mutablePos, state)) {
                                savedBlocks.put(mutablePos.asLong(), state);
                                blocksToClear.add(mutablePos.toImmutable());
                            }
                        }
                    }
                }
            }
        }

        // --- SCAN 2: FLOOR BLOCK PLACEMENT ---
        if (!world.isOutOfHeightLimit(floorY)) {
            for (int x = -loopRadius; x <= loopRadius; x++) {
                for (int z = -loopRadius; z <= loopRadius; z++) {
                    double distanceSq = (x * x) + (z * z);

                    if (distanceSq <= blockRadiusSq) {
                        int targetX = centerPos.getX() + x;
                        int targetZ = centerPos.getZ() + z;
                        mutablePos.set(targetX, floorY, targetZ);

                        BlockState state = world.getBlockState(mutablePos);
                        if (!isProtectedFromDomainReplace(world, mutablePos, state)) {
                            if (!state.isAir()) {
                                savedBlocks.put(mutablePos.asLong(), state);
                            }
                            floorPositionsToPlace.add(mutablePos.toImmutable());
                        }
                    }
                }
            }
        }

        // --- SCAN 3: ENTITY SAFETY BUBBLES ---
        Box domainBounds = new Box(centerPos).expand(radius + 1.0).withMaxY(floorY + 5.0);
        List<Entity> candidateEntities = world.getOtherEntities(null, domainBounds);
        List<Entity> entitiesToTeleport = new ArrayList<>();

        for (Entity entity : candidateEntities) {
            double dx = entity.getX() - centerPos.getX();
            double dz = entity.getZ() - centerPos.getZ();

            if ((dx * dx) + (dz * dz) <= (radius * radius)) {
                entitiesToTeleport.add(entity);
                double targetSpawnY = floorY + 1.0;

                BlockPos entityPos = BlockPos.ofFloored(entity.getX(), targetSpawnY, entity.getZ());
                BlockPos headPos = entityPos.up();

                if (!world.isOutOfHeightLimit(headPos)) {
                    BlockState headState = world.getBlockState(headPos);
                    if (!headState.isAir() && !isProtectedFromDomainReplace(world, headPos, headState)) {
                        if (savedBlocks.putIfAbsent(headPos.asLong(), headState) == null) {
                            blocksToClear.add(headPos);
                        }
                    }
                }

                if (!world.isOutOfHeightLimit(entityPos)) {
                    BlockState feetState = world.getBlockState(entityPos);
                    if (!feetState.isAir() && !isProtectedFromDomainReplace(world, entityPos, feetState)) {
                        if (savedBlocks.putIfAbsent(entityPos.asLong(), feetState) == null) {
                            blocksToClear.add(entityPos);
                        }
                    }
                }
            }
        }

        // Persist bounds and replaced block snapshot BEFORE modifying the world
        UUID floorRecordId = null;
        if (world instanceof ServerWorld serverWorld) {
            floorRecordId = DomainFloorPersistentState.recordFloor(
                    serverWorld,
                    centerPos.getX(),
                    floorY,
                    centerPos.getZ(),
                    radius,
                    savedBlocks
            );
        }

        // --- APPLY PASS 1: CLEAR INTERIOR & SAFETY BUBBLES ---
        for (BlockPos clearPos : blocksToClear) {
            world.setBlockState(clearPos, airState, DOMAIN_REPLACE_FLAGS);
        }

        // --- APPLY PASS 2: PLACE FLOOR DISK ---
        for (BlockPos floorPos : floorPositionsToPlace) {
            world.setBlockState(floorPos, floorState, DOMAIN_REPLACE_FLAGS);
        }

        // --- APPLY PASS 3: TELEPORT ENTITIES ONTO FLOOR ---
        if (world instanceof ServerWorld serverWorld) {
            double targetSpawnY = floorY + 1.0;
            for (Entity entity : entitiesToTeleport) {
                entity.setVelocity(entity.getVelocity().x, 0, entity.getVelocity().z);
                entity.velocityModified = true;

                AntiTeleportEffect.runWithBypass(() -> entity.teleport(
                        serverWorld,
                        entity.getX(),
                        targetSpawnY,
                        entity.getZ(),
                        Collections.emptySet(),
                        entity.getYaw(),
                        entity.getPitch(),
                        false
                ));
            }
        }

        return floorRecordId;
    }

    public void removeDomainFloor(World world, ActiveBarrier barrier) {
        removeDomainFloor(world, barrier, true);
    }

    public void removeDomainFloor(World world, ActiveBarrier barrier, boolean flushAsync) {
        // Reverse-engineer fallback floor coordinates from the barrier position
        BlockPos fallbackCenter = BlockPos.ofFloored(
                barrier.getPosition().x,
                barrier.getPosition().y - 2,
                barrier.getPosition().z
        );
        int clearX = fallbackCenter.getX();
        int clearFloorY = fallbackCenter.getY() - 1;
        int clearZ = fallbackCenter.getZ();
        double clearRadius = barrier.getRadius();

        if (world instanceof ServerWorld serverWorld) {
            DomainFloorPersistentState.DomainFloorRecord removed = DomainFloorPersistentState.removeRecord(
                    serverWorld,
                    barrier.getFloorRecordId(),
                    clearX,
                    clearFloorY,
                    clearZ,
                    clearRadius,
                    flushAsync
            );
            if (removed != null) {
                clearX = removed.centerX();
                clearFloorY = removed.floorY();
                clearZ = removed.centerZ();
                clearRadius = removed.radius();
            }
            barrier.setFloorRecordId(null);

            List<DomainFloorPersistentState.DomainFloorRecord> remainingActive =
                    DomainFloorPersistentState.getActiveRecords(serverWorld);
            restoreAndClearDomainBlocks(
                    serverWorld,
                    removed,
                    clearX,
                    clearFloorY,
                    clearZ,
                    clearRadius,
                    remainingActive,
                    flushAsync
            );
            return;
        }

        clearDomainFloorDisk(world, clearX, clearFloorY, clearZ, clearRadius);
    }

    /**
     * Restores all saved non-air blocks from {@code record} (bottom-up) and clears any remaining
     * originally-air {@link ModBlocks#DOMAIN_FLOOR} / {@link ModBlocks#DOMAIN_FLOOR_VOID} blocks
     * on the horizontal floor disk.
     *
     * <p>If any position is still covered by another active domain's floor disk, that position is
     * left intact and its saved original block is handed off to the overlapping active record.
     *
     * @return total number of blocks restored or cleared
     */
    public static int restoreAndClearDomainBlocks(
            ServerWorld world,
            DomainFloorPersistentState.DomainFloorRecord record,
            int centerX,
            int floorY,
            int centerZ,
            double radius,
            List<DomainFloorPersistentState.DomainFloorRecord> otherActiveRecords,
            boolean flushAsync
    ) {
        int modifiedCount = 0;
        boolean restoredAboveFloor = false;
        int maxRestoredY = floorY;
        Map<UUID, Map<Long, BlockState>> handoffs = null;
        BlockPos.Mutable mutablePos = new BlockPos.Mutable();

        // Phase 1: Restore saved non-air blocks (already ordered bottom-up by Y in DomainFloorRecord)
        if (record != null) {
            int savedCount = record.savedBlockCount();
            long[] positions = record.positions();

            for (int i = 0; i < savedCount; i++) {
                BlockState originalState = record.savedStateAt(i);
                if (originalState == null) {
                    continue;
                }

                long packed = positions[i];
                int bx = BlockPos.unpackLongX(packed);
                int by = BlockPos.unpackLongY(packed);
                int bz = BlockPos.unpackLongZ(packed);

                DomainFloorPersistentState.DomainFloorRecord overlapping =
                        findOverlappingFloorRecord(otherActiveRecords, bx, by, bz);
                if (overlapping != null) {
                    if (handoffs == null) {
                        handoffs = new HashMap<>();
                    }
                    handoffs.computeIfAbsent(overlapping.id(), k -> new HashMap<>())
                            .putIfAbsent(packed, originalState);
                    continue;
                }

                mutablePos.set(bx, by, bz);
                if (world.isOutOfHeightLimit(mutablePos)) {
                    continue;
                }
                BlockState currentState = world.getBlockState(mutablePos);

                if (by == floorY) {
                    if (currentState.isOf(ModBlocks.DOMAIN_FLOOR)
                            || currentState.isOf(ModBlocks.DOMAIN_FLOOR_VOID)
                            || currentState.isAir()) {
                        world.setBlockState(mutablePos, originalState, DOMAIN_RESTORE_FLAGS);
                        modifiedCount++;
                    }
                } else {
                    // Never overwrite block entities or unbreakable blocks (including other active domain floors)
                    if (!currentState.hasBlockEntity() && currentState.getHardness(world, mutablePos) >= 0.0f) {
                        world.setBlockState(mutablePos, originalState, DOMAIN_RESTORE_FLAGS);
                        modifiedCount++;
                        restoredAboveFloor = true;
                        if (by > maxRestoredY) {
                            maxRestoredY = by;
                        }
                    }
                }
            }
        }

        // Persist any handed-off original blocks into overlapping still-active domain records
        if (handoffs != null) {
            for (Map.Entry<UUID, Map<Long, BlockState>> entry : handoffs.entrySet()) {
                DomainFloorPersistentState.mergeHandoffBlocks(world, entry.getKey(), entry.getValue(), flushAsync);
            }
        }

        // Phase 2: Clear remaining domain floor blocks that were originally air (and not owned by another active domain)
        if (!world.isOutOfHeightLimit(floorY)) {
            double blockRadiusSq = (radius + 0.5) * (radius + 0.5);
            int loopRadius = (int) Math.ceil(radius + 1);
            BlockState airState = Blocks.AIR.getDefaultState();

            for (int x = -loopRadius; x <= loopRadius; x++) {
                for (int z = -loopRadius; z <= loopRadius; z++) {
                    double distanceSq = (x * x) + (z * z);
                    if (distanceSq <= blockRadiusSq) {
                        int tx = centerX + x;
                        int tz = centerZ + z;

                        if (findOverlappingFloorRecord(otherActiveRecords, tx, floorY, tz) != null) {
                            continue;
                        }

                        mutablePos.set(tx, floorY, tz);
                        BlockState state = world.getBlockState(mutablePos);
                        if (state.isOf(ModBlocks.DOMAIN_FLOOR) || state.isOf(ModBlocks.DOMAIN_FLOOR_VOID)) {
                            world.setBlockState(mutablePos, airState, DOMAIN_RESTORE_FLAGS);
                            modifiedCount++;
                        }
                    }
                }
            }
        }

        // Phase 3: Rescue any living entities that would otherwise suffocate inside restored interior blocks
        if (restoredAboveFloor) {
            rescueSuffocatingEntities(world, centerX, floorY, centerZ, radius, maxRestoredY);
        }

        return modifiedCount;
    }

    private static DomainFloorPersistentState.DomainFloorRecord findOverlappingFloorRecord(
            List<DomainFloorPersistentState.DomainFloorRecord> activeRecords,
            int x,
            int y,
            int z
    ) {
        if (activeRecords == null || activeRecords.isEmpty()) {
            return null;
        }
        for (DomainFloorPersistentState.DomainFloorRecord active : activeRecords) {
            if (active.isOnFloorDisk(x, y, z)) {
                return active;
            }
        }
        return null;
    }

    private static void rescueSuffocatingEntities(
            ServerWorld world,
            int centerX,
            int floorY,
            int centerZ,
            double radius,
            int maxRestoredY
    ) {
        Box rescueBox = new Box(
                centerX - radius - 1.0,
                floorY,
                centerZ - radius - 1.0,
                centerX + radius + 2.0,
                maxRestoredY + 2.0,
                centerZ + radius + 2.0
        );
        int maxSearchY = world.getTopYInclusive() - 1;
        BlockPos.Mutable feetPos = new BlockPos.Mutable();
        BlockPos.Mutable headPos = new BlockPos.Mutable();

        for (LivingEntity living : world.getEntitiesByClass(LivingEntity.class, rescueBox, Entity::isAlive)) {
            int bx = living.getBlockX();
            int bz = living.getBlockZ();
            int startY = living.getBlockY();

            feetPos.set(bx, startY, bz);
            headPos.set(bx, startY + 1, bz);

            boolean trapped = isBlockingEntity(world, feetPos) || isBlockingEntity(world, headPos);
            if (!trapped) {
                continue;
            }

            for (int safeY = startY + 1; safeY <= maxSearchY; safeY++) {
                feetPos.set(bx, safeY, bz);
                headPos.set(bx, safeY + 1, bz);
                if (!isBlockingEntity(world, feetPos) && !isBlockingEntity(world, headPos)) {
                    final double targetY = safeY;
                    living.setVelocity(living.getVelocity().x, 0, living.getVelocity().z);
                    living.velocityModified = true;
                    AntiTeleportEffect.runWithBypass(() -> living.teleport(
                            world,
                            living.getX(),
                            targetY,
                            living.getZ(),
                            Collections.emptySet(),
                            living.getYaw(),
                            living.getPitch(),
                            false
                    ));
                    break;
                }
            }
        }
    }

    private static boolean isBlockingEntity(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.shouldSuffocate(world, pos) || !state.getCollisionShape(world, pos).isEmpty();
    }

    /**
     * Removes all {@link ModBlocks#DOMAIN_FLOOR} and {@link ModBlocks#DOMAIN_FLOOR_VOID} blocks
     * within the horizontal disk matching {@link #createDomainFloor}.
     *
     * @return the number of domain floor blocks cleared
     */
    public static int clearDomainFloorDisk(World world, int centerX, int floorY, int centerZ, double radius) {
        double blockRadiusSq = (radius + 0.5) * (radius + 0.5);
        int loopRadius = (int) Math.ceil(radius + 1);

        var airState = Blocks.AIR.getDefaultState();
        BlockPos.Mutable floorPos = new BlockPos.Mutable();
        int clearedCount = 0;

        for (int x = -loopRadius; x <= loopRadius; x++) {
            for (int z = -loopRadius; z <= loopRadius; z++) {
                double distanceSq = (x * x) + (z * z);

                if (distanceSq <= blockRadiusSq) {
                    floorPos.set(centerX + x, floorY, centerZ + z);

                    // Remove if it's either standard domain floor or void domain floor
                    var state = world.getBlockState(floorPos);
                    if (state.isOf(ModBlocks.DOMAIN_FLOOR) || state.isOf(ModBlocks.DOMAIN_FLOOR_VOID)) {
                        world.setBlockState(floorPos, airState, DOMAIN_RESTORE_FLAGS);
                        clearedCount++;
                    }
                }
            }
        }
        return clearedCount;
    }

    public PlayerAnimationPayload getDomainCastAnimation(LivingEntity caster, Identifier castAnimation) {
        return new PlayerAnimationPayload(
                caster.getUuid(),
                castAnimation
        );
    }

}
