package cn.kycraft.kuayue.content.scheduling;

import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch.Signal;
import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch.Station;
import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;

import java.util.*;

final class DispatchReadout {
    private static String key(Station station) {
        return station.installation() + "/" + station.sheet();
    }

    private static String title(Station station) {
        return station.name().equals(station.drawing())
                ? station.name()
                : station.name() + " · " + station.drawing();
    }

    static List<String> describe(List<Station> stations, String query) {
        if (stations.isEmpty()) return List.of("本维度没有已安装的联锁车站");
        if (query.isEmpty())
            return stations.stream()
                    .map(s -> title(s) + "  " + s.signals().size() + " 架信号机")
                    .toList();
        // Accept unquoted Chinese names, including station names with spaces.
        Map<Station, String> found = new LinkedHashMap<>();
        int best = 0;
        for (var station : stations) {
            for (String name :
                    List.of(
                            station.name(),
                            station.drawing(),
                            station.installation().toString(),
                            key(station))) {
                if (name.isBlank()
                        || name.length() < best
                        || !(query.equals(name) || query.startsWith(name + " "))) continue;
                if (name.length() > best) found.clear();
                best = name.length();
                found.put(station, query.substring(best).trim());
            }
        }
        if (found.isEmpty()) return List.of("未找到车站或图纸，请用 /kuayue dispatch 查看站名");
        if (found.size() > 1)
            return found.keySet().stream()
                    .map(s -> title(s) + "  /kuayue dispatch " + key(s))
                    .toList();
        var e = found.entrySet().iterator().next();
        var result = new ArrayList<String>();
        for (var signal : e.getKey().signals()) {
            if (!e.getValue().isEmpty()
                    && !signal.number().equalsIgnoreCase(e.getValue())
                    && !signal.id().equals(e.getValue())) continue;
            result.add(title(e.getKey()) + "  " + display(signal));
        }
        return result.isEmpty() ? List.of("未找到信号机 " + e.getValue()) : result;
    }

    static String display(Signal signal) {
        String status =
                switch (signal.status()) {
                    case UNBOUND -> "未绑定";
                    case MISSING -> "室外设备失联";
                    case DISCONNECTED -> "分线盘未接通";
                    case FAULT -> "联锁故障";
                    case DARK -> "主灯灭";
                    case CLOSED -> "关闭";
                    case GUIDE -> "引导";
                    case SHUNT -> "调车";
                    case CONFLICT -> "发车口冲突";
                    case PENDING -> "等待表示";
                    case OPEN -> "开放";
                };
        String text = signal.number() + "  " + status;
        if (!signal.main().isEmpty()) text += "  " + String.join("+", signal.main());
        if (signal.selected().isPresent()) {
            var outlet = signal.selected().get();
            text += "  → " + outlet.number();
            if (!outlet.directionName().isEmpty()) text += " · " + outlet.directionName();
        }
        if (signal.mounted() != 0) {
            var lamps = new StringJoiner("+");
            for (int i = 0; i < RouteIndicator.LENSES; i++)
                if ((signal.lit() & 1 << i) != 0) lamps.add(RouteIndicator.name(i) + "白");
            text += "  进路表示 " + lamps.setEmptyValue("灭");
        }
        return text;
    }
}
