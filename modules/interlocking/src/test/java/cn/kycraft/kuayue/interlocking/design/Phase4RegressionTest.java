package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.survey.SurveyFixtures;

import org.junit.jupiter.api.Test;

import java.util.*;

class Phase4RegressionTest {
    private static InterlockingProject generatedQinghe() throws Exception {
        var source =
                new InterlockingProject(
                        RelayPlantTest.station("清河列车进路").sheets, new InterlockingProject.Edits());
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
        return Station6502.generate(source, Station6502Test.standardPacks()).project();
    }

    @Test
    void designEditSessionReplacePreservesReplacementAndUndo() throws Exception {
        var session = new DesignEditSession();
        var original =
                new InterlockingProject(
                        RelayPlantTest.station("清河列车进路").sheets, new InterlockingProject.Edits());
        session.open(original, false);
        assertTrue(original.edits.instances.isEmpty());

        var generated = generatedQinghe();
        session.replace(generated);
        assertSame(generated, session.project());
        assertFalse(session.project().edits.instances.isEmpty());
        assertTrue(session.modified());
        assertTrue(session.canUndo());

        assertTrue(session.undo());
        assertTrue(session.project().edits.instances.isEmpty());
        assertTrue(session.redo());
        assertFalse(session.project().edits.instances.isEmpty());
    }

    @Test
    void conflictResetAndSetRespectDeterminativeBranchOverUnknown() {
        assertEquals(Value.OFF, Conflict.RESET.next(Value.ON, Value.UNKNOWN, Value.ON));
        assertEquals(Value.ON, Conflict.SET.next(Value.OFF, Value.ON, Value.UNKNOWN));
        assertEquals(Value.ON, Conflict.HOLD.next(Value.ON, Value.UNKNOWN, Value.ON));
        assertEquals(Value.ON, Conflict.RESET.next(Value.ON, Value.ON, Value.UNKNOWN));
    }

