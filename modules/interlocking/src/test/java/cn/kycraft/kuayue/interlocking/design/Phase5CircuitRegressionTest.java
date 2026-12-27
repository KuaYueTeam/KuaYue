package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.PointMachine;
import cn.kycraft.kuayue.interlocking.survey.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class Phase5CircuitRegressionTest {
    private static InterlockingProject qinghe(String sheetName) throws Exception {
        var source =
                new InterlockingProject(
                        RelayPlantTest.station(sheetName).sheets, new InterlockingProject.Edits());
        for (String gate : source.station.ends.keySet()) {

            source.station.configure(
                    gate,
                    new StationDesign.Profile(
                            StationDesign.LineLayout.DOUBLE,
                            StationDesign.Use.BOTH,
                            StationDesign.BlockEquipment.AUTO_FOUR,
                            StationDesign.Detection.TRACK_CIRCUIT,
                            StationDesign.BlockMode.AUTOMATIC,
                            true,
                            false));
        }
        new StationDiff(source).apply();
        return Station6502.generate(source, Station6502Test.standardPacks()).project();
    }

    private static String instanceByName(InterlockingProject p, String name) {
        return p.edits.instances.keySet().stream()
                .filter(k -> name.equals(p.name(k)))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing instance: " + name));
    }

    private static String elementByName(InterlockingProject p, String name) {
        return p.panelElements.entrySet().stream()
                .filter(e -> name.equals(e.getValue().name()))
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing panel element: " + name));
    }

    @Test
    void pointMachineLockDuringMidTravelDoesNotCauseHalfTravelStall() {
        var pm = new PointMachine();
        // Start reverse command: motor enters MOVING_REVERSE from NORMAL.
        pm.command(0b0010);
        for (int i = 0; i < 10; i++) pm.tick();
        assertTrue(pm.moving());

        // Apply singleLock / routeLock (bit 2 & bit 3) while mid-travel: motor MUST finish stroke
        // to END instead of transitioning to STOPPED.
        pm.singleLock(true);
        pm.command(0b1110);
        for (int i = 0; i < 100; i++) pm.tick();
        assertFalse(pm.moving());
        assertEquals(PointMachine.Phase.SEATED, pm.phase());
        assertEquals(PointMachine.END, pm.stroke());
    }

    @Test
    void standardTemplatesExposeCorrected6502RelaysAndDelays() throws Exception {
        var byId = new HashMap<String, CombinationTemplate>();
        for (var pack : Station6502Test.standardPacks()) {
            var root = pack.templates().get(pack.root());
            byId.put(root.id, root);
        }

        // 1. DY: JCAJ self-resetting & YZSA enemy guard
        var dy = byId.get("DY");
        assertNotNull(dy.definitions.get("self/@JCAJ"));
        assertTrue(dy.inputs.containsKey("self/#enemy"));

        // 2. DD & SDF: 1DQJ resetDelayTicks=6, DBJ/FBJ polarity guard (@2DQJ)
        for (String code : List.of("DD", "SDF")) {
            var t = byId.get(code);
            var state1Dqj = t.graphs.get("self/@1DQJ").output();
            assertEquals(6, state1Dqj.resetDelayTicks, code + " @1DQJ resetDelayTicks");
            var dbj = t.graphs.get("self/@DBJ");
            assertTrue(
                    dbj.nodes.stream().anyMatch(n -> "@2DQJ".equals(n.port)),
                    code + " @DBJ should check @2DQJ");
            var fbj = t.graphs.get("self/@FBJ");
            assertTrue(
                    fbj.nodes.stream().anyMatch(n -> "@2DQJ".equals(n.port)),
                    code + " @FBJ should check @2DQJ");
        }

        // 3. LXZ & DX: FKJ resetDelayTicks=4, DX single-track/rear pins
        for (String code : List.of("LXZ", "DX")) {
            var t = byId.get(code);
            assertEquals(4, t.graphs.get("self/@FKJ").output().resetDelayTicks, code + " @FKJ");
        }
        var dx = byId.get("DX");
        assertTrue(dx.definitions.containsKey("self/@rear"));
        assertTrue(dx.inputs.containsKey("self/#sameTrack"));
        assertTrue(dx.inputs.containsKey("self/#arrivedRear"));

        // 4. YX: YJJ is STATE, YAJ has #enemy and no @firstOccupied reset
        var yx = byId.get("YX");
        assertEquals(LogicGraph.Op.STATE, yx.graphs.get("self/@YJJ").output().op);
        assertTrue(yx.inputs.containsKey("self/#enemy"));
        assertFalse(
                yx.graphs.get("self/@YAJ").nodes.stream()
                        .anyMatch(n -> "@firstOccupied".equals(n.port)));

        // 5. 2LXF: ZXJ is STATE
        var lxf2 = byId.get("2LXF");
        assertEquals(LogicGraph.Op.STATE, lxf2.graphs.get("self/@ZXJ").output().op);

        // 6. Signal lighting templates: L+U2 / L+U / L1+L2 degradation
        var entryLight = byId.get("ENTRY_LIGHT");
        assertTrue(entryLight.definitions.containsKey("self/@lit"));
        assertEquals(3, entryLight.graphs.get("self/@lit").output().setDelayTicks);
    }

    @Test
    void sideRouteDropsSignalOnSecondaryLampFailure() throws Exception {
        var p = qinghe("清河列车进路");
        String x =
                p.plan.signals.entrySet().stream()
                        .filter(e -> e.getValue().number().equals("X"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        String xBtn = elementByName(p, "X LA");
        String s3Btn = elementByName(p, "S3 LA");
        var trial = new DesignTrial(p);
        trial.button(xBtn, true);
        trial.button(xBtn, false);
        trial.button(s3Btn, true);
        trial.button(s3Btn, false);
        for (int i = 0; i < 160; i++) {
            var res = trial.advance(p, "", null);
            assertTrue(res.conflicts().isEmpty(), () -> res.conflicts().toString());
        }
        assertEquals(ON, trial.get(x, "U1"));
        assertEquals(ON, trial.get(x, "U2"));
        assertEquals(OFF, trial.get(x, "H"));

        // U2 has lost both filaments. U1 alone would signal a different route.
        trial.signal(p, x, List.of("U1"));
        var res = trial.advance(p, "", null);
        assertTrue(res.conflicts().isEmpty(), () -> res.conflicts().toString());
        var lampPage =
                p.pages().stream()
                        .filter(
                                pg ->
                                        pg.owner().equals(x)
                                                && p.graph(pg).output().op == LogicGraph.Op.LAMP)
                        .findFirst()
                        .orElseThrow();
        var modes = trial.preview(p, lampPage.id(), p.graph(lampPage)).lampModes();
        assertNotEquals("亮", modes.get("L"), "Must never display L when U2 is broken: " + modes);
        assertNotEquals("亮", modes.get("U2"), "Must stop driving U2 when U2 breaks: " + modes);
        assertEquals("灭", modes.get("U1"));
        assertEquals("亮", modes.get("H"));
        assertEquals(List.of(), trial.cycles(p));
    }

    @Test
    void qingheShuntingTwoDirectionBuildsCleanlyWithTd5LockAndJcaAndDxMounts() throws Exception {
        var p = qinghe("清河调车与二方向");
        // Verify maintained TD5 lock buttons, JCA/JCJ, SGA, 3', 30", GDA, ZFDA are present & wired
        var lockBtn =
                p.panelElements.entrySet().stream()
                        .filter(
                                e ->
                                        e.getValue().role() == Td5Layout.Role.BUTTON
                                                && e.getValue().name().endsWith(" 单锁"))
                        .findFirst()
                        .orElseThrow();
        assertTrue(lockBtn.getValue().maintained(), "Point single-lock button must be maintained");
        var zones = SwitchZones.decompose(p.plan, p.station.managedStationAreas().getFirst());
        assertEquals(2, zones.size());
        var z1 = zones.getFirst().name();
        var z2 = zones.getLast().name();
        assertNotNull(elementByName(p, z1 + " JCA 挤岔切铃"));
        assertNotNull(elementByName(p, z1 + " JCJ 挤岔报警"));
        String area = p.station.managedStationAreas().getFirst();
        assertFalse(
                p.panelElements.values().stream()
                        .anyMatch(e -> (z1 + " SGA 故障解锁").equals(e.name())),
                "Legacy zone-wide SGA button must not exist");
        var z1QTracks =
                zones.getFirst().tracks().stream()
                        .filter(
                                t -> {
                                    var d = p.plan.devices.get(t);
                                    return d != null && d.kind() == InterlockingPlan.Kind.TRACK;
                                })
                        .toList();
        assertFalse(z1QTracks.isEmpty());
        for (var trackId : z1QTracks) {
            String sgaId = Td5Layout.elementId(area, trackId, "SGA");
            var el = p.panelElements.get(sgaId);
            assertNotNull(el, "Missing per-section SGA for track " + trackId);
            assertEquals(trackId, el.source());
        }
        assertNotNull(elementByName(p, z1 + " 3' 3'"));
        assertNotNull(elementByName(p, z1 + " 30\" 30\""));
        assertNotNull(elementByName(p, z1 + " GDA 轨道停电"));
        assertNotNull(elementByName(p, z1 + " ZFDA 电源切换"));
        assertNotNull(z2);

        // Verify DX mounts with 2 terminals (A and B) on intermediate shunts like D1
        String dxD1 = instanceByName(p, "DX D1");
        var mount = p.bus.mount(dxD1);
        assertNotNull(mount);
        assertEquals(Set.of("A", "B"), mount.mapping.keySet());

        // Verify followers are included in StationDesign.required()
        var way =
                p.plan.ways.values().stream()
                        .filter(w -> !w.block() && !w.points().isEmpty())
                        .findFirst()
                        .orElseThrow();
        String unusedPoint =
                p.plan.of(InterlockingPlan.Kind.POINTS).stream()
                        .filter(pt -> !way.points().containsKey(pt))
                        .findFirst()
                        .orElseThrow();
        p.station.data.routes.get(way.id()).followers().put(unusedPoint, true);
        assertTrue(p.station.required(way).containsKey(unusedPoint));
        assertEquals(List.of(), new DesignTrial(p).cycles(p));
    }

    @Test
    void throatEnemyAlarmTurnoutAdaptersAndHardened6502TemplatesAreConsistent() throws Exception {
        var p = qinghe("清河列车进路");

        // 1. No spurious 1LXF mounted on entry signals (X/S)
        assertTrue(
                p.edits.instances.keySet().stream()
                        .noneMatch(
                                k ->
                                        p.name(k).equals("1LXF X")
                                                || p.name(k).equals("1LXF S")));

        // 2. Second switch-zone turnouts must bind alarm to its own DY (not first zone)
        var zones = SwitchZones.decompose(p.plan, p.station.managedStationAreas().getFirst());
        assertEquals(2, zones.size());
        var zone1 = zones.getFirst().name();
        var zone2 = zones.getLast().name();
        String dyWest = instanceByName(p, "DY " + zone1);
        String dyEast = instanceByName(p, "DY " + zone2);
        String fEast = instanceByName(p, zone2);
        int eastBladesChecked = 0;
        for (var e : p.edits.instances.entrySet()) {
            var tmpl = p.edits.templates.get(e.getValue().template());
            if (!"DD".equals(tmpl.id) && !"SDF".equals(tmpl.id)) continue;
            var children = e.getValue().children();
            String fRole =
                    tmpl.roles.entrySet().stream()
                            .filter(r -> "所属咽喉".equals(r.getValue().name()))
                            .map(Map.Entry::getKey)
                            .findFirst()
                            .orElseThrow();
            String alarmRole =
                    tmpl.roles.entrySet().stream()
                            .filter(r -> "全站挤岔监督".equals(r.getValue().name()))
                            .map(Map.Entry::getKey)
                            .findFirst()
                            .orElseThrow();
            String fTarget = children.get(fRole).target();
            String alarmTarget = children.get(alarmRole).target();
            if (fEast.equals(fTarget)) {
                assertEquals(dyEast, alarmTarget, "Second-zone blade must wire alarm to DY " + zone2);
                eastBladesChecked++;
            } else {
                assertEquals(dyWest, alarmTarget, "First-zone blade must wire alarm to DY " + zone1);
            }
        }
        assertTrue(eastBladesChecked > 0, "Expected at least one second-zone turnout");

        // 3. DY zone1 & YX X #enemy must check opposing zone exits (S1/S3), NOT far-end (X1/X3)
        String lxzS3 = instanceByName(p, "LXZ S3");
        String lxzX3 = instanceByName(p, "LXZ X3");
        String yxX = instanceByName(p, "YX X");
        for (var enemyOwner : List.of(dyWest, yxX)) {
            var driverPages =
                    p.combinations.drivers.getOrDefault(
                            new InterlockingProject.Page(enemyOwner, "#enemy"), List.of());
            assertFalse(driverPages.isEmpty(), p.name(enemyOwner) + " must have #enemy driver");
            var enemyGraphs = driverPages.stream().map(p::graph).toList();
            assertTrue(
                    enemyGraphs.stream()
                            .flatMap(g -> g.nodes.stream())
                            .anyMatch(n -> n.op == LogicGraph.Op.READ && lxzS3.equals(n.target)),
                    p.name(enemyOwner) + " #enemy must read same-throat exit LXZ S3");
            assertTrue(
                    enemyGraphs.stream()
                            .flatMap(g -> g.nodes.stream())
                            .noneMatch(n -> n.op == LogicGraph.Op.READ && lxzX3.equals(n.target)),
                    p.name(enemyOwner) + " #enemy must NOT read opposite-throat exit LXZ X3");
        }

        // 4. Adapted converging toeInner DD templates must rewrite @legB/@legC to :01/:03
        for (var tmpl : p.edits.templates.values()) {
            if (!"DD".equals(tmpl.id) || !tmpl.uuid.contains("/inner")) continue;
            for (var leg : List.of("self/@legB", "self/@legC")) {
                var lg = tmpl.graphs.get(leg);
                assertNotNull(lg);
                assertTrue(
                        lg.nodes.stream()
                                .noneMatch(
                                        n ->
                                                n.op == LogicGraph.Op.READ
                                                        && (n.port.endsWith(":02")
                                                                || n.port.endsWith(":04"))),
                        "toeInner DD " + leg + " must read :01/:03, not :02/:04");
            }
        }

        // 5. ExitLamps6502 2-aspect adaptation must NOT inject Op.TRUE into LXZ.#lamp
        var byId = new HashMap<String, CombinationTemplate>();
        for (var pack : Station6502Test.standardPacks()) {
            var root = pack.templates().get(pack.root());
            byId.put(root.id, root);
        }
        var twoAspectExit = ExitLamps6502.adapt(byId.get("EXIT_LIGHT"), List.of("L", "H"), 2);
        var bindLxz =
                twoAspectExit.graphs.values().stream()
                        .filter(g -> g.output().op == LogicGraph.Op.BIND)
                        .findFirst()
                        .orElseThrow();
        assertTrue(
                bindLxz.nodes.stream().noneMatch(n -> n.op == LogicGraph.Op.TRUE),
                "2-aspect exit lamp #lamp must not contain Op.TRUE (would defeat @1DJ lamp-out)");

        // 6. Verify Q 15-line single A:12--B:12 wire gated by @1LJ & @2LJ & @FDGJ and @accept checks A:10
        var qTmpl = byId.get("Q");
        var c15 = qTmpl.board.circuits.get("十五线");
        var w12 =
                c15.wires.stream()
                        .filter(w -> "A:12".equals(w.a()) && "B:12".equals(w.b()))
                        .toList();
        assertEquals(1, w12.size(), "Q 15-line must have exactly one A:12--B:12 wire");
        var ctrl = c15.logic.get(w12.getFirst().control());
        var ctrlPorts =
                ctrl.sources.stream()
                        .map(id -> c15.logic.get(id).port)
                        .collect(java.util.stream.Collectors.toSet());
        assertEquals(Set.of("@1LJ", "@2LJ", "@FDGJ"), ctrlPorts);
        assertTrue(
                qTmpl.graphs.get("self/@accept").nodes.stream()
                        .anyMatch(
                                n ->
                                        n.op == LogicGraph.Op.READ
                                                && "%十五线:A:10".equals(n.port)),
                "Q @accept must check 10-line (%十五线:A:10)");

        // 7. Verify YX @YXJ restores @firstOccupied reset, LXZ @cancel checks #guided, DD mutual exclusion
        assertTrue(
                byId.get("YX").graphs.get("self/@YXJ").nodes.stream()
                        .anyMatch(n -> "@firstOccupied".equals(n.port)));
        assertTrue(
                byId.get("LXZ").graphs.get("self/@cancel").nodes.stream()
                        .anyMatch(n -> "#guided".equals(n.port)));
        assertTrue(
                byId.get("DD").graphs.get("self/@DCJ").nodes.stream()
                        .anyMatch(n -> "@FCJ".equals(n.port)));
        assertTrue(
                byId.get("DD").graphs.get("self/@FCJ").nodes.stream()
                        .anyMatch(n -> "@DCJ".equals(n.port)));
    }

    @Test
    void aLostLockWireCannotReleaseThePoint() {
        var m = new PointMachine();
        var bits = List.of(OFF, ON, UNKNOWN, ON);
        int mask = LogicExecution.pointMask(4, bits::get, i -> true);
        assertEquals(4, mask);
        m.command(mask);
        m.tick();
        assertTrue(m.locked());
        assertFalse(m.moving());
        assertEquals(10, LogicExecution.pointMask(4, bits::get, i -> i != 2));
        assertEquals(12, LogicExecution.pointMask(4, i -> ON, i -> true));
    }

    @Test
    void secondaryDepartureMustNotBecomeAMainDirectionOnLampFailure() throws Exception {
        for (var pack : Station6502Test.standardPacks()) {
            var base = pack.templates().get(pack.root());
            if (!"DUAL_LIGHT".equals(base.id)) continue;
            for (int aspects : List.of(2, 3, 4)) {
                var t = ExitLamps6502.adapt(base, aspects == 2 ? List.of("L1", "L2", "H")
                        : List.of("L1", "L2", "H", "U", "B"), aspects);
                var graph = t.graphs.get(t.master + "/output");
                var live = Set.of("@secondary", "@LXJ", "@lit", "@2DJ");
                var broken = Set.of("@secondary", "@LXJ", "@lit");
                var before = graph.preview((n, k) -> live.contains(k) ? ON : OFF);
                var after = graph.preview((n, k) -> broken.contains(k) ? ON : OFF);
                assertEquals("L1+L2", before.results().get(graph.output().id));
                assertEquals("H", after.results().get(graph.output().id));
            }
            return;
        }
        fail("缺少双绿点灯组合");
    }

    @Test
    void throughRelayRequiresDirectExitAndActualDepartureProof() throws Exception {
        var templates = new HashMap<String, CombinationTemplate>();
        for (var pack : Station6502Test.standardPacks()) {
            var root = pack.templates().get(pack.root());
            templates.put(root.id, root);
        }
        var exit = templates.get("LXZ");
        var direct = exit.graphs.get("self/@directExit");
        var through = templates.get("YX").graphs.get("self/@TXJ");
        for (var line : List.of(ON, OFF, UNKNOWN)) {
            for (var lamp : List.of(ON, OFF, UNKNOWN)) {
                var proof = direct.preview((node, port) -> node.target.equals(exit.master)
                        && port.equals("开放") ? lamp : line).values().get(direct.output().id);
                var txj = through.preview((node, port) -> port.equals("@directExit") ? proof : ON)
                        .values().get(through.output().id);
                assertEquals(line == ON && lamp == ON, txj == ON);
            }
        }
    }

    @Test
    void generatedPointContactsRequireEveryDriveLockInBothPositions() throws Exception {
        var tested = new HashSet<String>();
        for (var pack : Station6502Test.standardPacks()) {
            var template = pack.templates().get(pack.root());
            // The eleven-wire exercise has another DD with no point detector circuit.
            if (!template.category.equals("6502 · 定型组合")) continue;
            if (!Set.of("DD", "SDF").contains(template.id)) continue;
            tested.add(template.id);
            for (var port : List.of("@D11", "@R11")) {
                var graph = template.graphs.get("self/" + port);
                var locks = graph.nodes.stream().filter(n -> "@locked".equals(n.port)).toList();
                assertEquals(template.id.equals("SDF") ? 2 : 1, locks.size());
                assertEquals(ON, graph.preview((n, k) -> ON).values().get(graph.output().id));
                for (var contact : locks)
                    for (var loss : List.of(OFF, UNKNOWN))
                        assertNotEquals(ON, graph.preview((n, k) -> n.id == contact.id ? loss : ON)
                                .values().get(graph.output().id));
            }
        }
        assertEquals(Set.of("DD", "SDF"), tested);
    }
}
