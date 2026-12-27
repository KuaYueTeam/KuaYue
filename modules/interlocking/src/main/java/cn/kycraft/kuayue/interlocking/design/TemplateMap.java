package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.GraphView;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.network.chat.Component;

/** Structure only. A containment edge is derived from the role, never a data wire. */
final class TemplateMap extends GraphView {
    private final DesignLayout ui;
    private int width, height;
    private boolean first = true;
    private String reveal = "";
    private java.util.Set<String> known = java.util.Set.of();

    private record Moving(String key, float x, float y) {}

    TemplateMap(DesignLayout ui) {
        this.ui = ui;
        layout(l -> l.widthPercent(100).flex(1));
        addEventListener(
                UIEvents.DRAG_PERFORM,
                e -> {
                    var pt = contentRoot.getLocalMouse(e.x, e.y);
                    int x = Math.round(pt.x - contentRoot.getPositionX()),
                            y = Math.round(pt.y - contentRoot.getPositionY());
                    if (e.dragHandler.draggingObject instanceof Pack pack)
                        ui.attempt(() -> ui.library.role(pack, x, y));
                    if (e.dragHandler.draggingObject instanceof Moving m) {
                        var t = ui.project.edits.draft;
                        var role = t.roles.get(m.key);
                        if (role != null)
                            ui.edit(
                                    () ->
                                            t.roles.put(
                                                    m.key,
                                                    role.position(
                                                            Math.round(x - m.x),
                                                            Math.round(y - m.y))));
                    }
                });
        addEventListener(
                UIEvents.TICK,
                e -> {
                    if (first && getContentWidth() > 10 && width > 0) {
                        center();
                        first = false;
                        reveal = "";
                    } else if (!reveal.isEmpty() && ui.root.current.map == this) {
                        var role = ui.project.edits.draft.roles.get(reveal);
                        reveal = "";
                        if (role != null && (role.x() < getOffsetX() || role.y() < getOffsetY()
                                || role.x() + 150 > getOffsetX() + getContentWidth() / getScale()
                                || role.y() + 68 > getOffsetY() + getContentHeight() / getScale()))
                            center();
                    }
                });
    }

    void center() {
        fit(-12, -8, Math.max(432, width + 12), Math.max(264, height + 12), 0.1f);
    }

    void rebuild() {
        clearAllContentChildren();
        var t = ui.project.edits.draft;
        if (!first && t.roles.containsKey(ui.selected) && !known.contains(ui.selected)) reveal = ui.selected;
        known = java.util.Set.copyOf(t.roles.keySet());
        width = 400;
        height = 248;
        for (var r : t.roles.values()) {
            width = Math.max(width, r.x() + 155);
            height = Math.max(height, r.y() + 72);
        }
        int root = width / 2;
        int firstRow = t.roles.values().stream().mapToInt(Role::y).min().orElse(148);
        int mid = 80 + Math.max(4, (firstRow - 80) / 2);
        for (var entry : t.roles.entrySet()) {
            var r = entry.getValue();
            int x = r.x() + 75, y = r.y();
            boolean reference = t.searches.contains(entry.getKey());
            line(root, 80, root, mid, false);
            // Cards in a second row are still siblings. Route around an earlier card
            // instead of implying that the connection originates in its lower edge.
            int lane = x;
            for (var other : t.roles.values()) {
                if (other.y() >= y || other.y() + 68 < mid) continue;
                if (x >= other.x() && x <= other.x() + 150)
                    lane = x < root ? r.x() + 169 : r.x() - 19;
            }
            line(root, mid, lane, mid, false);
            if (lane != x) {
                int bend = Math.max(mid, y - 16);
                line(lane, mid, lane, bend, reference);
                line(lane, bend, x, bend, reference);
                line(x, bend, x, y, reference);
            } else line(x, mid, x, y, reference);
        }
        card(
                SELF,
                t.id + " · " + t.name,
                t.board.needsBus()
                        ? "Parent · 总线"
                        : t.parentRole.isEmpty() ? "组合模板" : "Parent · 组合",
                root - 75,
                12);
        t.roles.forEach(
                (key, r) ->
                        card(
                                key,
                                r.id() + " · " + r.name(),
                                r.kind().title
                                        + (t.master.equals(key)
                                                ? " · MASTER"
                                                : t.parentRole.equals(key)
                                                        ? " · Parent"
                                                        : t.searches.contains(key) ? " · 引用" : ""),
                                r.x(),
                                r.y()));
    }

