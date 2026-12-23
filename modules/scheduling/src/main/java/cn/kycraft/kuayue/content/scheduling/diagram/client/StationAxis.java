package cn.kycraft.kuayue.content.scheduling.diagram.client;

import cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram.Row;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Only the space between stations changes scale. Labels, expanded tracks and headings stay legible.
 */
final class StationAxis {
    private StationAxis() {}

    static final int LINE_GAP = 116;
    static final int MARGIN = 43;
    static final int TRACK = 15;
    static final double MAX_ZOOM = 8;

    private static int tracks(List<Row> stations, Set<Integer> expanded, int i) {
        return expanded.contains(i) ? (stations.get(i).tracks().size() + 1) * TRACK : 0;
    }

    /** Populate unscrolled coordinates and return the largest legal scroll offset. */
    static int layout(
            List<Row> stations,
            Set<Integer> expanded,
            int[] rows,
            int top,
            int bottom,
            double zoom) {
        int available = bottom - top - MARGIN * 2;
        for (int i : expanded) available -= tracks(stations, expanded, i);
        for (int i = 1; i < rows.length; i++)
            if (!stations.get(i).heading().isEmpty()) available -= LINE_GAP;
        double scale = Math.max(1, available) / Math.max(1, stations.getLast().distance());
        double y = top + MARGIN;
        for (int i = 0; i < rows.length; i++) {
            var row = stations.get(i);
            if (i > 0) {
                double metres = row.distance() - stations.get(i - 1).distance();
                y += row.heading().isEmpty() ? Math.max(46, metres * scale) * zoom : LINE_GAP;
            }
            rows[i] = (int) Math.round(y);
            y += tracks(stations, expanded, i);
        }
        return Math.max(0, (int) Math.round(y) + MARGIN - bottom);
    }

    /** Locate a fixed track or a fraction of an interval in the last displayed coordinates. */
    static Anchor anchor(List<Row> stations, Set<Integer> expanded, int[] rows, int y) {
        int at = Arrays.binarySearch(rows, y);
        int i = at >= 0 ? at : Math.max(0, -at - 2);
        int fixed = tracks(stations, expanded, i);
        if (i == rows.length - 1
                || y <= rows[i] + fixed
                || !stations.get(i + 1).heading().isEmpty()) return new Anchor(i, 0, 0, rows[i]);
        double part = (y - rows[i] - fixed) / (double) (rows[i + 1] - rows[i] - fixed);
        return new Anchor(i, fixed, part, y);
    }

    record Anchor(int row, int fixed, double part, int y) {
        int scroll(int[] rows) {
            if (part == 0) return rows[row] - y;
            int start = rows[row] + fixed;
            return start + (int) Math.round(part * (rows[row + 1] - start)) - y;
        }
    }
}
