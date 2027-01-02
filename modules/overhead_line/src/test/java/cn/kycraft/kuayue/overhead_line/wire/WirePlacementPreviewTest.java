package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.CONTACT_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.MESSENGER_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.ELECTRONIC_WIRE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE;
import static org.junit.jupiter.api.Assertions.*;

class WirePlacementPreviewTest {
    private static final BlockPos P1 = new BlockPos(0, 64, 0);
    private static final BlockPos P2 = new BlockPos(10, 64, 0);
    private static final String MESS_LEFT = OverheadSupportType.armBone(MESSENGER_BONE, 0);
    private static final String MESS_RIGHT = OverheadSupportType.armBone(MESSENGER_BONE, 1);
    private static final String CONTACT_LEFT = OverheadSupportType.armBone(CONTACT_BONE, 0);
    private static final String CONTACT_RIGHT = OverheadSupportType.armBone(CONTACT_BONE, 1);

    private static OverheadLineEndpoint endpoint(BlockPos pos, String bone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, bone, null);
    }

    private static OverheadLineAnchors.Resolved resolved(OverheadLineEndpoint endpoint) {
        double y = endpoint.bone().startsWith(MESSENGER_BONE) ? 66 : 64;
        double z = endpoint.blockPos().getZ() + .5
                + (endpoint.bone().endsWith(OverheadSupportType.LEFT_SUFFIX) ? -.4
                : endpoint.bone().endsWith(OverheadSupportType.RIGHT_SUFFIX) ? .4 : 0);
        return new OverheadLineAnchors.Resolved(
                new Vec3(endpoint.blockPos().getX() + .5, y, z), null, 8, false);
    }

    private static OverheadLineConnection installed(OverheadLineEndpoint from, OverheadLineEndpoint to,
                                                     OverheadLineWireKind kind) {
        return new OverheadLineConnection(from, to, kind, kind.primaryMaterial(), false, WireDiameter.DEFAULT,
                new WireSpanSimulation.Installation(10, 0, List.of()));
    }

    private static WirePlacementPreview.Request request(OverheadLineWireKind kind, BlockPos aimedPos,
                                                         boolean aimedCompatible,
                                                         List<OverheadLineEndpoint> aimedCandidates,
                                                         boolean aimedExclusive,
                                                         WirePlacementPreview.Selection first,
                                                         List<OverheadLineEndpoint> firstCandidates,
                                                         boolean firstExclusive,
                                                         List<OverheadLineConnection> existing) {
        return new WirePlacementPreview.Request(kind, true, false, aimedPos, aimedCompatible, aimedCandidates,
                aimedExclusive, first, true, firstCandidates, firstExclusive,
                new WireConnectionRules.Index(existing), WirePlacementPreviewTest::resolved);
    }

    @Test
    void compositeArmCandidatesExposeOnlyTheHeldKindsAnchorFamily() {
        assertEquals(List.of("overheadlinewirepoint_left", "overheadlinewirepoint_right"),
                OverheadLineAnchors.armCandidates(P1, Level.OVERWORLD, OVERHEAD_LINE_WIRE,
                        OverheadSupportType.C.armCount()).stream().map(OverheadLineEndpoint::bone).toList());
        assertEquals(List.of("contactwirepoint_left", "contactwirepoint_right"),
                OverheadLineAnchors.armCandidates(P1, Level.OVERWORLD, ELECTRONIC_WIRE,
                        OverheadSupportType.C2.armCount()).stream().map(OverheadLineEndpoint::bone).toList());
    }

    @Test
    void firstTargetIsGreenWhenConnectableAndRedWhenIncompatibleOrFull() {
        var candidates = List.of(endpoint(P1, MESS_LEFT), endpoint(P1, MESS_RIGHT));
        var green = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P1, true, candidates, false,
                null, List.of(), false, List.of()));
        assertEquals(1, green.size());
        assertEquals(WirePlacementPreview.Color.GREEN, green.getFirst().color());
        assertEquals(MESS_LEFT, green.getFirst().endpoint().bone());

        var incompatible = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P1, false, candidates, false,
                null, List.of(), false, List.of()));
        assertEquals(WirePlacementPreview.Color.RED, incompatible.getFirst().color());

        var full = new ArrayList<OverheadLineConnection>();
        for (int i = 0; i < 8; i++) {
            full.add(installed(endpoint(P1, MESS_LEFT), endpoint(new BlockPos(100 + i, 64, 0), MESSENGER_BONE),
                    OVERHEAD_LINE_WIRE));
        }
        var red = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P1, true, candidates, false,
                null, List.of(), false, full));
        assertEquals(WirePlacementPreview.Color.RED, red.getFirst().color());
    }

    @Test
    void electronicWireUsesContactAnchorsAndOccupiedExclusiveSlotIsRed() {
        var candidates = List.of(endpoint(P1, CONTACT_LEFT), endpoint(P1, CONTACT_RIGHT));
        var free = WirePlacementPreview.markers(request(ELECTRONIC_WIRE, P1, true, candidates, true,
                null, List.of(), false, List.of()));
        assertEquals(1, free.size());
        assertEquals(WirePlacementPreview.Color.GREEN, free.getFirst().color());
        assertEquals(CONTACT_LEFT, free.getFirst().endpoint().bone());
        assertFalse(free.getFirst().endpoint().bone().startsWith(MESSENGER_BONE));

        // The occupied near slot must not be highlighted; the free far slot is the first-click target.
        var occupied = List.of(installed(endpoint(P1, CONTACT_LEFT),
                endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE));
        var freeFar = WirePlacementPreview.markers(request(ELECTRONIC_WIRE, P1, true, candidates, true,
                null, List.of(), false, occupied));
        assertEquals(1, freeFar.size());
        assertEquals(WirePlacementPreview.Color.GREEN, freeFar.getFirst().color());
        assertEquals(CONTACT_RIGHT, freeFar.getFirst().endpoint().bone());
        // When both exclusive slots are occupied the fallback candidate is shown red.
        var bothOccupied = List.of(
                installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE),
                installed(endpoint(P1, CONTACT_RIGHT), endpoint(new BlockPos(11, 64, 0), CONTACT_BONE), ELECTRONIC_WIRE));
        var red = WirePlacementPreview.markers(request(ELECTRONIC_WIRE, P1, true, candidates, true,
                null, List.of(), false, bothOccupied));
        assertEquals(1, red.size());
        assertEquals(WirePlacementPreview.Color.RED, red.getFirst().color());
        assertEquals(CONTACT_LEFT, red.getFirst().endpoint().bone());
    }

    @Test
    void firstClickSelectsTheSameFreeSlotAcrossPreviewServerAndSecondClick() {
        var candidates = List.of(endpoint(P1, CONTACT_LEFT), endpoint(P1, CONTACT_RIGHT));
        var occupied = List.of(installed(endpoint(P1, CONTACT_LEFT),
                endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE));
        // Preview before the first click: far slot is green because it is the selected free slot.
        var before = WirePlacementPreview.markers(request(ELECTRONIC_WIRE, P1, true, candidates, true,
                null, List.of(), false, occupied));
        assertEquals(CONTACT_RIGHT, before.getFirst().endpoint().bone());
        assertEquals(WirePlacementPreview.Color.GREEN, before.getFirst().color());

        // Server authoritative first selection uses the exact same free slot.
        var data = new cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData();
        for (var link : occupied) {
            assertEquals(cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.ADDED,
                    data.add(link, 8, 8));
        }
        var serverChosen = OverheadLineAnchors.retainOrAvailable(null, candidates, ELECTRONIC_WIRE, data, true);
        assertEquals(CONTACT_RIGHT, serverChosen.bone());
        assertEquals(before.getFirst().endpoint(), serverChosen);

        // Echoed yellow marker matches the selected free slot; second click green on the free remote.
        var first = new WirePlacementPreview.Selection(ELECTRONIC_WIRE, serverChosen);
        var aimed = List.of(endpoint(P2, CONTACT_BONE));
        var second = WirePlacementPreview.markers(request(ELECTRONIC_WIRE, P2, true, aimed, false,
                first, candidates, true, occupied));
        assertTrue(second.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.YELLOW
                && marker.endpoint().equals(endpoint(P1, CONTACT_RIGHT))));
        assertTrue(second.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.GREEN
                && marker.endpoint().equals(endpoint(P2, CONTACT_BONE))));

        // Server second-click endpoint and stored connection land on the same far slot.
        var secondChosen = OverheadLineAnchors.retainOrAvailable(endpoint(P1, CONTACT_RIGHT), candidates,
                ELECTRONIC_WIRE, data, true);
        assertEquals(endpoint(P1, CONTACT_RIGHT), secondChosen);
        var connection = installed(secondChosen, endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE);
        assertEquals(cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.ADDED,
                data.add(connection, 8, 8));
        assertEquals(endpoint(P1, CONTACT_RIGHT), connection.from().blockPos().equals(P1)
                ? connection.from() : connection.to());
    }

    @Test
    void firstSelectionIsYellowAndSecondCandidateFollowsRealAddValidation() {
        var first = new WirePlacementPreview.Selection(OVERHEAD_LINE_WIRE, endpoint(P1, MESS_LEFT));
        var firstCandidates = List.of(endpoint(P1, MESS_LEFT), endpoint(P1, MESS_RIGHT));
        var aimedCandidates = List.of(endpoint(P2, MESS_LEFT));

        var green = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P2, true, aimedCandidates, false,
                first, firstCandidates, false, List.of()));
        assertEquals(2, green.size());
        assertTrue(green.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.YELLOW
                && marker.endpoint().blockPos().equals(P1) && marker.endpoint().bone().equals(MESS_LEFT)));
        assertTrue(green.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.GREEN
                && marker.endpoint().blockPos().equals(P2)));

        var duplicate = List.of(installed(endpoint(P1, MESS_LEFT), endpoint(P2, MESS_LEFT), OVERHEAD_LINE_WIRE));
        var red = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P2, true, aimedCandidates, false,
                first, firstCandidates, false, duplicate));
        assertTrue(red.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.YELLOW));
        assertTrue(red.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.RED
                && marker.endpoint().blockPos().equals(P2)));

        var incompatibleAim = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P2, false,
                aimedCandidates, false, first, firstCandidates, false, List.of()));
        assertTrue(incompatibleAim.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.YELLOW));
        assertTrue(incompatibleAim.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.RED));
    }

    @Test
    void yellowDisappearsWhenSelectionClearsOrHeldWireKindChanges() {
        var aimedCandidates = List.of(endpoint(P2, MESS_LEFT));
        var cleared = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P2, true, aimedCandidates, false,
                null, List.of(), false, List.of()));
        assertEquals(1, cleared.size());
        assertEquals(WirePlacementPreview.Color.GREEN, cleared.getFirst().color());

        var otherKindFirst = new WirePlacementPreview.Selection(ELECTRONIC_WIRE, endpoint(P1, CONTACT_LEFT));
        var switched = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P2, true, aimedCandidates, false,
                otherKindFirst, List.of(), false, List.of()));
        assertTrue(switched.stream().noneMatch(marker -> marker.color() == WirePlacementPreview.Color.YELLOW));

        var unusable = new WirePlacementPreview.Request(OVERHEAD_LINE_WIRE, false, false, P2, true,
                aimedCandidates, false, new WirePlacementPreview.Selection(OVERHEAD_LINE_WIRE, endpoint(P1, MESS_LEFT)),
                true, List.of(), false, new WireConnectionRules.Index(List.of()), WirePlacementPreviewTest::resolved);
        assertTrue(WirePlacementPreview.markers(unusable).isEmpty());
    }

    @Test
    void sameSupportSecondClickNeverTurnsGreen() {
        var first = new WirePlacementPreview.Selection(OVERHEAD_LINE_WIRE, endpoint(P1, MESS_LEFT));
        var same = WirePlacementPreview.markers(request(OVERHEAD_LINE_WIRE, P1, true,
                List.of(endpoint(P1, MESS_LEFT), endpoint(P1, MESS_RIGHT)), false,
                first, List.of(endpoint(P1, MESS_LEFT), endpoint(P1, MESS_RIGHT)), false, List.of()));
        assertTrue(same.stream().anyMatch(marker -> marker.color() == WirePlacementPreview.Color.YELLOW));
        assertTrue(same.stream().noneMatch(marker -> marker.color() == WirePlacementPreview.Color.GREEN));
    }

    @Test
    void selectionPayloadRoundTripsAndClearsClientState() {
        var endpoint = new OverheadLineEndpoint(Level.OVERWORLD, P1, MESS_LEFT, null);
        var update = new WirePreviewNetwork.Update(endpoint, OVERHEAD_LINE_WIRE);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            WirePreviewNetwork.Update.CODEC.encode(buffer, update);
            assertEquals(update, WirePreviewNetwork.Update.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
            WirePreviewNetwork.Update.CODEC.encode(buffer, WirePreviewNetwork.Update.clear());
            var cleared = WirePreviewNetwork.Update.CODEC.decode(buffer);
            assertNull(cleared.endpoint());
            assertNull(cleared.kind());
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
        try {
            WirePreviewNetwork.applyClient(update);
            assertNotNull(WirePreviewNetwork.clientSelection());
            WirePreviewNetwork.applyClient(WirePreviewNetwork.Update.clear());
            assertNull(WirePreviewNetwork.clientSelection());
            WirePreviewNetwork.applyClient(update);
            WirePreviewNetwork.clearClient();
            assertNull(WirePreviewNetwork.clientSelection());
        } finally {
            WirePreviewNetwork.clearClient();
        }
    }
    @Test
    void steelUsesBothTargetsAndSupportCapacity() {
        var steel = OverheadLineWireKind.STEEL_STRING;
        var lower = endpoint(P2, CONTACT_BONE);
        var upper = endpoint(P2, MESSENGER_BONE);
        for (var start : List.of(CONTACT_BONE, MESSENGER_BONE)) {
            var first = endpoint(P1, start);
            for (var target : List.of(lower, upper)) {
                var ordered = OverheadLineAnchors.orderByEye(List.of(lower, upper),
                        List.of(resolved(lower).primary(), resolved(upper).primary()), resolved(target).primary());
                var markers = WirePlacementPreview.markers(request(steel, P2, true, ordered, false,
                        new WirePlacementPreview.Selection(steel, first), List.of(first), false, List.of()));
                assertEquals(first, markers.getFirst().endpoint());
                assertEquals(target, markers.getLast().endpoint());
                assertEquals(WirePlacementPreview.Color.GREEN, markers.getLast().color());
            }
            var existing = installed(first, lower, steel);
            var next = installed(first, endpoint(P2.east(10), MESSENGER_BONE), steel);
            assertEquals("ADDED", WireConnectionRules.checkAdd(List.of(existing), next, 2, 2, false, false).name());
            assertEquals("FROM_FULL", WireConnectionRules.checkAdd(List.of(existing), next, 1, 2, false, false).name());
        }
    }
}
