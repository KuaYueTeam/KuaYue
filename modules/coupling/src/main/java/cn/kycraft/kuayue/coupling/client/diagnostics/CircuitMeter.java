package cn.kycraft.kuayue.coupling.client.diagnostics;

import cn.kycraft.kuayue.coupling.diagnostics.*;
import cn.kycraft.kuayue.coupling.diagnostics.VehicleBus.*;

import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

final class CircuitMeter extends TerminalMeter {
    CircuitMeter(VehicleMonitor menu, VehicleBus type) {
        super(menu, type);
    }

    static String title(String key) {
        return switch (key) {
            case "master" -> "主控";
            case "reverser" -> "换向";
            case "traction" -> "牵引给定";
            case "train_brake" -> "列车制动";
            case "independent_brake" -> "单独制动";
            case "emergency" -> "紧急制动";
            case "speed_blocks_per_tick" -> "速度";
            case "compressor_enable" -> "空压机许可";
            case "brake_enable" -> "制动机许可";
            case "compressor" -> "空压机";
            case "distributor" -> "制动机";
            case "compressor_running" -> "打风";
            case "pipe_emergency" -> "管路紧急";
            case "applied_brake" -> "制动反馈";
            case "main_target_kpa" -> "总风定压";
            case "pipe_target_kpa" -> "列车管定压";
            case "main_pipe_kpa" -> "总风管";
            case "main_reservoir_kpa" -> "总风缸";
            case "brake_pipe_kpa" -> "列车管";
            case "equalizing_kpa" -> "均衡风缸";
            case "auxiliary_kpa" -> "副风缸";
            case "cylinder_kpa" -> "制动缸";
            default -> "扩展";
        };
    }

    private static String level(Reading r) {
        if (!Double.isFinite(r.value())) return "—";
        if (r.key().endsWith("_kpa")) return String.format(Locale.ROOT, "%.1f kPa", r.value());
        if (r.key().equals("speed_blocks_per_tick"))
            return String.format(Locale.ROOT, "%.4f", r.value());
        if (r.value() == Math.rint(r.value())) return Long.toString(Math.round(r.value()));
        return String.format(Locale.ROOT, "%.3f", r.value());
    }

    void draw(GuiGraphics g, int mx, int my) {
        var s = menu.sample(type);
        if (s == null) return;
        int count = s.values().size();
        limit(count, 12);
        heading(g, "控制电路", count + " 根线路");
        text(g, "名称", 11, 23, SUBTLE);
        text(g, "触点", 86, 23, SUBTLE);
        right(g, "源数", 245, 23, SUBTLE);
        right(g, "电路值", 318, 23, SUBTLE);
        columnRule(g);
        for (int i = 0; i < 12 && i + offset < count; i++) {
            var r = s.values().get(i + offset);
            int y = 36 + i * ROW_HEIGHT;
            boolean over = mx >= 0 && mx < W && my >= y && my < y + ROW_HEIGHT;
            dataRow(g, i, y, over);
            int color =
                    !Double.isFinite(r.value())
                            ? SUBTLE
                            : r.drivers() == 0 && r.value() != 0 ? AMBER : TEXT;
            text(g, title(r.key()), 11, y + 3, TEXT);
            text(g, clip(r.key(), 132), 86, y + 3, SUBTLE);
            right(g, Integer.toString(r.drivers()), 240, y + 3, SUBTLE);
            right(g, clip(level(r), 69), 318, y + 3, color);
        }
        scroll(g, 328, 36, 12 * ROW_HEIGHT, offset, count, 12);
    }
}
