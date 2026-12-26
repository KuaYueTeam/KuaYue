package cn.kycraft.kuayue.interlocking.cbi;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.Station64DTest.station;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.line.InterstationTerminal;
import cn.kycraft.kuayue.interlocking.survey.CorridorFixtures;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.*;

class CbiAutomaticBlockTest {
    private static String signal(InterlockingProject project, String name) {
        return project.plan.signals.entrySet().stream()
                .filter(e -> name.equals(e.getValue().number())).findFirst().orElseThrow().getKey();
    }

    private static final class Station {
        final CbiPlant plant;
        final ConfiguredSignal head;
        final TrackCircuitSegment first;
        final CbiInterlockingTable.RouteEntry route;
        final String exit, gate;

        Station(SurveyDocument sheet, String exitName, String gateName, FieldControl network) {
            var raw = station(sheet, gateName, Use.BOTH, BlockEquipment.AUTO_FOUR, false, BlockMode.AUTOMATIC);
            var plan = CbiPlanCodec.decodeTag(CbiPlanCodec.encodeTag(CbiPlan.compile(raw, gateName)));
            var devices = new HashMap<String, Object>();
            for (var sec : plan.table().sections().keySet())
                devices.put(sec, new TrackCircuitSegment(UUID.randomUUID()));
            for (var sig : plan.table().signals().keySet()) {
                var lamp = new ConfiguredSignal(SignalConfiguration.Preset.EXIT_SHUNT) {};
                lamp.id = UUID.randomUUID();
                var config = raw.plan.signals.get(sig).configuration();
                if (config != null) lamp.configuration(config);
                devices.put(sig, lamp);
            }
            for (var row : plan.table().blockGates().values()) {
                var terminal = new InterstationTerminal();
                terminal.setId(row.terminalId());
                devices.put(terminal.id.toString(), terminal);
            }
            exit = signal(raw, exitName);
            gate = signal(raw, gateName);
            route = plan.table().routes().values().stream().filter(r ->
                    r.startPort().signalId().equals(exit) && gate.equals(r.blockGateId())).findFirst().orElseThrow();
            plant = new CbiWorld().install(BlockPos.ZERO, plan.dimension(), plan,
                    network, f -> f.proposal(plan, devices));
            plant.setFieldConnected(true);
            head = (ConfiguredSignal) devices.get(exit);
            first = (TrackCircuitSegment) devices.get(route.sections().getFirst());
        }

        void prepare(int tick, boolean depart) {
            plant.prepare(tick);
            for (String id : plant.plan.table().points().keySet()) {
                var normal = route.points().getOrDefault(id, route.flankPoints().getOrDefault(id, true));
                plant.engine.setPointFeedback(id, normal ? PointPosition.NORMAL : PointPosition.REVERSE,
                        ON, LogicGraph.Value.of(plant.engine.isPointRouteLockRequested(id)));
            }
            if (depart && tick == 10) assertTrue(plant.engine.requestRoute(route.id()).accepted());
        }

        void stopped() {
            assertEquals("H", plant.engine.signalAspectCommand(exit));
            assertEquals(100, head.levels().get("H"));
            assertTrue(first.codes().isEmpty());
            assertTrue(plant.engine.isSectionLocked(route.sections().getFirst()));
        }
    }

    @Test
    void bothCbiAndMixedStationsUseTheSamePhysicalDirectionAndDepartureContacts() throws Exception {
        var docs = CorridorFixtures.corridorSheets(false, 0);
        var packs = Station6502Test.standardPacks();
        var interval = Station6502.generate(new InterlockingProject(List.of(docs.getLast()),
                new InterlockingProject.Edits()), packs).project();
        var relay = Station6502.generate(station(docs.get(1), "XB", Use.BOTH,
                BlockEquipment.AUTO_FOUR, false, BlockMode.AUTOMATIC), packs).project();
        for (var mode : List.of("opposed", "clear", "missing", "mixed", "mixed-opposed", "duplicate")) {
            var network = new FieldControl();
            var a = new Station(docs.getFirst(), "S1A", "SFA", network);
            var b = new Station(docs.get(1), "X1B", "XB", network);
            var mixed = mode.startsWith("mixed");
            var other = new DesignTrial(relay);
            var line = new DesignTrial(interval);
            var exchange = new RelayExchange();
            exchange.register(a.plant);
            exchange.register(mixed ? other : b.plant);
            if (!mode.equals("missing")) exchange.register(line);
            if (mode.equals("duplicate")) exchange.register(new DesignTrial(interval));
            for (int tick = 0; tick < 73; tick++) {
                a.prepare(tick, true);
                if (!mixed) b.prepare(tick, mode.equals("opposed"));
                if (mode.equals("mixed-opposed") && tick >= 10 && tick < 14) {
                    String name = (tick < 12 ? "X1B" : "XB") + " LA";
                    var button = relay.panelElements.entrySet().stream()
                            .filter(e -> e.getValue().name().equals(name)).findFirst().orElseThrow();
                    other.set(button.getKey(), "按下", tick % 2 == 0 ? ON : OFF);
                }
                if (tick == 45) {
                    if (mode.equals("clear") || mode.equals("mixed")) {
                        assertEquals(100, a.head.levels().get("U"), mode);
                        assertEquals(Map.of("下行", "U"), a.first.codes(), mode);
                    }
                    if (mode.equals("opposed")) b.stopped();
                    if (!mixed && !mode.equals("clear")) a.stopped();
                    for (String track : interval.plan.of(Kind.TRACK)) line.occupation(track, ON);
                }
                exchange.transfer();
                a.plant.finishTick(tick);
                assertEquals(LogicGraph.Value.of(tick >= 10 && tick < 70),
                        a.plant.engine.lineOutput(a.gate, ChannelKey.Port.FAJ), "FAJ at " + tick);
                if (mixed) other.stepJoint();
                else b.plant.finishTick(tick);
                line.stepJoint();
                if (mixed && a.plant.engine.isSignalCommandedOpen(a.exit))
                    assertNotEquals(ON, other.get(signal(relay, "X1B"), "开放"));
                if (tick >= 45) {
                    assertFalse(a.plant.engine.isSignalCommandedOpen(a.exit));
                    assertTrue(a.first.codes().isEmpty());
                }
            }
            a.stopped();
        }
    }
}
