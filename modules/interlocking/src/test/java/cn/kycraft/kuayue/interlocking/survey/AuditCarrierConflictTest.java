package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.survey.RouteService.Direction.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;

public class AuditCarrierConflictTest {
    private static List<CombinationTemplate.Pack> standard;

    public static void convertToDoubleDown(List<SurveyDocument> sheets) {
        for (var doc : sheets) {
            for (var route : doc.routes) {
                route.service = new RouteService(route.service.line(), DOWN, route.service.pass());
            }
        }
    }

    @BeforeAll
    static void loadStandard() throws Exception {
        standard = Station6502Test.standardPacks();
    }

    private static List<SurveyDocument> blockCorridor(
            RouteService.Direction dir, boolean reversedDraw) {
        UUID line = UUID.randomUUID();
        var interval = SurveyFixtures.document(line);
        interval.name = "甲乙区间";
        var ir =
                new Rail(
                        "main",
                        "a1",
                        "b0",
                        50,
                        250,
                        List.of(new Vec3(50, 0, 0), new Vec3(250, 0, 0)));
        var pass = SignalConfiguration.Preset.PASSING.configuration();
        interval.map =
                new SurveyRails(
                        List.of(ir),
                        List.of(
                                new Gate(
                                        ir.point(50),
                                        false,
                                        SignalKind.ENTRY,
                                        UUID.randomUUID(),
                                        "XF"),
                                new Gate(
                                        ir.point(90),
                                        true,
                                        SignalKind.BLOCK,
                                        UUID.randomUUID(),
                                        "99",
                                        pass),
                                new Gate(
                                        ir.point(90),
                                        false,
                                        SignalKind.BLOCK,
                                        UUID.randomUUID(),
                                        "100",
                                        pass),
                                new Gate(
                                        ir.point(150),
                                        true,
                                        SignalKind.BLOCK,
                                        UUID.randomUUID(),
                                        "101",
                                        pass),
                                new Gate(
                                        ir.point(150),
                                        false,
                                        SignalKind.BLOCK,
                                        UUID.randomUUID(),
                                        "102",
                                        pass),
                                new Gate(
                                        ir.point(250),
                                        true,
                                        SignalKind.ENTRY,
                                        UUID.randomUUID(),
                                        "Y",
                                        SignalConfiguration.Preset.ENTRY.configuration())),
                        List.of(
                                new Insulator(ir.point(90), UUID.randomUUID()),
                                new Insulator(ir.point(150), UUID.randomUUID())),
                        Set.of());
        var irRoute = new Route(new RouteService(line, dir, 0));
        irRoute.adopted = new RoutePlan();
        double from = reversedDraw ? 250 : 50;
        double to = reversedDraw ? 50 : 250;
        irRoute.adopted.start = new Waypoint(ir.point(from));
        irRoute.adopted.end = new Waypoint(ir.point(to));
        irRoute.adopted.path = List.of(new Leg("main", from, to));
        irRoute.mileage.add(SurveyFixtures.mark(ir.point(60), 10_060_000));
        irRoute.mileage.add(SurveyFixtures.mark(ir.point(240), 10_240_000));
        interval.routes.add(irRoute);
        return List.of(interval);
    }

    private static cn.kycraft.kuayue.interlocking.design.Station64DTest.CompiledRuntime
            compileRuntime(InterlockingProject p) {
        return new cn.kycraft.kuayue.interlocking.design.Station64DTest.CompiledRuntime(p);
    }

    private static void resetSignals(
            DesignTrial trial,
            cn.kycraft.kuayue.interlocking.design.Station64DTest.CompiledRuntime sim,
            String f,
            String b) {
        for (var id : List.of(f, b)) {
            for (var lamp : List.of("H", "U", "LU", "L", "UU", "UUS")) {
                if (trial != null) trial.set(id, "显示 " + lamp, OFF);
                if (sim != null) sim.input(id, "显示 " + lamp, OFF);
            }
            if (trial != null) trial.set(id, "开放", OFF);
            if (sim != null) sim.input(id, "开放", OFF);
        }
    }

