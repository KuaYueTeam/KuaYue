package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.AreaKind;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import java.util.*;

/** Shared line-side entry port definitions and outward interval discovery. */
final class LinePorts {
    record AspPort(String feedback, ChannelKey.Port port) {}

    record LineWrite(Page page, ChannelKey channel, String sourceOwner, String terminalDevice) {}

    static final List<AspPort> ASP_PORTS =
            List.of(
                    new AspPort("显示 H", ChannelKey.Port.ASP_H),
                    new AspPort("显示 HB", ChannelKey.Port.ASP_HB),
                    new AspPort("显示 U", ChannelKey.Port.ASP_U),
                    new AspPort("显示 UU", ChannelKey.Port.ASP_UU),
                    new AspPort("显示 UUS", ChannelKey.Port.ASP_UUS),
                    new AspPort("显示 LU", ChannelKey.Port.ASP_LU),
                    new AspPort("显示 L", ChannelKey.Port.ASP_L),
                    new AspPort("开放", ChannelKey.Port.ASP_OPEN));

    static final List<ChannelKey.Port> JG_PORTS =
            List.of(ChannelKey.Port.JG1, ChannelKey.Port.JG2, ChannelKey.Port.JG3);

    static final List<ChannelKey.Port> LQ_PORTS =
            List.of(ChannelKey.Port.LQ1, ChannelKey.Port.LQ2, ChannelKey.Port.LQ3);

    static final Set<String> ASP_FEEDBACK =
            Set.of("显示 H", "显示 HB", "显示 U", "显示 UU", "显示 UUS", "显示 LU", "显示 L", "开放");

    static final String DIR_FEEDBACK = "接收方向";

    static boolean requireLinked(ChannelKey channel) {
        return channel.local() == null || channel.local().port() != ChannelKey.Port.DIR;
    }

    private LinePorts() {}

    static String dimension(InterlockingProject p, String area) {
        for (var sheet : p.sheets)
            if (sheet.id() != null && sheet.id().toString().equals(area) && !sheet.dimension().isBlank())
                return sheet.dimension();
        return "minecraft:overworld";
    }

    static Set<String> ownedTerminals(InterlockingProject p) {
        var result = new LinkedHashSet<String>();
        for (var d : p.plan.devices.values())
            if ((d.kind() == Kind.TRACK
                            || d.kind() == Kind.POINTS
                            || d.kind() == Kind.SIGNAL
                            || d.kind() == Kind.TERMINAL)
                    && !p.plan.external.contains(d.id())) result.add(d.id());
        return result;
    }

    static List<String> sections(
            InterlockingProject p,
            String gateId,
            Set<String> ownedTerminals,
            Map<String, List<String>> vertexSpans,
            Set<String> entryVertices) {
        var site = p.plan.sites.get(gateId);
        if (site == null) return List.of();
        var result = new ArrayList<String>();
        var visited = new HashSet<String>();
        visited.add(site);
        for (var leg : p.bus.topology.approaches(site)) {
            var curSpanId = leg.span();
            var firstSpan = p.plan.spans.get(curSpanId);
            if (firstSpan == null
                    || p.plan.areaKinds.get(firstSpan.area()) != AreaKind.INTERVAL
                    || !ownedTerminals.contains(firstSpan.track())) continue;
            var curVertex = site;
            while (result.size() < JG_PORTS.size()) {
                var span = p.plan.spans.get(curSpanId);
                if (span == null
                        || p.plan.areaKinds.get(span.area()) != AreaKind.INTERVAL
                        || !ownedTerminals.contains(span.track())) break;
                if (!result.contains(span.track())) result.add(span.track());
                if (result.size() >= JG_PORTS.size()) break;
                var edge = p.plan.ends.get(curSpanId);
                if (edge == null) break;
                var nextVertex = curVertex.equals(edge.a()) ? edge.b() : edge.a();
                if (!visited.add(nextVertex)) break;
                if (entryVertices.contains(nextVertex)) break;
                String prevSpanId = curSpanId;
                var next = new ArrayList<String>();
                for (var candidate : vertexSpans.getOrDefault(nextVertex, List.of())) {
                    if (candidate.equals(prevSpanId)) continue;
                    var sp = p.plan.spans.get(candidate);
                    if (sp != null && p.plan.areaKinds.get(sp.area()) == AreaKind.INTERVAL)
                        next.add(candidate);
                }
                if (next.size() != 1) break;
                curSpanId = next.getFirst();
                curVertex = nextVertex;
            }
            break;
        }
        return result;
    }

