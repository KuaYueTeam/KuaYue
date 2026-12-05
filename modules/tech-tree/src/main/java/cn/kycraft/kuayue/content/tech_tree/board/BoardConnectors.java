package cn.kycraft.kuayue.content.tech_tree.board;

import cn.kycraft.kuayue.content.tech_tree.ClientTreeState;
import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;
import cn.kycraft.kuayue.content.tech_tree.screen.WarThunderTheme;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import org.appliedenergistics.yoga.YogaEdge;
import org.appliedenergistics.yoga.YogaPositionType;

import java.util.Map;
import java.util.Set;

/**
 * Draws the predecessor -> successor connectors between plates.
 *
 * <p>1.0 routed these with {@code AStarPathFinding} through an occupancy grid. That is a lot of work for a
 * grid that is already column/row aligned, so every edge here is a two-segment elbow instead: out of the
 * parent's edge, along the gutter between two depths, then into the child. The 1x1 line pixel and the four
 * arrowhead sprites are the same ones 1.0 uses.</p>
 *
 * <p>Folding: only edges between plates in the current window are painted. An offscreen endpoint
 * never produces a clipped line or arrow that appears to lead into empty space.</p>
 */
public final class BoardConnectors {

    private BoardConnectors() {
    }

    /**
     * Rebuilds the connector layer.
     *
     * @param layer     the connector element layer, cleared by the caller
     * @param layout    BFS column/row pairs for the group
     * @param visible   node locations that may be drawn
     * @param nodes     snapshot nodes by location
     * @param scrollRow first row currently shown
     */
    public static void rebuild(UIElement layer, Map<NodeLocation, int[]> layout, Set<NodeLocation> visible,
                        Map<NodeLocation, TreeSnapshot.NodeView> nodes, int scrollRow, int windowHeight) {
        for (Map.Entry<NodeLocation, int[]> entry : layout.entrySet()) {
            NodeLocation from = entry.getKey();
            if (!visible.contains(from)) continue;
            TreeSnapshot.NodeView node = nodes.get(from);
            if (node == null) continue;

            int fromX = BoardMetrics.positionOf(layout, from)[0];
            int fromY = entry.getValue()[0] * BoardMetrics.STEP_Y - scrollRow * BoardMetrics.STEP_Y;
            if (!BoardMetrics.indexable(BoardMetrics.positionOf(layout, from))
                    || !BoardMetrics.inWindow(fromY, windowHeight)) continue;

            for (NodeLocation to : node.next()) {
                if (!visible.contains(to)) continue;
                int[] toAt = layout.get(to);
                if (toAt == null) continue;

                int toX = BoardMetrics.positionOf(layout, to)[0];
                int toY = toAt[0] * BoardMetrics.STEP_Y - scrollRow * BoardMetrics.STEP_Y;
                if (!BoardMetrics.indexable(BoardMetrics.positionOf(layout, to))
                        || !BoardMetrics.inWindow(toY, windowHeight)) continue;
                int lineColor = edgeColor(from, to);
                connect(layer, fromX, fromY, toX, toY, lineColor);
            }
        }
    }

    private static int edgeColor(NodeLocation from, NodeLocation to) {
        if (ClientTreeState.unlocked(from) && ClientTreeState.unlocked(to)) {
            return WarThunderTheme.LINE_UNLOCKED;
        }
        if (ClientTreeState.unlocked(from)) {
            return WarThunderTheme.LINE_AVAILABLE;
        }
        return WarThunderTheme.LINE_LOCKED;
    }

    /**
     * One elbow between two plates, in window-local pixels.
     */
    private static void connect(UIElement layer, int fromX, int fromY, int toX, int toY, int color) {
        int midX = BoardMetrics.CELL_W / 2;

        // Same branch: a plain vertical run from the parent's bottom edge to the child's top edge.
        if (fromX == toX) {
            int lineX = fromX + midX;
            int top = Math.min(fromY, toY) + BoardMetrics.CELL_H;
            int bottom = Math.max(fromY, toY);
            if (bottom > top) vline(layer, lineX, top, bottom - top, color);
            if (toY > fromY) {
                downArrow(layer, lineX, toY - 3, color);
            } else if (toY < fromY) {
                upArrow(layer, lineX, toY + BoardMetrics.CELL_H, color);
            }
            return;
        }

        // Different branch: down out of the parent, across, then into the child's top edge.
        int exitY = fromY + BoardMetrics.CELL_H;
        int entryY = toY;
        int gutterY = Math.max(exitY + 1, (exitY + entryY) / 2);

        vline(layer, fromX + midX, exitY, Math.max(1, gutterY - exitY), color);
        int left = Math.min(fromX + midX, toX + midX);
        int right = Math.max(fromX + midX, toX + midX);
        if (right > left) hline(layer, left, gutterY, right - left + 1, color);
        vline(layer, toX + midX, gutterY, Math.max(1, entryY - gutterY), color);

        downArrow(layer, toX + midX, entryY - 3, color);
    }

    /** Horizontal run of 1px colored line. */
    private static void hline(UIElement layer, int x, int y, int length, int color) {
        if (length <= 0) return;
        UIElement bar = new UIElement();
        bar.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (x + BoardMetrics.LINE_ORIGIN))
                .setPosition(YogaEdge.TOP, (float) (y + BoardMetrics.LINE_ORIGIN))
                .setWidth(length).setHeight(1));
        bar.style(s -> s.background(new ColorRectTexture(color)));
        layer.addChild(bar);
    }

    /** Vertical run of 1px colored line. */
    private static void vline(UIElement layer, int x, int y, int length, int color) {
        if (length <= 0) return;
        UIElement bar = new UIElement();
        bar.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (x + BoardMetrics.LINE_ORIGIN))
                .setPosition(YogaEdge.TOP, (float) (y + BoardMetrics.LINE_ORIGIN))
                .setWidth(1).setHeight(length));
        bar.style(s -> s.background(new ColorRectTexture(color)));
        layer.addChild(bar);
    }

    /** Crisp 5x3 downward arrowhead pointing into the child card. */
    private static void downArrow(UIElement layer, int centerX, int topY, int color) {
        hline(layer, centerX - 2, topY, 5, color);
        hline(layer, centerX - 1, topY + 1, 3, color);
        hline(layer, centerX, topY + 2, 1, color);
    }

    /** Crisp 5x3 upward arrowhead. */
    private static void upArrow(UIElement layer, int centerX, int topY, int color) {
        hline(layer, centerX, topY, 1, color);
        hline(layer, centerX - 1, topY + 1, 3, color);
        hline(layer, centerX - 2, topY + 2, 5, color);
    }
}