    private static Map<String, String> stepRuntime(
            cn.kycraft.kuayue.interlocking.design.Station64DTest.CompiledRuntime sim,
            String track,
            int baseTick) {
        return sim.stepCodes(track, baseTick);
    }

    private static Map<String, String> stepTrial(DesignTrial trial, InterlockingProject p, String track) {
        var got = trial.advance(p, "", null).trackCodes().get(track);
        return got == null ? Map.of() : got;
    }

    private static void setDirection(
            DesignTrial trial,
            cn.kycraft.kuayue.interlocking.design.Station64DTest.CompiledRuntime sim,
            InterlockingProject project,
            LogicGraph.Value down,
            LogicGraph.Value up) {
        project.plan.signals.forEach((id, gate) -> {
            if (!gate.entry()) return;
            var receive = gate.forward() ? down : up;
            trial.set(id, "接收方向", receive);
            sim.input(id, "接收方向", receive);
        });
    }

    private static void assertDoubleTrackCase(RouteService.Direction dir, boolean reversedDraw) {
        String band = dir.title;
        String otherBand = band.equals("下行") ? "上行" : "下行";
        var orig =
                new InterlockingProject(
                        blockCorridor(dir, reversedDraw), new InterlockingProject.Edits());
        var p = Station6502.generate(orig, standard).project();
        var blocks = p.plan.ways.values().stream().filter(w -> w.block()).toList();
        var w =
                blocks.stream()
                        .filter(v -> p.plan.signals.get(v.to()).number().equals("101"))
                        .findFirst()
                        .orElseThrow();
        String track = w.tracks().getFirst();
        var opp =
                blocks.stream()
                        .filter(v -> !v.id().equals(w.id()) && v.tracks().contains(track))
                        .findFirst()
                        .orElseThrow();

        assertEquals(band, p.station.blockBand(w));
        assertEquals(band, p.station.blockBand(opp));
        assertEquals("下行", p.station.blockDirection(w));
        assertEquals("上行", p.station.blockDirection(opp));

        var sim = compileRuntime(p);
        var trial = new DesignTrial(p);
        int t = 0;

        // An area setting cannot replace missing FJ contacts.
        trial.set(w.area(), "下行", ON);
        trial.set(w.area(), "上行", OFF);
        sim.input(w.area(), "下行", ON);
        sim.input(w.area(), "上行", OFF);
        trial.set(w.to(), "显示 L", ON);
        sim.input(w.to(), "显示 L", ON);
        assertEquals("无码", stepTrial(trial, p, track).get(band));
        assertEquals("无码", stepRuntime(sim, track, t).get(band));
        t += 5;

        // Forward running: 101=L, 100=dark -> band: L
        setDirection(trial, sim, p, ON, OFF);
        resetSignals(trial, sim, w.to(), opp.to());
        trial.set(w.to(), "显示 L", ON);
        trial.set(w.to(), "开放", ON);
        sim.input(w.to(), "显示 L", ON);
        sim.input(w.to(), "开放", ON);
        assertEquals("L", stepTrial(trial, p, track).get(band));
        assertEquals("无码", stepTrial(trial, p, track).get(otherBand));
        assertEquals("L", stepRuntime(sim, track, t).get(band));
        assertEquals("无码", stepRuntime(sim, track, t).get(otherBand));
        t += 5;

        // Forward running: 101=L, 100=H -> band: L (NOT HU!)
        trial.set(opp.to(), "显示 H", ON);
        sim.input(opp.to(), "显示 H", ON);
        assertEquals("L", stepTrial(trial, p, track).get(band));
        assertEquals("无码", stepTrial(trial, p, track).get(otherBand));
        assertEquals("L", stepRuntime(sim, track, t).get(band));
        assertEquals("无码", stepRuntime(sim, track, t).get(otherBand));
        t += 5;

        // Reverse running: 101=H, 100=L -> band: L (NOT HU!)
        setDirection(trial, sim, p, OFF, ON);
        resetSignals(trial, sim, w.to(), opp.to());
        trial.set(w.to(), "显示 H", ON);
        trial.set(opp.to(), "显示 L", ON);
        trial.set(opp.to(), "开放", ON);
        sim.input(w.to(), "显示 H", ON);
        sim.input(opp.to(), "显示 L", ON);
        sim.input(opp.to(), "开放", ON);
        assertEquals("L", stepTrial(trial, p, track).get(band));
        assertEquals("无码", stepTrial(trial, p, track).get(otherBand));
        assertEquals("L", stepRuntime(sim, track, t).get(band));
        assertEquals("无码", stepRuntime(sim, track, t).get(otherBand));
        t += 5;

        // Unestablished direction (OFF/OFF): must not emit L or HU.
        setDirection(trial, sim, p, OFF, OFF);
        assertEquals("无码", stepTrial(trial, p, track).get(band));
        assertEquals("无码", stepRuntime(sim, track, t).get(band));
        t += 5;

        // Conflicting direction (ON/ON): must not emit L or HU.
        setDirection(trial, sim, p, ON, ON);
        assertEquals("无码", stepTrial(trial, p, track).get(band));
        assertEquals("无码", stepRuntime(sim, track, t).get(band));
    }

