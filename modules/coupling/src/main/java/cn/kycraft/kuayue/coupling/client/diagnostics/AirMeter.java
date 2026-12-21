package cn.kycraft.kuayue.coupling.client.diagnostics;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import cn.kycraft.kuayue.coupling.diagnostics.*;
import cn.kycraft.kuayue.coupling.diagnostics.VehicleBus.*;

import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

final class AirMeter extends TerminalMeter {
    private final boolean brake;

    AirMeter(VehicleMonitor menu, VehicleBus type) {
        super(menu, type);
        brake = type == VehicleBus.BRAKE;
    }

    void show(UUID id) {
        var sample = menu.sample(type);
        if (sample == null) return;
        int front = 0, rear = 0;
        for (var end : sample.ends()) {
            int index = end.front() ? front++ : rear++;
            if (end.id().equals(id)) {
                offset = index;
                return;
            }
        }
    }

    void draw(GuiGraphics g, int mx, int my) {
        var s = menu.sample(type);
        if (s == null) return;
        boolean emergency = s.value(PIPE_EMERGENCY.name()) > 0,
                pumping = s.value(COMPRESSOR_RUNNING.name()) > 0;
        double force = s.value(APPLIED_BRAKE.name());
        double kn = s.value("brake_kn");
        boolean enabled = s.value((brake ? DISTRIBUTOR : COMPRESSOR).name()) > 0;
        boolean installed =
                s.values().stream()
                        .anyMatch(
                                r ->
                                        r.key().equals((brake ? DISTRIBUTOR : COMPRESSOR).name())
                                                && r.drivers() > 0);
        String state =
                !installed
                        ? (brake ? "未装制动机" : "未装空压机")
                        : !enabled
                                ? "切除"
                                : brake
                                        ? emergency ? "紧急制动" : force > .001 ? "制动" : "缓解"
                                        : pumping ? "打风" : "待机";
        var front = s.ends().stream().filter(Terminal::front).toList();
        var rear = s.ends().stream().filter(p -> !p.front()).toList();
        int n = Math.max(front.size(), rear.size());
        limit(n, 1);
        header(g, W, type.name + (n > 1 ? "   " + (offset + 1) + " / " + n : ""));
        right(g, state, W - 9, 5, brake && emergency ? WARN : TEXT);

        // One continuous pipe. Pick up the local pressure at its centre.
        int middle = W / 2;
        double pressure = s.value((brake ? BRAKE_PIPE : MAIN_PIPE).name());
        double target = s.value((brake ? PIPE_TARGET : MAIN_TARGET).name());
        center(g, "本段压力", middle, 26, SUBTLE);
        String num = Double.isFinite(pressure) ? Long.toString(Math.round(pressure)) : "—";
        int x = middle - (2 * width(num) + 4 + width("kPa")) / 2;
        g.pose().pushPose();
        g.pose().translate(x, 40, 0);
        g.pose().scale(2, 2, 1);
        text(g, num, 0, 0, TEXT);
        g.pose().popPose();
        text(g, "kPa", x + 2 * width(num) + 4, 47, TEXT);
        rect(g, middle - 1, 59, 2, 5, SUBTLE);
        rect(g, middle - 2, 62, 4, 4, TEXT);
        center(g, "定压 " + Math.round(target) + " kPa", middle, 75, SUBTLE);
        end(g, front, true);
        end(g, rear, false);

        rect(g, 10, 94, W - 20, 1, RULE);
        if (brake) {
            gauge(g, 0, "均衡风缸", s.value(EQUALIZING.name()));
            gauge(g, 1, "副风缸", s.value(AUXILIARY.name()));
        } else {
            gauge(g, 0, "总风缸", s.value(MAIN_RESERVOIR.name()));
            gauge(g, 1, "列车管", s.value(BRAKE_PIPE.name()));
        }
        gauge(g, 2, "制动缸", s.value(CYLINDER.name()));
        rect(g, 10, 160, W - 20, 1, RULE);
        text(g, "空气制动", 12, 172, TEXT);
        right(
                g,
                String.format(Locale.ROOT, "%.1f %%", force * 100),
                140,
                172,
                emergency ? WARN : TEXT);
        text(g, "折算制动力", 169, 172, TEXT);
        right(
                g,
                Double.isFinite(kn) ? String.format(Locale.ROOT, "%.2f kN", kn) : "无车轴定额",
                W - 12,
                172,
                Double.isFinite(kn) ? TEXT : SUBTLE);
    }

    private void end(GuiGraphics g, List<Terminal> ends, boolean front) {
        int x = front ? 48 : W - 48, y = 64;
        Terminal port = ends.isEmpty() ? null : ends.get(Math.min(offset, ends.size() - 1));
        int color = port == null ? SUBTLE : tint(type, port);
        center(g, front ? "前端塞门" : "后端塞门", x, 29, SUBTLE);
        if (port == null) {
            // No valve fitted: terminate the pipe instead of drawing a closed valve.
            int cap = front ? x + 11 : x - 11;
            rect(g, Math.min(cap, W / 2), y - 1, Math.abs(W / 2 - cap), 2, SUBTLE);
            rect(g, cap - 1, y - 5, 2, 10, SUBTLE);
            center(g, "未安装", x, 75, SUBTLE);
            return;
        }
        int left = front ? x : W / 2;
        rect(g, left, y - 1, Math.abs(W / 2 - x), 2, SUBTLE);
        rect(g, front ? x - 24 : x, y - 1, 24, 2, SUBTLE);
        if (port.linked()) {
            int socket = front ? x - 24 : x + 24;
            rect(g, socket - 1, y - 4, 2, 8, SUBTLE);
            rect(g, front ? socket - 4 : socket + 2, y - 4, 2, 8, SUBTLE);
            rect(g, front ? socket - 15 : socket + 4, y - 1, 11, 2, SUBTLE);
        }

        // The handle is parallel to the hose when open, upright when closed.
        rect(g, x - 10, y - 4, 20, 8, TEXT);
        rect(g, x - 8, y - 3, 16, 6, PAPER);
        rect(g, x - 6, y - 5, 12, 10, TEXT);
        rect(g, x - 5, y - 4, 10, 8, PAPER);
        if (port.open()) rect(g, x - 8, y - 1, 16, 2, color);
        else rect(g, x - 1, y - 4, 2, 8, color);
        rect(g, x - 1, y - 10, 2, 6, TEXT);
        if (port.open()) rect(g, front ? x - 3 : x - 13, y - 12, 16, 3, color);
        else rect(g, x - 1, y - 22, 3, 13, color);
        int direction = port.arrowDirection();
        if (direction != 0) arrow(g, (x + W / 2) / 2, y, direction, color == WARN ? WARN : BLUE);
        center(g, (port.open() ? "开" : "关") + "  " + path(type, port), x, 75, color);
    }

    private void arrow(GuiGraphics g, int x, int y, int direction, int color) {
        rect(g, x - 11, y - 1, 22, 2, color);
        for (int i = 0; i < 7; i++) {
            int h = 5 - 5 * i / 6;
            rect(g, x + direction * (4 + i), y - h - 1, 1, h * 2 + 2, color);
        }
    }

    private void gauge(GuiGraphics g, int row, String name, double value) {
        int y = 103 + row * 20;
        text(g, name, 12, y, TEXT);
        // Keep the label and the amount on one line, as on a paper test sheet.
        for (int i = 72; i < 262; i += 4) rect(g, i, y + 6, 1, 1, RULE);
        right(g, Math.round(value) + " kPa", W - 12, y, TEXT);
    }
}
