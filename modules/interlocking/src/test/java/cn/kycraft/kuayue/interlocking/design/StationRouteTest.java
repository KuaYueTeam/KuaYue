package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.turnout.PointMachine;
import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.*;

/** Press the two physical TD5 keys against the compiled relay network and motor feedback. */
class StationRouteTest {
    private InterlockingProject p;
    private String x, guard;
    private RelayRuntime sim;
    private final Map<String, PointMachine> motors = new LinkedHashMap<>();
    private final Map<String, Map<String, Integer>> levels = new HashMap<>();
    private int clock;
    private boolean lost;

    private void load(boolean delete, boolean protect, boolean follow) throws Exception {
        var src =
                new InterlockingProject(
                        RelayPlantTest.station("清河列车进路").sheets, new InterlockingProject.Edits());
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
        var path =
                src.plan.ways.values().stream()
                        .filter(
                                w ->
                                        src.plan.signals.get(w.from()).number().equals("X")
                                                && src.plan
                                                        .signals
                                                        .get(w.to())
                                                        .number()
                                                        .equals("X3"))
                        .findFirst()
                        .orElseThrow();
        x = path.from();
        guard =
                src.plan.of(InterlockingPlan.Kind.POINTS).stream()
                        .filter(
                                k ->
                                        !src.edits.paired.containsKey(k)
                                                && !path.points().containsKey(k))
                        .max(Comparator.comparingDouble(k -> src.plan.devices.get(k).point().x))
                        .orElseThrow();
        if (delete) src.deleteRoute(path.id());
        if (protect) src.station.data.routes.get(path.id()).guards().put(guard, true);
        if (follow) src.station.data.routes.get(path.id()).followers().put(guard, true);
        var packs = Station6502Test.standardPacks();
        var generated = Station6502.generate(src, packs).project();
        p = DesignFiles.decode(DesignFiles.encode(generated));
        reset();
    }

    private void reset() {
        sim = new RelayRuntime(new RelayPlan(p));
        Arrays.fill(sim.islands, 0);
        sim.installed.set(0, sim.plan.list.size());
        for (String id : sim.plan.terminals) {
            sim.endpoints.put(id, 0);
            p.schema(id).initialFeedback().forEach((k, v) -> sim.input(id, k, Value.of(v)));
        }
        for (String key : p.panelElements.keySet()) {
            sim.endpoints.put(key, 0);
            sim.input(key, "按下", Value.OFF);
        }
        for (String id : p.plan.arms.keySet()) motors.put(id, new PointMachine());
        levels.clear();
        clock = 20;
        step(40);
    }

    private void step(int ticks) {
        for (int t = 0; t < ticks; t++) {
            if (lost) {
                sim.input(guard, "失表示", Value.ON);
                sim.input(guard, "定位表示", Value.OFF);
                sim.input(guard, "反位表示", Value.OFF);
            }
            sim.lamps.forEach(
                    (id, cmd) -> {
                        var lamps = levels.computeIfAbsent(id, key -> new HashMap<>());
                        var live = new LinkedHashSet<String>();
                        cmd.forEach(
                                (key, mode) -> {
                                    int level =
                                            RelayField.level(
                                                    lamps.getOrDefault(key, 0), !mode.equals("灭"));
                                    lamps.put(key, level);
                                    if (RelayField.ok(level)) live.add(key);
                                });
                        var pins = p.schema(id).signalFeedback(live);
                        if (!LampFeed.matches(cmd, live)) pins.put("开放", false);
                        pins.forEach((pin, v) -> sim.input(id, pin, Value.of(v)));
                    });
            sim.tick(clock++);
            assertTrue(sim.fault.isEmpty(), sim.fault);
            motors.forEach(
                    (k, m) -> {
                        m.command(sim.points.getOrDefault(k, 0));
                        m.tick();
                        m.feedback((pin, v) -> sim.input(k, pin, Value.of(v)));
                    });
        }
    }

