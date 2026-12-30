package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.PointMachine;
import cn.kycraft.kuayue.interlocking.survey.*;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import org.junit.jupiter.api.Test;

import java.util.*;

class StandardPortAndTelemetryTest {
    static InterlockingProject buildQinghe6502() throws Exception {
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
        var generated = Station6502.generate(src, Station6502Test.standardPacks()).project();
        return DesignFiles.decode(DesignFiles.encode(generated));
    }

    @Test
    void planAndCodecRoundTripPortBindingsAndIndicationsEvenWithoutTd5() throws Exception {
        var project = buildQinghe6502();
        var plan = new RelayPlan(project);
        assertFalse(plan.portBindings().isEmpty());
        assertFalse(plan.indications().signals().isEmpty());
        assertFalse(plan.indications().sections().isEmpty());
        assertFalse(plan.indications().points().isEmpty());
        assertFalse(plan.indications().zones().isEmpty());

        var encoded = RelayPlanCodec.encode(plan);
        var restored = RelayPlanCodec.decode(encoded);
        assertEquals(plan.portBindings(), restored.portBindings());
        assertEquals(plan.indications(), restored.indications());

        // Round-trip without Source blob must also preserve port bindings & indications.
        var stripped = encoded.copy();
        stripped.remove("Source");
        var restoredNoSource = RelayPlanCodec.decode(stripped);
        assertEquals(plan.portBindings(), restoredNoSource.portBindings());
        assertEquals(plan.indications(), restoredNoSource.indications());

        // Compiling without any TD5 panels must still export StandardIndications.
        var noPanelEdits = project.edits.copy();
        noPanelEdits.panels.clear();
        var noPanelProject = new InterlockingProject(project.sheets, noPanelEdits);
        var noPanelPlan = new RelayPlan(noPanelProject);
        assertTrue(noPanelPlan.portBindings().isEmpty());
        assertFalse(noPanelPlan.indications().signals().isEmpty());
        assertFalse(noPanelPlan.indications().sections().isEmpty());
        assertFalse(noPanelPlan.indications().points().isEmpty());
        assertFalse(noPanelPlan.indications().zones().isEmpty());
        var restoredNoPanel = RelayPlanCodec.decode(RelayPlanCodec.encode(noPanelPlan));
        assertEquals(noPanelPlan.indications(), restoredNoPanel.indications());
    }

    @Test
    void doubleTurnoutRenameAndZoneFingerprintResolution() throws Exception {
        var project = buildQinghe6502();
        var plan = new RelayPlan(project);
        String area = project.sheets.getFirst().id().toString();

        // StandardPortId string encode/decode round-trip for every subtype.
        for (var d : plan.portBindings()) {
            assertEquals(d.primaryPort(), StandardPortId.decode(d.primaryPort().encode()));
        }

        // Double turnout: pick a real paired turnout control group from compiled bindings.
        var doubleGroup =
                plan.portBindings().stream()
                        .filter(
                                b ->
                                        b.primaryPort() instanceof PointPort p
                                                && p.role() == Role.CA
                                                && b.memberForks().size() == 2)
                        .findFirst()
                        .orElseThrow();
        var pairIt = doubleGroup.memberForks().iterator();
        String forkA = pairIt.next();
        String forkB = pairIt.next();

        var resABefore = plan.resolvePort(new PointPort(area, forkA, Role.CA));
        var resBBefore = plan.resolvePort(new PointPort(area, forkB, Role.CA));
        assertTrue(resABefore.matched());
        assertTrue(resBBefore.matched());
        assertEquals(resABefore.binding().elementKey(), resBBefore.binding().elementKey());
        assertEquals(Set.of(forkA, forkB), resABefore.binding().memberForks());

        // Rename both forks and recompile: UUID anchors still resolve to the exact same group.
        var renamedEdits = project.edits.copy();
        renamedEdits.names.put(forkA, "991#");
        renamedEdits.names.put(forkB, "993#");
        var renamedPlan = new RelayPlan(new InterlockingProject(project.sheets, renamedEdits));
        var resAAfter = renamedPlan.resolvePort(new PointPort(area, forkA, Role.CA));
        var resBAfter = renamedPlan.resolvePort(new PointPort(area, forkB, Role.CA));
        assertTrue(resAAfter.matched());
        assertTrue(resBAfter.matched());
        assertEquals(resABefore.binding().elementKey(), resAAfter.binding().elementKey());
        assertEquals(Set.of(forkA, forkB), resBAfter.binding().memberForks());

        // Throat/zone fingerprint: exact fork set matches; adding or removing a fork yields MISMATCH.
        var zoneBinding =
                plan.portBindings().stream()
                        .filter(
                                b ->
                                        b.primaryPort() instanceof ZonePort z
                                                && z.role() == Role.ZRA
                                                && !b.memberForks().isEmpty())
                        .findFirst()
                        .orElseThrow();
        var zoneForks = new TreeSet<>(zoneBinding.memberForks());
        var zoneId = ((ZonePort) zoneBinding.primaryPort()).zoneId();
        assertFalse(zoneId.isBlank());
        assertFalse(plan.resolvePort(new ZonePort(area, zoneForks, Role.ZRA, "another")).matched());
        assertEquals(
                zoneBinding.elementKey(),
                plan.resolvePort(new ZonePort(area, zoneForks, Role.ZRA, zoneId)).binding().elementKey());

        var extraForks = new TreeSet<>(zoneForks);
        extraForks.add(UUID.randomUUID().toString());
        assertEquals(
                ResolutionStatus.MISMATCH,
                plan.resolvePort(new ZonePort(area, extraForks, Role.ZRA, zoneId)).status());

        if (zoneForks.size() > 1) {
            var fewerForks = new TreeSet<>(zoneForks);
            fewerForks.remove(fewerForks.first());
            assertEquals(
                    ResolutionStatus.MISMATCH,
                    plan.resolvePort(new ZonePort(area, fewerForks, Role.ZRA, zoneId)).status());
        }
    }

