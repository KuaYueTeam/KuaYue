package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

class LkjEngineeringPlotTest {
    @Test
    void turnoutPolesUseTheirOwnPositionsAndKeepEntryAndExitDistinct() {
        var features = List.of(
                feature(LkjRouteView.Kind.STATION, 90, 90, 0),
                feature(LkjRouteView.Kind.BOUNDARY, 0, 0, 0),
                feature(LkjRouteView.Kind.TURNOUT_ENTRY, 46.0916, 46.0916, 0),
                feature(LkjRouteView.Kind.TURNOUT_EXIT, 153.1789, 153.1789, 0));
        assertEquals(List.of(new LkjEngineeringPlot.Turnout(LkjPlotAxis.x(46.0916), true),
                        new LkjEngineeringPlot.Turnout(LkjPlotAxis.x(153.1789), false)),
                LkjEngineeringPlot.turnouts(view(true, features)));
        assertTrue(LkjEngineeringPlot.turnouts(view(false, features)).isEmpty());
    }

    @Test
    void turnoutMovementSharesTheSignalAxisAndOffscreenMarkersDoNotStickToEdges() {
        for (double origin : new double[] {0, 50, 160}) {
            double at = 153.1789 - origin;
            var route = view(true, List.of(
                    feature(LkjRouteView.Kind.SIGNAL_EXIT, at, at, 0),
                    feature(LkjRouteView.Kind.TURNOUT_EXIT, at, at, 0)));
            assertEquals(LkjPlotAxis.x(route.features().getFirst().from()),
                    LkjEngineeringPlot.turnouts(route).getFirst().x());
        }
        assertTrue(LkjEngineeringPlot.turnouts(view(true, List.of(
                feature(LkjRouteView.Kind.TURNOUT_ENTRY, -100000, -100000, 0),
                feature(LkjRouteView.Kind.TURNOUT_EXIT, 100000, 100000, 0),
                feature(LkjRouteView.Kind.TURNOUT_EXIT, Double.NaN, Double.NaN, 0)))).isEmpty());
    }

    @Test
    void sampledContinuousGradesDrawAsOneSegmentWithoutMutatingRouteFeatures() {
        for (double grade : new double[] {0, 5.4, -5.4}) {
            var samples = new ArrayList<LkjRouteView.Feature>();
            for (int from = 0; from < 600; from += 2)
                samples.add(feature(LkjRouteView.Kind.GRADE, from, from + 2, grade));
            Collections.reverse(samples);
            var route = view(true, samples);
            var originalFeatures = List.copyOf(route.features());
            var drawing = LkjEngineeringPlot.project(route);
            assertEquals(
                    LkjEngineeringPlot.project(
                            view(true, List.of(feature(LkjRouteView.Kind.GRADE, 0, 600, grade)))),
                    drawing);
            assertEquals(2, gradeEndpoints(drawing));
            assertEquals(originalFeatures, route.features());
        }
    }

    @Test
    void distinctGradesAndEvenSubpixelGapsKeepTheirBoundaries() {
        for (double nextGrade : new double[] {0, -5.4, 5.400001}) {
            var drawing =
                    LkjEngineeringPlot.project(
                            view(
                                    true,
                                    List.of(
                                            feature(LkjRouteView.Kind.GRADE, 0, 200, 5.4),
                                            feature(
                                                    LkjRouteView.Kind.GRADE,
                                                    200,
                                                    400,
                                                    nextGrade))));
            assertEquals(4, gradeEndpoints(drawing));
        }
        for (double gap : new double[] {0.001, 50}) {
            var drawing =
                    LkjEngineeringPlot.project(
                            view(
                                    true,
                                    List.of(
                                            feature(LkjRouteView.Kind.GRADE, 0, 200, 0),
                                            feature(LkjRouteView.Kind.GRADE, 200 + gap, 400, 0))));
            assertEquals(4, gradeEndpoints(drawing));
            assertFalse(
                    drawing.lines().stream()
                            .anyMatch(
                                    l ->
                                            l.x1() == LkjPlotAxis.x(0)
                                                    && l.x2() == LkjPlotAxis.x(400)));
        }
    }

    @Test
    void unknownGradeAndOverlappingRangesDoNotJoinNeighboringGrades() {
        for (var middle :
                List.of(
                        feature(LkjRouteView.Kind.GRADE, 100, 200, Double.NaN),
                        feature(LkjRouteView.Kind.GRADE, 100, 200, Double.POSITIVE_INFINITY),
                        feature(LkjRouteView.Kind.GRADE, 100, 100, 0),
                        feature(LkjRouteView.Kind.GRADE, 50, 250, 0))) {
            var drawing =
                    LkjEngineeringPlot.project(
                            view(
                                    true,
                                    List.of(
                                            feature(LkjRouteView.Kind.GRADE, 0, 100, 0),
                                            middle,
                                            feature(LkjRouteView.Kind.GRADE, 200, 300, 0))));
            assertTrue(gradeEndpoints(drawing) >= 6);
        }
    }

