package cn.kycraft.kuayue.storage;

import static org.junit.jupiter.api.Assertions.*;
import static cn.kycraft.kuayue.storage.DeviceLinkEndpoint.Role.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.*;

class StationLinksTest {
    @Test
    void savedConnectionsAreReciprocalAndReplacingHardwareDoesNotRestoreAnOldWire() {
        var service = new StationLinks();
        var pc = BlockPos.ZERO;
        var cabinet = pc.north(110);
        var host = pc.south();
        var disk = UUID.randomUUID();
        var rack = UUID.randomUUID();
        service.put(pc, new StationLinks.Node(disk, COMPUTER, Set.of(cabinet), rack, false, 0));
        service.put(cabinet, new StationLinks.Node(UUID.randomUUID(), INTERFACE_CABINET,
                Set.of(pc), null, false, 0));
        service.put(host, new StationLinks.Node(UUID.randomUUID(), INTERLOCKING_HOST,
                Set.of(), null, false, 0));
        var saved = StationLinks.load(service.save(new CompoundTag(), null), null);
        assertEquals(Set.of(host, cabinet), Set.copyOf(saved.peers(pc)));
        assertEquals(rack, saved.station(null, pc, disk, rack).selectedRack());
        assertNull(saved.station(null, pc, UUID.randomUUID(), rack));
        saved.remove(cabinet);
        saved.put(cabinet, new StationLinks.Node(UUID.randomUUID(), INTERFACE_CABINET,
                Set.of(), null, false, 0));
        assertEquals(List.of(host), saved.peers(pc));
    }
}
