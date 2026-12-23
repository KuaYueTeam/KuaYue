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
}
