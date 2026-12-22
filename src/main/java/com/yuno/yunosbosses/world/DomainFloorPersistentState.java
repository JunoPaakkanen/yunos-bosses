package com.yuno.yunosbosses.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.yuno.yunosbosses.YunosBosses;
import com.yuno.yunosbosses.entity.other.DomainShrineEntity;
import com.yuno.yunosbosses.entity.other.DomainTcmpEyeEntity;
import com.yuno.yunosbosses.spell.implementation.misc.DomainExpansion;
import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.Box;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Per-dimension PersistentState tracking active Domain Expansion floors.
 *
 * <p>During normal gameplay and graceful server shutdown, {@link DomainExpansion#removeDomainFloor}
 * removes each record as soon as the domain ends. If the server crashes abruptly (e.g. kill -9 /
 * power loss) mid-domain, the persisted records remain on disk and are swept on the next
 * {@code SERVER_STARTED} event so unbreakable domain floor blocks never remain permanently in the world.
 */
public class DomainFloorPersistentState extends PersistentState {

    public static final String STATE_ID = "yunosbosses_domain_floors";

    public record DomainFloorRecord(UUID id, int centerX, int floorY, int centerZ, double radius) {
        public static final Codec<DomainFloorRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Uuids.INT_STREAM_CODEC.fieldOf("id").forGetter(DomainFloorRecord::id),
                Codec.INT.fieldOf("center_x").forGetter(DomainFloorRecord::centerX),
                Codec.INT.fieldOf("floor_y").forGetter(DomainFloorRecord::floorY),
                Codec.INT.fieldOf("center_z").forGetter(DomainFloorRecord::centerZ),
                Codec.DOUBLE.fieldOf("radius").forGetter(DomainFloorRecord::radius)
        ).apply(instance, DomainFloorRecord::new));
    }

    public static final Codec<DomainFloorPersistentState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            DomainFloorRecord.CODEC.listOf()
                    .optionalFieldOf("yunosbosses_domain_floors", List.of())
                    .forGetter(state -> List.copyOf(state.records))
    ).apply(instance, DomainFloorPersistentState::new));

    public static final PersistentStateType<DomainFloorPersistentState> TYPE = new PersistentStateType<>(
            STATE_ID,
            DomainFloorPersistentState::new,
            CODEC,
            DataFixTypes.LEVEL
    );

    private final List<DomainFloorRecord> records;

    public DomainFloorPersistentState() {
        this.records = new ArrayList<>();
    }

    private DomainFloorPersistentState(List<DomainFloorRecord> records) {
        this.records = new ArrayList<>(records);
    }

    public static DomainFloorPersistentState getOrCreate(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(TYPE);
    }

    public static DomainFloorPersistentState getIfPresent(ServerWorld world) {
        return world.getPersistentStateManager().get(TYPE);
    }

    /**
     * Records a newly created domain floor and schedules an asynchronous disk flush
     * so the entry is persisted even if a hard crash occurs before the next autosave.
     */
    public static UUID recordFloor(ServerWorld world, int centerX, int floorY, int centerZ, double radius) {
        DomainFloorPersistentState state = getOrCreate(world);
        UUID recordId = UUID.randomUUID();
        state.records.add(new DomainFloorRecord(recordId, centerX, floorY, centerZ, radius));
        state.markDirty();
        world.getPersistentStateManager().startSaving();
        return recordId;
    }

    /**
     * Removes a tracked domain floor record when a domain ends cleanly.
     *
     * @param flushAsync if {@code true}, schedules an asynchronous save immediately;
     *                   pass {@code false} during {@code SERVER_STOPPING} where Minecraft saves immediately after.
     * @return the removed record, or {@code null} if no matching record was present.
     */
    public static DomainFloorRecord removeRecord(
            ServerWorld world,
            UUID id,
            int fallbackCenterX,
            int fallbackFloorY,
            int fallbackCenterZ,
            double fallbackRadius,
            boolean flushAsync
    ) {
        DomainFloorPersistentState state = getIfPresent(world);
        if (state == null || state.records.isEmpty()) {
            return null;
        }

        DomainFloorRecord removed = null;
        for (Iterator<DomainFloorRecord> it = state.records.iterator(); it.hasNext(); ) {
            DomainFloorRecord record = it.next();
            boolean idMatch = id != null && id.equals(record.id());
            boolean fallbackMatch = id == null
                    && record.centerX() == fallbackCenterX
                    && record.floorY() == fallbackFloorY
                    && record.centerZ() == fallbackCenterZ
                    && Math.abs(record.radius() - fallbackRadius) < 0.01;
            if (idMatch || fallbackMatch) {
                removed = record;
                it.remove();
                break;
            }
        }

        if (removed != null) {
            state.markDirty();
            if (flushAsync) {
                world.getPersistentStateManager().startSaving();
            }
        }
        return removed;
    }

    /**
     * Cleans up any orphaned domain floors across all loaded dimensions on server startup.
     */
    public static void cleanupOrphanedFloors(MinecraftServer server) {
        if (server == null) return;
        for (ServerWorld world : server.getWorlds()) {
            cleanupOrphanedFloors(world);
        }
    }

    /**
     * Cleans up any orphaned domain floors recorded in the specified dimension.
     * Any record still present on startup means the previous server session ended uncleanly mid-domain.
     */
    public static void cleanupOrphanedFloors(ServerWorld world) {
        if (world == null) return;
        DomainFloorPersistentState state = getIfPresent(world);
        if (state == null || state.records.isEmpty()) {
            return;
        }

        List<DomainFloorRecord> orphaned = new ArrayList<>(state.records);
        state.records.clear();
        state.markDirty();

        int totalBlocksRemoved = 0;
        int totalEntitiesRemoved = 0;

        for (DomainFloorRecord record : orphaned) {
            totalBlocksRemoved += DomainExpansion.clearDomainFloorDisk(
                    world,
                    record.centerX(),
                    record.floorY(),
                    record.centerZ(),
                    record.radius()
            );

            // Also discard any orphaned centerpiece domain entities already loaded in that area
            Box searchBox = new Box(
                    record.centerX(), record.floorY(), record.centerZ(),
                    record.centerX() + 1.0, record.floorY() + 1.0, record.centerZ() + 1.0
            ).expand(record.radius() + 10.0);

            for (DomainShrineEntity shrine : world.getEntitiesByClass(DomainShrineEntity.class, searchBox, e -> true)) {
                shrine.discard();
                totalEntitiesRemoved++;
            }
            for (DomainTcmpEyeEntity eye : world.getEntitiesByClass(DomainTcmpEyeEntity.class, searchBox, e -> true)) {
                eye.discard();
                totalEntitiesRemoved++;
            }
        }

        world.getPersistentStateManager().startSaving();

        YunosBosses.LOGGER.info(
                "Cleaned up {} orphaned domain floor(s) ({} block(s), {} domain entity/entities) in {} after unclean shutdown.",
                orphaned.size(),
                totalBlocksRemoved,
                totalEntitiesRemoved,
                world.getRegistryKey().getValue()
        );
    }
}
