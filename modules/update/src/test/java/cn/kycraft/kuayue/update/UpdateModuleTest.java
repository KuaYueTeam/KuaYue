package cn.kycraft.kuayue.update;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.update.legacy.LegacyBogeyAdditionalData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData;
import cn.kycraft.kuayue.update.legacy.LegacyTrainExtensionData.LegacyTrainAdditionalData;
import cn.kycraft.kuayue.update.tds.BogeyAdditionalDataToTdsUpgrader;
import cn.kycraft.kuayue.update.tds.BogeyWeightDeviceSystem;
import cn.kycraft.kuayue.update.tds.TrainAdditionalDataToTdsUpgrader;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lib.kasuga.create.content.train.device.TrainDeviceManager;
import lib.kasuga.create.content.train.device.TrainDeviceSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
