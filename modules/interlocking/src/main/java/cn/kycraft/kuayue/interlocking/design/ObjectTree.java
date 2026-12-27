package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.TreeIcons.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import com.lowdragmc.lowdraglib2.gui.texture.*;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;
import com.lowdragmc.lowdraglib2.gui.util.TreeNode;

import dev.vfyjxf.taffy.style.*;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.*;

/** Each occurrence has its own tree path. Links select the same station object as the original. */
final class ObjectTree extends TreeList<TreeNode<ObjectTree.Entry, Void>> {
    record Entry(
            String key,
            String title,
            String icon,
            String id,
            String folder,
            String owner,
            String slot,
            boolean link) {
        boolean header() {
            return icon.equals("folder");
        }

        boolean pending() {
            return icon.equals("pending");
        }
    }

    private final ObjectBrowser browser;
    private final DesignLayout ui;
    private final InterlockingProject p;
    private final Map<String, UIElement> rows = new HashMap<>();
    private final Set<Entry> drops = new HashSet<>();
    private final boolean draft;
    private UIElement pressed;

    static String parent(InterlockingProject p, String id) {
        var control = p.combinations.controllers.get(id);
        if (p.bus.parents.containsKey(id)) return p.bus.parents.get(id);
        if (control != null && !p.combinations.master(control.owner()).equals(id))
            return control.owner();
        return p.sectionOf.get(id);
    }

    ObjectTree(DesignLayout ui, ObjectBrowser browser) {
        this.ui = ui;
        this.browser = browser;
        p = ui.project;
        draft = p.edits.draft != null;
        layout(l -> l.widthPercent(100).flexShrink(0).gapAll(0));
        setStaticTree(true);
        setDoubleClickToExpand(false);
        setFlattenRoot(true);
        setNodeUISupplier(this::content);
        setOnNodeUICreated(this::decorate);
        var root = new TreeNode<Entry, Void>(new Entry("root", "", "", "", "", "", "", false));
        if (draft) {
            browser.unfold(SELF);
            append(root, SELF, "", "", "", false, true);
        } else {
            var groups = new LinkedHashMap<String, String>();
            if (browser.folders) {
                groups.putAll(p.edits.folders);
                groups.put("", "未分组");
            } else {
                for (var k : Kind.values()) groups.put(k.name(), k.title);
                groups.put("PART", "进路区段");
            }
            var ids = new LinkedHashMap<String, List<String>>();
            for (String id : p.objects.keySet()) {
                if (browser.folders && parent(p, id) != null) continue;
                ids.computeIfAbsent(browser.group(id), k -> new ArrayList<>()).add(id);
            }
            var areas = ids.get(Kind.AREA.name());
            if (!browser.folders && areas != null) {
                var order = p.station.data.managedAreas.stream().map(UUID::toString).toList();
                areas.sort(Comparator.comparingInt(id -> {
                    int rank = order.indexOf(id);
                    return rank < 0 ? Integer.MAX_VALUE : rank;
                }));
            }
            groups.forEach(
                    (key, title) -> {
                        var objects = ids.getOrDefault(key, List.of());
                        if (objects.isEmpty() && !browser.folders) return;
                        String folder = browser.folders ? key : "";
                        var group =
                                root.createChild(
                                        new Entry(key, title, "folder", "", folder, "", "", false));
                        for (var id : objects) append(group, id, folder, "", "", false, true);
                        if (group.isLeaf() && !ui.filter.isEmpty()) root.removeChild(group);
                    });
        }
        setRoot(root);
        // Flattened roots are inserted in ascending order by TreeList. Expand them only
        // after every top-level row is in place, or the next folder splits the subtree.
        for (var group : root.getChildren()) if (isOpen(group.getKey())) super.expandNode(group);
    }

