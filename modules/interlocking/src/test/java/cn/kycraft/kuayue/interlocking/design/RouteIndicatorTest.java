package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;

import org.junit.jupiter.api.Test;

import java.util.*;

class RouteIndicatorTest {
    @Test
    void aDirectionIsNotALens() {
        // Two rows, read from the cab. First row L/C/R, lower row l/c/r.
        String[][] patterns = {
            {},
            {"C"},
            {"L", "R"},
            {"L", "C", "R"},
            {"LC", "Lc", "Rc", "CR"},
            {"LC", "Lc", "Cc", "Rc", "CR"},
            {"Ll", "LC", "Lc", "Rc", "CR", "Rr"},
            {"Ll", "LC", "Lc", "Cc", "Rc", "CR", "Rr"}
        };
        for (int n = 0; n < patterns.length; n++) {
            int mask = 0;
            for (int i = 0; i < n; i++) {
                int lit = RouteIndicator.lit(n, 1 << i);
                StringBuilder present = new StringBuilder();
                for (int bit = 0; bit < 6; bit++)
                    if ((lit & (1 << bit)) != 0) present.append("LCRlcr".charAt(bit));
                assertEquals(patterns[n][i], present.toString());
                mask |= lit;
            }
            assertEquals(mask, RouteIndicator.mounted(n));
            assertEquals(0, RouteIndicator.lit(n, 0));
            assertEquals(0, RouteIndicator.lit(n, 3));
            assertEquals(0, RouteIndicator.lit(n, 1 << n));
        }
    }

    @Test
    void unlitLensesStayFittedAndNeverReplaceShuntingFeedback() {
        var levels = new HashMap<String, Integer>();
        levels.put("B", 0);
        var contacts = new LampFeed();
        var faults = new cn.kycraft.kuayue.interlocking.signal.Filaments();
        assertTrue(InterlockingField.stepIndicator(levels, 3, 1, faults, contacts, 0));
        assertEquals(15, levels.get(RouteIndicator.lens(0)));
        assertFalse(RelayField.ok(levels.get(RouteIndicator.lens(0))));
        assertTrue(InterlockingField.stepIndicator(levels, 3, 1, faults, contacts, 0));
        assertTrue(RelayField.ok(levels.get(RouteIndicator.lens(0))));
        for (int t = 0; t < 7; t++) InterlockingField.stepIndicator(levels, 3, 1, faults, contacts, 0);
        assertEquals(100, levels.get(RouteIndicator.lens(0)));
        assertEquals(0, levels.get("B"));
        for (int t = 0; t < 7; t++) InterlockingField.stepIndicator(levels, 3, 0, faults, contacts, 0);
        assertFalse(InterlockingField.stepIndicator(levels, 3, 0, faults, contacts, 0));
        assertEquals(7, RouteIndicator.fitted(levels));
        assertTrue(levels.values().stream().allMatch(v -> v == 0));
        assertTrue(InterlockingField.stepIndicator(levels, 1, 0, faults, contacts, 0));
        assertEquals(2, RouteIndicator.fitted(levels));
        assertTrue(InterlockingField.stepIndicator(levels, 0, 0, faults, contacts, 0));
        assertEquals(Map.of("B", 0), levels);
    }

    @Test
    void leftAndRightFollowTravelEvenWhenAttributesAreAddedInReverseOrder() throws Exception {
        var base = RelayPlantTest.station("清河列车进路");
        var edits = new InterlockingProject.Edits();
        edits.station.routes = new LinkedHashMap<>();
        var p = new InterlockingProject(base.sheets, edits);
        var ids = new HashMap<String, String>();
        p.plan.signals.forEach((key, gate) -> ids.put(gate.number(), key));
        for (var owner : List.of("S3", "X3")) {
            var s = ids.get(owner);
            var ends = owner.equals("S3") ? List.of("XF", "X") : List.of("SF", "S");
            for (var end : ends) {
                var pg =
                        p.create(
                                s,
                                StationWiring6502.directionId(ids.get(end)),
                                "任意名称 " + end,
                                false);
                if (owner.equals("X3")) {
                    p.edits.directionOutlets.put(pg.id(), ids.get(end));
                    p.change(pg, "renamed_" + end, "改名 " + end, false);
                }
                var g = new LogicGraph();
                var active = g.add(end.equals(ends.getLast()) ? Op.TRUE : Op.FALSE, "", "", 0, 0);
                g.wire(active.id, g.add(Op.RESULT, s, pg.member(), 100, 0), 0);
                p.edits.graphs.put(pg.id(), g);
            }
        }
        var plan = new RelayPlan(DesignFiles.decode(DesignFiles.encode(p)));
        var runtime = new RelayRuntime(plan);
        Arrays.fill(runtime.islands, 0);
        runtime.installed.set(0, plan.list.size());
        for (String id : plan.terminals) runtime.endpoints.put(id, 0);
        runtime.tick(0);
        assertEquals("", runtime.fault);
        for (String owner : List.of("S3", "X3")) {
            var id = ids.get(owner);
            assertEquals(2, plan.indicators.get(id).size());
            assertEquals(1, runtime.selections.get(id), owner);
        }
        runtime.disconnect(ids.get("S3"));
        runtime.tick(1);
        assertFalse(runtime.selections.containsKey(ids.get("S3")));
    }
}
