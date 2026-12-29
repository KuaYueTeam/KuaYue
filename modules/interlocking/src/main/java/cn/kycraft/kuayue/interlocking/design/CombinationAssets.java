package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;

import cn.kycraft.kuayue.interlocking.design.CombinationTemplate.Pack;
import com.lowdragmc.lowdraglib2.editor.resource.*;
import com.lowdragmc.lowdraglib2.editor.ui.View;
import com.lowdragmc.lowdraglib2.editor.ui.resource.ResourceProviderContainer;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.TextWrap;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Selector;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;

import java.util.*;

/** Docked independently of the current tool. LDLib owns the grid, the computer owns its contents. */
final class CombinationAssets extends View {
    enum Source {
        BUILTIN("内置库"), PERSONAL("本机库"), PROJECT("工程库"), EXCHANGE("交换文件");
        final String title;
        Source(String title) { this.title = title; }
        @Override public String toString() { return title; }
    }

    private static final String ALL = "全部分类";
    private final InterlockingWorkbench ui;
    private final Selector<Source> source = new Selector<>();
    private final Selector<String> category = new Selector<>();
    private final TextField search = new TextField();
    private final Grid grid;
    private Map<String, Pack> packs = Map.of();
    private TemplateLibrary.Catalog catalog;
    private InterlockingProject project;

    CombinationAssets(InterlockingWorkbench ui) {
        super("资产库");
        this.ui = ui;
        grid = new Grid();
        source.setCandidates(List.of(Source.values())).setSelected(Source.BUILTIN, false)
                .setOnValueChanged(s -> load(true));
        category.setSelected(ALL, false).setOnValueChanged(s -> filter());
        search.textFieldStyle(s -> s.placeholder(Component.literal("搜索组合")));
        search.setTextResponder(s -> filter());
        var header = row();
        header.addChildren(ui.button("＋ 模板", ui::createTemplate),
                ui.button("＋ 自定义组合", () -> ui.place(null)),
                source.layout(l -> l.width(72)), category.layout(l -> l.width(86)),
                search.layout(l -> l.flex(1).minWidth(40)),
                ui.button("导入", () -> ui.disk.pick(IMPORT_TEMPLATE,"导入组合",null,new byte[0])),
                ui.button("刷新", () -> ui.disk.send(LIBRARY)));
        addChildren(header,grid);
        // A keyboard operation on an asset must never delete an object on the drawing.
        addEventListener(UIEvents.KEY_DOWN, e -> e.stopPropagation());
    }

    void received(DesignApplication.Operation op) {
        if (op == IMPORT_TEMPLATE || op == STORE_TEMPLATE) {
            source.setSelected(op == IMPORT_TEMPLATE ? Source.EXCHANGE : Source.PERSONAL, false);
            load(true);
            ui.showAssets();
        } else refreshCatalog();
    }

    void refreshCatalog() {
        if (catalog != ui.disk.library || source.getValue() == Source.PROJECT && project != ui.project())
            load(false);
    }

    private void load(boolean reset) {
        catalog = ui.disk.library;
        project = source.getValue() == Source.PROJECT ? ui.project() : null;
        packs = switch (source.getValue()) {
            case BUILTIN -> catalog.builtin();
            case PERSONAL -> catalog.personal();
            case EXCHANGE -> catalog.exchange();
            case PROJECT -> {
                var entries = new LinkedHashMap<String, Pack>();
                if (project != null) {
                    var library = project.edits.templates;
                    for (String id : library.keySet()) entries.put(id, new Pack(id, library));
                }
                yield entries;
            }
        };
        var categories = new LinkedHashSet<String>();
        categories.add(ALL);
        packs.values().forEach(pack -> categories.add(pack.main().category));
        String current = category.getValue();
        category.setCandidates(List.copyOf(categories))
                .setSelected(reset || !categories.contains(current) ? ALL : current, false);
        if (reset) search.setText("", false);
        filter();
    }

    private void filter() {
        var query = search.getValue().strip().toLowerCase(Locale.ROOT);
        var group = category.getValue();
        var visible = packs.values().stream().filter(pack -> {
            var t = pack.main();
            return (ALL.equals(group) || t.category.equals(group))
                    && (t.name + " " + t.id + " " + t.category).toLowerCase(Locale.ROOT).contains(query);
        }).toList();
        grid.display(visible);
    }

    private void save(Pack pack) {
        if (ui.disk.library.personal().containsKey(pack.root()))
            ui.confirm("覆盖本机库中的 " + pack.main().name + "？", "覆盖", () -> ui.disk.store(pack,false));
        else ui.disk.store(pack,false);
    }

