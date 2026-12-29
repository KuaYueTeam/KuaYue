package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class ShuntSignalTest {
    private static Gate signal(Rail rail, int at, SignalKind kind, String name) {
        var preset =
                kind == SignalKind.SHUNT
                        ? SignalConfiguration.Preset.SHUNT
                        : kind == SignalKind.ENTRY
                                ? SignalConfiguration.Preset.ENTRY
                                : SignalConfiguration.Preset.EXIT;
        return new Gate(
                rail.point(at), true, kind, UUID.randomUUID(), name, preset.configuration());
    }

    @Test
    void shuntSignalDoesNotSplitAReceivingRouteOrInsulatedSection() {
        var d = new SurveyDocument();
        d.dimension = "minecraft:overworld";
        d.id = UUID.randomUUID();
        d.station = UUID.randomUUID();
        var r = new Rail("r", "west", "east", 0, 100, List.of(Vec3.ZERO, new Vec3(100, 0, 0)));
        d.map =
                new SurveyRails(
                        List.of(r),
                        List.of(
                                signal(r, 0, SignalKind.ENTRY, "X"),
                                signal(r, 40, SignalKind.SHUNT, "D1"),
                                signal(r, 90, SignalKind.EXIT, "XI")),
                        Set.of());
        var saved = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(d));
        var p = new InterlockingProject(List.of(saved), new InterlockingProject.Edits());
        var plan = p.plan;
        assertEquals(1, plan.of(InterlockingPlan.Kind.TRACK).size());
        var paths = new TreeMap<String, Double>();
        for (var w : plan.ways.values())
            paths.put(
                    plan.signals.get(w.from()).number() + "→" + plan.signals.get(w.to()).number(),
                    w.length());
        assertEquals(Map.of("X→XI", 90.0, "D1→XI", 50.0), paths);
        String id =
                plan.signals.entrySet().stream()
                        .filter(e -> e.getValue().kind() == SignalKind.SHUNT)
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        assertEquals("调车-D1", p.name(id));
        assertEquals(List.of("B", "A"), p.lamps(id));
        assertEquals("A", p.schema(id).stopLamp().orElseThrow());
        var trial = new DesignTrial(p);
        assertEquals(LogicGraph.Value.ON, trial.get(id, "A"));
        assertEquals(LogicGraph.Value.OFF, trial.get(id, "B"));
        assertTrue(p.validLamp(id, "BS"));
        assertFalse(p.validLamp(id, "U"));
    }

    @Test
    void standaloneShuntIsNotALkjTrainSignal() {
        var papers = LkjSurveyImportTest.papers();
        var doc = papers.getFirst();
        var source = doc.map;
        var gates = new ArrayList<>(source.gates);
        gates.add(signal(source.rails.getFirst(), 32, SignalKind.SHUNT, "D1"));
        doc.map = new SurveyRails(source.rails, gates, source.insulators, source.turns);
        var compiled = LkjSurveyImportTest.append(LkjData.Project.empty("试验"), papers);
        var all = compiled.routes().stream().flatMap(r -> r.signals().stream()).toList();
        assertFalse(all.isEmpty());
        assertTrue(all.stream().anyMatch(s -> s.sourceSignalId().equals(gates.getFirst().id())));
        assertFalse(all.stream().anyMatch(s -> s.sourceSignalId().equals(gates.getLast().id())));
    }
}
