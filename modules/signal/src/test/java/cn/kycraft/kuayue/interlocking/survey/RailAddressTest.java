package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class RailAddressTest {
    @Test
    void curvesWithDifferentControlGeometryDoNotShareAnAddress() {
        var a = new TrackNodeLocation(0, 64, 0).in(Level.OVERWORLD);
        var b = new TrackNodeLocation(20, 64, 8).in(Level.OVERWORLD);
        assertNotEquals(
                new RailRef(a, b, 3, false, "first control geometry").address(),
                new RailRef(a, b, 3, false, "changed control geometry").address());
    }

    private static RailRef rail(double from, double to, double at) {
        return new RailRef(
                new TrackNodeLocation(from, 64, 0).in(Level.OVERWORLD),
                new TrackNodeLocation(to, 64, 0).in(Level.OVERWORLD),
                at,
                true);
    }

    @Test
    void straightRailAddressSurvivesDifferentGraphEndpoints() {
        assertEquals(rail(0, 100, 45).address(), rail(20, 55, 25).address());
        assertNotEquals(rail(0, 100, 45).address(), rail(0, 100, 46).address());
    }

    @Test
    void dimensionHeightAndCrossingAxisArePartOfTheAddress() {
        var a = rail(0, 100, 45);
        var axis =
                new RailRef(
                        new TrackNodeLocation(45, 64, -10).in(Level.OVERWORLD),
                        new TrackNodeLocation(45, 64, 10).in(Level.OVERWORLD),
                        10,
                        true);
        var raised =
                new RailRef(
                        new TrackNodeLocation(0, 65, 0).in(Level.OVERWORLD),
                        new TrackNodeLocation(100, 65, 0).in(Level.OVERWORLD),
                        45,
                        true);
        var otherDimension =
                new RailRef(
                        new TrackNodeLocation(0, 64, 0).in(Level.NETHER),
                        new TrackNodeLocation(100, 64, 0).in(Level.NETHER),
                        45,
                        true);
        for (var other : List.of(axis, raised, otherDimension))
            assertNotEquals(a.address(), other.address());
    }

    @Test
    void equalityAndIndexAlwaysUseTheSameAddress() {
        var a = new SurveyRails.Point("old", 45, new Vec3(45, 64, 0), rail(0, 100, 45).address());
        var b = new SurveyRails.Point("new", 25, a.xyz(), rail(20, 55, 25).address());
        assertEquals(a.key(), b.key());
        assertTrue(PaperNetwork.matches(a, b));
        assertEquals(a, SurveyDocumentCodec.point(SurveyDocumentCodec.point(a)));
        // The old mixed tolerance/rounding rule accepted this pair with different index keys.
        var x = new SurveyRails.Point("edge", 1.00000049, Vec3.ZERO);
        var y = new SurveyRails.Point("edge", 1.00000051, Vec3.ZERO);
        assertEquals(x.key().equals(y.key()), PaperNetwork.matches(x, y));
    }

    @Test
    void lineCardIdentityIsSharedButNamesAndLocalRecordsAreNotIdentity() {
        var line = UUID.randomUUID();
        var a = visit(line, false);
        var b = visit(line, false);
        assertTrue(PaperNetwork.sameLine(a, b));
        assertFalse(PaperNetwork.sameLine(a, visit(UUID.randomUUID(), false)));
        assertFalse(PaperNetwork.sameLine(a, visit(line, true)));
    }

    private static PaperNetwork.Visit visit(UUID line, boolean up) {
        var sheet = new StationSheet();
        var route =
                new SurveyDocument.Route(
                        new RouteService(
                                line,
                                up ? RouteService.Direction.UP : RouteService.Direction.DOWN,
                                0));
        var localLabel = new SurveyDocument.Located();
        localLabel.name = UUID.randomUUID().toString();
        route.centres.add(localLabel);
        return new PaperNetwork.Visit(sheet, route);
    }
}
