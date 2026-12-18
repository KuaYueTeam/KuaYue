package cn.kycraft.kuayue.content.tech_tree.board;

import cn.kycraft.kuayue.content.tech_tree.ClientTreeState;
import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeScreen;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeTableSurface;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;
import cn.kycraft.kuayue.content.tech_tree.screen.WarThunderTheme;

import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.world.item.ItemStack;
import org.appliedenergistics.yoga.YogaEdge;
import org.appliedenergistics.yoga.YogaPositionType;

/**
 * Builds one node plate: the click target, the sprite, the item icon and the state dot.
 *
 * <p>Split out of {@link TechTreeTableSurface} so the drawing rules for a single node live together. The
 * caller supplies window-local pixels; nothing here knows about scrolling or the tree graph beyond reading
 * the snapshot for a node's logo and its predecessors.</p>
 */
public final class BoardPlates {

    private BoardPlates() {
    }

    /**
     * One plate, positioned with its top-left at {@code (x, y)} in window-local pixels.
     *
     * <p>The outer element is the click target and is padded by {@link BoardMetrics#HIT_PAD} on every side,
     * so the sprite stays its own size while the hit box is a comfortable click.</p>
     */
    public static UIElement build(TreeSnapshot.NodeView node, int x, int y, Runnable onFocus) {
        return build(node, x, y, BoardMetrics.CELL_W, BoardMetrics.CELL_H, BoardMetrics.HIT_PAD, "node_", onFocus);
    }

    public static UIElement build(TreeSnapshot.NodeView node, int x, int y, int width, int height,
                           int padding, String idPrefix, Runnable onFocus) {
        boolean focused = node.location().equals(TechTreeScreen.getMenuFocus());
        boolean unlocked = ClientTreeState.unlocked(node.location());
        boolean missingPredecessor = hasMissingPredecessor(node);

        UIElement element = new UIElement();
        element.setId(idPrefix + node.location());
        element.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (x - padding))
                .setPosition(YogaEdge.TOP, (float) (y - padding))
                .setWidth(width + 2 * padding).setHeight(height + 2 * padding));
        element.addEventListener(UIEvents.CLICK, event -> {
            onFocus.run();
            event.stopPropagation();
        });

        element.addChild(cardBody(unlocked, missingPredecessor, focused, width, height, padding));
        element.addChild(icon(node.logo(), width, height, padding));
        element.addChild(statusBar(unlocked, missingPredecessor, width, height, padding));
        return element;
    }

    /** War Thunder-style state-coded vehicle/node card frame. */
    private static UIElement cardBody(boolean unlocked, boolean missingPredecessor, boolean focused,
                                      int width, int height, int padding) {
        UIElement card = new UIElement();
        card.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) padding)
                .setPosition(YogaEdge.TOP, (float) padding)
                .setWidth(width).setHeight(height));
        card.style(s -> s.background(WarThunderTheme.card(unlocked, missingPredecessor, focused)));
        return card;
    }

    /**
     * Item icon, centred on the plate.
     *
     * <p>The plate is wider than it is tall, so the two insets differ; a single inset value (the older
     * code) pushed the icon into the top-left corner.</p>
     */
    private static UIElement icon(ItemStack logo, int width, int height, int padding) {
        int size = Math.round(height * BoardMetrics.ICON_SCALE);
        int insetX = (width - size) / 2;
        int insetY = (height - size) / 2;

        UIElement item = new UIElement();
        item.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (padding + insetX))
                .setPosition(YogaEdge.TOP, (float) (padding + insetY))
                .setWidth(size).setHeight(size));
        if (!logo.isEmpty()) {
            item.style(s -> s.overlay(new ItemStackTexture(logo)));
        }
        return item;
    }

    /**
     * Bottom status / research strip across the card (War Thunder style):
     * cyan-blue when researched, gold when available, muted red when locked.
     */
    private static UIElement statusBar(boolean unlocked, boolean missingPredecessor,
                                       int width, int height, int padding) {
        int barHeight = height >= 14 ? 2 : 1;
        UIElement bar = new UIElement();
        bar.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (padding + 1))
                .setPosition(YogaEdge.TOP, (float) (padding + height - barHeight - 1))
                .setWidth(Math.max(1, width - 2)).setHeight(barHeight));
        bar.style(s -> s.background(WarThunderTheme.cardStatusBar(unlocked, missingPredecessor)));
        return bar;
    }

    /**
     * True when any predecessor of the node is still locked.
     *
     * <p>Read straight from the snapshot's edge list, so the dot is correct before the player clicks
     * anything; 1.0 computed the same flag when it built its labels.</p>
     */
    public static boolean hasMissingPredecessor(TreeSnapshot.NodeView node) {
        for (NodeLocation prev : node.prev()) {
            if (!ClientTreeState.unlocked(prev)) return true;
        }
        return false;
    }
}
