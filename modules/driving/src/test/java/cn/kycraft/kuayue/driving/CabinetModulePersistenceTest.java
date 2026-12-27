package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;


import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class CabinetModulePersistenceTest {
    @Test
    void hostBoardFactoryPreservesIdentityAndOpaqueFileBytes() {
        UUID id = UUID.randomUUID();
        var board = (HostDevice) BuiltinDevices.HOST.factory().apply(id, new CompoundTag());
        byte[] bytes = {0, 1, 2, 3, -1};
        board.host().fileArea().put("2KDATA.ZMB", bytes);
        board.host().filesChanged();
        var data = board.save();
        assertEquals(1, data.getInt("SchemaVersion"));
        var first = (HostDevice) BuiltinDevices.HOST.factory().apply(id, data);
        assertArrayEquals(bytes, first.host().fileArea().read("2KDATA.ZMB").orElseThrow().bytes());
        var moved = (HostDevice) BuiltinDevices.HOST.factory().apply(id, first.save());
        assertEquals(id, moved.host().id());
        assertArrayEquals(bytes, moved.host().fileArea().read("2KDATA.ZMB").orElseThrow().bytes());
    }

    @Test
    void entrySnapshotsDoNotExposeMutableDeviceState() {
        var data = new CompoundTag();
        data.putString("key", "original");
        var entry = new DeviceInventory.Entry(3, UUID.randomUUID(), BuiltinDevices.CREATE, data);
        data.putString("key", "changed");
        entry.data().putString("key", "also changed");
        assertEquals("original", entry.data().getString("key"));
        assertEquals(3, entry.slot());
    }

    @Test
    void oneDeviceDefinitionWorksInBothMountsAndRetainsDutyPosition() {
        var host = BuiltinDevices.HOST;
        var rack = cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg.rack(8);
        var standalone =
                cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg.standalone(
                        host);
        assertEquals(2, rack.span(host));
        assertEquals(1, standalone.span(host));
        assertEquals(1, rack.span(BuiltinDevices.CREATE));
        assertThrows(IllegalArgumentException.class, () -> standalone.span(BuiltinDevices.CREATE));
        assertThrows(IllegalArgumentException.class, () -> rack.span(BuiltinDevices.CIR));
        var id = UUID.randomUUID();
        var first = (HostDevice) host.factory().apply(id, new CompoundTag());
        assertEquals("本务", first.selector());
        first.host().cycleDuty();
        var installed = (HostDevice) host.factory().apply(id, first.save());
        assertEquals("补机", installed.selector());
        installed.host().cycleDuty();
        assertEquals("隔离", installed.selector());
        installed.host().cycleDuty();
        assertEquals("本务", installed.selector());
    }
}
