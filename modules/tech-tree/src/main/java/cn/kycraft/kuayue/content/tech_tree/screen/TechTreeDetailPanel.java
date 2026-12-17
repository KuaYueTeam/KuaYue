package cn.kycraft.kuayue.content.tech_tree.screen;

import cn.kycraft.kuayue.content.tech_tree.board.BoardMetrics;
import cn.kycraft.kuayue.content.tech_tree.CheckResult;
import cn.kycraft.kuayue.content.tech_tree.ClientTreeState;
import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.ServerUnlock;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;
import cn.kycraft.kuayue.content.tech_tree.VehicleSeries;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * Right-hand node detail pane of the blueprint table.
 *
 * <p>Geometry is copied from the reference screen: eight consumption slots around (55..119, 105..113),
 * four result slots at (216..247, 105..113), the experience bar at (174, 113) and the finished
 * description block at (53, 107) sized 212x33.</p>
 *
 * <p>The pane is drawn on a board that is not a container menu, so its slots are painted stacks rather
 * than interactive {@code ItemSlot}s. Unlocking consumes from the player's inventory on the server
 * ({@link ServerUnlock}), and the {@code can_unlock} answer colours each stack red when it is missing —
 * with no menu there is no slot to put the items into, so an interactive slot would only invite a player
 * to move items into a store the server never reads.</p>
 */
public final class TechTreeDetailPanel {

    private static final int SLOT = 16;
    /**
     * Painted size of an item icon inside a slot, relative to the 16x16 item frame.
     *
     * <p>The icons on the board came out of the game's own item renderer at 100%; at the board's small
     * pixel scale they read as a solid block, so they are drawn at 80% and centred in the slot.</p>
     */
    private static final float ICON_SCALE = 0.75f;

    /** Back arrow sprite and its hit rect. The arrow is 16x8 at (6,6); the hit box is padded to a
     *  comfort click target and stays inside the pane. */
    public static final int[] BACK_HIT = {2, 2, 24, 18};
    /** Confirm sprite (16x16 at 168,124) and its padded hit rect. */
    /** Confirm sprite is a 16x16 square; the hit rect is padded around it. */
    public static final int[] CONFIRM_HIT = {165, 113, 22, 22};

    private static final int SLOT_GAP = 2;
    private static final int TRAY_PAD = 3;
    private static final int TRAY_COLS = 3;
    private static final int TRAY_ROWS = 2;
    private static final int TRAY_W = TRAY_PAD * 2 + TRAY_COLS * SLOT + (TRAY_COLS - 1) * SLOT_GAP;
    private static final int TRAY_H = TRAY_PAD * 2 + TRAY_ROWS * SLOT + (TRAY_ROWS - 1) * SLOT_GAP;
    private static final int CONSUME_TRAY_X = 46;
    private static final int RESULT_TRAY_X = 198;
    private static final int TRAY_Y = 104;

    private TechTreeDetailPanel() {
    }

    public static UIElement build(TreeSnapshot.NodeView node, boolean unlocked) {
        CheckResult check = ClientTreeState.checkedNode() != null
                && ClientTreeState.checkedNode().equals(node.location())
                ? ClientTreeState.lastCheck()
                : null;
        UIElement pane = new UIElement();
        pane.setId("tech_tree_detail");
        pane.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(BoardMetrics.WIDTH).setHeight(BoardMetrics.HEIGHT));

