package cn.kycraft.kuayue.interlocking.cbi;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.*;
import cn.kycraft.kuayue.interlocking.design.FieldControl;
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
    void disconnectedCopiesAndRejectedNewcomersHaveNoAuthorityAfterReload() {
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
        assertThrows(IllegalStateException.class, () -> world.install(second, DIMENSION, plan,
                network, f -> f.proposal(plan, Map.of("3G", segment))));
        assertSame(copy, world.plantAt(second));
        connect(copy, Map.of("3G", segment), network);
        assertFalse(copy.hostOnline());
        assertEquals("3G", copy.field.conflict().orElseThrow());

        var loaded = CbiWorld.load(world.save(new CompoundTag(), null), null);
        var incumbent = loaded.plantAt(first);
        assertEquals(plant.id, incumbent.id);
        assertTrue(incumbent.commissioned);
        assertFalse(incumbent.hostOnline());
        assertFalse(loaded.plantAt(second).commissioned);
        assertEquals("3G", loaded.plantAt(second).field.conflict().orElseThrow());
        var restored = new FieldControl();
        var next = incumbent.field.proposal(plan, Map.of("3G", segment));
        restored.reconcile(List.of(next));
        assertThrows(IllegalStateException.class, () -> loaded.install(second, DIMENSION, plan,
                restored, f -> f.proposal(plan, Map.of("3G", segment))));
        loaded.removeAt(first);
        var replacement = loaded.install(second, DIMENSION, plan, restored,
                f -> f.proposal(plan, Map.of("3G", segment)));
        segment.codes(Map.of("下行", "U"));
        incumbent.finishTick(1);
        assertEquals(Map.of("下行", "U"), segment.codes());
        assertTrue(replacement.field.control.canWrite("3G", segment));
    }

    @Test
    void reidentifiedCircuitCannotStealOrBlankAnotherMachinesOutput() {
        var network = new FieldControl();
        var relay = new FieldControl.Connection(FieldControl.Kind.RELAY, UUID.randomUUID());
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        var next = relay.propose(Map.of("A/3G", segment));
        next.drive("A/3G");
        network.connect(List.of(next));
        segment.codes(Map.of("上行", "L"));
        var cbi = new CbiPlant(UUID.randomUUID(), DIMENSION, plan("下行"));
        connect(cbi, Map.of("3G", segment), network);
        assertFalse(cbi.hostOnline());
        assertEquals("3G", cbi.field.conflict().orElseThrow());
        assertTrue(cbi.collectExternalWrites().isEmpty());
        cbi.prepare(0);
        cbi.finishTick(0);
        assertEquals(Map.of("上行", "L"), segment.codes());
        relay.close();
        assertTrue(segment.codes().isEmpty());
        assertFalse(cbi.hostOnline());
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
    void lateAliasShutsOffBothWholeMachinesAndDoesNotReplayTheirOldCommands() {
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
        // Only B's mapping changed. The unchanged A must also be inhibited before the next tick.
        network.reconcile(List.of(b.field.proposal(b.plan, Map.of("3G", first, "X", lampB))));
        assertFalse(a.hostOnline());
        assertFalse(b.hostOnline());
        assertTrue(first.codes().isEmpty() && second.codes().isEmpty());
        assertTrue(lampA.levels().isEmpty() && lampB.levels().isEmpty());
        network.reconcile(List.of(b.field.proposal(b.plan, Map.of("3G", second, "X", lampB))));
        assertTrue(a.hostOnline() && b.hostOnline());
        assertTrue(a.field.control.canWrite("X", lampA));
        a.prepare(30);
        b.prepare(30);
        assertEquals(0, lampA.levels().getOrDefault("L", 0));
        assertEquals(0, lampB.levels().getOrDefault("L", 0));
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
            assertTrue(p.engine.cancelRoute("r", false).accepted());
            for (int tick = 100; tick < 120; tick++) {
                drive.motor.tick();
                p.prepare(tick);
                p.finishTick(tick);
            }
            assertTrue(segment.codes().isEmpty());
            assertFalse(p.engine.isPointSectionLocked("P"));
            assertFalse(drive.motor.locked());
        }
    }
}
