package cn.kycraft.kuayue.dispatch.document.client;

import cn.kycraft.kuayue.dispatch.document.RailwayForm;

import java.util.ArrayList;
import java.util.List;

import static cn.kycraft.kuayue.dispatch.document.client.FormLayout.*;

/** The printed layer is laid out once per form. Labels are measured by the active game font. */
final class FormArtwork {
    private static final int INK = 0xff1d1c19;
    private static final int STAMP = 0xffb42c20;

    record Rule(float x1, float y1, float x2, float y2, float thickness, int color) {}
    record Label(int x, int y, int width, int size, String text, boolean bold, int color) {}

    final List<Rule> rules = new ArrayList<>();
    final List<Label> labels = new ArrayList<>();
    final int color;
    private final RailwayForm form;
    private final int width;
    private final int height;

    FormArtwork(RailwayForm form) {
        this.form = form;
        width = form.width;
        height = form.height;
        color = switch (form) {
            case GREEN_PERMIT -> 0xfface0ae;
            case RED_PERMIT -> 0xfff4a49d;
            case ROUTE_TICKET, ROUTE_TICKET_COPY -> 0xfff5ebd4;
            default -> 0xfffffdf5;
        };
        switch (form) {
            case ROUTE_TICKET, ROUTE_TICKET_COPY -> ticket();
            case GREEN_PERMIT -> green();
            case RED_PERMIT -> red();
            case DISPATCH_ORDER -> order();
            case SHUNTING_AUTHORITY -> authority();
            case LIGHT_VEHICLE_PERMIT -> light();
            case DISPATCH_ORDER_LOG -> log();
            case CTC_MODE_LOG -> ctc();
            case WRITTEN_NOTICE -> written();
            case DEPARTURE_ROUTE_NOTICE -> departure();
            case SEPARATION_CHART -> separation();
            case SHUNTING_NOTICE, SHUNTING_NOTICE_B -> shunting(form == RailwayForm.SHUNTING_NOTICE_B);
        }
    }

    private void line(int x1, int y1, int x2, int y2) {
        rules.add(new Rule(x1, y1, x2, y2, 1.6f, INK));
    }

    private void rect(int x, int y, int w, int h) {
        line(x, y, x + w, y);
        line(x + w, y, x + w, y + h);
        line(x + w, y + h, x, y + h);
        line(x, y + h, x, y);
    }

    private void center(int x, int y, int size, String text) {
        write(x, y, 0, size, text, false);
    }

    private void title(int y, int size, String text) {
        write(width / 2, y, 0, size, text, true);
    }

    private void span(int x1, int x2, int y, int size, String text) {
        write((x1 + x2) / 2, y, x2 - x1, size, text, false);
    }

    private void write(int x, int y, int fit, int size, String text, boolean bold) {
        labels.add(new Label(x, y, fit == 0 ? size * text.length() : fit, size, text, bold, INK));
    }

    private void vertical(int x, int y, int spacing, int size, String text) {
        for (int i = 0; i < text.length(); i++)
            center(x, y + i * spacing, size, text.substring(i, i + 1));
    }

    private void lines(int x, int y, int pitch, int size, String... lines) {
        column(x, y, pitch, size, 0, lines);
    }

    private void column(int x, int y, int pitch, int size, int maxWidth, String... lines) {
        for (String line : lines) {
            write(x, y, maxWidth, size, line, false);
            y += pitch;
        }
    }

    private void frame() {
        rect(10, 10, width - 20, height - 20);
    }

    private void dots(int x, int y, int length) {
        for (int i = 0; i < length; i += 5) line(x + i, y + 1, x + i + 2, y + 1);
    }

    private void date(int x, int y, String suffix) {
        center(x + 70, y + 9, 17, "年");
        center(x + 130, y + 9, 17, "月");
        span(x + 181, x + 198 + suffix.length() * 17, y + 9, 17, "日" + suffix);
    }

    private void signature() {
        span(284, 559, 353, 17, "站（站名印）车站值班员（签名）");
        date(366, 385, "填发");
    }

    private void permitNumber(int y) {
        center(446, y, 17, "第");
        dots(458, y + 10, 65);
        center(535, y, 17, "号");
    }