    @Test
    void doubleTrackReverseRedDoesNotOverrideForwardGreenInTrialOrCompiledRuntime() {
        assertDoubleTrackCase(DOWN, false);
        assertDoubleTrackCase(UP, false);
        assertDoubleTrackCase(UP, true);
    }

    @Test
    void sharedSingleTrackSelectsOneBandByDirectionFeedback() {
        var docs = blockCorridor(BOTH, false);
        MainlineSharing6502Test.addLine(docs, 0, BOTH, false);
        RouteMileage.reverseInPlace(docs.getFirst().routes.getLast());
        var orig = new InterlockingProject(docs, new InterlockingProject.Edits());
        var p = Station6502.generate(orig, standard).project();
        var blocks = p.plan.ways.values().stream().filter(w -> w.block()).toList();
        var w =
                blocks.stream()
                        .filter(v -> p.plan.signals.get(v.to()).number().equals("101"))
                        .findFirst()
                        .orElseThrow();
        String track = w.tracks().getFirst();
        var opp =
                blocks.stream()
                        .filter(v -> !v.id().equals(w.id()) && v.tracks().contains(track))
                        .findFirst()
                        .orElseThrow();

        assertEquals("下行", p.station.blockBand(w));
        assertEquals("上行", p.station.blockBand(opp));

        var sim = compileRuntime(p);
        var trial = new DesignTrial(p);
        setDirection(trial, sim, p, ON, OFF);
        resetSignals(trial, sim, w.to(), opp.to());
        trial.set(w.to(), "显示 L", ON);
        trial.set(w.to(), "开放", ON);
        sim.input(w.to(), "显示 L", ON);
        sim.input(w.to(), "开放", ON);
        assertEquals("L", stepTrial(trial, p, track).get("下行"));
        assertEquals("无码", stepTrial(trial, p, track).get("上行"));
        assertEquals("L", stepRuntime(sim, track, 0).get("下行"));
        assertEquals("无码", stepRuntime(sim, track, 0).get("上行"));

        trial.set(opp.to(), "显示 H", ON);
        sim.input(opp.to(), "显示 H", ON);
        assertEquals("L", stepTrial(trial, p, track).get("下行"));
        assertEquals("无码", stepTrial(trial, p, track).get("上行"));
        assertEquals("L", stepRuntime(sim, track, 5).get("下行"));
        assertEquals("无码", stepRuntime(sim, track, 5).get("上行"));

        setDirection(trial, sim, p, OFF, ON);
        assertEquals("无码", stepTrial(trial, p, track).get("下行"));
        assertEquals("HU", stepTrial(trial, p, track).get("上行"));
        assertEquals("无码", stepRuntime(sim, track, 10).get("下行"));
        assertEquals("HU", stepRuntime(sim, track, 10).get("上行"));
    }

