package cn.kycraft.kuayue.interlocking.survey;

/** Initial LDLib split percentages. The dividers can be dragged after opening. */
final class SurveyViewport {
    static final int MAIN_PERCENT = 75;
    static final int TOOLS_PERCENT = 13;

    /** Reserve a header and two service rows after subtracting editor chrome. */
    static int drawingPercent(int height) {
        int available = Math.max(1, height - 30);
        int table = Math.ceilDiv(96 * 100, available);
        return 100 - Math.clamp(table, 22, 31);
    }
}
