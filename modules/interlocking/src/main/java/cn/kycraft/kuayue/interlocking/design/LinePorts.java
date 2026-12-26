package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Way;
import cn.kycraft.kuayue.interlocking.design.ChannelKey.Port;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import java.util.*;

/** Shared line-side entry port definitions and outward interval discovery. */
final class LinePorts {
    record LineWrite(Page page, ChannelKey channel, String sourceOwner, String terminalDevice) {}

    static final List<Port> ASP_PORTS = Arrays.stream(Port.values())
            .filter(port -> !port.indication().isEmpty()).toList();

    static final List<ChannelKey.Port> JG_PORTS =
            List.of(ChannelKey.Port.JG1, ChannelKey.Port.JG2, ChannelKey.Port.JG3);

    static final List<ChannelKey.Port> LQ_PORTS =
            List.of(ChannelKey.Port.LQ1, ChannelKey.Port.LQ2, ChannelKey.Port.LQ3);

    static final Set<String> ASP_FEEDBACK =
            Set.of("显示 H", "显示 HB", "显示 U", "显示 UU", "显示 UUS", "显示 LU", "显示 L", "开放");

    static final String DIR_FEEDBACK = "接收方向";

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

    // Each Way is bounded by signals in its own travel direction. An insulated
    // joint or an opposing signal can split its tracks without ending the Way.
    private static List<Way> chain(InterlockingProject p, String gate, boolean outward,
                                   Map<String, List<Way>> index, Set<String> owned) {
        var result = new ArrayList<Way>();
        var seen = new HashSet<String>();
        String at = gate;
        while (seen.add(at)) {
            var next = index.getOrDefault(at, List.of());
            if (next.isEmpty()) return List.of();
            if (next.size() != 1)
                throw new IllegalArgumentException("区间信号 " + p.name(at) + " 有多条径路，无法确定闭塞分区");
            var way = next.getFirst();
            if (way.tracks().isEmpty() || !owned.containsAll(way.tracks())) return List.of();
            result.add(way);
            at = outward ? way.to() : way.from();
            var signal = p.plan.signals.get(at);
            if (signal == null) return List.of();
            if (signal.entry()) return at.equals(gate) ? List.of() : result;
        }
        return List.of();
    }

    record Link(String dimension, UUID a, UUID b, int forward, int reverse) {}

    record Wiring(List<LineWrite> writes, List<Link> links) {}

    private static void section(List<LineWrite> out, String dim, UUID id, Way block, Port port) {
        var channel = ChannelKey.terminal(dim, id, port, ChannelKey.Direction.TX);
        for (var track : new LinkedHashSet<>(block.tracks()))
            out.add(new LineWrite(new Page(track, "占用"), channel, track, track));
    }

    static boolean occupancy(Port port) {
        return JG_PORTS.contains(port) || LQ_PORTS.contains(port) || port == Port.LQ_REST;
    }

    static boolean intervalOutput(Port port) {
        return occupancy(port) || port == Port.NEXT_OPEN || port == Port.NEXT_ADVANCE;
    }

