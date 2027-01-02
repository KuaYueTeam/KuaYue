package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportAdjustment;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.block.support.variants.ModelledOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.block.support.variants.NormalOverheadSupportBlock;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Endpoints;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.CONTACT_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.ELECTRONIC_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.MESSENGER_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial.MESSENGER;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.ELECTRONIC_WIRE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE;
import static org.junit.jupiter.api.Assertions.*;

class OverheadLineRecalculatorTest {
    private static final BlockPos FROM_POS = new BlockPos(0, 64, 0);
    private static final BlockPos TO_POS = new BlockPos(20, 64, 0);
    private static final Vec3 FROM = new Vec3(0.5, 66, 0.5);
    private static final Vec3 TO = new Vec3(20.5, 66, 0.5);
    private static final Vec3 CONTACT_FROM = new Vec3(0.5, 64, 0.5);
    private static final Vec3 CONTACT_TO = new Vec3(20.5, 64, 0.5);

    @Test
    void recalculatesLongerAndTwoBlockShorterSpansWithDropperStations() {
        var initial = railway(FROM_POS, TO_POS, FROM, TO, CONTACT_FROM, CONTACT_TO);
        assertEquals(20, initial.installation().primaryLength(), 1e-9);
        assertEquals(3, initial.installation().droppers().size());

        var longer = single(initial, FROM_POS,
                new OverheadLineAnchors.Resolved(FROM.add(-4, 0, 0), CONTACT_FROM.add(-4, 0, 0), 8),
                new OverheadLineAnchors.Resolved(TO, CONTACT_TO, 8));
        assertNull(longer.error());
        assertEquals(1, longer.replacements().size());
        var grown = longer.replacements().getFirst().replacement();
        var expectedLong = WireSpanSimulation.install(new Endpoints(FROM.add(-4, 0, 0), TO,
                CONTACT_FROM.add(-4, 0, 0), CONTACT_TO), MESSENGER);
        assertEquals(expectedLong, grown.installation());
        assertEquals(24, grown.installation().primaryLength(), 1e-9);
        assertEquals(24, grown.installation().contactLength(), 1e-9);
        assertSameIdentity(initial, grown);
        assertNotEquals(initial.installation().droppers().getFirst().station(),
                grown.installation().droppers().getFirst().station());

        // Moving the edited end until only 2 blocks remain still fits the midpoint dropper rule.
        var shorter = single(initial, FROM_POS,
                new OverheadLineAnchors.Resolved(FROM.add(18, 0, 0), CONTACT_FROM.add(18, 0, 0), 8),
                new OverheadLineAnchors.Resolved(TO, CONTACT_TO, 8));
        assertNull(shorter.error());
        var shrunk = shorter.replacements().getFirst().replacement();
        var expectedShort = WireSpanSimulation.install(new Endpoints(FROM.add(18, 0, 0), TO,
                CONTACT_FROM.add(18, 0, 0), CONTACT_TO), MESSENGER);
        assertEquals(expectedShort, shrunk.installation());
        assertEquals(2, shrunk.installation().primaryLength(), 1e-9);
        assertEquals(2, shrunk.installation().contactLength(), 1e-9);
        assertEquals(1, shrunk.installation().droppers().size());
        assertEquals(0.5, shrunk.installation().droppers().getFirst().station(), 1e-12);
    }

    @Test
    void recalculatesAnAlreadyTwoBlockSpanWhenItGrows() {
        var from = new Vec3(0.5, 66, 0.5);
        var to = new Vec3(2.5, 66, 0.5);
        var contactFrom = new Vec3(0.5, 64, 0.5);
        var contactTo = new Vec3(2.5, 64, 0.5);
        var initial = railway(FROM_POS, new BlockPos(2, 64, 0), from, to, contactFrom, contactTo);
        assertEquals(2, initial.installation().primaryLength(), 1e-9);
        assertEquals(1, initial.installation().droppers().size());
        var movedFrom = new Vec3(-1.5, 66, 0.5);
        var movedContactFrom = new Vec3(-1.5, 64, 0.5);
        var outcome = single(initial, FROM_POS,
                new OverheadLineAnchors.Resolved(movedFrom, movedContactFrom, 8),
                new OverheadLineAnchors.Resolved(to, contactTo, 8));
        assertNull(outcome.error());
        var grown = outcome.replacements().getFirst().replacement();
        var expected = WireSpanSimulation.install(new Endpoints(movedFrom, to, movedContactFrom, contactTo), MESSENGER);
        assertEquals(expected, grown.installation());
        assertEquals(4, grown.installation().primaryLength(), 1e-9);
        assertEquals(1, grown.installation().droppers().size());
    }

