package cn.kycraft.kuayue.content.tech_tree;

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
final class BoardPlates {

    private BoardPlates() {
    }

    /**
     * One plate, positioned with its top-left at {@code (x, y)} in window-local pixels.
     *
     * <p>The outer element is the click target and is padded by {@link BoardMetrics#HIT_PAD} on every side,
     * so the sprite stays its own size while the hit box is a comfortable click.</p>
     */
    static UIElement build(TreeSnapshot.NodeView node, int x, int y, Runnable onFocus) {
        return build(node, x, y, BoardMetrics.CELL_W, BoardMetrics.CELL_H, BoardMetrics.HIT_PAD, "node_", onFocus);
    }

    static UIElement build(TreeSnapshot.NodeView node, int x, int y, int width, int height,
                           int padding, String idPrefix, Runnable onFocus) {
        boolean focused = node.location().equals(TechTreeScreen.getMenuFocus());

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

        element.addChild(sprite(width, height, padding));
        element.addChild(icon(node.logo(), width, height, padding));
        element.addChild(stateDot(hasMissingPredecessor(node), focused, width, height, padding));
        return element;
    }

    /** The plate artwork itself, inset by the hit padding. */
    private static UIElement sprite(int width, int height, int padding) {
        UIElement sprite = new UIElement();
        sprite.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) padding)
                .setPosition(YogaEdge.TOP, (float) padding)
                .setWidth(width).setHeight(height));
        sprite.style(s -> s.background(TechTreeTextures.nodePlateSprite()));
        return sprite;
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
     * State dot in the plate's bottom-right corner, as 1.0 draws it.
     *
     * <p>Red while a predecessor is still locked, white otherwise. The dot is sized down with the plate:
     * 7px dominated a 16px-tall plate.</p>
     */
    private static UIElement stateDot(boolean required, boolean focused, int width, int height, int padding) {
        int size = Math.round(height * 0.375f);
        UIElement dot = new UIElement();
        dot.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (padding + width - size - 2))
                .setPosition(YogaEdge.TOP, (float) (padding + height - size - 1))
                .setWidth(size).setHeight(size));
        // A focused plate gets no dot: the detail pane already carries its state, and the marker would sit
        // under the cursor.
        dot.style(s -> s.background(focused
                ? com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture.EMPTY
                : TechTreeTextures.stateDot(required)));
        return dot;
    }

    /**
     * True when any predecessor of the node is still locked.
     *
     * <p>Read straight from the snapshot's edge list, so the dot is correct before the player clicks
     * anything; 1.0 computed the same flag when it built its labels.</p>
     */
    static boolean hasMissingPredecessor(TreeSnapshot.NodeView node) {
        for (NodeLocation prev : node.prev()) {
            if (!ClientTreeState.unlocked(prev)) return true;
        }
        return false;
    }
}
