package cn.kycraft.kuayue.coupling.client.diagnostics;

import cn.kycraft.kuayue.coupling.diagnostics.*;
import cn.kycraft.kuayue.coupling.diagnostics.VehicleBus.*;

import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

class TerminalMeter extends MeterPanel {
    final VehicleMonitor menu;
    final VehicleBus type;
    int offset;
    private int maximum;

    TerminalMeter(VehicleMonitor menu, VehicleBus type) {
        this.menu = menu;
        this.type = type;
    }

    static boolean crossed(VehicleBus type, Terminal p) {
        return p.peer() != null && !type.line.id().equals(p.peer());
    }

    static String status(VehicleBus type, Terminal p) {
        if (crossed(type, p)) return "错接";
        if (type.line.valve()) return p.open() ? "开" : "关";
        if (!p.linked()) return p.exposed() && !type.line.mechanical() ? "盖开" : "摘开";
        return p.passes() ? "接通" : "断开";
    }

    static int tint(VehicleBus type, Terminal p) {
        if (crossed(type, p) || p.linked() && p.peer() == null) return WARN;
        if (p.passes()) return GREEN;
        if (type.line.valve() && p.open() && !p.linked()) return WARN;
        return AMBER;
    }

    static String path(VehicleBus type, Terminal p) {
        if (!p.linked()) {
            if (type.line.valve() && p.open())
                return p.flow() == cn.kycraft.kuayue.coupling.attachment.EndPort.Flow.OUT
                        ? "排风"
                        : "通大气";
            return "未连接";
        }
        if (p.peer() == null) return "对端丢失";
        if (crossed(type, p)) return p.passes() ? "错接 / 通" : "错接 / 断";
        if (!p.passes()) return type.line.valve() && p.open() ? "对端关闭" : "隔断";
        return "贯通";
    }

    void heading(GuiGraphics g, String title, String rightText) {
        header(g, W, title);
        right(g, rightText, W - 8, 5, SUBTLE);
    }

    static void columnRule(GuiGraphics g) {
        rect(g, 6, 34, W - 12, 1, RULE);
    }

    static void dataRow(GuiGraphics g, int i, int y, boolean over) {
        if (over || (i & 1) == 1) rect(g, 1, y, W - 5, ROW_HEIGHT, over ? HOVER : ALTERNATE);
    }

    void wheel(int step) {
        offset = Math.clamp(offset + step, 0, maximum);
    }

    void limit(int count, int visible) {
        maximum = Math.max(0, count - visible);
        offset = Math.clamp(offset, 0, maximum);
    }

    void draw(GuiGraphics g, int mx, int my) {
        var s = menu.sample(type);
        if (s == null) return;
        heading(g, type.name, "端子状态");
        int n = s.ends().size();
        limit(n + s.values().size(), 9);
        for (int i = offset; i < Math.min(n + s.values().size(), offset + 9); i++) {
            int y = 22 + (i - offset) * 18;
            if ((i & 1) == 1) rect(g, 1, y, W - 5, 18, ALTERNATE);
            if (i < n) {
                var p = s.ends().get(i);
                text(g, p.front() ? "前端" : "后端", 10, y + 5, TEXT);
                text(g, compact(p.id()), 69, y + 5, SUBTLE);
                text(g, p.pos().toShortString(), 140, y + 5, SUBTLE);
                right(g, path(type, p), 311, y + 5, tint(type, p));
            } else {
                var value = s.values().get(i - n);
                text(g, clip(value.key(), 210), 18, y + 5, TEXT);
                right(g, Double.toString(value.value()), 311, y + 5, TEXT);
            }
        }
        scroll(g, 328, 22, 162, offset, n + s.values().size(), 9);
    }
}