    @Test
    void qingheReceiveXToS3ReportsDoubleYellowOnlyAfterRealFeedback() throws Exception {
        var p = buildQinghe6502();
        var path =
                p.plan.ways.values().stream()
                        .filter(
                                w ->
                                        p.plan.signals.get(w.from()).number().equals("X")
                                                && p.plan.signals.get(w.to()).number().equals("X3"))
                        .findFirst()
                        .orElseThrow();
        String x = path.from();
        var plan = new RelayPlan(p);
        var sim = new RelayRuntime(plan);
        Arrays.fill(sim.islands, 0);
        sim.installed.set(0, plan.list.size());
        for (String id : plan.terminals) {
            sim.endpoints.put(id, 0);
            p.schema(id).initialFeedback().forEach((k, v) -> sim.input(id, k, Value.of(v)));
        }
        for (String key : p.panelElements.keySet()) {
            sim.endpoints.put(key, 0);
            sim.input(key, "按下", Value.OFF);
        }
        var motors = new LinkedHashMap<String, PointMachine>();
        for (String id : p.plan.arms.keySet()) motors.put(id, new PointMachine());
        var levels = new HashMap<String, Map<String, Integer>>();
        long[] clock = {20};
        boolean[] freezeX = {false};

        Runnable stepOnce =
                () -> {
                    sim.lamps.forEach(
                            (id, cmd) -> {
                                if (freezeX[0] && id.equals(x)) return;
                                var lamps = levels.computeIfAbsent(id, key -> new HashMap<>());
                                var live = new LinkedHashSet<String>();
                                cmd.forEach(
                                        (key, mode) -> {
                                            int lvl =
                                                    RelayField.level(
                                                            lamps.getOrDefault(key, 0),
                                                            !mode.equals("灭"));
                                            lamps.put(key, lvl);
                                            if (RelayField.ok(lvl)) live.add(key);
                                        });
                                var pins = p.schema(id).signalFeedback(live);
                                if (!LampFeed.matches(cmd, live)) pins.put("开放", false);
                                pins.forEach((pin, v) -> sim.input(id, pin, Value.of(v)));
                            });
                    sim.tick(clock[0]++);
                    assertTrue(sim.fault.isEmpty(), sim.fault);
                    motors.forEach(
                            (k, m) -> {
                                m.command(sim.points.getOrDefault(k, 0));
                                m.tick();
                                m.feedback((pin, v) -> sim.input(k, pin, Value.of(v)));
                            });
                };

        // Initial warmup with normal red stop-lamp feedback on all signals.
        for (int t = 0; t < 40; t++) stepOnce.run();

        // Freeze X's field feedback before ordering X -> S3 so X commands UU while real feedback
        // has not changed yet.
        freezeX[0] = true;
        for (String label : List.of("X LA", "S3 LA")) {
            String btn =
                    p.panelElements.entrySet().stream()
                            .filter(e -> e.getValue().name().equals(label))
                            .findFirst()
                            .orElseThrow()
                            .getKey();
            sim.input(btn, "按下", Value.ON);
            for (int t = 0; t < 6; t++) stepOnce.run();
            sim.input(btn, "按下", Value.OFF);
            for (int t = 0; t < 12; t++) stepOnce.run();
        }
        // Wait until X emits its double-yellow lamp command (stop right when commanded so 6502
        // filament supervision does not time out and drop LXJ back to H while X is frozen).
        Map<String, String> cmd = Map.of();
        var commandedLit = new LinkedHashSet<String>();
        for (int t = 0; t < 155; t++) {
            stepOnce.run();
            cmd = sim.lamps.getOrDefault(x, Map.of());
            commandedLit.clear();
            cmd.forEach(
                    (lamp, mode) -> {
                        if (!"灭".equals(mode)) commandedLit.add(lamp);
                    });
            if (commandedLit.size() == 2 && commandedLit.stream().allMatch(l -> l.startsWith("U"))) {
                break;
            }
        }
        var finalCmd = cmd;
        assertEquals(2, commandedLit.size(), () -> "Expected UU command on X, got " + finalCmd);
        assertTrue(commandedLit.stream().allMatch(l -> l.startsWith("U")));

        // BEFORE real feedback arrives: telemetry MUST NOT fabricate UU or open!
        var before = sim.sampleTelemetry(i -> i == 0).signal(x).orElseThrow();
        assertFalse(before.aspects().contains("UU"));
        assertNotEquals(Value.ON, before.open());

        // NOW deliver real proved lamp feedback for X.
        var feedback = p.schema(x).provedAspect(commandedLit, false, cmd);
        feedback.forEach((pin, on) -> sim.input(x, pin, Value.of(on)));
        sim.tick(clock[0]++);

        var after = sim.sampleTelemetry(i -> i == 0).signal(x).orElseThrow();
        assertTrue(after.online());
        assertEquals(Value.ON, after.valid());
        assertEquals(Value.ON, after.open());
        assertTrue(after.aspects().contains("UU"));
        assertEquals(StandardPorts.sortedSet(commandedLit), after.litLamps());

        // Disconnected island query MUST mark signal offline / UNKNOWN.
        var offlineSnap = sim.sampleTelemetry(i -> i == 99);
        assertFalse(offlineSnap.online());
        var offlineSig = offlineSnap.signal(x).orElseThrow();
        assertFalse(offlineSig.online());
        assertEquals(Value.UNKNOWN, offlineSig.valid());
        assertEquals(Value.UNKNOWN, offlineSig.open());
        assertTrue(offlineSig.aspects().isEmpty());
        assertTrue(offlineSnap.disconnectedAreas().contains(offlineSig.area()));
    }