    @Test
    void doubleTrackSharedBandOverrideIsStillDirectionGated() {
        var orig = new InterlockingProject(blockCorridor(DOWN, false), new InterlockingProject.Edits());
        var w0 =
                orig.plan.ways.values().stream()
                        .filter(w -> w.block() && orig.plan.signals.get(w.to()).number().equals("101"))
                        .findFirst()
                        .orElseThrow();
        String track = w0.tracks().getFirst();
        var override = new LogicGraph();
        var t = override.add(LogicGraph.Op.TRUE, "", "", 0, 0);
        var out = override.add(LogicGraph.Op.RESULT, track, "L码条件", 150, 0);
        override.wire(t.id, out, 0);
        orig.edits.graphs.put(new InterlockingProject.Page(track, "L码条件").id(), override);
        orig.rebuild();

        var p = Station6502.generate(orig, standard).project();
        var opp =
                p.plan.ways.values().stream()
                        .filter(
                                w ->
                                        w.block()
                                                && !w.id().equals(w0.id())
                                                && w.tracks().contains(track))
                        .findFirst()
                        .orElseThrow();
        var sim = compileRuntime(p);
        var trial = new DesignTrial(p);

        resetSignals(trial, sim, w0.to(), opp.to());
        setDirection(trial, sim, p, ON, OFF);
        assertEquals("L", stepTrial(trial, p, track).get("下行"));
        assertEquals("L", stepRuntime(sim, track, 0).get("下行"));

        setDirection(trial, sim, p, OFF, OFF);
        assertEquals("无码", stepTrial(trial, p, track).get("下行"));
        assertEquals("无码", stepRuntime(sim, track, 5).get("下行"));

        setDirection(trial, sim, p, ON, ON);
        assertEquals("无码", stepTrial(trial, p, track).get("下行"));
        assertEquals("无码", stepRuntime(sim, track, 10).get("下行"));
    }

    @Test
    void mileageConflictBlocksAllThreeScopesEvenWhenStationsSupplyBand() {
        var docs = CorridorFixtures.corridorSheets(true, 0);
        var a = docs.getFirst();
        var b = docs.get(1);
        var iv = docs.getLast();
        a.routes.getFirst().centres.add(new Located(a.map.rails.get(1).point(35)));
        b.routes
                .getFirst()
                .centres
                .add(
                        new Located(
                                b.map.rails.stream()
                                        .filter(r -> r.edge().equals("b1g"))
                                        .findFirst()
                                        .orElseThrow()
                                        .point(35)));
        var badMark = SurveyFixtures.mark(iv.map.rails.getFirst().point(60), 10_999_000);
        iv.routes.getFirst().mileage.add(badMark);

        var scopes = List.of(List.of(iv.id()), List.of(a.id(), iv.id()), List.of(a.id(), b.id(), iv.id()));
        for (var scope : scopes) {
            var p = Phase1MultiAreaTest.configured(docs, scope);
            for (var e : p.station.ends.values())
                p.station.configure(
                        e.gate(), p.station.profile(e.gate()).withLayout(StationDesign.LineLayout.SINGLE));
            p.rebuild();
            var problems = Station6502.signalProblems(p);
            assertTrue(
                    problems.stream().anyMatch(s -> s.contains(RouteMileage.CONFLICT_NON_MONOTONIC)),
                    "scope=" + scope.size() + " problems=" + problems);
            var ex =
                    assertThrows(
                            Station6502.Problem.class,
                            () -> Station6502.generate(p, standard),
                            "scope=" + scope.size());
            assertTrue(ex.getMessage().contains(RouteMileage.CONFLICT_NON_MONOTONIC), ex.getMessage());
        }

        // Fix the conflicting mark -> all 3 scopes pass preflight and generate cleanly.
        iv.routes.getFirst().mileage.remove(badMark);
        iv.routes.getFirst().mileage.add(SurveyFixtures.mark(iv.map.rails.getFirst().point(60), 10_150_000));
        for (var scope : scopes) {
            var p = Phase1MultiAreaTest.configured(docs, scope);
            for (var e : p.station.ends.values())
                p.station.configure(
                        e.gate(), p.station.profile(e.gate()).withLayout(StationDesign.LineLayout.SINGLE));
            p.rebuild();
            assertTrue(Station6502.signalProblems(p).isEmpty(), () -> Station6502.signalProblems(p).toString());
            var built = Station6502.generate(p, standard).project();
            assertTrue(built.check().isEmpty(), () -> built.check().toString());
            assertTrue(
                    cn.kycraft.kuayue.interlocking.design.Station64DTest.printSheetCount(built)
                            > 0);
        }
    }

