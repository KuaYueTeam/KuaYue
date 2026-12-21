package cn.kycraft.kuayue.coupling.client.diagnostics;

import cn.kycraft.kuayue.coupling.diagnostics.*;
import cn.kycraft.kuayue.coupling.diagnostics.VehiclePackets.Event;

import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

final class EventMeter extends TerminalMeter {
    private List<Event> held;

    EventMeter(VehicleMonitor menu, VehicleBus type) {
        super(menu, type);
    }

    void press(int x, int y) {
        if (x >= 286 && x < 327 && y >= 2 && y < 16) {
            held = held == null ? menu.events(type) : null;
            offset = 0;
        }
    }

    void wheel(int step) {
        if (step > 0 && held == null) held = menu.events(type);
        super.wheel(step);
    }

    private static String title(Event e) {
        return switch (e.type().toString()) {
            case "lattice:speed" -> "速度";
            case "lattice:joint_level" -> "过节电平";
            case "lattice:joint_passage" -> "过绝缘节";
            case "lattice:source_validity" -> "输入有效性";
            case "lattice:track_codes" -> "机车信号";
            case "lattice:vehicle_model" -> "车辆模型";
            case "kuayue:air_reading" -> "管压 kPa";
            case "kuayue:lkj/state" -> "主机状态";
            case "kuayue:lkj/request" -> "操作请求";
            case "kuayue:lkj/result" -> "操作结果";
            case "kuayue:lkj/startup" -> "主机启动";
            case "kuayue:lkj/correction" -> "距离校正";
            case "kuayue:lkj/layers" -> "线路图层";
            case "kuayue:lkj/history" -> "历史曲线";
            case "kuayue:lkj/curve" -> "监控曲线";
            case "kuayue:device_indication" -> "设备状态";
            default -> e.type().getPath();
        };
    }

    void draw(GuiGraphics g, int mx, int my) {
        var data = menu.sample(type);
        if (data == null) return;
        var events = held == null ? menu.events(type) : held;
        limit(events.size(), 11);
        heading(g, type.name + "事件", "");
        button(g, 286, 2, 41, 14, mx >= 286 && mx < 327 && my >= 2 && my < 16);
        center(g, held == null ? "暂停" : "继续", 306, 5, TEXT);
        columnRule(g);
        text(g, "游戏刻", 10, 23, SUBTLE);
        text(g, "来源设备", 68, 23, SUBTLE);
        text(g, "事件", 144, 23, SUBTLE);
        text(g, "数据", 211, 23, SUBTLE);
        Event hovered = null;
        if (events.isEmpty()) center(g, "等待总线事件", W / 2, 98, SUBTLE);
        for (int i = 0; i < 11 && i + offset < events.size(); i++) {
            var e = events.get(i + offset);
            int y = 36 + i * ROW_HEIGHT;
            String source = compact(e.source());
            for (var device : data.devices())
                if (device.id().equals(e.source())) {
                    source = device.label();
                    break;
                }
            boolean over = mx >= 0 && mx < W && my >= y && my < y + ROW_HEIGHT;
            if (over) hovered = e;
            dataRow(g, i, y, over);
            text(g, clip(Long.toString(e.tick()), 56), 10, y + 3, SUBTLE);
            text(g, clip(source.replace("LKJ2000 监控主机", "LKJ 主机"), 71), 68, y + 3, TEXT);
            text(g, clip(title(e), 63), 144, y + 3, TEXT);
            text(g, clip(e.text(), 112), 211, y + 3, TEXT);
        }
        scroll(g, 328, 36, 11 * ROW_HEIGHT, offset, events.size(), 11);
        rect(g, 6, 180, W - 12, 1, RULE);
        if (hovered != null)
            text(
                    g,
                    clip(
                            "#"
                                    + hovered.sequence()
                                    + "  "
                                    + compact(hovered.source())
                                    + "  "
                                    + hovered.type()
                                    + "  "
                                    + hovered.text(),
                            306),
                    10,
                    183,
                    TEXT);
        else
            text(
                    g,
                    (held == null ? "实时" : "已暂停") + "   " + events.size() + " / 160",
                    10,
                    183,
                    held == null ? SUBTLE : AMBER);
    }
}
