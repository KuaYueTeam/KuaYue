package cn.kycraft.kuayue.dispatch.document.client;

import cn.kycraft.kuayue.dispatch.document.RailwayForm;

import java.util.ArrayList;
import java.util.List;

/** Writable areas in the printed artwork's logical coordinates. A negative row denotes a header. */
final class FormLayout {
    static final int[] SHUNT_A = {15, 106, 263, 387, 511, 635, 777};
    static final int[] SHUNT_B = {15, 110, 255, 344, 485, 627, 790};
    static final int[] LOG = {20, 85, 160, 260, 458, 573, 680, 814, 909, 1040};
    static final int[] CTC = {20, 101, 249, 327, 406, 500, 595, 673, 746, 833, 927, 1040};
    static final int[] LIGHT = {20, 67, 114, 275, 322, 451, 498, 545, 592, 730};

    record Field(String key, int row, int x, int y, int w, int h) {}

    private final List<Field> fields = new ArrayList<>();

    FormLayout(RailwayForm form) {
        switch (form) {
            case ROUTE_TICKET, ROUTE_TICKET_COPY -> {
                box("record", 282, 95, 67, 24);
                box("train", 310, 141, 103, 23);
                box("from", 22, 225, 184, 40);
                box("to", 322, 225, 184, 40);
                box("station", 21, 338, 101, 25);
                box("number", 392, 338, 106, 25);
            }
            case GREEN_PERMIT -> {
                box("number", 458, 83, 65, 20);
                box("train", 260, 178, 64, 20);
                box("track", 396, 178, 60, 20);
                signature();
            }
            case RED_PERMIT -> {
                box("number", 458, 63, 65, 20);
                box("train", 274, 102, 55, 19);
                box("from", 401, 102, 56, 19);
                box("to", 493, 102, 56, 19);
                box("previousHour", 73, 140, 54, 19);
                box("previousMinute", 145, 140, 54, 19);
                box("previousTrain", 289, 140, 54, 19);
                box("receiveTrain", 90, 226, 55, 19);
                box("firstHour", 90, 263, 55, 19);
                box("firstMinute", 163, 263, 55, 19);
                box("firstTrain", 290, 263, 55, 19);
                box("secondHour", 453, 263, 55, 19);
                box("secondMinute", 526, 263, 55, 19);
                box("secondTrain", 73, 300, 55, 19);
                signature();
            }
            case DISPATCH_ORDER -> {
                box("year", 219, 61, 66, 24);
                box("month", 310, 61, 44, 24);
                box("day", 379, 61, 44, 24);
                box("hour", 448, 61, 44, 24);
                box("minute", 517, 61, 44, 24);
                box("number", 624, 61, 83, 24);
                box("recipient", 221, 132, 168, 29);
                box("dispatcher", 601, 132, 168, 29);
                box("content", 225, 202, 540, 254);
                box("station", 483, 497, 94, 24);
                box("duty", 690, 497, 90, 24);
            }
            case SHUNTING_AUTHORITY -> {
                box("number", 238, 106, 298, 20);
                box("hour", 111, 186, 32, 20);
                box("minute", 163, 186, 32, 20);
                box("locomotive", 242, 186, 62, 20);
                box("section", 412, 186, 61, 20);
                box("station", 84, 322, 104, 21);
                box("duty", 494, 298, 111, 21);
                date(322, 370);
            }
            case LIGHT_VEHICLE_PERMIT -> {
                box("month", 24, 227, 39, 19);
                box("day", 24, 307, 39, 19);
                box("type", 72, 220, 37, 130);
                box("from", 150, 229, 87, 20);
                box("fromKm", 135, 258, 83, 20);
                box("to", 150, 309, 87, 20);
                box("toKm", 135, 338, 83, 20);
                box("direction", 280, 220, 37, 130);
                box("startHour", 351, 254, 29, 20);
                box("startMinute", 401, 254, 29, 20);
                box("endHour", 351, 309, 29, 20);
                box("endMinute", 401, 309, 29, 20);
                box("purpose", 456, 220, 37, 130);
                box("leader", 503, 220, 37, 130);
                box("number", 550, 220, 37, 130);
                box("duty", 600, 250, 122, 60);
                box("notes", 124, 409, 594, 75);
            }
            case CTC_MODE_LOG -> table(CTC, 182, 46, 12, 0, "number", "reason", "inDate", "inTime",
                    "inDispatcher", "inDuty", "outDate", "outTime", "outDispatcher", "outDuty", "notes");
            case DISPATCH_ORDER_LOG -> table(LOG, 176, 62, 9, 0, "date", "time", "number",
                    "recipient", "content", "repeater", "receiver", "dispatcher", "read");
            case WRITTEN_NOTICE -> {
                box("train", 58, 112, 64, 20);
                signature();
            }
            case DEPARTURE_ROUTE_NOTICE -> {
                box("number", 491, 93, 66, 20);
                box("train", 428, 155, 50, 20);
                box("track", 542, 155, 35, 20);
                box("signal", 68, 208, 47, 20);
                box("passingTrain", 387, 208, 53, 20);
                signature();
            }
            case SEPARATION_CHART -> { /* Reference table, no blanks. */ }
            case SHUNTING_NOTICE -> {
                box("number", 584, 13, 57, 19);
                date(287, 39);
                box("train", 147, 76, 92, 19);
                times(396, 669, 76);
                table(SHUNT_A, 166, 26, 30, 1, "via", "line", "attach", "detach", "notes");
                box("compiler", 305, 950, 159, 20);
            }
            case SHUNTING_NOTICE_B -> {
                date(241, 32);
                box("number", 477, 32, 36, 18);
                box("train", 248, 57, 48, 18);
                times(352, 482, 57);
                table(SHUNT_B, 136, 26, 20, 1, "via", "line", "attach", "detach", "notes");
                box("diagram", 23, 682, 759, 23);
                box("passenger", 210, 711, 174, 20);
                box("arrival", 590, 711, 191, 20);
                box("leader", 210, 737, 174, 20);
                box("supervisor", 590, 737, 191, 20);
                box("duty", 377, 765, 137, 19);
            }
        }
    }

    List<Field> fields() {
        return List.copyOf(fields);
    }

    private void signature() {
        box("station", 171, 342, 111, 21);
        box("duty", 501, 318, 108, 21);
        date(366, 385);
    }

    private void date(int x, int y) {
        box("year", x, y, 59, 18);
        box("month", x + 80, y, 39, 18);
        box("day", x + 140, y, 39, 18);
    }

    private void times(int start, int end, int y) {
        box("startHour", start, y, 36, 18);
        box("startMinute", start + 59, y, 36, 18);
        box("endHour", end, y, 36, 18);
        box("endMinute", end + 59, y, 36, 18);
    }

    private void box(String key, int x, int y, int w, int h) {
        fields.add(new Field(key, -1, x, y, w, h));
    }

    private void table(int[] columns, int y, int pitch, int rows, int first, String... names) {
        for (int row = 0; row < rows; row++) {
            for (int i = 0; i < names.length; i++) {
                int x = columns[first + i];
                fields.add(new Field(names[i], row, x + 4, y + row * pitch + 3,
                        columns[first + i + 1] - x - 8, pitch - 6));
            }
        }
    }
}