    @Test
    void neighborStationStillFillsMissingIntervalMarksWhenNoConflictExists() {
        var docs = CorridorFixtures.corridorSheets(true, 0);
        var a = docs.getFirst();
        var iv = docs.getLast();
        iv.routes.getFirst().mileage.clear();

        var p = Phase1MultiAreaTest.configured(docs, List.of(a.id(), iv.id()));
        var block =
                p.plan.ways.values().stream()
                        .filter(w -> w.block() && w.area().equals(iv.id().toString()))
                        .findFirst()
                        .orElseThrow();
        assertFalse(p.station.blockBand(block).isEmpty());
        assertEquals("", p.station.blockIssue(block));
    }

    @Test
    void lineSelectionCannotMaskDownAndUpDirectionConflictAtEntry() {
        var a = CorridorFixtures.corridorSheets(true, 0).getFirst();
        var r = a.routes.getFirst();
        var r2 = r.copy();
        r2.id = UUID.randomUUID();
        r.service = new RouteService(r.service.line(), DOWN, 0);
        r2.service = new RouteService(r.service.line(), UP, 0);
        RouteMileage.reverseInPlace(r2);
        a.routes.add(r2);

        var p = Phase1MultiAreaTest.configured(List.of(a), List.of(a.id()));
        assertFalse(p.station.ends.isEmpty());
        for (var e : p.station.ends.values()) {
            assertTrue(
                    p.station.problem(e.gate()).contains("站口同时绑定上行与下行正线"),
                    p.station.problem(e.gate()));
            p.station.data.lines.put(e.gate(), e.lineId());
        }
        p.rebuild();
        for (var e : p.station.ends.values()) {
            assertTrue(
                    p.station.problem(e.gate()).contains("站口同时绑定上行与下行正线"),
                    p.station.problem(e.gate()));
            assertEquals("", e.receivingBand());
        }
        var preflight = Station6502.signalProblems(p);
        assertTrue(
                preflight.stream().anyMatch(s -> s.contains("站口同时绑定上行与下行正线")),
                preflight::toString);
        var ex = assertThrows(Station6502.Problem.class, () -> Station6502.generate(p, standard));
        assertTrue(ex.getMessage().contains("站口同时绑定上行与下行正线"), ex.getMessage());
    }

