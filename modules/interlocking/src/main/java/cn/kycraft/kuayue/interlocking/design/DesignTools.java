package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignModes.Mode.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;

import net.minecraft.network.chat.Component;

/** The tool strip projects the active editor's state. It owns no second selection or edit session. */
final class DesignTools {
    private final DesignLayout ui;
    private final ScrollerView list = new ScrollerView();
    private Context shown;

    private record Context(DesignModes.Mode mode, boolean panel, boolean readOnly, boolean template,
            boolean preview, boolean bus, boolean circuit, boolean flow, boolean available,
            StationDesk.Tool pick, String panelTools, String owner) {}

    DesignTools(DesignLayout ui) {
        this.ui = ui;
    }

    void install(UIElement parent) {
        parent.addChild(list.layout(l -> l.widthPercent(100).flex(1)));
    }

    static Button control(String text, boolean active, Runnable run) {
        var b = new Button().setText(Component.literal(text).withColor(active ? 0xffffff : 0xe0e6ef))
                .setOnClick(e -> { if (e.button == 0) run.run(); });
        b.textStyle(s -> s.adaptiveWidth(false)
                .textWrap(com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap.HOVER_ROLL));
        b.text.layout(l -> l.flex(1).minWidth(0));
        style(b, active);
        b.layout(l -> l.height(17).paddingAll(0));
        return b;
    }

    static void style(Button b, boolean active) {
        b.buttonStyle(s -> s.baseTexture(new ColorRectTexture(active ? 0xff296990 : 0xff373844))
                .hoverTexture(new ColorRectTexture(active ? 0xff367ea8 : 0xff4d5466))
                .pressedTexture(new ColorRectTexture(0xff205674)));
    }

    private void item(String text, boolean active, Runnable run) {
        var button = control(text, active, () -> ui.attempt(run));
        var row = new UIElement().layout(l -> l.paddingHorizontal(3).paddingTop(1));
        row.addChild(button.layout(l -> l.widthPercent(100)));
        ui.row(list, row, 18);
    }

    private void item(String text, Runnable run) {
        item(text, false, run);
    }

    private void gap() {
        ui.row(list, new UIElement(), 6);
    }

    void refresh() {
        var r = ui.root;
        var p = ui.project;
        var mode = r.modes.active();
        var d = r.drawing;
        var owner = p == null ? null : p.objects.get(ui.selected);
        var next = new Context(mode, r.panelSelected(), ui.readOnly(), r.current != r.home,
                ui.desk.preview(), d != null && d.map != null, d != null && d.circuit != null,
                ui.flow != null, p != null, ui.desk.tool(), ui.panel.tools(),
                owner != null && (owner.kind() == Kind.COMBINATION || owner.kind() == Kind.BUS)
                        ? ui.selected : "");
        if (next.equals(shown)) return;
        if (shown == null || shown.mode != mode || shown.preview != next.preview)
            list.verticalScroller.setValue(0f);
        shown = next;
        list.clearAllScrollViewChildren();
        gap();
        if (p == null) {
            item("从扫描件新建", ui.disk::importAtlas);
            item("打开工程", ui.disk::browse);
            gap();
            item("新建模板", ui.library::create);
            return;
        }
        if (next.preview) {
            item("全图", ui::fit);
            item("聚焦选中", ui::frame);
            return;
        }
        if (mode == STATION) {
            for (var tool : StationDesk.Tool.values())
                item(tool.title, ui.desk.tool() == tool, () -> ui.desk.tool(tool));
            gap();
            item("站场管辖", () -> ui.select(ui.primary()));
            item("设计差异", ui.desk::compare);
            item("绘制控制盘", ui.panel::generate);
            item("生成组合图", ui.panel::assemble);
        } else if (next.panel && mode != TEST) {
            ui.panel.tools(this::item);
            gap();
            item("自动绘制", ui.panel::generate);
            item("生成组合图", ui.panel::assemble);
        } else if (mode == DESIGN) {
            if (next.flow && !next.readOnly) {
                item("整理节点", () -> ui.flow.align());
            } else if (next.readOnly) {
                item("另存本机副本", () -> ui.library.save(true));
            } else if (next.template) {
                item("添加角色", () -> ui.library.role(null, 0, 0));
                item(ui.library.saveLabel(), () -> ui.library.save(false));
            } else {
                item("新建总线", ui.wiring::create);
                item("新建组合", () -> ui.create(Kind.COMBINATION));
                item("新建分组", ui::newFolder);
            }
            if (!next.flow && !next.readOnly && !next.owner.isEmpty()) {
                item("添加线束", () -> ui.wiring.bundle(next.owner));
                if (owner.kind() == Kind.COMBINATION)
                    item("新建电路", () -> ui.wiring.local(next.owner));
            }
            gap();
            item("查看引用", ui::references);
            item("模板库", r::browseTemplates);
            if (next.circuit || next.flow) item("节点列表", r::showNodes);
            if (next.template) item("返回工程", () -> r.openDocument(r.home));
        } else if (mode == TEST) {
            if (!next.template) {
                item("站场图", !next.panel && !next.bus && !next.flow && !next.circuit, () -> r.openDocument(r.home));
                item("控制盘", next.panel, r::openPanel);
            }
            item("试算记录", () -> r.modes.tools());
        }
        gap();
        item("全图", ui::fit);
        if (!next.panel && !next.circuit && (!next.template || next.flow)) item("聚焦选中", ui::frame);
        if (mode == TEST) item("退出试算", ui::toggleTest);
    }

    interface Toggle {
        void add(String text, boolean selected, Runnable action);
    }
}