    @Test
    void mergingPrecedesViewportClippingAndPreservesCurveRadiusBoundaries() {
        for (int shift : new int[] {0, -100, 200}) {
            var samples = new ArrayList<LkjRouteView.Feature>();
            for (int from = -1000; from < 3000; from += 20)
                samples.add(feature(LkjRouteView.Kind.GRADE, from + shift, from + 20 + shift, 8));
            var curves =
                    List.of(
                            feature(LkjRouteView.Kind.CURVE_LEFT, 100 + shift, 400 + shift, 600),
                            feature(LkjRouteView.Kind.CURVE_LEFT, 400 + shift, 700 + shift, 800));
            samples.addAll(curves);
            var continuous = new ArrayList<LkjRouteView.Feature>();
            continuous.add(feature(LkjRouteView.Kind.GRADE, -1000 + shift, 3000 + shift, 8));
            continuous.addAll(curves);
            var drawing = LkjEngineeringPlot.project(view(true, samples));
            assertEquals(LkjEngineeringPlot.project(view(true, continuous)), drawing);
            assertEquals(
                    List.of("600", "800"),
                    drawing.labels().stream()
                            .filter(LkjEngineeringPlot.Label::rotated)
                            .map(LkjEngineeringPlot.Label::text)
                            .toList());
            assertTrue(
                    drawing.lines()
                            .contains(
                                    new LkjEngineeringPlot.Line(
                                            LkjPlotAxis.x(400 + shift), 489,
                                            LkjPlotAxis.x(400 + shift), 509)));
        }
    }

    private static long gradeEndpoints(LkjEngineeringPlot.Drawing drawing) {
        return drawing.lines().stream()
                .filter(l -> l.x1() == l.x2() && l.y1() == 453 && l.y2() == 483)
                .count();
    }

    @Test
    void adjoiningGradesAndCurveStepsUseOneAxisAndOnlyLoadedCoverage() {
        var flat = feature(LkjRouteView.Kind.GRADE, -300, 0, 0);
        var uphill = feature(LkjRouteView.Kind.GRADE, 0, 400, 5.4);
        var curve = feature(LkjRouteView.Kind.CURVE_LEFT, 100, 300, 600);
        var drawing = LkjEngineeringPlot.project(view(true, List.of(flat, uphill, curve)));
        assertTrue(
                drawing.lines()
                        .contains(
                                new LkjEngineeringPlot.Line(
                                        LkjPlotAxis.x(-300), 468, LkjPlotAxis.x(0), 468)));
        assertTrue(
                drawing.lines()
                        .contains(
                                new LkjEngineeringPlot.Line(
                                        LkjPlotAxis.x(0), 483, LkjPlotAxis.x(400), 453)));
        assertTrue(
                drawing.lines()
                        .contains(
                                new LkjEngineeringPlot.Line(
                                        LkjPlotAxis.x(100), 509, LkjPlotAxis.x(100), 489)));
        assertTrue(
                drawing.lines()
                        .contains(
                                new LkjEngineeringPlot.Line(
                                        LkjPlotAxis.x(300), 489, LkjPlotAxis.x(300), 509)));
        assertFalse(
                drawing.lines().stream()
                        .anyMatch(
                                l ->
                                        l.y1() == 509
                                                && l.y2() == 509
                                                && l.x1() < LkjPlotAxis.x(200)
                                                && l.x2() > LkjPlotAxis.x(200)),
                "the centre line is replaced by the curve step, not left through it");
        assertTrue(drawing.labels().stream().anyMatch(l -> l.text().equals("600") && l.rotated()));
        assertTrue(drawing.labels().stream().anyMatch(l -> l.text().equals("5.4") && !l.rotated()));
        assertFalse(
                drawing.labels().stream()
                        .anyMatch(l -> l.text().contains("R") || l.text().contains("‰")));
        assertTrue(
                LkjEngineeringPlot.project(view(false, List.of(flat, uphill, curve)))
                        .lines()
                        .isEmpty());
        assertTrue(LkjEngineeringPlot.project(view(true, List.of())).lines().isEmpty());
    }

    @Test
    void movementClipsOriginalRampsAndKeepsShortFacilitiesVisible() {
        var drawing =
                LkjEngineeringPlot.project(
                        view(true, List.of(feature(LkjRouteView.Kind.GRADE, -1000, 1000, 8))));
        var ramp =
                drawing.lines().stream()
                        .filter(l -> l.x1() != l.x2() && l.y1() != l.y2())
                        .findFirst()
                        .orElseThrow();
        assertEquals(45, ramp.x1());
        assertTrue(
                ramp.y1() > 453 && ramp.y1() < 483,
                "an offscreen start does not restart the ramp at the viewport's bottom");
        var shifted =
                LkjEngineeringPlot.project(
                        view(true, List.of(feature(LkjRouteView.Kind.GRADE, -1100, 900, 8))));
        var shiftedRamp =
                shifted.lines().stream()
                        .filter(l -> l.x1() != l.x2() && l.y1() != l.y2())
                        .findFirst()
                        .orElseThrow();
        assertTrue(shiftedRamp.y1() < ramp.y1());
        assertEquals(LkjPlotAxis.x(900), shiftedRamp.x2());
        var bridge =
                LkjEngineeringPlot.project(
                        view(true, List.of(feature(LkjRouteView.Kind.BRIDGE, 100, 101, 0))));
        assertEquals(3, bridge.lines().size());
        assertTrue(bridge.lines().stream().anyMatch(l -> l.x2() - l.x1() >= 2));
        assertTrue(bridge.labels().isEmpty());
        var tunnel =
                LkjEngineeringPlot.project(
                        view(true, List.of(feature(LkjRouteView.Kind.TUNNEL, 100, 500, 0))));
        assertTrue(tunnel.lines().stream().anyMatch(l -> l.y1() == 548 && l.y2() == 538));
        assertTrue(tunnel.labels().isEmpty(), "the unconfirmed sample number 128 is not invented");
    }

    private static LkjRouteView.Feature feature(
            LkjRouteView.Kind kind, double from, double to, double value) {
        return new LkjRouteView.Feature(kind, from, to, value, "");
    }

    private static LkjRouteView view(boolean positioned, List<LkjRouteView.Feature> features) {
        return new LkjRouteView(
                true, true, false, positioned, "MONITORING", "--", "--", 0, 0, 0, 0, features);
    }
}
