package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.survey.CorridorFixtures;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;

public class Station64DTest {
    private static List<CombinationTemplate.Pack> standard;

    private static List<CombinationTemplate.Pack> standard() {
        if (standard == null) {
            try {
                standard = Station6502Test.standardPacks();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        return standard;
    }

    @BeforeAll
    static void loadStandard() {
        standard();
    }

    record PairRig(
            InterlockingProject a,
            InterlockingProject b,
            SurveyDocument docA,
            SurveyDocument docB,
            SurveyDocument interval,
            String gateA,
            String gateB,
            String exitA,
            String exitB,
            String b1A,
            String b2A,
            String b1B,
            String b2B,
            String firstTrackA,
            String firstTrackB,
            String approachTrack,
            String depWayA,
            String depWayB) {}

    static List<SurveyDocument> corridorSheets(boolean withAxles, int extraAxlesOnA) {
        return CorridorFixtures.corridorSheets(withAxles, extraAxlesOnA);
    }

    static String signalByNumber(InterlockingProject p, String number) {
        return p.plan.signals.entrySet().stream()
                .filter(e -> number.equals(e.getValue().number()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing signal " + number))
                .getKey();
    }

    static String instanceByName(InterlockingProject p, String name) {
        return p.edits.instances.keySet().stream()
                .filter(id -> name.equals(p.name(id)))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing instance " + name));
    }

    static String firstTrackForEntry(InterlockingProject p, String gateId) {
        return p.plan.ways.values().stream()
                .filter(w -> !w.block() && w.from().equals(gateId) && !w.tracks().isEmpty())
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing entry way for " + gateId))
                .tracks()
                .getFirst();
    }

    static String approachTrackForEntry(InterlockingProject p, String gateId) {
        var site = p.plan.sites.get(gateId);
        for (var leg : p.bus.topology.approaches(site)) {
            String track = p.plan.spans.get(leg.span()).track();
            if (p.plan.areaKinds.get(p.plan.devices.get(track).area())
                    == InterlockingPlan.AreaKind.INTERVAL) return track;
        }
        return p.plan.signals.get(gateId).point().key();
    }

    static String departureWayTo(InterlockingProject p, String gateId) {
        return p.plan.ways.values().stream()
                .filter(w -> !w.block() && w.to().equals(gateId))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing departure way to " + gateId))
                .id();
    }

    static PairRig buildPair(StationDesign.BlockEquipment mode, boolean withAxles) {
        return buildPair(
                mode,
                withAxles,
                withAxles && mode == StationDesign.BlockEquipment.D64
                        ? StationDesign.BlockMode.AUTO_INTERSTATION
                        : StationDesign.BlockMode.SEMI_AUTOMATIC);
    }

    public static InterlockingProject station(
            SurveyDocument doc,
            String local,
            StationDesign.Use use,
            StationDesign.BlockEquipment mode,
            boolean withAxles,
            StationDesign.BlockMode handling) {
        var raw = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        for (var e : raw.station.ends.values()) {
            var b =
                    raw.plan.signals.get(e.gate()).number().equals(local)
                            ? mode
                            : StationDesign.BlockEquipment.AUTO_FOUR;
            var f = b == StationDesign.BlockEquipment.F64;
            raw.station.configure(
                    e.gate(),
                    new StationDesign.Profile(
                            e.layout() == StationDesign.LineLayout.UNKNOWN
                                    ? (b == StationDesign.BlockEquipment.D64
                                            ? StationDesign.LineLayout.SINGLE
                                            : StationDesign.LineLayout.DOUBLE)
                                    : e.layout(),
                            f ? use : StationDesign.Use.BOTH,
                            b,
                            b.automatic()
                                    ? StationDesign.Detection.TRACK_CIRCUIT
                                    : withAxles
                                            ? StationDesign.Detection.AXLE_COUNTER
                                            : StationDesign.Detection.NONE,
                            b.automatic() ? StationDesign.BlockMode.AUTOMATIC : handling,
                            b.automatic(),
                            false));
        }
        raw.station.data.routes.keySet().removeIf(k -> !raw.station.allowed(raw.plan.ways.get(k)));
        raw.normalize();
        return raw;
    }

    static List<SurveyDocument> doubleTrackCorridorSheets(boolean withAxles, int extraAxlesOnA) {
        var sheets = corridorSheets(withAxles, extraAxlesOnA);
        cn.kycraft.kuayue.interlocking.survey.AuditCarrierConflictTest.convertToDoubleDown(sheets);
        return sheets;
    }

    public static int printSheetCount(InterlockingProject p) {
        var job = RelayEquipment.planPrint(p);
        RelayPlanCodec.decode(RelayPlanCodec.encode(job.plan()));
        return job.sheetCount();
    }

    public static final class CompiledRuntime {
        private final RelayRuntime sim;

        public CompiledRuntime(InterlockingProject p) {
            var plan =
                    RelayPlanCodec.decode(
                            RelayPlanCodec.encode(RelayEquipment.planPrint(p).plan()));
            sim = new RelayRuntime(plan);
            Arrays.fill(sim.islands, 0);
            sim.installed.set(0, plan.list.size());
            for (var id : plan.terminals) {
                sim.endpoints.put(id, 0);
                p.schema(id)
                        .initialFeedback()
                        .forEach((port, on) -> sim.input(id, port, Value.of(on)));
            }
            for (var id : p.panelElements.keySet()) {
                sim.endpoints.put(id, 0);
                sim.input(id, "按下", Value.OFF);
            }
        }

        public void input(String id, String port, Value value) {
            sim.input(id, port, value);
        }

        public Map<String, String> stepCodes(String track, int baseTick) {
            for (int i = 0; i < 5; i++) sim.tick(baseTick + i);
            var got = sim.codes.get(track);
            return got == null ? Map.of() : got;
        }
    }

    static PairRig buildPair(
            StationDesign.BlockEquipment mode,
            boolean withAxles,
            StationDesign.BlockMode handling) {
        boolean f = mode == StationDesign.BlockEquipment.F64;
        var sheets = f ? doubleTrackCorridorSheets(withAxles, 0) : corridorSheets(withAxles, 0);
        var docA = sheets.get(0);
        var docB = sheets.get(1);
        var docI = sheets.get(2);
        var rawA = station(docA, "SFA", StationDesign.Use.OUT, mode, withAxles, handling);
        var rawB = station(docB, "XB", StationDesign.Use.IN, mode, withAxles, handling);
        var projA = Station6502.generate(rawA, standard()).project();
        var projB = Station6502.generate(rawB, standard()).project();
        String gateA = signalByNumber(projA, "SFA");
        String gateB = signalByNumber(projB, "XB");
        assertEquals(1, projA.sheets.size());
        assertEquals(1, projB.sheets.size());
        assertNotEquals(projA.station.terminal(gateA).id(), projB.station.terminal(gateB).id());
        String exitA = signalByNumber(projA, "S1A");
        String exitB = signalByNumber(projB, "X1B");
        String b1A = instanceByName(projA, f ? "64F FB SFA" : "64D B1 SFA");
        String b2A = f ? "" : instanceByName(projA, "64D B2 SFA");
        String b1B = instanceByName(projB, f ? "64F JB XB" : "64D B1 XB");
        String b2B = f ? "" : instanceByName(projB, "64D B2 XB");
        return new PairRig(
                projA,
                projB,
                docA,
                docB,
                docI,
                gateA,
                gateB,
                exitA,
                exitB,
                b1A,
                b2A,
                b1B,
                b2B,
                firstTrackForEntry(projA, gateA),
                firstTrackForEntry(projB, gateB),
                approachTrackForEntry(projA, gateA),
                departureWayTo(projA, gateA),
                departureWayTo(projB, gateB));
    }

    static RelayExchange exchange(PairRig rig) {
        var ex = new RelayExchange();
        ex.pair(
                rig.a().station.terminal(rig.gateA()).id(),
                rig.b().station.terminal(rig.gateB()).id());
        return ex;
    }

    static String lxzForSignal(InterlockingProject p, String signalId) {
        return p.edits.instances.keySet().stream()
                .filter(
                        id ->
                                "LXZ".equals(p.combinations.templateCode(id))
                                        && p.edits.instances.get(id).children().values().stream()
                                                .anyMatch(l -> signalId.equals(l.target())))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing LXZ for signal " + signalId));
    }

    static String buttonByName(InterlockingProject p, String name) {
        return p.edits.panels.values().stream()
                .flatMap(panel -> panel.elements().entrySet().stream())
                .filter(
                        e ->
                                e.getValue().role() == Td5Layout.Role.BUTTON
                                        && name.equals(e.getValue().name()))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing TD5 button " + name));
    }

    static void pressJointButton(
            RelayExchange ex, DesignTrial tA, DesignTrial tB, DesignTrial target, String btnId) {
        target.button(btnId, true);
        target.button(btnId, false);
        tick(ex, tA, tB, 2);
    }

    static void pressRoute(
            RelayExchange ex,
            DesignTrial tA,
            DesignTrial tB,
            DesignTrial target,
            InterlockingProject p,
            String fromNum,
            String toNum,
            int settleTicks) {
        pressJointButton(ex, tA, tB, target, buttonByName(p, fromNum + " LA"));
        pressJointButton(ex, tA, tB, target, buttonByName(p, toNum + " LA"));
        tick(ex, tA, tB, settleTicks);
    }

    static void approach(DesignTrial t, InterlockingProject p, Value v) {
        p.edits
                .externalBindings
                .values()
                .forEach(
                        binding -> {
                            var local = binding.channel().local();
                            if (local != null
                                    && (local.port() == ChannelKey.Port.JG1
                                            || local.port() == ChannelKey.Port.LQ1))
                                t.mockExternal(binding.channel(), v);
                        });
    }

    static void initStationTracks(DesignTrial t, InterlockingProject p) {
        approach(t, p, Value.OFF);
        for (var device : p.plan.devices.values()) {
            if (device.kind() == InterlockingPlan.Kind.TRACK
                    || device.kind() == InterlockingPlan.Kind.STOCK) {
                t.occupation(device.id(), Value.OFF);
            }
        }
    }

    static Value read(DesignTrial t, InterlockingProject p, String owner, String port) {
        return t.current(p, new Page(owner, port));
    }

    static String blockButton(PairRig rig, boolean stationA, String code) {
        var doc = stationA ? rig.docA() : rig.docB();
        String gate = stationA ? rig.gateA() : rig.gateB();
        return Td5Layout.elementId(doc.id().toString(), "block/" + gate, code);
    }

    static void tick(RelayExchange ex, DesignTrial tA, DesignTrial tB, int count) {
        for (int i = 0; i < count; i++) ex.stepTrials(List.of(tA, tB));
    }

    private static void initTrials(PairRig rig, DesignTrial tA, DesignTrial tB) {
        tA.occupation(rig.firstTrackA(), Value.OFF);
        tB.occupation(rig.firstTrackB(), Value.OFF);
        Station64DTest.approach(tA, rig.a(), Value.OFF);
        Station64DTest.approach(tB, rig.b(), Value.OFF);
    }

    @Test
    void relayPlanCompilesAndCodecRoundTrips64DChannels() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var planA = new RelayPlan(rig.a());
        var decoded = RelayPlanCodec.decode(RelayPlanCodec.encode(planA));
        assertFalse(planA.externalReads.isEmpty(), "64D reads must compile");
        assertFalse(planA.externalWrites.isEmpty(), "64D writes must compile");
        assertEquals(planA.externalReads.size(), decoded.externalReads.size());
        assertEquals(planA.externalWrites.size(), decoded.externalWrites.size());
        for (var read : planA.externalReads.values()) {
            assertTrue(read.channel().local() != null || !read.channel().slot().isEmpty());
        }
        var entryTermIds = new HashSet<UUID>();
        for (var e : rig.a().station.ends.values()) {
            var t = rig.a().station.terminal(e.gate());
            if (t != null) entryTermIds.add(t.id());
        }
        int peerWrites = 0;
        for (var write : planA.externalWrites) {
            var local = write.channel().local();
            assertEquals(ChannelKey.Direction.TX, local.direction());
            if (local.port().isLineSide()) {
                assertTrue(entryTermIds.contains(local.terminalId()));
            } else {
                peerWrites++;
                assertEquals(
                        rig.a().station.terminal(rig.gateA()).id(), local.terminalId());
            }
        }
        assertTrue(peerWrites > 0, "64D peer TX writes must compile");
    }

    @Test
    void td5Places64DBlockElementsIndependentlyWithoutTouchingEntryRepeaters() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var panelA = rig.a().edits.panels.get(rig.docA().id().toString());
        assertNotNull(panelA);
        String source = "block/" + rig.gateA();
        for (String code : List.of("BSA", "FUA", "SGA", "JBD_Y", "JBD_G", "JBD_R", "FBD_Y", "FBD_G", "FBD_R", "JGD")) {
            String id = Td5Layout.elementId(rig.docA().id().toString(), source, code);
            var el = panelA.elements().get(id);
            assertNotNull(el, "missing block element " + code);
            assertEquals(source, el.source());
        }
        // Entry signal repeater must remain a pure 3-lamp repeater (RED, WHITE, GREEN), never carrying block items.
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
        assertEquals(3, repeaterLamps.size(), "entry signal repeater must stay 3 lamps: " + repeaterLamps);
        assertEquals(
                Set.of(Td5Layout.Hue.RED, Td5Layout.Hue.WHITE, Td5Layout.Hue.GREEN),
                Set.copyOf(repeaterLamps));
    }

    @Test
    void fullCycleRequestConsentDepartureArrivalAndRestore() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var ex = exchange(rig);
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        initStationTracks(tA, rig.a());
        initStationTracks(tB, rig.b());
        initTrials(rig, tA, tB);
        tick(ex, tA, tB, 2);

        // Initial resting state: both BSJ up, no direction locked.
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@BSJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@KTJ"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b2A(), "@FSBJ"));

        // Step 1: A presses BSA to request departure.
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 3);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b2A(), "@ZKJ"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b2A(), "@XZJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b2B(), "@TJJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b2B(), "@DLJ"));

        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@GOT_REPLY"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@KTJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b2B(), "@FUJ"));
        // Step 3: B presses BSA to grant consent.
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 3);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@KTJ"));
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b2B(), "@TCJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@JBD_G"));

        // Step 3: A handles departure route S1A -> SFA via real TD5 buttons -> FSBJ drops -> XZJ drops -> @permit ON -> S1A @LXJ ON.
        String lxzExitA = lxzForSignal(rig.a(), rig.exitA());
        pressRoute(ex, tA, tB, tA, rig.a(), "S1A", "SFA", 80);
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b2A(), "@FSBJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b2A(), "@XZJ"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@permit"));
        assertEquals(Value.ON, read(tA, rig.a(), lxzExitA, "@LXJ"));

        // Step 4: Train departs over A's first track -> ZDJ pulse notifies B; FBD_R lights on A.
        tA.occupation(rig.firstTrackA(), Value.ON);
        tick(ex, tA, tB, 6);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@DEP_SENT"));
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@FBD_R"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b2B(), "@TCJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@JBD_R"));
        Station64DTest.approach(tA, rig.a(), Value.ON);
        Station64DTest.approach(tB, rig.b(), Value.ON);
        tA.occupation(rig.firstTrackA(), Value.OFF);
        tick(ex, tA, tB, 10);

        // Step 5: B opens entry signal XB -> X1B via real TD5 buttons (KTJ_B is OFF, proving arrival is NOT gated by block permit).
        String lxzEntryB = lxzForSignal(rig.b(), rig.gateB());
        pressRoute(ex, tA, tB, tB, rig.b(), "XB", "X1B", 80);
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b1B(), "@KTJ"));
        assertEquals(Value.ON, read(tB, rig.b(), lxzEntryB, "@LXJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b2B(), "@JSBJ"));
        tB.occupation(rig.firstTrackB(), Value.ON);
        tick(ex, tA, tB, 6);
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b1B(), "@GDJ"));
        String b1gStock =
                rig.b().plan.devices.values().stream()
                        .filter(
                                d ->
                                        d.kind() == InterlockingPlan.Kind.STOCK
                                                && "1G 股".equals(d.title()))
                        .findFirst()
                        .orElseThrow()
                        .id();
        String b1g = rig.b().plan.members.get(b1gStock).getFirst();
        tB.occupation(b1g, Value.ON);
        tB.occupation(rig.firstTrackB(), Value.OFF);
        Station64DTest.approach(tA, rig.a(), Value.OFF);
        Station64DTest.approach(tB, rig.b(), Value.OFF);
        tick(ex, tA, tB, 70);
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@GDJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@HDJ"));

        // Step 6: B presses FUA for arrival release -> both stations restore BSJ ON.
        tB.set(blockButton(rig, false, "FUA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tB.set(blockButton(rig, false, "FUA"), "按下", Value.OFF);
        tick(ex, tA, tB, 4);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@BSJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@KTJ"));
    }

    @Test
    void preDepartureCancelAndAccidentRestoreBothReturnToNormal() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var ex = exchange(rig);
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        initStationTracks(tA, rig.a());
        initStationTracks(tB, rig.b());
        initTrials(rig, tA, tB);
        tick(ex, tA, tB, 2);

        // Request from A, then cancel with FUA while XZJ is still UP.
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 2);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b2A(), "@XZJ"));

        tA.set(blockButton(rig, true, "FUA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tA.set(blockButton(rig, true, "FUA"), "按下", Value.OFF);
        tick(ex, tA, tB, 4);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@BSJ"));

        // Request + consent, then SGA accident restore on A restores both sides.
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 2);
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 2);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@KTJ"));

        tA.set(blockButton(rig, true, "SGA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tA.set(blockButton(rig, true, "SGA"), "按下", Value.OFF);
        tick(ex, tA, tB, 4);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@BSJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@KTJ"));
    }

    @Test
    void simultaneousBsaTriggersConflictGuardAndNeverOpensEitherSide() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var ex = exchange(rig);
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        initStationTracks(tA, rig.a());
        initStationTracks(tB, rig.b());
        initTrials(rig, tA, tB);
        tick(ex, tA, tB, 2);

        // Press BSA simultaneously on both stations.
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.ON);
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 5);
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.OFF);
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 3);

        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@KTJ"), "A must NOT pick up KTJ");
        assertEquals(Value.OFF, read(tB, rig.b(), rig.b1B(), "@KTJ"), "B must NOT pick up KTJ");
        assertEquals(Value.ON, read(tA, rig.a(), rig.b2A(), "@CTJ"), "A CTJ must latch");
        assertEquals(Value.ON, read(tB, rig.b(), rig.b2B(), "@CTJ"), "B CTJ must latch");

        // FUA clears the conflict latch and restores both sides.
        tA.set(blockButton(rig, true, "FUA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tA.set(blockButton(rig, true, "FUA"), "按下", Value.OFF);
        tick(ex, tA, tB, 4);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(Value.ON, read(tB, rig.b(), rig.b1B(), "@BSJ"));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b2A(), "@CTJ"));
    }

    @Test
    void firstConnectionAfterCommissioningAndReverseRequestHaveNoOldPulse() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var a = new DesignTrial(rig.a());
        var b = new DesignTrial(rig.b());
        initStationTracks(a, rig.a());
        initStationTracks(b, rig.b());
        var off = new RelayExchange();
        b.set(blockButton(rig, false, "BSA"), "按下", Value.ON);
        tick(off, a, b, 5);
        b.set(blockButton(rig, false, "BSA"), "按下", Value.OFF);
        tick(off, a, b, 5);
        var line = exchange(rig);
        tick(line, a, b, 4);
        assertEquals(Value.OFF, read(a, rig.a(), rig.b2A(), "@TJJ"));
        assertEquals(Value.ON, read(b, rig.b(), rig.b1B(), "@BSJ"));
        pressJointButton(line, a, b, b, blockButton(rig, false, "BSA"));
        tick(line, a, b, 9);
        assertEquals(Value.ON, read(b, rig.b(), rig.b1B(), "@GOT_REPLY"));
        assertEquals(Value.OFF, read(b, rig.b(), rig.b1B(), "@KTJ"));
        pressJointButton(line, a, b, a, blockButton(rig, true, "BSA"));
        tick(line, a, b, 7);
        assertEquals(Value.ON, read(b, rig.b(), rig.b1B(), "@KTJ"));
        assertEquals(Value.OFF, read(b, rig.b(), rig.b1B(), "@permit"));
    }

    @Test
    void lineDisconnectFailSafePreventsPickupAndDropsActiveKtj() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var ex = exchange(rig);
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        initStationTracks(tA, rig.a());
        initStationTracks(tB, rig.b());
        initTrials(rig, tA, tB);
        tick(ex, tA, tB, 2);

        // Request and grant consent so A has KTJ == ON.
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tA.set(blockButton(rig, true, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 2);
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.ON);
        tick(ex, tA, tB, 4);
        tB.set(blockButton(rig, false, "BSA"), "按下", Value.OFF);
        tick(ex, tA, tB, 2);
        assertEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@KTJ"));

        // Disconnect peer B: A immediately receives UNKNOWN on required line inputs and drops KTJ.
        ex.stepTrials(List.of(tA));
        ex.stepTrials(List.of(tA));
        assertEquals(Value.OFF, read(tA, rig.a(), rig.b1A(), "@KTJ"), "KTJ must drop when peer disappears");
        assertNotEquals(Value.ON, read(tA, rig.a(), rig.b1A(), "@permit"), "permit must not remain ON without peer");
    }

    @Test
    void changingTheBsjDisplayNamePreservesItsRelayAfterExport() {
        var rig = buildPair(StationDesign.BlockEquipment.D64, false);
        var machine = rig.a();
        var page = new Page(rig.b1A(), "@BSJ");
        var id = machine.edits.instances.get(rig.b1A()).template();
        var draft = CombinationTemplate.edit(CombinationTemplate.collect(id, machine.edits.templates));
        var self = new Page("self", "@BSJ");
        var member = draft.definition(self);
        var expected = new RelayPlan(machine).coils.get(page).out().relayKind(page);
        draft.change(self, member.id(), "闭塞继电器", member.hidden());
        machine.combinations.update(CombinationTemplate.export(draft), Map.of());
        var saved = DesignFiles.decode(DesignFiles.encode(machine));
        assertEquals(expected, new RelayPlan(saved).coils.get(page).out().relayKind(page));
    }
}
