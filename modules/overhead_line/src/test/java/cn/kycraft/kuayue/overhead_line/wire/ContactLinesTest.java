package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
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
        return conductor(net, reference(id(span))).orElseThrow();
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
}