    private void ticket() {
        frame();
        title(53, 30, "路　　票");
        span(145, 277, 108, 21, "电话记录  第");
        center(362, 108, 21, "号");
        center(264, 153, 21, "车　次");
        line(310, 166, 413, 166);
        rules.add(new Rule(215, 245, 290, 245, 14, INK));
        for (int i = 0; i < 23; i++) {
            float radius = 19 * (1 - i / 23f);
            rules.add(new Rule(290 + i, 245 - radius, 290 + i, 245 + radius, 1.5f, INK));
        }
        span(125, 242, 351, 18, "站（站名印）");
        center(364, 351, 18, "编号");
        if (form == RailwayForm.ROUTE_TICKET_COPY) {
            for (int i = 0; i < 32; i++) {
                double a = Math.PI * i / 16;
                double b = Math.PI * (i + 1) / 16;
                rules.add(new Rule(458 + (float) Math.cos(a) * 30, 68 + (float) Math.sin(a) * 30,
                        458 + (float) Math.cos(b) * 30, 68 + (float) Math.sin(b) * 30, 3, STAMP));
            }
            labels.add(new Label(458, 68, 39, 35, "副", true, STAMP));
        }
    }

    private void green() {
        frame();
        title(55, 25, "许 可 证");
        permitNumber(93);
        span(57, 624, 142, 18, "在出站（进路）信号机故障、未设出站信号机、列车头部越过出站（进");
        span(21, 258, 189, 18, "路）信号机的情况下，准许第");
        dots(260, 199, 64);
        span(326, 394, 189, 18, "次列车由");
        dots(396, 199, 60);
        span(458, 544, 189, 18, "线上发车。");
        signature();
    }

    private void red() {
        frame();
        title(43, 24, "许 可 证");
        permitNumber(73);
        span(54, 272, 113, 18, "现在一切电话中断，准许第");
        span(331, 399, 113, 18, "次列车自");
        span(458, 492, 113, 18, "站至");
        span(551, 624, 113, 18, "站，本列");
        span(19, 71, 151, 18, "车前于");
        center(136, 151, 18, "时");
        span(200, 287, 151, 18, "分发出的第");
        span(345, 521, 151, 18, "次列车，邻站到达通知");
        lines(535, 138, 25, 18, "已", "未");
        span(555, 599, 151, 18, "收到。");
        title(195, 23, "通 知 书");
        span(50, 88, 237, 18, "1. 第");
        span(146, 486, 237, 18, "次列车到达你站后，准接你站发出的列车。");
        span(50, 88, 274, 18, "2. 于");
        center(154, 274, 18, "时");
        span(219, 288, 274, 18, "分发出第");
        span(346, 451, 274, 18, "次列车，并于");
        center(517, 274, 18, "时");
        span(582, 617, 274, 18, "分再");
        span(19, 71, 311, 18, "发出第");
        span(130, 198, 311, 18, "次列车。");
        for (var f : new FormLayout(form).fields()) {
            if (f.y() > 80 && f.y() <= 300) dots(f.x(), f.y() + 20, f.w());
        }
        signature();
    }

    private void authority() {
        frame();
        lines(231, 38, 29, 21, "出站", "跟踪");
        write(345, 53, 0, 24, "调车通知书", true);
        span(72, 236, 117, 18, "对方站承认的号码第");
        dots(238, 127, 298);
        span(538, 564, 117, 18, "号，");
        center(68, 197, 18, "准许");
        lines(99, 184, 26, 18, "自", "至");
        center(153, 197, 18, "时");
        center(205, 197, 18, "分");
        lines(229, 184, 26, 18, "起", "止");
        dots(242, 207, 62);
        span(306, 410, 197, 18, "机车由车站向");
        dots(412, 207, 61);
        center(493, 197, 18, "区间");
        lines(537, 184, 26, 17, "出站", "跟踪");
        center(588, 197, 18, "调车。");
        span(190, 553, 333, 18, "站（站名印）车站值班（扳道）员（签名）");
        date(322, 370, "填发");
    }

    private void written() {
        frame();
        title(49, 22, "书　面　通　知");
        center(46, 123, 17, "第");
        line(58, 133, 122, 133);
        span(124, 188, 123, 17, "次司机：");
        span(69, 611, 171, 17, "监督器上不能确认第一个闭塞分区空闲，以在瞭望距离内能随时停车的速度，");
        span(37, 514, 220, 17, "最高不超过20km/h，运行至第一架通过信号机，按其显示的要求执行。");
        signature();
    }