    private void append(
            TreeNode<Entry, Void> parent,
            String id,
            String folder,
            String owner,
            String slot,
            boolean link,
            boolean recurse) {
        var device = p.objects.get(id);
        boolean edge = !owner.isEmpty();
        boolean member = edge && p.sectionOf.containsKey(id) && owner.equals(p.sectionOf.get(id));
        Role role = null;
        if (edge && !member && !p.edits.buses.containsKey(owner)) {
            var instance = p.combinations.instances.get(owner);
            role = p.combinations.template(instance.template()).roles.get(slot);
        }
        String prefix = role == null ? "" : role.id() + " · ";
        String title = prefix + (device == null ? "[待绑定] " + role.name() : p.name(id));
        String sprite =
                device == null
                        ? "pending"
                        : p.partWays.containsKey(id) ? "part" : device.kind().name();
        String key =
                edge && (!recurse || link || device == null)
                        ? "edge/" + owner + "/" + slot
                        : "object/" + id;
        var entry = new Entry(key, title, sprite, id, folder, owner, slot, link);
        var node = parent.createChild(entry);
        if (device != null && recurse && !link) {
            if (device.kind() == Kind.BUS) {
                p.edits
                        .buses
                        .get(id)
                        .children
                        .forEach(
                                (child, m) -> {
                                    if (p.objects.containsKey(child))
                                        append(
                                                node,
                                                child,
                                                folder,
                                                id,
                                                child,
                                                !browser.folders,
                                                browser.folders);
                                });
            }
            var instance = p.combinations.instances.get(id);
            if (instance != null) {
                instance.children()
                        .forEach(
                                (k, v) ->
                                        append(
                                                node,
                                                v.target(),
                                                folder,
                                                id,
                                                k,
                                                !draft
                                                        && (v.reference()
                                                                || p.combinations
                                                                        .template(
                                                                                instance.template())
                                                                        .master
                                                                        .equals(k)),
                                                !draft && browser.folders));
            }
            if (device.kind() == Kind.SIGNAL_SECTION) {
                for (String track : p.members(id))
                    if (p.objects.containsKey(track))
                        append(node, track, folder, id, track, false, browser.folders);
            }
        }
        String search =
                title
                        + (device == null
                                ? " " + role.kind().title
                                : " " + p.describe(id) + " " + p.identifier(id));
        if (node.isLeaf()
                && !entry.pending()
                && device.kind() != Kind.SIGNAL_SECTION
                && !search.toLowerCase(Locale.ROOT).contains(ui.filter.toLowerCase(Locale.ROOT)))
            parent.removeChild(node);
    }

    private boolean isOpen(Entry item) {
        return !ui.filter.isEmpty() || browser.expanded.contains(item.key);
    }

    @Override
    protected void addNodeUI(TreeNode<Entry, Void> node, int index) {
        if (node.getDimension() > 1 && isOpen(node.getKey())) expandedNodes.add(node);
        super.addNodeUI(node, index);
    }

    @Override
    public void expandNode(TreeNode<Entry, Void> node) {
        browser.expanded.add(node.getKey().key);
        super.expandNode(node);
    }

    @Override
    public void collapseNode(TreeNode<Entry, Void> node) {
        browser.expanded.remove(node.getKey().key);
        super.collapseNode(node);
    }

    @Override
    protected void onNodeClicked(UIEvent e, TreeNode<Entry, Void> node) {
        if (e.button != 0) return;
        var item = node.getKey();
        if (e.target == nodeUIs.get(node).getChildren().getFirst()) return;
        if (item.header()) {
            if (isNodeExpanded(node)) collapseNode(node);
            else expandNode(node);
        } else if (item.pending()) ui.status("拖入匹配的对象，Ctrl 拖放为引用");
        else if (p.edits.buses.containsKey(item.id) && !ui.desk.picking() && !ui.desk.preview())
            ui.root.drawing(item.id, "");
        else ui.pickObject(item.id);
    }

    UIElement role(String owner, String slot) {
        for (var e : nodeUIs.entrySet()) {
            var item = e.getKey().getKey();
            if (item.owner.equals(owner) && item.slot.equals(slot)) return e.getValue();
        }
        return null;
    }

    UIElement find(String id) {
        var row = rows.get(id);
        return row != null && row.getParent() != null ? row : null;
    }

    private UIElement content(TreeNode<Entry, Void> node) {
        var item = node.getKey();
        var line =
                new UIElement()
                        .layout(
                                l ->
                                        l.flexDirection(FlexDirection.ROW)
                                                .alignItems(AlignItems.CENTER)
                                                .flex(1)
                                                .height(18)
                                                .gapAll(4)
                                                .paddingRight(3));
        IGuiTexture sprite =
                item.header()
                        ? DynamicTexture.of(
                                () -> texture(isNodeExpanded(node) ? "folder_open" : "folder"))
                        : texture(item.icon);
        if (item.link) {
            var i = p.combinations.instances.get(item.owner);
            if (i != null && i.children().get(item.slot).search()) {
                IGuiTexture glass =
                        (g, mx, my, x, y, w, h, t) -> {
                            int a = (int) (x + w - 7), b = (int) (y + h - 7);
                            g.fill(a, b, a + 5, b + 5, 0xff142738);
                            g.renderOutline(a, b, 5, 5, 0xff84efff);
                            g.fill(a + 5, b + 5, a + 7, b + 7, 0xff84efff);
                        };
                sprite = GuiTextureGroup.of(sprite, glass);
            } else if (i == null || !p.combinations.template(i.template()).master.equals(item.slot))
                sprite = GuiTextureGroup.of(sprite, texture("link"));
        }
        line.addChild(icon(sprite, 16));
        String name = item.title;
        var label =
                new Label()
                        .setText(
                                Component.literal(name)
                                        .withColor(
                                                item.pending()
                                                        ? 0xffca75
                                                        : item.link
                                                                ? 0x8bd8ff
                                                                : item.header()
                                                                        ? 0xc6d8eb
                                                                        : 0xeeeeee))
                        .textStyle(t -> t.textWrap(TextWrap.HOVER_ROLL))
                        .setOverflowVisible(false)
                        .layout(l -> l.flex(1).height(13).paddingTop(2));
        line.addChild(label);
        if (item.header())
            line.addChild(
                    new Label()
                            .setText(
                                    Component.literal("" + node.getChildren().size())
                                            .withColor(0x9eb2c8))
                            .layout(l -> l.width(24).paddingRight(4)));
        return line;
    }

