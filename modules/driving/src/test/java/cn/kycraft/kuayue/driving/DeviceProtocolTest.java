package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

import java.util.*;

class DeviceProtocolTest {
    @Test
    void latticeCollectorUsesMatchingRegistrationAndResources() throws Exception {
        assertEquals(ResourceLocation.parse("kuayue:lattice_collector_board"), BuiltinDevices.LATTICE.id());
        var root = java.nio.file.Path.of("src/main/resources");
        for (String resource : List.of(
                "assets/kuayue/blockstates/lattice_signal_collector.json",
                "assets/kuayue/models/block/lattice_signal_collector.json",
                "assets/kuayue/models/item/lattice_signal_collector.json",
                "assets/kuayue/models/item/lattice_collector_board.json",
                "data/kuayue/loot_table/blocks/lattice_signal_collector.json")) {
            assertTrue(java.nio.file.Files.isRegularFile(root.resolve(resource)), resource);
        }
        var state = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(
                root.resolve("assets/kuayue/blockstates/lattice_signal_collector.json"))).getAsJsonObject();
        int rotation = 0;
        for (String direction : List.of("north", "east", "south", "west")) {
            var variant = state.getAsJsonObject("variants").getAsJsonObject("facing=" + direction);
            assertEquals("kuayue:block/lattice_signal_collector", variant.get("model").getAsString());
            assertEquals(rotation, variant.get("y").getAsInt());
            rotation += 90;
        }
        for (String language : List.of("en_us", "zh_cn")) {
            var text = java.nio.file.Files.readString(java.nio.file.Path.of(
                    "resources/system/driving/lang", language + ".json"));
            var translations = com.google.gson.JsonParser.parseString(text).getAsJsonObject();
            assertTrue(translations.has("item.kuayue.lattice_collector_board"));
            assertTrue(translations.has("block.kuayue.lattice_signal_collector"));
        }
    }

    @Test
    void identifiedChildViewsRoundTripIndependently() {
        var lkj = new CompoundTag();
        lkj.putString("OnlyLkj", "parameters");
        var radio = new CirInstrument(UUID.randomUUID(), new CompoundTag());
        radio.action(null, "settings", 0);
        var cir = radio.snapshot(null);
        var view =
                new CabPackets.View(
                        new CabPackets.Controls(2, 0, 3, 4),
                        CircuitPanelState.disconnected(),
                        List.of(
                                new CabPackets.Instrument(
                                        UUID.randomUUID(),
                                        BuiltinDevices.LKJ_DISPLAY.id(),
                                        0,
                                        7,
                                        lkj,
                                        DeviceRuntime.Status.offline()),
                                new CabPackets.Instrument(
                                        UUID.randomUUID(),
                                        BuiltinDevices.CIR.id(),
                                        3,
                                        radio.epoch(),
                                        cir,
                                        radio.status())));
        var packet = new CabPackets.Snapshot(12, view);
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            CabPackets.write(buffer, packet);
            assertEquals(packet, CabPackets.read(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
        radio.action(null, "cancel", 0);
        assertEquals(CirSession.Page.SETTINGS, CirInstrument.view(cir).page());
        lkj.putString("OnlyLkj", "changed");
        assertEquals("parameters", view.instruments().getFirst().data().getString("OnlyLkj"));
    }

    @Test
    void radioConfigurationTravelsWithItsOwnState() {
        var id = UUID.randomUUID();
        var radio = new CirInstrument(id, new CompoundTag());
        radio.action(null, "settings", 0);
        radio.action(null, "4", 0);
        radio.action(null, "right", 0);
        var snapshot = radio.save();
        var restored = new CirInstrument(id, snapshot);
        assertEquals(radio.snapshot(null), restored.snapshot(null));
        assertTrue(restored.epoch() > radio.epoch());
        assertTrue(new CirInstrument(id, snapshot).epoch() > restored.epoch());
        assertEquals(
                CirSession.Page.MAIN,
                CirInstrument.view(
                                new CirInstrument(UUID.randomUUID(), new CompoundTag())
                                        .snapshot(null))
                        .page());
    }

    @Test
    void boardSlotsCarrySeparateIndicatorsAndSupportVariableCounts() {
        var slots = new ArrayList<EquipmentPackets.Slot>();
        for (int i = 0; i < 9; i++)
            slots.add(
                    new EquipmentPackets.Slot(
                            i,
                            i == 8 ? null : UUID.randomUUID(),
                            i == 8 ? null : BuiltinDevices.CREATE.id(),
                            "Board " + i,
                            new DeviceRuntime.Status(
                                    DeviceRuntime.Lamp.values()[i % 4], "state " + i, i)));
        var packet =
                new EquipmentPackets.View(
                        3, new EquipmentPackets.State(List.of("Equipment"), slots));
        var b = LkjCurveIntegrationTest.buffer();
        try {
            EquipmentPackets.write(b, packet);
            assertEquals(packet, EquipmentPackets.read(b));
            assertFalse(b.isReadable());
        } finally {
            b.release();
        }
    }

    @Test
    void steadyCollectorDoesNotRebroadcastTheCabinetAtTheSamplingRate() {
        String title = "Create 采集箱";
        var first = EquipmentMenu.panelStatus(title, new DeviceRuntime.Status(DeviceRuntime.Lamp.ACTIVE, "Create采集箱", 6));
        var next = EquipmentMenu.panelStatus(title, new DeviceRuntime.Status(DeviceRuntime.Lamp.ACTIVE, "Create采集箱", 7));
        assertEquals(first, next);
        assertEquals("", first.message());
        assertEquals(DeviceRuntime.Lamp.ACTIVE, first.lamp());
        var error = EquipmentMenu.panelStatus(title, new DeviceRuntime.Status(DeviceRuntime.Lamp.OFF, "输入不可用", 7));
        assertNotEquals(first, error);
        assertEquals("输入不可用", error.message());
    }

    @Test
    void nativeSlotsDoNotRequireAnExtraLineOfText() {
        var slots = List.of(
                new EquipmentPackets.Slot(0, UUID.randomUUID(), BuiltinDevices.HOST.id(), "LKJ2000",
                        DeviceRuntime.Status.offline(), "本务", true),
                new EquipmentPackets.Slot(2, null, null, "", DeviceRuntime.Status.offline()));
        var packet = new EquipmentPackets.View(5, new EquipmentPackets.State(List.of(), slots));
        var b = LkjCurveIntegrationTest.buffer();
        try {
            EquipmentPackets.write(b, packet);
            assertEquals(packet, EquipmentPackets.read(b));
            assertFalse(b.isReadable());
        } finally {
            b.release();
        }
    }

    @Test
    void duplicateInstrumentIdentityIsRejectedOnDecode() {
        var child =
                new CabPackets.Instrument(
                        UUID.randomUUID(),
                        BuiltinDevices.CIR.id(),
                        0,
                        0,
                        new CompoundTag(),
                        DeviceRuntime.Status.offline());
        var packet =
                new CabPackets.Snapshot(
                        1,
                        new CabPackets.View(
                                CabPackets.Controls.empty(),
                                CircuitPanelState.disconnected(),
                                List.of(child, child)));
        var b = LkjCurveIntegrationTest.buffer();
        try {
            CabPackets.write(b, packet);
            assertThrows(IllegalArgumentException.class, () -> CabPackets.read(b));
        } finally {
            b.release();
        }
    }

    @Test
    void thirdPartyTypeContributesRuntimeWithoutCarrierChanges() {
        var type =
                DeviceType.register(
                        new DeviceType(
                                ResourceLocation.parse(
                                        "test:probe_"
                                                + UUID.randomUUID().toString().replace("-", "")),
                                "Probe",
                                DeviceType.Role.EQUIPMENT,
                                (id, data) ->
                                        new DeviceRuntime() {
                                            public CompoundTag save() {
                                                return data.copy();
                                            }
                                        }));
        var state = new CompoundTag();
        state.putInt("counter", 37);
        assertSame(type, DeviceType.find(type.id()));
        assertEquals(state, type.factory().apply(UUID.randomUUID(), state).save());
        assertThrows(IllegalArgumentException.class, () -> DeviceType.register(type));
    }

    @Test
    void worldIndicatorsRoundTripWithoutMenuOrDeviceStatePayload() {
        var packet =
                new EquipmentPackets.Indicators(
                        41,
                        new net.minecraft.core.BlockPos(2, 4, -5),
                        7,
                        List.of(
                                new EquipmentPackets.Indicator(
                                        0, UUID.randomUUID(), DeviceRuntime.Lamp.ACTIVE, true),
                                new EquipmentPackets.Indicator(
                                        6, UUID.randomUUID(), DeviceRuntime.Lamp.FAULT)));
        var b = LkjCurveIntegrationTest.buffer();
        try {
            EquipmentPackets.writeIndicators(b, packet);
            assertEquals(packet, EquipmentPackets.readIndicators(b));
            assertFalse(b.isReadable());
        } finally {
            b.release();
        }
        var empty =
                new EquipmentPackets.Indicators(-1, net.minecraft.core.BlockPos.ZERO, 4, List.of());
        assertTrue(empty.indicators().isEmpty());
    }

    @Test
    void worldIndicatorsRejectDuplicateSlotsIdsAndInvalidCapacity() {
        var id = UUID.randomUUID();
        var lamp = new EquipmentPackets.Indicator(0, id, DeviceRuntime.Lamp.READY);
        var pos = net.minecraft.core.BlockPos.ZERO;
        assertThrows(
                IllegalArgumentException.class,
                () -> new EquipmentPackets.Indicators(1, pos, 4, List.of(lamp, lamp)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new EquipmentPackets.Indicators(
                                1,
                                pos,
                                4,
                                List.of(
                                        lamp,
                                        new EquipmentPackets.Indicator(
                                                1, id, DeviceRuntime.Lamp.ACTIVE))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EquipmentPackets.Indicators(1, pos, 0, List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EquipmentPackets.Indicators(1, pos, 65, List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new EquipmentPackets.Indicators(
                                1,
                                pos,
                                1,
                                List.of(
                                        new EquipmentPackets.Indicator(
                                                1, id, DeviceRuntime.Lamp.OFF))));
    }
}
