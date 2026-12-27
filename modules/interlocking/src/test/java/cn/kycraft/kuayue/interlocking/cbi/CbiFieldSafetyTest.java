package cn.kycraft.kuayue.interlocking.cbi;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.*;
import cn.kycraft.kuayue.interlocking.design.FieldControl;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.turnout.LogicalTurnout;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class CbiFieldSafetyTest {
    private static final String DIMENSION = "minecraft:overworld";

    private static CbiPlan plan(String direction) {
        var t = CbiInterlockingTable.empty(List.of(), Set.of("A"));
        for (String id : List.of("X", "S"))
            t.addSignal(new SignalEntry("A", id, id, SignalKind.EXIT,
                    List.of("L", "H", "U", "B"), false, null, ""));
        t.addPoint(new PointEntry("A", "P", "3", Set.of("P"), false, Set.of("3G")));
        t.addSection(new SectionEntry("A", "3G", "3G", List.of("3G")));
        t.addRoute(new RouteEntry("r", "A", "进路", true,
                new SignalPort("A", "X", Role.LA), new SignalPort("A", "S", Role.LA), "S",
                List.of(), List.of("3G"), Map.of("P", false), Map.of(), Map.of(), Set.of(),
                List.of(), "U", "", "U", direction));
        return CbiPlan.compile("试验站", DIMENSION, Set.of("A"), t, CbiConditionHooks.EMPTY);
    }

    private static void connect(CbiPlant p, Map<String, Object> resolved, FieldControl network) {
        var next = p.field.proposal(p.plan, resolved);
        network.connect(List.of(next));
        p.setFieldConnected(true);
    }

    @Test
    void disconnectedCopiesCanBeWiredToSameCircuitBeforeAndAfterReload() {
        var plan = plan("下行");
        var first = BlockPos.ZERO;
        var second = first.east(8);
        var world = new CbiWorld();
        var network = new FieldControl();
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var plant = world.install(first, DIMENSION, plan, network,
                f -> f.proposal(plan, Map.of("3G", segment)));
        var copy = world.install(second, DIMENSION, plan, network, null);
        assertFalse(copy.hostOnline());
        assertFalse(copy.commissioned);
        assertTrue(plant.commissioned);
        copy = world.install(second, DIMENSION, plan, network, f -> f.proposal(plan, Map.of("3G", segment)));
        copy.setFieldConnected(true);
        assertTrue(copy.hostOnline());
        assertEquals("3G", copy.field.control.duplicate().orElseThrow());

        var loaded = CbiWorld.load(world.save(new CompoundTag(), null), null);
        var incumbent = loaded.plantAt(first);
        assertEquals(plant.id, incumbent.id);
        assertTrue(incumbent.commissioned);
        assertFalse(incumbent.hostOnline());
        var other = loaded.plantAt(second);
        assertTrue(other.commissioned);
        var restored = new FieldControl();
        restored.reconcile(List.of(incumbent.field.proposal(plan, Map.of("3G", segment)),
                other.field.proposal(plan, Map.of("3G", segment))));
        assertEquals("3G", other.field.control.duplicate().orElseThrow());
        loaded.removeAt(first);
        var replacement = loaded.install(second, DIMENSION, plan, restored,
                f -> f.proposal(plan, Map.of("3G", segment)));
        segment.codes(Map.of("下行", "U"));
        incumbent.finishTick(1);
        assertEquals(Map.of("下行", "U"), segment.codes());
        assertTrue(replacement.field.control.canWrite("3G", segment));
    }

    @Test
    void duplicateWiringAllowsRealDrivesAndUnpluggingOneLeavesOthers() {
        var network = new FieldControl();
        var relay = new FieldControl.Connection(FieldControl.Kind.RELAY, UUID.randomUUID());
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var next = relay.propose(Map.of("A/3G", segment));
        next.drive("A/3G");
        network.connect(List.of(next));
        segment.codes(Map.of("上行", "L"));
        var cbi = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("下行"));
        connect(cbi, Map.of("3G", segment), network);
        assertTrue(cbi.hostOnline());
        assertEquals("3G", cbi.field.control.duplicate().orElseThrow());
        assertTrue(cbi.field.control.canWrite("3G", segment));
        segment.codes(Map.of("下行", "U"));
        relay.close();
        assertEquals(Map.of("下行", "U"), segment.codes());
        assertTrue(cbi.hostOnline());
        assertTrue(cbi.field.control.duplicate().isEmpty());
    }

    @Test
    void passiveSectionSamplesOccupancyWithoutWritingEvenOnDisconnectionOrRemoval() {
        var writer = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        var table = CbiInterlockingTable.empty(List.of(), Set.of("A"));
        table.addSection(new SectionEntry("A", "approach", "接近", List.of("approach")));
        var monitor = new CbiPlant(UUID.randomUUID(), DIMENSION,
                CbiPlan.compile("观察", DIMENSION, Set.of("A"), table, CbiConditionHooks.EMPTY));
        var network = new FieldControl();
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        connect(writer, Map.of("3G", segment), network);
        connect(monitor, Map.of("approach", segment), network);
        assertTrue(monitor.hostOnline());
        assertTrue(writer.hostOnline());
        segment.codes(Map.of("上行", "L"));
        monitor.prepare(0);
        monitor.finishTick(0);
        assertEquals(cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.OFF,
                monitor.telemetrySnapshot().section("approach").orElseThrow().occupied());
        monitor.setFieldConnected(false);
        monitor.prepare(1);
        monitor.finishTick(1);
        monitor.field.shutdown(monitor.engine);
        assertEquals(Map.of("上行", "L"), segment.codes());
    }

    @Test
    void lateAliasLeavesBothMachinesRunningAndDoesNotBlankUnrelatedLamps() {
        var network = new FieldControl();
        var a = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        var b = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("下行"));
        var first = new TrackCircuitSegment(UUID.randomUUID());
        var second = new TrackCircuitSegment(UUID.randomUUID());
        var lampA = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        var lampB = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        lampA.setId(UUID.randomUUID());
        lampB.setId(UUID.randomUUID());
        connect(a, Map.of("3G", first, "X", lampA), network);
        connect(b, Map.of("3G", second, "X", lampB), network);
        assertTrue(a.hostOnline() && b.hostOnline());
        lampA.levels(Map.of("L", 100));
        lampB.levels(Map.of("L", 100));
        first.codes(Map.of("上行", "L"));
        second.codes(Map.of("下行", "L"));
        // Only B moved. The previous circuit loses its last writer.
        network.reconcile(List.of(b.field.proposal(b.plan, Map.of("3G", first, "X", lampB))));
        assertTrue(a.hostOnline() && b.hostOnline());
        assertTrue(a.field.control.duplicate().isPresent());
        assertTrue(b.field.control.duplicate().isPresent());
        assertEquals(Map.of("上行", "L"), first.codes());
        assertTrue(second.codes().isEmpty());
        assertEquals(100, lampA.levels().get("L"));
        assertEquals(100, lampB.levels().get("L"));
        network.reconcile(List.of(b.field.proposal(b.plan, Map.of("3G", second, "X", lampB))));
        assertTrue(a.hostOnline() && b.hostOnline());
        assertTrue(a.field.control.canWrite("X", lampA));
        a.prepare(30);
        b.prepare(30);
        assertTrue(a.field.control.duplicate().isEmpty());
        assertTrue(b.field.control.duplicate().isEmpty());
    }

    // Supply a drive without creating a server graph. The real point motor, lamps and track
    // circuit run in their usual sample/compute/publish cycle with no echoed proof.
    @SuppressWarnings("unchecked")
    private static LogicalTurnout.Drive motor() throws ReflectiveOperationException {
        var turnout = new LogicalTurnout();
        turnout.id = UUID.randomUUID();
        turnout.site = new TrackNodeLocation(new Vec3(1, 64, 1)).in(Level.OVERWORLD);
        var ctor = LogicalTurnout.Drive.class.getDeclaredConstructor(
                LogicalTurnout.class, int.class, BlockPos.class);
        ctor.setAccessible(true);
        var drive = ctor.newInstance(turnout, 0, BlockPos.ZERO);
        var members = LogicalTurnout.class.getDeclaredField("members");
        members.setAccessible(true);
        ((Map<Integer, LogicalTurnout.Drive>) members.get(turnout)).put(0, drive);
        return drive;
    }

    @Test
    void abnormalTrackClosesSignalAndRecoveryCannotProvePassage() throws Exception {
        var plant = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var signal = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        var drive = motor();
        signal.id = UUID.randomUUID();
        connect(plant, Map.of("3G", segment, "X", signal, "P", drive), new FieldControl());
        for (int tick = 0; tick < 140; tick++) {
            if (tick == 80) {
                assertEquals(100, signal.levels().get("U"));
                assertEquals(Map.of("上行", "U"), segment.codes());
                segment.markAbnormal();
            }
            if (tick == 100) segment.onEarlyGlobalTick();
            drive.motor.tick();
            plant.prepare(tick);
            if (tick == 10) assertTrue(plant.engine.requestRoute("r").accepted());
            plant.finishTick(tick);
            if (tick >= 80 && tick < 100) {
                assertEquals(Value.ON, plant.engine.sectionOccupiedValue("3G"));
                var feedback = plant.telemetrySnapshot().section("3G").orElseThrow();
                assertEquals(Value.ON, feedback.occupied());
                assertEquals(Value.OFF, feedback.valid());
                assertTrue(segment.codes().isEmpty());
            }
            if (tick == 99) assertEquals(0, signal.levels().getOrDefault("U", 0));
        }
        assertEquals(Value.OFF, plant.engine.sectionOccupiedValue("3G"));
        assertTrue(plant.engine.isSectionLocked("3G"));
        assertTrue(drive.motor.locked());
    }

    @Test
    void physicalMotorLocksAfterTravelAndOnlySurveyedDirectionReceivesCode() throws Exception {
        for (var band : List.of("上行", "下行", "")) {
            var p = new CbiPlant(UUID.randomUUID(), DIMENSION, plan(band));
            var segment = new TrackCircuitSegment(UUID.randomUUID());
            var signal = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
            var drive = motor();
            signal.id = UUID.randomUUID();
            connect(p, Map.of("3G", segment, "X", signal, "P", drive), new FieldControl());
            assertTrue(p.hostOnline());
            for (int tick = 0; tick < 100; tick++) {
                drive.motor.tick();
                p.prepare(tick);
                if (tick == 10) assertTrue(p.engine.requestRoute("r").accepted());
                p.finishTick(tick);
            }
            assertTrue(p.engine.isPointSectionLocked("P"));
            assertTrue(drive.motor.locked());
            assertEquals(100, signal.levels().get("U"));
            assertEquals(band.isEmpty() ? Map.of() : Map.of(band, "U"), segment.codes());
            assertFalse(p.engine.cancelRoute("r", false).accepted(), "No approach circuit");
            assertTrue(p.engine.cancelRoute("r", true).accepted());
            for (int tick = 100; tick < 120 + CbiRuntimeEngine.TRAIN_APPROACH_RELEASE_TICKS; tick++) {
                drive.motor.tick();
                p.prepare(tick);
                p.finishTick(tick);
            }
            assertTrue(segment.codes().isEmpty());
            assertFalse(p.engine.isPointSectionLocked("P"));
            assertFalse(drive.motor.locked());
        }
    }

    @Test
    void stopDetectorBelongsToTheHeadEvenForAShuntingMove() {
        var t = CbiInterlockingTable.empty(List.of(), Set.of("A"));
        t.addSignal(new SignalEntry("A", "X", "X", SignalKind.EXIT,
                List.of("L", "H", "U", "B"), false, null, ""));
        t.addSignal(new SignalEntry("A", "D", "D", SignalKind.SHUNT, List.of("B", "A"), false, null, ""));
        t.addSection(new SectionEntry("A", "3G", "3G", List.of("3G")));
        t.addRoute(new RouteEntry("r", "A", "调车", false,
                new SignalPort("A", "X", Role.DA), new SignalPort("A", "D", Role.DA), "D",
                List.of(), List.of("3G"), Map.of(), Map.of(), Map.of(), Set.of(),
                List.of(), "B", "", "", ""));
        var plan = CbiPlan.compile("试验站", DIMENSION, Set.of("A"), t, CbiConditionHooks.EMPTY);
        var p = new CbiPlant(UUID.randomUUID(), DIMENSION, plan);
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var x = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        var d = new ConfiguredSignal(SignalConfiguration.Preset.SHUNT) {};
        x.id = UUID.randomUUID();
        d.id = UUID.randomUUID();
        connect(p, Map.of("3G", segment, "X", x, "D", d), new FieldControl());
        for (int tick = 0; tick < 60 + CbiRuntimeEngine.SHUNT_APPROACH_RELEASE_TICKS; tick++) {
            p.prepare(tick);
            if (tick == 10) assertTrue(p.engine.requestRoute("r").accepted());
            if (tick == 30) {
                assertEquals(100, x.levels().get("B"));
                assertTrue(p.engine.cancelRoute("r").accepted());
            }
            p.finishTick(tick);
        }
        assertEquals(100, x.levels().get("H"));
        assertEquals(100, d.levels().get("A"));
        assertFalse(p.engine.isSectionLocked("3G"));
    }

    @Test
    void handCrankAndHeadLossBothRequireANewStartButtonPress() throws Exception {
        var p = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var x = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        x.id = UUID.randomUUID();
        var drive = motor();
        var net = new FieldControl();
        Map<String, Object> devices = new HashMap<>(Map.of("3G", segment, "X", x, "P", drive));
        connect(p, devices, net);
        for (int t = 0; t < 215; t++) {
            if (t == 80) {
                assertEquals(Map.of("上行", "U"), segment.codes());
                drive.motor.crank(true);
            }
            if (t == 81) drive.motor.turnHandle(false);
            if (t >= 82 && t < 92) drive.motor.turnHandle(true);
            if (t == 92) drive.motor.crank(false);
            if (t == 135) {
                assertEquals(100, x.levels().get("U"));
                devices.remove("X");
                net.reconcile(List.of(p.field.proposal(p.plan, devices)));
            }
            if (t == 144) {
                devices.put("X", x);
                net.reconcile(List.of(p.field.proposal(p.plan, devices)));
            }
            drive.motor.tick();
            p.prepare(t);
            if (t == 10) assertTrue(p.engine.requestRoute("r").accepted());
            if (t == 110 || t == 190) {
                assertEquals(100, x.levels().get("H"));
                assertTrue(segment.codes().isEmpty());
                assertTrue(p.engine.pressPort(UUID.randomUUID(), new SignalPort("A", "X", Role.LA),
                        t, false).accepted());
            }
            p.finishTick(t);
            if (t == 80) assertTrue(p.engine.isSignalCommandedOpen("X"));
            if (t >= 81 && t < 110 || t >= 135 && t < 190) {
                assertFalse(p.engine.isSignalCommandedOpen("X"), "tick " + t);
                assertTrue(p.engine.isSectionLocked("3G"));
                assertTrue(drive.motor.locked());
                assertTrue(segment.codes().isEmpty());
            }
        }
        assertEquals(Map.of("上行", "U"), segment.codes());
    }

    @Test
    void staleOpenCommandCannotBrightenLampOnFirstUnsafeTick() throws Exception {
        var p = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var x = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        x.id = UUID.randomUUID();
        var drive = motor();
        connect(p, Map.of("3G", segment, "X", x, "P", drive), new FieldControl());
        for (int t = 0; t < 100; t++) {
            drive.motor.tick();
            boolean opening = x.levels().getOrDefault("U", 0) == 15;
            if (opening) segment.markAbnormal();
            p.prepare(t);
            if (t == 10) assertTrue(p.engine.requestRoute("r").accepted());
            p.finishTick(t);
            if (opening) {
                assertEquals(0, x.levels().get("U"));
                assertEquals("H", p.engine.signalAspectCommand("X"));
                assertTrue(segment.codes().isEmpty());
                return;
            }
        }
        fail("未进入点灯过程");
    }

    @Test
    void firstYellowFlashesAndOnlyADeliberateDarkHalfKeepsTheCode() {
        var table = CbiInterlockingTable.empty(List.of(), Set.of("A"));
        for (String id : List.of("X", "S"))
            table.addSignal(new SignalEntry("A", id, id, SignalKind.ENTRY,
                    List.of("U1", "L", "H", "U2", "B"), false, null, ""));
        table.addSection(new SectionEntry("A", "3G", "3G", List.of("3G")));
        table.addRoute(new RouteEntry("r", "A", "接车", true,
                new SignalPort("A", "X", Role.LA), new SignalPort("A", "S", Role.LA), "S",
                List.of(), List.of("3G"), Map.of(), Map.of(), Map.of(), Set.of(),
                List.of(), "UUS", "", "UU", "上行"));
        var plan = CbiPlan.compile("试验站", DIMENSION, Set.of("A"), table, CbiConditionHooks.EMPTY);
        var p = new CbiPlant(UUID.randomUUID(), DIMENSION, plan);
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var x = new ConfiguredSignal(SignalConfiguration.Preset.ENTRY) {};
        x.id = UUID.randomUUID();
        connect(p, Map.of("3G", segment, "X", x), new FieldControl());
        boolean bright = false, dark = false;
        for (int tick = 0; tick < 64; tick++) {
            p.prepare(tick);
            if (tick == 10) assertTrue(p.engine.requestRoute("r").accepted());
            p.finishTick(tick);
            if (tick < 25) continue;
            assertEquals(Set.of("UUS"), p.engine.telemetrySnapshot().signal("X").orElseThrow().aspects());
            assertEquals(Map.of("上行", "UU"), segment.codes());
            assertEquals(100, x.levels().get("U2"));
            bright |= x.levels().get("U1") == 100;
            dark |= x.levels().get("U1") == 0;
        }
        assertTrue(bright && dark);
        p.engine.setSignalFeedback("X", Set.of("U1", "U2"), Value.ON);
        assertTrue(p.engine.telemetrySnapshot().signal("X").orElseThrow().aspects().isEmpty(),
                "双黄稳亮不能证明黄闪黄");
        x.filaments.set("U1", cn.kycraft.kuayue.interlocking.signal.Filaments.Fault.BOTH);
        p.prepare(64);
        p.finishTick(64);
        assertEquals("H", p.engine.signalAspectCommand("X"));
        assertTrue(segment.codes().isEmpty());
        assertTrue(p.engine.isSectionLocked("3G"));
    }

    @Test
    void missingHeadCannotQueueAnOpeningForReconnection() throws Exception {
        var p = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var drive = motor();
        var net = new FieldControl();
        connect(p, Map.of("3G", segment, "P", drive), net);
        var x = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        x.id = UUID.randomUUID();
        for (int tick = 0; tick < 90; tick++) {
            if (tick == 20)
                net.reconcile(List.of(p.field.proposal(p.plan, Map.of("3G", segment, "P", drive, "X", x))));
            drive.motor.tick();
            p.prepare(tick);
            if (tick == 10) p.engine.requestRoute("r");
            p.finishTick(tick);
            assertTrue(p.engine.activeRoute("r").isEmpty());
            assertFalse(p.engine.isSignalCommandedOpen("X"));
            assertTrue(segment.codes().isEmpty());
        }
        assertEquals(100, x.levels().get("H"));
    }

    @Test
    void runningMotorFinishesOnItsOwnHoldCircuitAfterTrackRelayDrops() throws Exception {
        var plant = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        var drive = motor();
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var head = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        head.id = UUID.randomUUID();
        connect(plant, Map.of("3G", segment, "X", head, "P", drive), new FieldControl());
        for (int i = 0; i < 100; i++) {
            drive.motor.tick();
            if (i == 14) {
                assertTrue(drive.motor.motor());
                var contact = cn.kycraft.lattice.create.content.train.event.RailContactOwner.create(UUID.randomUUID());
                var occupy = TrackCircuitSegment.class.getDeclaredMethod("occupy", contact.getClass());
                occupy.setAccessible(true);
                occupy.invoke(segment, contact);
            }
            if (i == 65) segment.onEarlyGlobalTick();
            plant.prepare(i);
            if (i == 10) assertTrue(plant.engine.requestRoute("r").accepted());
            plant.finishTick(i);
            assertFalse(plant.engine.isSignalCommandedOpen("X"));
        }
        assertFalse(drive.motor.motor());
        assertTrue(drive.motor.reversing());
        assertTrue(plant.engine.pointFeedbackValue("P").provedAt(false));
        assertTrue(plant.engine.isSectionLocked("3G"));
        assertFalse(plant.engine.activeRoute("r").orElseThrow().enteredRoute);
    }

    @Test
    void humanReleaseUsesTheStartThroatAndOnlyDependentTrackChangesResetItsShortTimer() {
        var table = CbiInterlockingTable.empty(List.of(), Set.of("A"));
        for (var id : List.of("X", "S"))
            table.addSignal(new SignalEntry("A", id, id, SignalKind.EXIT,
                    List.of("L", "H", "U", "B"), false, null, ""));
        var devices = new HashMap<String, Object>();
        for (var id : List.of("T1", "T2", "approach", "extra")) {
            table.addSection(new SectionEntry("A", id, id, List.of(id)));
            devices.put(id, new TrackCircuitSegment(UUID.randomUUID()));
        }
        var west = new ZoneEntry("A", Set.of(), "西", "west", Set.of("X"), Set.of("T1"));
        var east = new ZoneEntry("A", Set.of(), "东", "east", Set.of("S"), Set.of("T2"));
        table.addZone(west).addZone(east);
        var start = new SignalPort("A", "X", Role.LA);
        table.addRoute(new RouteEntry("r", "A", "接车", true, start, new SignalPort("A", "S", Role.LA),
                "S", List.of(), List.of("T1"), Map.of(), Map.of(), Map.of(), Set.of(),
                List.of("approach"), "U", "", "U", "上行", true));
        var plan = CbiPlan.compile("测试站", DIMENSION, Set.of("A"), table, CbiConditionHooks.EMPTY);
        var network = new FieldControl();
        var plant = new CbiWorld().install(BlockPos.ZERO, DIMENSION, plan, network,
                f -> f.proposal(plan, devices));
        plant.setFieldConnected(true);
        var engine = plant.engine;
        engine.setAllSectionsClear();
        engine.setAllSignalsRedProved();
        assertTrue(engine.requestRoute("r").accepted());
        for (int i = 0; i < 10; i++) {
            engine.tick();
            engine.applyIdealFieldEcho();
        }
        engine.setSectionOccupied("approach", true);
        engine.tick();
        engine.applyIdealFieldEcho();
        var op = UUID.randomUUID();
        assertFalse(engine.pressComboPorts(op, east.port(Role.ZRA), start, 12, true).accepted());
        assertTrue(engine.pressComboPorts(op, west.port(Role.ZRA), start, 13, true).accepted());
        for (int i = 0; i < 72; i++) {
            engine.tick();
            engine.applyIdealFieldEcho();
        }
        var snapshot = engine.telemetrySnapshot();
        assertEquals(Value.ON, snapshot.zone(west.port(Role.ZRA)).orElseThrow().timer30s());
        assertEquals(Value.OFF, snapshot.zone(west.port(Role.ZRA)).orElseThrow().timer3m());
        assertEquals(Value.OFF, snapshot.zone(east.port(Role.ZRA)).orElseThrow().timer30s());
        var route = engine.activeRoute("r").orElseThrow();
        int remaining = route.releaseTimerTicks;
        assertTrue(remaining > 0 && remaining < 600);
        devices.put("extra", new TrackCircuitSegment(UUID.randomUUID()));
        network.reconcile(List.of(plant.field.proposal(plan, devices)));
        assertEquals(remaining, route.releaseTimerTicks);
        devices.put("T1", new TrackCircuitSegment(UUID.randomUUID()));
        network.reconcile(List.of(plant.field.proposal(plan, devices)));
        assertEquals(600, route.releaseTimerTicks);
    }

    @Test
    void repeaterUsesTheLiveFilamentContactAndLosesProofWhenItsWriterGoesAway() {
        var table = CbiInterlockingTable.empty(List.of(), Set.of("A"));
        table.addSignal(new SignalEntry("A", "repeat", "复示", SignalKind.EXIT,
                List.of("L", "H", "U", "B"), false, null, "", true));
        var monitor = new CbiPlant(UUID.randomUUID(), DIMENSION,
                CbiPlan.compile("复示站", DIMENSION, Set.of("A"), table, CbiConditionHooks.EMPTY));
        var signal = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
        signal.id = UUID.randomUUID();
        var network = new FieldControl();
        var writer = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("上行"));
        connect(writer, Map.of("X", signal), network);
        connect(monitor, Map.of("repeat", signal), network);
        assertTrue(monitor.field.duplicate().isEmpty());
        for (int t = 0; t < 8; t++) {
            writer.prepare(t);
            writer.finishTick(t);
            monitor.prepare(t);
            monitor.finishTick(t);
        }
        assertTrue(monitor.engine.signalFeedbackValue("repeat").hasRedOrBlueProof());
        assertFalse(monitor.field.control.canWrite("repeat", signal));
        writer.field.shutdown(writer.engine);
        signal.levels(Map.of("H", 100));
        monitor.prepare(9);
        monitor.finishTick(9);
        assertEquals(Value.UNKNOWN, monitor.engine.signalFeedbackValue("repeat").valid());
        assertEquals(100, signal.levels().get("H"));
    }

    @Test
    void incompatibleInstallationSurvivesTwoSavesUntilRemovedOrReplaced() {
        var world = new CbiWorld();
        var first = BlockPos.ZERO;
        var second = first.east();
        var network = new FieldControl();
        var plan = plan("下行");
        var old = world.install(first, DIMENSION, plan, network, null);
        var good = world.install(second, DIMENSION, plan, network, null);
        var disk = world.save(new CompoundTag(), null);
        var record = disk.getList("Plants", 10).getCompound(0);
        record.getCompound("Plan").putInt("SchemaVersion", CbiPlanCodec.VERSION - 1);
        var original = record.copy();
        for (int i = 0; i < 2; i++) {
            world = CbiWorld.load(disk, null);
            assertNull(world.plantAt(first));
            assertTrue(world.loadFailure(first).orElseThrow().contains("版本"));
            assertEquals(good.id, world.plantAt(second).id);
            disk = world.save(new CompoundTag(), null);
            assertTrue(disk.getList("Plants", 10).contains(original));
            assertEquals(2, disk.getList("Blocks", 10).size());
        }
        var removed = CbiWorld.load(disk, null);
        removed.removeAt(first);
        assertTrue(removed.isDirty());
        assertEquals(1, removed.save(new CompoundTag(), null).getList("Plants", 10).size());
        var replacement = world.install(first, DIMENSION, plan, network, null);
        assertNotEquals(old.id, replacement.id);
        disk = world.save(new CompoundTag(), null);
        assertEquals(2, disk.getList("Plants", 10).size());
        assertFalse(disk.getList("Plants", 10).contains(original));
        assertEquals(replacement.id, CbiWorld.load(disk, null).plantAt(first).id);
    }
}