    @Test
    void multiSourceUnitIslandsRackHostedLatchesAndPressCombo() throws Exception {
        var p = buildQinghe6502();
        var plan = new RelayPlan(p);
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "minecraft:overworld", plan);
        var td = plan.panels.getFirst();
        var origin = BlockPos.ZERO;
        var front = Direction.SOUTH;
        var desk =
                plant.install(
                        RelayPlant.Kind.DESK,
                        origin,
                        front,
                        PanelSurface.width(td),
                        PanelSurface.height(td));
        RelayPlant.Unit firstRack = null;
        for (int r = 0; r < plan.racks; r++) {
            var rack = plant.install(RelayPlant.Kind.RACK, origin.north(3 + r * 3), front, 2, 3);
            if (firstRack == null) {
                firstRack = rack;
                plant.link(desk, rack, false);
            } else {
                plant.link(firstRack, rack, false);
            }
        }
        int rackIsland = plant.unitIslands.get(firstRack.id());
        assertEquals(rackIsland, plant.unitIslands.get(desk.id()));

        // Attach a second operator unit (simulating a 6502 interface cabinet) on the same island.
        var cabinetId = UUID.randomUUID();
        plant.attachControlSource(cabinetId, rackIsland, p.panelElements.keySet());
        for (var s : plan.list) plant.sim.insert(s, true);

