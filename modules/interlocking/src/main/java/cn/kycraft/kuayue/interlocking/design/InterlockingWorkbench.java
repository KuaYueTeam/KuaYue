package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;
import cn.kycraft.kuayue.client.ui.ComputerWorkspace;
import cn.kycraft.kuayue.spi.ui.SharedPanel;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import com.lowdragmc.lowdraglib2.editor.ui.*;
import com.lowdragmc.lowdraglib2.editor.ui.menu.MenuTab;
import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import com.lowdragmc.lowdraglib2.gui.util.TreeBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.appliedenergistics.yoga.YogaEdge;
import org.lwjgl.glfw.GLFW;
import java.util.*;
import java.util.function.*;

/** A workstation has one open project and any number of independently docked drawing views. */
final class InterlockingWorkbench extends Editor {
    final Player player;
    private final Runnable shareAfterReply;
    void publishView(){shareAfterReply.run();}
    final WorkbenchDisk disk = new WorkbenchDisk(this);
    final WorkbenchTrial trial = new WorkbenchTrial(this);
    final WorkbenchChangesView changes = new WorkbenchChangesView(this);
    final WorkbenchList tree=new WorkbenchList(this), properties=new WorkbenchList(this), shelf=new WorkbenchList(this);
    private final View objects=new View("对象"), inspector=new View("属性"), resources=new View("资源");
    final CombinationAssets assets;
    private boolean usingAssets;
    private final LinkedHashMap<View,DraftSurface> sheets=new LinkedHashMap<>();
    private final Map<Sheet,DraftSurface> primary=new EnumMap<>(Sheet.class);
    private final Set<Kind> openKinds=EnumSet.of(Kind.SIGNAL,Kind.POINTS);
    private final UIElement options=row(), run=row(), welcome=new UIElement();
    private final TextElement status=label("",TEXT), title=label("",TEXT);
    private String filter="";
    private boolean dirty=true;
    private boolean resetLists;
    DraftSurface active;

    static ModularUI open(Player player) {
        var root=new EditorWindow(() -> new InterlockingWorkbench(player));
        return new ComputerWorkspace(UI.of(root,StylesheetManager.GDP),player,true)
                .shouldCloseOnEsc(false).shouldCloseOnKeyInventory(false);
    }

