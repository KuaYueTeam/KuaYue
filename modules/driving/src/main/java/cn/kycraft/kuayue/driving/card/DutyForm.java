package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.driving.data.LkjData.LineDirection;

import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import java.math.BigDecimal;
import java.util.*;

/** Editing overlay on the original 卡内信息显示 form. Readback always stays read-only. */
final class DutyForm {
    private final IckglLayout ui;
    private final IckglSession session;
    private final TextField driver,
            assistant,
            prefix,
            number,
            section,
            station,
            length,
            weight,
            cars;
    private boolean freight = true, helper;
    private LineDirection direction = LineDirection.DOWN;
    private String last = "";

    DutyForm(IckglLayout ui) {
        this.ui = ui;
        session = ui.session;
        driver = field("driver", 280, 18, 104);
        assistant = field("assistant", 280, 48, 104);
        section = field("section", 464, 18, 56);
        station = field("station", 464, 48, 56);
        prefix = field("prefix", 592, 18, 65);
        number = field("number", 729, 18, 56);
        length = field("length", 833, 18, 57);
        weight = field("weight", 584, 48, 72);
        cars = field("cars", 729, 48, 56);
        number.addEventListener(UIEvents.BLUR, e -> lookup());
        prefix.addEventListener(UIEvents.BLUR, e -> lookup());
        number.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER) lookup();
                });
        if (session.duty != null) fill(session.duty);
        ui.button(ui.content, "lead", "", 15, 213, 85, 24, false, () -> helper = false);
        ui.button(ui.content, "helper", "", 109, 213, 85, 24, false, () -> helper = true);
        ui.button(ui.content, "freight", "", 222, 213, 86, 24, false, () -> freight = true);
        ui.button(ui.content, "passenger", "", 325, 213, 86, 24, false, () -> freight = false);
        ui.button(ui.content, "duty_route", "交路车站…", 918, 122, 88, 25, true, this::stops);
        ui.button(
                ui.content,
                "duty_list",
                "出勤记录…",
                918,
                153,
                88,
                25,
                true,
                () -> pick(session.duties));
        ui.button(
                        ui.content,
                        "duty_direction",
                        "",
                        1014,
                        122,
                        87,
                        25,
                        true,
                        () ->
                                direction =
                                        direction == LineDirection.UP
                                                ? LineDirection.DOWN
                                                : LineDirection.UP)
                .style(
                        s ->
                                s.overlayTexture(
                                        ui.texture(
                                                p ->
                                                        p.center(
                                                                direction == LineDirection.DOWN
                                                                        ? "下行"
                                                                        : "上行",
                                                                0,
                                                                5,
                                                                87,
                                                                IckglPaint.BLACK))));
        ui.button(ui.content, "duty_base", "线路数据…", 1014, 153, 87, 25, true, ui::dataFolder);
        ui.button(
                ui.content,
                "duty_save",
                "保存出勤",
                440,
                209,
                95,
                29,
                true,
                () ->
                        ui.run(
                                () -> {
                                    capture();
                                    session.updateDuty(false);
                                }));
        ui.button(
                ui.content,
                "duty_delete",
                "删除记录",
                545,
                209,
                95,
                29,
                true,
                () ->
                        ui.run(
                                () -> {
                                    capture();
                                    session.updateDuty(true);
                                }));
    }

    void write() {
        ui.run(
                () -> {
                    capture();
                    session.beginNoticeWrite();
                });
    }

    boolean freight() {
        return freight;
    }

    boolean helper() {
        return helper;
    }

    private TextField field(String name, int x, int y, int w) {
        return ui.input(ui.content, "duty_" + name, "", x + 9, y + 106, w, 23);
    }

    private void lookup() {
        String train = prefix.getRawText().strip() + number.getRawText().strip();
        if (train.isBlank() || train.equalsIgnoreCase(last)) return;
        last = train;
        var matching = session.matches(train);
        if (matching.size() == 1) fill(matching.getFirst());
        else if (!matching.isEmpty())
            ui
                    .afterInput(
                            () -> {
                                if (!ui.modalVisible()) pick(matching);
                            });
    }

    private void pick(List<DutyCard.Duty> list) {
        ui.choose(
                "出勤信息",
                list.stream()
                        .map(
                                d ->
                                        d.train()
                                                + "    "
                                                + d.section()
                                                + "  "
                                                + (d.direction() == LineDirection.DOWN
                                                        ? "下行"
                                                        : "上行")
                                                + "    车站 "
                                                + d.station()
                                                + "    司机 "
                                                + d.driver())
                        .toList(),
                i -> fill(list.get(i)),
                0);
    }

    private void stops() {
        if (session.stops.isEmpty()) {
            ui.dataFolder();
            return;
        }
        ui.choose(
                "交路号、行别、车站号",
                session.stops.stream().map(DutyDesk.Stop::label).toList(),
                i -> {
                    var s = session.stops.get(i);
                    section.setValue("" + s.section(), false);
                    station.setValue("" + s.station(), false);
                    direction = s.direction();
                },
                0);
    }

    private void fill(DutyCard.Duty d) {
        session.duty = d;
        last = d.train();
        driver.setValue(d.driver(), false);
        assistant.setValue(d.assistant(), false);
        prefix.setValue(last.replaceAll("[0-9]", ""), false);
        number.setValue(last.replaceAll("[A-Z]", ""), false);
        section.setValue("" + d.section(), false);
        station.setValue("" + d.station(), false);
        length.setValue(displayLength(d.length()), false);
        cars.setValue(d.cars(), false);
        weight.setValue(d.weight(), false);
        direction = d.direction();
        helper = d.helper();
        freight = d.freight();
    }

    static String displayLength(String v) {
        return v.isEmpty() ? "" : new BigDecimal(v).movePointLeft(1).toPlainString();
    }

    void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {
        var fields = List.of(driver, assistant, prefix, number, section, station, length, weight, cars);
        for (int i = 0; i < fields.size(); i++) {
            var field = fields.get(i);
            String key = "duty." + i;
            if (!restore) view.putString(key, field.getRawText());
            else if (view.contains(key) && !field.getRawText().equals(view.getString(key)))
                field.setValue(view.getString(key), false);
        }
        if (!restore) {
            view.putBoolean("freight", freight);
            view.putBoolean("helper", helper);
            view.putBoolean("up", direction == LineDirection.UP);
        } else if (view.contains("freight")) {
            freight = view.getBoolean("freight");
            helper = view.getBoolean("helper");
            direction = view.getBoolean("up") ? LineDirection.UP : LineDirection.DOWN;
        }
    }

    void remember() {
        try {
            capture();
        } catch (IllegalArgumentException incomplete) {
            // Leaving an unfinished form must not reissue the previous train's details.
            session.duty = null;
        }
    }

    void capture() {
        try {
            String raw = length.getRawText().strip();
            if (!raw.isEmpty() && !raw.matches("[0-9]{1,3}(\\.[0-9])?"))
                throw new IllegalArgumentException("换长请填写至多一位小数");
            session.duty =
                    new DutyCard.Duty(
                            prefix.getRawText().strip() + number.getRawText().strip(),
                            driver.getRawText().strip(),
                            assistant.getRawText().strip(),
                            Integer.parseInt(section.getRawText().strip()),
                            Integer.parseInt(station.getRawText().strip()),
                            direction,
                            freight,
                            helper,
                            weight.getRawText().strip(),
                            cars.getRawText().strip(),
                            raw.isEmpty()
                                    ? ""
                                    : Integer.toString(
                                            new BigDecimal(raw).movePointRight(1).intValueExact()));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("请填写交路号、车站号和有效的编组数据");
        }
    }
}
