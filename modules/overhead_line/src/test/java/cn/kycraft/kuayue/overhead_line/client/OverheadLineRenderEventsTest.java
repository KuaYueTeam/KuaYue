package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OverheadLineRenderEventsTest {
    @Test
    void pairingCacheReusesUntilRevisionOrPoseInvalidates() {
        var cache = new OverheadLineRenderEvents.PairingCache();
        var calls = new AtomicInteger();
        Map<OverheadLineConnection, OverheadLineConnection> first = Map.of();
        var supplied = cache.get(5L, () -> {
            calls.incrementAndGet();
            return first;
        });
        assertSame(first, supplied);
        assertEquals(1, calls.get());
        assertSame(first, cache.get(5L, () -> {
            calls.incrementAndGet();
            return Map.of();
        }));
        assertEquals(1, calls.get(), "unchanged revision reuses cached pairing");

        cache.invalidate();
        cache.get(5L, () -> {
            calls.incrementAndGet();
            return first;
        });
        assertEquals(2, calls.get(), "pose commit invalidates pairing");

        cache.get(6L, () -> {
            calls.incrementAndGet();
            return first;
        });
        assertEquals(3, calls.get(), "connection set revision invalidates pairing");
        cache.reset();
        var empty = cache.get(-1L, () -> {
            calls.incrementAndGet();
            return first;
        });
        assertEquals(4, calls.get());
        assertTrue(empty.isEmpty());
    }
}
