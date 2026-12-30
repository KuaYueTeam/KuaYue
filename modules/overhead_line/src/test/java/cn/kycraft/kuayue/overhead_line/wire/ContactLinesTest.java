package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactQuery;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactWireSource;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ElectricalState;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.PantographLocalFrame;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.TransientEvent;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData;
import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static cn.kycraft.kuayue.overhead_line.wire.ContactLines.*;
import static org.junit.jupiter.api.Assertions.*;

class ContactLinesTest {
    private final LineNetwork net = new LineNetwork();

    private static OverheadLineEndpoint endpoint(int x, String arm) {
        return new OverheadLineEndpoint(Level.OVERWORLD, new BlockPos(x, 64, 0), "contactwirepoint" + arm, null);
    }

    private static final ResourceLocation FE = ResourceLocation.parse("kuayue:fe");

    private OverheadLineConnection span(int a, int b, String arm, ResourceLocation type) {
        var link = new OverheadLineConnection(endpoint(a, arm), endpoint(b, arm),
                OverheadLineWireKind.ELECTRONIC_WIRE, OverheadLineMaterial.ELECTRONIC, false,
                new Installation(b - a, 0, List.of()));
        assertTrue(carries(link));
        install(net, link, curve(link, List.of(x(a), x(b))), type);
        return link;
    }

    private static Vec3 x(double x) { return new Vec3(x, 64, 0); }

    private Line wire(OverheadLineConnection span) {
        return conductor(net, reference(id(span)), net.path(id(span)).at(0)).orElseThrow();
    }

    @Test void matchingSystemsJoinOnOneArmAndDismantlingReleasesBothNeighbours() {
        var a = span(0, 20, "", FE);
        var b = span(20, 40, "", FE);
        var c = span(40, 60, "", FE);
        var insert = wire(b);
        assertEquals(Optional.of(wire(a).b().port()), net.mate(insert.a().port()));
        assertEquals(Optional.of(wire(c).a().port()), net.mate(insert.b().port()));
        assertEquals(1, net.line(id(b)).slots());
        assertTrue(insert.fixed());
        assertThrows(IllegalStateException.class, () -> net.remove(insert.id(), insert.revision()));
        assertThrows(IllegalStateException.class, () -> net.disconnect(insert.a().port()));
        dismantle(net, b);
        assertTrue(net.find(insert.id()).isEmpty());
        assertTrue(net.links().isEmpty());
        assertEquals(4, net.lines().size());
    }

    @Test void differentTypesOrCompositeArmsNeverShareAConnection() {
        var a = span(0, 10, "_left", TRACTION);
        span(10, 20, "_right", TRACTION);
        var b = span(10, 20, "_left", FE);
        assertTrue(net.links().isEmpty());
        assertEquals(TRACTION, wire(a).type());
        assertEquals(FE, wire(b).type());
        assertTrue(net.line(id(a)).hideContents());
    }

    @Test void customTypeSurvivesSupportAdjustmentWithSameIdentity() {
        var custom = ResourceLocation.parse("example:dc");
        var span = span(0, 15, "", custom);
        var insert = wire(span);
        var moved = curve(span, List.of(x(0), new Vec3(7, 63, 0), x(15)));
        net.reshape(Map.of(net.line(id(span)), List.of(moved)));
        assertEquals(insert.id(), wire(span).id());
        assertEquals(custom, wire(span).type());
        assertEquals(moved.points(), net.path(insert.id()).points());
    }

    @Test void rejectedCarrierEditKeepsThePreviousStoredInstallation() {
        var span = span(0, 10, "", TRACTION);
        var saved = new OverheadLineSavedData();
        assertThrows(IllegalArgumentException.class, () -> saved.add(span, ItemStack.EMPTY, 2, 2, false, false,
                () -> { throw new IllegalArgumentException(); }));
        assertFalse(saved.hasConnectionsAt(span.from().blockPos()));
        saved.add(span, 2, 2);
        long revision = saved.lineRevision();
        assertThrows(IllegalStateException.class, () -> saved.replaceInstallations(List.of(span),
                () -> { throw new IllegalStateException(); }));
        assertEquals(revision, saved.lineRevision());
    }