    @Test
    void surveyedLayoutAndUseContradictionsWithProfileAreRejected() {
        // Surveyed SINGLE/BOTH vs configured DOUBLE/64F.
        var single = CorridorFixtures.corridorSheets(false, 0).getFirst();
        var pSingle = new InterlockingProject(List.of(single), new InterlockingProject.Edits());
        String sfa =
                pSingle.plan.signals.entrySet().stream()
                        .filter(e -> "SFA".equals(e.getValue().number()))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        pSingle.station.configure(
                sfa,
                new StationDesign.Profile(
                        StationDesign.LineLayout.DOUBLE,
                        StationDesign.Use.OUT,
                        StationDesign.BlockEquipment.F64,
                        StationDesign.Detection.NONE,
                        StationDesign.BlockMode.SEMI_AUTOMATIC,
                        false,
                        false));
        assertTrue(pSingle.station.problem(sfa).contains("设计线数（复线）与测绘正线（单线）不一致"));
        assertTrue(
                Station6502.signalProblems(pSingle).stream()
                        .anyMatch(s -> s.contains("设计线数（复线）与测绘正线（单线）不一致")));
        assertThrows(Station6502.Problem.class, () -> Station6502.generate(pSingle, standard));

        // Surveyed DOUBLE/OUT vs configured SINGLE/64D.
        var dbl = CorridorFixtures.corridorSheets(false, 0).getFirst();
        dbl.routes.getFirst().service =
                new RouteService(dbl.routes.getFirst().service.line(), DOWN, 0);
        var pDouble = new InterlockingProject(List.of(dbl), new InterlockingProject.Edits());
        String sfaDouble =
                pDouble.plan.signals.entrySet().stream()
                        .filter(e -> "SFA".equals(e.getValue().number()))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        pDouble.station.configure(
                sfaDouble,
                new StationDesign.Profile(
                        StationDesign.LineLayout.SINGLE,
                        StationDesign.Use.BOTH,
                        StationDesign.BlockEquipment.D64,
                        StationDesign.Detection.NONE,
                        StationDesign.BlockMode.SEMI_AUTOMATIC,
                        false,
                        false));
        assertTrue(pDouble.station.problem(sfaDouble).contains("设计线数（单线）与测绘正线（复线）不一致"));
        assertThrows(Station6502.Problem.class, () -> Station6502.generate(pDouble, standard));

        // Surveyed DOUBLE/OUT vs configured DOUBLE/IN/64F.
        pDouble.station.configure(
                sfaDouble,
                new StationDesign.Profile(
                        StationDesign.LineLayout.DOUBLE,
                        StationDesign.Use.IN,
                        StationDesign.BlockEquipment.F64,
                        StationDesign.Detection.NONE,
                        StationDesign.BlockMode.SEMI_AUTOMATIC,
                        false,
                        false));
        assertTrue(pDouble.station.problem(sfaDouble).contains("设计行别（正向接车）与测绘正线（正向发车）不一致"));
        assertThrows(Station6502.Problem.class, () -> Station6502.generate(pDouble, standard));
    }

    @Test
    void manualCompileAndPrintRejectsMileageConflictEvenWhenAutoGenerateIsDismissed()
            throws Exception {
        // 1. Pure interval with non-monotonic mileage: dismissing auto-gen popup and clicking
        // "文件 → 编译并出图" (RelayEquipment.planPrint) or "文件 → 检查工程" (check) must fail.
        var docs = CorridorFixtures.corridorSheets(true, 0);
        var a = docs.get(0);
        var b = docs.get(1);
        var iv = docs.get(2);
        iv.routes.getFirst().mileage.add(
                SurveyFixtures.mark(iv.map.rails.getFirst().point(60), 10_999_000));

        var pureIv = Phase1MultiAreaTest.configured(docs, List.of(iv.id()));
        assertThrows(Station6502.Problem.class, () -> Station6502.generate(pureIv, standard));
        assertTrue(
                pureIv.check().stream().anyMatch(m -> m.contains(RouteMileage.CONFLICT_NON_MONOTONIC)),
                () -> pureIv.check().toString());
        var purePrintEx =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> cn.kycraft.kuayue.interlocking.design.RelayEquipmentPrintTest.compileForPrint(pureIv));
        assertTrue(
                purePrintEx.getMessage().contains(RouteMileage.CONFLICT_NON_MONOTONIC),
                purePrintEx.getMessage());

