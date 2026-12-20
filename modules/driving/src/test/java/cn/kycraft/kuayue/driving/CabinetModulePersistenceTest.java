package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.storage.WorkFiles;

import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class CabinetModulePersistenceTest {
    @Test
    void hostBoardFactoryPreservesIdentityAndOpaqueFileBytes() {
        UUID id = UUID.randomUUID();
        var files = new WorkFiles();
        byte[] bytes = {0, 1, 2, 3, -1};
        files.put("2KDATA.ZMB", bytes);
        var data = new CompoundTag();
        data.put("Files", LkjDataCodec.writeFileArea(files));
        var first = (HostDevice) BuiltinDevices.HOST.factory().apply(id, data);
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
}
