package cn.kycraft.kuayue.content.tech_tree.board;

import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeTableSurface;

import java.util.Map;

/**
 * Geometry of the blueprint board, in GUI pixels.
 *
 * <p>Split out of {@link TechTreeTableSurface} because every layout number used to live inline in a
 * 1400-line class: changing the plate size meant hunting a dozen references, and a missed one silently
 * misaligned the hit test against the drawing. Everything positional now lives here and nowhere else.</p>
 *
 * <p>The board is a fixed 300x150 sheet. Content is laid out on a cell grid inside the drawing field, and
 * the field is the scroll window: rows above it are folded, rows below are reached with the rail.</p>
 */
public final class BoardMetrics {

    private BoardMetrics() {
    }

    // --- sheet ---------------------------------------------------------------------------------

    /** Board size in GUI pixels, matching the blueprint sheet. */
    public static final int WIDTH = 300;
    public static final int HEIGHT = 150;

    // --- plates --------------------------------------------------------------------------------

    /** Plate size: half the 64x32 node sprite, an integer ratio so the pixels stay crisp. */
    public static final int CELL_W = 32;
    public static final int CELL_H = 16;

    /** Extra clickable margin around a plate; the sprite keeps its own size inside. */
    public static final int HIT_PAD = 3;

    public static final int CELL_HIT_W = CELL_W + HIT_PAD * 2;
    public static final int CELL_HIT_H = CELL_H + HIT_PAD * 2;

    /** Painted size of a plate's item icon, relative to the plate height. */
    public static final float ICON_SCALE = 0.75f;
    /**
     * Reference count for how many plates a 300x150 sheet can usefully hold.
     *
     * <p>Not used as a hard cap: the scroll window already bounds what is drawn (depths below it are folded
     * away), and capping the sorted set would drop the deepest branches of a wide group.</p>
     */
    public static final int MAX_PLATES = 20;

    // --- grid ----------------------------------------------------------------------------------

    public static final int GRID_X = 26;
    public static final int GRID_Y = 20;

    /** Horizontal step between neighbouring branches, and vertical step between depths. */
    /**
     * Steps between plates.
     *
     * <p>The tree reads top-to-bottom, so depth advances downward: {@code STEP_Y} is the gap between a
     * parent and its children's depth, {@code STEP_X} the gap between neighbouring branches at one depth.
     * The plate is 32 wide and 16 tall, so the vertical step can be tighter than the horizontal one.</p>
     */
    public static final int STEP_X = 40;
    public static final int STEP_Y = 24;

    /** How many plates fit across the field before the layout would run off the sheet. */
    public static final int COLUMNS = 6;

    /** Reserve the bottom of the board for vehicle navigation. */
    public static final float UI_SCALE = 1.125f;
    public static final int TAB_H = Math.round(13 / UI_SCALE);
    public static final int VEHICLE_Y = HEIGHT - TAB_H - 4;
    public static final int SERIES_Y = VEHICLE_Y - TAB_H - 2;
    public static final int WINDOW_H = 113 - GRID_Y - 2;
    public static final int VEHICLE_WINDOW_H = SERIES_Y - GRID_Y - HIT_PAD - 1;

    // --- group strip ---------------------------------------------------------------------------

    /** Left column of group buttons; square and stacked. */
    public static final int GROUP_X = 2;
    public static final int GROUP_Y = 20;
    public static final int GROUP_SIZE = 18;
    public static final int GROUP_STEP = 20;

    // --- scroll rail ---------------------------------------------------------------------------

    public static final int SCROLL_X = WIDTH - 14;
    public static final int SCROLL_W = 4;
    public static final int SCROLL_MIN_THUMB = 12;

    /** Overflow margin around the connector layer; arrowheads are 4px wide. */
    public static final int LINE_ORIGIN = 4;

    // --- positions -----------------------------------------------------------------------------

    /**
     * Where one plate sits, in window-local pixels.
     *
     * <p>The layout pair is {@code (column, row)}: column is the BFS depth from the root, row is the order
     * inside that depth. Vertically the depth runs downward and the row spreads sideways, so a tree reads
     * top-to-bottom with its branches fanning out.</p>
     */
    public static int[] positionOf(Map<NodeLocation, int[]> layout, NodeLocation location) {
        int[] columnRow = layout.get(location);
        if (columnRow == null) return new int[]{0, 0};
        return new int[]{Math.max(0, columnRow[1]) * STEP_X, Math.max(0, columnRow[0]) * STEP_Y};
    }

    /**
     * True when a plate's x fits the field.
     *
     * <p>Vertically the depth is unbounded — the rail scrolls it. Horizontally the row spread is what can
     * run off the sheet.</p>
     */
    public static boolean indexable(int[] position) {
        return position[0] / STEP_X < COLUMNS;
    }

    /** True when a plate at this window-local y is fully inside the scroll window. */
    public static boolean inWindow(int y, int height) {
        return y >= 0 && y + CELL_H <= height;
    }

}
