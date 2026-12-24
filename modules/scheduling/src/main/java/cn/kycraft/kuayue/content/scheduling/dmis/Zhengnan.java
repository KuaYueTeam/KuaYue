package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

/**
 * Hand-entered demonstration sheet. The cropped ends of the lines in fig. 1-1 are continued with
 * example times, not a historical timetable.
 */
public final class Zhengnan {
    private Zhengnan() {}

    public static DispatchPlan sample() {
        var d = new DispatchPlan();
        line(d, "30121", 1, 1, 17, 40, 61, 79, 100);
        line(d, "30122", -1, 4, 18, 18, 30, 44, 64, 84);
        line(d, "30123", 1, 0, 19, 26, 36, 60, 105, 146);
        line(d, "30124", -1, 4, 19, 38, 55, 75, 85, 96);
        line(d, "32219", 1, 6, 17, 57, 68, 76, 86, 95, 106, 116, 124, 137, 145, 155, 167, 178);
        line(d, "24001", 1, 6, 18, 4, 13, 21, 30, 39, 49, 57, 68, 79, 89, 101, 113, 124);
        line(d, "24003", 1, 6, 18, 12, 20, 28, 38, 47, 56, 66, 77, 86, 93, 105, 112, 125);
        line(d, "24005", 1, 6, 18, 26, 30, 35, 43, 51, 59, 65, 74, 86, 95, 103, 115, 123);
        line(d, "41011", 1, 6, 18, 28, 37, 45, 55, 63, 77, 85, 95, 104, 116, 126, 138, 148);
        line(d, "N975", 1, 6, 18, 58, 63, 70, 77, 83, 88, 94, 100, 106, 112, 118, 124, 130);
        line(d, "T97", 1, 6, 19, 11, 19, 24, 30, 37, 43, 48, 53, 58, 63, 68, 73, 78);
        line(d, "24007", 1, 6, 19, 23, 30, 38, 45, 54, 62, 73, 82, 93, 102, 114, 125, 134);
        line(d, "32201", 1, 6, 19, 32, 41, 50, 60, 68, 76, 86, 95, 106, 118, 128, 136, 148);
        line(d, "24006", -1, 18, 18, 51, 61, 72, 82, 93, 105, 117, 130, 141, 154, 162, 169, 179);
        line(d, "24008", -1, 18, 19, 25, 34, 46, 58, 70, 81, 93, 105, 116, 129, 139, 148, 155);
        line(d, "T98", -1, 18, 19, 57, 63, 69, 75, 81, 87, 93, 99, 105, 111, 117, 123, 129);
        line(d, "41012", -1, 18, 20, 21, 34, 47, 56, 66, 75, 84, 95, 107, 118, 128, 139, 151);
        line(d, "K186", -1, 18, 20, 43, 50, 56, 62, 68, 74, 81, 87, 94, 101, 107, 114, 120);
        line(d, "T99", 1, 6, 22, 3, 9, 14, 20, 25, 30, 35, 39, 44, 50, 56, 62, 69);
        line(d, "24009", 1, 6, 22, 19, 28, 37, 45, 53, 63, 74, 82, 95, 106, 115, 123, 134);
        d.trains.get(0).at(3).dep = 1105;
        d.trains.get(1).at(1).dep = 1150;
        d.trains.get(2).at(2).dep = 1207;
        d.trains.get(2).at(3).dep = 1271;
        for (var train : d.trains) for (var call : train.calls) call.plannedDep = call.dep;
        d.marks.add(new Mark("站内天窗修", 1, 1210, 1259, "上下行综合天窗修"));
        d.marks.getFirst().label = "中";
        d.labels.put("0:0", "F26031");
        d.labels.put("0:1", "F25960");
        d.labels.put("7:1", "24026");
        return d;
    }

    private static void line(DispatchPlan d, String n, int step, int row, int h, int... offsets) {
        var t = new Train(n);
        for (int k : offsets) {
            t.add(row, h * 60 + k);
            t.end().actual(h * 60 + k <= CLOCK);
            t.end().track = step > 0 ? "Ⅰ" : "Ⅱ";
            row += step;
        }
        d.trains.add(t);
    }
}
