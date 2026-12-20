package cn.kycraft.kuayue.driving.client;

import static cn.kycraft.kuayue.driving.LkjSettings.Field.*;
import static cn.kycraft.kuayue.driving.client.DevicePaint.*;

import cn.kycraft.kuayue.driving.LkjPanels;
import cn.kycraft.kuayue.driving.LkjSettings;

import net.minecraft.client.gui.GuiGraphics;

/** TYX-II figures 2-5 and 2-24. Draw below menus, independently of the notice reader. */
final class LkjParameterWindow {
    private static final int YELLOW = 0xfffcfc54;
    private static final int SIZE = 20;

    static void draw(GuiGraphics g, LkjSettings p, LkjPanels.View panels) {
        var v = panels.confirmation();
        int width = Math.clamp((int) Math.ceil(textWidth(v.station(), SIZE)) + 10, 50, 134);
        int x = 92 - width / 2;
        fill(g, x, 83, width, 29, BLUE);
        border(g, x, 83, width, 29, WHITE);
        centered(g, v.station(), x + 4, 87, width - 8, SIZE, WHITE);

        fill(g, 191, 86, 319, 165, BLUE);
        border(g, 191, 86, 319, 165, WHITE);
        var prefix = p.display(TRAIN_TYPE);
        var train = ("无".equals(prefix) ? "" : prefix) + p.get(TRAIN_NUMBER);
        field(g, "司机号:", p.get(DRIVER), 201, 99, 271, 76, v.changed(DRIVER));
        field(
                g,
                "车  次:",
                train,
                351,
                99,
                419,
                86,
                v.changed(TRAIN_TYPE) || v.changed(TRAIN_NUMBER));
        field(g, "区段号:", p.get(SECTION), 201, 130, 271, 76, v.changed(SECTION));
        field(g, "车站号:", p.get(STATION), 351, 130, 419, 86, v.changed(STATION));
        field(g, "总重:", p.get(WEIGHT), 201, 161, 249, 49, v.changed(WEIGHT));
        field(g, "辆数:", p.get(CARS), 301, 161, 349, 45, v.changed(CARS));
        field(g, "计长:", p.display(LENGTH), 399, 161, 449, 56, v.changed(LENGTH));
        var vehicle = panels.values();
        boolean available = panels.showsEquipment() && vehicle.size() == 3;
        String model = available ? vehicle.get(0) : "";
        String id = available ? vehicle.get(1) : "";
        String wheel = available ? vehicle.get(2) : "";
        String diameter = wheel.isEmpty() ? "--" : Double.toString(Integer.parseInt(wheel) / 10.0);
        String vehicleLabel = model.isEmpty() ? "机车: --" : model + "(" + id + ")";
        fit(g, vehicleLabel, 201, 192, 142, SIZE, WHITE);
        field(g, "轮  径:", diameter, 349, 192, 419, 86, false);
        field(
                g,
                "车速等级:",
                LkjDisplay.choiceLabel(SPEED_CLASS, p.display(SPEED_CLASS)),
                201,
                223,
                287,
                216,
                v.changed(SPEED_CLASS));
    }

    private static void field(
            GuiGraphics g,
            String label,
            String value,
            int x,
            int y,
            int left,
            int width,
            boolean changed) {
        fit(g, label, x, y, left - x - 1, SIZE, WHITE);
        int w = Math.min(width, (int) Math.ceil(textWidth(value, SIZE)) + 2);
        if (changed) fill(g, left, y - 1, w, SIZE + 1, SELECT);
        fit(g, value, left + 1, y, width - 2, SIZE, changed ? YELLOW : WHITE);
    }
}
