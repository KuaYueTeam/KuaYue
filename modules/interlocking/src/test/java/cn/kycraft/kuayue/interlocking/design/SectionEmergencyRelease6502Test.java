package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;

import org.junit.jupiter.api.Test;

import java.util.*;

/**
 * Step 1 regression suite:
 * 1. Per-section 6502 SGA emergency release uses local ZRJ + SGA + DGJF contacts and unlocks only
 *    the pressed section.
 * 2. 64D B1/B2 handles 60-tick (3s) CBI-style sustained drives without re-triggering, exposes
 *    TB/T 3027 A.3 @KTXZ and @FSBJ_FB accurately, and accepts direct #JSBJ / #FSBJ on B1.
 */
class SectionEmergencyRelease6502Test {
    private static InterlockingProject qinghe() throws Exception {
        return generate("清河列车进路", false, false);
    }

    private static InterlockingProject generate(
            String fixture, boolean measuredMainLines, boolean opposingEntries) throws Exception {
        var sheets = RelayPlantTest.station(fixture).sheets;
        if (measuredMainLines) Station6502Test.registerMainLines(sheets.getFirst());
        var src = new InterlockingProject(sheets, new InterlockingProject.Edits());
        for (var g : src.station.ends.keySet()) {
            src.station.configure(
                    g,
                    new StationDesign.Profile(
                            StationDesign.LineLayout.DOUBLE,
                            StationDesign.Use.BOTH,
                            StationDesign.BlockEquipment.AUTO_FOUR,
                            StationDesign.Detection.TRACK_CIRCUIT,
                            StationDesign.BlockMode.AUTOMATIC,
                            false,
                            false));
        }
        new StationDiff(src).apply();
        if (opposingEntries) {
            var arrivals = src.enabledRoutes.stream().map(src.plan.ways::get)
                    .filter(w -> src.station.ends.containsKey(w.from())).toList();
            for (var a : arrivals)
                for (var b : arrivals)
                    if (!a.from().equals(b.from()))
                        src.edits.enemies.add(InterlockingProject.pair(a.id(), b.id()));
        }
        var generated = Station6502.generate(src, Station6502Test.standardPacks()).project();
        return DesignFiles.decode(DesignFiles.encode(generated));
    }

    private static String buttonByName(InterlockingProject p, String name) {
        return p.panelElements.entrySet().stream()
                .filter(e -> name.equals(e.getValue().name()))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing TD5 button: " + name));
    }

    private static String roleKey(InterlockingProject p, String instanceId, String roleId) {
        var tmpl = p.edits.templates.get(p.edits.instances.get(instanceId).template());
        return tmpl.roles.entrySet().stream()
                .filter(r -> roleId.equals(r.getValue().id()))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing role " + roleId + " on " + instanceId));
    }

    private static Map<String, String> qByTrack(InterlockingProject p) {
        var map = new LinkedHashMap<String, String>();
        for (var id : p.edits.instances.keySet()) {
            if (!"Q".equals(p.combinations.templateCode(id))) continue;
            String host =
                    p.edits.instances.get(id).children().get(roleKey(p, id, "host")).target();
            map.put(host, id);
        }
        return map;
    }

    private static String zraForQ(InterlockingProject p, String qId) {
        String fId = p.edits.instances.get(qId).children().get(roleKey(p, qId, "F")).target();
        return p.combinations.drivers.getOrDefault(new Page(fId, "#ZRA"), List.of()).stream()
                .flatMap(
                        pg -> {
                            var g = p.graph(pg);
                            int slot = g.output().bindings.indexOf("#ZRA");
                            if (slot < 0) return java.util.stream.Stream.empty();
                            int srcId = g.output().sources.get(slot);
                            return g.nodes.stream()
                                    .filter(n -> n.id == srcId && n.op == Op.READ)
                                    .map(n -> n.target);
                        })
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing ZRA button for F " + fId));
    }

    private static void step(DesignTrial trial, InterlockingProject p, int ticks) {
        for (int i = 0; i < ticks; i++) {
            var res = trial.advance(p, "", null);
            assertTrue(res.conflicts().isEmpty(), () -> res.conflicts().toString());
        }
    }

    private static void lockXS3(DesignTrial trial, InterlockingProject p) {
        trial.button(buttonByName(p, "X LA"), true);
        trial.button(buttonByName(p, "X LA"), false);
        trial.button(buttonByName(p, "S3 LA"), true);
        trial.button(buttonByName(p, "S3 LA"), false);
        step(trial, p, 160);
    }

