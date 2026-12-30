package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.*;

class CabScreenSyncTest {
    private final UUID id = UUID.randomUUID();

    @Test
    void lastPhysicalViewerReleasesOnlyTheScreenSubscription() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var state = new LkjDisplayState();
        state.display.connect(rig.host, rig.location, id);
        rig.cycle(0);
        state.screenVisible = true;
        assertTrue(state.display.ready());
        state.observers = 1;
        state.screenVisible = false;
        state.display.release();
        assertTrue(state.display.ready(), "The menu still needs host updates");
        state.screenVisible = true;
        state.observers = 0;
        state.display.release();
        assertTrue(state.display.ready(), "Closing the menu leaves the physical viewer");
        state.screenVisible = false;
        state.display.release();
        assertFalse(state.display.ready());
        rig.cycle(4);
        assertTrue(rig.host.filesValid());
        state.display.connect(rig.host, rig.location, id);
        rig.cycle(5);
        assertEquals(5, state.display.status().signedSpeed());
    }

    @Test
    void passiveRadioViewIsTheSameScreenAndCreatesNoOperatorAction() {
        var radio = new CirInstrument(id, new CompoundTag());
        var type = ResourceLocation.parse("kuayue:cir_radio");
        for (String key : List.of("settings", "1", "G", "1", "2", "3")) radio.action(null, key, 0);
        var previous = radio.save();
        var frame = radio.broadcast().frame(1, Set.of(1, 2), -1, BlockPos.ZERO, id, type, 2, radio);
        assertEquals(radio.snapshot(null), frame.instrument().data());
        assertEquals("G123", CirInstrument.view(frame.instrument().data()).values().getFirst());
        assertEquals(previous, radio.save());
        assertNull(radio.broadcast().frame(2, Set.of(), -1, BlockPos.ZERO, id, type, 2, radio));
    }

    @Test
    void eachViewerStartsAtEightAndStopsAtThirtyTwoBlocks() {
        var radio = new CirInstrument(id, new CompoundTag());
        var stream = radio.broadcast();
        var type = ResourceLocation.parse("kuayue:cir_radio");
        assertFalse(stream.withinRange(7, 8.01 * 8.01));
        assertTrue(stream.withinRange(7, 64));
        var start = stream.frame(1, Set.of(7), 1, BlockPos.ZERO, id, type, 2, radio);
        assertTrue(stream.withinRange(7, 8.01 * 8.01));
        assertFalse(stream.withinRange(8, 8.01 * 8.01));
        assertTrue(stream.withinRange(7, 31.99 * 31.99));
        assertFalse(stream.withinRange(7, 1024));
        assertNull(stream.frame(2, Set.of(), 1, BlockPos.ZERO, id, type, 2, radio));
        assertFalse(stream.withinRange(7, 31.99 * 31.99));
        assertTrue(stream.withinRange(7, 64));
        var bytes = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(),
                net.minecraft.core.RegistryAccess.EMPTY);
        try {
            CabPackets.writeScreen(bytes, start.closed());
            var stop = CabPackets.readScreen(bytes);
            assertEquals(id, stop.device());
            assertNull(stop.instrument());
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
    }
}
