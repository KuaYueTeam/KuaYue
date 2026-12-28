package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.CONTACT_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.MESSENGER_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.ELECTRONIC_WIRE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE;
import static org.junit.jupiter.api.Assertions.*;

class WirePairsTest {
    private static final BlockPos P1 = new BlockPos(0, 64, 0);
    private static final BlockPos P2 = new BlockPos(10, 64, 0);
    private static final String MESSENGER_LEFT = OverheadSupportType.armBone(MESSENGER_BONE, 0);
    private static final String MESSENGER_RIGHT = OverheadSupportType.armBone(MESSENGER_BONE, 1);
    private static final String CONTACT_LEFT = OverheadSupportType.armBone(CONTACT_BONE, 0);
    private static final String CONTACT_RIGHT = OverheadSupportType.armBone(CONTACT_BONE, 1);

    private static OverheadLineEndpoint endpoint(BlockPos pos, String bone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, bone, null);
    }

    private static OverheadLineConnection installed(OverheadLineEndpoint from, OverheadLineEndpoint to,
                                                     OverheadLineWireKind kind) {
        return new OverheadLineConnection(from, to, kind, kind.primaryMaterial(), false, 0.016,
                new WireSpanSimulation.Installation(10, 0, List.of()));
    }

    private static Map<OverheadLineConnection, OverheadLineConnection> match(
            OverheadLineConnection... links) {
        return WirePairs.match(List.of(links));
    }

    @Test
    void steelCanBeEitherMemberOfADropperPair() {
        var steel = OverheadLineWireKind.STEEL_STRING;
        for (var topKind : List.of(OVERHEAD_LINE_WIRE, steel)) {
            for (var bottomKind : List.of(ELECTRONIC_WIRE, steel)) {
                var top = installed(endpoint(P1, MESSENGER_LEFT), endpoint(P2, MESSENGER_LEFT), topKind);
                var bottom = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_LEFT), bottomKind);
                assertEquals(Map.of(top, bottom), match(top, bottom));
            }
        }
    }

    @Test
    void steelAndElectricShareExclusiveSlotsInBothDirections() {
        var first = endpoint(P1, OverheadLineAnchors.ELECTRONIC_BONE);
        var second = endpoint(P1, OverheadLineAnchors.ELECTRONIC_SECOND_BONE);
        var steel = OverheadLineWireKind.STEEL_STRING;
        for (var kind : List.of(steel, ELECTRONIC_WIRE)) {
            var other = kind == steel ? ELECTRONIC_WIRE : steel;
            var existing = List.of(installed(first, endpoint(P2, CONTACT_BONE), kind));
            var index = new WireConnectionRules.Index(existing);
            assertFalse(WireConnectionRules.canAcceptAnchor(index, first, other, 8, true));
            assertTrue(WireConnectionRules.canAcceptAnchor(index, first, other, 8, false));
            assertEquals(second, OverheadLineAnchors.retainOrAvailable(first, List.of(first, second), other, index, true));
            var next = installed(first, endpoint(P2, MESSENGER_BONE), other);
            assertEquals("FROM_FULL", WireConnectionRules.checkAdd(index, next, 8, 8, true, false).name());
        }
    }

    @Test
    void compositeArmContactSpansAreRecognizedAsContactWires() {
        var left = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_LEFT), ELECTRONIC_WIRE);
        var right = installed(endpoint(P1, CONTACT_RIGHT), endpoint(P2, CONTACT_RIGHT), ELECTRONIC_WIRE);
        var mixed = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_RIGHT), ELECTRONIC_WIRE);
        var bare = installed(endpoint(P1, CONTACT_BONE), endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE);
        var electronic = installed(endpoint(P1, OverheadLineAnchors.ELECTRONIC_BONE),
                endpoint(P2, OverheadLineAnchors.ELECTRONIC_BONE), ELECTRONIC_WIRE);
        var messenger = installed(endpoint(P1, MESSENGER_LEFT), endpoint(P2, MESSENGER_LEFT), OVERHEAD_LINE_WIRE);
        assertTrue(WirePairs.contact(left));
        assertTrue(WirePairs.contact(right));
        assertTrue(WirePairs.contact(mixed), "each end selects its own arm");
        assertTrue(WirePairs.contact(bare));
        assertFalse(WirePairs.contact(electronic));
        assertFalse(WirePairs.contact(messenger));
    }

    @Test
    void cToCAndC2ToC2PairEachArmWithItsOwnMessengerAndContact() {
        for (int hanger : new int[]{0, 1}) {
            String messenger = hanger == 0 ? MESSENGER_LEFT : MESSENGER_RIGHT;
            String contact = hanger == 0 ? CONTACT_LEFT : CONTACT_RIGHT;
            var top = installed(endpoint(P1, messenger), endpoint(P2, messenger), OVERHEAD_LINE_WIRE);
            var bottom = installed(endpoint(P1, contact), endpoint(P2, contact), ELECTRONIC_WIRE);
            assertEquals(Map.of(top, bottom), match(top, bottom), "hanger " + hanger);
        }
        var topLeft = installed(endpoint(P1, MESSENGER_LEFT), endpoint(P2, MESSENGER_LEFT), OVERHEAD_LINE_WIRE);
        var topRight = installed(endpoint(P1, MESSENGER_RIGHT), endpoint(P2, MESSENGER_RIGHT), OVERHEAD_LINE_WIRE);
        var bottomLeft = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_LEFT), ELECTRONIC_WIRE);
        var bottomRight = installed(endpoint(P1, CONTACT_RIGHT), endpoint(P2, CONTACT_RIGHT), ELECTRONIC_WIRE);
        assertEquals(Map.of(topLeft, bottomLeft, topRight, bottomRight),
                match(topLeft, topRight, bottomLeft, bottomRight));
    }

    @Test
    void crossArmAndMixedArmSpansOnTheSamePair() {
        var topLeft = installed(endpoint(P1, MESSENGER_LEFT), endpoint(P2, MESSENGER_LEFT), OVERHEAD_LINE_WIRE);
        var bottomRight = installed(endpoint(P1, CONTACT_RIGHT), endpoint(P2, CONTACT_RIGHT), ELECTRONIC_WIRE);
        assertEquals(Map.of(topLeft, bottomRight), match(topLeft, bottomRight),
                "both ends may use different arms on the same support pair");
        var topMixed = installed(endpoint(P1, MESSENGER_LEFT), endpoint(P2, MESSENGER_RIGHT), OVERHEAD_LINE_WIRE);
        var bottomLeft = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_LEFT), ELECTRONIC_WIRE);
        var bottomMixed = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_RIGHT), ELECTRONIC_WIRE);
        assertEquals(Map.of(topMixed, bottomLeft), match(topMixed, bottomLeft),
                "one end matching an arm is enough for the same support pair");
        assertEquals(Map.of(topMixed, bottomMixed), match(topMixed, bottomLeft, bottomMixed),
                "exact same-arm pairing wins before the remaining cross-arm contact");
    }

    @Test
    void mixedPlainAndCompositeSpansPairOnEachEndsSelectedAnchor() {
        var top = installed(endpoint(P1, MESSENGER_LEFT), endpoint(P2, MESSENGER_BONE), OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE);
        assertEquals(Map.of(top, bottom), match(top, bottom));
        var wrongArm = installed(endpoint(P1, CONTACT_RIGHT), endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE);
        assertEquals(Map.of(top, wrongArm), match(top, wrongArm),
                "a single C hanger can pair cross-arm with a plain support end");
        var topPlain = installed(endpoint(P1, MESSENGER_BONE), endpoint(P2, MESSENGER_BONE), OVERHEAD_LINE_WIRE);
        var bottomSuffixed = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE);
        assertEquals(Map.of(topPlain, bottomSuffixed), match(topPlain, bottomSuffixed),
                "plain/arm mixed spans still pair one-to-one");
    }

    @Test
    void crossArmPairingIsOneToOneAndPrefersClosestAnchorsOnTies() {
        var topLeft = installed(endpoint(P1, MESSENGER_LEFT), endpoint(P2, MESSENGER_LEFT), OVERHEAD_LINE_WIRE);
        var topRight = installed(endpoint(P1, MESSENGER_RIGHT), endpoint(P2, MESSENGER_RIGHT), OVERHEAD_LINE_WIRE);
        var contactLeft = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_LEFT), ELECTRONIC_WIRE);
        var contactRight = installed(endpoint(P1, CONTACT_RIGHT), endpoint(P2, CONTACT_RIGHT), ELECTRONIC_WIRE);
        // Two parallel same-arm sets must never cross-pair.
        assertEquals(Map.of(topLeft, contactLeft, topRight, contactRight),
                match(topLeft, topRight, contactLeft, contactRight));
        // One contact can only be consumed by one messenger; the exact same-arm match wins.
        assertEquals(Map.of(topLeft, contactLeft), match(topLeft, topLeft, contactLeft));
        assertEquals(Map.of(topLeft, contactLeft), match(topLeft, contactRight, contactLeft));
        // Two equal-score cross-arm candidates: use the resolver's closest anchor positions.
        var bottomLeftRight = installed(endpoint(P1, CONTACT_LEFT), endpoint(P2, CONTACT_RIGHT), ELECTRONIC_WIRE);
        var bottomRightLeft = installed(endpoint(P1, CONTACT_RIGHT), endpoint(P2, CONTACT_LEFT), ELECTRONIC_WIRE);
        WirePairs.AnchorResolver resolver = (endpoint, kind) -> {
            boolean left = endpoint.bone().endsWith("_left");
            if (kind == OVERHEAD_LINE_WIRE) {
                return new Vec3(endpoint.blockPos().getX(), 1, 0);
            }
            boolean first = endpoint.blockPos().equals(P1);
            if (first && left) return new Vec3(0, 0, 0);
            if (!first && !left) return new Vec3(10, 0, 0.1);
            return new Vec3(endpoint.blockPos().getX(), 0, 3);
        };
        assertEquals(Map.of(topLeft, bottomLeftRight),
                WirePairs.match(List.of(topLeft, bottomLeftRight, bottomRightLeft), resolver));
        // A different support pair must never pair, even when the arm suffixes match.
        var topOther = installed(endpoint(P1, MESSENGER_LEFT), endpoint(new BlockPos(11, 64, 0), MESSENGER_LEFT),
                OVERHEAD_LINE_WIRE);
        assertTrue(WirePairs.match(List.of(topOther, contactLeft)).isEmpty());
    }

    @Test
    void plainPlainPairingAndOrderingStayUnchanged() {
        var top = installed(endpoint(P1, MESSENGER_BONE), endpoint(P2, MESSENGER_BONE), OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(P1, CONTACT_BONE), endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE);
        assertEquals(Map.of(top, bottom), match(top, bottom));
        // Connections canonicalize from/to by position; reversed construction still keys the same span.
        var reversedBottom = installed(endpoint(P2, CONTACT_BONE), endpoint(P1, CONTACT_BONE), ELECTRONIC_WIRE);
        assertEquals(Map.of(top, reversedBottom), match(top, reversedBottom));
        var wrongPosition = installed(endpoint(P1, CONTACT_BONE), endpoint(new BlockPos(11, 64, 0), CONTACT_BONE),
                ELECTRONIC_WIRE);
        assertTrue(match(top, wrongPosition).isEmpty(), "positions must match");
    }

    @Test
    void combinedMessengerContactSpanIsNotTreatedAsPairChild() {
        var combined = new OverheadLineConnection(
                new OverheadLineEndpoint(Level.OVERWORLD, P1, MESSENGER_BONE, CONTACT_BONE),
                new OverheadLineEndpoint(Level.OVERWORLD, P2, MESSENGER_BONE, CONTACT_BONE),
                OVERHEAD_LINE_WIRE, OverheadLineMaterial.MESSENGER, false, 0.016,
                new WireSpanSimulation.Installation(10, 10, List.of()));
        var standaloneContact = installed(endpoint(P1, CONTACT_BONE), endpoint(P2, CONTACT_BONE), ELECTRONIC_WIRE);
        assertTrue(match(combined, standaloneContact).isEmpty(),
                "combined spans already render their own contact wire and droppers");
    }
}
