package cn.kycraft.kuayue.driving.editor;

/** Row offsets and the matching classic scrollbar thumb, independent of GUI scale. */
record CompilerScroll(int offset, int maximum, int thumbTop, int thumbHeight, int travel) {
    static final int ARROW = 18;

    static CompilerScroll of(int height, int total, int visible, int requestedOffset) {
        int maximum = Math.max(0, total - visible);
        int offset = Math.clamp(requestedOffset, 0, maximum);
        int track = Math.max(0, height - ARROW * 2);
        int thumb = maximum == 0 ? track
                : Math.min(track, Math.max(20, (int) Math.round(track * (double) visible / total)));
        int travel = track - thumb;
        int top = ARROW + (maximum == 0 ? 0 : (int) Math.round(travel * (double) offset / maximum));
        return new CompilerScroll(offset, maximum, top, thumb, travel);
    }

    int drag(double top) {
        return travel == 0 ? 0 : Math.clamp((int) Math.round((top - ARROW) * maximum / travel), 0, maximum);
    }

    int move(int rows) {
        return Math.clamp(offset + rows, 0, maximum);
    }
}
