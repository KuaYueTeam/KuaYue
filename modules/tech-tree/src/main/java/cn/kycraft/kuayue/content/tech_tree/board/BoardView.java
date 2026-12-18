package cn.kycraft.kuayue.content.tech_tree.board;

import cn.kycraft.kuayue.content.tech_tree.ClientTreeState;
import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.ResearchCategory;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeDetailPanel;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeGroupPublishPanel;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeScreen;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeTableSurface;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeTextures;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;
import cn.kycraft.kuayue.content.tech_tree.VehicleSeries;
import cn.kycraft.kuayue.content.tech_tree.screen.WarThunderTheme;

import com.lowdragmc.lowdraglib2.gui.texture.ItemStackTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.data.Vertical;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.appliedenergistics.yoga.YogaEdge;
import org.appliedenergistics.yoga.YogaPositionType;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The board element tree: title, group strip, connector layer, plate layer, detail layer.
 *
 * <p>Split out of {@link TechTreeTableSurface} so the drawing pass and the host lifecycle stop sharing a
 * class. The host owns mounting, input and RPC; this class owns the {@link ModularUI} and knows how to
 * repaint itself in place from the current client state.</p>
 */
public final class BoardView {

    private final ModularUI ui;
    private final UIElement root;
    private final UIElement lines;
    private final UIElement plates;
    private static final float TAB_HOVER_SCALE = 1.0f;

    private final Label title;
    private final UIElement detailLayer;
    private final UIElement vehicleNavigation = new UIElement();
    private ResearchCategory selectedCategory = ResearchCategory.MATERIALS;
    private boolean vehicleTree;
    private Map<NodeLocation, int[]> displayedLayout = Map.of();
    private boolean mounted;

    /** Node locations currently drawable; recomputed on every repaint. */
    private final Set<NodeLocation> visible = new LinkedHashSet<>();