    private void line(int x, int y, int x2, int y2, boolean reference) {
        if (!reference) {
            segment(x, y, x2, y2, 0xff91a9ba);
            return;
        }
        int dx = Integer.signum(x2 - x), dy = Integer.signum(y2 - y);
        int length = Math.abs(x2 - x) + Math.abs(y2 - y);
        for (int i = 0; i < length; i += 9) {
            int end = Math.min(i + 4, length);
            segment(x + dx * i, y + dy * i, x + dx * end, y + dy * end, 0xffcfaaef);
        }
    }

    private void segment(int x, int y, int x2, int y2, int color) {
        addContentChild(
                new UIElement()
                        .layout(
                                l ->
                                        l.positionType(TaffyPosition.ABSOLUTE)
                                                .left(Math.min(x, x2))
                                                .top(Math.min(y, y2))
                                                .width(Math.abs(x2 - x) + 1)
                                                .height(Math.abs(y2 - y) + 1))
                        .style(s -> s.backgroundTexture(new ColorRectTexture(color)))
                        .setAllowHitTest(false));
    }

    private void card(String key, String title, String type, int x, int y) {
        var p = ui.project;
        long states = p.fields(key).stream().filter(InterlockingProject.Member::state).count();
        long attrs =
                p.fields(key).stream()
                        .filter(m -> !m.state() && m.type() != LogicGraph.Op.BIND)
                        .count();
        boolean reference = p.edits.draft.searches.contains(key);
        var item =
                new UIElement()
                        .layout(
                                l ->
                                        l.positionType(TaffyPosition.ABSOLUTE)
                                                .left(x)
                                                .top(y)
                                                .width(150)
                                                .height(68)
                                                .paddingAll(2)
                                                .gapAll(4))
                        .style(s -> s.backgroundTexture(new ColorRectTexture(0xff222632)));
        item.addChild(
                new Label()
                        .setText(Component.literal(title))
                        .layout(l -> l.height(17).paddingAll(3))
                        .style(
                                s ->
                                        s.backgroundTexture(
                                                new ColorRectTexture(
                                                        ui.selected.equals(key)
                                                                ? 0xff286c87
                                                                : reference ? 0xff60507b : 0xff455364))));
        item.addChild(new Label().setText(Component.literal(" " + type)));
        item.addChild(
                new Label()
                        .setText(
                                Component.literal(
                                        " 输入 "
                                                + p.combinations.pins(key).size()
                                                + "   属性 "
                                                + attrs
                                                + "   状态 "
                                                + states)));
        item.addChild(
                new Label()
                        .setText(
                                Component.literal(
                                        key.equals(SELF)
                                                ? " " + p.edits.draft.category
                                                : " 覆盖图 "
                                                        + p.edits.graphs.keySet().stream()
                                                                .filter(
                                                                        k ->
                                                                                k.startsWith(
                                                                                        key + "/"))
                                                                .count())));
        item.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button != 0) return;
                    if (!key.equals(SELF) && !ui.readOnly()) {
                        var pt = item.getLocalMouse(e.x, e.y);
                        item.startDrag(
                                new Moving(
                                        key,
                                        pt.x - item.getPositionX(),
                                        pt.y - item.getPositionY()),
                                new com.lowdragmc.lowdraglib2.gui.texture.TextTexture(title));
                    }
                    e.stopPropagation();
                });
        item.addEventListener(
                UIEvents.CLICK,
                e -> {
                    if (e.button == 0) ui.select(key);
                });
        item.addEventListener(
                UIEvents.DOUBLE_CLICK,
                e -> {
                    var role = p.edits.draft.roles.get(key);
                    if (role != null && !role.template().isEmpty())
                        ui.library.openNested(role.template());
                });
        addContentChild(item);
    }
}