    private void departure() {
        frame();
        title(48, 21, "半自动闭塞发车进路通知书");
        center(473, 104, 17, "第");
        center(572, 104, 17, "号");
        span(43, 426, 166, 16, "1. 在列车头部越过发车进路信号机的情况下，准许第");
        span(480, 540, 166, 16, "次列车由");
        span(579, 631, 166, 16, "线发车。");
        span(32, 66, 219, 16, "2. 在");
        span(117, 385, 219, 16, "发车进路信号机故障的情况下，准许第");
        span(442, 628, 219, 16, "次列车越过该发车进路信号机。");
        for (var f : new FormLayout(form).fields()) {
            if (f.y() < 300) line(f.x(), f.y() + 21, f.x() + f.w(), f.y() + 21);
        }
        signature();
    }

    private void order() {
        title(33, 26, "调 度 命 令");
        for (var f : new FormLayout(form).fields()) {
            if (f.y() == 61 || f.y() == 497) dots(f.x(), f.y() + 23, f.w());
        }
        int[] years = {298, 367, 436, 505, 574, 611, 720};
        for (int i = 0; i < years.length; i++) center(years[i], 74, 21, "年月日时分第号".substring(i, i + 1));
        rect(20, 94, 760, 380);
        line(20, 190, 780, 190);
        line(210, 94, 210, 474);
        line(400, 94, 400, 190);
        line(590, 94, 590, 190);
        center(115, 142, 21, "受令处所");
        center(495, 142, 21, "调度员姓名");
        center(115, 332, 21, "内　容");
        center(438, 510, 20, "受令车站");
        center(636, 510, 20, "车站值班员");
    }

    private void light() {
        title(30, 23, "轻 型 车 辆 使 用 书");
        rect(20, 51, 710, 455);
        for (int i = 1; i < LIGHT.length - 1; i++)
            line(LIGHT[i], 51, LIGHT[i], i == 2 ? 506 : 393);
        line(20, 203, 730, 203);
        line(20, 393, 730, 393);
        vertical(44, 86, 27, 18, "使用日期");
        vertical(91, 94, 68, 18, "车种");
        center(194, 126, 18, "使 用 区 间");
        vertical(298, 86, 27, 18, "上下行别");
        center(387, 126, 18, "起 讫 时 间");
        vertical(475, 86, 27, 18, "使用目的");
        vertical(521, 86, 40, 18, "负责人");
        vertical(569, 86, 27, 18, "承认号码");
        vertical(649, 89, 39, 18, "承认站");
        vertical(678, 75, 26, 18, "车站值班员");
        lines(44, 259, 80, 17, "月", "日");
        lines(137, 240, 80, 17, "自", "至");
        lines(251, 240, 80, 17, "站", "站");
        lines(240, 269, 80, 17, "公里", "公里");
        lines(338, 265, 55, 17, "自", "至");
        lines(390, 265, 55, 17, "时", "时");
        lines(440, 265, 55, 17, "分", "分");
        center(67, 450, 17, "注意事项");
    }


    private void ctc() {
        title(36, 25, "CTC 控制模式转换登记簿");
        rect(20, 62, 1020, 672);
        for (int i = 1; i < CTC.length - 1; i++) {
            boolean top = i == 1 || i == 2 || i == 6 || i == 10;
            line(CTC[i], top ? 62 : 112, CTC[i], 734);
        }
        line(249, 112, 927, 112);
        for (int i = 0; i < 12; i++) line(20, 182 + 46 * i, 1040, 182 + 46 * i);
        center(61, 122, 22, "顺号");
        lines(175, 89, 33, 21, "分散自律转为", "非常站控", "的原因");
        center(422, 87, 22, "转入非常站控");
        center(761, 87, 22, "转回分散自律");
        for (int i : new int[]{2, 6}) {
            lines((CTC[i] + CTC[i + 1]) / 2, 131, 32, 20, "月", "日");
            lines((CTC[i + 1] + CTC[i + 2]) / 2, 131, 32, 20, "时", "分");
            lines((CTC[i + 2] + CTC[i + 3]) / 2, 131, 32, 20, "列车", "调度员");
            lines((CTC[i + 3] + CTC[i + 4]) / 2, 131, 32, 20, "车站", "值班员");
        }
        center(984, 122, 22, "备注");
    }
    private void log() {
        title(38, 28, "调度命令登记簿");
        rect(20, 70, 1020, 664);
        for (int i = 1; i < LOG.length - 1; i++)
            line(LOG[i], i == 3 || i == 4 ? 106 : 70, LOG[i], 734);
        for (int i = 0; i < 9; i++) line(20, 176 + 62 * i, 1040, 176 + 62 * i);
        line(160, 106, 573, 106);
        lines(52, 108, 30, 21, "月", "日");
        lines(122, 108, 30, 21, "发出", "时刻");
        center(366, 88, 21, "命　　令");
        center(210, 141, 21, "号　码");
        center(359, 141, 21, "受令及抄知处所");
        center(516, 141, 21, "内　容");
        lines(627, 108, 30, 21, "复诵人", "姓名");
        lines(747, 108, 30, 21, "接受命令", "人姓名");
        lines(861, 108, 30, 21, "调度员", "姓名");
        lines(975, 94, 29, 21, "阅读", "时刻", "（签名）");
    }

