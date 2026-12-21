package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LkjHistorySyncTest {
    private static LkjDisplayData.View display(LkjSpeedHistory.View history) {
        var d = LkjDisplayData.View.of(new LkjState(), new LkjSession(), true, 40);
        return new LkjDisplayData.View(d.dashboard(), d.curve(), d.route(), d.maintenance(), history);
    }

    private static int send(LkjSpeedHistory history, LkjCurveSync.Sender sender,
            LkjCurveSync.Receiver receiver) {
        var view = display(history.view());
        var snapshot = new LkjDisplayData.Snapshot(1, view, sender);
        var b = LkjCurveIntegrationTest.buffer();
        try {
            LkjDisplayData.write(b, snapshot);
            var decoded = LkjDisplayData.read(b);
            assertEquals(snapshot, decoded);
            assertFalse(b.isReadable());
            assertEquals(view, decoded.resolve(receiver));
            return decoded.history().additions().size();
        } finally {
            b.release();
        }
    }

    @Test
    void rollingWindowAndIndependentObserversInitializeOnceThenReceiveOnlyChanges() {
        var history = new LkjSpeedHistory();
        var first = new LkjCurveSync.Sender();
        var receiverA = new LkjCurveSync.Receiver();
        var second = new LkjCurveSync.Sender();
        var receiverB = new LkjCurveSync.Receiver();
        for (int i = 0; i < 1300; i++) {
            history.advance(.5, 40 + i % 2, null, false);
            if (i == 1100) assertTrue(send(history, first, receiverA) > 900);
            if (i > 1100) assertEquals(1, send(history, first, receiverA));
        }
        assertTrue(history.view().runs().size() <= LkjSpeedHistory.MAX_RUNS);
        assertTrue(history.view().runs().getFirst().start() > 0);
        assertEquals(history.view().runs().size(), send(history, second, receiverB));
        history.advance(.1, 41, null, true);
        assertEquals(0, send(history, first, receiverA));
        assertEquals(0, send(history, second, receiverB));
        for (int i = 0; i < 20; i++) {
            history.advance(.01, 60 + i % 2, null, false);
            assertEquals(1, send(history, first, receiverA));
        }
        assertEquals(1, send(history, second, receiverB));
        history.reset();
        assertEquals(0, send(history, first, receiverA));
        history.advance(90, 45, null, true);
        assertEquals(1, send(history, first, receiverA));
        assertEquals(1, send(history, second, receiverB));
    }

    @Test
    void rejectsOversizedUpdatesBeforeReadingAnyRows() {
        var b = LkjCurveIntegrationTest.buffer();
        try {
            b.writeDouble(42);
            b.writeBoolean(false);
            b.writeBoolean(false);
            b.writeVarInt(1);
            b.writeVarInt(LkjSpeedHistory.MAX_RUNS);
            assertThrows(IllegalArgumentException.class, () -> LkjHistorySync.Update.read(b));
        } finally {
            b.release();
        }
    }
}