        // 2. Co-managed station + conflicting interval where station already has a generated panel:
        // manual print must STILL reject the conflicting interval.
        var validARaw = Phase1MultiAreaTest.configured(List.of(a), List.of(a.id()));
        for (var e : validARaw.station.ends.values()) {
            validARaw.station.configure(
                    e.gate(),
                    validARaw.station.profile(e.gate()).withLayout(StationDesign.LineLayout.SINGLE));
        }
        var validBuilt = Station6502.generate(validARaw, standard).project();
        var coEdits = validBuilt.edits;
        coEdits.station.managedAreas.clear();
        coEdits.station.managedAreas.addAll(List.of(a.id(), iv.id()));
        var coProject =
                new InterlockingProject(List.of(a, iv, b), coEdits);
        for (var e : coProject.station.ends.values()) {
            if (coProject.station.manages(e.area())) {
                coProject.station.configure(
                        e.gate(),
                        coProject.station.profile(e.gate()).withLayout(StationDesign.LineLayout.SINGLE));
            }
        }
        assertTrue(coProject.edits.panels.containsKey(a.id().toString()));
        assertTrue(
                coProject.check().stream().anyMatch(m -> m.contains(RouteMileage.CONFLICT_NON_MONOTONIC)),
                () -> coProject.check().toString());
        var coPrintEx =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> cn.kycraft.kuayue.interlocking.design.RelayEquipmentPrintTest.compileForPrint(coProject));
        assertTrue(
                coPrintEx.getMessage().contains(RouteMileage.CONFLICT_NON_MONOTONIC),
                coPrintEx.getMessage());

        // 3. Single-line pure interval with missing mileage marks: manual print must also reject.
        var noMarks = CorridorFixtures.corridorSheets(false, 0);
        var noMarksIv = noMarks.get(2);
        noMarksIv.routes.getFirst().mileage.clear();
        var noMarksProject =
                new InterlockingProject(List.of(noMarksIv), new InterlockingProject.Edits());
        assertThrows(
                Station6502.Problem.class, () -> Station6502.generate(noMarksProject, standard));
        assertFalse(noMarksProject.check().isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> cn.kycraft.kuayue.interlocking.design.RelayEquipmentPrintTest.compileForPrint(noMarksProject));
    }

    @Test
    void marksOnIsolatedLineDoNotBlankOtherBlockCarriers() {
        var sheet = blockCorridor(DOWN, false).getFirst();
        var isolated = SurveyFixtures.rail("isolated", 0, 50, "L", "R", 300, 350);
        var rails = new ArrayList<>(sheet.map.rails);
        rails.add(isolated);
        sheet.map = new SurveyRails(rails, sheet.map.gates, sheet.map.insulators, sheet.map.turns);
        var line = UUID.randomUUID();
        sheet.lines.add(new Line(line, "独立线"));
        var bad = new Route(new RouteService(line, BOTH, 0));
        bad.mileage.add(SurveyFixtures.mark(isolated.point(25), 10_000));
        bad.mileage.add(SurveyFixtures.mark(isolated.point(25), 50_000));
        sheet.routes.add(bad);
        assertTrue(RouteMileage.orientAll(List.of(sheet)).result(sheet, bad).conflict());
        var p = new InterlockingProject(List.of(sheet), new InterlockingProject.Edits());
        var blocks = p.plan.ways.values().stream().filter(w -> w.block()).toList();
        assertEquals(6, blocks.size());
        assertTrue(blocks.stream().allMatch(w -> !p.station.blockBand(w).isEmpty()));
        assertTrue(Station6502.signalProblems(p).isEmpty(), () -> Station6502.signalProblems(p).toString());
        var main = sheet.map.rails.getFirst();
        bad.mileage.clear();
        bad.mileage.add(SurveyFixtures.mark(main.point(120), 10_000));
        bad.mileage.add(SurveyFixtures.mark(main.point(120), 50_000));
        var affected = new InterlockingProject(List.of(sheet), new InterlockingProject.Edits());
        assertTrue(Station6502.signalProblems(affected).stream()
                .anyMatch(s -> s.contains(RouteMileage.CONFLICT_SAME_POS)));
    }
}
