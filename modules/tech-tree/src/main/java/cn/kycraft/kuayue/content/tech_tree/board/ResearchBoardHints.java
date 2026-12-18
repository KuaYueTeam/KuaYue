package cn.kycraft.kuayue.content.tech_tree.board;

import cn.kycraft.kuayue.content.tech_tree.preview.Blueprint2DPreview;
import cn.kycraft.kuayue.content.tech_tree.preview.BlueprintPreview;
import cn.kycraft.kuayue.content.tech_tree.CheckResult;
import cn.kycraft.kuayue.content.tech_tree.ClientTreeState;
import cn.kycraft.kuayue.content.tech_tree.NodeLocation;
import cn.kycraft.kuayue.content.tech_tree.ResearchCategory;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeGroupPublishPanel;
import cn.kycraft.kuayue.content.tech_tree.screen.TechTreeScreen;
import cn.kycraft.kuayue.content.tech_tree.net.TreeSnapshot;
import cn.kycraft.kuayue.content.tech_tree.VehicleSeries;

import cn.kycraft.kuayue.content.tech_tree.net.TechTreeRpc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

public final class ResearchBoardHints {
    private NodeLocation checked;
    private CheckResult result;
    private long nextCheck;
    private boolean pending;

    public void reset() {
        checked = null;
        result = null;
        nextCheck = 0;
    }

    public void render(GuiGraphics graphics, BoardView board, @Nullable TreeSnapshot.NodeView hovered,
                int mouseX, int mouseY, int scrollRow, float partialTick) {
        NodeLocation focus = TechTreeScreen.getMenuFocus();
        if (focus != null) {
            var node = ClientTreeState.nodes().get(focus);
            if (node != null && !TechTreeGroupPublishPanel.needsPublish(focus.groupId())) {
                for (VehicleSeries series : prerequisites(node)) {
                    int[] rect = linkBounds(node, series);
                    int color = contains(rect, mouseX, mouseY) ? 0xFF45688F : 0xFF293F60;
                    graphics.fill(rect[0], rect[1], rect[0] + rect[2], rect[1] + rect[3], color);
                    drawLine(graphics, requirement(series), rect[0] + 3, rect[1] + 2, rect[2] - 6, 0xFFFFFFFF);
                }
            }
            reset();
            return;
        }

        if (hovered != null) updateCheck(hovered.location());
        else reset();

        for (NodeLocation location : board.displayedLayout().keySet()) {
            if (!board.isNodeDrawable(location)) continue;
            int[] rect = bounds(board, location, scrollRow);
            if (rect == null) continue;
            boolean complete = ClientTreeState.unlocked(location);
            boolean ready = location.equals(checked) && result != null && result.unlockable();
            if (complete || ready) {
                int edge = rect[0] + BoardMetrics.CELL_W;
                graphics.fill(edge - 4, rect[1] + 1, edge - 1, rect[1] + 4,
                        complete ? 0xFFD5F0FF : 0xFFB8FFCC);
            }
        }

        if (hovered != null) {
            highlight(graphics, board, hovered, hovered.prev(), scrollRow, 0xFFFFCF76, true);
            highlight(graphics, board, hovered, hovered.next(), scrollRow, 0xFF8CE8FF, false);
            tooltip(graphics, nodeSummary(hovered), BlueprintPreview.vehicleFile(hovered), mouseX, mouseY, partialTick);
        } else {
            ResearchCategory series = board.categoryAt(mouseX, mouseY);
            if (series == null) return;
            var lines = new ArrayList<Component>();
            var nodes = series.nodes();
            long completed = nodes.stream().filter(node -> ClientTreeState.unlocked(node.location())).count();
            lines.add(Component.literal(series.caption().getString() + "  " + completed + "/" + nodes.size()));
            for (VehicleSeries prerequisite : series.missingPrerequisites()) lines.add(requirement(prerequisite));
            tooltip(graphics, lines, null, mouseX, mouseY, partialTick);
        }
    }