    @Test
    void rejectsCollapsedOverlongOrUnresolvedSpansWithoutReplacements() {
        var initial = railway(FROM_POS, TO_POS, FROM, TO, CONTACT_FROM, CONTACT_TO);
        var remote = new OverheadLineAnchors.Resolved(TO, CONTACT_TO, 8);

        var collapsed = single(initial, FROM_POS,
                new OverheadLineAnchors.Resolved(TO, CONTACT_TO, 8), remote);
        assertEquals(ERROR_LENGTH, collapsed.error());
        assertTrue(collapsed.replacements().isEmpty());

        var overlong = single(initial, FROM_POS,
                new OverheadLineAnchors.Resolved(FROM.add(-600, 0, 0), CONTACT_FROM.add(-600, 0, 0), 8),
                remote);
        assertEquals(ERROR_LENGTH, overlong.error());
        assertTrue(overlong.replacements().isEmpty());

        var remoteMissing = OverheadLineRecalculator.recalculate(List.of(initial), FROM_POS,
                endpoint -> new OverheadLineAnchors.Resolved(FROM.add(-1, 0, 0), CONTACT_FROM.add(-1, 0, 0), 8),
                endpoint -> null);
        assertEquals(ERROR_REMOTE, remoteMissing.error());
        assertTrue(remoteMissing.replacements().isEmpty());

        var localMissing = OverheadLineRecalculator.recalculate(List.of(initial), FROM_POS,
                endpoint -> null, endpoint -> remote);
        assertEquals(ERROR_ANCHOR, localMissing.error());
        assertTrue(localMissing.replacements().isEmpty());
    }

    @Test
    void recalculatesEveryInstalledSpanAtTheSupportAndSkipsLegacyConnections() {
        var contactFromPos = FROM_POS;
        var contactToPos = new BlockPos(0, 64, 20);
        var electronicToPos = new BlockPos(20, 64, 0);
        var railway = railway(contactFromPos, contactToPos, FROM, new Vec3(0.5, 66, 20.5),
                CONTACT_FROM, new Vec3(0.5, 64, 20.5));
        var electronic = installedElectronic(contactFromPos, electronicToPos,
                FROM, new Vec3(20.5, 66, 0.5));
        var legacy = new OverheadLineConnection(
                new OverheadLineEndpoint(Level.OVERWORLD, contactFromPos, 0),
                new OverheadLineEndpoint(Level.OVERWORLD, electronicToPos, 1), OVERHEAD_LINE_WIRE);

        var shiftedFrom = FROM.add(-2, 0, 0);
        var shiftedContactFrom = CONTACT_FROM.add(-2, 0, 0);
        var outcome = OverheadLineRecalculator.recalculate(List.of(railway, electronic, legacy), contactFromPos,
                endpoint -> switch (endpoint.bone() == null ? "" : endpoint.bone()) {
                    case MESSENGER_BONE -> new OverheadLineAnchors.Resolved(shiftedFrom, shiftedContactFrom, 8);
                    case ELECTRONIC_BONE -> new OverheadLineAnchors.Resolved(shiftedFrom, null, 8);
                    default -> new OverheadLineAnchors.Resolved(shiftedFrom, null, 8);
                },
                endpoint -> {
                    if (endpoint.blockPos().equals(contactFromPos)) {
                        return switch (endpoint.bone() == null ? "" : endpoint.bone()) {
                            case MESSENGER_BONE -> new OverheadLineAnchors.Resolved(FROM, CONTACT_FROM, 8);
                            case CONTACT_BONE -> new OverheadLineAnchors.Resolved(CONTACT_FROM,
                                    CONTACT_FROM, 8);
                            default -> new OverheadLineAnchors.Resolved(FROM, null, 8);
                        };
                    }
                    return switch (endpoint.bone() == null ? "" : endpoint.bone()) {
                        case MESSENGER_BONE -> new OverheadLineAnchors.Resolved(new Vec3(0.5, 66, 20.5),
                                new Vec3(0.5, 64, 20.5), 8);
                        case CONTACT_BONE -> new OverheadLineAnchors.Resolved(new Vec3(0.5, 64, 20.5),
                                new Vec3(0.5, 64, 20.5), 8);
                        default -> new OverheadLineAnchors.Resolved(new Vec3(20.5, 66, 0.5), null, 8);
                    };
                });
        assertNull(outcome.error());
        assertEquals(2, outcome.replacements().size());
        assertTrue(outcome.replacements().stream().noneMatch(r -> r.previous().equals(legacy)));
        var updatedRail = outcome.replacements().stream()
                .filter(r -> r.previous().equals(railway)).findFirst().orElseThrow().replacement();
        var updatedElectronic = outcome.replacements().stream()
                .filter(r -> r.previous().equals(electronic)).findFirst().orElseThrow().replacement();
        assertTrue(updatedRail.installation().primaryLength() > railway.installation().primaryLength());
        assertTrue(updatedElectronic.installation().primaryLength() > electronic.installation().primaryLength());
    }

