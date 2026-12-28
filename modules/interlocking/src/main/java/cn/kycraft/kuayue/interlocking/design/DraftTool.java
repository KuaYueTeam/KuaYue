package cn.kycraft.kuayue.interlocking.design;

import java.util.List;

/** A mode of one drawing surface. Palette entries and menu commands never become modes. */
enum DraftTool {
    SELECT("选择"), NORMAL("指定定位"), PAIR("双动道岔"), ROUTE("进路"),
    GUARD("防护道岔"), FOLLOW("带动道岔"), SIDING("股道"), SECTION("区段"),
    SIGNAL("信号显示"), BLOCK("闭塞"), SCOPE("管辖"),
    PLACE("放置"), CONNECT("接线"), TRACE("追线"),
    DRAW("绘制"), SAMPLE("采样"), ERASE("擦除"), ASSOCIATE("关联"), TEST_LAMP("试灯"),
    CHANGES("设计变更");

    final String title;
    DraftTool(String title) { this.title = title; }

    enum Sheet {
        STATION("站场图", SELECT, NORMAL, PAIR, ROUTE, GUARD, FOLLOW, SIDING, SECTION, SIGNAL, BLOCK, SCOPE),
        CIRCUIT("电路图", SELECT, PLACE, CONNECT, TRACE, CHANGES),
        PANEL("控制台", SELECT, DRAW, SAMPLE, ERASE, ASSOCIATE, TEST_LAMP, CHANGES);

        final String title;
        final List<DraftTool> tools;

        Sheet(String title, DraftTool... tools) {
            this.title = title;
            this.tools = List.of(tools);
        }
    }
}
