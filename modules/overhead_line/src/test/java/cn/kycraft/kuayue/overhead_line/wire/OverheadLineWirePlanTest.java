package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.CONTACT_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.MESSENGER_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.ELECTRONIC_WIRE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE;
import static org.junit.jupiter.api.Assertions.*;

class OverheadLineWirePlanTest {
    private static final BlockPos C1 = new BlockPos(0, 64, 0);
    private static final BlockPos C2 = new BlockPos(12, 64, 0);
    private static final BlockPos A = new BlockPos(24, 64, 0);

    private static OverheadLineEndpoint endpoint(BlockPos pos, String bone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, bone, null);
    }

    private static OverheadLineAnchors.Resolved resolve(ModelledOverheadSupportBlock block, BlockPos pos, String bone) {
        return resolve(block, pos, bone, null);
    }

    private static OverheadLineAnchors.Resolved resolve(ModelledOverheadSupportBlock block, BlockPos pos,
                                                        String bone, @org.jetbrains.annotations.Nullable String contactBone) {
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        return OverheadLineAnchors.resolveEdited(block, pos, state,
                new OverheadLineEndpoint(Level.OVERWORLD, pos, bone, contactBone), OverheadSupportAdjustment.ZERO);
    }

    private static OverheadLineAnchors.Resolved resolve(ModelledOverheadSupportBlock block, BlockPos pos,
                                                        OverheadLineEndpoint endpoint) {
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        return OverheadLineAnchors.resolveEdited(block, pos, state, endpoint, OverheadSupportAdjustment.ZERO);
    }

    private static OverheadLineConnection installed(OverheadLineEndpoint from, OverheadLineEndpoint to,
                                                     OverheadLineAnchors.Resolved fromResolved,
                                                     OverheadLineAnchors.Resolved toResolved,
                                                     OverheadLineWireKind kind) {
        var material = kind.primaryMaterial();
        var installation = OverheadLineAnchors.Span.between(fromResolved, toResolved).install(material);
        return new OverheadLineConnection(from, to, kind, material, false, WireDiameter.DEFAULT, installation);
    }

    private static void assertMessengerPlan(OverheadLineConnection top,
                                            OverheadLineAnchors.Resolved from, OverheadLineAnchors.Resolved to) {
        var plan = OverheadLineWirePlan.of(top, from, to);
        assertNotNull(plan, "cross-arm messenger must still have a render plan");
        assertFalse(plan.pins().railway());
        assertNull(plan.pins().contactFrom());
        assertNull(plan.pins().contactTo());
        assertEquals(from.primary(), plan.pins().from());
        assertEquals(to.primary(), plan.pins().to());
        assertEquals(OverheadLineMaterial.MESSENGER, plan.material());
        assertEquals(top.installation(), plan.installation());
    }

    @Test
    void messengerSpanRendersIndependentlyWhenBothEndsUseDifferentArms() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var c2Block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C2.blockId());
        for (var pair : List.of(new ModelledOverheadSupportBlock[]{cBlock, cBlock},
                new ModelledOverheadSupportBlock[]{c2Block, c2Block})) {
            var topFrom = resolve(pair[0], C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
            var topTo = resolve(pair[1], C2, OverheadSupportType.armBone(MESSENGER_BONE, 0));
            var bottomFrom = resolve(pair[0], C1, OverheadSupportType.armBone(CONTACT_BONE, 1));
            var bottomTo = resolve(pair[1], C2, OverheadSupportType.armBone(CONTACT_BONE, 1));
            var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                    endpoint(C2, OverheadSupportType.armBone(MESSENGER_BONE, 0)), topFrom, topTo, OVERHEAD_LINE_WIRE);
            var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 1)),
                    endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 1)), bottomFrom, bottomTo, ELECTRONIC_WIRE);
            assertMessengerPlan(top, topFrom, topTo);
            assertNotNull(OverheadLineWirePlan.of(bottom, bottomFrom, bottomTo));
            assertEquals(java.util.Map.of(top, bottom), WirePairs.match(List.of(top, bottom)),
                    "opposite arms on the same support pair still receive droppers");
        }
    }

    @Test
    void messengerSpanRendersWhenOnlyOneEndUsesADifferentArm() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var topFrom = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var topTo = resolve(cBlock, C2, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var bottomFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 1));
        var bottomTo = resolve(cBlock, C2, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(MESSENGER_BONE, 0)), topFrom, topTo, OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 1)),
                endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 0)), bottomFrom, bottomTo, ELECTRONIC_WIRE);
        assertMessengerPlan(top, topFrom, topTo);
        assertNotNull(OverheadLineWirePlan.of(bottom, bottomFrom, bottomTo));
        assertEquals(java.util.Map.of(top, bottom), WirePairs.match(List.of(top, bottom)),
                "one cross-arm end still pairs on the same support pair");
    }

    @Test
    void messengerSpanRendersAcrossCompositeAndPlainSupportWithDifferentArms() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var aBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.A1.blockId());
        var topFrom = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var topTo = resolve(aBlock, A, MESSENGER_BONE);
        var bottomFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 1));
        var bottomTo = resolve(aBlock, A, CONTACT_BONE);
        var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                endpoint(A, MESSENGER_BONE), topFrom, topTo, OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 1)),
                endpoint(A, CONTACT_BONE), bottomFrom, bottomTo, ELECTRONIC_WIRE);
        assertMessengerPlan(top, topFrom, topTo);
        assertSingleCablePlan(bottom, bottomFrom, bottomTo, OverheadLineMaterial.ELECTRONIC,
                bottomFrom.primary(), bottomTo.primary());
        assertEquals(java.util.Map.of(top, bottom), WirePairs.match(List.of(top, bottom)));
        // Reverse arm orientation: messenger on C right arm, contact on C left arm.
        var topFromRight = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 1));
        var bottomFromLeft = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var topRight = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 1)),
                endpoint(A, MESSENGER_BONE), topFromRight, topTo, OVERHEAD_LINE_WIRE);
        var bottomLeft = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 0)),
                endpoint(A, CONTACT_BONE), bottomFromLeft, bottomTo, ELECTRONIC_WIRE);
        assertSingleCablePlan(topRight, topFromRight, topTo, OverheadLineMaterial.MESSENGER,
                topFromRight.primary(), topTo.primary());
        assertSingleCablePlan(bottomLeft, bottomFromLeft, bottomTo, OverheadLineMaterial.ELECTRONIC,
                bottomFromLeft.primary(), bottomTo.primary());
        assertEquals(java.util.Map.of(topRight, bottomLeft), WirePairs.match(List.of(topRight, bottomLeft)));
    }

    @Test
    void sameArmCompositeSpanStillPairsAndRenders() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var topFrom = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var topTo = resolve(cBlock, C2, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var bottomFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var bottomTo = resolve(cBlock, C2, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var top = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(MESSENGER_BONE, 0)), topFrom, topTo, OVERHEAD_LINE_WIRE);
        var bottom = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 0)), bottomFrom, bottomTo, ELECTRONIC_WIRE);
        assertMessengerPlan(top, topFrom, topTo);
        assertEquals(java.util.Map.of(top, bottom), WirePairs.match(List.of(top, bottom)));
    }
    private static void assertSingleCablePlan(OverheadLineConnection link,
                                              OverheadLineAnchors.Resolved from, OverheadLineAnchors.Resolved to,
                                              OverheadLineMaterial material, Vec3 fromAnchor, Vec3 toAnchor) {
        var plan = OverheadLineWirePlan.of(link, from, to);
        assertNotNull(plan, "cross-arm " + link.kind() + " must have a render plan");
        assertFalse(plan.pins().railway(), "split wires are single-cable plans");
        assertNull(plan.pins().contactFrom());
        assertNull(plan.pins().contactTo());
        assertEquals(fromAnchor, plan.pins().from());
        assertEquals(toAnchor, plan.pins().to());
        assertEquals(material, plan.material());
        assertEquals(link.installation(), plan.installation());
        assertEquals(1, plan.cables().size());
        var cable = plan.cables().getFirst();
        assertFalse(cable.contact());
        assertEquals(fromAnchor, cable.from());
        assertEquals(toAnchor, cable.to());
        assertEquals(material, cable.material());
        assertGeometryMatches(plan.pins(), plan.installation(), plan.material());
    }

    private static void assertGeometryMatches(WireSpanSimulation.Endpoints pins,
                                              WireSpanSimulation.Installation installation,
                                              OverheadLineMaterial material) {
        var span = new WireSpanSimulation(pins, installation, material, false);
        for (int tick = 0; tick < 4; tick++) span.tick(pins);
        var geometry = span.interpolate(1);
        assertFalse(geometry.primary().isEmpty());
        assertVec(geometry.primary().getFirst(), pins.from());
        assertVec(geometry.primary().getLast(), pins.to());
        if (pins.railway()) {
            assertFalse(geometry.contact().isEmpty());
            assertVec(geometry.contact().getFirst(), pins.contactFrom());
            assertVec(geometry.contact().getLast(), pins.contactTo());
        } else {
            assertTrue(geometry.contact().isEmpty());
            assertTrue(geometry.droppers().isEmpty());
        }
    }

    private static void assertVec(Vec3 actual, Vec3 expected) {
        assertEquals(0, actual.distanceTo(expected), 1.0e-6, actual + " != " + expected);
    }

    @Test
    void crossArmMessengerAndContactPlansCarryBothCablesAndPerArmAnchors() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var c2Block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C2.blockId());
        for (var pair : List.of(new ModelledOverheadSupportBlock[]{cBlock, cBlock},
                new ModelledOverheadSupportBlock[]{cBlock, c2Block},
                new ModelledOverheadSupportBlock[]{c2Block, c2Block})) {
            for (int messengerFromArm = 0; messengerFromArm < 2; messengerFromArm++) {
                for (int contactFromArm = 0; contactFromArm < 2; contactFromArm++) {
                    if (messengerFromArm == contactFromArm) continue;
                    String messengerFromBone = OverheadSupportType.armBone(MESSENGER_BONE, messengerFromArm);
                    String messengerToBone = OverheadSupportType.armBone(MESSENGER_BONE, 1 - messengerFromArm);
                    String contactFromBone = OverheadSupportType.armBone(CONTACT_BONE, contactFromArm);
                    String contactToBone = OverheadSupportType.armBone(CONTACT_BONE, 1 - contactFromArm);
                    var topFrom = resolve(pair[0], C1, messengerFromBone);
                    var topTo = resolve(pair[1], C2, messengerToBone);
                    var bottomFrom = resolve(pair[0], C1, contactFromBone);
                    var bottomTo = resolve(pair[1], C2, contactToBone);
                    var top = installed(endpoint(C1, messengerFromBone), endpoint(C2, messengerToBone),
                            topFrom, topTo, OVERHEAD_LINE_WIRE);
                    var bottom = installed(endpoint(C1, contactFromBone), endpoint(C2, contactToBone),
                            bottomFrom, bottomTo, ELECTRONIC_WIRE);
                    assertSingleCablePlan(top, topFrom, topTo, OverheadLineMaterial.MESSENGER,
                            topFrom.primary(), topTo.primary());
                    assertSingleCablePlan(bottom, bottomFrom, bottomTo, OverheadLineMaterial.ELECTRONIC,
                            bottomFrom.primary(), bottomTo.primary());
                    assertEquals(java.util.Map.of(top, bottom), WirePairs.match(List.of(top, bottom)),
                            "cross-arm " + pair[0] + "/" + pair[1] + " must pair for droppers");
                }
            }
        }
    }

    @Test
    void crossArmPlanIsIndependentOfInstallationOrderAndSingleWirePresence() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var c2Block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C2.blockId());
        String messengerLeft = OverheadSupportType.armBone(MESSENGER_BONE, 0);
        String messengerRight = OverheadSupportType.armBone(MESSENGER_BONE, 1);
        String contactLeft = OverheadSupportType.armBone(CONTACT_BONE, 0);
        String contactRight = OverheadSupportType.armBone(CONTACT_BONE, 1);
        // Reversed endpoint order still canonicalizes to the same stored peers and exact anchors.
        var reversedTop = installed(endpoint(C2, messengerRight), endpoint(C1, messengerLeft),
                resolve(c2Block, C2, messengerRight), resolve(cBlock, C1, messengerLeft), OVERHEAD_LINE_WIRE);
        assertSingleCablePlan(reversedTop, resolve(cBlock, C1, messengerLeft), resolve(c2Block, C2, messengerRight),
                OverheadLineMaterial.MESSENGER,
                resolve(cBlock, C1, messengerLeft).primary(), resolve(c2Block, C2, messengerRight).primary());
        var reversedBottom = installed(endpoint(C2, contactLeft), endpoint(C1, contactRight),
                resolve(c2Block, C2, contactLeft), resolve(cBlock, C1, contactRight), ELECTRONIC_WIRE);
        assertSingleCablePlan(reversedBottom, resolve(cBlock, C1, contactRight), resolve(c2Block, C2, contactLeft),
                OverheadLineMaterial.ELECTRONIC,
                resolve(cBlock, C1, contactRight).primary(), resolve(c2Block, C2, contactLeft).primary());
        // A lone cross-arm wire gets the same complete plan as when its counterpart exists.
        assertSingleCablePlan(reversedTop, resolve(cBlock, C1, messengerLeft), resolve(c2Block, C2, messengerRight),
                OverheadLineMaterial.MESSENGER,
                resolve(cBlock, C1, messengerLeft).primary(), resolve(c2Block, C2, messengerRight).primary());
        assertTrue(WirePairs.match(List.of(reversedTop)).isEmpty());
        assertTrue(WirePairs.match(List.of(reversedBottom)).isEmpty());
    }

    @Test
    void combinedCrossArmPlanExposesBothMessengerAndContactCables() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        String messengerLeft = OverheadSupportType.armBone(MESSENGER_BONE, 0);
        String messengerRight = OverheadSupportType.armBone(MESSENGER_BONE, 1);
        String contactLeft = OverheadSupportType.armBone(CONTACT_BONE, 0);
        String contactRight = OverheadSupportType.armBone(CONTACT_BONE, 1);
        var fromEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, C1, messengerLeft, contactRight);
        var toEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, C2, messengerRight, contactLeft);
        var from = resolve(cBlock, C1, fromEndpoint);
        var to = resolve(cBlock, C2, toEndpoint);
        var connection = installed(fromEndpoint, toEndpoint, from, to, OVERHEAD_LINE_WIRE);
        var plan = OverheadLineWirePlan.of(connection, from, to);
        assertNotNull(plan);
        assertTrue(plan.pins().railway());
        assertEquals(2, plan.cables().size());
        var messenger = plan.cables().get(0);
        var contact = plan.cables().get(1);
        assertFalse(messenger.contact());
        assertTrue(contact.contact());
        assertEquals(OverheadLineMaterial.MESSENGER, messenger.material());
        assertEquals(OverheadLineMaterial.CONTACT, contact.material());
        assertVec(messenger.from(), from.primary());
        assertVec(messenger.to(), to.primary());
        assertVec(contact.from(), from.contact());
        assertVec(contact.to(), to.contact());
        assertGeometryMatches(plan.pins(), plan.installation(), plan.material());
        assertTrue(WirePairs.match(List.of(connection)).isEmpty(),
                "combined spans draw their own cables and never enter the same-arm pairing map");
    }

    @Test
    void crossArmPairedSpansProduceDroppersEndingOnBothCurves() {
        var cBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var c2Block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C2.blockId());
        var topFrom = resolve(cBlock, C1, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var topTo = resolve(c2Block, C2, OverheadSupportType.armBone(MESSENGER_BONE, 0));
        var bottomFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 1));
        var bottomTo = resolve(c2Block, C2, OverheadSupportType.armBone(CONTACT_BONE, 1));
        var topLink = installed(endpoint(C1, OverheadSupportType.armBone(MESSENGER_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(MESSENGER_BONE, 0)), topFrom, topTo, OVERHEAD_LINE_WIRE);
        var bottomLink = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 1)),
                endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 1)), bottomFrom, bottomTo, ELECTRONIC_WIRE);
        assertEquals(java.util.Map.of(topLink, bottomLink), WirePairs.match(List.of(topLink, bottomLink)));
        var topPlan = OverheadLineWirePlan.of(topLink, topFrom, topTo);
        var bottomPlan = OverheadLineWirePlan.of(bottomLink, bottomFrom, bottomTo);
        assertNotNull(topPlan);
        assertNotNull(bottomPlan);
        var topSpan = new WireSpanSimulation(topPlan.pins(), topPlan.installation(), topPlan.material(), false);
        var bottomSpan = new WireSpanSimulation(bottomPlan.pins(), bottomPlan.installation(), bottomPlan.material(), false);
        var topCurve = topSpan.interpolate(1).primary();
        var bottomCurve = bottomSpan.interpolate(1).primary();
        var segments = WireDroppers.segments(topCurve, bottomCurve);
        assertFalse(segments.isEmpty(), "cross-arm pairing must produce droppers");
        for (var segment : segments) {
            assertTrue(distToCurve(segment.from(), topCurve) < 1.0e-5, "dropper start must sit on messenger curve");
            assertTrue(distToCurve(segment.to(), bottomCurve) < 1.0e-5, "dropper end must sit on contact curve");
            // The two arms are laterally offset, so the dropper must follow the two real curves.
            assertTrue(Math.abs(segment.from().z - segment.to().z) > 0.5,
                    "cross-arm dropper must span the lateral arm offset, not assume shared x/z");
        }
        var sameArmFrom = resolve(cBlock, C1, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var sameArmTo = resolve(c2Block, C2, OverheadSupportType.armBone(CONTACT_BONE, 0));
        var sameArmLink = installed(endpoint(C1, OverheadSupportType.armBone(CONTACT_BONE, 0)),
                endpoint(C2, OverheadSupportType.armBone(CONTACT_BONE, 0)), sameArmFrom, sameArmTo, ELECTRONIC_WIRE);
        var sameArmPlan = OverheadLineWirePlan.of(sameArmLink, sameArmFrom, sameArmTo);
        assertNotNull(sameArmPlan);
        var sameArmSpan = new WireSpanSimulation(sameArmPlan.pins(), sameArmPlan.installation(), sameArmPlan.material(), false);
        var sameArmCurve = sameArmSpan.interpolate(1).primary();
        var sameArmSegments = WireDroppers.segments(topCurve, sameArmCurve);
        assertFalse(sameArmSegments.isEmpty());
        for (var segment : sameArmSegments) {
            assertEquals(segment.from().z, segment.to().z, 1.0e-4,
                    "same-arm droppers remain vertically aligned");
        }
    }

    private static double distToCurve(Vec3 point, List<Vec3> curve) {
        double best = Double.POSITIVE_INFINITY;
        for (int i = 1; i < curve.size(); i++) {
            var a = curve.get(i - 1);
            var b = curve.get(i);
            var ab = b.subtract(a);
            double lengthSq = ab.lengthSqr();
            double t = lengthSq < 1.0e-12 ? 0 : Math.clamp(point.subtract(a).dot(ab) / lengthSq, 0, 1);
            double distance = point.distanceTo(a.add(ab.scale(t)));
            if (distance < best) best = distance;
        }
        return best;
    }

}
