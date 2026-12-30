package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

class SignalWiringTest {
    @Test
    void bearingFollowsCameraAndSeparatesHeightFromHorizontalDirection() {
        assertEquals(0, WireBearing.of(0, 0, 8, 0).x());
        assertTrue(WireBearing.of(3, -4, 0, 0).x() < 0);
        assertTrue(WireBearing.of(-3, 2, 0, 0).x() > 0);
        assertEquals(0, WireBearing.of(-5, 0, 0, 90).x());
        assertEquals(-1, WireBearing.of(1, 0, -10, 0).arrow());
        assertEquals(1, WireBearing.of(-1, 0, -10, 0).arrow());
        assertEquals(new WireBearing(0, 0, -4, 4), WireBearing.of(0, -4, 0, 139));
        assertEquals(5, WireBearing.of(3, 4, 0, 0).distance());
        assertEquals(WireBearing.of(1, 0, -10, 181), WireBearing.of(1, 0, -10, -179));
    }

    @Test
    void aDescendingPanelCoversEveryCellEvenFacingWest() {
        var a = new BlockPos(10, 70, 4);
        var point = new WirePoint(UUID.randomUUID(), a, a.offset(-4, -2, 0), "盘", true, true);
        assertTrue(point.contains(a));
        assertTrue(point.contains(a.offset(-2, -1, 0)));
        assertTrue(point.contains(a.offset(-4, -2, 0)));
        assertFalse(point.contains(a.offset(-2, -1, 1)));
        assertFalse(point.contains(null));
        assertEquals(a.offset(-2, -1, 0).getCenter(), point.center());
        assertEquals(68, point.destination().y);
    }

    @Test
    void reverseLookupSurvivesReloadAndDropsOnlyTheUnpluggedHost() {
        var first = BlockPos.ZERO;
        var second = first.east();
        var rack = first.north();
        var frame = first.below(4);
        var index = new WireIndex();
        var links = new java.util.HashSet<>(Set.of(rack, frame));
        assertTrue(index.replace(first, links));
        assertFalse(index.replace(first, links));
        links.clear();
        index.replace(second, Set.of(frame));
        var tag = new CompoundTag();
        index.save(tag);
        var restored = new WireIndex();
        restored.load(tag);
        assertEquals(Set.of(first, second), restored.hostsAt(frame));
        assertEquals(Set.of(first), restored.hostsAt(rack));
        restored.replace(first, Set.of(rack));
        assertEquals(Set.of(second), restored.hostsAt(frame));
        restored.replace(first, Set.of());
        assertTrue(restored.hostsAt(rack).isEmpty());
    }

    @Test
    void tallRackWirePointCoversBothHalvesAndTargetsBaseFloor() {
        var base = new BlockPos(12, 64, -8);
        var point = new WirePoint(UUID.randomUUID(), base, base.above(), "服务器机柜", true, true);
        assertTrue(point.contains(base));
        assertTrue(point.contains(base.above()));
        assertFalse(point.contains(base.below()));
        assertFalse(point.contains(base.above(2)));
        assertEquals(base.getY(), point.destination().y);
        assertEquals(base.getY() + 1.0, point.center().y);
    }

    @Test
    void unlockingAfterToolSwapNeedsNoDeviceLookup() {
        var store = new WirePackets.FocusStore<String>(new java.util.HashMap<>());
        var world = net.minecraft.world.level.Level.OVERWORLD;
        var pos = BlockPos.ZERO;
        var source = new WirePoint(UUID.randomUUID(), pos, pos, "机柜", false, true);
        var dest = new WirePoint(UUID.randomUUID(), pos.east(), pos.east(), "道岔", true, true);
        var peer = new WirePackets.SourceView(source.id(), source, java.util.List.of(dest));
        var select = new WirePackets.Inspect(pos, source.id(), dest.id(), false);
        var pin = new WirePackets.Inspect(pos, source.id(), dest.id(), true);
        var unlock = new WirePackets.Inspect(pos, WirePackets.UNLOCK, WirePackets.UNLOCK, false);
        assertNotNull(store.inspect("A", world, 1, true, false, true, select, () -> peer));
        assertNotNull(store.inspect("A", world, 2, true, false, true, pin, () -> peer));
        assertTrue(store.canLock("A", world, 9000));
        assertNull(store.inspect("A", world, 9001, false, false, false, unlock, () -> fail()));
        assertNull(store.get("A"));
        assertNull(store.inspect("A", world, 9002, false, false, true, select, () -> fail()));
        assertFalse(store.canLock("A", world, 9003));
    }

