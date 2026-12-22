package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.survey.CorridorFixtures;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocumentCodec;

import org.junit.jupiter.api.Test;

import java.util.*;

class AxleBlockTest {
    private static Value read(DesignTrial t, InterlockingProject p, String owner, String port) {
        return t.current(p, new Page(owner, port));
    }

    private static String blockButton(Station64DTest.PairRig rig, boolean stationA, String code) {
        var doc = stationA ? rig.docA() : rig.docB();
        String gate = stationA ? rig.gateA() : rig.gateB();
        return Td5Layout.elementId(doc.id().toString(), "block/" + gate, code);
    }

    private static String zqaButtonForSignal(InterlockingProject p, String signalId) {
        String lxz = Station64DTest.lxzForSignal(p, signalId);
        var inst = p.edits.instances.get(lxz);
        var tpl = p.edits.templates.get(inst.template());
        String fRole =
                tpl.roles.entrySet().stream()
                        .filter(r -> "F".equals(r.getValue().id()))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        String fId = inst.children().get(fRole).target();
        for (var driver : p.combinations.drivers.getOrDefault(new Page(fId, "#ZQA"), List.of())) {
            var g = p.graph(driver);
            var out = g.output();
            int slot = out.bindings.indexOf("#ZQA");
            if (slot >= 0) {
                int srcId = out.sources.get(slot);
                var src = g.nodes.stream().filter(n -> n.id == srcId).findFirst().orElse(null);
                if (src != null && src.op == LogicGraph.Op.READ) return src.target;
            }
        }
        throw new AssertionError("missing ZQA button for signal " + signalId);
    }

    private static ChannelKey axleChannel(InterlockingProject p, String azbOwner) {
        return p.edits.externalBindings.get(new Page(azbOwner, "#axleHealthy").id()).channel();
    }

    private static void setBothAxles(
            Station64DTest.PairRig rig,
            DesignTrial tA,
            DesignTrial tB,
            ChannelKey ch,
            long inA,
            long outA,
            int genA,
            boolean healthyA,
            long inB,
            long outB,
            int genB,
            boolean healthyB) {
        tA.setAxleReading(ch, new RelayExchange.AxleReading(ch, inA, outA, genA, healthyA));
        tB.setAxleReading(ch, new RelayExchange.AxleReading(ch, inB, outB, genB, healthyB));
    }

    private static void tick(RelayExchange ex, DesignTrial tA, DesignTrial tB, int count) {
        for (int i = 0; i < count; i++) ex.stepTrials(List.of(tA, tB));
    }

    @Test
    void surveyMergePlanAndDesignMatchingHandleAutoMultipleAndMissingAxleCounters() {
        // Missing axle counters -> axleProblem reports error.
        var missingSheets = Station64DTest.corridorSheets(false, 0);
        var missingProj =
                new InterlockingProject(
                        List.of(missingSheets.get(0), missingSheets.get(2), missingSheets.get(1)),
                        new InterlockingProject.Edits());
        String missingGate = Station64DTest.signalByNumber(missingProj, "SFA");
        missingProj.station.data.uses.put(missingGate, StationDesign.Use.BOTH);
        missingProj.station.configure(
                missingGate, new StationDesign.Profile(StationDesign.Block.STATION, true, false));
        missingProj.rebuild();
        assertTrue(missingProj.station.axleCandidates(missingGate).isEmpty());
        assertFalse(missingProj.station.axleProblem(missingGate).isEmpty());

        // Single axle counter -> auto-matched cleanly, plan exposes Kind.AXLE_COUNTER, codec round-trips.
        var oneSheets = Station64DTest.corridorSheets(true, 0);
        var roundTrip =
                SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(oneSheets.get(0)));
        assertEquals(1, roundTrip.map().axleCounters.size());
        assertEquals(
                1,
                CorridorFixtures.mergedAxleCount(oneSheets.get(0), oneSheets.get(0)),
                "SheetMerge must dedup identical axle counters");
        var oneProj =
                new InterlockingProject(
                        List.of(oneSheets.get(0), oneSheets.get(2), oneSheets.get(1)),
                        new InterlockingProject.Edits());
        String oneGate = Station64DTest.signalByNumber(oneProj, "SFA");
        oneProj.station.data.uses.put(oneGate, StationDesign.Use.BOTH);
        oneProj.station.configure(
                oneGate, new StationDesign.Profile(StationDesign.Block.STATION, true, false));
        oneProj.rebuild();
        assertEquals(1, oneProj.station.axleCandidates(oneGate).size());
        assertFalse(oneProj.station.axleCounter(oneGate).isEmpty());
        assertEquals("", oneProj.station.axleProblem(oneGate));
        assertFalse(oneProj.plan.of(InterlockingPlan.Kind.AXLE_COUNTER).isEmpty());

