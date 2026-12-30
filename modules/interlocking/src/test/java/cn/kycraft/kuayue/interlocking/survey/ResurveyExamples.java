package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Preset;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;
import net.minecraft.world.phys.Vec3;

/** Edits to the same Qinghe survey, with the original station and sheet identities. */
public final class ResurveyExamples {
    private ResurveyExamples() {}

    public static SurveyDocument base() throws Exception {
        var doc = Phase1MultiAreaTest.qinghe("清河", 0, "");
        var sheet = new StationSheet(doc);
        for (var stock : doc.stocks) {
            sheet.removeTrack(stock.point, stock.name);
            sheet.annotate(StationSheet.Mark.TRACK, stock.point, stock.name, doc.map.tangent(stock.point), false);
        }
        return sheet.document.freeze();
    }

    public enum Edit { REORDER, REMARK, DIVIDE, SHORTEN, BREAK, MAIN_JOINT, SHUNT, SWAP_TERMINALS, REPLACE_EXIT, CROSSOVER_JOINT }

    public static SurveyDocument edit(SurveyDocument source, Edit edit) {
        var doc = source.copyForRevision();
        var m = doc.map;
        var gates = new ArrayList<>(m.gates);
        var joints = new ArrayList<>(m.insulators);
        var rails = new ArrayList<>(m.rails);
        var side = rails.stream().filter(r -> r.edge().equals("sw_se")).findFirst().orElseThrow();
        switch (edit) {
            case REORDER -> {
                Collections.rotate(rails, 5);
                Collections.rotate(gates, 2);
                Collections.rotate(joints, 3);
            }
            case CROSSOVER_JOINT -> joints.add(new Insulator(rails.stream().filter(r -> r.edge().equals("13_11"))
                    .findFirst().orElseThrow().point(80), UUID.randomUUID()));
            case MAIN_JOINT -> joints.add(new Insulator(rails.get(1).point(40), UUID.randomUUID()));
            case SHUNT -> gates.add(new Gate(rails.get(7).point(60), true, SignalKind.SHUNT,
                    UUID.randomUUID(), "D1", Preset.SHUNT.configuration()));
            case BREAK, DIVIDE -> {
                var left = side.point(201);
                joints.add(new Insulator(left, UUID.randomUUID()));
                if (edit == Edit.DIVIDE) {
                    var right = side.point(211);
                    joints.add(new Insulator(right, UUID.randomUUID()));
                    gates.add(new Gate(left, true, SignalKind.EXIT, UUID.randomUUID(), "X31", Preset.EXIT.configuration()));
                    gates.add(new Gate(right, false, SignalKind.EXIT, UUID.randomUUID(), "S32", Preset.EXIT.configuration()));
                }
            }
            case SHORTEN -> {
                var end = side.point(270);
                gates.replaceAll(g -> g.number().equals("X3")
                        ? new Gate(end, g.forward(), g.kind(), g.id(), g.number(), g.configuration()) : g);
                joints.replaceAll(j -> j.point().edge().equals(side.edge()) && j.point().at() > 300
                        ? new Insulator(end, j.id()) : j);
            }
            case REPLACE_EXIT -> gates.replaceAll(g -> g.number().equals("X3")
                    ? new Gate(g.point(), g.forward(), g.kind(), UUID.randomUUID(), g.number(), g.configuration()) : g);
            case SWAP_TERMINALS -> {
                var a = gates.stream().filter(g -> g.number().equals("X")).findFirst().orElseThrow();
                var b = gates.stream().filter(g -> g.number().equals("XF")).findFirst().orElseThrow();
                gates.set(gates.indexOf(a), exchange(a, b.terminal().id()));
                gates.set(gates.indexOf(b), exchange(b, a.terminal().id()));
            }
            case REMARK -> {}
        }
        var map = new SurveyRails(rails, gates, joints, m.turns, m.forks, m.divisions, m.axleCounters);
        if (edit == Edit.REORDER) {
            doc.map = map;
            return doc.freeze();
        }
        var sheet = new StationSheet(SurveyCapture.refresh(doc, map));
        if (edit == Edit.REMARK) {
            sheet.removeTrack(side.point(230), "3");
            sheet.annotate(StationSheet.Mark.TRACK, side.point(230), "3", m.tangent(side.point(230)), false);
        } else if (edit == Edit.DIVIDE) {
            sheet.annotate(StationSheet.Mark.TRACK, side.point(116), "31", m.tangent(side.point(116)), false);
        }
        return sheet.document.freeze();
    }

    private static Gate exchange(Gate gate, UUID id) {
        var t = gate.terminal();
        return new Gate(gate.point(), gate.forward(), gate.kind(), gate.id(), gate.number(), gate.configuration(),
                new Terminal(id, gate.id(), t.head(), t.intoPositive(), t.directionName()));
    }

    public static SurveyDocument fork(SurveyDocument source, boolean third, boolean left) {
        var doc = source.copyForRevision();
        var m = doc.map;
        var rails = new ArrayList<>(m.rails);
        var turns = new LinkedHashSet<>(m.turns);
        var exits = new ArrayList<>(List.of("19_nw", "19_6"));
        if (third) {
            var start = new Vec3(380, 65, -38);
            var end = left ? new Vec3(458, 65, -205) : new Vec3(483, 65, 2);
            rails.add(new Rail("19_new", "19", "new", 0, start.distanceTo(end), List.of(start, end)));
            turns.add("11_19+>19_new+");
            turns.add("19_new->11_19-");
            exits.add(left ? 0 : 2, "19_new");
        }
        var forks = new LinkedHashMap<>(m.forks);
        forks.put("19", new MeasuredFork("19", exits, exits.indexOf("19_6"), third ? 3 : 1));
        doc.map = new SurveyRails(rails, m.gates, m.insulators, turns, forks, m.divisions, m.axleCounters);
        return doc.freeze();
    }
}
