package com.yuno.yunosbosses.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.yuno.yunosbosses.YunosBosses;
import com.yuno.yunosbosses.entity.other.DomainShrineEntity;
import com.yuno.yunosbosses.entity.other.DomainTcmpEyeEntity;
import com.yuno.yunosbosses.spell.implementation.misc.DomainExpansion;
import net.minecraft.block.BlockState;
import net.minecraft.datafixer.DataFixTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Uuids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

/**
 * Per-dimension PersistentState tracking active Domain Expansion floors and any non-air blocks
 * replaced during domain creation (floor disk, safety bubbles, and cleared TCMP interiors).
 *
 * <p>During normal gameplay and graceful server shutdown, {@link DomainExpansion#removeDomainFloor}
 * restores the saved blocks and removes each record as soon as the domain ends. If the server
 * crashes abruptly (e.g. kill -9 / power loss) mid-domain, the persisted records remain on disk
 * and are restored in LIFO order on the next {@code SERVER_STARTED} event so neither unbreakable
 * domain floor blocks nor missing terrain remain permanently in the world.
 */
public class DomainFloorPersistentState extends PersistentState {

    public static final String STATE_ID = "yunosbosses_domain_floors";

    public record DomainFloorRecord(
            UUID id,
            int centerX,
            int floorY,
            int centerZ,
            double radius,
            List<BlockState> palette,
            long[] positions,
            int[] paletteIndices
    ) {
        private static final Codec<long[]> LONG_ARRAY_CODEC = Codec.LONG_STREAM.xmap(LongStream::toArray, LongStream::of);
        private static final Codec<int[]> INT_ARRAY_CODEC = Codec.INT_STREAM.xmap(IntStream::toArray, IntStream::of);

        public static final Codec<DomainFloorRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Uuids.INT_STREAM_CODEC.fieldOf("id").forGetter(DomainFloorRecord::id),
                Codec.INT.fieldOf("center_x").forGetter(DomainFloorRecord::centerX),
                Codec.INT.fieldOf("floor_y").forGetter(DomainFloorRecord::floorY),
                Codec.INT.fieldOf("center_z").forGetter(DomainFloorRecord::centerZ),
                Codec.DOUBLE.fieldOf("radius").forGetter(DomainFloorRecord::radius),
                BlockState.CODEC.listOf().optionalFieldOf("saved_palette", List.of()).forGetter(DomainFloorRecord::palette),
                LONG_ARRAY_CODEC.optionalFieldOf("saved_positions", new long[0]).forGetter(DomainFloorRecord::positions),
                INT_ARRAY_CODEC.optionalFieldOf("saved_indices", new int[0]).forGetter(DomainFloorRecord::paletteIndices)
        ).apply(instance, DomainFloorRecord::new));

        /**
         * Packs a map of {@code BlockPos.asLong() -> BlockState} into a palette-compressed,
         * bottom-up (ascending Y) record.
         */
        public static DomainFloorRecord create(
                UUID id,
                int centerX,
                int floorY,
                int centerZ,
                double radius,
                Map<Long, BlockState> savedBlocks
        ) {
            if (savedBlocks == null || savedBlocks.isEmpty()) {
                return new DomainFloorRecord(id, centerX, floorY, centerZ, radius, List.of(), new long[0], new int[0]);
            }

            List<Map.Entry<Long, BlockState>> entries = new ArrayList<>(savedBlocks.entrySet());
            entries.sort(Comparator.comparingInt(e -> BlockPos.unpackLongY(e.getKey())));

            List<BlockState> palette = new ArrayList<>();
            Map<BlockState, Integer> paletteLookup = new HashMap<>();
            long[] positions = new long[entries.size()];
            int[] indices = new int[entries.size()];

            for (int i = 0; i < entries.size(); i++) {
                Map.Entry<Long, BlockState> entry = entries.get(i);
                BlockState state = entry.getValue();
                Integer paletteIdx = paletteLookup.get(state);
                if (paletteIdx == null) {
                    paletteIdx = palette.size();
                    palette.add(state);
                    paletteLookup.put(state, paletteIdx);
                }
                positions[i] = entry.getKey();
                indices[i] = paletteIdx;
            }

            return new DomainFloorRecord(id, centerX, floorY, centerZ, radius, List.copyOf(palette), positions, indices);
        }

        public boolean isOnFloorDisk(int x, int y, int z) {
            if (y != floorY) {
                return false;
            }
            double dx = x - centerX;
            double dz = z - centerZ;
            double blockRadiusSq = (radius + 0.5) * (radius + 0.5);
            return (dx * dx) + (dz * dz) <= blockRadiusSq;
        }

        public int savedBlockCount() {
            if (positions == null || paletteIndices == null || palette == null || palette.isEmpty()) {
                return 0;
            }
            return Math.min(positions.length, paletteIndices.length);
        }

        public BlockState savedStateAt(int index) {
            int paletteIdx = paletteIndices[index];
            if (paletteIdx < 0 || paletteIdx >= palette.size()) {
                return null;
            }
            return palette.get(paletteIdx);
        }

        /**
         * Returns a new record with any non-conflicting entries from {@code incomingBlocks}
         * merged into this record's saved block snapshot (preserving existing entries first).
         */
        public DomainFloorRecord withMergedBlocks(Map<Long, BlockState> incomingBlocks) {
            if (incomingBlocks == null || incomingBlocks.isEmpty()) {
                return this;
            }

            int existingCount = savedBlockCount();
            Map<Long, BlockState> merged = new HashMap<>(existingCount + incomingBlocks.size());
            for (int i = 0; i < existingCount; i++) {
                BlockState state = savedStateAt(i);
                if (state != null) {
                    merged.put(positions[i], state);
                }
            }
            for (Map.Entry<Long, BlockState> entry : incomingBlocks.entrySet()) {
                merged.putIfAbsent(entry.getKey(), entry.getValue());
            }

            return create(id, centerX, floorY, centerZ, radius, merged);
        }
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
     * Records a newly created domain floor without saved block overrides.
     */
    public static UUID recordFloor(ServerWorld world, int centerX, int floorY, int centerZ, double radius) {
        return recordFloor(world, centerX, floorY, centerZ, radius, Map.of());
    }

    /**
     * Records a newly created domain floor and its replaced blocks, and schedules an asynchronous
     * disk flush so the entry is persisted even if a hard crash occurs before the next autosave.
     */
    public static UUID recordFloor(
            ServerWorld world,
            int centerX,
            int floorY,
            int centerZ,
            double radius,
            Map<Long, BlockState> savedBlocks
    ) {
        DomainFloorPersistentState state = getOrCreate(world);
        UUID recordId = UUID.randomUUID();
        state.records.add(DomainFloorRecord.create(recordId, centerX, floorY, centerZ, radius, savedBlocks));
        state.markDirty();
        world.getPersistentStateManager().startSaving();
        return recordId;
    }

    /**
     * Returns an immutable snapshot of all currently tracked active domain floor records in the world.
     */
    public static List<DomainFloorRecord> getActiveRecords(ServerWorld world) {
        DomainFloorPersistentState state = getIfPresent(world);
        if (state == null || state.records.isEmpty()) {
            return List.of();
        }
        return List.copyOf(state.records);
    }

    /**
     * Merges handed-off saved blocks from an ending domain into an overlapping still-active domain
     * record so the original terrain is restored once the overlapping domain finishes.
     */
    public static void mergeHandoffBlocks(
            ServerWorld world,
            UUID targetRecordId,
            Map<Long, BlockState> handoffBlocks,
            boolean flushAsync
    ) {
        if (world == null || targetRecordId == null || handoffBlocks == null || handoffBlocks.isEmpty()) {
            return;
        }
        DomainFloorPersistentState state = getIfPresent(world);
        if (state == null || state.records.isEmpty()) {
            return;
        }

        for (int i = 0; i < state.records.size(); i++) {
            DomainFloorRecord record = state.records.get(i);
            if (targetRecordId.equals(record.id())) {
                state.records.set(i, record.withMergedBlocks(handoffBlocks));
                state.markDirty();
                if (flushAsync) {
                    world.getPersistentStateManager().startSaving();
                }
                return;
            }
        }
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
     * Cleans up and restores any orphaned domain floors recorded in the specified dimension.
     * Any record still present on startup means the previous server session ended uncleanly mid-domain.
     * Records are undone in reverse (LIFO) order so overlapping domains restore the original terrain.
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

        int totalBlocksRestoredOrCleared = 0;
        int totalEntitiesRemoved = 0;

        for (int i = orphaned.size() - 1; i >= 0; i--) {
            DomainFloorRecord record = orphaned.get(i);
            totalBlocksRestoredOrCleared += DomainExpansion.restoreAndClearDomainBlocks(
                    world,
                    record,
                    record.centerX(),
                    record.floorY(),
                    record.centerZ(),
                    record.radius(),
                    List.of(),
                    false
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
                "Cleaned up {} orphaned domain floor(s) ({} block(s) restored/cleared, {} domain entity/entities) in {} after unclean shutdown.",
                orphaned.size(),
                totalBlocksRestoredOrCleared,
                totalEntitiesRemoved,
                world.getRegistryKey().getValue()
        );
    }
}