    private void shunting(boolean typeB) {
        int[] x = typeB ? SHUNT_B : SHUNT_A;
        int top = typeB ? 84 : 114;
        int count = typeB ? 20 : 30;
        int bottom = top + (count + 2) * 26;
        title(typeB ? 17 : 22, 17, typeB ? "调车作业通知单（乙种）" : "调车作业通知单（甲种）");
        if (typeB) {
            date(241, 32, "");
            center(466, 41, 16, "第");
            center(524, 41, 16, "号");
            center(236, 66, 16, "第");
            center(323, 66, 16, "次列车");
            center(399, 66, 16, "时");
            center(465, 66, 16, "分起");
            center(529, 66, 16, "时");
            center(594, 66, 16, "分止");
        } else {
            date(287, 39, "");
            center(572, 22, 17, "第");
            center(653, 22, 17, "号");
            center(75, 85, 17, "调");
            lines(120, 72, 25, 16, "编组", "解体");
            center(267, 85, 17, "次列车");
            center(372, 85, 17, "开始");
            center(443, 85, 17, "时");
            center(503, 85, 17, "分");
            center(635, 85, 17, "终了");
            center(716, 85, 17, "时");
            center(776, 85, 16, "分");
        }
        rect(x[0], top, x[6] - x[0], bottom - top);
        for (int i = 1; i < 6; i++) line(x[i], i == 4 ? top + 26 : top, x[i], bottom);
        line(x[3], top + 26, x[5], top + 26);
        center((x[0] + x[1]) / 2, top + 26, 16, "顺序");
        center((x[1] + x[2]) / 2, top + 26, 16, typeB ? "经由" : "经　由");
        center((x[2] + x[3]) / 2, top + 26, 16, typeB ? "线别" : "线　别");
        center((x[3] + x[5]) / 2, top + 13, 16, "车　数");
        center((x[3] + x[4]) / 2, top + 39, 16, "挂");
        center((x[4] + x[5]) / 2, top + 39, 16, "摘");
        center((x[5] + x[6]) / 2, top + 26, 16, "记　事");
        for (int i = 0; i < count; i++) {
            int y = top + 52 + 26 * i;
            line(x[0], y, x[6], y);
            center((x[0] + x[1]) / 2, y + 13, 16, String.valueOf(i + 1));
        }
        if (typeB) {
            rect(15, bottom, 775, 104);
            line(15, 708, 790, 708);
            line(15, 734, 790, 734);
            for (int left : new int[]{203, 393, 582}) line(left, 708, left, 760);
            center(403, 669, 16, "线路示意图");
            lines(109, 721, 26, 16, "旅客列车车次", "调车领导人");
            lines(488, 721, 26, 16, "预计到开时刻", "值班干部签字");
            center(332, 775, 16, "车站值班员");
        } else {
            center(265, 960, 16, "编制人：");
        }
    }

    private void triangle(int x, int y, int n) {
        line(x, y - 14, x - 12, y + 9);
        line(x - 12, y + 9, x + 12, y + 9);
        line(x + 12, y + 9, x, y - 14);
        center(x, y + 1, 11, Integer.toString(n));
    }