    private void decorate(TreeNode<Entry, Void> node, UIElement row) {
        var item = node.getKey();
        row.getChildren().getFirst().layout(l -> l.marginLeft(3 + 12 * (node.getDimension() - 1)));
        row.layout(l -> l.height(18).flexShrink(0));
        var idle = new ColorRectTexture(item.header() ? 0xff343a47 : 0x00000000);
        var selected = new ColorRectTexture(0xff3b5978);
        var hover = new ColorRectTexture(0xff32596e);
        var drop = new ColorRectTexture(0xff347265);
        if (node.getDimension() > 1) {
            int level = node.getDimension() - 1;
            var guide =
                    new UIElement()
                            .layout(
                                    l ->
                                            l.positionType(
                                                            dev.vfyjxf.taffy.style.TaffyPosition
                                                                    .ABSOLUTE)
                                                    .left(0)
                                                    .top(0)
                                                    .width(12 * level + 3)
                                                    .height(18))
                            .setAllowHitTest(false);
            guide.style(
                    style ->
                            style.backgroundTexture(
                                    (g, mx, my, x, y, w, h, t) -> {
                                        for (int i = 0; i < level; i++) {
                                            int line = (int) x + 6 + i * 12;
                                            g.fill(
                                                    line,
                                                    (int) y,
                                                    line + 1,
                                                    (int) (y + h),
                                                    0x557e9ab8);
                                            if (i == level - 1)
                                                g.fill(
                                                        line,
                                                        (int) y + 9,
                                                        line + 6,
                                                        (int) y + 10,
                                                        0x557e9ab8);
                                        }
                                    }));
            row.addChild(guide);
        }
        row.style(
                st ->
                        st.backgroundTexture(
                                DynamicTexture.of(
                                        () -> {
                                            if (drops.contains(item)) return drop;
                                            if (row.isSelfOrChildHover()
                                                    || !item.id.isEmpty()
                                                            && item.id.equals(ui.hovered))
                                                return hover;
                                            String activeId = ui.desk.preview() ? ui.desk.focused() : ui.selected;
                                            return !item.id.isEmpty() && item.id.equals(activeId)
                                                    ? selected
                                                    : idle;
                                        })));
        if (!item.header() && !item.pending()) {
            if (item.owner.isEmpty() || find(item.id) == null) rows.put(item.id, row);
            if (ui.filter.isEmpty() && item.title.length() > 12)
                row.style(
                        s ->
                                s.tooltips(
                                        Component.literal(
                                                p.describe(item.id)
                                                        + " · "
                                                        + p.identifier(item.id))));
            row.addEventListener(
                    UIEvents.MOUSE_DOWN,
                    e -> {
                        if (e.button == 0) pressed = row;
                    });
            row.addEventListener(UIEvents.MOUSE_UP, e -> pressed = null);
            row.addEventListener(UIEvents.MOUSE_ENTER, e -> ui.hovered = item.id, true);
            row.addEventListener(
                    UIEvents.MOUSE_LEAVE,
                    e -> {
                        if (ui.hovered.equals(item.id)) ui.hovered = "";
                        if (!draft && pressed == row && row.isMouseDown(0))
                            row.startDrag(
                                    new ObjectBrowser.Drag(List.of(item.id)),
                                    new TextTexture(p.name(item.id)));
                        if (pressed == row) pressed = null;
                    },
                    true);
        }
        if (draft) return;
        row.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    if (e.button == 1) context(e, item);
                });
        row.addEventListener(
                UIEvents.DRAG_ENTER,
                e -> {
                    if (canDrop(e.dragHandler.draggingObject, item)) drops.add(item);
                },
                true);
        row.addEventListener(UIEvents.DRAG_LEAVE, e -> drops.remove(item), true);
        row.addEventListener(
                UIEvents.DRAG_PERFORM,
                e -> {
                    drops.remove(item);
                    e.stopPropagation();
                    var dragged = e.dragHandler.draggingObject;
                    boolean reference = Screen.hasControlDown();
                    ui.attempt(() -> drop(dragged, item, reference));
                });
    }

    private boolean canDrop(Object payload, Entry item) {
        if (payload instanceof Pack pack) {
            if (!item.pending()) return true;
            var i = p.combinations.instances.get(item.owner);
            return pack.root()
                    .equals(p.combinations.template(i.template()).roles.get(item.slot).template());
        }
        if (!(payload instanceof ObjectBrowser.Drag drag)) return false;
        if (item.header()) return browser.folders;
        if (!item.owner.isEmpty() && p.combinations.instances.containsKey(item.owner)) {
            var i = p.combinations.instances.get(item.owner);
            return drag.ids().size() == 1
                    && p.combinations.accepts(
                            p.combinations.template(i.template()).roles.get(item.slot),
                            drag.ids().getFirst());
        }
        return !item.pending()
                && p.objects.get(item.id).kind() == Kind.SIGNAL_SECTION
                && drag.ids().stream().allMatch(p.plan.of(Kind.TRACK)::contains);
    }

    private void drop(Object payload, Entry item, boolean reference) {
        if (payload instanceof Pack pack) {
            if (item.pending()) {
                if (!canDrop(pack, item)) throw new IllegalArgumentException("此角色需要匹配的实例");
                ui.edit(
                        () -> {
                            var id = p.combinations.create(pack, item.folder);
                            p.combinations.rebind(item.owner, item.slot, new Link(id, reference));
                            browser.unfold(id);
                            ui.select(id);
                        });
            } else ui.library.drop(pack, item.folder);
            return;
        }
        if (!(payload instanceof ObjectBrowser.Drag drag)) return;
        if (!canDrop(payload, item)) throw new IllegalArgumentException("对象类型不匹配");
        if (item.header()) {
            for (String id : drag.ids()) browser.place(id, item.folder);
            return;
        }
        if (!item.owner.isEmpty() && p.combinations.instances.containsKey(item.owner)) {
            var id = drag.ids().getFirst();
            ui.edit(() -> p.combinations.rebind(item.owner, item.slot, new Link(id, reference)));
            ui.select(item.owner);
            ui.wiring.choices();
        } else {
            ui.edit(() -> p.addTracks(item.id, drag.ids()));
            browser.unfold(item.id);
            ui.select(item.id);
        }
    }

    private void context(UIEvent e, Entry item) {
        var menu =
                (!item.owner.isEmpty() && !item.pending())
                        ? com.lowdragmc.lowdraglib2.gui.util.TreeBuilder.Menu.start()
                        : browser.creation(item.folder);
        if (item.header() && browser.folders && !item.folder.isEmpty()) {
            menu.crossLine()
                    .leaf(
                            "重命名分组",
                            () ->
                                    ui.prompt(
                                            "分组名",
                                            item.title,
                                            v ->
                                                    ui.edit(
                                                            () ->
                                                                    p.edits.folders.put(
                                                                            item.folder, v))))
                    .leaf("解散分组", () -> ui.edit(() -> p.removeFolder(item.folder)));
        } else if (!item.owner.isEmpty() && p.combinations.instances.containsKey(item.owner)) {
            var instance = p.combinations.instances.get(item.owner);
            var t = p.combinations.template(instance.template());
            if (!t.master.equals(item.slot)) {
                menu.leaf("选择绑定对象", () -> ui.wiring.choose(item.owner, item.slot));
                menu.leaf(
                        "打开自动搜索",
                        () -> {
                            ui.edit(
                                    () ->
                                            p.combinations.rebind(
                                                    item.owner, item.slot, Link.search("")));
                            ui.wiring.choices();
                        });
            }
            if (!item.pending() && !t.master.equals(item.slot) && !t.searches.contains(item.slot))
                menu.leaf(
                                item.link ? "改为从属" : "解除接管，改为引用",
                                () ->
                                        ui.edit(
                                                () ->
                                                        p.combinations.rebind(
                                                                item.owner,
                                                                item.slot,
                                                                new Link(item.id, !item.link))))
                        .leaf(
                                "解除绑定",
                                () ->
                                        ui.edit(
                                                () ->
                                                        p.combinations.rebind(
                                                                item.owner,
                                                                item.slot,
                                                                Link.pending())));
        } else if (p.edits.buses.containsKey(item.owner)) {
            menu.leaf(
                    "定位到总线",
                    () -> {
                        ui.root.drawing(item.owner, "");
                        ui.select(item.id);
                    });
            menu.leaf("接点对应", () -> ui.wiring.assign(item.id));
            menu.leaf("从总线取下", () -> ui.edit(() -> p.bus.unmount(item.id)));
        } else if (!item.owner.isEmpty()) {
            menu.leaf("移出信号区段", () -> ui.edit(() -> p.member(item.owner, item.id)));
        } else if (!item.header()) {
            menu.crossLine()
                    .leaf(
                            "重命名",
                            () -> {
                                ui.select(item.id);
                                ui.rename();
                            });
        }
        browser.menu(e, menu);
    }
}
