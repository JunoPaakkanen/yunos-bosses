package com.yuno.yunosbosses.world;

import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.util.math.BlockPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

public class DomainFloorRecordTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
    }

    @Test
    void createDeduplicatesPaletteAndSortsBottomUp() {
        Map<Long, BlockState> saved = new HashMap<>();
        long highPos = BlockPos.asLong(10, 80, 20);
        long midPos = BlockPos.asLong(11, 65, 20);
        long lowPos = BlockPos.asLong(10, 63, 20);

        saved.put(highPos, Blocks.STONE.getDefaultState());
        saved.put(midPos, Blocks.GRASS_BLOCK.getDefaultState());
        saved.put(lowPos, Blocks.STONE.getDefaultState());

        DomainFloorPersistentState.DomainFloorRecord record = DomainFloorPersistentState.DomainFloorRecord.create(
                UUID.randomUUID(), 10, 63, 20, 20.0, saved
        );

        assertEquals(3, record.savedBlockCount());
        assertEquals(2, record.palette().size(), "Duplicate BlockStates should share a single palette entry");

        // Verify strictly ascending Y order (bottom-up restoration)
        assertEquals(63, BlockPos.unpackLongY(record.positions()[0]));
        assertEquals(65, BlockPos.unpackLongY(record.positions()[1]));
        assertEquals(80, BlockPos.unpackLongY(record.positions()[2]));

        assertEquals(Blocks.STONE.getDefaultState(), record.savedStateAt(0));
        assertEquals(Blocks.GRASS_BLOCK.getDefaultState(), record.savedStateAt(1));
        assertEquals(Blocks.STONE.getDefaultState(), record.savedStateAt(2));
    }

    @Test
    void withMergedBlocksPreservesExistingEntriesAndMergesHandoffs() {
        long sharedPos = BlockPos.asLong(0, 63, 0);
        long newPos = BlockPos.asLong(1, 63, 0);

        DomainFloorPersistentState.DomainFloorRecord base = DomainFloorPersistentState.DomainFloorRecord.create(
                UUID.randomUUID(), 0, 63, 0, 10.0,
                Map.of(sharedPos, Blocks.DIRT.getDefaultState())
        );

        DomainFloorPersistentState.DomainFloorRecord merged = base.withMergedBlocks(Map.of(
                sharedPos, Blocks.OAK_PLANKS.getDefaultState(), // Must NOT overwrite existing entry
                newPos, Blocks.COBBLESTONE.getDefaultState()
        ));

        assertEquals(2, merged.savedBlockCount());
        Map<Long, BlockState> unpacked = new HashMap<>();
        for (int i = 0; i < merged.savedBlockCount(); i++) {
            unpacked.put(merged.positions()[i], merged.savedStateAt(i));
        }

        assertEquals(Blocks.DIRT.getDefaultState(), unpacked.get(sharedPos));
        assertEquals(Blocks.COBBLESTONE.getDefaultState(), unpacked.get(newPos));
    }

    @Test
    void isOnFloorDiskMatchesHeightAndRadius() {
        DomainFloorPersistentState.DomainFloorRecord record = DomainFloorPersistentState.DomainFloorRecord.create(
                UUID.randomUUID(), 100, 64, -50, 10.0, Map.of()
        );

        assertTrue(record.isOnFloorDisk(100, 64, -50));
        assertTrue(record.isOnFloorDisk(110, 64, -50));
        assertFalse(record.isOnFloorDisk(100, 65, -50), "Different Y level must not match floor disk");
        assertFalse(record.isOnFloorDisk(111, 64, -50), "Outside (radius + 0.5) must not match floor disk");
    }

    @Test
    void codecRoundTripsSavedBlocksAndSupportsLegacyRecords() {
        UUID id = UUID.randomUUID();
        long posA = BlockPos.asLong(-4, 62, 12);
        long posB = BlockPos.asLong(-4, 63, 12);

        DomainFloorPersistentState.DomainFloorRecord original = DomainFloorPersistentState.DomainFloorRecord.create(
                id, -4, 62, 12, 18.0,
                Map.of(
                        posA, Blocks.DEEPSLATE.getDefaultState(),
                        posB, Blocks.WATER.getDefaultState()
                )
        );

        NbtElement encoded = DomainFloorPersistentState.DomainFloorRecord.CODEC
                .encodeStart(NbtOps.INSTANCE, original)
                .getOrThrow();

        DomainFloorPersistentState.DomainFloorRecord decoded = DomainFloorPersistentState.DomainFloorRecord.CODEC
                .parse(NbtOps.INSTANCE, encoded)
                .getOrThrow();

        assertEquals(original.id(), decoded.id());
        assertEquals(original.centerX(), decoded.centerX());
        assertEquals(original.floorY(), decoded.floorY());
        assertEquals(original.centerZ(), decoded.centerZ());
        assertEquals(original.radius(), decoded.radius());
        assertEquals(2, decoded.savedBlockCount());
        assertEquals(Blocks.DEEPSLATE.getDefaultState(), decoded.savedStateAt(0));
        assertEquals(Blocks.WATER.getDefaultState(), decoded.savedStateAt(1));

        // Legacy record without saved_* fields should still deserialize cleanly with 0 saved blocks
        NbtCompound legacy = (NbtCompound) encoded.copy();
        legacy.remove("saved_palette");
        legacy.remove("saved_positions");
        legacy.remove("saved_indices");

        DomainFloorPersistentState.DomainFloorRecord legacyDecoded = DomainFloorPersistentState.DomainFloorRecord.CODEC
                .parse(NbtOps.INSTANCE, legacy)
                .getOrThrow();
        assertEquals(0, legacyDecoded.savedBlockCount());
        assertEquals(List.of(), legacyDecoded.palette());
    }
}