    private TreeBuilder.Menu menu(Pack item) {
        var from = source.getValue();
        var menu = TreeBuilder.Menu.start().leaf("打开模板", ui.action(() -> ui.openTemplate(item.checked(), from, false)));
        if (ui.active instanceof TemplateDrawing tab) {
            menu.leaf("添加为子组合", ui.action(() -> tab.addRole(item.checked(), 0, 0)));
            menu.leaf("从公开成员创建引用接口", ui.action(() -> tab.signature(item.main())));
            if (tab.template().roles.values().stream().anyMatch(r -> r.template().equals(item.root())))
                menu.leaf("更新当前模板中的子组合", ui.action(() ->
                        ui.edit(p -> DesignOperations.refreshTemplateChild(p, item.checked()))));
        } else if (ui.project() != null)
            menu.leaf("放置组合", ui.action(() -> ui.place(item.checked())));
        if (ui.project() != null && from != Source.PROJECT) {
            boolean replace = ui.project().edits.templates.containsKey(item.root());
            Runnable publish = () -> ui.publishTemplate(item.checked(), null);
            menu.leaf(replace ? "更新工程库" : "导入工程库", ui.action(() -> {
                if (replace) ui.confirm("更新工程库中的 " + item.main().name + "？", "更新", publish);
                else publish.run();
            }));
        }
        if (from == Source.PROJECT || from == Source.PERSONAL)
            menu.leaf("重命名", ui.action(() -> ui.prompt("模板名称", item.main().name, name -> {
                var revised = CombinationTemplate.edit(item);
                revised.edits.draft.name = CircuitBoard.name(name);
                var next = CombinationTemplate.export(revised);
                if (from == Source.PERSONAL) ui.disk.store(next, false);
                else ui.publishTemplate(next, null);
            })));
        if (from == Source.PROJECT)
            menu.leaf("从工程库移除", ui.action(() -> ui.confirm("移除 " + item.main().name + "？",
                    "移除", () -> ui.removeTemplate(item.root()))));
        if (source.getValue() != Source.PERSONAL)
            menu.leaf("存入本机库", ui.action(() -> save(item.checked())));
        menu.leaf("另存本机副本…", ui.action(() -> ui.prompt("副本名称",item.main().name + " 副本",
                name -> save(item.duplicate(name)))));
        menu.leaf("导出组合…", ui.action(() -> ui.disk.store(item.checked(),true)));
        if (source.getValue() == Source.PERSONAL)
            menu.leaf("从本机库移除", ui.action(() -> ui.confirm("移除 " + item.main().name + "？",
                    "移除", () -> ui.disk.deleteTemplate(item.root()))));
        return menu;
    }

    private final class Grid extends ResourceProviderContainer<Pack> {
        Grid() {
            super(new BuiltinResourceProvider<>("kuayue",new Templates().getResourceInstance()));
            nameSupplier = key -> resourceProvider.getResource(key).main().name;
            uiSupplier = key -> {
                var t = resourceProvider.getResource(key).main();
                var tile = new UIElement().layout(l -> l.widthPercent(100).paddingHorizontal(4));
                var title = label(t.name, TEXT);
                var code = label(t.id.equals(t.name) ? t.category : t.id, BLUE);
                for (var line : List.of(title, code))
                    line.textStyle(s -> s.adaptiveWidth(false).textWrap(TextWrap.HOVER_ROLL));
                tile.addChildren(title, code);
                return tile;
            };
            // Use one search field for all LDLib versions and keep filenames out of the grid.
            select(".__resource-toolbar__").forEach(el -> el.setDisplay(false));
            bottomBar.setDisplay(false);
            layout(l -> l.minHeight(0));
        }

        void display(List<Pack> visible) {
            var provider = (BuiltinResourceProvider<Pack>)resourceProvider;
            provider.getContents().clear();
            provider.getResourceInstance().clearCache();
            for (var pack : visible) provider.addResource(pack.root(),pack);
            reloadResourceContainer();
            scrollerView.verticalScroller.setValue(0f);
            if (visible.isEmpty()) scrollerView.addScrollViewChild(label("暂无组合",RAIL));
        }

        @Override protected UIElement createResourceUI(IResourcePath key) {
            var tile = super.createResourceUI(key);
            var pack = resourceProvider.getResource(key);
            var t = pack.main();
            String info = t.name + " · " + t.category + (t.description.isBlank() ? "" : "\n" + t.description);
            tile.layout(l -> l.height(37).marginAll(2).gapAll(0))
                    .style(s -> s.backgroundTexture(fill(0xff343d4c)).tooltips(Component.literal(info)));
            tile.getChildren().getFirst().layout(l -> l.widthPercent(100).height(34).setAspectRatioAuto());
            tile.getChildren().get(1).setDisplay(false);
            tile.addEventListener(UIEvents.MOUSE_DOWN,e -> {
                if (e.button != 1) return;
                var cursor = ui.getLocalMouse(e.x,e.y);
                ui.openMenu(cursor.x,cursor.y,menu(pack));
                e.stopPropagation();
            });
            tile.addEventListener(UIEvents.CLICK,e -> {
                if (e.button == 0 && !e.isCtrlDown() && !e.isShiftDown())
                    ui.attempt(() -> {
                        if (ui.project() == null && !(ui.active instanceof TemplateDrawing))
                            ui.openTemplate(pack.checked(), source.getValue(), false);
                        else ui.place(pack.checked());
                    });
            });
            return tile;
        }
    }

    private static final class Templates extends Resource<Pack> {
        Templates(){ setDefaultUIWidth(86); }
        @Override public String getName(){ return "kuayue_combination"; }
        @Override public IGuiTexture getIcon(){ return com.lowdragmc.lowdraglib2.gui.texture.Icons.RESOURCE; }
        @Override public Tag serializeResource(Pack pack,HolderLookup.Provider lookups){
            return new ByteArrayTag(TemplateLibrary.encode(pack.checked()));
        }
        @Override public Pack deserializeResource(Tag tag,HolderLookup.Provider lookups){
            return TemplateLibrary.decode(((ByteArrayTag)tag).getAsByteArray(), Pack.class).checked();
        }
        @Override protected ResourceInstance<Pack> createResourceInstance(){
            return new ResourceInstance<>(this){
                @Override protected void loadResource(){}
                @Override protected void saveResource(){}
            };
        }
    }
}