        // Multiple axle counters -> requires explicit selection.
        var multiSheets = Station64DTest.corridorSheets(true, 1);
        var multiProj =
                new InterlockingProject(
                        List.of(multiSheets.get(0), multiSheets.get(2), multiSheets.get(1)),
                        new InterlockingProject.Edits());
        String multiGate = Station64DTest.signalByNumber(multiProj, "SFA");
        multiProj.station.data.uses.put(multiGate, StationDesign.Use.BOTH);
        multiProj.station.configure(
                multiGate, new StationDesign.Profile(StationDesign.Block.STATION, true, false));
        multiProj.rebuild();
        var candidates = multiProj.station.axleCandidates(multiGate);
        assertEquals(2, candidates.size());
        assertFalse(multiProj.station.axleProblem(multiGate).isEmpty());
        multiProj.station.data.axleCounters.put(multiGate, candidates.get(1));
        assertEquals(candidates.get(1), multiProj.station.axleCounter(multiGate));
        assertEquals("", multiProj.station.axleProblem(multiGate));
    }

    @Test
    void relayExchangeAggregateAxlesIsFailSafe() {
        var ch = ChannelKey.shared("minecraft:overworld", "A@1", "B@1", "axle_count");
        // Fewer than two counters -> unhealthy & occupied.
        var one = RelayExchange.aggregateAxles(List.of(new RelayExchange.AxleReading(ch, 0, 0, 0, true)));
        assertFalse(one.healthy());
        assertFalse(one.clear());
        // Balanced -> healthy & clear.
        var clear =
                RelayExchange.aggregateAxles(
                        List.of(
                                new RelayExchange.AxleReading(ch, 4, 0, 1, true),
                                new RelayExchange.AxleReading(ch, 0, 4, 1, true)));
        assertTrue(clear.healthy());
        assertTrue(clear.clear());
        assertEquals(0, clear.netAxles());
        // Positive net -> healthy & occupied.
        var occ =
                RelayExchange.aggregateAxles(
                        List.of(
                                new RelayExchange.AxleReading(ch, 4, 0, 1, true),
                                new RelayExchange.AxleReading(ch, 0, 2, 1, true)));
        assertTrue(occ.healthy());
        assertFalse(occ.clear());
        assertEquals(2, occ.netAxles());
        // Negative net -> unhealthy & occupied.
        var neg =
                RelayExchange.aggregateAxles(
                        List.of(
                                new RelayExchange.AxleReading(ch, 2, 0, 1, true),
                                new RelayExchange.AxleReading(ch, 0, 4, 1, true)));
        assertFalse(neg.healthy());
        assertFalse(neg.clear());
        // Reset generation mismatch -> unhealthy & occupied.
        var mismatch =
                RelayExchange.aggregateAxles(
                        List.of(
                                new RelayExchange.AxleReading(ch, 0, 0, 1, true),
                                new RelayExchange.AxleReading(ch, 0, 0, 2, true)));
        assertFalse(mismatch.healthy());
        assertFalse(mismatch.clear());
        // Either counter unhealthy -> unhealthy & occupied.
        var bad =
                RelayExchange.aggregateAxles(
                        List.of(
                                new RelayExchange.AxleReading(ch, 0, 0, 1, true),
                                new RelayExchange.AxleReading(ch, 0, 0, 1, false)));
        assertFalse(bad.healthy());
        assertFalse(bad.clear());
    }

    @Test
    void relayPlanCompilesAxleBindingsAndCodecValidates() {
        var rig = Station64DTest.buildPair(StationDesign.Block.STATION, true);
        var planA = new RelayPlan(rig.a());
        assertFalse(planA.axleBindings.isEmpty(), "axleBindings must compile");
        var encoded = RelayPlanCodec.encode(planA);
        var decoded = RelayPlanCodec.decode(encoded);
        assertEquals(planA.axleBindings.size(), decoded.axleBindings.size());
        assertEquals(planA.axleBindings.getFirst().channel(), decoded.axleBindings.getFirst().channel());
        assertFalse(
                Collections.disjoint(
                        planA.terminals,
                        rig.a().plan.of(InterlockingPlan.Kind.AXLE_COUNTER)),
                "RelayCompiler.terminals must include AXLE_COUNTER");
    }

    @Test
    void td5PlacesAzbElementsIndependentlyWithoutTouchingEntryRepeaters() {
        var rig = Station64DTest.buildPair(StationDesign.Block.STATION, true);
        var panelA = rig.a().edits.panels.get(rig.docA().id().toString());
        assertNotNull(panelA);
        String source = "block/" + rig.gateA();
        for (String code : List.of("BAND_R", "BAND_W", "FQD", "JQD", "GZD", "FLA")) {
            String id = Td5Layout.elementId(rig.docA().id().toString(), source, code);
            var el = panelA.elements().get(id);
            assertNotNull(el, "missing AZB element " + code);
            assertEquals(source, el.source());
        }
        var repeaterLamps =
                panelA.fixtures().stream()
                        .filter(
                                f -> {
                                    var el = panelA.elements().get(f.element());
                                    return el != null
                                            && el.role() == Td5Layout.Role.LAMP
                                            && rig.gateA().equals(el.source());
                                })
                        .map(Td5Layout.Fixture::color)
                        .toList();
        assertEquals(3, repeaterLamps.size());
        assertEquals(
                Set.of(Td5Layout.Hue.RED, Td5Layout.Hue.WHITE, Td5Layout.Hue.GREEN),
                Set.copyOf(repeaterLamps));
    }

    @Test
    void autoDirectionOccupancyReleaseConflictAndDualConfirmedReset() {
        var rig = Station64DTest.buildPair(StationDesign.Block.STATION, true);
        var ex = new RelayExchange();
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        var ch = axleChannel(rig.a(), rig.b1A());
        assertEquals(ch, axleChannel(rig.b(), rig.b1B()));

        setBothAxles(rig, tA, tB, ch, 0, 0, 0, true, 0, 0, 0, true);
        Station64DTest.initStationTracks(tA, rig.a());
        Station64DTest.initStationTracks(tB, rig.b());
        tick(ex, tA, tB, 4);

        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@QZJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@QZJ"));

        // Automatic direction establishment on A's real TD5 departure route lock (S1A -> SFA).
        String lxzExitA = Station64DTest.lxzForSignal(rig.a(), rig.exitA());
        Station64DTest.pressRoute(ex, tA, tB, tA, rig.a(), "S1A", "SFA", 80);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@FQJ"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@permit"));
        assertEquals(Value.ON, read(tA, rig.a(), lxzExitA, "@LXJ"), "S1A exit signal must open on FQJ");
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@JQJ"));

        // Train enters interval (+4 axles on A) -> QZJ drops, ZJJ latches.
        setBothAxles(rig, tA, tB, ch, 4, 0, 0, true, 0, 0, 0, true);
        tA.occupation(rig.firstTrackA(), Value.ON);
        tick(ex, tA, tB, 6);
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@QZJ"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@ZJJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b1B(), "@QZJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@ZJJ"));

        // Clear departure route through approach track and complete full arrival on B (4 out) -> auto-release!
        tA.occupation(rig.approachTrack(), Value.ON);
        tB.occupation(rig.approachTrack(), Value.ON);
        tA.occupation(rig.firstTrackA(), Value.OFF);
        tick(ex, tA, tB, 10);
        tB.occupation(rig.firstTrackB(), Value.ON);
        tick(ex, tA, tB, 6);
        tA.occupation(rig.approachTrack(), Value.OFF);
        tB.occupation(rig.approachTrack(), Value.OFF);
        tB.occupation(rig.firstTrackB(), Value.OFF);
        setBothAxles(rig, tA, tB, ch, 4, 0, 0, true, 0, 4, 0, true);
        tick(ex, tA, tB, 70);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@QZJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@FQJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@ZJJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b1B(), "@JQJ"));

        // Same-tick opposing departure conflict -> CTJ latches, neither gets FQJ.
        String s1aLa = Station64DTest.buttonByName(rig.a(), "S1A LA");
        String sfaLa = Station64DTest.buttonByName(rig.a(), "SFA LA");
        String x1bLa = Station64DTest.buttonByName(rig.b(), "X1B LA");
        String xbLa = Station64DTest.buttonByName(rig.b(), "XB LA");
        tA.button(s1aLa, true);
        tA.button(s1aLa, false);
        tB.button(x1bLa, true);
        tB.button(x1bLa, false);
        tick(ex, tA, tB, 2);
        tA.button(sfaLa, true);
        tA.button(sfaLa, false);
        tB.button(xbLa, true);
        tB.button(xbLa, false);
        tick(ex, tA, tB, 80);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@CTJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@CTJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@FQJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b1B(), "@FQJ"));
        // Normal cancel (ZQA + start LA) clears both blocked departure routes and drops CTJ.
        String zqaA = zqaButtonForSignal(rig.a(), rig.exitA());
        String zqaB = zqaButtonForSignal(rig.b(), rig.exitB());
        tA.set(zqaA, "按下", Value.ON);
        tA.set(s1aLa, "按下", Value.ON);
        tB.set(zqaB, "按下", Value.ON);
        tB.set(x1bLa, "按下", Value.ON);
        tick(ex, tA, tB, 6);
        tA.set(s1aLa, "按下", Value.OFF);
        tA.set(zqaA, "按下", Value.OFF);
        tB.set(x1bLa, "按下", Value.OFF);
        tB.set(zqaB, "按下", Value.OFF);
        tick(ex, tA, tB, 10);
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@CTJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b1B(), "@CTJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@fault"));

        // Negative net axle fault -> QZJ drops, fault lamp ON; dual FLA reset pulses RST_CMD.
        setBothAxles(rig, tA, tB, ch, 2, 0, 0, true, 0, 4, 0, true);
        tick(ex, tA, tB, 3);
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@QZJ"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@fault"));

        tA.set(blockButton(rig, true, "FLA"), "按下", Value.ON);
        tick(ex, tA, tB, 3);
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@RST_CMD"), "single end must not emit RST_CMD");
        tB.set(blockButton(rig, false, "FLA"), "按下", Value.ON);
        boolean sawCmdA = false, sawCmdB = false;
        for (int i = 0; i < 6; i++) {
            ex.stepTrials(List.of(tA, tB));
            sawCmdA |= read(tA, rig.a(), rig.b1A(), "@RST_CMD") == Value.ON;
            sawCmdB |= read(tB, rig.b(), rig.b1B(), "@RST_CMD") == Value.ON;
        }
        assertTrue(sawCmdA && sawCmdB, "both stations must raise RST_CMD on dual FLA");

        // Simulate RelayField.publish() rising-edge resetGen bump + counter zeroing -> QZJ recovers.
        setBothAxles(rig, tA, tB, ch, 0, 0, 1, true, 0, 0, 1, true);
        tA.set(blockButton(rig, true, "FLA"), "按下", Value.OFF);
        tB.set(blockButton(rig, false, "FLA"), "按下", Value.OFF);
        tick(ex, tA, tB, 4);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@QZJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@fault"));
    }
}