        // Opaque backdrop first: the detail pane is mounted over the tree view, and without this the node
        // plates and their state dots showed through the text. The sheet frame is drawn on top of the fill
        // so the pane still reads as the same blueprint paper as the board.
        UIElement backdrop = new UIElement();
        backdrop.setId("tech_tree_detail_backdrop");
        backdrop.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 0f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 0f)
                .setWidth(BoardMetrics.WIDTH).setHeight(BoardMetrics.HEIGHT));
        backdrop.style(s -> s.background(WarThunderTheme.canvasFrame()));
        pane.addChild(backdrop);

        UIElement sheet = new UIElement();
        sheet.setId("tech_tree_detail_sheet");
        sheet.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 0f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 0f)
                .setWidth(BoardMetrics.WIDTH).setHeight(BoardMetrics.HEIGHT));
        sheet.style(s -> s.background(WarThunderTheme.canvasFrame()));
        pane.addChild(sheet);

        VehicleSeries series = VehicleSeries.of(node.location());
        if (series != null && series != VehicleSeries.MATERIALS) {
            pane.addChild(vehicleInfo(node));
        } else {
            pane.addChild(nodeTitle(node));
            pane.addChild(descriptionLabel(node));
        }
        pane.addChild(backButton());
        // Widgets without a listener never reach the router: the world-UI backend only registers an input
        // surface for GuiEventListeners, and a bare UIElement is not one. Every clickable sprite therefore
        // gets an invisible hit area on top of it.
        pane.addChild(hitArea(BACK_HIT));
        if (unlocked) {
            pane.addChild(finishedTooltip(node));
            return pane;
        }
        pane.addChild(consumptionSlots(node, check));
        pane.addChild(resultSlots(node, check));
        pane.addChild(experienceBar(node, check));
        if (check == null || check.unlockable()) {
            pane.addChild(confirmButton(node));
            pane.addChild(hitArea(CONFIRM_HIT));
        }
        return pane;
    }

    /** Visible way back to the tree view; the reference screen uses the same arrow sprite. */
    private static UIElement backButton() {
        UIElement button = new UIElement();
        button.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(16).setHeight(8)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, (float) BACK_HIT[0] + 8)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, (float) BACK_HIT[1] + 5));
        button.style(s -> s.background(TechTreeTextures.backArrow())
                .tooltips(Component.translatable("tech_tree.board.back")));
        return button;
    }

    /** Invisible click target over a painted sprite: element listener, {@code onBack} / {@code onConfirm}. */
    private static UIElement hitArea(int[] rect) {
        UIElement area = new UIElement();
        area.setId("tech_tree_hit_" + rect[0] + "_" + rect[1]);
        area.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, (float) rect[0])
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, (float) rect[1])
                .setWidth(rect[2]).setHeight(rect[3]));
        area.addEventListener(UIEvents.CLICK, event -> {
            if (rect[0] == BACK_HIT[0]) {
                TechTreeScreen.requestBackToTree();
            } else {
                NodeLocation focused = TechTreeScreen.getMenuFocus();
                TreeSnapshot.NodeView node = focused == null ? null : ClientTreeState.nodes().get(focused);
                if (node != null) TechTreeTableSurface.confirm(node);
            }
            event.stopPropagation();
        });
        return area;
    }

    private static UIElement vehicleInfo(TreeSnapshot.NodeView node) {
        String model = node.location().name().replaceFirst("^node_(head_|carriage_|freight_)?", "")
                .replaceFirst("_blueprint$", "");
        String key = "tech_tree.vehicle." + model;
        var language = net.minecraft.locale.Language.getInstance();

        UIElement panel = new UIElement();
        panel.setId("tech_tree_vehicle_info");
        panel.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 6f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 24f)
                .setWidth(115).setHeight(76));
        panel.style(s -> s.background(WarThunderTheme.statCard()));

        // War Thunder stat-card gold accent header bar.
        UIElement header = new UIElement();
        header.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 1f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 1f)
                .setWidth(113).setHeight(14));
        header.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(
                WarThunderTheme.STAT_HEADER_BG)));
        panel.addChild(header);

        UIElement accent = new UIElement();
        accent.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 1f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 15f)
                .setWidth(113).setHeight(1));
        accent.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(
                WarThunderTheme.TEXT_GOLD)));
        panel.addChild(accent);

        Component name = Component.translatableWithFallback(key + ".name", model.toUpperCase(java.util.Locale.ROOT));
        panel.addChild(infoText(name, 3, 11, WarThunderTheme.TEXT_GOLD));
        int top = 19;
        for (String field : List.of("power", "year")) {
            if (!language.has(key + "." + field)) continue;
            Component value = Component.translatable(key + "." + field);
            String caption = field.equals("power") ? "Power: %s" : "Year: %s";
            panel.addChild(infoText(Component.translatableWithFallback("tech_tree.vehicle.field." + field,
                    caption, value), top, 10, WarThunderTheme.TEXT_PRIMARY));
            top += 11;
        }
        String description = language.has(key + ".description") ? key + ".description" : node.descriptionKey();
        panel.addChild(infoText(Component.translatable(description), top, 74 - top, WarThunderTheme.TEXT_SECONDARY));
        return panel;
    }

    private static Label infoText(Component text, int top, int height, int color) {
        Label label = new Label();
        label.setText(text);
        label.textStyle(t -> t.textColor(color).adaptiveWidth(false).adaptiveHeight(false)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP));
        label.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 5f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, (float) top)
                .setWidth(105).setHeight(height));
        return label;
    }

    private static UIElement nodeTitle(TreeSnapshot.NodeView node) {
        Label title = new Label();
        title.setText(Component.translatable(node.nameKey()));
        title.textStyle(t -> t.textColor(0xFFFFFFFF).adaptiveHeight(true));
        title.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(220).setHeight(10)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 39f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 16f));
        return title;
    }

    /**
     * Node description, always visible so the detail page explains what the node is.
     *
     * <p>The description sits under the title and above the slot row; the completed-view text block is a
     * separate element and only appears once the node is unlocked.</p>
     */
    private static UIElement descriptionLabel(TreeSnapshot.NodeView node) {
        Label label = new Label();
        label.setText(Component.translatable(node.descriptionKey()));
        label.textStyle(t -> t.textColor(0xFFD8C9A8)
                .adaptiveWidth(false)
                .adaptiveHeight(true)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP));
        label.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(212).setHeight(28)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 39f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 28f));
        return label;
    }

    /**
     * Consumption stacks laid out in a framed 2x3 slot grid.
     * Each populated stack carries a green/red mark from the last pre-check answer.
     */
    private static UIElement consumptionSlots(TreeSnapshot.NodeView node, CheckResult check) {
        UIElement tray = slotTray("tech_tree_consume_tray", CONSUME_TRAY_X, TRAY_Y);
        List<ItemStack> consume = node.consume();
        int total = TRAY_ROWS * TRAY_COLS;
        for (int i = 0; i < total; i++) {
            int col = i % TRAY_COLS;
            int row = i / TRAY_COLS;
            int x = TRAY_PAD + col * (SLOT + SLOT_GAP);
            int y = TRAY_PAD + row * (SLOT + SLOT_GAP);
            ItemStack shown = i < consume.size() ? consume.get(i) : ItemStack.EMPTY;
            boolean satisfied = check != null && !missingItem(check, shown);
            tray.addChild(stack(shown, x, y, satisfied));
        }
        return tray;
    }

    /** Result stacks laid out in a distinct teal-emerald framed 2x3 output grid. */
    private static UIElement resultSlots(TreeSnapshot.NodeView node, CheckResult check) {
        UIElement tray = slotTray("tech_tree_result_tray", RESULT_TRAY_X, TRAY_Y, WarThunderTheme.resultTrayFrame());
        UIElement topAccent = new UIElement();
        topAccent.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 1f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 1f)
                .setWidth(TRAY_W - 2).setHeight(1));
        topAccent.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(
                WarThunderTheme.TEXT_GREEN)));
        tray.addChild(topAccent);

        List<ItemStack> results = check != null && !check.rewards().isEmpty()
                ? check.rewards() : node.rewards();
        int total = TRAY_ROWS * TRAY_COLS;
        for (int i = 0; i < total; i++) {
            int col = i % TRAY_COLS;
            int row = i / TRAY_COLS;
            int x = TRAY_PAD + col * (SLOT + SLOT_GAP);
            int y = TRAY_PAD + row * (SLOT + SLOT_GAP);
            ItemStack shown = i < results.size() ? results.get(i) : ItemStack.EMPTY;
            tray.addChild(stack(shown, x, y, false, WarThunderTheme.resultSlotBox(), false));
        }
        return tray;
    }

    private static UIElement slotTray(String id, int x, int y) {
        return slotTray(id, x, y, WarThunderTheme.trayFrame());
    }

    private static UIElement slotTray(String id, int x, int y,
                                      com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture background) {
        UIElement tray = new UIElement();
        tray.setId(id);
        tray.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, (float) x)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, (float) y)
                .setWidth(TRAY_W).setHeight(TRAY_H));
        tray.style(s -> s.background(background));
        return tray;
    }

    /**
     * One LDLib2 {@link ItemSlot} inside a recessed slot box.
     */
    private static UIElement stack(ItemStack stack, int x, int y, boolean satisfied) {
        return stack(stack, x, y, satisfied, WarThunderTheme.slotBox(), true);
    }

    private static UIElement stack(ItemStack stack, int x, int y, boolean satisfied,
                                   com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture slotBackground,
                                   boolean showStatusMark) {
        ItemSlot slot = new ItemSlot();
        slot.setId("stack_" + x + "_" + y);
        slot.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(SLOT).setHeight(SLOT)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, (float) x)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, (float) y));
        slot.style(s -> s.background(slotBackground));
        if (stack != null && !stack.isEmpty()) {
            slot.setItem(stack.copy());
            String count = stack.getCount() > 1 ? " x" + stack.getCount() : "";
            slot.style(s -> {
                if (showStatusMark) s.overlay(TechTreeTextures.slotMark(satisfied));
                s.tooltips(Component.translatable("%s%s", stack.getHoverName(), count));
            });
        } else {
            slot.setItem(ItemStack.EMPTY);
        }
        return slot;
    }

    /** The server listed this stack as missing, so the stack is painted red instead of green. */
    private static boolean missingItem(CheckResult check, ItemStack required) {
        if (check == null || required.isEmpty()) return false;
        return check.missingItems().stream().anyMatch(stack -> ItemStack.isSameItemSameComponents(stack, required));
    }

    /**
     * Experience requirement, presented as an LDLib2 {@link ItemSlot} with the level count beside it.
     */
    private static UIElement experienceBar(TreeSnapshot.NodeView node, CheckResult check) {
        boolean enough = check != null ? check.enoughLevel() : enoughExperience(node);
        UIElement group = new UIElement();
        group.setId("tech_tree_exp_box");
        group.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(44).setHeight(22)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 114f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 113f));
        group.style(s -> s.background(WarThunderTheme.trayFrame()));

        ItemSlot expSlot = new ItemSlot();
        expSlot.setId("tech_tree_exp_slot");
        expSlot.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 3f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 3f)
                .setWidth(SLOT).setHeight(SLOT));
        expSlot.style(s -> s.background(WarThunderTheme.slotBox())
                .overlay(TechTreeTextures.slotMark(enough)));
        expSlot.setItem(new ItemStack(Items.EXPERIENCE_BOTTLE));
        group.addChild(expSlot);

        if (node.level() > 0) {
            Label level = new Label();
            level.setText(Component.literal(String.valueOf(node.level())));
            level.textStyle(t -> t.textColor(enough ? 0xFF55FF55 : 0xFFFF5555).adaptiveHeight(true));
            level.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                    .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 22f)
                    .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 6f)
                    .setWidth(20).setHeight(10));
            group.addChild(level);
        }
        return group;
    }

    private static boolean enoughExperience(TreeSnapshot.NodeView node) {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null) return false;
        return player.experienceLevel >= node.level() && player.totalExperience >= node.exp();
    }

    /**
     * Confirm button: the unlock itself, answered with the authoritative snapshot.
     *
     * <p>Sprite and behaviour follow 1.0: the 16x16 frame doubles as the hover state (the darker second
     * frame of the same sheet strip), and the click itself is handled by {@link #hitArea(int[])} on top.</p>
     */
    private static UIElement confirmButton(TreeSnapshot.NodeView node) {
        UIElement button = new UIElement();
        button.setId("tech_tree_confirm");
        button.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(16).setHeight(16)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, (float) CONFIRM_HIT[0] + 3)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, (float) CONFIRM_HIT[1] + 3));
        button.style(s -> s.background(TechTreeTextures.confirm()));
        button.addEventListener(UIEvents.MOUSE_ENTER, event -> button.style(s -> s.background(
                TechTreeTextures.confirmHover())));
        button.addEventListener(UIEvents.MOUSE_LEAVE, event -> button.style(s -> s.background(
                TechTreeTextures.confirm())));
        return button;
    }

    /** Unlocked node: description block at (53,107) 212x33 with the completed stamp. */
    private static UIElement finishedTooltip(TreeSnapshot.NodeView node) {
        UIElement block = new UIElement();
        block.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(212).setHeight(33)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 53f)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.TOP, 107f));
        // The stamp is a 32x32 sprite; stretching it across 212x33 widened the check mark.
        UIElement stamp = new UIElement();
        stamp.layout(l -> l.setPositionType(org.appliedenergistics.yoga.YogaPositionType.ABSOLUTE)
                .setWidth(32).setHeight(32));
        stamp.style(s -> s.background(TechTreeTextures.completedStamp()));
        block.addChild(stamp);

        String text = node.unlockKey() == null || node.unlockKey().isEmpty()
                ? node.descriptionKey()
                : node.unlockKey();
        Label label = new Label();
        label.setText(Component.translatable(text));
        label.textStyle(t -> t.textColor(0xFFFFFFFF).adaptiveWidth(false).adaptiveHeight(true)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.WRAP));
        label.layout(l -> l.setWidth(212 - 45).setHeight(33)
                .setPosition(org.appliedenergistics.yoga.YogaEdge.LEFT, 38f));
        block.addChild(label);
        return block;
    }
}
