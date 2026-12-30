package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackGraphLocation;

import java.util.*;

/** Refresh only a working original. Scans, prints and design documents never consult the world. */
final class SurveyCapture {
    private SurveyCapture() {}

    static String refresh(PaperArchive.Document owner) {
        var old = owner.sheet;
        if (old.sealed || old.map == null || old.seed == null) return "";
        var roots = new ArrayList<Point>();
        roots.add(old.seed);
        roots.addAll(old.extensions);
        SurveyRails merged = null;
        var rebound = new ArrayList<Point>();
        for (var root : roots) {
            var ref = old.map.rail(root);
            if (ref == null || ref.source() == null)
                throw new IllegalArgumentException("测绘起点失效，请重新指定测绘范围");
            var address = ref.source().at(root.at());
            TrackGraphLocation loc = null;
            // Resolve exact endpoints on every network before looking for a subdivided edge.
            search:
            for (boolean split : List.of(false, true)) {
                for (var graph : Create.RAILWAYS.trackNetworks.values()) {
                    var found = address.resolve(graph, split);
                    if (found == null || !CreateSurveyRails.point(found).key().equals(root.key()))
                        continue;
                    loc = found;
                    break search;
                }
            }
            if (loc == null) throw new IllegalArgumentException("原测点暂不可用，保留上次底图");
            var map = CreateSurveyRails.capture(loc);
            if (map.rails.isEmpty()) throw new IllegalArgumentException("未能取得轨道，保留上次底图");
            rebound.add(CreateSurveyRails.point(loc));
            merged = merged == null ? map : SheetMerge.union(merged, map);
        }
        var next = refresh(old, merged);
        if (next == old) return "";
        next.seed = rebound.removeFirst();
        next.extensions.clear();
        next.extensions.addAll(rebound);
        owner.sheet = next;
        owner.changed();
        return changes(old.map, next.map);
    }

    static SurveyDocument refresh(SurveyDocument old, SurveyRails physical) {
        if (old.sealed) return old;
        var next = SurveySignalNumbers.initialise(old.map, physical);
        if (old.map.equals(next)) return old;
        // A missing entry or division must never annex a neighbouring station during construction.
        var cuts = new HashSet<String>();
        next.boundaries().forEach(p -> cuts.add(p.key()));
        for (var p : old.map.boundaries()) {
            if (!cuts.contains(p.key())) {
                String name =
                        old.map.gates.stream()
                                .filter(g -> g.point().key().equals(p.key()))
                                .map(Gate::number)
                                .findFirst()
                                .orElse("管界");
                throw new IllegalArgumentException("原边界 " + name + " 已变化，请确认测绘范围");
            }
        }
        var sheet = new StationSheet(old);
        sheet.document.map = next;
        // Preserve the exact chosen legs on device-only changes, including terminal retrofits.
        if (trackChanged(old.map, next)) sheet.revalidate(next, old.map);
        return sheet.document;
    }

    static boolean trackChanged(SurveyRails old, SurveyRails next) {
        return old != next
                && (!old.rails.equals(next.rails)
                        || !old.turns.equals(next.turns)
                        || !exits(old).equals(exits(next)));
    }

    private static Set<String> exits(SurveyRails rails) {
        var exits = new HashSet<String>();
        for (var g : rails.gates) if (g.exit()) exits.add(g.point().key());
        return exits;
    }

    static String changes(SurveyRails old, SurveyRails next) {
        var details = new ArrayList<String>();
        for (var g : next.gates)
            if (g.entry()) {
                var prior =
                        old.gates.stream()
                                .filter(i -> i.id().equals(g.id()))
                                .findFirst()
                                .orElse(null);
                if (prior != null && !Objects.equals(prior.terminal(), g.terminal()))
                    details.add(
                            g.number()
                                    + (g.terminal() == null
                                            ? " 移除端子箱"
                                            : prior.terminal() == null ? " 新增端子箱" : " 端子资料已更新"));
            }
        if (!old.insulators.equals(next.insulators))
            details.add("绝缘节 " + next.insulators.size() + " 处");
        if (!old.rails.equals(next.rails)) details.add("钢轨 " + next.rails.size() + " 段");
        return "底图已更新 · "
                + (details.isEmpty() ? "设备有变化" : String.join("、", details))
                + " · 已有工程请重新扫描";
    }
}