    static Wiring wiring(InterlockingProject p, Set<String> ownedTerminals) {
        var result = new ArrayList<LineWrite>();
        var links = new ArrayList<Link>();
        var arriving = new HashMap<String, List<Way>>();
        var leaving = new HashMap<String, List<Way>>();
        for (var way : p.plan.ways.values()) {
            if (!way.block()) continue;
            arriving.computeIfAbsent(way.to(), k -> new ArrayList<>()).add(way);
            leaving.computeIfAbsent(way.from(), k -> new ArrayList<>()).add(way);
        }
        for (var entry : p.plan.signals.entrySet()) {
            String gateId = entry.getKey();
            var gate = entry.getValue();
            if (!gate.entry() || gate.terminal() == null && !p.plan.external.contains(gateId)) continue;
            var dev = p.plan.devices.get(gateId);
            if (dev == null) continue;
            String dim = dimension(p, dev.area());
            UUID tid = gate.terminal() == null ? gate.cutId() : gate.terminal().id();
            var departures = chain(p, gateId, true, leaving, ownedTerminals);
            var approaches = chain(p, gateId, false, arriving, ownedTerminals);
            for (int i = 0; i < Math.min(approaches.size(), JG_PORTS.size()); i++)
                section(result, dim, tid, approaches.get(i), JG_PORTS.get(i));
            for (int i = 0; i < departures.size(); i++)
                section(result, dim, tid, departures.get(i),
                        i < LQ_PORTS.size() ? LQ_PORTS.get(i) : Port.LQ_REST);
            if (!departures.isEmpty()) {
                var other = p.plan.signals.get(departures.getLast().to());
                if (!approaches.isEmpty() && !approaches.getLast().from().equals(departures.getLast().to()))
                    throw new IllegalArgumentException("站口 " + p.name(gateId) + " 的接近与离去不在同一股");
                if (approaches.isEmpty() || gate.cutId().compareTo(other.cutId()) < 0)
                    links.add(new Link(dim, gate.cutId(), other.cutId(), departures.size(), approaches.size()));
                if (departures.size() > 1) {
                    var next = departures.getFirst().to();
                    result.add(new LineWrite(new Page(next, "开放"),
                            ChannelKey.terminal(dim, tid, Port.NEXT_OPEN, ChannelKey.Direction.TX), next, next));
                    for (String aspect : List.of("显示 L", "显示 LU"))
                        result.add(new LineWrite(new Page(next, aspect),
                                ChannelKey.terminal(dim, tid, Port.NEXT_ADVANCE, ChannelKey.Direction.TX), next, next));
                }
            }
            if (ownedTerminals.contains(gateId)) {
                String terminalDevice = tid.toString();
                for (var asp : ASP_PORTS) {
                    result.add(
                            new LineWrite(
                                    new Page(gateId, asp.indication()),
                                    ChannelKey.terminal(
                                            dim, tid, asp, ChannelKey.Direction.TX),
                                    gateId,
                                    terminalDevice));
                }
                // On a reversible line the direction circuit is the only DIR writer.
                if (p.station.profile(gateId).directionCircuit()) continue;
                result.add(
                        new LineWrite(
                                new Page(gateId, DIR_FEEDBACK),
                                ChannelKey.terminal(
                                        dim, tid, ChannelKey.Port.DIR, ChannelKey.Direction.TX),
                                gateId,
                                terminalDevice));
            }
        }
        return new Wiring(List.copyOf(result), List.copyOf(links));
    }

    static Map<Page, ChannelKey> repeaterReads(InterlockingProject p, Set<String> ownedTerminals) {
        var result = new LinkedHashMap<Page, ChannelKey>();
        for (var entry : p.plan.signals.entrySet()) {
            String gateId = entry.getKey();
            var gate = entry.getValue();
            if (!gate.entry() || ownedTerminals.contains(gateId))
                continue;
            var dev = p.plan.devices.get(gateId);
            if (dev == null) continue;
            String dim = dimension(p, dev.area());
            UUID tid = gate.terminal() == null ? gate.cutId() : gate.terminal().id();
            for (var asp : ASP_PORTS) {
                result.put(
                        new Page(gateId, asp.indication()),
                        ChannelKey.terminal(dim, tid, asp, ChannelKey.Direction.RX));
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
        if (gate == null || !gate.entry() || dev == null) return null;
        if (!p.plan.external.contains(page.owner())) return null;
        String dim = dimension(p, dev.area());
        UUID tid = gate.terminal() == null ? gate.cutId() : gate.terminal().id();
        if (DIR_FEEDBACK.equals(page.member()))
            return ChannelKey.terminal(dim, tid, ChannelKey.Port.DIR, ChannelKey.Direction.RX);
        for (var asp : ASP_PORTS) {
            if (asp.indication().equals(page.member()))
                return ChannelKey.terminal(dim, tid, asp, ChannelKey.Direction.RX);
        }
        return null;
    }
}