    @Test void aNeutralSectionCanSpanSeveralCarriersAndSurviveLaterSplicing() {
        var a = span(0, 20, "", TRACTION);
        var c = span(40, 60, "", TRACTION);
        var fitted = PhaseInsulator.install(net, net.line(id(a)), 8);
        PhaseInsulator.install(net, net.line(id(c)), 12);
        var b = span(20, 40, "", TRACTION);
        var left = conductor(net, reference(id(a)), x(1)).orElseThrow();
        var start = conductor(net, reference(id(a)), x(17)).orElseThrow();
        var end = conductor(net, reference(id(c)), x(42)).orElseThrow();
        var right = conductor(net, reference(id(c)), x(54)).orElseThrow();
        assertNotEquals(left.id(), start.id());
        assertNotEquals(end.id(), right.id());
        assertEquals(Optional.of(start.b().port()), net.mate(wire(b).a().port()));
        assertEquals(Optional.of(end.a().port()), net.mate(wire(b).b().port()));
        assertTrue(conductor(net, reference(id(c)), x(52)).isEmpty());
        net.detach(fitted, fitted.attachments().getFirst());
        assertEquals(left.id(), wire(a).id());
        assertEquals(Optional.of(wire(a).b().port()), net.mate(wire(b).a().port()));
    }

    @Test void runnerApproachIsMeasuredAlongTheSameSpanInBothDirections() {
        var span = span(0, 16, "", TRACTION);
        String ref = reference(id(span));
        PhaseInsulator.install(net, net.line(id(span)), 6);
        for (double station : List.of(4.8, 7.2)) {
            assertTrue(nearInsulator(net, ref, x(station), .35));
            assertFalse(insulated(net, ref, x(station)));
        }
        assertFalse(nearInsulator(net, ref, x(4.6), .35));
        assertFalse(nearInsulator(net, ref, x(7.4), .35));
        assertTrue(insulated(net, ref, x(6)));
    }

    private static ContactQuery.Pose pose(double x, Vec3 previous) {
        return new ContactQuery.Pose(PantographLocalFrame.of(x(x), new Vec3(0, 0, -1),
                new Vec3(0, 1, 0), new Vec3(1, 0, 0)), 0, previous);
    }

    @Test void movingBowKeepsItsHeightAndNeverReceivesPowerFromARunner() {
        var span = span(0, 20, "", TRACTION);
        var ref = reference(id(span));
        var source = new ContactWireSource() {
            public boolean isAvailable() { return true; }
            public WireSnapshot snapshot() {
                return new WireSnapshot(List.of(ContactWire.of(ref, span.kind(), net.path(id(span)).points(),
                        ElectricalState.ENERGIZED)), Set.of());
            }
            public boolean insulated(ContactWire wire, Vec3 point) {
                return ContactLines.insulated(net, wire.wireRef(), point);
            }
        };
        var query = ContactQuery.of(source);
        var cfg = ContactQuery.Parameters.of(1, 2, .03, .1);
        assertTrue(query.query(net, pose(8, null), cfg, 1).isEnergized());
        var first = PhaseInsulator.install(net, net.line(id(span)), 8);
        var contact = query.query(net, pose(8, null), cfg, 2);
        assertTrue(contact.isFound() && contact.currentCollecting());
        assertEquals(0, contact.targetHeight());
        assertEquals(ElectricalState.DEENERGIZED, contact.electricalState());
        assertTrue(query.query(net, pose(11, null), cfg, 3).isEnergized());
        assertTrue(query.query(net, pose(8, x(5)), cfg, 4).transientEvents().isEmpty());
        assertTrue(query.query(net, pose(11, x(8)), cfg, 5).transientEvents().isEmpty());
        var both = PhaseInsulator.install(net, first, 14);
        for (var pass : List.of(pose(18, x(4)), pose(4, x(18)))) {
            var result = query.query(net, pass, cfg, 4);
            assertTrue(result.isEnergized());
            assertEquals(List.of(TransientEvent.Kind.INSULATOR_PASSED, TransientEvent.Kind.INSULATOR_PASSED),
                    result.transientEvents().stream().map(TransientEvent::kind).toList());
        }
        net.detach(both, both.attachments().getFirst());
        assertTrue(query.query(net, pose(8, null), cfg, 5).isEnergized());
    }
}