    private InterlockingWorkbench(Player player){
        this.player=player;
        // Keep the stock LDLib center and bottom containers, with no empty left split.
        centerWindow.getParentWindow().removeSplitWindow(leftWindow);
        leftWindow=centerWindow;
        rootWindow.splitStyle(l -> l.percentage(79));
        bottomWindow.getParentWindow().splitStyle(l -> l.percentage(77));
        var right=rightWindow.splitStyle(l->l.percentage(43)).splitNew(YogaEdge.TOP);
        right.getFirst().setImmortal(true).getLeftTop().addView(objects);
        right.getSecond().setImmortal(true).getLeftTop().addView(inspector);
        bottomWindow.getLeftBottom().addView(resources);
        assets = new CombinationAssets(this);
        bottomWindow.getLeftBottom().addView(assets);
        for(var view:List.of(objects,inspector,resources,assets)) prepare(view);
        reveal(resources);
        objects.addChildren(field("",s->{ filter=s.strip().toLowerCase(Locale.ROOT); refresh(); }).textFieldStyle(
                s->s.placeholder(Component.literal("搜索对象"))),tree.list);
        inspector.addChild(properties.list);
        resources.addChild(shelf.list);
        resources.setDynamicName(()->Component.literal(shelfName()));
        menu("工程",m->{
            m.leaf("新建组合模板",action(this::createTemplate));
            m.leaf("导入组合",action(()->disk.pick(IMPORT_TEMPLATE,"导入组合",null,new byte[0])));
            m.leaf("刷新组合库",action(()->disk.send(LIBRARY)));
            if(active instanceof TemplateDrawing t){
                m.leaf("保存模板",action(()->t.save(false)));
                m.leaf("另存本机副本",action(()->t.save(true)));
                m.leaf("导出模板",action(t::export));
                m.leaf("关闭模板",action(()->closeTemplate(t)));
                return;
            }
            m.leaf("从扫描件新建",action(()->disk.open(IMPORT)));
            m.leaf("打开工程",action(()->disk.open(OPEN)));
            if(project()==null)return;
            m.leaf("保存",action(()->disk.save(false)));
            m.leaf("另存为",action(()->disk.save(true)));
            m.leaf("更新测绘底图",action(()->disk.open(UPDATE)));
        });
        menu("编辑",m->{
            m.leaf("撤销",action(()->history(false)));
            m.leaf("重做",action(()->history(true)));
            m.leaf("删除所选",action(()->active.delete()));
            m.leaf("取消当前操作",action(()->active.cancel()));
        });
        menu("视图",m->{
            for(var type:Sheet.values())m.leaf(type.title,()->show(primary.get(type)));
            if(!(active instanceof TemplateDrawing))m.leaf("新建同图视口",action(this::duplicate));
            m.leaf("全图",()->active.fit=true);
            m.leaf("聚焦选择",()->active.focusSelection());
            for(var v:List.of(objects,inspector,resources,assets))m.leaf(v.getName(),()->reveal(v));
        });
        menu("检查与出图",m->{
            if(active instanceof TemplateDrawing t){
                m.leaf("检查模板", action(()->{t.pack();report("模板检查通过");}));
                return;
            }
            if(project()==null)return;
            m.leaf("检查设计变更",action(()->{
                if(active.sheet==Sheet.STATION) navigate(Sheet.CIRCUIT,active.area,active.selected);
                active.choose(CHANGES);
            }));
            m.leaf("工程检查",action(()->issues(project().check())));
            m.leaf("编译检查",action(()->{new RelayPlan(project());report("编译完成");}));
            m.leaf("打印工程图",action(()->print(false)));
            m.leaf("打印闭塞柜图",action(()->print(true)));
            m.leaf("导出 CBI 计划",action(()->export(EXPORT_CBI_PLAN)));
            m.leaf("导出操表画面",action(()->export(EXPORT_CBI_SCREEN)));
        });
        topPlaceholder.addChild(title.layout(l->l.flex(1).height(13)));
        buttonContainer.addChildAt(run.layout(l->l.height(13)),0);
        addChildAt(options.layout(l->l.paddingHorizontal(3).marginVertical(2)),1);
        addChild(status.layout(l->l.height(15).widthPercent(100)));
        for(var kind: Sheet.values())primary.put(kind,addSheet(kind,false));
        var start=row().layout(l->l.height(20));
        start.addChildren(button("从扫描件新建",()->disk.open(IMPORT)).layout(l->l.width(106)),
                button("打开工程",()->disk.open(OPEN)).layout(l->l.width(90)),
                button("新建组合模板",this::createTemplate).layout(l->l.width(92)));
        welcome.layout(l->l.widthPercent(100).flex(1).gapAll(8)
                .justifyContent(dev.vfyjxf.taffy.style.AlignContent.CENTER)
                .alignItems(dev.vfyjxf.taffy.style.AlignItems.CENTER));
        welcome.addChildren(label("6502    联锁设计台",TEXT),start);
        show(primary.get(Sheet.STATION));
        addEventListener(UIEvents.TICK,e->tick());
        addEventListener(UIEvents.KEY_DOWN,e->{
            if(e.target!=null&&e.target.isTextInput())return;
            Runnable command=switch(e.keyCode){
                case GLFW.GLFW_KEY_ESCAPE -> active::cancel;
                case GLFW.GLFW_KEY_HOME -> ()->active.fit=true;
                case GLFW.GLFW_KEY_DELETE -> active::delete;
                case GLFW.GLFW_KEY_ENTER -> active::enter;
                case GLFW.GLFW_KEY_F -> !testing()&&!e.isCtrlDown()&&active instanceof CircuitDrawing c?c::flip:null;
                case GLFW.GLFW_KEY_S -> e.isCtrlDown()?()->{
                    if(active instanceof TemplateDrawing t)t.save(e.isShiftDown());else disk.save(e.isShiftDown());
                }:null;
                case GLFW.GLFW_KEY_Z -> e.isCtrlDown()?()->history(e.isShiftDown()):null;
                case GLFW.GLFW_KEY_Y -> e.isCtrlDown()?()->history(true):null;
                default -> null;
            };
            if(command!=null&&active.project()!=null){attempt(command);e.stopPropagation();}
        });
        shareAfterReply=SharedPanel.bind(player,this,()->project()!=null&&!(active instanceof TemplateDrawing),()->{
            var state=new CompoundTag();
            active.share(state);
            return state;
        },state->{
            if(active instanceof TemplateDrawing||!state.contains("sheet"))return;
            var type=Sheet.valueOf(state.getString("sheet"));
            if(active.sheet!=type)show(primary.get(type));
            active.accept(state);
        });
    }
    private void prepare(View view){
        view.layout(l->l.paddingAll(1).gapAll(1));
        try { View.class.getMethod("setFloatable",boolean.class).invoke(view,false); }
        catch(NoSuchMethodException ignored) { /* Older LDLib only offers in-game views. */ }
        catch(ReflectiveOperationException ex){throw new IllegalStateException(ex);}
    }
    private DraftSurface addSheet(Sheet kind, boolean copy) {
        DraftSurface surface=switch(kind){
            case STATION -> new TrackDrawing(this);
            case CIRCUIT -> new CircuitDrawing(this);
            case PANEL -> new PanelDrawing(this);
        };
        var v=new View(kind.title+(copy?" · 副视口":""));
        prepare(v);
        v.setCanRemove(copy);
        v.setDynamicName(()->Component.literal(v.getName()+(project()==null || surface.area.isBlank() ? "" :
                "   "+areaName(surface.area))));
        v.addChild(surface);
        sheets.put(v,surface);
        centerWindow.getLeftTop().addView(v);
        return surface;
    }
    String areaName(String id) {
        if(project()==null)return "";
        for(var s:project().available)if(id.equals(s.id().toString()))return s.name();
        return "";
    }
    private void duplicate(){
        var src=active;
        var other=addSheet(src.sheet,true);
        other.sync(true);
        other.sheet(src.area);
        other.restore(src.camera());
        show(other);
    }
    private void reveal(View view){
        var group=view.getViewContainer();
        if(group!=null){group.expand();group.selectView(view);}
    }
    void showAssets(){reveal(assets);}

