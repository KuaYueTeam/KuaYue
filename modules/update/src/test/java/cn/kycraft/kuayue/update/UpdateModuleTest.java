package cn.kycraft.kuayue.update;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.UnlockState;
import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.parts.core.panel.signage.PanelSignage;
import cn.kycraft.kuayue.signage.data.CarriageTypeSignData;
import cn.kycraft.kuayue.signage.data.LaqueredBoardData;
import cn.kycraft.kuayue.spi.signage.SignageDocument;
import cn.kycraft.kuayue.spi.signage.SignageTypes;
import cn.kycraft.kuayue.update.blueprint.BlueprintItemStackUpgrader;
import cn.kycraft.kuayue.update.blueprint.BlueprintTableUpgrader;
import cn.kycraft.kuayue.update.legacy.LegacyBogeyAdditionalData;
import cn.kycraft.kuayue.update.legacy.LegacyTechTreePlayerData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyTrainAdditionalData;
import cn.kycraft.kuayue.update.parts.TrainPartBlockEntityUpgrader;
import cn.kycraft.kuayue.update.signage.EditablePanelToSignageUpgrader;
import cn.kycraft.kuayue.update.tds.BogeyAdditionalDataToTdsUpgrader;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem;
import cn.kycraft.kuayue.update.tds.TrainAdditionalDataToTdsUpgrader;
import cn.kycraft.kuayue.update.techtree.TechTreePlayerDataUpgrader;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateModuleTest {

    @BeforeAll
    static void initRegistries() {
        AllConductorTypes.init();
    }

    @Test
    void upgradesLegacyTrainAdditionalDataToCouplingTds() {
        UUID trainId = UUID.randomUUID();
        CompoundTag legacyStore = buildLegacyTrainExtensionStore(trainId);

        LegacyTrainExtensionData parsed = LegacyTrainExtensionData.fromTag(legacyStore);
        assertEquals(1, parsed.trains().size());
        assertEquals(1, parsed.cooldowns().size());

        LegacyTrainAdditionalData legacyTrain = parsed.trains().get(trainId);
        assertNotNull(legacyTrain);
        assertEquals(2, legacyTrain.carriages().size());

        TrainAdditionalDataToTdsUpgrader upgrader = new TrainAdditionalDataToTdsUpgrader();
        CompoundTag tdsSystemTag = upgrader.upgrade(legacyTrain);

        assertEquals(CouplingDeviceSystem.ID.toString(), tdsSystemTag.getString(TrainDeviceManager.TAG_SYSTEM_TYPE));
        assertEquals(TrainDeviceSystem.CURRENT_SCHEMA_VERSION, tdsSystemTag.getInt("SchemaVersion"));
        assertTrue(tdsSystemTag.contains("Data"));

        CouplingDeviceSystem couplingSystem = new CouplingDeviceSystem(null);
        upgrader.applyToSystem(legacyTrain, couplingSystem, null);

        assertEquals(2, couplingSystem.getCarriages().size());
        CarriageAdditionalData c0 = couplingSystem.getCarriages().get(0);
        CarriageAdditionalData c1 = couplingSystem.getCarriages().get(1);

        assertEquals(48, c0.blockCount);
        assertEquals(2, c0.bogeyCount);
        assertEquals(new BlockPos(0, 0, 12), c0.secondBogeyPos);
        assertFalse(c0.extremitiesInitialized);
        assertEquals(0.0f, c0.heightOffset);

        Conductable c0Tail = c0.getSecondConductor();
        Conductable c1Head = c1.getFirstConductor();
        assertNotNull(c0Tail);
        assertNotNull(c1Head);
        assertSame(c1Head, c0Tail.connected());
        assertSame(c0Tail, c1Head.connected());
        assertEquals(
                new ConductorLocation(trainId, 0, false),
                c0Tail.getLoc()
        );
    }

    @Test
    void upgradesLegacyBogeyAdditionalDataFromNbtAndJsonToTds() {
        ResourceLocation styleId = ResourceLocation.fromNamespaceAndPath("kuayue", "pk209p");
        ResourceLocation sizeId = ResourceLocation.fromNamespaceAndPath("create", "small");

        // 1. Legacy NBT form
        CompoundTag legacyNbt = new CompoundTag();
        legacyNbt.putString("style", styleId.toString());
        legacyNbt.putString("size", sizeId.toString());
        legacyNbt.putInt("axle_count", 2);
        legacyNbt.putFloat("max_weight_per_axle", 18.5f);

        LegacyBogeyAdditionalData fromNbt = LegacyBogeyAdditionalData.fromTag(legacyNbt);
        assertNotNull(fromNbt);
        assertEquals(37.0f, fromNbt.maxWeight(), 0.001f);

        // Reload-to-empty with forceRefresh=true must clear previously bound entries.
        var manager = UpdateManager.getInstance();
        var key = new BogeyWeightDeviceSystem.BogeyKey(styleId, sizeId);
        var target = new BogeyWeightDeviceSystem(null);
        new BogeyAdditionalDataToTdsUpgrader().applyToSystem(List.of(fromNbt), target);
        assertFalse(target.getEntries().isEmpty());
        assertFalse(manager.bindBogeyKeysToSystem(List.of(key), target, false));
        assertFalse(target.getEntries().isEmpty(), "non-refresh must keep existing entries");
        assertFalse(manager.bindBogeyKeysToSystem(List.of(key), target, true));
        assertTrue(target.getEntries().isEmpty(), "forceRefresh with empty reload definitions must clear stale weights");

        // 2. Legacy bogey_extension/*.json form
        String json = """
                {
                  "kuayue:pk209p": {
                    "create:small": {
                      "axle_count": 2,
                      "max_weight_per_axle": 18.5
                    }
                  },
                  "kuayue:df11g": {
                    "create:large": {
                      "axle_count": 3,
                      "max_weight_per_axle": 23.0
                    }
                  }
                }
                """;
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        List<LegacyBogeyAdditionalData> fromJson = LegacyBogeyAdditionalData.fromExtensionJson(root);
        assertEquals(2, fromJson.size());

        BogeyAdditionalDataToTdsUpgrader upgrader = new BogeyAdditionalDataToTdsUpgrader();
        CompoundTag tdsSystemTag = upgrader.upgrade(fromJson);

        assertEquals(BogeyWeightDeviceSystem.ID.toString(), tdsSystemTag.getString(TrainDeviceManager.TAG_SYSTEM_TYPE));
        assertEquals(TrainDeviceSystem.CURRENT_SCHEMA_VERSION, tdsSystemTag.getInt("SchemaVersion"));

        BogeyWeightDeviceSystem bogeySystem = new BogeyWeightDeviceSystem(null);
        bogeySystem.read(tdsSystemTag);

        assertEquals(2, bogeySystem.getEntries().size());
        BogeyWeightDeviceSystem.BogeyWeightEntry pk209p = bogeySystem.getEntry(styleId, sizeId);
        assertNotNull(pk209p);
        assertEquals(2, pk209p.axleCount());
        assertEquals(18.5f, pk209p.maxWeightPerAxle(), 0.001f);
        assertEquals(37.0f + 69.0f, bogeySystem.totalMaxWeight(), 0.001f);

        // Verify TDS write/read round-trip
        CompoundTag roundTrip = new CompoundTag();
        bogeySystem.write(roundTrip);
        BogeyWeightDeviceSystem reloaded = new BogeyWeightDeviceSystem(null);
        reloaded.read(roundTrip);
        assertEquals(bogeySystem.getEntries(), reloaded.getEntries());
    }

    @Test
    void upgradesLegacyTechTreePlayerDataToUnlockState() {
        UUID playerId = UUID.randomUUID();
        CompoundTag legacyStore = new CompoundTag();
        CompoundTag playerEntry = new CompoundTag();
        playerEntry.putUUID("id", playerId);

        CompoundTag data = new CompoundTag();
        ListTag nodes = new ListTag();
        nodes.add(StringTag.valueOf("kuayue:carriage.25b"));
        nodes.add(StringTag.valueOf("invalid_node_without_colon"));
        data.put("nodes", nodes);

        ListTag unlockGroups = new ListTag();
        unlockGroups.add(StringTag.valueOf("kuayue:carriage"));
        data.put("unlock_groups", unlockGroups);

        ListTag visibleGroups = new ListTag();
        visibleGroups.add(StringTag.valueOf("kuayue:locomotive"));
        data.put("visible_groups", visibleGroups);

        ListTag visibleNodes = new ListTag();
        visibleNodes.add(StringTag.valueOf("kuayue:locomotive.df11g"));
        data.put("visible_nodes", visibleNodes);

        playerEntry.put("data", data);
        legacyStore.put(playerId.toString(), playerEntry);

        LegacyTechTreePlayerData parsed = LegacyTechTreePlayerData.fromTag(legacyStore);
        LegacyTechTreePlayerData.LegacyPlayerProgress legacyProgress = parsed.getPlayer(playerId);
        assertNotNull(legacyProgress);

        TechTreePlayerDataUpgrader upgrader = new TechTreePlayerDataUpgrader();
        UnlockState state = new UnlockState();
        // Existing 2.0 unlock must be preserved when merging 1.0 progress.
        NodeLocation existingV2Node = new NodeLocation("kuayue", "carriage", "25t");
        state.unlocked.add(existingV2Node);

        upgrader.mergeInto(legacyProgress, state);

        assertTrue(state.hasUnlocked(existingV2Node));
        assertTrue(state.hasUnlocked(new NodeLocation("kuayue", "carriage", "25b")));
        assertEquals(2, state.unlocked.size());
        assertTrue(state.unlockedGroups.contains(ResourceLocation.fromNamespaceAndPath("kuayue", "carriage")));
        assertTrue(state.visibleGroups.contains(ResourceLocation.fromNamespaceAndPath("kuayue", "locomotive")));
        assertTrue(state.visibleNodes.contains(new NodeLocation("kuayue", "locomotive", "df11g")));
    }

    @Test
    void readsLegacyPanelHintsWithoutWritingThemBack() {
        EditablePanelToSignageUpgrader upgrader = new EditablePanelToSignageUpgrader();
        Map<String, ResourceLocation> hints = Map.of(
                "laquered", SignageTypes.LAQUERED_BOARD,
                "type", SignageTypes.CARRIAGE_TYPE,
                "speed", SignageTypes.SPEED_SIGN,
                "num", SignageTypes.CARRIAGE_NUMBER
        );
        hints.forEach((hint, expected) -> {
            CompoundTag legacy = new CompoundTag();
            legacy.putString("edit_type", hint);
            legacy.putString("content", "04");
            SignageDocument document = upgrader.readDocument(legacy);
            assertNotNull(document);
            assertEquals(expected, document.typeId());
            CompoundTag migrated = upgrader.upgrade(legacy);
            assertEquals(hint, legacy.getString("edit_type"));
            assertFalse(migrated.contains("edit_type"));
            assertEquals(document.data(), migrated.getCompound(PanelSignage.TAG_DATA));
        });
        CompoundTag empty = new CompoundTag();
        empty.putString("edit_type", "none");
        empty.putString("content", "stale");
        assertNull(upgrader.readDocument(empty));
        assertNull(upgrader.readDocument(new CompoundTag()));
    }

    @Test
    void upgradesLegacyEditablePanelAndTrainPartBlockEntities() {
        // 1. EditablePanelEntity (Laquered board) with out-of-range 1.0 color & offset
        CompoundTag legacyLaquered = new CompoundTag();
        legacyLaquered.putString("id", TrainPartBlockEntityUpgrader.LEGACY_EDITABLE_PANEL_ID);
        CompoundTag legacyData = new CompoundTag();
        legacyData.putString("left_top", "广州");
        legacyData.putString("right_top", "北京西");
        legacyData.putString("train_number", "Z36");
        legacyData.putInt("color", 16776961); // 1.0 YELLOW (> 0xFFFFFF)
        legacyData.putFloat("offset_x", 25.0f);
        legacyLaquered.put("data", legacyData);

        TrainPartBlockEntityUpgrader dispatcher = new TrainPartBlockEntityUpgrader();
        CompoundTag upgradedBoard = dispatcher.upgrade(legacyLaquered);

        assertEquals(SignageTypes.LAQUERED_BOARD.toString(),
                upgradedBoard.getString(PanelSignage.TAG_SIGNAGE_TYPE));
        CompoundTag boardData = upgradedBoard.getCompound(PanelSignage.TAG_DATA);
        assertTrue(LaqueredBoardData.isValidTag(boardData));
        assertEquals("广州", boardData.getString("left_top"));
        assertEquals("Z36", boardData.getString("train_number"));
        assertEquals(LaqueredBoardData.MAX_OFFSET_ABS, boardData.getFloat("offset_x"), 0.001f);

        // 2. EditablePanelEntity (Carriage type) via explicit edit_type hint
        CompoundTag legacyType = new CompoundTag();
        CompoundTag typeData = new CompoundTag();
        typeData.putString("data0", "软卧车");
        typeData.putString("data2", "RW");
        typeData.putString("data3", "25T");
        typeData.putBoolean("revert", true);
        legacyType.put("data", typeData);

        EditablePanelToSignageUpgrader signageUpgrader = new EditablePanelToSignageUpgrader();
        CompoundTag upgradedType = signageUpgrader.upgrade(legacyType, "TYPE");
        assertEquals(SignageTypes.CARRIAGE_TYPE.toString(),
                upgradedType.getString(PanelSignage.TAG_SIGNAGE_TYPE));
        assertTrue(CarriageTypeSignData.isValidTag(upgradedType.getCompound(PanelSignage.TAG_DATA)));

        // 3. Pantograph & CompanyTrain BlockEntity normalization
        CompoundTag legacyPanto = new CompoundTag();
        legacyPanto.putString("id", TrainPartBlockEntityUpgrader.LEGACY_PANTOGRAPH_ID);
        legacyPanto.putBoolean("open", true);
        legacyPanto.putDouble("trans_y", Double.NaN);
        CompoundTag upgradedPanto = dispatcher.upgrade(legacyPanto);
        assertTrue(upgradedPanto.getBoolean("open"));
        assertEquals(-0.5d, upgradedPanto.getDouble("trans_y"), 0.001d);

        CompoundTag legacyCompany = new CompoundTag();
        legacyCompany.putString("id", TrainPartBlockEntityUpgrader.LEGACY_COMPANY_TRAIN_ID);
        legacyCompany.putInt("px", 1);
        legacyCompany.putInt("py", 2);
        legacyCompany.putInt("pz", 3);
        CompoundTag upgradedCompany = dispatcher.upgrade(legacyCompany);
        assertEquals("EAST", upgradedCompany.getString("direction"));
    }

    @Test
    void upgradesLegacyBlueprintTableAndItemStacksToDataComponents() {
        CompoundTag legacyTable = new CompoundTag();
        legacyTable.putString("id", "kuayue:blueprint_table");

        CompoundTag content = new CompoundTag();
        CompoundTag slot0 = new CompoundTag();
        slot0.putString("id", "kuayue:blueprint");
        slot0.putByte("Count", (byte) 1);
        CompoundTag itemTag = new CompoundTag();
        itemTag.putString("node", "kuayue:carriage.25b");
        slot0.put("tag", itemTag);
        content.put("0", slot0);

        CompoundTag slot1 = new CompoundTag();
        slot1.putString("id", "minecraft:paper");
        slot1.putByte("Count", (byte) 4);
        content.put("1", slot1);

        legacyTable.put("content", content);

        BlueprintTableUpgrader upgrader = new BlueprintTableUpgrader();
        BlueprintTableUpgrader.UpgradeResult result = upgrader.upgrade(legacyTable);

        // Table BE now carries selected_group inferred from stored blueprint and drops legacy content container
        assertFalse(result.tableBlockEntityTag().contains("content"));
        assertEquals("kuayue:carriage", result.tableBlockEntityTag().getString(BlueprintTableUpgrader.TAG_SELECTED_GROUP));

        // Extracted items are preserved and upgraded to 1.21.1 DataComponents
        assertEquals(2, result.extractedItemTags().size());
        CompoundTag upgradedBlueprint = result.extractedItemTags().stream()
                .filter(t -> "kuayue:blueprint".equals(t.getString("id")))
                .findFirst()
                .orElseThrow();
        assertEquals(1, upgradedBlueprint.getInt("count"));
        assertFalse(upgradedBlueprint.contains("tag"));
        assertEquals(
                new NodeLocation("kuayue", "carriage", "25b"),
                upgrader.itemUpgrader().extractNodeLocation(upgradedBlueprint)
        );
        CompoundTag customData = upgradedBlueprint
                .getCompound(BlueprintItemStackUpgrader.TAG_COMPONENTS)
                .getCompound(BlueprintItemStackUpgrader.COMPONENT_CUSTOM_DATA);
        assertEquals("kuayue:carriage.25b", customData.getString(BlueprintItemStackUpgrader.TAG_NODE));
    }

    @Test
    void reloadsBogeyExtensionJsonAndRebindsRuntimeBogeyWeightSystem() {
        UpdateManager manager = UpdateManager.getInstance();
        ResourceLocation styleId = ResourceLocation.fromNamespaceAndPath("kuayue", "pk209p");
        ResourceLocation sizeId = ResourceLocation.fromNamespaceAndPath("create", "small");
        BogeyWeightDeviceSystem.BogeyKey key = new BogeyWeightDeviceSystem.BogeyKey(styleId, sizeId);

        long genBefore = manager.bogeyReloadListener().reloadGeneration();

        // Initial load
        JsonObject v1 = JsonParser.parseString("""
                {
                  "kuayue:pk209p": {
                    "create:small": {
                      "axle_count": 2,
                      "max_weight_per_axle": 18.0
                    }
                  }
                }
                """).getAsJsonObject();
        manager.bogeyReloadListener().loadFromJsonObjects(List.of(v1));
        assertEquals(genBefore + 1, manager.bogeyReloadListener().reloadGeneration());

        BogeyWeightDeviceSystem system = new BogeyWeightDeviceSystem(null);
        assertTrue(manager.bindBogeyKeysToSystem(List.of(key), system, false));
        assertEquals(36.0f, system.totalMaxWeight(), 0.001f);

        // Second non-forced bind does not overwrite existing data
        assertFalse(manager.bindBogeyKeysToSystem(List.of(key), system, false));

        // Simulate /reload with updated axle weight
        JsonObject v2 = JsonParser.parseString("""
                {
                  "kuayue:pk209p": {
                    "create:small": {
                      "axle_count": 2,
                      "max_weight_per_axle": 22.5
                    }
                  }
                }
                """).getAsJsonObject();
        manager.bogeyReloadListener().loadFromJsonObjects(List.of(v2));
        assertEquals(genBefore + 2, manager.bogeyReloadListener().reloadGeneration());

        assertTrue(manager.bindBogeyKeysToSystem(List.of(key), system, true));
        assertEquals(45.0f, system.totalMaxWeight(), 0.001f);
    }

    @Test
    void sanitizesOutOfBoundsCarriagesAndNonExistentTrainReferences() {
        UUID liveTrainId = UUID.randomUUID();
        UUID ghostTrainId = UUID.randomUUID();
        CompoundTag legacyStore = buildLegacyTrainExtensionStore(liveTrainId);

        LegacyTrainExtensionData parsed = LegacyTrainExtensionData.fromTag(legacyStore);
        LegacyTrainAdditionalData legacyTrain = parsed.trains().get(liveTrainId);
        assertNotNull(legacyTrain);
        assertEquals(2, legacyTrain.carriages().size());

        // Live train now only has 1 carriage: carriage index 1 is out of bounds and connection must be cleared.
        TrainAdditionalDataToTdsUpgrader upgrader = new TrainAdditionalDataToTdsUpgrader();
        CouplingDeviceSystem couplingSystem = new CouplingDeviceSystem(null);
        boolean applied = upgrader.applyToSystemSafely(
                legacyTrain,
                couplingSystem,
                null,
                1,
                Set.of(liveTrainId)
        );
        assertTrue(applied);
        assertEquals(1, couplingSystem.getCarriages().size());
        Conductable tail = couplingSystem.getCarriages().get(0).getSecondConductor();
        assertNotNull(tail);
        assertNull(tail.connected());

        // Non-existent train in legacy store and cooldowns must be safely skipped without NPE.
        CompoundTag ghostStore = buildLegacyTrainExtensionStore(ghostTrainId);
        LegacyTrainExtensionData ghostParsed = LegacyTrainExtensionData.fromTag(ghostStore);
        int migrated = UpdateManager.getInstance().applyLegacyTrainExtensionData(ghostParsed, Map.of());
        assertEquals(0, migrated);
    }

    private static CompoundTag buildLegacyTrainExtensionStore(UUID trainId) {
        CompoundTag store = new CompoundTag();
        CompoundTag trainTag = new CompoundTag();
        trainTag.putUUID("trainId", trainId);

        // Carriage 0 with trailing conductor connected to carriage 1 leading conductor
        CompoundTag c0 = new CompoundTag();
        c0.putInt("blockCount", 48);
        c0.putInt("bogeyCount", 2);
        c0.putInt("secondBogeyPosX", 0);
        c0.putInt("secondBogeyPosY", 0);
        c0.putInt("secondBogeyPosZ", 12);
        c0.putBoolean("shouldRemap", false);
        c0.put("conductor2", buildLegacyConductorTag(
                AllConductorTypes.JAN.id().toString(),
                trainId, 0, false,
                trainId, 1, true
        ));
        trainTag.put("conductor0", c0);

        // Carriage 1 with leading conductor connected to carriage 0 trailing conductor
        CompoundTag c1 = new CompoundTag();
        c1.putInt("blockCount", 44);
        c1.putInt("bogeyCount", 2);
        c1.putInt("secondBogeyPosX", 0);
        c1.putInt("secondBogeyPosY", 0);
        c1.putInt("secondBogeyPosZ", 10);
        c1.putBoolean("shouldRemap", true);
        c1.put("conductor1", buildLegacyConductorTag(
                AllConductorTypes.JAN.id().toString(),
                trainId, 1, true,
                trainId, 0, false
        ));
        trainTag.put("conductor1", c1);

        store.put("data0", trainTag);

        // Cooldown entry
        ListTag cooldowns = new ListTag();
        CompoundTag cd = new CompoundTag();
        cd.put("locA", buildLocationTag(trainId, 0, false));
        cd.put("locB", buildLocationTag(trainId, 1, true));
        cd.putInt("checkInterval", 5);
        cooldowns.add(cd);
        store.put("cooldowns", cooldowns);
        return store;
    }

    private static CompoundTag buildLegacyConductorTag(
            String typeId,
            UUID selfTrain, int selfCarriage, boolean selfLeading,
            UUID connTrain, int connCarriage, boolean connLeading
    ) {
        CompoundTag tag = new CompoundTag();
        tag.putString("type", typeId);
        tag.put("self", buildLocationTag(selfTrain, selfCarriage, selfLeading));
        tag.putFloat("offset", 0.5f);
        CompoundTag dist = new CompoundTag();
        dist.putFloat("x", 1.0f);
        dist.putFloat("y", 0.0f);
        tag.put("distanceToAnchor", dist);
        tag.putInt("priority", 1);
        tag.put("connected", buildLocationTag(connTrain, connCarriage, connLeading));
        return tag;
    }

    private static CompoundTag buildLocationTag(UUID trainId, int carriageIndex, boolean leading) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("trainId", trainId);
        tag.putInt("carriageIndex", carriageIndex);
        tag.putBoolean("isLeading", leading);
        return tag;
    }
}
