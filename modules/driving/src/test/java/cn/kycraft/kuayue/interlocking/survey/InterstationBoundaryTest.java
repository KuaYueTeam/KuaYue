package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;

import org.junit.jupiter.api.Test;

import java.util.*;

class InterstationBoundaryTest {
    @Test
    void disconnectedYardsOnOneStationDrawingFindDifferentRemoteStationGates() {
        var docs = papers(false);
        var a = docs.getFirst();
        var b = docs.get(1);
        var interval = docs.getLast();
        var c = b.copy();
        c.id = UUID.randomUUID();
        c.station = UUID.randomUUID();
        c.name = "丙";
        c.routes.clear();
        var yard = rail("branch", 500, 550, "yard", "cut1", 500, 550);
        var line = rail("branch", 550, 750, "cut1", "cut2", 550, 750);
        var far = rail("branch", 750, 800, "cut2", "far", 750, 800);
        var yardGate = gate(yard, 550, false, SignalKind.ENTRY);
        var farGate = gate(far, 750, true, SignalKind.ENTRY);
        c.map = new SurveyRails(List.of(far), List.of(farGate), Set.of());
        a.map =
                SheetMerge.append(
                                a,
                                new SurveyRails(List.of(yard), List.of(yardGate), Set.of()),
                                yard.point(510),
                                a.dimension)
                        .document
                        .map;
        interval.map =
                SheetMerge.append(
                                interval,
                                new SurveyRails(
                                        List.of(line), List.of(yardGate, farGate), Set.of()),
                                line.point(600),
                                interval.dimension)
                        .document
                        .map;
        docs.add(c);
        var full = new InterlockingProject(docs, new InterlockingProject.Edits());
        var ports =
                full.station.ends.values().stream()
                        .filter(e -> e.area().equals(a.id.toString()) && !e.neighbor().isEmpty())
                        .toList();
        assertEquals(2, ports.size());
        assertEquals(
                Set.of(b.id.toString(), c.id.toString()),
                Set.of(ports.getFirst().neighbor(), ports.getLast().neighbor()));
        for (var port : ports) {
            var remote = full.station.ends.get(port.neighborGate());
            assertEquals(port.neighbor(), remote.area());
            assertEquals(port.gate(), remote.neighborGate());
            assertEquals(
                    full.plan.signals.get(port.gate()).point().edge(),
                    full.plan.signals.get(remote.gate()).point().edge());
        }
    }

    @Test
    void reverseTravelSeesNextFacingSignalAndOnlyProtectedSideOwnsOutput() {
        var docs = papers(false);
        var left = docs.getLast();
        left.routes.clear();
        var right = left.copy();
        right.id = UUID.randomUUID();
        var a = rail("main", 50, 150, "p50.0", "x", 50, 150);
        var b = rail("main", 150, 250, "x", "p250.0", 150, 250);
        var config =
                cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Preset.PASSING
                        .configuration()
                        .withDivision(true);
        var divider =
                new Gate(a.point(150), true, SignalKind.BLOCK, UUID.randomUUID(), "105", config);
        left.map =
                new SurveyRails(
                        List.of(a),
                        List.of(gate(a, 50, false, SignalKind.ENTRY), divider),
                        Set.of());
        right.map =
                new SurveyRails(
                        List.of(b),
                        List.of(divider, gate(b, 250, true, SignalKind.ENTRY)),
                        Set.of());
        var plan = InterlockingPlan.build(docs, null);
        var id =
                plan.signals.entrySet().stream()
                        .filter(e -> e.getValue().division())
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        assertTrue(plan.external.contains(id));
        assertTrue(plan.devices.get(id).title().contains("管辖待定"));
        docs.add(right);
        for (var order : List.of(docs, docs.reversed())) {
            var connected = InterlockingPlan.build(order, null);
            assertFalse(connected.external.contains(id));
            assertEquals(right.id.toString(), connected.devices.get(id).area());
            assertTrue(connected.devices.get(id).title().contains("105〔乙管〕"));
            var blocks = connected.ways.values().stream().filter(w -> w.block()).toList();
            assertEquals(3, blocks.size());
            assertEquals(1, blocks.stream().filter(w -> w.from().equals(id)).count());
            assertEquals(1, blocks.stream().filter(w -> w.to().equals(id)).count());
            var reverse = blocks.stream().filter(w -> w.length() == 200).findFirst().orElseThrow();
            assertTrue(connected.signals.get(reverse.from()).entry());
            assertTrue(connected.signals.get(reverse.to()).entry());
        }
    }

    @Test
    void reenterAnIntervalThroughAnotherCutWithoutSkippingMissingMiddle() {
        var docs = papers(false);
        var outer = docs.getLast();
        var inner = outer.copy();
        inner.id = UUID.randomUUID();
        inner.routes.clear();
        outer.routes.clear();
        var left = rail("main", 50, 100, "p50.0", "x", 50, 100);
        var right = rail("main", 200, 250, "y", "p250.0", 200, 250);
        var center = rail("main", 100, 200, "x", "y", 100, 200);
        var cuts = List.of(left.point(100), right.point(200));
        var entries =
                List.of(
                        gate(left, 50, false, SignalKind.ENTRY),
                        gate(right, 250, true, SignalKind.ENTRY));
        outer.map =
                new SurveyRails(List.of(left, right), entries, List.of(), Set.of(), Map.of(), cuts);
        inner.map =
                new SurveyRails(List.of(center), List.of(), List.of(), Set.of(), Map.of(), cuts);
        assertTrue(LkjSurveyImport.options(docs).isEmpty());
        var partial = new InterlockingProject(docs, new InterlockingProject.Edits());
        assertTrue(partial.station.ends.values().stream().allMatch(e -> e.neighbor().isEmpty()));
        assertTrue(partial.plan.ways.values().stream().noneMatch(w -> w.block()));
        docs.add(inner);
        for (var order : List.of(docs, docs.reversed())) {
            var full = new InterlockingProject(order, new InterlockingProject.Edits());
            var options = LkjSurveyImport.options(order);
            assertEquals(2, options.size());
            assertTrue(options.stream().allMatch(o -> o.length() == 300));
            assertEquals(
                    2,
                    full.station.ends.values().stream()
                            .filter(e -> !e.neighbor().isEmpty())
                            .count());
            var blocks = full.plan.ways.values().stream().filter(w -> w.block()).toList();
            assertEquals(2, blocks.size());
            for (var w : blocks) {
                assertEquals(200, w.length(), 1e-6);
                assertEquals(1, w.tracks().size());
                assertEquals(3, w.spans().size());
                var firstLeg = full.plan.blockPath(w.id()).getFirst();
                assertEquals(
                        firstLeg.to() > firstLeg.from() ? "下行" : "上行", full.station.blockBand(w));
            }
            assertEquals(0, full.plan.of(InterlockingPlan.Kind.JOINT).size());
            assertEquals(8, full.plan.signals.size());
        }
    }
}