    private void updateCheck(NodeLocation location) {
        if (!location.equals(checked)) {
            reset();
            checked = location;
            nextCheck = System.nanoTime() + 200_000_000L;
        }
        if (ClientTreeState.unlocked(location) || pending || System.nanoTime() < nextCheck) return;
        pending = true;
        nextCheck = System.nanoTime() + 1_000_000_000L;
        TechTreeRpc.canUnlock().request(location.toString()).whenComplete((check, failure) ->
                Minecraft.getInstance().execute(() -> {
                    pending = false;
                    if (failure == null && location.equals(checked)) result = check;
                }));
    }

    private List<Component> nodeSummary(TreeSnapshot.NodeView node) {
        var lines = new ArrayList<Component>();
        String model = node.location().name().replaceFirst("^node_(head_|carriage_|freight_)?", "")
                .replaceFirst("_blueprint$", "");
        String key = "tech_tree.vehicle." + model;
        var language = net.minecraft.locale.Language.getInstance();
        lines.add(Component.translatable(language.has(key + ".name") ? key + ".name" : node.nameKey()));
        if (language.has(key + ".year")) lines.add(Component.translatable(key + ".year"));
        if (ClientTreeState.unlocked(node.location())) {
            lines.add(status(true));
            return lines;
        }
        if (result != null && result.unlockable()) lines.add(status(false));
        for (VehicleSeries series : prerequisites(node)) lines.add(requirement(series));
        if (result != null) {
            for (NodeLocation parent : result.missingNodes()) {
                if (isCrossSeries(node.location(), parent)) continue;
                var need = ClientTreeState.nodes().get(parent);
                if (need != null) lines.add(Component.translatableWithFallback("tech_tree.hint.predecessor",
                        "Requires %s", Component.translatable(need.nameKey())));
            }
            if (!result.missingItems().isEmpty()) {
                String items = String.join(", ", result.missingItems().stream()
                        .map(stack -> stack.getHoverName().getString() + " ×" + stack.getCount()).toList());
                lines.add(Component.translatableWithFallback("tech_tree.hint.items", "Missing: %s", items));
            }
            if (!result.enoughLevel()) lines.add(Component.translatableWithFallback(
                    "tech_tree.hint.experience", "Needs level %s / %s XP", node.level(), node.exp()));
        }
        return lines;
    }

    private static boolean isCrossSeries(NodeLocation node, NodeLocation parent) {
        VehicleSeries series = VehicleSeries.of(parent);
        return series != null && series != VehicleSeries.of(node);
    }

    private static List<VehicleSeries> prerequisites(TreeSnapshot.NodeView node) {
        var series = new LinkedHashSet<VehicleSeries>();
        if (!ClientTreeState.unlocked(node.location())) {
            for (NodeLocation parent : node.prev()) {
                if (isCrossSeries(node.location(), parent) && !ClientTreeState.unlocked(parent)) {
                    series.add(VehicleSeries.of(parent));
                }
            }
        }
        return List.copyOf(series);
    }

    public static int[] linkBounds(TreeSnapshot.NodeView node, VehicleSeries series) {
        return new int[]{178, 70 + prerequisites(node).indexOf(series) * 11, 115, 10};
    }

    @Nullable
    public static VehicleSeries linkAt(TreeSnapshot.NodeView node, double x, double y) {
        for (VehicleSeries series : prerequisites(node)) {
            if (contains(linkBounds(node, series), x, y)) return series;
        }
        return null;
    }

    private static boolean contains(int[] rect, double x, double y) {
        return x >= rect[0] && x < rect[0] + rect[2] && y >= rect[1] && y < rect[1] + rect[3];
    }

    private static Component requirement(VehicleSeries series) {
        return Component.translatableWithFallback("tech_tree.hint.series", "Requires %s · %s",
                series.caption(), series.progress());
    }

