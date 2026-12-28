package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import cn.kycraft.kuayue.interlocking.design.CombinationTemplate;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import java.util.*;
import java.util.stream.Collectors;

/** Bind a standard circuit's logical colours to installed lens IDs once, in both directions. */
record SignalLamps6502(List<String> installed, Map<String, String> actual) {
    static SignalLamps6502 resolve(SurveyRails.Gate gate, List<String> installed) {
        var kind = gate.kind();
        var cfg = gate.configuration();
        if (kind != SignalKind.EXIT && cfg != null && cfg.indicator() > 0)
            throw new IllegalArgumentException("仅出站信号机可安装进路表示器，当前为 " + cfg.indicator() + " 方向");
        var groups =
                installed.stream()
                        .collect(
                                Collectors.groupingBy(
                                        s -> s.substring(0, 1),
                                        LinkedHashMap::new,
                                        Collectors.toList()));
        var actual = new LinkedHashMap<String, String>();
        String required =
                switch (kind) {
                    case ENTRY -> "ULHB";
                    case EXIT -> "LH";
                    case SHUNT -> "BA";
                    default -> throw new IllegalArgumentException("站内定型组合不支持该类信号机");
                };
        String allowed = kind == SignalKind.EXIT ? "LHUB" : required;
        for (var e : groups.entrySet()) {
            String c = e.getKey();
            var ids = e.getValue();
            if (!allowed.contains(c)) throw new IllegalArgumentException("定型点灯组合无法驱动灯位 " + ids);
            if (kind == SignalKind.ENTRY && c.equals("U")
                    || kind == SignalKind.EXIT && c.equals("L") && ids.size() > 1) {
                if (ids.size() != 2 || !ids.containsAll(List.of(c + "1", c + "2")))
                    throw new IllegalArgumentException(
                            "灯位 " + ids + " 无法分配，请分别标记 " + c + "1、" + c + "2");
                actual.put(c + "1", c + "1");
                actual.put(c + "2", c + "2");
            } else {
                if (ids.size() != 1)
                    throw new IllegalArgumentException(
                            "标准组合只有一个 " + c + " 灯位，无法区分 " + String.join("、", ids) + " 的用途");
                actual.put(c, ids.getFirst());
            }
        }
        for (String c : required.split(""))
            if (!groups.containsKey(c)) throw new IllegalArgumentException("定型点灯组合缺少 " + c + " 灯位");
        return new SignalLamps6502(installed, actual);
    }

    CombinationTemplate adapt(CombinationTemplate base, String slot, int aspects) {
        var template = base;
        if (base.id.equals("EXIT_LIGHT") || base.id.equals("DUAL_LIGHT"))
            template = ExitLamps6502.adapt(base, List.copyOf(actual.keySet()), aspects);
        if (actual.entrySet().stream().allMatch(e -> e.getKey().equals(e.getValue())))
            return template;
        var copy = template.copy();
        copy.uuid = InterlockingPlan.key(template.uuid + "/lenses/" + installed);
        if (copy.samples.containsKey(slot)) copy.samples.put(slot, List.copyOf(installed));
        for (var g : copy.graphs.values())
            for (var n : g.nodes) {
                if (!slot.equals(n.target)) continue;
                if (n.op == LogicGraph.Op.READ) {
                    n.port = actual.getOrDefault(n.port, n.port);
                    n.extra.replaceAll((id, port) -> actual.getOrDefault(port, port));
                }
                if (n.op == LogicGraph.Op.LAMP)
                    for (int i = 0; i < n.rows.size(); i++) {
                        var row = n.rows.get(i);
                        String code =
                                Arrays.stream(row.code().split("\\+"))
                                        .map(c -> actual.getOrDefault(c, c))
                                        .collect(Collectors.joining("+"));
                        n.rows.set(i, new LogicGraph.Rule(row.key(), row.band(), code));
                    }
            }
        return copy;
    }
}