    @Test
    void pinnedWireFocusPersistsAcrossCanLockAndRefreshesUntilExplicitlyUnlocked() {
        var store = new WirePackets.FocusStore<String>(new java.util.HashMap<>());
        var overworld = net.minecraft.world.level.Level.OVERWORLD;
        var nether = net.minecraft.world.level.Level.NETHER;
        var hit = new BlockPos(10, 64, 20);
        var sourceId = UUID.randomUUID();
        var peerAId = UUID.randomUUID();
        var peerBId = UUID.randomUUID();
        var sourcePoint = new WirePoint(sourceId, hit, hit, "机柜", false, true);
        var peerAUnloaded = new WirePoint(peerAId, hit.east(50), hit.east(50), "道岔", true, false);
        var peerALoaded = new WirePoint(peerAId, hit.east(50), hit.east(50), "道岔", true, true);
        var peerB = new WirePoint(peerBId, hit.north(30), hit.north(30), "信号机", true, true);

        var currentPeers = new java.util.ArrayList<>(java.util.List.of(peerAUnloaded));
        java.util.function.Supplier<WirePackets.SourceView> lookup =
                () -> new WirePackets.SourceView(sourceId, sourcePoint, java.util.List.copyOf(currentPeers));

        // 1. Initial unpinned inspect selects peerA.
        var initial =
                store.inspect(
                        "player1",
                        overworld,
                        100L,
                        true,
                        false,
                        true,
                        new WirePackets.Inspect(hit, WirePackets.NONE, WirePackets.NONE, false),
                        lookup);
        assertNotNull(initial);
        assertEquals(1, initial.peers().size());

        // 2. Pin focus -> canLock returns true and MUST NOT consume the pinned focus!
        var pinnedView =
                store.inspect(
                        "player1",
                        overworld,
                        101L,
                        true,
                        false,
                        true,
                        new WirePackets.Inspect(hit, sourceId, peerAId, true),
                        lookup);
        assertNotNull(pinnedView);
        assertTrue(store.canLock("player1", overworld, 101L));
        assertTrue(store.canLock("player1", overworld, 102L));

        // 3. Repeated 10-tick pinned refreshes (even out of interaction reach & >30 ticks later)
        // continue succeeding and reflecting chunk loads, new links, and cuts!
        currentPeers.set(0, peerALoaded);
        currentPeers.add(peerB);
        var refresh1 =
                store.inspect(
                        "player1",
                        overworld,
                        200L,
                        true,
                        false,
                        false,
                        new WirePackets.Inspect(hit, sourceId, peerAId, true),
                        lookup);
        assertNotNull(refresh1);
        assertEquals(2, refresh1.peers().size());
        assertTrue(refresh1.peers().getFirst().loaded());

        currentPeers.remove(peerB);
        var refresh2 =
                store.inspect(
                        "player1",
                        overworld,
                        210L,
                        true,
                        false,
                        false,
                        new WirePackets.Inspect(hit, sourceId, peerAId, true),
                        lookup);
        assertNotNull(refresh2);
        assertEquals(1, refresh2.peers().size());

        // 4. Explicit UNLOCK clears the pinned focus; subsequent pinned refreshes are rejected.
        assertNull(
                store.inspect(
                        "player1",
                        overworld,
                        220L,
                        true,
                        false,
                        false,
                        new WirePackets.Inspect(BlockPos.ZERO, WirePackets.UNLOCK, WirePackets.UNLOCK, false),
                        lookup));
        assertFalse(store.canLock("player1", overworld, 221L));
        assertNull(
                store.inspect(
                        "player1",
                        overworld,
                        221L,
                        true,
                        false,
                        false,
                        new WirePackets.Inspect(hit, sourceId, peerAId, true),
                        lookup));

        // 5. Re-pin, then verify dimension change and disconnect (clear) also drop pinned focus.
        assertNotNull(
                store.inspect(
                        "player1",
                        overworld,
                        300L,
                        true,
                        false,
                        true,
                        new WirePackets.Inspect(hit, sourceId, peerAId, false),
                        lookup));
        assertNotNull(
                store.inspect(
                        "player1",
                        overworld,
                        301L,
                        true,
                        false,
                        true,
                        new WirePackets.Inspect(hit, sourceId, peerAId, true),
                        lookup));
        assertNull(
                store.inspect(
                        "player1",
                        nether,
                        310L,
                        true,
                        false,
                        false,
                        new WirePackets.Inspect(hit, sourceId, peerAId, true),
                        lookup));
        assertNull(store.get("player1"));
    }

    @Test
    void aConfirmedMissingOrReplacedEndpointInvalidatesPinnedSelection() {
        var store = new WirePackets.FocusStore<String>(new java.util.HashMap<>());
        var world = net.minecraft.world.level.Level.OVERWORLD;
        var hit = BlockPos.ZERO;
        var src = new WirePoint(UUID.randomUUID(), hit, hit, "甲", true, true);
        var peer = new WirePoint(UUID.randomUUID(), hit.east(), hit.east(), "乙", true, true);
        var next = new WirePoint(UUID.randomUUID(), hit.east(), hit.east(), "新乙", true, true);
        var initial = new WirePackets.SourceView(src.id(), src, java.util.List.of(peer));
        var select = new WirePackets.Inspect(hit, src.id(), peer.id(), false);
        var pin = new WirePackets.Inspect(hit, src.id(), peer.id(), true);
        for (int i = 0; i < 3; i++) {
            store.inspect("A", world, 1, true, false, true, select, () -> initial);
            store.inspect("A", world, 2, true, false, true, pin, () -> initial);
            var changed = switch (i) {
                case 0 -> null;
                case 1 -> new WirePackets.SourceView(UUID.randomUUID(), src, java.util.List.of(peer));
                default -> new WirePackets.SourceView(src.id(), src, java.util.List.of(next));
            };
            var view = store.inspect("A", world, 120, true, false, false, pin, () -> changed);
            assertTrue(view.peers().isEmpty());
            assertNull(store.get("A"));
        }
    }
}
