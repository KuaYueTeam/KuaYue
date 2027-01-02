package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustments;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportPose;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator.Outcome;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator.Replacement;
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

class OverheadLineCompositeAnchorsTest {
    private static final BlockPos C_POS = new BlockPos(0, 64, 0);
    private static final BlockPos REMOTE_POS = new BlockPos(10, 64, 0);
    private static final String LEFT_PRIMARY = OverheadSupportType.armBone(MESSENGER_BONE, 0);
    private static final String RIGHT_PRIMARY = OverheadSupportType.armBone(MESSENGER_BONE, 1);
    private static final String LEFT_CONTACT = OverheadSupportType.armBone(CONTACT_BONE, 0);
    private static final String RIGHT_CONTACT = OverheadSupportType.armBone(CONTACT_BONE, 1);

    private static OverheadLineEndpoint endpoint(BlockPos pos, String bone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, bone, null);
    }

    private static OverheadLineConnection installed(OverheadLineEndpoint from, OverheadLineEndpoint to,
                                                     OverheadLineWireKind kind, double primaryLength,
                                                     double contactLength) {
        return new OverheadLineConnection(from, to, kind, kind.primaryMaterial(), false, 0.016,
                new WireSpanSimulation.Installation(primaryLength, contactLength, List.of()));
    }

    @Test
    void candidatesOrderByEyeWithStableTies() {
        var left = endpoint(C_POS, LEFT_PRIMARY);
        var right = endpoint(C_POS, RIGHT_PRIMARY);
        var leftPoint = new Vec3(0, 66, 0.5);
        var rightPoint = new Vec3(0, 66, -0.5);
        assertEquals(List.of(right, left), OverheadLineAnchors.orderByEye(List.of(left, right),
                List.of(leftPoint, rightPoint), new Vec3(50, 66, -10)));
        assertEquals(List.of(left, right), OverheadLineAnchors.orderByEye(List.of(left, right),
                List.of(leftPoint, rightPoint), new Vec3(50, 66, 10)));
        assertEquals(List.of(left, right), OverheadLineAnchors.orderByEye(List.of(left, right),
                List.of(leftPoint, rightPoint), null), "no eye keeps declared left-right order");
        assertEquals(List.of(left, right), OverheadLineAnchors.orderByEye(List.of(left, right),
                List.of(leftPoint, rightPoint), leftPoint.add(rightPoint).scale(.5)), "ties stay stable");
        assertThrows(IllegalArgumentException.class, () -> OverheadLineAnchors.orderByEye(
                List.of(left, right), List.of(leftPoint), null));
    }

    @Test
    void secondClickKeepsFirstHangerOrFallsBackToAvailableArm() {
        var left = endpoint(C_POS, LEFT_PRIMARY);
        var right = endpoint(C_POS, RIGHT_PRIMARY);
        var candidates = List.of(left, right);
        var remote = endpoint(REMOTE_POS, MESSENGER_BONE);
        var data = new OverheadLineSavedData();
        assertEquals(OverheadLineSavedData.AddResult.ADDED,
                data.add(installed(right, remote, OVERHEAD_LINE_WIRE, 10, 0), 8, 8));
        // Occupied right anchor forces another arm when slots are exclusive.
        assertEquals(left, OverheadLineAnchors.retainOrAvailable(right, candidates,
                OVERHEAD_LINE_WIRE, data, true));
        // Non-exclusive selection keeps the hanger chosen by the first click.
        assertEquals(right, OverheadLineAnchors.retainOrAvailable(right, candidates,
                OVERHEAD_LINE_WIRE, data, false));
        // A free stored selection is kept without reordering to the other arm.
        assertEquals(right, OverheadLineAnchors.retainOrAvailable(right, candidates,
                OVERHEAD_LINE_WIRE, new OverheadLineSavedData(), true));
        // If the stored anchor is no longer offered, fall back to the first available candidate.
        assertEquals(left, OverheadLineAnchors.retainOrAvailable(remote, candidates,
                OVERHEAD_LINE_WIRE, data, true));
        // Both occupied: authoritative add later reports the capacity outcome with a valid endpoint.
        var electronicLeft = endpoint(C_POS, LEFT_CONTACT);
        var electronicRight = endpoint(C_POS, RIGHT_CONTACT);
        assertEquals(OverheadLineSavedData.AddResult.ADDED, data.add(installed(
                electronicLeft, endpoint(REMOTE_POS, MESSENGER_BONE), ELECTRONIC_WIRE, 10, 0), 8, 8));
        assertEquals(OverheadLineSavedData.AddResult.ADDED, data.add(installed(
                electronicRight, endpoint(REMOTE_POS, MESSENGER_BONE), ELECTRONIC_WIRE, 10, 0), 8, 8));
        assertEquals(electronicRight, OverheadLineAnchors.retainOrAvailable(electronicRight,
                List.of(electronicLeft, electronicRight), ELECTRONIC_WIRE, data, true));
        assertThrows(IllegalArgumentException.class, () -> OverheadLineAnchors.retainOrAvailable(
                left, List.of(), OVERHEAD_LINE_WIRE, data, true));
    }

    @Test
    void editedAnchorsFollowOnlyTheNamedHanger() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        var left = endpoint(C_POS, LEFT_PRIMARY);
        var right = endpoint(C_POS, RIGHT_PRIMARY);
        var leftEdit = new OverheadSupportAdjustment(.05f, .05f, .02f, -.02f, .3f, 0, 0, 10f);
        var rightEdit = new OverheadSupportAdjustment(0, 0, .03f, .03f, 0, .1f, .1f, -15f);
        var pair = new OverheadSupportAdjustments(leftEdit, rightEdit);
        var leftBase = OverheadLineAnchors.resolveEdited(block, C_POS, state, left,
                OverheadSupportAdjustments.ZERO);
        var rightBase = OverheadLineAnchors.resolveEdited(block, C_POS, state, right,
                OverheadSupportAdjustments.ZERO);
        assertNotNull(leftBase);
        assertNotNull(rightBase);
        var leftEdited = OverheadLineAnchors.resolveEdited(block, C_POS, state, left, pair);
        var rightEdited = OverheadLineAnchors.resolveEdited(block, C_POS, state, right, pair);
        assertNotNull(leftEdited);
        assertNotNull(rightEdited);
        assertTrue(leftEdited.primary().distanceToSqr(leftBase.primary()) > .01,
                "left hanger uses its own edit");
        assertTrue(rightEdited.primary().distanceToSqr(rightBase.primary()) > .01,
                "right hanger uses its own edit");
        var rightOnly = OverheadLineAnchors.resolveEdited(block, C_POS, state, right,
                new OverheadSupportAdjustments(OverheadSupportAdjustment.ZERO, rightEdit));
        assertNotNull(rightOnly);
        assertEquals(rightOnly.primary(), rightEdited.primary(),
                "left edit must not leak into the right hanger");
        var leftOnly = OverheadLineAnchors.resolveEdited(block, C_POS, state, left,
                new OverheadSupportAdjustments(leftEdit, OverheadSupportAdjustment.ZERO));
        assertNotNull(leftOnly);
        assertEquals(leftEdited.primary(), leftOnly.primary());
        assertEquals(leftBase.primary(), OverheadSupportPose.anchor(OverheadSupportType.C,
                OverheadSupportAdjustments.ZERO, C_POS, block.modelYaw(state), LEFT_PRIMARY).orElseThrow());
    }

    @Test
    void compositeContactAnchorsResolveToDropperStationsForPairedSpans() {
        var remoteBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.A1.blockId());
        var remoteState = remoteBlock.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        var remoteTop = OverheadLineAnchors.resolveEdited(remoteBlock, REMOTE_POS, remoteState,
                endpoint(REMOTE_POS, MESSENGER_BONE), OverheadSupportAdjustment.ZERO);
        var remoteContact = OverheadLineAnchors.resolveEdited(remoteBlock, REMOTE_POS, remoteState,
                endpoint(REMOTE_POS, CONTACT_BONE), OverheadSupportAdjustment.ZERO);
        assertNotNull(remoteTop);
        assertNotNull(remoteContact);
        for (var type : OverheadSupportType.compositeTypes()) {
            var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(type.blockId());
            var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
            for (String[] bones : new String[][]{
                    {LEFT_PRIMARY, LEFT_CONTACT}, {RIGHT_PRIMARY, RIGHT_CONTACT}}) {
                var localTop = OverheadLineAnchors.resolveEdited(block, C_POS, state,
                        endpoint(C_POS, bones[0]), OverheadSupportAdjustments.ZERO);
                var localContact = OverheadLineAnchors.resolveEdited(block, C_POS, state,
                        endpoint(C_POS, bones[1]), OverheadSupportAdjustments.ZERO);
                assertNotNull(localTop, type + " " + bones[0]);
                assertNotNull(localContact, type + " " + bones[1]);
                assertTrue(localTop.primary().y > localContact.primary().y, type + " messenger above contact");
                var topSpan = OverheadLineAnchors.Span.between(localTop, remoteTop);
                var bottomSpan = OverheadLineAnchors.Span.between(localContact, remoteContact);
                assertNull(topSpan.pins().contactFrom());
                assertNull(bottomSpan.pins().contactFrom());
                assertEquals(localContact.primary(), bottomSpan.pins().from());
                var stations = WireSpanSimulation.dropperStations(new WireSpanSimulation.Endpoints(
                        topSpan.pins().from(), topSpan.pins().to(),
                        bottomSpan.pins().from(), bottomSpan.pins().to()));
                assertFalse(stations.isEmpty(), type + " paired spans must produce dropper stations");
            }
        }
    }

    @Test
    void recalculatorCoversSpansAttachedToBothHangers() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.C.blockId());
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        var remoteBlock = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.A1.blockId());
        var remoteState = remoteBlock.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        var remoteEndpoint = endpoint(REMOTE_POS, MESSENGER_BONE);
        var leftEndpoint = endpoint(C_POS, LEFT_PRIMARY);
        var rightEndpoint = endpoint(C_POS, RIGHT_PRIMARY);
        var zero = OverheadSupportAdjustments.ZERO;
        var leftLocal = OverheadLineAnchors.resolveEdited(block, C_POS, state, leftEndpoint, zero);
        var rightLocal = OverheadLineAnchors.resolveEdited(block, C_POS, state, rightEndpoint, zero);
        var remote = OverheadLineAnchors.resolveEdited(remoteBlock, REMOTE_POS, remoteState, remoteEndpoint,
                OverheadSupportAdjustment.ZERO);
        assertNotNull(leftLocal);
        assertNotNull(rightLocal);
        assertNotNull(remote);
        var leftInstall = OverheadLineAnchors.Span.between(leftLocal, remote)
                .install(OverheadLineMaterial.MESSENGER);
        var rightInstall = OverheadLineAnchors.Span.between(rightLocal, remote)
                .install(OverheadLineMaterial.MESSENGER);
        var leftLink = new OverheadLineConnection(leftEndpoint, remoteEndpoint, OVERHEAD_LINE_WIRE,
                OverheadLineMaterial.MESSENGER, false, 0.016, leftInstall);
        var rightLink = new OverheadLineConnection(rightEndpoint, remoteEndpoint, OVERHEAD_LINE_WIRE,
                OverheadLineMaterial.MESSENGER, false, 0.016, rightInstall);

        var edit = new OverheadSupportAdjustment(0, 0, 0, 0, .4f, 0, 0, 0);
        var pair = new OverheadSupportAdjustments(edit, OverheadSupportAdjustment.ZERO);
        // A counterweight-tuned right span keeps a non-geometric stored rest length.
        var tunedRightInstall = new WireSpanSimulation.Installation(
                rightInstall.primaryLength() - 1.25, 0, List.of());
        rightLink = new OverheadLineConnection(rightEndpoint, remoteEndpoint, OVERHEAD_LINE_WIRE,
                OverheadLineMaterial.MESSENGER, false, 0.016, tunedRightInstall);
        var storedRight = rightLink;
        Outcome outcome = OverheadLineRecalculator.recalculate(List.of(leftLink, rightLink), C_POS,
                endpoint -> OverheadLineAnchors.resolveEdited(block, C_POS, state, endpoint, pair),
                endpoint -> endpoint.blockPos().equals(C_POS)
                        ? OverheadLineAnchors.resolveEdited(block, C_POS, state, endpoint,
                                OverheadSupportAdjustments.ZERO)
                        : OverheadLineAnchors.resolveEdited(remoteBlock, REMOTE_POS, remoteState,
                                endpoint, OverheadSupportAdjustment.ZERO));
        assertNull(outcome.error());
        assertEquals(1, outcome.replacements().size(), "only the moved left hanger span is replaced");
        Replacement leftReplacement = outcome.replacements().getFirst();
        assertEquals(leftLink, leftReplacement.previous());
        assertTrue(leftReplacement.replacement().installation().primaryLength()
                        < leftLink.installation().primaryLength() - .3,
                "left arm edit moves its own anchor and shortens the left span: "
                        + leftReplacement.replacement().installation() + " vs " + leftLink.installation());
        // Applying the returned replacements leaves the untouched right span's tuned length intact.
        var applied = new java.util.ArrayList<OverheadLineConnection>();
        applied.add(leftLink);
        applied.add(storedRight);
        for (var replacement : outcome.replacements()) {
            int index = applied.indexOf(replacement.previous());
            assertTrue(index >= 0);
            applied.set(index, replacement.replacement());
        }
        var kept = applied.get(applied.indexOf(storedRight) >= 0 ? applied.indexOf(storedRight) : 1);
        assertEquals(tunedRightInstall, kept.installation(),
                "right arm's counterweight rest length must survive a left-arm edit");
        assertEquals(leftLink.from(), leftReplacement.replacement().from());
    }
}