    @Test
    void realSupportEditProducesNewChordsFromSharedAnchorResolution() {
        var block = (ModelledOverheadSupportBlock) BuiltInRegistries.BLOCK.get(OverheadSupportType.A1.blockId());
        var state = block.defaultBlockState().setValue(NormalOverheadSupportBlock.FACING, Direction.EAST);
        var fromPos = new BlockPos(0, 64, 0);
        var toPos = new BlockPos(24, 64, 0);
        var fromEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, fromPos, MESSENGER_BONE, CONTACT_BONE);
        var toEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, toPos, MESSENGER_BONE, CONTACT_BONE);
        var baseFrom = OverheadLineAnchors.resolveEdited(block, fromPos, state, fromEndpoint,
                OverheadSupportAdjustment.ZERO);
        var baseTo = OverheadLineAnchors.resolveEdited(block, toPos, state, toEndpoint,
                OverheadSupportAdjustment.ZERO);
        assertNotNull(baseFrom);
        assertNotNull(baseTo);
        var installation = WireSpanSimulation.install(new Endpoints(baseFrom.primary(), baseTo.primary(),
                baseFrom.contact(), baseTo.contact()), MESSENGER);
        var initial = new OverheadLineConnection(fromEndpoint, toEndpoint, OVERHEAD_LINE_WIRE, MESSENGER, false,
                0.016, installation);

        var edit = OverheadSupportAdjustment.of(new float[]{0, 0, 0, 0, 1, 0, 0, 0});
        var outcome = OverheadLineRecalculator.recalculate(List.of(initial), fromPos,
                endpoint -> OverheadLineAnchors.resolveEdited(block, fromPos, state, endpoint, edit),
                endpoint -> endpoint.blockPos().equals(fromPos)
                        ? OverheadLineAnchors.resolveEdited(block, fromPos, state, endpoint,
                                OverheadSupportAdjustment.ZERO)
                        : OverheadLineAnchors.resolveEdited(block, toPos, state, endpoint,
                                OverheadSupportAdjustment.ZERO));
        assertNull(outcome.error());
        assertEquals(1, outcome.replacements().size());
        var updated = outcome.replacements().getFirst().replacement();
        var movedFrom = OverheadLineAnchors.resolveEdited(block, fromPos, state, fromEndpoint, edit);
        assertNotNull(movedFrom);
        assertEquals(movedFrom.primary().distanceTo(baseTo.primary()), updated.installation().primaryLength(), 1e-9);
        assertEquals(movedFrom.contact().distanceTo(baseTo.contact()), updated.installation().contactLength(), 1e-9);
        assertNotEquals(installation.primaryLength(), updated.installation().primaryLength());
    }

    private static Outcome single(OverheadLineConnection link, BlockPos edited,
                                       OverheadLineAnchors.Resolved local,
                                       OverheadLineAnchors.Resolved remote) {
        var previousLocal = new OverheadLineAnchors.Resolved(FROM, CONTACT_FROM, 8);
        return OverheadLineRecalculator.recalculate(List.of(link), edited,
                endpoint -> local,
                endpoint -> remote,
                endpoint -> endpoint.blockPos().equals(edited) ? previousLocal : remote);
    }

    private static void assertSameIdentity(OverheadLineConnection previous, OverheadLineConnection replacement) {
        assertEquals(previous.from(), replacement.from());
        assertEquals(previous.to(), replacement.to());
        assertEquals(previous.kind(), replacement.kind());
        assertEquals(previous.material(), replacement.material());
        assertEquals(previous.straight(), replacement.straight());
        assertEquals(previous.wireDia(), replacement.wireDia());
    }

    private static OverheadLineConnection railway(BlockPos fromPos, BlockPos toPos,
                                                  Vec3 from, Vec3 to, Vec3 contactFrom, Vec3 contactTo) {
        var fromEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, fromPos, MESSENGER_BONE, CONTACT_BONE);
        var toEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, toPos, MESSENGER_BONE, CONTACT_BONE);
        var installation = WireSpanSimulation.install(new Endpoints(from, to, contactFrom, contactTo), MESSENGER);
        return new OverheadLineConnection(fromEndpoint, toEndpoint, OVERHEAD_LINE_WIRE, MESSENGER, false,
                0.016, installation);
    }

    private static OverheadLineConnection installedElectronic(BlockPos fromPos, BlockPos toPos,
                                                              Vec3 from, Vec3 to) {
        var fromEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, fromPos, ELECTRONIC_BONE, null);
        var toEndpoint = new OverheadLineEndpoint(Level.OVERWORLD, toPos, ELECTRONIC_BONE, null);
        var installation = WireSpanSimulation.install(new Endpoints(from, to, null, null),
                OverheadLineMaterial.ELECTRONIC);
        return new OverheadLineConnection(fromEndpoint, toEndpoint, ELECTRONIC_WIRE,
                OverheadLineMaterial.ELECTRONIC, false, 0.006, installation);
    }
}
