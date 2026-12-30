package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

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

    static String zqaButtonForSignal(InterlockingProject p, String signalId) {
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
        var peer = axleChannel(rig.b(), Station64DTest.instanceByName(rig.b(), "计轴柜 XB"));
        tB.setAxleReading(peer, new RelayExchange.AxleReading(peer, inB, outB, genB, healthyB));
    }

    private static void tick(RelayExchange ex, DesignTrial tA, DesignTrial tB, int count) {
        for (int i = 0; i < count; i++) ex.stepTrials(List.of(tA, tB));
    }

    @Test
    void counterSelectionComesOnlyFromThePhysicalRow() {
        for (int n : new int[] {-1, 0, 1}) {
            var docs = Station64DTest.corridorSheets(n >= 0, Math.max(n, 0));
            var p = new InterlockingProject(docs, new InterlockingProject.Edits());
            String gate = Station64DTest.signalByNumber(p, "SFA");
            p.station.configure(
                    gate,
                    new StationDesign.Profile(
                            StationDesign.LineLayout.SINGLE,
                            StationDesign.Use.BOTH,
                            StationDesign.BlockEquipment.D64,
                            StationDesign.Detection.AXLE_COUNTER,
                            StationDesign.BlockMode.AUTO_INTERSTATION,
                            false,
                            false));
            assertEquals(n < 0, !p.station.axleProblem(gate).isEmpty());
            if (n >= 0) {
                assertEquals(
                        docs.getFirst().map().axleCounters.getFirst(),
                        p.station.terminal(gate).head());
                assertEquals(
                        n + 1,
                        cn.kycraft.kuayue.interlocking.survey.CorridorFixtures.mergedAxleCount(
                                docs.getFirst(), docs.getFirst()));
            }
        }
    }

    @Test
    void relayExchangeAggregateAxlesIsFailSafe() {
        var ch = ChannelKey.device("minecraft:overworld", "A@1", "axle_count");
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
    void invalidFramesNeverProveClear() {
        var a =
                ChannelKey.terminal(
                        "minecraft:overworld",
                        UUID.randomUUID(),
                        ChannelKey.Port.AXLE,
                        ChannelKey.Direction.RX);
        var b =
                ChannelKey.terminal(
                        "minecraft:overworld",
                        UUID.randomUUID(),
                        ChannelKey.Port.AXLE,
                        ChannelKey.Direction.RX);
        var first = new RelayExchange.AxleReading(a, Long.MAX_VALUE, 0, 7, true);
        var second = new RelayExchange.AxleReading(b, 1, 0, 7, true);
        for (var invalid :
                List.of(
                        List.of(first, second),
                        List.of(first, first),
                        List.of(first, second, second),
                        List.of(new RelayExchange.AxleReading(a, -1, 0, 7, true), second))) {
            var state = AxleEvaluator.evaluate(invalid);
            assertFalse(state.healthy());
            assertFalse(state.clear());
        }
    }

    @Test
    void trialCountersKeepRawTotalsAndRequireFreshProofAfterActivityOrFault() {
        var ch =
                ChannelKey.terminal(
                        "minecraft:overworld",
                        UUID.randomUUID(),
                        ChannelKey.Port.AXLE,
                        ChannelKey.Direction.RX);
        var counters = new TrialCounters(ch);
        assertFalse(counters.sample(0, false).healthy());
        counters.confirm(1);
        counters.pass(0, 120);
        assertFalse(counters.sample(2, true).healthy());
        counters.sample(3, false);
        counters.confirm(4);
        counters.sample(4, false);
        assertTrue(counters.sample(5, true).clear());
        counters.pass(0, 8);
        assertEquals(8, counters.sample(6, false).netAxles());
        counters.confirm(7);
        assertFalse(counters.confirmed(7));
        counters.pass(3, 6);
        assertEquals(2, counters.sample(8, true).netAxles());
        counters.pass(3, 2);
        assertTrue(counters.sample(9, false).clear());
        assertEquals("入 128  出 0", counters.totals(0));
        counters.fault();
        assertFalse(counters.sample(10, true).healthy());
    }

    @Test
    void trialsRejectWrongCabinetCounterRollbackAndIncompatibleEndpoints() {
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, true);
        var a = new DesignTrial(rig.a());
        var b = new DesignTrial(rig.b());
        var ch = axleChannel(rig.a(), Station64DTest.instanceByName(rig.a(), "计轴柜 SFA"));
        var other = axleChannel(rig.b(), Station64DTest.instanceByName(rig.b(), "计轴柜 XB"));
        var ex = Station64DTest.exchange(rig);
        assertThrows(
                IllegalArgumentException.class,
                () -> a.setAxleReading(ch, new RelayExchange.AxleReading(other, 0, 0, 1, true)));
        setBothAxles(rig, a, b, ch, 8, 0, 1, true, 0, 8, 1, true);
        var owner = Station64DTest.instanceByName(rig.a(), "计轴柜 SFA");
        tick(ex, a, b, 2);
        assertEquals(Value.ON, read(a, rig.a(), owner, "#axleClear"));
        setBothAxles(rig, a, b, ch, 7, 0, 1, true, 0, 7, 1, true);
        tick(ex, a, b, 2);
        assertEquals(Value.OFF, read(a, rig.a(), owner, "#axleHealthy"));
        setBothAxles(rig, a, b, ch, 0, 0, 2, true, 0, 0, 2, true);
        tick(ex, a, b, 2);
        assertEquals(Value.ON, read(a, rig.a(), owner, "#axleClear"));
        rig.b()
                .station
                .configure(
                        rig.gateB(),
                        new StationDesign.Profile(
                                StationDesign.LineLayout.SINGLE,
                                StationDesign.Use.BOTH,
                                StationDesign.BlockEquipment.D64,
                                StationDesign.Detection.AXLE_COUNTER,
                                StationDesign.BlockMode.SEMI_AUTO_RELEASE,
                                false,
                                false));
        tick(ex, a, b, 2);
        assertEquals(Value.OFF, read(a, rig.a(), owner, "#axleClear"));
        assertEquals(Value.UNKNOWN, read(a, rig.a(), rig.b2A(), "#linePosIn"));
        a.leaveTrial();
        assertTrue(a.axleReadings().isEmpty());
        assertEquals(Value.UNKNOWN, read(a, rig.a(), owner, "#axleClear"));
    }

    @Test
    void semiAutomaticRequiresRequestAndArrivalEvenWhenNetIsZero() {
        var rig =
                Station64DTest.buildPair(
                        StationDesign.BlockEquipment.D64,
                        true,
                        StationDesign.BlockMode.SEMI_AUTO_RELEASE);
        var a = rig.a();
        var b = rig.b();
        var ta = new DesignTrial(a);
        var tb = new DesignTrial(b);
        var ex = Station64DTest.exchange(rig);
        var jza = Station64DTest.instanceByName(a, "计轴柜 SFA");
        var ch = axleChannel(a, jza);
        assertFalse(
                a.edits.instances.keySet().stream().anyMatch(k -> a.name(k).startsWith("64D B3")));
        Station64DTest.initStationTracks(ta, a);
        Station64DTest.initStationTracks(tb, b);
        tick(ex, ta, tb, 4);
        assertNotEquals(Value.ON, read(ta, a, jza, "@QZJ"));
        setBothAxles(rig, ta, tb, ch, 0, 0, 1, true, 0, 0, 1, true);
        Station64DTest.pressRoute(ex, ta, tb, ta, a, "S1A", "SFA", 65);
        assertEquals(Value.OFF, read(ta, a, rig.b2A(), "@ZKJ"));
        assertEquals(Value.OFF, read(ta, a, rig.b1A(), "@permit"));
        Station64DTest.pressJointButton(ex, ta, tb, ta, blockButton(rig, true, "BSA"));
        tick(ex, ta, tb, 9);
        assertEquals(Value.ON, read(ta, a, rig.b1A(), "@GOT_REPLY"));
        assertEquals(Value.OFF, read(ta, a, rig.b1A(), "@KTJ"));
        Station64DTest.pressJointButton(ex, ta, tb, tb, blockButton(rig, false, "BSA"));
        tick(ex, ta, tb, 9);
        assertEquals(Value.ON, read(ta, a, rig.b1A(), "@permit"));
        setBothAxles(rig, ta, tb, ch, 8, 0, 1, true, 0, 0, 1, true);
        ta.occupation(rig.firstTrackA(), Value.ON);
        tick(ex, ta, tb, 7);
        assertEquals(Value.ON, read(tb, b, rig.b2B(), "@TCJ"));
        ta.occupation(rig.firstTrackA(), Value.OFF);
        Station64DTest.approach(tb, b, Value.ON);
        Station64DTest.pressRoute(ex, ta, tb, tb, b, "XB", "X1B", 80);
        assertEquals(Value.ON, read(tb, b, rig.b2B(), "@JSBJ"));
        tb.occupation(rig.firstTrackB(), Value.ON);
        setBothAxles(rig, ta, tb, ch, 8, 0, 1, true, 0, 6, 1, true);
        tick(ex, ta, tb, 8);
        assertEquals(Value.OFF, read(ta, a, jza, "@QZJ"));
        assertEquals(Value.ON, read(tb, b, rig.b1B(), "@HDJ"));
        setBothAxles(rig, ta, tb, ch, 8, 0, 1, true, 0, 8, 1, true);
        tick(ex, ta, tb, 8);
        assertEquals(Value.ON, read(ta, a, jza, "@QZJ"));
        assertEquals(Value.OFF, read(ta, a, rig.b1A(), "@BSJ"));
        Station64DTest.approach(tb, b, Value.OFF);
        var stock =
                b.plan.devices.values().stream()
                        .filter(d -> "1G 股".equals(d.title()))
                        .findFirst()
                        .orElseThrow()
                        .id();
        tb.occupation(b.plan.members.get(stock).getFirst(), Value.ON);
        tb.occupation(rig.firstTrackB(), Value.OFF);
        tick(ex, ta, tb, 85);
        assertEquals(Value.ON, read(ta, a, rig.b1A(), "@BSJ"));
        assertEquals(Value.ON, read(tb, b, rig.b1B(), "@BSJ"));
    }

    @Test
    void relayPlanCompilesAxleBindingsAndCodecValidates() {
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, true);
        var planA = new RelayPlan(rig.a());
        assertFalse(planA.axleBindings.isEmpty(), "axleBindings must compile");
        var encoded = RelayPlanCodec.encode(planA);
        var decoded = RelayPlanCodec.decode(encoded);
        assertEquals(planA.axleBindings.size(), decoded.axleBindings.size());
        assertEquals(planA.axleBindings.getFirst().channel(), decoded.axleBindings.getFirst().channel());
        assertFalse(
                Collections.disjoint(
                        planA.terminals, rig.a().plan.of(InterlockingPlan.Kind.TERMINAL)),
                "RelayCompiler.terminals must include the terminal");
    }

    @Test
    void td5PlacesAxleAndB3ElementsIndependentlyWithoutTouchingEntryRepeaters() {
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, true);
        var panelA = rig.a().edits.panels.get(rig.docA().id().toString());
        assertNotNull(panelA);
        String source = "block/" + rig.gateA();
        for (String code : List.of("BAND_R", "BAND_W", "FQD", "JQD", "GZD", "FLA")) {
            String id = Td5Layout.elementId(rig.docA().id().toString(), source, code);
            var el = panelA.elements().get(id);
            assertNotNull(el, "missing axle element " + code);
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
    void autoDirectionOccupancyRelease() {
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, true);
        var ex = Station64DTest.exchange(rig);
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        String jza = Station64DTest.instanceByName(rig.a(), "计轴柜 SFA");
        String jzb = Station64DTest.instanceByName(rig.b(), "计轴柜 XB");
        String b3a = Station64DTest.instanceByName(rig.a(), "64D B3 SFA");
        String b3b = Station64DTest.instanceByName(rig.b(), "64D B3 XB");
        var ch = axleChannel(rig.a(), jza);
        assertNotEquals(ch, axleChannel(rig.b(), jzb));

        setBothAxles(rig, tA, tB, ch, 0, 0, 0, true, 0, 0, 0, true);
        Station64DTest.initStationTracks(tA, rig.a());
        Station64DTest.initStationTracks(tB, rig.b());
        tick(ex, tA, tB, 4);

        assertEquals(Value.ON, read(tA, rig.a(), jza, "@QZJ"));
        assertEquals(Value.ON, read(tB, rig.b(), jzb, "@QZJ"));

        // Automatic direction establishment on A's real TD5 departure route lock (S1A -> SFA).
        String lxzExitA = Station64DTest.lxzForSignal(rig.a(), rig.exitA());
        Station64DTest.pressRoute(ex, tA, tB, tA, rig.a(), "S1A", "SFA", 80);
        assertEquals(Value.ON, read(tA, rig.a(), b3a, "@FQJ"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@permit"));
        assertEquals(Value.ON, read(tA, rig.a(), lxzExitA, "@LXJ"), "S1A exit signal must open on FQJ");
        assertEquals(Value.ON, read(tB, rig.b(), b3b, "@JQJ"));

        // Train enters interval (+4 axles on A) -> QZJ drops, ZJJ latches.
        setBothAxles(rig, tA, tB, ch, 4, 0, 0, true, 0, 0, 0, true);
        tA.occupation(rig.firstTrackA(), Value.ON);
        tick(ex, tA, tB, 6);
        assertEquals(Value.OFF, read(tA, rig.a(), jza, "@QZJ"));
        assertEquals(Value.ON, read(tA, rig.a(), jza, "@ZJJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), jzb, "@QZJ"));
        assertEquals(Value.ON, read(tB, rig.b(), jzb, "@ZJJ"));

        // Clear departure route through approach track and complete full arrival on B (4 out) ->
        // auto-release!
        Station64DTest.approach(tA, rig.a(), Value.ON);
        Station64DTest.approach(tB, rig.b(), Value.ON);
        tA.occupation(rig.firstTrackA(), Value.OFF);
        tick(ex, tA, tB, 10);
        Station64DTest.pressRoute(ex, tA, tB, tB, rig.b(), "XB", "X1B", 80);
        tB.occupation(rig.firstTrackB(), Value.ON);
        tick(ex, tA, tB, 6);
        Station64DTest.approach(tA, rig.a(), Value.OFF);
        Station64DTest.approach(tB, rig.b(), Value.OFF);
        String stock =
                rig.b().plan.devices.values().stream()
                        .filter(d -> "1G 股".equals(d.title()))
                        .findFirst()
                        .orElseThrow()
                        .id();
        String track = rig.b().plan.members.get(stock).getFirst();
        tB.occupation(track, Value.ON);
        tB.occupation(rig.firstTrackB(), Value.OFF);
        setBothAxles(rig, tA, tB, ch, 4, 0, 0, true, 0, 4, 0, true);
        tick(ex, tA, tB, 70);
        assertEquals(Value.ON, read(tA, rig.a(), jza, "@QZJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), b3a, "@FQJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), jza, "@ZJJ"));
        assertEquals(
                Value.OFF,
                read(tB, rig.b(), b3b, "@JQJ"),
                () ->
                        "A req "
                                + read(tA, rig.a(), rig.b2A(), "@ZKJ")
                                + " B received "
                                + read(tB, rig.b(), rig.b2B(), "@TJJ")
                                + " A BSJ "
                                + read(tA, rig.a(), rig.b1A(), "@BSJ")
                                + " B BSJ "
                                + read(tB, rig.b(), rig.b1B(), "@BSJ"));

        tB.occupation(track, Value.OFF);
        tick(ex, tA, tB, 10);
    }

    @Test
    void opposedAutomaticRequestsAndReset() {
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, true);
        var ex = Station64DTest.exchange(rig);
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        String jza = Station64DTest.instanceByName(rig.a(), "计轴柜 SFA");
        String jzb = Station64DTest.instanceByName(rig.b(), "计轴柜 XB");
        String b3a = Station64DTest.instanceByName(rig.a(), "64D B3 SFA");
        String b3b = Station64DTest.instanceByName(rig.b(), "64D B3 XB");
        var ch = axleChannel(rig.a(), jza);
        setBothAxles(rig, tA, tB, ch, 0, 0, 0, true, 0, 0, 0, true);
        Station64DTest.initStationTracks(tA, rig.a());
        Station64DTest.initStationTracks(tB, rig.b());
        tick(ex, tA, tB, 4);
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
        assertEquals(Value.ON, read(tA, rig.a(), rig.b2A(), "@CTJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b2B(), "@CTJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), b3a, "@FQJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), b3b, "@FQJ"));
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
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b2A(), "@CTJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b2B(), "@CTJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), jza, "@fault"));

        // Negative net axle fault -> QZJ drops, fault lamp ON; FLA requests a new origin.
        setBothAxles(rig, tA, tB, ch, 2, 0, 0, true, 0, 4, 0, true);
        tick(ex, tA, tB, 3);
        assertEquals(Value.OFF, read(tA, rig.a(), jza, "@QZJ"));
        assertEquals(Value.ON, read(tA, rig.a(), jza, "@fault"));

        tA.set(blockButton(rig, true, "FLA"), "按下", Value.ON);
        tick(ex, tA, tB, 3);
        assertEquals(Value.ON, read(tA, rig.a(), jza, "@RST_CMD"));
        assertEquals(Value.OFF, read(tB, rig.b(), jzb, "@RST_CMD"));
        assertEquals(Value.OFF, read(tA, rig.a(), jza, "@QZJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b2A(), "@FUJ"));
        // Only a new jointly confirmed origin turns these relative samples into zero.
        setBothAxles(rig, tA, tB, ch, 0, 0, 1, true, 0, 0, 1, true);
        tA.set(blockButton(rig, true, "FLA"), "按下", Value.OFF);
        tB.set(blockButton(rig, false, "FLA"), "按下", Value.OFF);
        tick(ex, tA, tB, 4);
        assertEquals(Value.ON, read(tA, rig.a(), jza, "@QZJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), jza, "@fault"));
    }
}
