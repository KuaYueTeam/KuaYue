package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.storage.WorkFiles;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;

import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class CabinetModulePersistenceTest {
    @Test
    void slotMovePreservesDeviceIdentityAndOpaqueFileBytes() {
        UUID id = UUID.randomUUID();
        var files = new WorkFiles();
        byte[] bytes = {0, 1, 2, 3, -1};
        files.put("2KDATA.ZMB", bytes);
        var host = new CompoundTag();
        host.put("Files", LkjDataCodec.writeFileArea(files));
        host.putUUID("AuthorizedDisplay", UUID.randomUUID());
        var data = new CompoundTag();
        data.putUUID("DeviceId", id);
        data.put(MonitorEquipmentBlockEntity.DATA, host);
        var cabinet = new CompoundTag();
        EquipmentCabinetBlockEntity.encode(
                cabinet,
                List.of(
                        new IMultiSystemProvider.Module(
                                id, MonitorEquipmentBlock.Kind.HOST, data, 0)));
        var loaded = EquipmentCabinetBlockEntity.decode(cabinet).getFirst();
        assertEquals(id, loaded.id());
        assertEquals(host, loaded.data().getCompound(MonitorEquipmentBlockEntity.DATA));
        var moved = new CompoundTag();
        EquipmentCabinetBlockEntity.encode(
                moved,
                List.of(
                        new IMultiSystemProvider.Module(
                                loaded.id(), loaded.kind(), loaded.data(), 3)));
        var restored = EquipmentCabinetBlockEntity.decode(moved).getFirst();
        assertEquals(3, restored.slot());
        assertEquals(id, restored.id());
        assertArrayEquals(
                bytes,
                LkjDataCodec.readFileArea(
                                restored.data()
                                        .getCompound(MonitorEquipmentBlockEntity.DATA)
                                        .getCompound("Files"))
                        .read("2KDATA.ZMB")
                        .orElseThrow()
                        .bytes());
    }

    @Test
    void duplicateModuleIdentityNeverEnumeratesTwice() {
        UUID id = UUID.randomUUID();
        var data = new CompoundTag();
        var cabinet = new CompoundTag();
        EquipmentCabinetBlockEntity.encode(
                cabinet,
                List.of(
                        new IMultiSystemProvider.Module(
                                id, MonitorEquipmentBlock.Kind.CREATE, data, 0),
                        new IMultiSystemProvider.Module(
                                id, MonitorEquipmentBlock.Kind.CREATE, data, 1)));
        assertEquals(1, EquipmentCabinetBlockEntity.decode(cabinet).size());
    }
}