    private static Value read(DesignTrial trial, InterlockingProject p, String owner, String port) {
        return trial.current(p, new Page(owner, port));
    }

    private static InterlockingPlan.Way arrivalXS3(InterlockingProject p) {
        return p.plan.ways.values().stream()
                .filter(
                        w ->
                                !w.block()
                                        && "X".equals(p.plan.signals.get(w.from()).number())
                                        && "S3"
                                                .equals(
                                                        p.plan.signals
                                                                .get(p.plan.terminal(w))
                                                                .number()))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void singleSectionSgaAloneDoesNotDropQjjOrUnlockSj() throws Exception {
        var p = qinghe();
        var arrival = arrivalXS3(p);
        var qMap = qByTrack(p);
        var routeQTracks = arrival.tracks().stream().filter(qMap::containsKey).distinct().toList();
        assertTrue(routeQTracks.size() >= 2, () -> "Expected >=2 Q sections: " + arrival.tracks());

        String area = p.station.managedStationAreas().getFirst();
        String t1 = routeQTracks.get(0);
        String t2 = routeQTracks.get(1);
        String q1 = qMap.get(t1);
        String q2 = qMap.get(t2);
        String sga1 = Td5Layout.elementId(area, t1, "SGA");
        String sga2 = Td5Layout.elementId(area, t2, "SGA");
        assertNotEquals(sga1, sga2);
        assertEquals(t1, p.panelElements.get(sga1).source());
        assertEquals(t2, p.panelElements.get(sga2).source());
        assertFalse(p.panelElements.get(sga1).source().startsWith("block/"));

        var trial = new DesignTrial(p);
        lockXS3(trial, p);
        assertEquals(ON, read(trial, p, q1, "@QJJ"));
        assertEquals(OFF, read(trial, p, q1, "@SJ"));
        assertEquals(ON, read(trial, p, q2, "@QJJ"));
        assertEquals(OFF, read(trial, p, q2, "@SJ"));

        // Press only t1's SGA without ZRA: neither QJJ nor SJ may change.
        trial.set(sga1, "按下", ON);
        step(trial, p, 6);
        trial.set(sga1, "按下", OFF);
        step(trial, p, 4);

        assertEquals(ON, read(trial, p, q1, "@QJJ"), "Single SGA must NOT reset QJJ");
        assertEquals(OFF, read(trial, p, q1, "@SJ"), "Single SGA must NOT unlock SJ");
        assertEquals(ON, read(trial, p, q2, "@QJJ"));
        assertEquals(OFF, read(trial, p, q2, "@SJ"));
    }

    @Test
    void localFaultReleaseStillRequiresTheSectionToBeClearAndHealthy() throws Exception {
        var p = qinghe();
        var qMap = qByTrack(p);
        var id = arrivalXS3(p).tracks().stream().filter(qMap::containsKey).findFirst().orElseThrow();
        var q = qMap.get(id);
        var sga = Td5Layout.elementId(p.station.managedStationAreas().getFirst(), id, "SGA");
        for (var state : List.of(ON, UNKNOWN)) {
            var trial = new DesignTrial(p);
            lockXS3(trial, p);
            trial.occupation(id, state);
            step(trial, p, 8);
            assertEquals(OFF, read(trial, p, q, "@DGJF"));
            trial.set(zraForQ(p, q), "按下", ON);
            trial.set(sga, "按下", ON);
            step(trial, p, 8);
            assertNotEquals(ON, read(trial, p, q, "@CJ"));
            assertEquals(OFF, read(trial, p, q, "@SJ"));
        }
    }

    @Test
    void zraPlusSgaUsesLocalQContactsEvenWithoutAnOutdoorRedProof() throws Exception {
        var p = qinghe();
        var arrival = arrivalXS3(p);
        var qMap = qByTrack(p);
        var tracks = arrival.tracks().stream().filter(qMap::containsKey).distinct().toList();
        String area = p.station.managedStationAreas().getFirst();
        String q1 = qMap.get(tracks.getFirst()), q2 = qMap.get(tracks.get(1));
        String sga = Td5Layout.elementId(area, tracks.getFirst(), "SGA");
        for (boolean dark : List.of(false, true)) {
            var trial = new DesignTrial(p);
            lockXS3(trial, p);
            if (dark) trial.signal(p, arrival.from(), List.of());
            step(trial, p, 3);
            assertEquals(OFF, trial.get(arrival.from(), "H"));
            assertEquals(ON, read(trial, p, q1, "@DGJF"));
            assertEquals(OFF, read(trial, p, q1, "@SJ"));
            trial.set(zraForQ(p, q1), "按下", ON);
            trial.set(sga, "按下", ON);
            boolean cjPickedBeforeRelease = false;
            for (int i = 0; i < 7; i++) {
                step(trial, p, 1);
                assertEquals(read(trial, p, q1, "@1LJ"), read(trial, p, q1, "@2LJ"),
                        "Local LJ branches are parallel");
                if (read(trial, p, q1, "@CJ") == ON && read(trial, p, q1, "@1LJ") == OFF)
                    cjPickedBeforeRelease = true;
                if (read(trial, p, q1, "@1LJ") == ON) {
                    assertTrue(cjPickedBeforeRelease);
                    assertEquals(OFF, read(trial, p, q1, "@QJJ"));
                }
            }
            assertEquals(ON, read(trial, p, q1, "@CJ"));
            assertEquals(ON, read(trial, p, q1, "@1LJ"));
            assertEquals(ON, read(trial, p, q1, "@2LJ"));
            assertEquals(ON, read(trial, p, q1, "@SJ"));
            assertEquals(OFF, read(trial, p, q2, "@SJ"));
        }
    }

    @Test
    void block64DSustains60TickDrivesAndExposesKtxzAndFsbjFb() {
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, false);
        var ex = Station64DTest.exchange(rig);
        var tA = new DesignTrial(rig.a());
        var tB = new DesignTrial(rig.b());
        Station64DTest.initStationTracks(tA, rig.a());
        Station64DTest.initStationTracks(tB, rig.b());
        Station64DTest.tick(ex, tA, tB, 2);

        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(ON, Station64DTest.read(tB, rig.b(), rig.b1B(), "@BSJ"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTXZ"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b1A(), "@FSBJ_FB"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b2A(), "@FSBJ_FB"));

        // 1. A holds BSA for 60 ticks (3 seconds): only 1 positive pulse; receipt alone keeps KTXZ OFF.
        tA.set(Station64DTest.blockButton(rig, true, "BSA"), "按下", ON);
        int reqPulses = 0;
        for (int i = 0; i < 60; i++) {
            Station64DTest.tick(ex, tA, tB, 1);
            if (Station64DTest.read(tA, rig.a(), rig.b1A(), "@ZDJ") == ON) reqPulses++;
        }
        assertEquals(1, reqPulses, "60-tick BSA request must emit exactly 1 ZDJ pulse");
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b2A(), "@ZKJ"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b2A(), "@XZJ"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@GOT_REPLY"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTJ"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTXZ"));
        tA.set(Station64DTest.blockButton(rig, true, "BSA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 3);

        // 2. B holds BSA for 60 ticks to consent: only 1 positive consent pulse.
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", ON);
        int ackPulses = 0;
        for (int i = 0; i < 60; i++) {
            Station64DTest.tick(ex, tA, tB, 1);
            if (Station64DTest.read(tB, rig.b(), rig.b1B(), "@ZDJ") == ON) ackPulses++;
        }
        assertEquals(1, ackPulses, "60-tick BSA consent must emit exactly 1 ZDJ pulse");
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTJ"));
        assertEquals(ON, Station64DTest.read(tB, rig.b(), rig.b1B(), "@JBD_G"));
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 3);

        // 3. A locks departure route S1A -> SFA: FSBJ drops -> @FSBJ_FB ON, @KTXZ ON, @permit ON.
        String lxzExitA = Station64DTest.lxzForSignal(rig.a(), rig.exitA());
        Station64DTest.pressRoute(ex, tA, tB, tA, rig.a(), "S1A", "SFA", 80);
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b2A(), "@FSBJ"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b2A(), "@FSBJ_FB"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@FSBJ_FB"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b2A(), "@XZJ"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTXZ"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@permit"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), lxzExitA, "@LXJ"));

        // 4. Departure pulse: @permit drops, while @KTXZ (KTJ & !XZJ) stays ON.
        tA.occupation(rig.firstTrackA(), ON);
        Station64DTest.tick(ex, tA, tB, 6);
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@DEP_SENT"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b1A(), "@permit"));
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTXZ"));
        assertEquals(ON, Station64DTest.read(tB, rig.b(), rig.b2B(), "@TCJ"));
        Station64DTest.approach(tA, rig.a(), ON);
        Station64DTest.approach(tB, rig.b(), ON);
        tA.occupation(rig.firstTrackA(), OFF);
        Station64DTest.tick(ex, tA, tB, 10);

        // 5. Arrival on B and 60-tick FUA restore.
        Station64DTest.pressRoute(ex, tA, tB, tB, rig.b(), "XB", "X1B", 80);
        tB.occupation(rig.firstTrackB(), ON);
        Station64DTest.tick(ex, tA, tB, 6);
        String b1gStock =
                rig.b().plan.devices.values().stream()
                        .filter(
                                d ->
                                        d.kind() == InterlockingPlan.Kind.STOCK
                                                && "1G 股".equals(d.title()))
                        .findFirst()
                        .orElseThrow()
                        .id();
        tB.occupation(rig.b().plan.members.get(b1gStock).getFirst(), ON);
        tB.occupation(rig.firstTrackB(), OFF);
        Station64DTest.approach(tA, rig.a(), OFF);
        Station64DTest.approach(tB, rig.b(), OFF);
        Station64DTest.tick(ex, tA, tB, 70);
        assertEquals(ON, Station64DTest.read(tB, rig.b(), rig.b1B(), "@HDJ"));

        tB.set(Station64DTest.blockButton(rig, false, "FUA"), "按下", ON);
        int rstPulses = 0;
        for (int i = 0; i < 60; i++) {
            Station64DTest.tick(ex, tA, tB, 1);
            if (Station64DTest.read(tB, rig.b(), rig.b1B(), "@FDJ") == ON) rstPulses++;
        }
        assertEquals(1, rstPulses, "60-tick FUA must emit exactly 1 FDJ pulse");
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(ON, Station64DTest.read(tB, rig.b(), rig.b1B(), "@BSJ"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTXZ"));
        tB.set(Station64DTest.blockButton(rig, false, "FUA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 3);

        // 6. Second request+consent, then 60-tick SGA restores once and does NOT cancel a new request while still held.
        tA.set(Station64DTest.blockButton(rig, true, "BSA"), "按下", ON);
        Station64DTest.tick(ex, tA, tB, 60);
        tA.set(Station64DTest.blockButton(rig, true, "BSA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 3);
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", ON);
        Station64DTest.tick(ex, tA, tB, 60);
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 3);
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@KTJ"));

        tA.set(Station64DTest.blockButton(rig, true, "SGA"), "按下", ON);
        Station64DTest.tick(ex, tA, tB, 5);
        assertEquals(ON, Station64DTest.read(tA, rig.a(), rig.b1A(), "@BSJ"));
        assertEquals(ON, Station64DTest.read(tB, rig.b(), rig.b1B(), "@BSJ"));
        // New request from B while A's SGA is still held ON must succeed without being wiped.
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", ON);
        Station64DTest.tick(ex, tA, tB, 4);
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 6);
        assertEquals(ON, Station64DTest.read(tB, rig.b(), rig.b2B(), "@ZKJ"));
        assertEquals(OFF, Station64DTest.read(tA, rig.a(), rig.b1A(), "@BSJ"));
        tA.set(Station64DTest.blockButton(rig, true, "SGA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 3);
    }

    @Test
    void block64DB1RequiresActualB2LockingContacts() {
        var rig = Station64DTest.buildPair(StationDesign.BlockEquipment.D64, false);
        var a = rig.a();
        var docAId = rig.docA().id().toString();
        String cbiFsbj = Td5Layout.elementId(docAId, "cbi_test", "FSBJ");
        String cbiJsbj = Td5Layout.elementId(docAId, "cbi_test", "JSBJ");
        a.edits.panels.get(docAId).elements().put(cbiFsbj, new Td5Layout.Element("CBI FSBJ", Td5Layout.Role.BUTTON, "cbi_test"));
        a.edits.panels.get(docAId).elements().put(cbiJsbj, new Td5Layout.Element("CBI JSBJ", Td5Layout.Role.BUTTON, "cbi_test"));
        var pages = StationWiring6502.bindingPages(a, "CBI", "CBI 测试输入", Set.of(rig.b2A()));
        var bindPage = pages.get(rig.b2A());
        var g = a.graph(bindPage);
        var out = g.output();
        var rFsbj = g.add(Op.READ, cbiFsbj, "按下", 10, 10);
        var nFsbj = g.add(Op.NOT, "", "", 180, 10);
        g.wire(rFsbj.id, nFsbj, 0);
        g.wire(nFsbj.id, out, out.bindings.indexOf("#fsbjClear"));
        var rJsbj = g.add(Op.READ, cbiJsbj, "按下", 10, 110);
        g.wire(rJsbj.id, out, out.bindings.indexOf("#jsbjSet"));
        g.wire(rJsbj.id, out, out.bindings.indexOf("#jsbjHold"));
        a.edits.graphs.put(bindPage.id(), g);
        a.rebuild();

        var ex = Station64DTest.exchange(rig);
        var tA = new DesignTrial(a);
        var tB = new DesignTrial(rig.b());
        Station64DTest.initStationTracks(tA, a);
        Station64DTest.initStationTracks(tB, rig.b());
        Station64DTest.tick(ex, tA, tB, 2);

        // CBI locks the departure route. First the B2 relay must drop.
        tA.set(cbiFsbj, "按下", ON);
        Station64DTest.tick(ex, tA, tB, 2);
        assertEquals(ON, Station64DTest.read(tA, a, rig.b1A(), "@FSBJ_FB"));
        assertEquals(OFF, Station64DTest.read(tA, a, rig.b1A(), "@KTXZ"));

        // Request from A: receipt alone keeps @KTXZ OFF.
        tA.set(Station64DTest.blockButton(rig, true, "BSA"), "按下", ON);
        Station64DTest.tick(ex, tA, tB, 4);
        tA.set(Station64DTest.blockButton(rig, true, "BSA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 4);
        assertEquals(ON, Station64DTest.read(tA, a, rig.b1A(), "@GOT_REPLY"));
        assertEquals(OFF, Station64DTest.read(tA, a, rig.b1A(), "@KTXZ"));

        // Consent plus the actual B2 contacts permits departure.
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", ON);
        Station64DTest.tick(ex, tA, tB, 4);
        tB.set(Station64DTest.blockButton(rig, false, "BSA"), "按下", OFF);
        Station64DTest.tick(ex, tA, tB, 4);
        assertEquals(ON, Station64DTest.read(tA, a, rig.b1A(), "@KTJ"));
        assertEquals(ON, Station64DTest.read(tA, a, rig.b1A(), "@KTXZ"));

        // The B2 arrival relay supplies the B1 holding circuit.
        tA.set(cbiJsbj, "按下", ON);
        Station64DTest.tick(ex, tA, tB, 2);
        assertEquals(ON, Station64DTest.read(tA, a, rig.b2A(), "@JSBJ"));
        assertEquals(ON, Station64DTest.read(tA, a, rig.b1A(), "@jsbj"));
    }

    @Test
    void totalLockPermitsParallelManualGuidesExceptForKnownEnemies() throws Exception {
        for (boolean enemies : List.of(false, true)) {
            var p = generate("清河调车与二方向", false, enemies);
            var buttons = p.panelElements.entrySet().stream()
                    .filter(e -> e.getValue().name().contains(" YA ")).map(Map.Entry::getKey).toList();
            var total = p.panelElements.entrySet().stream()
                    .filter(e -> e.getValue().name().contains("YZSA")).findFirst().orElseThrow().getKey();
            assertEquals(2, buttons.size());
            for (boolean simultaneous : List.of(false, true)) {
                var trial = new DesignTrial(p);
                step(trial, p, 10);
                trial.button(total, true);
                step(trial, p, 8);
                trial.set(buttons.getFirst(), "按下", ON);
                if (!simultaneous) step(trial, p, 10);
                trial.set(buttons.getLast(), "按下", ON);
                step(trial, p, 25);
                long open = p.station.ends.keySet().stream()
                        .filter(s -> trial.get(s, "H") == ON && trial.get(s, "B") == ON).count();
                assertEquals(enemies ? (simultaneous ? 0 : 1) : 2, open);
            }
        }
    }

    @Test
    void unrelatedSjDropNeverEstablishesRouteIdentity() throws Exception {
        var p = generate("清河列车进路", true, false);
        var arrival = arrivalXS3(p);
        var q = qByTrack(p);
        var track = arrival.tracks().stream().filter(q::containsKey).findFirst().orElseThrow();
        var head = p.edits.instances.keySet().stream()
                .filter(id -> "LXZ X".equals(p.name(id))).findFirst().orElseThrow();
        var contact = p.fields(head).stream()
                .filter(f -> f.id().equals("routeActive_" + arrival.id().substring(0, 8)))
                .findFirst().orElseThrow().key();
        var trial = new DesignTrial(p);
        step(trial, p, 10);
        trial.occupation(track, ON);
        lockXS3(trial, p);
        assertEquals(OFF, read(trial, p, q.get(track), "@SJ"));
        assertEquals(OFF, read(trial, p, head, contact));
        trial = new DesignTrial(p);
        lockXS3(trial, p);
        assertEquals(ON, read(trial, p, head, contact));
    }
}
