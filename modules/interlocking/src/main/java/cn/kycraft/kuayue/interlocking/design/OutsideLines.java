package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayExchange.*;

import cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import cn.kycraft.kuayue.interlocking.signal.line.TerminalLines;
import cn.kycraft.kuayue.interlocking.signal.line.TerminalLines.Row;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Terminal;

import net.minecraft.server.level.ServerLevel;

import java.util.*;

/** Re-resolve actual sockets before collecting every plant. No route permission is stored here. */
final class OutsideLines {
    private final RelayExchange exchange = new RelayExchange();
    record End(
            RelayPlant plant,
            Terminal wiring,
            Profile profile,
            Row row,
            RelayPlan.AxleBinding axle) {
        UUID id() {
            return wiring.id();
        }

        boolean online() {
            if (row == null
                    || !plant.wired(id().toString())
                    || !wiring.gate().equals(row.terminal().gate())) return false;
            int island = plant.sim.island(id().toString());
            for (var read : plant.plan.externalReads.values()) {
                var port = read.channel().local();
                if (port != null
                        && !port.port().isLineSide()
                        && port.terminalId().equals(id())
                        && plant.sim.island(read.page().owner()) != island) return false;
            }
            for (var w : plant.plan.externalWrites) {
                var port = w.channel().local();
                if (port != null
                        && !port.port().isLineSide()
                        && port.terminalId().equals(id())
                        && plant.sim.writeIsland(w) != island) return false;
            }
            return true;
        }
    }

    static boolean compatible(Profile a, Profile b) {
        return conflict(a, b).isEmpty();
    }

    private static String conflict(Profile a, Profile b) {
        if (!a.problem().isEmpty() || !b.problem().isEmpty() || !a.outside() || !b.outside())
            return "站口配置不完整";
        if (a.equipment() != b.equipment()) return "闭塞型号不符";
        if (a.layout() != b.layout()) return "单复线不符";
        if (a.mode() != b.mode()) return "办理方式不符";
        if (a.equipment() == BlockEquipment.D64 && a.detection() != b.detection())
            return "64D 检测方式不符";
        if (sends(a) != receives(b) || sends(b) != receives(a)) return "两端接发方向不相容";
        return "";
    }

    static boolean sends(Profile p) {
        return p.reverse() || p.use() != Use.IN;
    }

    static boolean receives(Profile p) {
        return p.reverse() || p.use() != Use.OUT;
    }

    // Transient link continuity belongs to the world, never to either relay plant.
    private record Connection(UUID other, long here, long there, UUID plant, UUID remote) {}

    private Map<UUID, Connection> previous = Map.of();
    private final Map<UUID, AxleReset> resets = new HashMap<>();

    private static boolean neutral(End e) {
        for (var write : e.plant.plan.externalWrites) {
            var port = write.channel().local();
            if (port != null
                    && !port.port().isLineSide()
                    && port.terminalId().equals(e.id())
                    && e.plant.sim.evaluateExternal(write) != LogicGraph.Value.OFF) return false;
        }
        return true;
    }

    void transfer(ServerLevel level, List<RelayPlant> active, long now) {
        transfer(level, active, List.of(), now);
    }

