package cn.kycraft.kuayue.storage;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.storage.DeviceLinkEndpoint.Role;
import cn.kycraft.kuayue.storage.DeviceLinks.Outcome;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

class DeviceLinksTest {
    private static final class FakeEndpoint implements DeviceLinkEndpoint {
        final Role role;
        final BlockPos pos;
        final Set<BlockPos> links = new LinkedHashSet<>();

        FakeEndpoint(Role role, BlockPos pos) {
            this.role = role;
            this.pos = pos.immutable();
        }

        @Override
        public Role linkRole() {
            return role;
        }

        @Override
        public String linkLabel() {
            return role.title + "（" + pos.toShortString() + "）";
        }

        @Override
        public boolean canLinkTo(DeviceLinkEndpoint other) {
            if (other == null) return false;
            return role == Role.COMPUTER ? other.linkRole() != Role.COMPUTER : other.linkRole() == Role.COMPUTER;
        }

        @Override
        public boolean toggleLink(BlockPos otherPos, DeviceLinkEndpoint other) {
            BlockPos immutable = otherPos.immutable();
            if (links.remove(immutable)) return false;
            if (role == Role.PRINTER || role == Role.CARD_READER) {
                links.clear();
            }
            links.add(immutable);
            return true;
        }

        @Override
        public void unlink(BlockPos otherPos) {
            links.remove(otherPos);
        }

        @Override
        public Collection<BlockPos> linkedPositions() {
            return List.copyOf(links);
        }
    }

    @Test
    void selectionTracksPositionDimensionAndRejectsCrossDimension() {
        var tag = new CompoundTag();
        var a = new BlockPos(10, 64, 20);
        var b = new BlockPos(15, 64, 25);

        assertFalse(DeviceLinks.hasSelection(tag));
        assertEquals(Outcome.MISSING_START, DeviceLinks.validateSelection(tag, a, "minecraft:overworld"));

        DeviceLinks.select(tag, a, "minecraft:overworld");
        assertTrue(DeviceLinks.hasSelection(tag));
        assertEquals(a, DeviceLinks.selectedPos(tag));
        assertEquals("minecraft:overworld", DeviceLinks.selectedDim(tag));

        assertEquals(Outcome.WRONG_DIMENSION, DeviceLinks.validateSelection(tag, b, "minecraft:the_nether"));
        assertEquals(Outcome.SAME_BLOCK, DeviceLinks.validateSelection(tag, a, "minecraft:overworld"));
        assertEquals(Outcome.LINKED, DeviceLinks.validateSelection(tag, b, "minecraft:overworld"));

        DeviceLinks.clear(tag);
        assertFalse(DeviceLinks.hasSelection(tag));
        assertNull(DeviceLinks.selectedPos(tag));
        assertNull(DeviceLinks.selectedDim(tag));
    }

    @Test
    void pairLinksAndUnlinksSymmetricallyAcrossSupportedRoles() {
        var pc = new FakeEndpoint(Role.COMPUTER, new BlockPos(0, 64, 0));
        var peers =
                List.of(
                        new FakeEndpoint(Role.PRINTER, new BlockPos(5, 64, 0)),
                        new FakeEndpoint(Role.CARD_READER, new BlockPos(8, 64, 2)),
                        new FakeEndpoint(Role.INTERLOCKING_HOST, new BlockPos(20, 60, -10)),
                        new FakeEndpoint(Role.INTERFACE_CABINET, new BlockPos(22, 60, -10)));

        for (var peer : peers) {
            var linked = DeviceLinks.applyPair(pc.pos, pc, peer.pos, peer);
            assertEquals(Outcome.LINKED, linked.outcome());
            assertTrue(pc.linkedPositions().contains(peer.pos));
            assertTrue(peer.linkedPositions().contains(pc.pos));
        }
        assertEquals(peers.size(), pc.linkedPositions().size());

        // Toggling an existing pair disconnects both ends symmetrically.
        var first = peers.getFirst();
        var unlinked = DeviceLinks.applyPair(first.pos, first, pc.pos, pc);
        assertEquals(Outcome.UNLINKED, unlinked.outcome());
        assertFalse(pc.linkedPositions().contains(first.pos));
        assertFalse(first.linkedPositions().contains(pc.pos));
    }