    public BoardView() {
        root = new UIElement();
        root.setId("tech_tree_table_surface");
        root.layout(l -> l.setWidth(BoardMetrics.WIDTH).setHeight(BoardMetrics.HEIGHT));
        root.style(s -> s.background(WarThunderTheme.canvasFrame()));

        title = new Label();
        title.textStyle(t -> t.textColor(WarThunderTheme.TEXT_GOLD).adaptiveWidth(false).adaptiveHeight(true));
        title.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, 189f).setPosition(YogaEdge.TOP, 3f)
                .setWidth(90).setHeight(12));
        root.addChild(title);

        // Connectors sit under the plates, with a little slack so 4px arrowheads are not clipped.
        lines = new UIElement();
        lines.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (BoardMetrics.GRID_X - BoardMetrics.LINE_ORIGIN))
                .setPosition(YogaEdge.TOP, (float) (BoardMetrics.GRID_Y - BoardMetrics.LINE_ORIGIN))
                .setWidth(BoardMetrics.WIDTH - BoardMetrics.GRID_X - 4 + BoardMetrics.LINE_ORIGIN * 2)
                .setHeight(BoardMetrics.HEIGHT - BoardMetrics.GRID_Y - 4 + BoardMetrics.LINE_ORIGIN * 2));
        root.addChild(lines);

        plates = new UIElement();
        plates.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) BoardMetrics.GRID_X)
                .setPosition(YogaEdge.TOP, (float) BoardMetrics.GRID_Y)
                .setWidth(BoardMetrics.WIDTH - BoardMetrics.GRID_X - 4)
                .setHeight(BoardMetrics.HEIGHT - BoardMetrics.GRID_Y - 4));
        root.addChild(plates);

        detailLayer = new UIElement();
        detailLayer.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, 0f).setPosition(YogaEdge.TOP, 0f)
                .setWidth(BoardMetrics.WIDTH).setHeight(BoardMetrics.HEIGHT));
        root.addChild(detailLayer);

        vehicleNavigation.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, 0f).setPosition(YogaEdge.TOP, 0f)
                .setWidth(BoardMetrics.WIDTH).setHeight(BoardMetrics.HEIGHT));
        root.addChild(vehicleNavigation);

        ui = ModularUI.of(UI.of(root));
    }

    /** Builds the layout tree. Yoga node access before this throws. */
    public void mountTree(int width, int height) {
        if (mounted) return;
        ui.init(width, height);
        mounted = true;
    }

    public void selectMaterials() {
        selectedCategory = ResearchCategory.MATERIALS;
    }

    public boolean isVehicleTree() {
        return vehicleTree;
    }

    public int gridY() {
        return BoardMetrics.GRID_Y;
    }

    public int windowHeight() {
        return vehicleTree ? BoardMetrics.VEHICLE_WINDOW_H : BoardMetrics.WINDOW_H;
    }

    public Map<NodeLocation, int[]> displayedLayout() {
        return displayedLayout;
    }

    public boolean isNodeDrawable(NodeLocation location) {
        return visible.contains(location);
    }

    public boolean isMounted() {
        return mounted;
    }

    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (!mounted) mountTree(BoardMetrics.WIDTH, BoardMetrics.HEIGHT);
        ui.getWidget().render(graphics, mouseX, mouseY, partialTick);
        // The canvas shares the main buffer source; text batches must be submitted before the framebuffer
        // read, otherwise every glyph is dropped and only the rectangles show.
        graphics.flush();
    }

    /**
     * Re-resolves every view against the client state and rewrites the element tree in place.
     *
     * @param scrollRow first row of the plate window
     * @param rowsTotal total rows the current group needs
     * @param rowsVisible rows that fit in the window
     */
    public void repaint(int scrollRow, int rowsTotal, int rowsVisible) {
        if (!mounted) return;
        recomputeVisible();

        NodeLocation focused = TechTreeScreen.getMenuFocus();
        TreeSnapshot.NodeView focusedNode = focused == null ? null : ClientTreeState.nodes().get(focused);
        ResourceLocation group = focusedNode != null ? focusedNode.location().groupId()
                : ClientTreeState.selectedGroup();
        if (group == null && !ClientTreeState.groups().isEmpty()) {
            group = ClientTreeState.groups().keySet().iterator().next();
            ClientTreeState.selectGroup(group);
        }

        // Copy before the lambda: `group` is reassigned above, so it is not effectively final.
        final ResourceLocation publishGroup = group;
        TreeSnapshot.GroupView view = group == null ? null : ClientTreeState.groups().get(group);
        vehicleTree = VehicleSeries.GROUP.equals(group);
        plates.layout(l -> l.setPosition(YogaEdge.TOP, (float) gridY()));
        lines.layout(l -> l.setPosition(YogaEdge.TOP, (float) (gridY() - BoardMetrics.LINE_ORIGIN)));
        title.setText(vehicleTree || ResearchCategory.OVERHEAD.group().equals(group) ? Component.empty()
                : Component.translatable(view == null ? "tech_tree.board.title" : view.nameKey()));
        clear(detailLayer);
        clear(vehicleNavigation);
        displayedLayout = Map.of();
        if (focusedNode == null) rebuildCategoryTabs();

        if (group != null && TechTreeGroupPublishPanel.needsPublish(group)) {
            clear(plates);
            clear(lines);
            detailLayer.addChild(TechTreeGroupPublishPanel.build(publishGroup, () -> TechTreeTableSurface.publish(publishGroup)));
            return;
        }

        if (group == null) {
            clear(plates);
            clear(lines);
            return;
        }

        if (focusedNode == null) {
            displayedLayout = vehicleTree ? seriesLayout() : ClientTreeState.layout(group);
            rebuildPlates(displayedLayout, scrollRow, true);
            rebuildVehicleTabs();
        } else {
            clear(plates);
            clear(lines);
        }
        rebuildDetail(focusedNode);
    }

    // --- pieces --------------------------------------------------------------------------------

    private void rebuildCategoryTabs() {
        ResearchCategory[] tabs = ResearchCategory.values();
        for (int i = 0; i < tabs.length; i++) {
            ResearchCategory category = tabs[i];
            addVehicleTab(category.caption(), i, tabs.length, BoardMetrics.SERIES_Y,
                    category == selectedCategory, category);
        }
    }

    private List<TreeSnapshot.NodeView> vehicleTabs() {
        if (selectedCategory == ResearchCategory.MATERIALS || selectedCategory == ResearchCategory.OVERHEAD
                || TechTreeGroupPublishPanel.needsPublish(selectedCategory.group())) return List.of();
        return selectedCategory.nodes().stream().filter(node -> visible.contains(node.location())).toList();
    }

    private void rebuildVehicleTabs() {
        var nodes = vehicleTabs();
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i);
            int[] bounds = vehicleTileBounds(i, nodes.size());
            vehicleNavigation.addChild(BoardPlates.build(node, bounds[0] + 1, bounds[1] + 1,
                    20, 10, 1, "vehicle_shortcut_", () -> TechTreeTableSurface.focus(node)));
        }
    }

    private void addVehicleTab(Component name, int index, int count, int y, boolean selected, ResearchCategory series) {
        int width = tabWidth(count);
        boolean locked = TechTreeGroupPublishPanel.needsPublish(series.group()) || !series.missingPrerequisites().isEmpty();
        addTab(name, index, count, y, selected, locked);
        var nodes = series.nodes();
        if (nodes.isEmpty()) return;
        long complete = nodes.stream().filter(node -> ClientTreeState.unlocked(node.location())).count();
        if (complete == 0) return;
        int progressWidth = Math.max(1, (int) ((width - 3) * complete / nodes.size()));
        UIElement progress = new UIElement();
        progress.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) tabStart(count) + index * width + 1)
                .setPosition(YogaEdge.TOP, (float) (y + BoardMetrics.TAB_H - 2))
                .setWidth(progressWidth).setHeight(1));
        int barColor = complete == nodes.size()
                ? WarThunderTheme.TAB_PROGRESS_COMPLETE
                : WarThunderTheme.TAB_PROGRESS;
        progress.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(barColor)));
        vehicleNavigation.addChild(progress);
    }

    private void addTab(Component name, int index, int count, int y, boolean selected, boolean locked) {
        int width = tabWidth(count);
        Label tab = new Label();
        tab.setText(name);
        tab.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) tabStart(count) + index * width)
                .setPosition(YogaEdge.TOP, (float) y).setWidth(width - 1).setHeight(BoardMetrics.TAB_H));
        tab.textStyle(t -> t.textColor(selected ? WarThunderTheme.TEXT_GOLD
                        : locked ? WarThunderTheme.TEXT_SECONDARY : WarThunderTheme.TEXT_PRIMARY)
                .fontSize(t.fontSize() * 0.75f / BoardMetrics.UI_SCALE)
                .textAlignHorizontal(Horizontal.CENTER)
                .textAlignVertical(Vertical.CENTER)
                .adaptiveWidth(false).adaptiveHeight(false));
        tab.style(s -> s.background(WarThunderTheme.tab(selected, locked)));
        vehicleNavigation.addChild(tab);
    }

    public ResearchCategory categoryAt(double x, double y) {
        if (TechTreeScreen.getMenuFocus() != null || !inTabRow(y, BoardMetrics.SERIES_Y)) return null;
        ResearchCategory[] tabs = ResearchCategory.values();
        int index = tabAt(x, tabs.length);
        return index < 0 ? null : tabs[index];
    }

    public void selectSeries(VehicleSeries series) {
        selectCategory(ResearchCategory.of(series));
    }

    private void selectCategory(ResearchCategory category) {
        TechTreeScreen.clearMenuFocus();
        selectedCategory = category;
        ClientTreeState.selectGroup(category.group());
        TechTreeTableSurface.resetTreeScroll();
        TechTreeTableSurface.refresh();
    }

    public TechTreeTableSurface.BoardAction vehicleAction(double x, double y) {
        ResearchCategory category = categoryAt(x, y);
        if (category != null) {
            return tabAction(category.ordinal(), ResearchCategory.values().length, BoardMetrics.SERIES_Y,
                    () -> selectCategory(category));
        }
        if (TechTreeScreen.getMenuFocus() != null) return null;
        var nodes = vehicleTabs();
        for (int index = 0; index < nodes.size(); index++) {
            int[] bounds = vehicleTileBounds(index, nodes.size());
            if (x < bounds[0] || x >= bounds[0] + bounds[2] || y < bounds[1] || y >= bounds[1] + bounds[3]) continue;
            var node = nodes.get(index);
            return new TechTreeTableSurface.BoardAction(bounds, () -> TechTreeTableSurface.focus(node), node, TAB_HOVER_SCALE);
        }
        return null;
    }

    private static int[] vehicleTileBounds(int index, int count) {
        int step = 25;
        return new int[]{(BoardMetrics.WIDTH - (count - 1) * step - 22) / 2 + index * step,
                BoardMetrics.VEHICLE_Y, 22, 12};
    }

    private static TechTreeTableSurface.BoardAction tabAction(int index, int count, int y, Runnable action) {
        int width = tabWidth(count);
        return new TechTreeTableSurface.BoardAction(
                new int[]{tabStart(count) + index * width, y, width - 1, BoardMetrics.TAB_H}, action, null, TAB_HOVER_SCALE);
    }

    private static boolean inTabRow(double y, int top) {
        return y >= top && y < top + BoardMetrics.TAB_H;
    }

    private static int tabWidth(int count) {
        int originalWidth = Math.min(54, (BoardMetrics.WIDTH - 12) / Math.max(1, count));
        return Math.round(originalWidth / BoardMetrics.UI_SCALE);
    }

    private static int tabStart(int count) {
        return (BoardMetrics.WIDTH - tabWidth(count) * count) / 2;
    }

    private static int tabAt(double x, int count) {
        int width = tabWidth(count);
        double local = x - tabStart(count);
        if (local < 0 || local >= count * width || local % width >= width - 1) return -1;
        return (int) (local / width);
    }

    private Map<NodeLocation, int[]> seriesLayout() {
        Map<NodeLocation, int[]> original = ClientTreeState.layout(VehicleSeries.GROUP);
        Map<NodeLocation, int[]> queue = new java.util.LinkedHashMap<>();
        int column = (BoardMetrics.COLUMNS - selectedCategory.series.size()) / 2;
        for (VehicleSeries series : selectedCategory.series) {
            List<TreeSnapshot.NodeView> nodes = series.nodes().stream()
                    .filter(node -> visible.contains(node.location()))
                    .sorted(java.util.Comparator.comparingInt(node ->
                            original.getOrDefault(node.location(), new int[2])[0]))
                    .toList();
            for (int row = 0; row < nodes.size(); row++) {
                queue.put(nodes.get(row).location(), new int[]{row, column});
            }
            column++;
        }
        return queue;
    }

    private void rebuildPlates(Map<NodeLocation, int[]> layout, int scrollRow, boolean showRanks) {
        clear(plates);
        clear(lines);

        List<Map.Entry<NodeLocation, int[]>> drawn = new ArrayList<>();
        for (Map.Entry<NodeLocation, int[]> entry : layout.entrySet()) {
            if (!visible.contains(entry.getKey())) continue;
            if (!BoardMetrics.indexable(BoardMetrics.positionOf(layout, entry.getKey()))) continue;
            drawn.add(entry);
        }
        drawn.sort((a, b) -> {
            int byDepth = Integer.compare(a.getValue()[0], b.getValue()[0]);
            return byDepth != 0 ? byDepth : Integer.compare(a.getValue()[1], b.getValue()[1]);
        });

        // Rows are a property of this layout, so they are computed here rather than passed in: the host
        // never filled the counts, and a zero-height window made the depth filter below skip every plate.
        int depthTotal = 0;
        for (Map.Entry<NodeLocation, int[]> entry : drawn) {
            depthTotal = Math.max(depthTotal, entry.getValue()[0] + 1);
        }
        int depthVisible = 1 + (windowHeight() - BoardMetrics.CELL_H) / BoardMetrics.STEP_Y;
        int firstRow = Math.max(0, Math.min(scrollRow, Math.max(0, depthTotal - depthVisible)));
        TechTreeTableSurface.noteRowCounts(depthTotal, depthVisible);
        BoardConnectors.rebuild(lines, layout, visible, ClientTreeState.nodes(), firstRow, windowHeight());

        int lastRow = firstRow + depthVisible;
        // No cap on the visible set: the window already bounds what is drawn (depths below it are folded
        // away), so a second cap would silently drop the deepest branches of a wide group.
        int lastRank = -1;
        for (int i = 0; i < drawn.size(); i++) {
            NodeLocation location = drawn.get(i).getKey();
            TreeSnapshot.NodeView node = ClientTreeState.nodes().get(location);
            if (node == null) continue;
            int[] at = BoardMetrics.positionOf(layout, location);
            int depthRow = drawn.get(i).getValue()[0];
            // Depths above the window are folded away; depths below stay folded until the rail moves.
            if (depthRow < firstRow || depthRow >= lastRow) continue;
            int y = at[1] - firstRow * BoardMetrics.STEP_Y;
            if (showRanks && depthRow != lastRank) {
                addRank(depthRow + 1, y);
                lastRank = depthRow;
            }
            plates.addChild(BoardPlates.build(node, at[0], y,
                    () -> TechTreeTableSurface.focus(node)));
        }

        if (depthTotal > depthVisible) {
            plates.addChild(scrollRail(firstRow, depthTotal, depthVisible));
        }
    }

    private void addRank(int rank, int y) {
        // War Thunder horizontal rank band & subtle divider line across the tree.
        UIElement band = new UIElement();
        band.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (-BoardMetrics.GRID_X + 2))
                .setPosition(YogaEdge.TOP, (float) (y - 3))
                .setWidth(BoardMetrics.WIDTH - 4).setHeight(BoardMetrics.STEP_Y - 1));
        band.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(
                rank % 2 == 0 ? WarThunderTheme.BG_RANK_BAND_EVEN : WarThunderTheme.BG_RANK_BAND_ODD)));
        lines.addChild(band);

        UIElement divider = new UIElement();
        divider.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (-BoardMetrics.GRID_X + 2 + BoardMetrics.LINE_ORIGIN))
                .setPosition(YogaEdge.TOP, (float) (y + BoardMetrics.STEP_Y - 4 + BoardMetrics.LINE_ORIGIN))
                .setWidth(BoardMetrics.WIDTH - 4).setHeight(1));
        divider.style(s -> s.background(new com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture(0x553A4552)));
        lines.addChild(divider);

        Label label = new Label();
        String[] numerals = {"I", "II", "III", "IV", "V", "VI"};
        label.setText(Component.literal(rank <= numerals.length ? numerals[rank - 1] : Integer.toString(rank)));
        label.textStyle(t -> t.textColor(WarThunderTheme.TEXT_GOLD)
                .textAlignHorizontal(Horizontal.CENTER)
                .adaptiveWidth(false).adaptiveHeight(false));
        label.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, -22f).setPosition(YogaEdge.TOP, y + 3f)
                .setWidth(18).setHeight(10));
        plates.addChild(label);
    }

    /** Vertical rail: track plus a thumb whose height is the visible fraction. */
    private UIElement scrollRail(int scrollRow, int rowsTotal, int rowsVisible) {
        UIElement rail = new UIElement();
        rail.setId("tech_tree_scroll");
        rail.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, (float) (BoardMetrics.SCROLL_X - BoardMetrics.GRID_X))
                .setPosition(YogaEdge.TOP, 0f)
                .setWidth(BoardMetrics.SCROLL_W).setHeight(windowHeight()));
        rail.style(s -> s.background(TechTreeTextures.scrollTrack()));

        int thumbH = Math.max(BoardMetrics.SCROLL_MIN_THUMB,
                windowHeight() * rowsVisible / Math.max(1, rowsTotal));
        int travel = windowHeight() - thumbH;
        int thumbY = rowsTotal > rowsVisible
                ? travel * scrollRow / (rowsTotal - rowsVisible) : 0;

        UIElement thumb = new UIElement();
        thumb.setId("tech_tree_scroll_thumb");
        thumb.layout(l -> l.setPositionType(YogaPositionType.ABSOLUTE)
                .setPosition(YogaEdge.LEFT, 0f)
                .setPosition(YogaEdge.TOP, (float) thumbY)
                .setWidth(BoardMetrics.SCROLL_W).setHeight(thumbH));
        thumb.style(s -> s.background(TechTreeTextures.scrollThumb()));
        rail.addChild(thumb);
        return rail;
    }

    private void rebuildDetail(@Nullable TreeSnapshot.NodeView node) {
        clear(detailLayer);
        if (node == null) return;
        detailLayer.addChild(TechTreeDetailPanel.build(node, ClientTreeState.unlocked(node.location())));
    }

    private void clear(UIElement element) {
        for (UIElement child : new ArrayList<>(element.getChildren())) element.removeChild(child);
    }

    /** Drawable node locations, rebuilt from the snapshot and its edge list. */
    private void recomputeVisible() {
        visible.clear();
        TreeSnapshot snapshot = ClientTreeState.snapshot();
        for (TreeSnapshot.NodeView node : snapshot.nodes.values()) {
            if (ClientTreeState.visible(node.location())) visible.add(node.location());
        }
        visible.addAll(snapshot.progress.visibleNodes);
        visible.addAll(snapshot.progress.unlocked);
        // A node whose predecessor is unlocked is reachable, so it is drawn even when the server never listed
        // it: visibility is only pushed for nodes that start hidden.
        for (TreeSnapshot.NodeView node : snapshot.nodes.values()) {
            for (NodeLocation prev : node.prev()) {
                if (snapshot.progress.unlocked.contains(prev)) {
                    visible.add(node.location());
                    break;
                }
            }
        }
    }
}