    private static Component status(boolean complete) {
        return complete
                ? Component.translatableWithFallback("tech_tree.hint.complete", "Researched")
                : Component.translatableWithFallback("tech_tree.hint.ready", "Can research");
    }

    @Nullable
    private static int[] bounds(BoardView board, NodeLocation location, int scrollRow) {
        Map<NodeLocation, int[]> layout = board.displayedLayout();
        if (!layout.containsKey(location)) return null;
        int[] position = BoardMetrics.positionOf(layout, location);
        int y = position[1] - scrollRow * BoardMetrics.STEP_Y;
        if (!BoardMetrics.indexable(position) || !BoardMetrics.inWindow(y, board.windowHeight())) return null;
        return new int[]{BoardMetrics.GRID_X + position[0], board.gridY() + y};
    }

    private static void highlight(GuiGraphics graphics, BoardView board, TreeSnapshot.NodeView node,
                                  List<NodeLocation> links, int scrollRow, int color, boolean predecessor) {
        int[] center = bounds(board, node.location(), scrollRow);
        if (center == null) return;
        for (NodeLocation link : links) {
            if (!board.isNodeDrawable(link)) continue;
            int[] other = bounds(board, link, scrollRow);
            if (other == null) continue;
            graphics.renderOutline(other[0], other[1], BoardMetrics.CELL_W, BoardMetrics.CELL_H, color);
            int[] from = predecessor ? other : center;
            int[] to = predecessor ? center : other;
            int fromY = from[1] + BoardMetrics.CELL_H;
            int toY = to[1];
            if (fromY >= toY) continue;
            int x1 = from[0] + BoardMetrics.CELL_W / 2;
            int x2 = to[0] + BoardMetrics.CELL_W / 2;
            int bend = (fromY + toY) / 2;
            graphics.fill(x1, fromY, x1 + 1, bend + 1, color);
            graphics.fill(Math.min(x1, x2), bend, Math.max(x1, x2) + 1, bend + 1, color);
            graphics.fill(x2, bend, x2 + 1, toY, color);
        }
    }

    private static void tooltip(GuiGraphics graphics, List<Component> lines,
                                @Nullable net.minecraft.resources.ResourceLocation previewFile,
                                int mouseX, int mouseY, float partialTick) {
        var font = Minecraft.getInstance().font;
        boolean hasPreview = Blueprint2DPreview.hasPreview(previewFile);
        int textWidth = lines.stream().mapToInt(font::width).max().orElse(0) + 8;
        int width = Math.min(144, Math.max(textWidth, hasPreview ? Blueprint2DPreview.BOX_W + 8 : 0));
        int previewBlockH = hasPreview ? Blueprint2DPreview.BOX_H + 4 : 0;
        int height = lines.size() * 10 + 6 + previewBlockH;
        int x = Math.min(BoardMetrics.WIDTH - width - 3, mouseX + 9);
        int y = Math.max(2, Math.min(mouseY - height - 4, BoardMetrics.HEIGHT - height - 3));
        graphics.fill(x, y, x + width, y + height, 0xF021314A);
        graphics.renderOutline(x, y, width, height, 0xFF6E91BB);
        int textTop = y + 3;
        if (hasPreview && previewFile != null) {
            int previewW = Math.min(Blueprint2DPreview.BOX_W, width - 8);
            int previewX = x + (width - previewW) / 2;
            Blueprint2DPreview.render(graphics, previewFile, previewX, y + 3, previewW, Blueprint2DPreview.BOX_H, partialTick);
            textTop = y + 3 + Blueprint2DPreview.BOX_H + 3;
        }
        for (int i = 0; i < lines.size(); i++) {
            drawLine(graphics, lines.get(i), x + 4, textTop + i * 10, width - 8, 0xFFFFFFFF);
        }
    }

    private static void drawLine(GuiGraphics graphics, Component text, int x, int y, int width, int color) {
        var font = Minecraft.getInstance().font;
        graphics.drawString(font, font.plainSubstrByWidth(text.getString(), width), x, y, color, false);
    }
}
