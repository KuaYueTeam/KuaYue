package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class MeasuredForkTest {
    private static SurveyDocument draw(int mask) {
        return draw(mask, 2, -16, -8, 0, 8, 16);
    }

    private static SurveyDocument draw(int mask, int normal, int... offsets) {
        var d = new SurveyDocument();
        d.dimension = "minecraft:overworld";
        d.id = new UUID(3, 4);
        d.station = d.id;
        var rails = new ArrayList<Rail>();
        var turns = new HashSet<String>();
        var gates = new ArrayList<Gate>();
        var exits =
                List.of("left", "inner", "straight", "right", "outside").subList(0, offsets.length);
        rails.add(new Rail("in", "a", "frog", 0, 60, List.of(new Vec3(-60, 0, 0), Vec3.ZERO)));
        gates.add(new Gate(new Point("in", 21, new Vec3(-39, 0, 0)), true, SignalKind.ENTRY));
        for (int k = 0; k < offsets.length; k++) {
            String edge = exits.get(k);
            var r =
                    new Rail(
                            edge,
                            "frog",
                            "z" + k,
                            0,
                            40,
                            List.of(Vec3.ZERO, new Vec3(40, 0, offsets[k])));
            rails.add(r);
            turns.add("in+>" + edge + "+");
            turns.add(edge + "->in-");
            gates.add(new Gate(r.point(35), true, SignalKind.EXIT));
        }
        var fork = new MeasuredFork("frog", exits, normal, mask);
        d.map = new SurveyRails(rails, gates, List.of(), turns, Map.of("frog", fork));
        return d;
    }

    @Test
    void curvedAndFourWayExitsOnDesk() {
        for (var d :
                List.of(
                        draw(1, 0, -6, 6),
                        draw(1, 1, -8, 3),
                        draw(3, 1, -10, 2, 10),
                        draw(7, 1, -12, -4, 4, 12),
                        draw(7, 2, -12, -6, 2, 10),
                        draw(7, 1, -8, 0, 8, 16))) {
            d.map = SurveyDocumentCodec.rails(SurveyDocumentCodec.rails(d.map));
            var p = new InterlockingProject(List.of(d), new InterlockingProject.Edits());
            var site = p.plan.measured.keySet().iterator().next();
            var fork = p.plan.measured.get(site);
            int n = fork.exits().size();
            var drives = p.plan.drives(site);
            assertEquals(n - 1, drives.size());
            assertEquals(n, p.plan.ways.size());
            for (int i = 0; i < n; i++) {
                int exit = i;
                assertEquals(
                        i,
                        p.provedExit(
                                site,
                                (drive, pin) -> {
                                    int slot = drives.indexOf(drive);
                                    boolean reverse =
                                            slot >= Math.min(fork.normal(), exit)
                                                    && slot < Math.max(fork.normal(), exit);
                                    return switch (pin) {
                                        case "定位表示" -> !reverse;
                                        case "反位表示" -> reverse;
                                        case "反馈有效" -> true;
                                        default -> false;
                                    };
                                }));
            }
            var panel = Td5Layout.generate(d, p.plan, Map.of(), Map.of(), null, Map.of());
            var junction = panel.junctions().getFirst();
            assertEquals(n, new HashSet<>(junction.exitTips().values()).size());
            assertEquals(2 * n, new HashSet<>(junction.directions()).size());
        }
    }

    @Test
    void panelAndMapShareOneProofPerPhysicalExit() {
        var d = draw(15);
        var p = new InterlockingProject(List.of(d), new InterlockingProject.Edits());
        var site = p.plan.measured.keySet().iterator().next();
        var drives = p.plan.drives(site);
        int valid = 0;
        for (int mask = 0; mask < 16; mask++) {
            int bits = mask;
            int exit =
                    p.provedExit(
                            site,
                            (drive, pin) -> {
                                boolean reverse = (bits & (1 << drives.indexOf(drive))) != 0;
                                return switch (pin) {
                                    case "反馈有效" -> true;
                                    case "定位表示" -> !reverse;
                                    case "反位表示" -> reverse;
                                    default -> false;
                                };
                            });
            assertEquals(List.of(3, 2, 0, 4, 12).indexOf(mask), exit);
            if (exit >= 0) valid++;
        }
        assertEquals(5, valid);
        var panel = Td5Layout.generate(d, p.plan, Map.of(), Map.of(), null, Map.of());
        assertEquals(1, panel.junctions().size());
        assertEquals(5, new HashSet<>(panel.junctions().getFirst().exitTips().values()).size());
        assertEquals(10, new HashSet<>(panel.junctions().getFirst().directions()).size());
    }

    @Test
    void resurveyDoesNotChangeRouteOrMachineKeys() {
        var bare = InterlockingPlan.build(List.of(draw(0)), null);
        var partial = InterlockingPlan.build(List.of(draw(6)), null);
        var sheet = draw(15);
        sheet.map = SurveyDocumentCodec.rails(SurveyDocumentCodec.rails(sheet.map));
        assertEquals(draw(15).map.forks, sheet.map.forks);
        var full = InterlockingPlan.build(List.of(sheet), null);
        assertEquals(0, bare.of(POINTS).size());
        assertEquals(2, partial.of(POINTS).size());
        assertEquals(4, full.of(POINTS).size());
        assertTrue(full.machineSlots.entrySet().containsAll(partial.machineSlots.entrySet()));
        assertEquals(5, full.ways.size());
        assertEquals(bare.ways.keySet(), full.ways.keySet());
        assertEquals(partial.incompleteWays, full.ways.keySet());
        assertTrue(full.incompleteWays.isEmpty());
        var conditions = new HashSet<List<Integer>>();
        for (var w : full.ways.values()) {
            var reverse =
                    w.points().keySet().stream()
                            .filter(i -> full.arms.get(i).get(1).equals(w.points().get(i)))
                            .map(full.machineSlots::get)
                            .sorted()
                            .toList();
            conditions.add(reverse);
        }
        assertEquals(
                Set.of(List.of(), List.of(0, 1), List.of(1), List.of(2), List.of(2, 3)),
                conditions);
    }
}