    void transfer(
            ServerLevel level,
            List<RelayPlant> active,
            List<? extends RelayExchange.Endpoint> extraEndpoints,
            long now) {
        var next = new HashMap<UUID, Connection>();
        var connected = new HashSet<UUID>();
        var lines = TerminalLines.get(level);
        var cabinets = active.stream().anyMatch(p -> !p.blockDrives.isEmpty())
                ? new BlockCabinet(active,
                        cn.kycraft.kuayue.interlocking.cbi.CbiWorld.get(level).cabinetFrames(level))
                : null;
        exchange.beginFieldCycle();
        var scan = lines.scan();
        var ends = new LinkedHashMap<UUID, List<End>>();
        var results = new HashMap<End, AxleState>();
        if (extraEndpoints != null) {
            for (var extra : extraEndpoints) exchange.register(extra);
        }
        for (var p : active) {
            exchange.register(p);
            for (var site : p.plan.outsidePorts) {
                var profile = site.profile();
                var wiring = site.gate().terminal();
                // A drawing or an unwired spare cannot occupy the operating cabinet's line.
                if (!p.bindings.containsKey(wiring.id().toString())) continue;
                var axle =
                        p.plan.axleBindings.stream()
                                .filter(x -> x.deviceId().equals(wiring.id().toString()))
                                .findFirst()
                                .orElse(null);
                var end = new End(p, wiring, profile, lines.row(wiring.id()), axle);
                ends.computeIfAbsent(end.id(), k -> new ArrayList<>()).add(end);
                if (end.row != null) end.row.state("等待两端装置上线");
            }
        }
        var handled = new HashSet<UUID>();
        for (var group : ends.values()) {
            var a = group.getFirst();
            if (group.size() != 1) {
                if (a.row != null) a.row.state("端子被多个装置占用");
                continue;
            }
            var peer = lines.peer(a.row);
            if (peer == null || handled.contains(a.id())) continue;
            var candidates = ends.getOrDefault(peer.id(), List.of());
            if (candidates.size() != 1) {
                a.row.state(candidates.isEmpty() ? "对方室内设备离线" : "对方端子被多个装置占用");
                continue;
            }
            var b = candidates.getFirst();
            handled.add(a.id());
            handled.add(b.id());
            boolean liveA = a.online(), liveB = b.online();
            if (!liveA || !liveB) {
                a.row.state(liveA ? "对方室内接线中断" : "本端室内接线中断");
                b.row.state(liveB ? "对方室内接线中断" : "本端室内接线中断");
                continue;
            }
            if (!scan.connected(a.row, b.row)) {
                AxleExchange.invalidate(lines, a.row, b.row);
                continue;
            }
            var conflict = conflict(a.profile, b.profile);
            if (!conflict.isEmpty()) {
                a.row.state(conflict);
                b.row.state(a.row.status());
                continue;
            }
            var left =
                    new Connection(b.id(), a.row.change(), b.row.change(), a.plant.id, b.plant.id);
            var right =
                    new Connection(a.id(), b.row.change(), a.row.change(), b.plant.id, a.plant.id);
            boolean resumed =
                    !left.equals(previous.get(a.id())) || !right.equals(previous.get(b.id()));
            if (resumed
                    && a.profile.equipment() == BlockEquipment.D64
                    && (!neutral(a) || !neutral(b))) {
                a.row.state("等待旧脉冲消失");
                b.row.state(a.row.status());
                continue;
            }
            next.put(a.id(), left);
            next.put(b.id(), right);
            // Break before make, even if a card was replaced between two samples.
            boolean breakLine = resumed && a.profile.equipment() == BlockEquipment.D64;
            if (!breakLine) {
                exchange.pair(a.id(), b.id());
                connected.add(a.id());
                connected.add(b.id());
            }
            String message = breakLine ? "正在接通外线" : "主外线接通";
            if (a.axle != null || b.axle != null) {
                boolean ordered = a.id().compareTo(b.id()) < 0;
                var first = ordered ? a : b;
                var second = ordered ? b : a;
                var reset = resets.computeIfAbsent(first.id(), key -> new AxleReset());
                if (resumed || cabinets != null
                        && (cabinets.disconnected(a.id()) || cabinets.disconnected(b.id())))
                    reset.interrupt();
                var result = AxleExchange.exchange(lines, scan, first, second, now, resumed, reset);
                results.put(a, result);
                results.put(b, result);
                if (a.axle == null || b.axle == null) message += " · 计轴监测未配齐";
                else if (result.healthy()) message += " · 净轴 " + result.netAxles();
                else if (!AxleExchange.readable(a) || !AxleExchange.readable(b))
                    message += " · 计轴柜未接通";
                else if (scan.head(a.row) == null || scan.head(b.row) == null)
                    message += " · 计轴头或接线失效";
                else message += " · 计轴无有效基准，需确认无车并复零";
            }
            a.row.state(message);
            b.row.state(message);
        }
        for (var group : ends.values())
            for (var end : group)
                if (end.axle != null) {
                    var state = results.getOrDefault(end, AxleEvaluator.FAILED);
                    end.plant.measured(end.axle, AxleExchange.readable(end) ? state : null);
                }
        for (var id : previous.keySet())
            if (!next.containsKey(id)) {
                var row = lines.row(id);
                if (row != null) {
                    if (!ends.containsKey(id)) row.state("室内设备离线");
                }
            }
        resets.keySet().retainAll(next.keySet());
        previous = next;
        exchange.deliverField();
        if (cabinets != null) cabinets.transfer(connected);
    }
}