    private static Set<String> lit(Map<String, String> lamps) {
        var lit = new HashSet<String>();
        lamps.forEach(
                (k, v) -> {
                    if (!v.equals("灭")) lit.add(k);
                });
        return lit;
    }

    private void press(String label) {
        String id =
                p.panelElements.entrySet().stream()
                        .filter(e -> e.getValue().name().equals(label + " LA"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        sim.input(id, "按下", Value.ON);
        step(6);
        sim.input(id, "按下", Value.OFF);
        step(12);
    }

    private Set<String> receive(String terminal) {
        press("X");
        press(terminal);
        step(155);
        return lit(sim.lamps.get(x));
    }

    private InterlockingProject workbench() throws Exception {
        var source = new InterlockingProject(
                RelayPlantTest.station("清河列车进路").sheets, new InterlockingProject.Edits());
        for (var gate : source.station.ends.keySet())
            source.station.configure(gate, new StationDesign.Profile(
                    StationDesign.LineLayout.DOUBLE, StationDesign.Use.BOTH,
                    StationDesign.BlockEquipment.AUTO_FOUR, StationDesign.Detection.TRACK_CIRCUIT,
                    StationDesign.BlockMode.AUTOMATIC, false, false));
        new StationDiff(source).apply();
        var proposal = new DesignProposal(source);
        proposal.circuits(Station6502Test.standardPacks());
        var accepted = proposal.apply(source, proposal.steps);
        return DesignFiles.decode(DesignFiles.encodeProject(accepted));
    }

    @Test
    void workbenchProposalsReachTheCompiledPlantAndAcceptAnArrival() throws Exception {
        var opened = workbench();
        p = DesignFiles.decode(DesignFiles.encode(opened));
        x = p.plan.signals.entrySet().stream().filter(e -> e.getValue().number().equals("X"))
                .findFirst().orElseThrow().getKey();
        var trial = new DesignTrial(opened);
        AutomaticBlockTest.press(opened, trial, "X");
        AutomaticBlockTest.press(opened, trial, "S3");
        for (int tick = 0; tick < 155; tick++) {
            var update = trial.advance(opened, "", null);
            assertTrue(update.conflicts().isEmpty(), () -> update.conflicts().toString());
        }
        assertEquals(Value.ON, trial.get(x, "开放"));
        assertEquals(Value.ON, trial.get(x, "U1"));
        assertEquals(Value.ON, trial.get(x, "U2"));
        assertEquals(Value.OFF, trial.get(x, "H"));
        reset();
        assertEquals(Set.of("U1", "U2"), receive("S3"));
        assertEquals(Value.ON, sim.inputs.get(new InterlockingProject.Page(x, "显示 UU")));
        assertEquals(Value.OFF, sim.inputs.get(new InterlockingProject.Page(x, "显示 U")));
    }

    @Test
    void workbenchPointIndicationAndLockHaveIndependentConnections() throws Exception {
        var original = workbench();
        String head = original.edits.instances.keySet().stream()
                .filter(id -> original.name(id).equals("LXZ X")).findFirst().orElseThrow();
        String entry = original.plan.signals.entrySet().stream()
                .filter(e -> e.getValue().number().equals("X")).findFirst().orElseThrow().getKey();
        for (String cut : List.of("", "#mainLine", "#lockProof", "07")) {
            var q = DesignFiles.decode(DesignFiles.encodeProject(original));
            if ("07".equals(cut)) {
                var cable = DiagramData.connections(q).stream()
                        .filter(c -> c.touches(new DiagramData.Socket(head, "A"))).findFirst().orElseThrow();
                DiagramData.disconnect(q, cable.only(cut));
            } else if (!cut.isEmpty()) {
                var input = new InterlockingProject.Page(head, cut);
                var out = q.edits.graphs.get(input.id()).output();
                assertEquals(LogicGraph.Op.RESULT, out.op);
                assertNotEquals(0, out.sources.set(0, 0));
            }
            q.normalize();
            var station = DesignFiles.decode(DesignFiles.encodeProject(q));
            var trial = new DesignTrial(station);
            AutomaticBlockTest.press(station, trial, "X");
            AutomaticBlockTest.press(station, trial, "SI");
            for (int tick = 0; tick < 155; tick++) {
                trial.advance(station, "", null);
                for (var id : station.plan.signals.keySet())
                    if (!entry.equals(id)) assertNotEquals(Value.ON, trial.get(id, "开放"), station.name(id));
            }
            boolean open = cut.isEmpty() || cut.equals("#mainLine");
            assertEquals(Value.of(open), trial.get(entry, "开放"), cut);
            assertEquals(Value.of(!open), trial.get(entry, "H"), cut);
            assertEquals(Value.of(open), trial.get(entry, "U1"), cut);
            assertEquals(Value.of(cut.equals("#mainLine")), trial.get(entry, "U2"), cut);
        }
    }

    @Test
    void measuredDirectionAndSelectedRouteFeedOnlyTheirTrackCircuits() throws Exception {
        var doc = RelayPlantTest.station("清河列车进路").sheets.getFirst().copy();
        Station6502Test.registerMainLines(doc);
        var source = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        for (var gate : source.station.ends.keySet())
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
        p = DesignFiles.decode(DesignFiles.encode(
                Station6502.generate(source, Station6502Test.standardPacks()).project()));
        var arrival = p.plan.ways.values().stream()
                .filter(w -> p.plan.signals.get(w.from()).number().equals("X")
                        && p.plan.signals.get(w.to()).number().equals("X3"))
                .findFirst().orElseThrow();
        x = arrival.from();
        reset();
        assertTrue(sim.codes.values().stream().noneMatch(c -> c.containsValue("HU")));
        assertEquals(Set.of("U1", "U2"), receive("S3"));
        assertEquals(Value.ON, sim.inputs.get(new InterlockingProject.Page(x, "显示 UU")));
        assertEquals(Value.OFF, sim.inputs.get(new InterlockingProject.Page(x, "显示 U")));
        var sent = new HashSet<String>();
        sim.codes.forEach((k, v) -> {
            if ("HU".equals(v.get("下行"))) sent.add(k);
            assertNotEquals("HU", v.get("上行"));
        });
        assertFalse(sent.isEmpty(), sim.codes::toString);
        assertEquals(Set.copyOf(arrival.tracks()), sent);
    }

    @Test
    void singleTrackBothEndEmitsReceivingCodeOnlyAfterLxjAndOpen() throws Exception {
        var doc = RelayPlantTest.station("清河列车进路").sheets.getFirst().copy();
        Station6502Test.registerSingleTrack(doc);
        var source = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        var arrival =
                source.plan.ways.values().stream()
                        .filter(
                                w ->
                                        source.plan.signals.get(w.from()).number().equals("X")
                                                && source.plan
                                                        .signals
                                                        .get(w.to())
                                                        .number()
                                                        .equals("X3"))
                        .findFirst()
                        .orElseThrow();
        x = arrival.from();
        assertEquals(StationDesign.Use.BOTH, source.station.ends.get(x).use());
        assertEquals("下行", source.station.ends.get(x).receivingBand());
        for (var gate : source.station.ends.keySet()) {
            source.station.configure(
                    gate,
                    new StationDesign.Profile(
                            StationDesign.LineLayout.SINGLE,
                            StationDesign.Use.BOTH,
                            StationDesign.BlockEquipment.AUTO_FOUR,
                            StationDesign.Detection.TRACK_CIRCUIT,
                            StationDesign.BlockMode.AUTOMATIC,
                            true,
                            false));
        }
        guard =
                source.plan.of(InterlockingPlan.Kind.POINTS).stream()
                        .filter(
                                k ->
                                        !source.edits.paired.containsKey(k)
                                                && !arrival.points().containsKey(k))
                        .max(
                                Comparator.comparingDouble(
                                        k -> source.plan.devices.get(k).point().x))
                        .orElseThrow();
        source.station.data.routes.get(arrival.id()).guards().put(guard, true);
        p =
                DesignFiles.decode(
                        DesignFiles.encode(
                                Station6502.generate(source, Station6502Test.standardPacks())
                                        .project()));
        String head =
                p.edits.instances.keySet().stream()
                        .filter(k -> p.name(k).equals("LXZ X"))
                        .findFirst()
                        .orElseThrow();
        String lockId = "routeActive_" + arrival.id().substring(0, 8);
        String codeId = "routeCode_" + arrival.id().substring(0, 8);
        var lockPage =
                p.pages().stream()
                        .filter(
                                pg ->
                                        pg.owner().equals(head)
                                                && lockId.equals(p.definition(pg).id()))
                        .findFirst()
                        .orElseThrow();
        var codePage =
                p.pages().stream()
                        .filter(
                                pg ->
                                        pg.owner().equals(head)
                                                && codeId.equals(p.definition(pg).id()))
                        .findFirst()
                        .orElseThrow();
        assertNotEquals(lockPage, codePage);
        var codePorts =
                p.graph(codePage).nodes.stream()
                        .filter(n -> n.op == LogicGraph.Op.READ)
                        .map(n -> n.port)
                        .collect(java.util.stream.Collectors.toSet());
        assertTrue(codePorts.contains("@LXJ"), codePorts::toString);
        assertTrue(codePorts.contains("开放"), codePorts::toString);
        assertFalse(codePorts.contains("@start"), codePorts::toString);
        assertFalse(codePorts.contains("@FKJ"), codePorts::toString);
        assertFalse(codePorts.contains("@KJ"), codePorts::toString);

        lost = true;
        reset();
        assertEquals(Set.of("H"), receive("S3"));
        assertTrue(
                sim.codes.values().stream().noneMatch(c -> "HU".equals(c.get("下行"))),
                () -> "Must not emit HU while X is closed: " + sim.codes);

        lost = false;
        reset();
        assertEquals(Set.of("U1", "U2"), receive("S3"));
        var sent = new HashSet<String>();
        sim.codes.forEach(
                (k, v) -> {
                    if ("HU".equals(v.get("下行"))) sent.add(k);
                    assertNotEquals("HU", v.get("上行"));
                });
        assertEquals(Set.copyOf(arrival.tracks()), sent);
    }

    @Test
    void deletedAcceptanceIsBlockedAtTheNearEndButOtherStockIsAvailable() throws Exception {
        load(true, false, false);
        assertEquals(Set.of("H"), receive("S3"));
        reset();
        assertEquals(Set.of("U1", "U2"), receive("S4"));
    }

    @Test
    void protectingMachineIsProvedBeforeAndAfterOpening() throws Exception {
        load(false, true, false);
        assertEquals(Set.of("U1", "U2"), receive("S3"));
        assertTrue(motors.get(guard).locked());
        assertEquals(PointMachine.END, motors.get(guard).stroke());
        lost = true;
        step(40);
        assertEquals(Set.of("H"), lit(sim.lamps.get(x)));
        reset();
        assertEquals(Set.of("H"), receive("S3"));
    }

    @Test
    void followerDoesNotProveTheRoute() throws Exception {
        load(false, false, true);
        lost = true;
        assertEquals(Set.of("U1", "U2"), receive("S3"));
    }

    private InterlockingPlan.Way qinghe(String edge, double offset, String terminal) throws Exception {
        var src = Station6502Test.qingheWithJoint(edge, offset);
        p = DesignFiles.decode(DesignFiles.encode(
                Station6502.generate(src, Station6502Test.standardPacks()).project()));
        var w = p.plan.ways.values().stream()
                .filter(v -> p.plan.signals.get(v.from()).number().equals("X")
                        && p.plan.signals.get(p.plan.terminal(v)).number().equals(terminal))
                .findFirst().orElseThrow();
        x = w.from();
        reset();
        return w;
    }

    private void shunt(String track, boolean occupied) {
        sim.input(track, "接收有效", Value.ON);
        sim.input(track, "占用", Value.of(occupied));
        sim.input(track, "空闲", Value.of(!occupied));
        step(12);
    }

    @Test
    void tailSweepsBackAlongMeasuredBendsAndUsesFullCentreSeparation() {
        var used = List.of(Vec3.ZERO, new Vec3(30, 0, 0));
        assertTrue(StationClearance.fouls(used, List.of(Vec3.ZERO, new Vec3(16, 0, 4))));
        assertFalse(StationClearance.fouls(used, List.of(Vec3.ZERO, new Vec3(16, 0, 8))));
        assertTrue(StationClearance.fouls(used,
                List.of(Vec3.ZERO, new Vec3(16, 0, 3.19), new Vec3(20.5, 0, 3.19))));
        assertFalse(StationClearance.fouls(used,
                List.of(Vec3.ZERO, new Vec3(16, 0, 3.2), new Vec3(20.5, 0, 3.2))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"17_sw", "17_4"})
    void lineEightChecksTheUnusedArmIncludingAStockWithoutQ(String edge) throws Exception {
        boolean stock = edge.equals("17_4");
        String terminal = stock ? "S3" : "SI";
        var way = qinghe(edge, 8, terminal);
        var checks = new StationClearance(p).forRoute(way);
        assertEquals(1, checks.size());
        String adjacent = checks.getFirst().track();
        assertFalse(way.tracks().contains(adjacent));
        boolean hasQ = p.edits.instances.keySet().stream().anyMatch(id ->
                p.combinations.templateCode(id).equals("Q") && p.edits.instances.get(id)
                        .children().values().stream().anyMatch(l -> adjacent.equals(l.target())));
        assertEquals(!stock, hasQ);
        shunt(adjacent, true);
        assertEquals(Set.of("H"), receive(terminal));
        reset();
        var open = receive(terminal);
        assertFalse(open.isEmpty());
        assertFalse(open.contains("H"));
        // Stale "clear" cannot keep X open after losing the adjacent receiver.
        sim.input(adjacent, "接收有效", Value.OFF);
        step(25);
        assertEquals(Set.of("H"), lit(sim.lamps.get(x)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"9_15", "13_11"})
    void transposedCrossingFollowsTheSharedQAndNotTheLastRouteSection(String split) throws Exception {
        var way = qinghe(split, 80, "SII");
        var guards = p.station.flanks.crossingGuards(way);
        assertEquals(2, guards.size());
        assertEquals(Set.of("U1", "U2"), receive("SII"));
        for (String guard : guards) {
            assertTrue(motors.get(guard).locked());
            assertEquals(0, motors.get(guard).stroke());
        }
        var sections = way.tracks();
        shunt(sections.get(0), true);
        shunt(sections.get(1), true);
        shunt(sections.get(0), false);
        step(80);
        // Splitting 13-11 leaves the first Q shared. Splitting 9-15 leaves the second.
        for (String guard : guards) assertEquals(split.equals("9_15"), motors.get(guard).locked());
        shunt(sections.get(2), true);
        shunt(sections.get(1), false);
        step(80);
        for (String guard : guards) assertFalse(motors.get(guard).locked());
        assertTrue(way.points().keySet().stream().anyMatch(id -> motors.get(id).locked()));
    }

    @Test
    void crossingGuardAtNormalCannotBypassAFoulingSectionOnLineEight() throws Exception {
        var way = qinghe("9_15", 8, "SII");
        var check = new StationClearance(p).forRoute(way).getFirst();
        assertFalse(check.isolateNormal());
        assertTrue(p.station.flanks.crossingGuards(way).contains(check.isolator()));
        shunt(check.track(), true);
        assertEquals(Set.of("H"), receive("SII"));
        reset();
        assertEquals(Set.of("U1", "U2"), receive("SII"));
    }
}
