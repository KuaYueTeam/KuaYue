package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import cn.kycraft.kuayue.interlocking.design.CombinationTemplate;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;

import java.util.*;

/** Specialize only the peripheral lamp pages. Never change a shared combination. */
final class ExitLamps6502 {
    static CombinationTemplate adapt(CombinationTemplate base, List<String> lamps, int aspects) {
        String green = base.id.equals("DUAL_LIGHT") || !lamps.contains("L") ? "L1" : "L";
        boolean hasYellow = lamps.stream().anyMatch(l -> l.startsWith("U"));
        int effective = hasYellow ? aspects : 2;
        if (effective == 4 && lamps.containsAll(base.samples.get(base.master))) return base;
        var t = base.copy();
        t.uuid = InterlockingPlan.key(t.uuid + "/" + lamps + "/" + effective);
        t.samples.put(t.master, List.copyOf(lamps));
        for (var g : t.graphs.values()) {
            var out = g.output();
            if (out.op == Op.LAMP) {
                for (int i = out.rows.size() - 1; i >= 0; i--) {
                    var row = out.rows.get(i);
                    var code = row.code();
                    if (effective < 4 && code.contains("+U")
                            || code.equals("B") && !lamps.contains("B")
                            || effective == 2
                                    && (code.contains("+U")
                                            || code.startsWith("L") && !code.contains("+"))) {
                        out.removeInput(i);
                        continue;
                    }
                    // A two-aspect head uses the main clear condition directly.
                    if (code.equals("U") && effective == 2) code = green;
                    if (code.equals("L") || code.equals("L+U")) code = green + code.substring(1);
                    out.rows.set(i, new LogicGraph.Rule(row.key(), row.band(), code));
                }
                var needed = new HashSet<Integer>();
                var q = new ArrayDeque<>(out.sources);
                while (!q.isEmpty()) {
                    int id = q.removeFirst();
                    if (id != 0 && needed.add(id)) q.addAll(g.get(id).sources);
                }
                g.nodes.removeIf(n -> n != out && !needed.contains(n.id)
                        && Collections.disjoint(n.extra.keySet(), needed));
            }
            for (var n : List.copyOf(g.nodes)) {
                if (n.op != Op.READ || !n.target.equals(t.master)) continue;
                var pins = new ArrayList<>(n.extra.keySet());
                pins.add(n.id);
                for (int pin : pins) {
                    String lamp = n.state(pin).equals("L") ? green : n.state(pin);
                    if (lamps.contains(lamp)) n.changeState(pin, lamp);
                    else {
                        for (var gate : g.nodes)
                            if (gate.op == Op.OR) gate.sources.remove(Integer.valueOf(pin));
                        g.removeRead(pin);
                    }
                }
            }
        }
        return t;
    }
}