    void createTemplate(){
        prompt("新建组合模板","",name->{
            var t=new CombinationTemplate();
            t.id="C"+(disk.library.personal().size()+1);
            t.name=CircuitBoard.name(name);
            openTemplate(CombinationTemplate.collect(t.uuid,Map.of(t.uuid,t)),CombinationAssets.Source.PERSONAL,true);
        });
    }

    void openTemplate(CombinationTemplate.Pack pack,CombinationAssets.Source source,boolean fresh){
        if(disk.busy()||disk.review!=null||testing())throw new IllegalArgumentException("请先完成当前操作");
        for(var surface:sheets.values())if(surface instanceof TemplateDrawing tab&&tab.source==source
                &&tab.template().uuid.equals(pack.root())){
            show(tab);
            return;
        }
        var tab=new TemplateDrawing(this,pack,source,fresh);
        var view=new View("模板");
        prepare(view);
        view.setCanRemove(false);
        view.setDynamicName(()->Component.literal(tab.title()));
        view.addChild(tab);
        sheets.put(view,tab);
        centerWindow.getLeftTop().addView(view);
        show(tab);
    }

    void closeTemplate(TemplateDrawing tab){
        Runnable close=()->{
            var view=sheets.entrySet().stream().filter(e->e.getValue()==tab).findFirst().orElseThrow().getKey();
            sheets.remove(view);
            view.getViewContainer().removeView(view);
            show(sheets.values().stream().filter(s->s instanceof TemplateDrawing).reduce((a,b)->b)
                    .orElse(primary.get(Sheet.CIRCUIT)));
        };
        if(tab.session.modified())confirm("放弃「"+tab.template().name+"」的未保存修改？","关闭",close);
        else close.run();
    }

    void removeTemplate(String root){
        editStation(p->DesignOperations.removeTemplate(p,root),null);
    }

    void publishTemplate(CombinationTemplate.Pack pack,Runnable after){
        editStation(p->p.combinations.update(pack,Map.of()),after);
    }