    private static Set<String> indexEntryVertices(InterlockingProject p) {
        var vertices = new HashSet<String>();
        for (var entry : p.plan.signals.entrySet()) {
            if (!entry.getValue().entry()) continue;
            var site = p.plan.sites.get(entry.getKey());
            if (site != null) vertices.add(site);
        }
        return vertices;
    }

    private static Map<String, List<String>> indexVertexSpans(InterlockingProject p) {
        var vertexSpans = new HashMap<String, List<String>>();
        for (var sp : p.plan.spans.values()) {
            var edge = p.plan.ends.get(sp.id());
            if (edge == null) continue;
            vertexSpans.computeIfAbsent(edge.a(), k -> new ArrayList<>()).add(sp.id());
            vertexSpans.computeIfAbsent(edge.b(), k -> new ArrayList<>()).add(sp.id());
        }
        return vertexSpans;
    }

    static List<LineWrite> writes(InterlockingProject p, Set<String> ownedTerminals) {
        var result = new ArrayList<LineWrite>();
        var vertexSpans = indexVertexSpans(p);
        var entryVertices = indexEntryVertices(p);
        for (var entry : p.plan.signals.entrySet()) {
            String gateId = entry.getKey();
            var gate = entry.getValue();
            if (!gate.entry() || gate.terminal() == null) continue;
            var dev = p.plan.devices.get(gateId);
            if (dev == null) continue;
            String dim = dimension(p, dev.area());
            UUID tid = gate.terminal().id();
            var secs = sections(p, gateId, ownedTerminals, vertexSpans, entryVertices);
            for (int i = 0; i < secs.size(); i++) {
                String track = secs.get(i);
                var page = new Page(track, "占用");
                result.add(
                        new LineWrite(
                                page,
                                ChannelKey.terminal(
                                        dim, tid, JG_PORTS.get(i), ChannelKey.Direction.TX),
                                track,
                                track));
                result.add(
                        new LineWrite(
                                page,
                                ChannelKey.terminal(
                                        dim, tid, LQ_PORTS.get(i), ChannelKey.Direction.TX),
                                track,
                                track));
            }
            if (ownedTerminals.contains(gateId)) {
                String terminalDevice = tid.toString();
                for (var asp : ASP_PORTS) {
                    result.add(
                            new LineWrite(
                                    new Page(gateId, asp.feedback()),
                                    ChannelKey.terminal(
                                            dim, tid, asp.port(), ChannelKey.Direction.TX),
                                    gateId,
                                    terminalDevice));
                }
                result.add(
                        new LineWrite(
                                new Page(gateId, DIR_FEEDBACK),
                                ChannelKey.terminal(
                                        dim, tid, ChannelKey.Port.DIR, ChannelKey.Direction.TX),
                                gateId,
                                terminalDevice));
            }
        }
        return result;
    }

    static Map<Page, ChannelKey> repeaterReads(InterlockingProject p, Set<String> ownedTerminals) {
        var result = new LinkedHashMap<Page, ChannelKey>();
        for (var entry : p.plan.signals.entrySet()) {
            String gateId = entry.getKey();
            var gate = entry.getValue();
            if (!gate.entry() || gate.terminal() == null || ownedTerminals.contains(gateId))
                continue;
            var dev = p.plan.devices.get(gateId);
            if (dev == null) continue;
            String dim = dimension(p, dev.area());
            UUID tid = gate.terminal().id();
            for (var asp : ASP_PORTS) {
                result.put(
                        new Page(gateId, asp.feedback()),
                        ChannelKey.terminal(dim, tid, asp.port(), ChannelKey.Direction.RX));
            }
            result.put(
                    new Page(gateId, DIR_FEEDBACK),
                    ChannelKey.terminal(dim, tid, ChannelKey.Port.DIR, ChannelKey.Direction.RX));
        }
        return result;
    }

    static ChannelKey repeaterChannel(InterlockingProject p, Page page) {
        if (!ASP_FEEDBACK.contains(page.member()) && !DIR_FEEDBACK.equals(page.member()))
            return null;
        var gate = p.plan.signals.get(page.owner());
        var dev = p.plan.devices.get(page.owner());
        if (gate == null || !gate.entry() || gate.terminal() == null || dev == null) return null;
        if (!p.plan.external.contains(page.owner())) return null;
        String dim = dimension(p, dev.area());
        UUID tid = gate.terminal().id();
        if (DIR_FEEDBACK.equals(page.member()))
            return ChannelKey.terminal(dim, tid, ChannelKey.Port.DIR, ChannelKey.Direction.RX);
        for (var asp : ASP_PORTS) {
            if (asp.feedback().equals(page.member()))
                return ChannelKey.terminal(dim, tid, asp.port(), ChannelKey.Direction.RX);
        }
        return null;
    }
}