    private void separation() {
        title(38, 26, "铁路车辆编组隔离表");
        rect(24, 77, 1152, 642);
        int[] borders = {196, 262, 455, 490, 523, 586, 651, 685, 719};
        for (int y : new int[]{196, 262, 455, 490, 586, 651}) line(24, y, 1176, y);
        for (int y : new int[]{523, 685}) line(74, y, 888, y);
        for (int x = 408; x <= 888; x += 80) line(x, 77, x, 719);
        line(359, 196, 359, 719);
        line(94, 196, 94, 262);
        line(74, 490, 74, 586);
        line(74, 651, 74, 719);
        line(24, 115, 359, 196);
        line(35, 77, 408, 196);
        line(228, 77, 408, 196);
        vertical(377, 103, 21, 13, "隔离对象");
        lines(69, 151, 18, 13, "货物种类", "（品名编号）");
        for (int i = 0; i < 4; i++)
            center(100 + 25 * i, 113 + 9 * i, 13, "隔离标记".substring(i, i + 1));
        for (int i = 0; i < 6; i++)
            center(184 + 24 * i, 88 + 13 * i, 12, "最少隔离辆数".substring(i, i + 1));
        column(448, 104, 16, 12, 74, "距牵引的内", "燃、电力机车，", "推进运行或后", "部补机及使用", "火炉的车辆");
        lines(528, 128, 18, 12, "距乘坐旅客的", "车辆");
        column(608, 87, 14, 12, 74, "距装载雷管及", "导　爆　索", "（11001、", "11002、", "11007、", "11008）的车辆");
        triangle(608, 182, 7);
        lines(688, 89, 16, 12, "距装载除雷管", "及导爆索以外", "爆炸品的车辆");
        triangle(688, 145, 8);
        lines(768, 119, 18, 12, "距装载易燃普", "通货物的敞", "车、平车");
        lines(848, 119, 18, 12, "距装载高出车", "帮易窜动货物", "的车辆");
        center(1032, 137, 14, "备　　　注");
        lines(59, 218, 22, 12, "气体（含", "空罐车）");
        lines(159, 208, 21, 13, "易燃气体", "非易燃无毒气体", "毒性气体");
        lines(139, 277, 20, 13, "一级易燃液体", "一级易燃固体", "一级易于自燃的物质",
                "一级氧化性物质", "有机过氧化物", "一级毒性物质（剧毒品）", "一级酸性腐蚀性物质",
                "一级碱性腐蚀性物质", "一级其他腐蚀性物质");
        center(192, 473, 13, "放射性物质（物品）（矿石、矿砂除外）");
        vertical(49, 509, 29, 12, "七〇七");
        center(216, 507, 13, "一　　　级");
        center(216, 554, 13, "二　　　级");
        lines(192, 609, 21, 13, "敞车、平车装载的易燃普通货物", "及敞车装载的散装硫磺");
        vertical(49, 663, 22, 13, "爆炸品");
        span(79, 354, 668, 13, "雷管及导爆索（11001、11002、11007、11008）");
        center(216, 702, 13, "除雷管及导爆索以外的爆炸品");
        String[] rows = {"444422", "23342 ", "24××21", "444442", "444442", "2222  ", "44 422", "444 22"};
        for (int i = 0; i < rows.length; i++) {
            int y = (borders[i] + borders[i + 1]) / 2;
            triangle(383, y, i + 1);
            for (int j = 0; j < 6; j++) {
                char value = rows[i].charAt(j);
                if (value != ' ') center(448 + 80 * j, y, 13, String.valueOf(value));
            }
        }
        lines(1032, 219, 22, 13, "气体类危险货物空罐车每列至多编挂三组，", "各组之间至少隔离十辆车。");
        lines(1032, 306, 22, 13, "原油车与机车、使用火炉的车辆可不隔离。", "硝酸铵车与机车及使用火炉的车辆之间", "至少隔离四辆。");
        center(1032, 473, 13, "× 表示不得同列编组");
        lines(1032, 521, 30, 13, "一级与二级同列时至少隔离两辆。", "站停间隔至少十米，禁止明火靠近。");
        lines(1032, 598, 20, 13, "规定区段和季节内，未涂防火剂的腐朽木材", "与牵引机车隔离十辆。有困难时由铁路局", "与邻局商定隔离办法。");
        lines(259, 738, 22, 13, "注　1. 小运转列车及调车隔离办法由铁路局制定。",
                "2. 三角标记车辆与装载蜜蜂的车辆按有关规定办理。", "3. 非气体类危险货物的空罐车可不隔离。");
    }
}
