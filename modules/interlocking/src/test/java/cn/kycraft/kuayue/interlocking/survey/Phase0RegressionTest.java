package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.DesignTrial;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class Phase0RegressionTest {
    private static SurveyDocument.Route adoptedRoute(
            UUID line, boolean up, Point start, Point end, List<Leg> path) {
        var r =
                new SurveyDocument.Route(
                        new RouteService(
                                line,
                                up ? RouteService.Direction.UP : RouteService.Direction.DOWN,
                                0));
        r.adopted = new SurveyDocument.RoutePlan();
        r.adopted.start = new SurveyDocument.Waypoint(start);
        r.adopted.end = new SurveyDocument.Waypoint(end);
        r.adopted.path = path;
        return r;
    }

    @Test
    void bidirectionalIntervalCustomCodeConditionDoesNotLeakAcrossBands() {
        var docs = SurveyFixtures.papers(false);
        var interval = docs.get(2);
        var line = interval.lines().getFirst().id();
        var a = interval.map.rails.get(0);
        var b = interval.map.rails.get(1);
        var c = interval.map.rails.get(2);
        var gates = new ArrayList<>(interval.map.gates);
        gates.add(new Gate(b.point(150), false, SignalKind.BLOCK, UUID.randomUUID(), "rev-block"));
        interval.map = new SurveyRails(interval.map.rails, gates, interval.map.turns);
        interval.routes.clear();
        interval.routes.add(
                adoptedRoute(
                        line,
                        false,
                        a.point(50),
                        c.point(250),
                        List.of(
                                new Leg("main", 50, 70),
                                new Leg("main", 70, 230),
                                new Leg("main", 230, 250))));
        interval.routes.add(
                adoptedRoute(
                        line,
                        true,
                        c.point(250),
                        a.point(50),
                        List.of(
                                new Leg("main", 250, 230),
                                new Leg("main", 230, 70),
                                new Leg("main", 70, 50))));

        var edits = new InterlockingProject.Edits();
        edits.station.managedAreas.add(interval.id());
        var project = new InterlockingProject(docs, edits);
        String intervalArea = interval.id().toString();
        String track =
                project.plan.ways.values().stream()
                        .filter(w -> w.block() && w.area().equals(intervalArea))
                        .findFirst()
                        .orElseThrow()
                        .tracks()
                        .getFirst();

        var override = new LogicGraph();
        var on = override.add(Op.TRUE, "", "", 10, 10);
        var out = override.add(Op.RESULT, track, "L码条件", 150, 10);
        override.wire(on.id, out, 0);
        project.edits.graphs.put(new InterlockingProject.Page(track, "L码条件").id(), override);
        project.rebuild();

        var outputPage = new InterlockingProject.Page(track, "output");
        var codeGraph = project.graph(outputPage);
        var reads =
                codeGraph.nodes.stream()
                        .filter(n -> n.op == Op.READ && intervalArea.equals(n.target))
                        .flatMap(
                                n -> {
                                    var ports = new ArrayList<String>();
                                    ports.add(n.port);
                                    ports.addAll(n.extra.values());
                                    return ports.stream();
                                })
                        .collect(java.util.stream.Collectors.toSet());
        assertTrue(reads.contains("下行"), reads::toString);
        assertTrue(reads.contains("上行"), reads::toString);

        var trial = new DesignTrial();
        trial.set(intervalArea, "下行", Value.ON);
        trial.set(intervalArea, "上行", Value.OFF);
        var downOnly = trial.preview(project, outputPage.id(), codeGraph).carrierCodes();
        assertEquals("L", downOnly.get("下行"));
        assertNotEquals("L", downOnly.get("上行"));

        trial.set(intervalArea, "下行", Value.OFF);
        trial.set(intervalArea, "上行", Value.ON);
        var upOnly = trial.preview(project, outputPage.id(), codeGraph).carrierCodes();
        assertEquals("L", upOnly.get("上行"));
        assertNotEquals("L", upOnly.get("下行"));
    }

    @Test
    void curvedFlippedPolarityTrackContinuesBoundaryTraversal() {
        var line = UUID.randomUUID();
        var n0 = new com.simibubi.create.content.trains.graph.TrackNodeLocation(0, 0, 0)
                .in(net.minecraft.world.level.Level.OVERWORLD);
        var nA = new com.simibubi.create.content.trains.graph.TrackNodeLocation(50, 0, 0)
                .in(net.minecraft.world.level.Level.OVERWORLD);
        var nM = new com.simibubi.create.content.trains.graph.TrackNodeLocation(150, 0, 0)
                .in(net.minecraft.world.level.Level.OVERWORLD);
        var nB = new com.simibubi.create.content.trains.graph.TrackNodeLocation(140, 0, 60)
                .in(net.minecraft.world.level.Level.OVERWORLD);
        var nE = new com.simibubi.create.content.trains.graph.TrackNodeLocation(140, 0, 110)
                .in(net.minecraft.world.level.Level.OVERWORLD);
        var refA = new RailRef(n0, nA, 0, true);
        var ref1 = new RailRef(nA, nM, 0, true);
        var ref2 = new RailRef(nB, nM, 0, false, "curve");
        var refB = new RailRef(nB, nE, 0, true);

        // stA -> cutA -> i1 (e1 straight + curved flipped e2[80..100]) -> cutMid -> i2 (e2[0..80]) -> cutB -> stB
        var stA = SurveyFixtures.document(line);
        stA.station = UUID.randomUUID();
        stA.name = "甲站";
        var railA =
                new Rail(
                        "eA",
                        "n0",
                        "nA",
                        0,
                        50,
                        List.of(new Vec3(0, 0, 0), new Vec3(50, 0, 0)),
                        refA);
        var exitA = railA.point(10);
        var cutAInA = railA.point(50);
        var entryA = new Gate(cutAInA, false, SignalKind.ENTRY, UUID.randomUUID(), "XA");
        var exitGateA = new Gate(exitA, true, SignalKind.EXIT, UUID.randomUUID(), "SA");
        stA.map = new SurveyRails(List.of(railA), List.of(entryA, exitGateA), Set.of());
        stA.routes.add(adoptedRoute(line, false, exitA, cutAInA, List.of(new Leg("eA", 10, 50))));

        var i1 = SurveyFixtures.document(line);
        i1.name = "区间一";
        var rail1 =
                new Rail(
                        "e1",
                        "nA",
                        "nM",
                        0,
                        100,
                        List.of(new Vec3(50, 0, 0), new Vec3(150, 0, 0)),
                        ref1);
        var rail2a =
                new Rail(
                        "e2",
                        "cM",
                        "nM",
                        80,
                        100,
                        List.of(new Vec3(165, 0, 20), new Vec3(150, 0, 0)),
                        ref2);
        var cutAIn1 = rail1.point(0);
        var cutMidIn1 = rail2a.point(80);
        var p1 = new Gate(rail1.point(50), true, SignalKind.BLOCK, UUID.randomUUID(), "P1");
        i1.map =
                new SurveyRails(
                        List.of(rail1, rail2a),
                        List.of(new Gate(cutAIn1, false, SignalKind.ENTRY, entryA.id(), "XA"), p1),
                        List.of(),
                        Set.of("e1+>e2-"),
                        Map.of(),
                        List.of(cutMidIn1));

        var i2 = SurveyFixtures.document(line);
        i2.name = "区间二";
        var rail2b =
                new Rail(
                        "e2",
                        "nB",
                        "cM",
                        0,
                        80,
                        List.of(new Vec3(140, 0, 60), new Vec3(165, 0, 20)),
                        ref2);
        var railBa =
                new Rail(
                        "eB",
                        "nB",
                        "cB",
                        0,
                        10,
                        List.of(new Vec3(140, 0, 60), new Vec3(140, 0, 70)),
                        refB);
        var cutMidIn2 = rail2b.point(80);
        var cutBIn2 = railBa.point(10);
        var p2 = new Gate(rail2b.point(40), false, SignalKind.BLOCK, UUID.randomUUID(), "P2");
        var stB = SurveyFixtures.document(line);
        stB.station = UUID.randomUUID();
        stB.name = "乙站";
        var railBb =
                new Rail(
                        "eB",
                        "cB",
                        "nE",
                        10,
                        50,
                        List.of(new Vec3(140, 0, 70), new Vec3(140, 0, 110)),
                        refB);
        var cutBInB = railBb.point(10);
        var entryB = new Gate(cutBInB, true, SignalKind.ENTRY, UUID.randomUUID(), "XB");
        stB.map = new SurveyRails(List.of(railBb), List.of(entryB), Set.of());
        i2.map =
                new SurveyRails(
                        List.of(rail2b, railBa),
                        List.of(new Gate(cutBIn2, true, SignalKind.ENTRY, entryB.id(), "XB"), p2),
                        List.of(),
                        Set.of("e2->eB+"),
                        Map.of(),
                        List.of(cutMidIn2));

        var project =
                new InterlockingProject(
                        List.of(stA, i1, i2, stB), new InterlockingProject.Edits());
        String gateA =
                project.plan.signals.entrySet().stream()
                        .filter(e -> "XA".equals(e.getValue().number()))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        var endA = project.station.ends.get(gateA);
        assertNotNull(endA);
        assertEquals(1, project.sheets.size());
        assertTrue(endA.interval().isBlank());
        assertNull(endA.terminalId());

        // Also cover InterlockingPlan.continuesAcrossCut directly when two different edges meet
        // at a shared division cut with opposite node polarity (e1 forward=true -> e2 forward=false).
        var c1 = SurveyFixtures.document(line);
        c1.name = "切口一";
        var ce1 = new Rail("ce1", "cnA", "cnM", 0, 100, List.of(new Vec3(0, 0, 0), new Vec3(100, 0, 0)));
        var sharedCut1 = new Point("ce1", 100, new Vec3(100, 0, 0), "cut-Flip");
        c1.map =
                new SurveyRails(
                        List.of(ce1),
                        List.of(new Gate(ce1.point(50), true, SignalKind.BLOCK, UUID.randomUUID(), "C1")),
                        List.of(),
                        Set.of(),
                        Map.of(),
                        List.of(sharedCut1));
        var c2 = SurveyFixtures.document(line);
        c2.name = "切口二";
        var ce2 =
                new Rail(
                        "ce2",
                        "cnB",
                        "cnM",
                        0,
                        100,
                        List.of(new Vec3(200, 0, 20), new Vec3(150, 0, 10), new Vec3(100, 0, 0)));
        var sharedCut2 = new Point("ce2", 100, new Vec3(100, 0, 0), "cut-Flip");
        c2.map =
                new SurveyRails(
                        List.of(ce2),
                        List.of(new Gate(ce2.point(50), false, SignalKind.BLOCK, UUID.randomUUID(), "C2")),
                        List.of(),
                        Set.of(),
                        Map.of(),
                        List.of(sharedCut2));
        var cutPlan = InterlockingPlan.build(List.of(c1, c2), null);
        boolean crossedCut =
                cutPlan.ways.values().stream()
                        .filter(InterlockingPlan.Way::block)
                        .anyMatch(
                                w ->
                                        "C1".equals(cutPlan.signals.get(w.from()).number())
                                                && "C2".equals(cutPlan.signals.get(w.to()).number()));
        assertTrue(
                crossedCut,
                () -> "Expected block way C1 -> C2 across flipped cut: " + cutPlan.ways.values());
    }

    @Test
    void oppositeDivisionSignalsRegisterTheirSheetOnlyOncePerCut() {
        var line = UUID.randomUUID();
        var a = SurveyFixtures.document(line);
        var b = SurveyFixtures.document(line);
        var left = SurveyFixtures.rail("m", 0, 100, "a", "cut", 0, 100);
        var right = SurveyFixtures.rail("m", 100, 200, "cut", "b", 100, 200);
        var division = SignalConfiguration.Preset.PASSING.configuration().withDivision(true);
        var back = new Gate(right.point(100), false, SignalKind.BLOCK, UUID.randomUUID(), "反", division);
        var front = new Gate(right.point(100), true, SignalKind.BLOCK, UUID.randomUUID(), "正", division);
        var start = new Gate(left.point(20), true, SignalKind.BLOCK, UUID.randomUUID(), "始");
        var end = new Gate(right.point(180), true, SignalKind.BLOCK, UUID.randomUUID(), "终");
        a.map = new SurveyRails(List.of(left), List.of(start), List.of(), Set.of(), Map.of(),
                List.of(left.point(100)));
        for (var signals : List.of(List.of(front, back, end), List.of(back, front, end))) {
            b.map = new SurveyRails(List.of(right), signals, Set.of());
            for (var docs : List.of(List.of(a, b), List.of(b, a))) {
                var plan = InterlockingPlan.build(docs, null);
                assertEquals(4, plan.signals.size());
                var matching = plan.ways.values().stream().filter(w -> w.block()
                        && plan.signals.get(w.from()).number().equals("始")
                        && plan.signals.get(w.to()).number().equals("终")).toList();
                assertEquals(1, matching.size());
                assertEquals(2, matching.getFirst().spans().size());
                assertTrue(plan.ways.values().stream().anyMatch(w ->
                        plan.signals.get(w.from()).number().equals("正")
                                && plan.signals.get(w.to()).number().equals("终")));
            }
        }
    }
}
