package cn.kycraft.kuayue.update;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.UnlockState;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.update.alias.LegacyIdMappings;
import cn.kycraft.kuayue.update.alias.LegacyIdMappings.IdMapping;
import cn.kycraft.kuayue.update.alias.LegacyIdMappings.RegistryKind;
import cn.kycraft.kuayue.update.legacy.LegacyTechTreePlayerData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData;
import cn.kycraft.kuayue.update.tds.TrainAdditionalDataToTdsUpgrader;
import cn.kycraft.kuayue.update.techtree.TechTreePlayerDataUpgrader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Automated disk-level end-to-end tests for KuaYue 1.0 -> 2.0 data migration and ID alias integrity.
 */
class DataMigrationAutomationTest {

    @BeforeAll
    static void init() {
        AllConductorTypes.init();
    }

    @Test
    void idMappingTableIsConsistentAndAcyclic() {
        assertFalse(LegacyIdMappings.ALL_MAPPINGS.isEmpty());

        for (RegistryKind kind : RegistryKind.values()) {
            Set<ResourceLocation> legacyIds = new HashSet<>();
            Map<ResourceLocation, ResourceLocation> map = new HashMap<>();
            for (IdMapping entry : LegacyIdMappings.mappingsFor(kind)) {
                assertNotEquals(entry.legacyId(), entry.targetId(),
                        "Self-alias detected: " + entry.legacyId());
                assertTrue(legacyIds.add(entry.legacyId()),
                        "Duplicate legacy ID in " + kind + ": " + entry.legacyId());
                map.put(entry.legacyId(), entry.targetId());
            }
            // Ensure no chained or cyclic aliases (target must not also be a legacy key)
            for (IdMapping entry : LegacyIdMappings.mappingsFor(kind)) {
                assertFalse(map.containsKey(entry.targetId()),
                        "Chained/cyclic alias detected in " + kind + ": "
                                + entry.legacyId() + " -> " + entry.targetId());
            }
        }

        // Verify key documented mappings
        assertEquals(
                ResourceLocation.parse("kuayue:editable_panel"),
                LegacyIdMappings.resolveBlockEntityId(ResourceLocation.parse("kuayue:editable_panel_entity"))
        );
        assertEquals(
                ResourceLocation.parse("kuayue:company_panel"),
                LegacyIdMappings.resolveBlockEntityId(ResourceLocation.parse("kuayue:company_train_block_entity"))
        );
    }

    @Test
    void endToEndCompressedLegacyDatFilesUpgradeAndPersistHistory(@TempDir Path worldDir) throws IOException {
        Path dataDir = worldDir.resolve("data");
        Files.createDirectories(dataDir);

        UUID trainId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();

        // 1. Write real compressed 1.0 train_extension_store.dat
        CompoundTag trainStoreFile = new CompoundTag();
        CompoundTag trainStoreData = new CompoundTag();
        CompoundTag trainEntry = new CompoundTag();
        trainEntry.putUUID("trainId", trainId);
        CompoundTag carriage0 = new CompoundTag();
        carriage0.putInt("blockCount", 32);
        carriage0.putInt("bogeyCount", 2);
        trainEntry.put("conductor0", carriage0);
        trainStoreData.put("data0", trainEntry);
        trainStoreFile.put("data", trainStoreData);

        Path trainFile = dataDir.resolve(LegacyTrainExtensionData.LEGACY_SAVED_DATA_KEY + ".dat");
        NbtIo.writeCompressed(trainStoreFile, trainFile);

        // 2. Write real compressed 1.0 tech_tree_data.dat
        CompoundTag techFile = new CompoundTag();
        CompoundTag techData = new CompoundTag();
        CompoundTag playerWrapper = new CompoundTag();
        playerWrapper.putUUID("id", playerId);
        CompoundTag playerPayload = new CompoundTag();
        ListTag nodes = new ListTag();
        nodes.add(StringTag.valueOf("kuayue:carriage.25b"));
        playerPayload.put("nodes", nodes);
        playerWrapper.put("data", playerPayload);
        techData.put(playerId.toString(), playerWrapper);
        techFile.put("data", techData);

        Path techPath = dataDir.resolve(LegacyTechTreePlayerData.LEGACY_SAVED_DATA_KEY + ".dat");
        NbtIo.writeCompressed(techFile, techPath);

        // 3. Read back from disk and run upgraders
        CompoundTag readTrainFile = NbtIo.readCompressed(trainFile, NbtAccounter.unlimitedHeap());
        LegacyTrainExtensionData parsedTrain = LegacyTrainExtensionData.fromTag(readTrainFile.getCompound("data"));
        assertNotNull(parsedTrain.trains().get(trainId));

        TrainAdditionalDataToTdsUpgrader trainUpgrader = new TrainAdditionalDataToTdsUpgrader();
        CouplingDeviceSystem coupling = new CouplingDeviceSystem(null);
        assertTrue(trainUpgrader.applyToSystemSafely(
                parsedTrain.trains().get(trainId), coupling, null, 1, Set.of(trainId)
        ));
        assertEquals(1, coupling.getCarriages().size());
        assertEquals(32, coupling.getCarriages().get(0).blockCount);

        CompoundTag readTechFile = NbtIo.readCompressed(techPath, NbtAccounter.unlimitedHeap());
        LegacyTechTreePlayerData parsedTech = LegacyTechTreePlayerData.fromTag(readTechFile.getCompound("data"));
        UnlockState upgradedTech = new TechTreePlayerDataUpgrader().upgrade(parsedTech.getPlayer(playerId));
        assertTrue(upgradedTech.hasUnlocked(new NodeLocation("kuayue", "carriage", "25b")));

        // 4. Persist UpdateHistorySavedData to disk and verify idempotency across reload
        UpdateHistorySavedData history = new UpdateHistorySavedData();
        assertFalse(history.isCompleted(TrainAdditionalDataToTdsUpgrader.ID));
        history.markCompleted(TrainAdditionalDataToTdsUpgrader.ID, 1);
        history.markCompleted(TechTreePlayerDataUpgrader.ID + ":" + playerId, 1);

        CompoundTag historyTag = new CompoundTag();
        history.save(historyTag, null);
        Path historyFile = dataDir.resolve(UpdateHistorySavedData.DATA_NAME + ".dat");
        NbtIo.writeCompressed(historyTag, historyFile);

        CompoundTag reloadedHistoryTag = NbtIo.readCompressed(historyFile, NbtAccounter.unlimitedHeap());
        UpdateHistorySavedData reloadedHistory = UpdateHistorySavedData.load(reloadedHistoryTag, null);
        assertTrue(reloadedHistory.isCompleted(TrainAdditionalDataToTdsUpgrader.ID));
        assertTrue(reloadedHistory.isCompleted(TechTreePlayerDataUpgrader.ID + ":" + playerId));
        assertEquals(1, reloadedHistory.getCompleted().get(TrainAdditionalDataToTdsUpgrader.ID).migratedCount());
    }

    @Test
    void gameTestEmptyStructureNbtIsReadableAndValid() throws IOException {
        try (var stream = getClass().getClassLoader().getResourceAsStream("data/kuayue/structure/empty.nbt")) {
            assertNotNull(stream, "Missing data/kuayue/structure/empty.nbt on classpath");
            CompoundTag structure = NbtIo.readCompressed(stream, NbtAccounter.unlimitedHeap());
            assertTrue(structure.contains("size"));
            assertTrue(structure.contains("palette"));
            assertTrue(structure.contains("blocks"));
            assertEquals(3955, structure.getInt("DataVersion"));
        }
    }
}