    private void editStation(Consumer<InterlockingProject> operation,Runnable after){
        if(project()==null||disk.review!=null||disk.busy()||testing())throw new IllegalArgumentException("请先打开可编辑的站场工程");
        var next=new InterlockingProject(project().available,project().edits.copy());
        operation.accept(next);
        next.normalize();
        disk.edit(next,after);
    }
    void place(CombinationTemplate.Pack pack){
        writable();
        if(active instanceof TemplateDrawing tab){tab.addRole(pack,0,0);return;}
        var target=active instanceof CircuitDrawing c?c:(CircuitDrawing)primary.get(Sheet.CIRCUIT);
        if(target.inDetail()||target.isPicking())throw new IllegalArgumentException("请先返回组合图");
        show(target);
        target.place(pack);
    }
    private void bottom(boolean browser){
        assets.refreshCatalog();
        if(usingAssets==browser)return;
        usingAssets=browser;
        var group=resources.getViewContainer();
        if(group!=null&&group==assets.getViewContainer())group.selectView(browser?assets:resources);
    }
    void show(DraftSurface target){
        sheets.forEach((v,s)->{if(s==target)reveal(v);});
        activate(target);
    }
    void showPanel(String area,String key,String id) {
        var target=(PanelDrawing)primary.get(Sheet.PANEL);
        show(target);target.choose(SELECT);target.selectDesk(area,key);
        if(!id.isEmpty()){target.pickObject(id);target.focusSelection();}
    }
    void navigate(Sheet kind,String area,String id) {
        var target=primary.get(kind);
        show(target);
        target.choose(SELECT);
        if(!area.isBlank()&&!target.area.equals(area))target.sheet(area);
        target.pickObject(id);
        target.focusSelection();
    }
    void activate(DraftSurface s){
        if(active!=s){
            if(active!=null)active.releasePress();
            if(active instanceof CircuitDrawing c&&c.isPicking())c.cancel();
            active=s;resetLists=true;refresh();
        }
    }
    private void menu(String caption, Consumer<TreeBuilder.Menu> content){
        var tab=new MenuTab(this){
            @Override protected Component getComponent(){return Component.literal(caption);}
            @Override protected TreeBuilder.Menu createDefaultMenu(){
                var items=TreeBuilder.Menu.start();
                content.accept(items);
                return items;
            }
        };
        menuContainer.addChild(tab.createMenuTab());
    }
    InterlockingProject project(){return disk.session.project();}
    Collection<DraftSurface> surfaces(){return sheets.values();}
    boolean testing(){return trial.on;}
    void refresh(){dirty=true;}
    void report(String message){status.setText(Component.literal(Objects.toString(message,"操作未完成")));}
    void attempt(Runnable work){
        try {work.run();}
        catch(IllegalArgumentException|IllegalStateException ex){report(ex.getMessage());}
    }
    Runnable action(Runnable work){return ()->attempt(work);}
    Button button(String title,Runnable action){var b=control(title,false,action(action));
        b.layout(l->l.width(Math.max(44,DraftSurface.fontWidth(title)+16)));
        return b;}
    void option(UIElement row,String title,boolean current,Runnable action){
        row.addChild(control(title,current,action(action)).layout(l->l.width(DraftSurface.fontWidth(title)+13)));
    }
    void edit(Consumer<InterlockingProject> operation){edit(operation,null);}
    void writable(){
        if(active.project()==null || disk.busy() || disk.review!=null)throw new IllegalArgumentException("请等当前工程操作完成");
        if(testing())throw new IllegalArgumentException("请先结束试验");
    }
    void edit(Consumer<InterlockingProject> operation,Runnable after){
        writable();
        if(active instanceof TemplateDrawing t){
            t.session.edit(operation);
            t.sync(false);
            if(after!=null)after.run();
            refresh();
            return;
        }
        var p=new InterlockingProject(project().available,project().edits.copy());
        operation.accept(p);
        p.normalize();
        disk.edit(p,after);
    }
    void changed(boolean replace){
        trial.stop();
        changes.clear();
        sheets.values().stream().filter(s->!(s instanceof TemplateDrawing)).forEach(s->s.sync(replace));
        if(replace)show(primary.get(Sheet.STATION));
        if(active.tool==CHANGES)changes.analyze(active);
        refresh();
    }
    private void history(boolean forward){
        if(active instanceof PanelDrawing p && p.undoStroke(forward))return;
        writable();
        if(active instanceof TemplateDrawing t){
            if(forward?t.session.redo():t.session.undo()){t.sync(false);refresh();}
        }else disk.send(forward?REDO:UNDO);
    }
    private void export(DesignApplication.Operation op){
        disk.pick(op,"导出",disk.title(),DesignFiles.edits(project().edits));
    }
    private void print(boolean block){
        var out=new WorkbenchList(this);
        var d=new SelectorDialog(block?"闭塞柜图":"工程出图");
        d.overlay.layout(l->l.width(256));
        for(var sheet:project().sheets)out.note(sheet.name(),TEXT);
        out.note("组合 "+project().edits.instances.size()+"    控制台 "+project().edits.panels.size(),GOLD);
        d.addContent(out.list.layout(l->l.width(240).height(96).flexGrow(0).flexBasis(96)));
        d.addButton(button("打印",()->{disk.print(block);d.close();}));
        d.addButton(button("取消",d::close));
        d.show(this);
    }
    void prompt(String caption,String initial,Consumer<String> accept){
        var d=new SelectorDialog(caption);
        d.overlay.layout(l->l.width(230));
        var input=new TextField().setText(initial,false);
        d.addContent(input.layout(l->l.width(208).height(18)));
        d.addButton(button("确定",()->{accept.accept(input.getValue().strip());d.close();}));
        d.addButton(button("取消",d::close));
        d.show(this);
    }
    void confirm(String caption,String verb,Runnable accept){
        var d=new SelectorDialog(caption);
        d.addButton(button(verb,()->{accept.run();d.close();}));
        d.addButton(button("取消",d::close));
        d.show(this);
    }
    <T> void choose(String caption,Collection<T> values,Function<T,String> format,Consumer<T> accept){
        var d=new SelectorDialog(caption);
        d.overlay.layout(l->l.width(254));
        var list=new ScrollerView();
        for(T value:values)line(list,button(format.apply(value),()->{d.close();accept.accept(value);}),17);
        d.addContent(list.layout(l->l.width(238).height(154)));
        d.addButton(button("取消",d::close));
        d.show(this);
    }
    private void issues(List<String> problems){
        if(problems.isEmpty())report("工程检查通过");
        else choose("工程检查",problems,Function.identity(),this::report);
    }
    private void tick(){
        attempt(disk::tick);
        trial.tick();
        var view=active;
        for(var entry:List.copyOf(sheets.entrySet())){
            var owner=entry.getKey().getViewContainer();
            if(owner==null){if(!primary.containsValue(entry.getValue()))sheets.remove(entry.getKey());continue;}
            if(owner.isViewSelected(entry.getKey())&&entry.getValue().isDisplayed()
                    && !visible(view))activate(entry.getValue());
        }
        if(!dirty)return;
        dirty=false;
        if(resetLists){tree.list.verticalScroller.setValue(0f);properties.list.verticalScroller.setValue(0f);shelf.list.verticalScroller.setValue(0f);}
        resetLists=false;
        attempt(this::renderTools);
    }
    private boolean visible(DraftSurface drawing){
        for(var entry:sheets.entrySet())if(entry.getValue()==drawing){
            var view=entry.getKey();
            return view.getViewContainer()!=null&&view.getViewContainer().isViewSelected(view);
        }
        return false;
    }
    private String shelfName(){
        if(disk.review!=null)return "底图核对";
        if(testing())return "试验记录";
        if(active==null)return "资源";
        if(active.tool==CHANGES)return "设计变更";
        return switch(active.sheet){case CIRCUIT->"元件与组合";case PANEL->"笔刷";case STATION->active.tool==ROUTE?"进路矩阵":"站场表";};
    }
    // The gate and local contact rows inside a combination need a smaller
    // default. Keep the user's splitter positions separately for both contexts.
    private boolean compactTray;
    private float regularHeight=77, detailHeight=-1;
    private void tray(boolean compact){
        if(compact==compactTray)return;
        var parent=bottomWindow.getParentWindow();
        if(parent==null||parent.getSecond()!=bottomWindow||parent.getSplitView()==null
                ||resources.getViewContainer()!=bottomWindow.getViewContainer())return;
        var split=parent.getSplitView();
        if(compact){
            regularHeight=split.getPercentage();
            float height=split.getSizeHeight();
            float initial=height>0?Math.min(90,100-7200/height):84;
            split.setPercentage(detailHeight>0?detailHeight:Math.max(regularHeight,initial));
        }else{
            detailHeight=split.getPercentage();
            split.setPercentage(regularHeight);
        }
        compactTray=compact;
    }
    private void renderTools(){
        options.clearAllChildren(); run.clearAllChildren(); tree.clear(); properties.clear(); shelf.clear();
        var p=project();
        boolean blank=p==null;
        bottom(!blank&&disk.review==null&&!testing()&&active instanceof CircuitDrawing c&&c.browsingAssets());
        tray(active instanceof CircuitDrawing sheet && sheet.inDetail()
                && (sheet instanceof TemplateDrawing || !blank && disk.review==null && !testing()));
        for(var s:sheets.values())s.setDisplay(!blank||s instanceof TemplateDrawing);
        if(active instanceof TemplateDrawing t){
            welcome.setDisplay(false);
            title.setText(Component.literal("   "+t.title()));
            t.options(options);
            t.catalog(tree,filter);
            t.inspect(properties);
            t.palette(shelf);
            return;
        }
        if(blank){
            var host=active.getParent();
            if(welcome.getParent()!=host)host.addChild(welcome);
            welcome.setDisplay(true);
            return;
        }
        welcome.setDisplay(false);
        title.setText(Component.literal("   "+disk.title()+(disk.session.modified()?" *":"")));
        if(disk.review!=null){review();return;}
        trial.controls(run);
        if(p.sheets.size()>1||active.tool==SCOPE)option(options,areaName(active.area)+" ▾",false,
                ()->choose("图幅",active.tool==SCOPE?p.available:p.sheets,s->s.name(),s->active.sheet(s.id().toString())));
        options.addChild(label(active.tool.title,GOLD).layout(l->l.width(DraftSurface.fontWidth(active.tool.title)+9)));
        if(!testing())active.options(options);
        catalog();
        if(testing()){trial.inspect(properties,active.selected);trial.log(shelf);}
        else if(active.tool==CHANGES)changes.present(active,shelf,properties);
        else {active.inspect(properties);active.palette(shelf);}
    }
    private void review(){
        option(options,"采用底图",false,()->{
            String point=disk.review.changedTurnout();
            if(!point.isEmpty()&&!project().edits.instances.isEmpty())
                confirm(point+" 等道岔资料已变。保留现有电路和盘面，仅采用底图？","仅采用底图",()->disk.send(APPLY));
            else disk.send(APPLY);
        });
        option(options,"取消",false,()->disk.send(CANCEL));
        for(var c:disk.review.changes){
            var a=c.before()==null?"":c.before().display();
            var b=c.after()==null?"":c.after().display();
            var delta=SurveyComparison.compareFields(a,b);
            var label=c.type().title+"  "+c.subject().name()+"  "+c.subject().field()+"  "+delta.before()+" → "+delta.after();
            var row=shelf.bar();
            if(c.optional()){
                boolean accept=disk.review.selected.contains(c.key());
                row.addChild(control("采用",accept,action(()->disk.choice(c,false)))
                        .layout(l->l.width(45)));
                if(c.type()==StationDiff.Type.CONFLICT)
                    row.addChild(control("保留现状",disk.review.keeping(c),action(()->disk.choice(c,true)))
                            .layout(l->l.width(56)));
            }
            if(!c.current().isEmpty())label+="  · "+c.current();
            shelf.cell(row,label,active.selected.equals(c.subject().id()),()->{
                active.pickObject(c.subject().id());active.focusSelection();
            });
        }
        for(var ref:disk.review.impacts(active.selected))properties.note(ref,TEXT);
    }
    private void catalog(){
        var p=project();
        for(var kind:Kind.values()){
            if(kind==Kind.BUS)continue;
            var items=p.objects.values().stream().filter(d->d.kind()==kind&&!p.partWays.containsKey(d.id())
                && (d.area().isEmpty()||active.area.equals(d.area())||d.kind()==Kind.AREA)
                && (filter.isBlank()||p.name(d.id()).toLowerCase(Locale.ROOT).contains(filter))).toList();
            if(items.isEmpty())continue;
            boolean open=!filter.isBlank()||openKinds.contains(kind);
            tree.add((open?"▾ ":"▸ ")+kind.title+"    "+items.size(),()->{
                if(!openKinds.add(kind))openKinds.remove(kind);refresh();
            });
            if(open)for(var d:items)tree.add(p.name(d.id()),active.selected.equals(d.id()),()->{
                if(active instanceof CircuitDrawing c && c.isPicking())c.offer(d.id());
                else if(kind==Kind.AREA)active.sheet(d.id());
                else {active.pickObject(d.id());active.focusSelection();}
            });
        }
    }
    @Override public void close(){
        if(disk.busy())report("正在同步工程");
        else if(sheets.values().stream().anyMatch(s->s instanceof TemplateDrawing t&&t.session.modified()))
            confirm("有未保存的模板，关闭设计台？","关闭",player::closeContainer);
        else if(disk.session.modified())confirm("工程未保存，关闭设计台？","关闭",player::closeContainer);
        else player.closeContainer();
    }
    @Override public Component getTitle(){return Component.literal("6502 联锁设计台");}
    @Override protected Editor createNewEditorInstance(){return new InterlockingWorkbench(player);}
    @Override protected void initEditorSettings(){}
    @Override protected void initMenus(){}
    @Override protected void onPrepareInspectorView(){}
    @Override protected void onPrepareHistoryView(){}
    @Override protected void onPrepareResourceView(){}
}