    @Test
    void gravityDropRelayDropsOnUnknownResetAndInsertDoesNotResetInitialTrue() {
        var p =
                new InterlockingProject(
                        List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
        var area = p.plan.of(InterlockingPlan.Kind.AREA).getFirst();
        var btn = p.addGroup(InterlockingPlan.Kind.BUTTON, "btn");
        var hold = p.addGroup(InterlockingPlan.Kind.BUTTON, "hold");
        var reset2dqj = p.addGroup(InterlockingPlan.Kind.BUTTON, "reset2dqj");

        var neutral = p.create(area, "LXJ", "信号", true);
        var g = p.graph(neutral);
        var out = g.output();
        var notHold = g.add(Op.NOT, "", "", 0, 50);
        g.wire(g.add(Op.READ, hold, "按下", 0, 0).id, notHold, 0);
        g.wire(g.add(Op.READ, btn, "按下", 0, 0).id, out, 0);
        g.wire(notHold.id, out, 1);
        p.edits.graphs.put(neutral.id(), g);

        var latch = p.create(area, "2DQJ", "极性", true);
        var lg = p.graph(latch);
        var lout = lg.output();
        lg.wire(lg.add(Op.READ, btn, "按下", 0, 0).id, lout, 0);
        lg.wire(lg.add(Op.READ, reset2dqj, "按下", 0, 0).id, lout, 1);
        p.edits.graphs.put(latch.id(), lg);

        var initialTrue = p.create(area, "1LJ", "锁闭", true);
        var ig = p.graph(initialTrue);
        ig.output().initial = true;
        ig.wire(ig.add(Op.READ, btn, "按下", 0, 0).id, ig.output(), 0);
        ig.wire(ig.add(Op.READ, reset2dqj, "按下", 0, 0).id, ig.output(), 1);
        p.edits.graphs.put(initialTrue.id(), ig);

        var plan = new RelayPlan(p);
        var runtime = new RelayRuntime(plan);
        runtime.installed.set(0, plan.list.size());
        Arrays.fill(runtime.islands, 0);
        for (var id : p.objects.keySet()) runtime.endpoints.put(id, 0);

        runtime.input(btn, "按下", Value.ON);
        runtime.input(hold, "按下", Value.ON);
        runtime.input(reset2dqj, "按下", Value.OFF);
        runtime.tick(1);
        assertEquals(Value.ON, runtime.memory.get(neutral.id()));
        assertEquals(Value.ON, runtime.memory.get(latch.id()));
        assertEquals(Value.ON, runtime.memory.getOrDefault(initialTrue.id(), Value.ON));

        // Lose holding continuity (hold & reset2dqj become UNKNOWN): neutral LXJ MUST drop fail-safe
        // to OFF, while polarized 2DQJ MUST retain ON!
        runtime.input(btn, "按下", Value.OFF);
        runtime.input(hold, "按下", Value.UNKNOWN);
        runtime.input(reset2dqj, "按下", Value.UNKNOWN);
        runtime.wake();
        runtime.tick(2);
        assertEquals(Value.OFF, runtime.memory.get(neutral.id()));
        assertEquals(Value.ON, runtime.memory.get(latch.id()));

        // Pull and re-insert initial:true relay (1LJ): must NOT revert to initial:true ON!
        var socket1LJ = plan.sockets.get(initialTrue).getFirst();
        runtime.insert(socket1LJ, false);
        assertEquals(Value.OFF, runtime.memory.get(initialTrue.id()));
        runtime.insert(socket1LJ, true);
        assertEquals(Value.OFF, runtime.memory.get(initialTrue.id()));
    }

    @Test
    void generated6502HasTwoDysNoVirtualAliasesOnRackAndExplicitThroatPlacement() throws Exception {
        var p = generatedQinghe();
        var dyCount =
                p.edits.instances.values().stream()
                        .filter(i -> "DY".equals(p.edits.templates.get(i.template()).id))
                        .count();
        assertEquals(2, dyCount, "6502 应仅配置东西两咽喉 2 个 DY 组合");

        var plan = new RelayPlan(p);
        for (var s : plan.list) {
            var code = plan.code(s.page().owner());
            if ("F".equals(code)) assertNotEquals("@YZSJ", s.page().member());
            if ("DX".equals(code)) {
                assertNotEquals("@LXJ", s.page().member());
                assertNotEquals("@DJ", s.page().member());
                assertNotEquals("@1DJ", s.page().member());
            }
            if ("DD".equals(code) || "SDF".equals(code))
                assertNotEquals("@SJ", s.page().member());
            if ("Q".equals(code)) assertNotEquals("@FDGJF", s.page().member());
        }
        // West F and East F must be placed in distinct throat rack groups
        var fRacks = new HashMap<String, Integer>();
        for (var s : plan.list) {
            if ("F".equals(plan.code(s.page().owner()))) {
                fRacks.put(plan.name(s.page().owner()), s.rack());
            }
        }
        assertEquals(2, fRacks.size());
        assertEquals(2, new HashSet<>(fRacks.values()).size());
    }

    @Test
    void editsCopyMatchesJsonRoundTrip() throws Exception {
        var p = generatedQinghe();
        var copied = p.edits.copy();
        assertArrayEquals(DesignFiles.edits(p.edits), DesignFiles.edits(copied));

        // Mutating copied panel or template interface must NOT leak into original edits
        var panelKey = copied.panels.keySet().iterator().next();
        int origElements = p.edits.panels.get(panelKey).elements().size();
        copied.panels
                .get(panelKey)
                .elements()
                .put(
                        "extra-test-btn",
                        new cn.kycraft.kuayue.interlocking.plan.Td5Layout.Element(
                                "TEST",
                                cn.kycraft.kuayue.interlocking.plan.Td5Layout.Role.BUTTON,
                                "manual",
                                false));
        assertEquals(origElements, p.edits.panels.get(panelKey).elements().size());

        var iface = new CombinationInterface();
        iface.purpose = "TEST";
        iface.require("x", CombinationInterface.Type.INPUT);
        var ifaceCopy = iface.copy();
        ifaceCopy.require("y", CombinationInterface.Type.SIGNAL);
        assertFalse(iface.required.containsKey("y"));
    }

    @Test
    void relayRuntimeRingsBellOnNonMaintainedPanelButton() {
        var p =
                new InterlockingProject(
                        List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
        var area = p.plan.of(InterlockingPlan.Kind.AREA).getFirst();
        var layout =
                new cn.kycraft.kuayue.interlocking.plan.Td5Layout(
                        area,
                        10,
                        10,
                        new LinkedHashMap<>(
                                Map.of(
                                        "btn-jca",
                                        new cn.kycraft.kuayue.interlocking.plan.Td5Layout.Element(
                                                "JCA",
                                                cn.kycraft.kuayue.interlocking.plan.Td5Layout.Role
                                                        .BUTTON,
                                                "manual",
                                                false))),
                        new ArrayList<>(),
                        new ArrayList<>(),
                        new ArrayList<>(),
                        new ArrayList<>(),
                        new ArrayList<>());
        p.edits.panels.put(area, layout);
        p.rebuild();

        var bellPage = new InterlockingProject.Page("btn-jca", RailwayPorts.BELL);
        var g = new LogicGraph();
        var out = g.add(Op.RESULT, "btn-jca", RailwayPorts.BELL, 100, 0);
        g.wire(g.add(Op.TRUE, "", "", 0, 0).id, out, 0);
        p.edits.graphs.put(bellPage.id(), g);
        p.rebuild();

        var plan = new RelayPlan(p);
        var runtime = new RelayRuntime(plan);
        runtime.installed.set(0, plan.list.size());
        Arrays.fill(runtime.islands, 0);
        for (var id : p.objects.keySet()) runtime.endpoints.put(id, 0);
        runtime.tick(1);

        assertTrue(
                runtime.ringing(0).contains("btn-jca"),
                "Non-maintained button (e.g. JCA/ZFDA) must ring bell when 鸣铃 is ON");
    }

    @Test
    void relayFieldDetachesAndExtinguishesSignalWhenPhysicalLayoutChanges() throws Exception {
        var p = generatedQinghe();
        var plan = new RelayPlan(p);
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "test", plan);

        var entryEntry =
                plan.sites.entrySet().stream()
                        .filter(
                                e ->
                                        e.getValue().gate() != null
                                                && e.getValue().gate().kind()
                                                        == cn.kycraft.kuayue.interlocking.survey
                                                                .SurveyRails.SignalKind.ENTRY
                                                && e.getValue().gate().configuration() != null)
                        .findFirst()
                        .orElseThrow();
        String key = entryEntry.getKey();
        var expectedLayout = entryEntry.getValue().gate().configuration();

        var signal =
                new cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal(
                        cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Preset.ENTRY) {};
        signal.configuration(expectedLayout);
        signal.levels(Map.of("L", 100, "U2", 100));

        plant.sim.endpoints.put(key, 0);
        plant.sim.lamps.put(key, Map.of("L", "亮", "U2", "亮"));
        plant.sim.input(key, "开放", Value.ON);
        signal.id = java.util.UUID.randomUUID();
        var wiring = plant.field.control.propose(Map.of(key, signal));
        wiring.drive(key);
        new FieldControl().connect(List.of(wiring));
        plant.field.bound.put(key, signal);
        plant.field.rescan = false;
        plant.field.missing.clear();

        // While layout still matches, sample keeps the signal bound.
        plant.field.sample(false);
        plant.field.driveSignals(1);
        assertTrue(plant.field.bound.containsKey(key));
        assertFalse(plant.field.missing.contains(key));
        assertFalse(plant.field.rescan);

        // Remove U2 by switching to an incompatible layout (e.g. EXIT layout without U2).
        var reduced =
                cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Preset.EXIT
                        .configuration();
        assertNotEquals(expectedLayout, reduced);
        signal.configuration(reduced);
        assertTrue(signal.levels().isEmpty(), "Layout change must clear levels immediately");

        // Next sample must fail-safe detach the signal, clear inputs, mark missing & rescan.
        plant.field.sample(false);
        assertFalse(plant.field.bound.containsKey(key));
        assertTrue(plant.field.missing.contains(key));
        assertTrue(plant.field.rescan);
        assertTrue(signal.levels().isEmpty());
        assertFalse(
                plant.sim.inputs.keySet().stream().anyMatch(pin -> pin.owner().equals(key)),
                "Signal feedback inputs must be dropped on layout mismatch");

        // Subsequent publish/sampleSignals must NOT re-illuminate the detached signal.
        plant.field.publish();
        plant.field.driveSignals(3);
        assertTrue(signal.levels().isEmpty());
    }
}