    @Test
    void rejectsIllegalRolePairsAndSelfLinks() {
        var pcA = new FakeEndpoint(Role.COMPUTER, new BlockPos(1, 64, 1));
        var pcB = new FakeEndpoint(Role.COMPUTER, new BlockPos(2, 64, 1));
        var printer = new FakeEndpoint(Role.PRINTER, new BlockPos(3, 64, 1));
        var reader = new FakeEndpoint(Role.CARD_READER, new BlockPos(4, 64, 1));
        var cabinet = new FakeEndpoint(Role.INTERFACE_CABINET, new BlockPos(5, 64, 1));

        assertEquals(Outcome.SAME_BLOCK, DeviceLinks.applyPair(pcA.pos, pcA, pcA.pos, pcA).outcome());
        assertEquals(Outcome.REJECTED, DeviceLinks.applyPair(pcA.pos, pcA, pcB.pos, pcB).outcome());
        assertEquals(Outcome.REJECTED, DeviceLinks.applyPair(printer.pos, printer, reader.pos, reader).outcome());
        assertEquals(Outcome.REJECTED, DeviceLinks.applyPair(printer.pos, printer, cabinet.pos, cabinet).outcome());
        assertTrue(pcA.linkedPositions().isEmpty());
        assertTrue(printer.linkedPositions().isEmpty());
    }

    @Test
    void halfOpenLinkIsRepairedAndPeerRemovalClearsReference() {
        var pc = new FakeEndpoint(Role.COMPUTER, new BlockPos(0, 64, 0));
        var cabinet = new FakeEndpoint(Role.INTERFACE_CABINET, new BlockPos(12, 64, 4));

        // Simulate stale half-open state on the PC side only.
        pc.links.add(cabinet.pos);
        var repaired = DeviceLinks.applyPair(pc.pos, pc, cabinet.pos, cabinet);
        assertEquals(Outcome.LINKED, repaired.outcome());
        assertTrue(pc.linkedPositions().contains(cabinet.pos));
        assertTrue(cabinet.linkedPositions().contains(pc.pos));

        // Removing the cabinet notifies the PC to clear the dangling reference.
        pc.unlink(cabinet.pos);
        assertFalse(pc.linkedPositions().contains(cabinet.pos));
    }

    @Test
    void unifiedConnectedPositionsCombinesAdjacentAndVoidCableLinks() {
        var world = new java.util.HashMap<BlockPos, DeviceLinkEndpoint>();
        var pcA = new FakeEndpoint(Role.COMPUTER, new BlockPos(0, 64, 0));
        var printerAdj = new FakeEndpoint(Role.PRINTER, new BlockPos(1, 64, 0));
        var cabinetAdj = new FakeEndpoint(Role.INTERFACE_CABINET, new BlockPos(0, 64, 1));
        var readerRemote = new FakeEndpoint(Role.CARD_READER, new BlockPos(10, 64, 0));
        for (var e : List.of(pcA, printerAdj, cabinetAdj, readerRemote)) world.put(e.pos, e);

        // Adjacent compatible single-host printer and multi-endpoint cabinet auto-connect.
        assertEquals(
                List.of(printerAdj.pos, cabinetAdj.pos),
                DeviceLinks.connectedPositions(pcA.pos, pcA, world::get));
        assertEquals(
                List.of(pcA.pos),
                DeviceLinks.connectedPositions(printerAdj.pos, printerAdj, world::get));

        // Explicit void cable links combine with adjacent links.
        DeviceLinks.applyPair(pcA.pos, pcA, readerRemote.pos, readerRemote);
        var connected = DeviceLinks.connectedPositions(pcA.pos, pcA, world::get);
        assertTrue(connected.containsAll(List.of(readerRemote.pos, printerAdj.pos, cabinetAdj.pos)));

        // Placing a second computer next to printerAdj makes adjacent auto-connect ambiguous for
        // that single-host printer until explicitly cabled.
        var pcB = new FakeEndpoint(Role.COMPUTER, new BlockPos(2, 64, 0));
        world.put(pcB.pos, pcB);
        assertTrue(DeviceLinks.connectedPositions(printerAdj.pos, printerAdj, world::get).isEmpty());
        assertFalse(DeviceLinks.connectedPositions(pcA.pos, pcA, world::get).contains(printerAdj.pos));

        // Explicit cable resolves ambiguity cleanly in favor of pcB.
        DeviceLinks.applyPair(pcB.pos, pcB, printerAdj.pos, printerAdj);
        assertEquals(
                List.of(pcB.pos),
                DeviceLinks.connectedPositions(printerAdj.pos, printerAdj, world::get));
        assertTrue(DeviceLinks.connectedPositions(pcB.pos, pcB, world::get).contains(printerAdj.pos));
        assertFalse(DeviceLinks.connectedPositions(pcA.pos, pcA, world::get).contains(printerAdj.pos));
    }
}
