package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind.SIGNAL;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.interlocking.survey.ThreeStationSurvey;
import java.util.*;
import org.junit.jupiter.api.Test;

class LkjJointSettingsTest {
    static LkjData.Project toggle(LkjData.Project p, UUID routeId, String number, boolean enabled) {
        var route = p.route(routeId).orElseThrow();
        var signal = route.signals().stream().filter(s -> number.equals(s.number())).findFirst().orElseThrow();
        int index = route.signals().indexOf(signal);
        var row = LkjProjectEdits.rows(p, routeId).stream()
                .filter(r -> r.kind() == SIGNAL && r.index() == index).findFirst().orElseThrow();
        var fields = LkjRecordSchema.displayFields(SIGNAL, row.values());
        fields.put("automatic", Boolean.toString(enabled));
        return LkjProjectEdits.edit(p, routeId, SIGNAL, index, fields);
    }

    @Test
    void signalSwitchBelongsToTheChosenRouteIncludingEntryAndExit() throws Exception {
        var p = ThreeStationSurvey.project();
        var journey = p.journeys().getFirst();
        var down = journey.downRouteId();
        for (String name : List.of("X乙", "X1乙", "T乙")) {
            p = toggle(p, down, name, true);
            p = toggle(p, down, name, true);
        }
        var project = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(p));
        var data = LkjDataCodec.load(LkjDataCodec.compile(project)).data();
        var route = data.route(down).orElseThrow();
        assertEquals(3, route.corrections().size());
        assertTrue(data.routes().stream().filter(r -> !r.id().equals(down)).allMatch(r -> r.corrections().isEmpty()));
        var entry = route.signals().stream().filter(s -> s.number().equals("X乙")).findFirst().orElseThrow();
        assertTrue(data.route(journey.upRouteId()).orElseThrow().signals().stream()
                .anyMatch(s -> s.equipment().equals(entry.equipment())));
        for (var point : route.corrections()) {
            var signal = route.signals().stream().filter(s -> s.id().equals(point.signalId())).findFirst().orElseThrow();
            assertTrue(point.automatic());
            assertEquals(signal.at(), point.at());
            assertEquals(signal.direction(), point.direction());
        }
        var disabled = toggle(project, down, "X乙", false);
        var updated = disabled.route(down).orElseThrow().corrections();
        assertEquals(2, updated.stream().filter(LkjData.Correction::automatic).count());
        assertFalse(updated.stream().filter(c -> c.signalId().equals(entry.id())).findFirst().orElseThrow().automatic());
    }

    @Test
    void theSameEntryOnlyCorrectsOnTheEnabledApproachAndDirection() throws Exception {
        var p = ThreeStationSurvey.project();
        var main = p.journeys().getFirst().downRouteId();
        var project = toggle(p, main, "X乙", true);
        var data = LkjDataCodec.load(LkjDataCodec.compile(project)).data();
        var entry = data.route(main).orElseThrow().signals().stream()
                .filter(s -> s.number().equals("X乙")).findFirst().orElseThrow();
        for (var direction : LkjData.LineDirection.values()) {
            var down = direction == LkjData.LineDirection.DOWN;
            int station = p.stations().stream().filter(s -> s.name().equals(down ? "甲" : "丙"))
                    .findFirst().orElseThrow().number();
            var runtime = new LkjRuntime(data);
            assertTrue(runtime.configure(1, station, 20, direction).accepted());
            assertTrue(runtime.start(0, 20).accepted());
            var route = data.route(runtime.initialRoute()).orElseThrow();
            var signal = route.signals().stream().filter(s -> s.equipment().equals(entry.equipment()))
                    .findFirst().orElseThrow();
            double at = runtime.pieces().getFirst().axis(signal.at());
            long tick = 0;
            while (runtime.position() < at - 10) runtime.speed(++tick, 20);
            assertEquals(at - 10, runtime.position());
            assertFalse(runtime.joint(UUID.randomUUID(), tick, -1).accepted());
            assertEquals(down, runtime.joint(UUID.randomUUID(), tick, 1).accepted());
            assertEquals(down ? at : at - 10, runtime.position());
        }
    }

    @Test
    void maintenanceWindowsPersistPerHostAndApplyImmediately() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var fields = new ArrayList<>(LkjPerformance.defaults());
        fields.set(LkjPerformance.JOINT_WINDOW, "19");
        fields.set(LkjPerformance.MANUAL_WINDOW, "20");
        rig.host.memory().runtime = LkjRuntimeTest.runtime(480, 500, false);
        assertTrue(rig.host.maintain(rig.a, fields).accepted());
        assertTrue(rig.host.start(rig.a).accepted());
        var rt = rig.host.runtime();
        assertFalse(rt.joint(UUID.randomUUID(), rig.tick, 1).accepted());
        assertTrue(rig.host.requestCorrection(rig.a, 1).accepted());
        assertEquals(500, rt.position());
        var loaded = new LkjMonitorHost(rig.host.id(), rig.host.save());
        assertEquals("19", loaded.maintenanceFields().get(LkjPerformance.JOINT_WINDOW));
        assertEquals("20", loaded.maintenanceFields().get(LkjPerformance.MANUAL_WINDOW));
        fields.set(LkjPerformance.JOINT_WINDOW, "-1");
        assertFalse(rig.host.maintain(rig.a, fields).accepted());
        assertEquals("19", rig.host.maintenanceFields().get(LkjPerformance.JOINT_WINDOW));
        var other = new LkjHostEventTest.Rig();
        assertTrue(other.host.memory().maintenance.get(LkjPerformance.JOINT_WINDOW).isEmpty());
        rig.cycle(1);
        assertFalse(rig.host.maintain(rig.a, LkjPerformance.defaults()).accepted());
    }
}