        // Pick a maintained button (e.g. SINGLE_LOCK or YZSA or DSA).
        String latchKey =
                plan.portBindings().stream()
                        .filter(PortBindingDescriptor::maintained)
                        .findFirst()
                        .orElseThrow()
                        .elementKey();
        // Pick a transient button (e.g. X LA).
        String transientKey =
                p.panelElements.entrySet().stream()
                        .filter(e -> e.getValue().name().equals("X LA"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();

        // Latch via desk, press transient via desk.
        plant.setLatch(desk.id(), latchKey, true);
        plant.pressTransient(desk.id(), transientKey, 10, 6, true);
        assertTrue(Boolean.TRUE.equals(plant.latchedControls.get(latchKey)));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(latchKey, "按下")));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(transientKey, "按下")));

        // Remove TD5 desk: latch MUST stay ON; transient press owned by desk drops; cabinet still operates.
        plant.remove(desk);
        assertTrue(Boolean.TRUE.equals(plant.latchedControls.get(latchKey)));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(latchKey, "按下")));
        assertEquals(Value.OFF, plant.sim.inputs.get(new Page(transientKey, "按下")));

        assertFalse(plant.pressTransient(cabinetId, transientKey, 20, 6, true).isEmpty());
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(transientKey, "按下")));
        plant.prepare(26);
        assertEquals(Value.OFF, plant.sim.inputs.get(new Page(transientKey, "按下")));

        // Detach cabinet too (ALL operator units disconnected): rack dead-holds maintained latch!
        plant.detachControlSource(cabinetId);
        assertTrue(Boolean.TRUE.equals(plant.latchedControls.get(latchKey)));
        assertEquals(Value.ON, plant.sim.inputs.get(new Page(latchKey, "按下")));

        // Verify latch survives NBT reload even with zero desks/cabinets attached.
        var reloaded = RelayPlant.load(plant.save());
        assertTrue(Boolean.TRUE.equals(reloaded.latchedControls.get(latchKey)));
        assertEquals(Value.ON, reloaded.sim.inputs.get(new Page(latchKey, "按下")));

        // Verify pressCombo enforces seal confirmation on section SGA and drives overlapping ZRA+SGA pulse.
        var sgaBinding =
                plan.portBindings().stream()
                        .filter(b -> b.primaryPort() instanceof SectionPort && b.requiresSealConfirm())
                        .findFirst()
                        .orElseThrow();
        var zraBinding =
                plan.portBindings().stream()
                        .filter(b -> b.primaryPort() instanceof ZonePort z && z.role() == Role.ZRA)
                        .findFirst()
                        .orElseThrow();
        reloaded.attachControlSource(cabinetId, reloaded.unitIslands.get(
                reloaded.units.values().stream()
                        .filter(u -> u.kind() == RelayPlant.Kind.RACK)
                        .findFirst()
                        .orElseThrow()
                        .id()), p.panelElements.keySet());
        for (var s : plan.list) reloaded.sim.insert(s, true);

        assertFalse(
                reloaded.pressCombo(
                        cabinetId, zraBinding.elementKey(), sgaBinding.elementKey(), 50, 10, false));
        assertTrue(
                reloaded.pressCombo(
                        cabinetId, zraBinding.elementKey(), sgaBinding.elementKey(), 50, 10, true));
        assertEquals(Value.ON, reloaded.sim.inputs.get(new Page(zraBinding.elementKey(), "按下")));
        assertEquals(Value.ON, reloaded.sim.inputs.get(new Page(sgaBinding.elementKey(), "按下")));
        reloaded.tick(55);
        assertEquals(Value.ON, reloaded.sim.inputs.get(new Page(zraBinding.elementKey(), "按下")));
        assertEquals(Value.ON, reloaded.sim.inputs.get(new Page(sgaBinding.elementKey(), "按下")));
        // Verify F/@ZRJ energized during the overlapping pulse.
        var fOwner =
                plan.coils.keySet().stream()
                        .filter(k -> plan.code(k.owner()).equals("F") && k.member().equals("@ZRJ"))
                        .map(Page::owner)
                        .findFirst()
                        .orElse(null);
        if (fOwner != null) {
            var zrjSocket = plan.sockets.get(new Page(fOwner, "@ZRJ"));
            if (zrjSocket != null && !zrjSocket.isEmpty()) {
                assertTrue(reloaded.sim.up.get(zrjSocket.getFirst().index()));
            }
        }
        reloaded.prepare(60);
        assertEquals(Value.OFF, reloaded.sim.inputs.get(new Page(zraBinding.elementKey(), "按下")));
        assertEquals(Value.OFF, reloaded.sim.inputs.get(new Page(sgaBinding.elementKey(), "按下")));
    }
}
