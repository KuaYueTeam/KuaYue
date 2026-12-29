package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.WorkbenchWidgets.*;
import static cn.kycraft.kuayue.interlocking.design.DraftTool.*;

import cn.kycraft.kuayue.interlocking.design.CombinationAssets.Source;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import java.util.*;
import java.util.function.*;

/** Local template tabs have independent undo stacks. Only publishing edits the station. */
final class TemplateDrawing extends CircuitDrawing {
    final DesignEditSession session = new DesignEditSession();
    final Source source;
    private Pack stamp;
    private CombinationTemplate baseline;

    TemplateDrawing(InterlockingWorkbench ui, Pack pack, Source source, boolean fresh) {
        super(ui);
        this.source = source;
        baseline = pack.main().copy();
        session.open(CombinationTemplate.edit(pack), fresh);
        selected = SELF;
        rebuild();
    }

    @Override InterlockingProject project() { return session.project(); }
    CombinationTemplate template() { return project().edits.draft; }
    String title() { return template().name + " · " + source + (session.modified() ? " *" : ""); }
    Pack pack() { return CombinationTemplate.export(project()); }
    void export() { ui.disk.store(pack(), true); }

    void save(boolean copy) {
        ui.writable();
        var pack = pack();
        if (copy || source == Source.BUILTIN || source == Source.EXCHANGE) {
            ui.prompt("另存本机副本", pack.main().name + " 副本", name -> {
                var fork = pack.duplicate(CircuitBoard.name(name));
                ui.disk.store(fork, false, () -> ui.openTemplate(fork, Source.PERSONAL, false));
            });
            return;
        }
        Runnable saved = () -> {
            baseline = pack.main().copy();
            session.modified(false);
            ui.refresh();
        };
        if (source == Source.PROJECT) {
            if (ui.project() == null) throw new IllegalArgumentException("请先打开站场工程");
            var current = ui.project().edits.templates.get(pack.root());
            Runnable publish = () -> ui.publishTemplate(pack, saved);
            if (current == null || !sameDefinition(baseline, current))
                ui.confirm("工程中的模板已变化，采用当前草稿？", "采用", publish);
            else publish.run();
        } else {
            var current = ui.disk.library.personal().get(pack.root());
            Runnable write = () -> ui.disk.store(pack, false, saved);
            if (current != null && !sameDefinition(baseline, current.main()))
                ui.confirm("本机库中的模板已变化，采用当前草稿？", "采用", write);
            else write.run();
        }
    }

    @Override void rebuild() {
        if (detail != null && !detail.refresh()) back();
        positions.clear();
        positions.put(SELF, new Pt(101, 54));
        template().roles.forEach((key, role) -> positions.put(key, new Pt(role.x()+79, role.y()+28)));
        if (!positions.containsKey(selected)) selected = SELF;
    }

    @Override void sync(boolean opening) {
        cancel();
        rebuild();
    }

    @Override List<DraftTool> available() {
        return inDetail() ? List.of(SELECT, PLACE, CONNECT) : List.of(SELECT);
    }

    @Override void choose(DraftTool t) {
        if (available().contains(t)) super.choose(t);
    }

    @Override void frame() {
        if (inDetail()) { detail.frame(); return; }
        var extents = new ArrayList<Pt>();
        positions.values().forEach(p -> { extents.add(p.add(-95, -40)); extents.add(p.add(95, 40)); });
        frame(extents, 1.15);
    }

    @Override void focusSelection() {
        var pos = positions.get(selected);
        if (pos != null && !inDetail()) restore(new Camera(pos.x(), pos.y(), 1));
    }

    @Override void paint() {
        if (inDetail()) { detail.paint(); return; }
        var t = template();
        var start = dragStart();
        String moving = start == null ? "" : roleAt(start);
        var root = screen(positions.get(SELF));
        for (var id : t.roles.keySet()) {
            var pt = screen(positions.get(id));
            if (t.searches.contains(id)) dashed(root, pt, BLUE); else line(root, pt, 1, RAIL);
        }
        positions.forEach((key, pos) -> {
            var role = t.roles.get(key);
            if (key.equals(moving)) pos = pos.add(mouse().x()-start.x(), mouse().y()-start.y());
            var pt = screen(pos);
            int w = (int)(79 * scale), h = (int)(28 * scale);
            int x = (int)pt.x(), y = (int)pt.y();
            int border = key.equals(selected) ? GOLD : role == null ? GREEN : RAIL;
            g.fill(x-w, y-h, x+w, y+h, border);
            g.fill(x-w+1, y-h+1, x+w-1, y+h-1, PAPER);
            if (w < 18 || h < 6) return;
            String title = role == null ? t.name : role.name();
            text(pt.add(0,h>16?-7:0), fitText(title, 2*w-8), TEXT);
            if (h > 16) {
                String sub = role == null ? t.id : role.id() + " · " +
                        (t.master.equals(key) ? "宿主" : t.interfaces.containsKey(key) ? "引用接口" : role.kind().title);
                text(pt.add(0, 8), fitText(sub, 2*w-8), BLUE);
            }
        });
    }

    private String roleAt(Pt point) {
        for (var id : new ArrayList<>(positions.keySet()).reversed()) {
            var p = positions.get(id);
            if (Math.abs(p.x()-point.x()) <= 79 && Math.abs(p.y()-point.y()) <= 28) return id;
        }
        return "";
    }

    @Override void pickObject(String id) {
        if (isPicking()) offer(id);
        else {
            if (detail != null && !detail.owner.equals(id)) back();
            selected = positions.containsKey(id) ? id : SELF;
            ui.refresh();
        }
    }

    @Override void click(Pt at, boolean twice) {
        if (inDetail()) { detail.click(at, twice); return; }
        var id = roleAt(at);
        if (isPicking()) { offer(id); return; }
        pickObject(id);
        if (twice) enter();
    }

    @Override boolean dragging(Pt at) {
        if (inDetail()) return detail.draggable(at);
        return !isPicking() && template().roles.containsKey(roleAt(at));
    }

    @Override void drag(Pt from, Pt to) {
        if (inDetail()) { detail.drag(from, to); return; }
        var key = roleAt(from);
        ui.edit(p -> {
            var roles = p.edits.draft.roles;
            var r = roles.get(key);
            roles.put(key, r.position(Math.max(0,(int)Math.round(r.x()+to.x()-from.x())),
                    Math.max(94,(int)Math.round(r.y()+to.y()-from.y()))));
        });
    }

    @Override void enter() {
        if (inDetail()) return;
        var role = template().roles.get(selected);
        if (role == null) return;
        if (!role.template().isEmpty())
            ui.openTemplate(collect(role.template(), project().edits.templates), source, false);
        else follow(selected, "output");
    }

    @Override void delete() {
        if (inDetail()) { detail.delete(); return; }
        String key = selected;
        if (template().roles.containsKey(key))
            ui.edit(p -> DesignOperations.removeTemplateRole(p, key), () -> pickObject(SELF));
    }

    @Override void place(Pack pack) { stamp = pack; }
    @Override void add(Pt at) { addRole(stamp, (int)at.x()-79, (int)at.y()-28); }
    @Override boolean browsingAssets() { return false; }

    void addRole(Pack pack, int x, int y) {
        ui.writable();
        if (inDetail() || isPicking()) throw new IllegalArgumentException("请先返回模板图");
        if (pack != null) {
            if (pack.templates().containsKey(template().uuid)) throw new IllegalArgumentException("模板循环嵌套");
            role(Kind.COMBINATION, pack, x, y);
        } else ui.choose("添加角色", Arrays.stream(Kind.values()).filter(k -> k != Kind.COMBINATION && k != Kind.BUS)
                .toList(), k -> k.title, kind -> role(kind, null, x, y));
    }

    private void role(Kind kind, Pack pack, int x, int y) {
        var slot = LogicPlacement.roleSlot(template(), x, y);
        String[] created = new String[1];
        ui.prompt("角色 ID", "R" + (template().roles.size()+1), id -> ui.edit(p -> {
            var t = p.edits.draft;
            if (pack != null) {
                pack.templates().forEach((key, child) -> {
                    var old = p.edits.templates.putIfAbsent(key, child.copy());
                    if (old != null && !sameDefinition(old, child)) throw new IllegalArgumentException("子模板定义不同，请先更新");
                });
            }
            created[0] = t.addRole(new Role(id, pack == null ? id : pack.main().name, kind,
                    pack == null ? "" : pack.root(), slot.x(), slot.y()));
        }, () -> { pickObject(created[0]); fit = true; }));
    }

    void signature(CombinationTemplate sample) {
        var slot = LogicPlacement.roleSlot(template(), 0, 0);
        String[] created = new String[1];
        ui.prompt("引用角色 ID", sample == null ? "peer" : sample.id, id -> ui.edit(p ->
                created[0] = p.edits.draft.addInterface(new Role(id, sample == null ? id : sample.name,
                        Kind.COMBINATION, "", slot.x(), slot.y()),
                        sample == null ? new CombinationInterface() : CombinationInterface.sample(sample)),
                () -> { pickObject(created[0]); fit = true; }));
    }

    @Override void options(UIElement row) {
        if (isPicking() || inDetail()) { super.options(row); return; }
        ui.option(row, source == Source.PROJECT ? "更新工程库" :
                source == Source.PERSONAL ? "保存模板" : "另存本机副本", false, () -> save(false));
        if (source == Source.PROJECT || source == Source.PERSONAL)
            ui.option(row, "另存副本", false, () -> save(true));
        ui.option(row, "导出", false, this::export);
        ui.option(row, "＋ 角色", false, () -> addRole(null, 0, 0));
        ui.option(row, "＋ 引用接口", false, () -> signature(null));
        ui.option(row, "资产库", false, ui::showAssets);
        ui.option(row, "关闭模板", false, () -> ui.closeTemplate(this));
    }

    void catalog(WorkbenchList out, String query) {
        positions.keySet().forEach(id -> {
            String title = project().identifier(id) + "  " + project().name(id);
            if (!title.toLowerCase(Locale.ROOT).contains(query)) return;
            out.add(title, selected.equals(id), () -> { pickObject(id); focusSelection(); });
        });
    }

    @Override void palette(WorkbenchList out) {
        if (inDetail()) { detail.palette(out); return; }
        if (isPicking()) { out.note("在模板图上选取接点所属角色", BLUE); return; }
        String id = selected;
        if (SELF.equals(id)) {
            members(out, id);
            out.add("＋ 数字输入", () -> ui.prompt("输入 ID", "", name ->
                    ui.edit(p -> p.combinations.input(SELF, name, name, false, false))));
        }
        for (var m : project().fields(id)) {
            if (!SELF.equals(id) && !m.device()) continue;
            var page = new Page(id, m.key());
            var row = out.bar();
            out.cell(row, m.name(), false, () -> follow(id, m.key()));
            if (m.device()) {
                if (project().edits.graphs.containsKey(page.id())) out.cell(row, "解除接管", false,
                        () -> ui.edit(p -> p.edits.graphs.remove(page.id())));
            } else out.cell(row, "属性", false, () -> member(page));
        }
        project().combinations.pins(id).forEach((key, port) -> {
            var row = out.bar();
            out.cell(row, "■ " + port.name(), false, () -> follow(id, key));
            if (SELF.equals(id)) out.cell(row, "属性", false, () -> input(new Page(id, key), port));
        });
        if (SELF.equals(id)) board(out);
    }

    @Override void components(WorkbenchList out, String id) {
        if (SELF.equals(id)) super.components(out, id);
    }

    private void member(Page page) {
        var m = project().definition(page);
        var operations = new ArrayList<>(List.of("修改 ID","修改名称",m.hidden() ? "公开" : "隐藏","删除"));
        if (m.state()) operations.add("继电器类型");
        ui.choose(m.name(), operations, s -> s, s -> {
            switch (s) {
                case "修改 ID" -> ui.prompt(s, m.id(), v -> ui.edit(p -> p.change(page,v,m.name(),m.hidden())));
                case "修改名称" -> ui.prompt(s,m.name(), v -> ui.edit(p -> p.change(page,m.id(),v,m.hidden())));
                case "删除" -> ui.edit(p -> {
                    checkUnused(p,page);
                    p.delete(page);
                });
                case "继电器类型" -> ui.choose(s, List.of(RelayKind.values()), Enum::name,
                        kind -> ui.edit(p -> p.edits.definitions.put(page.id(),
                                new InterlockingProject.Member(m.key(),m.id(),m.name(),m.type(),m.hidden(),kind))));
                default -> ui.edit(p -> CircuitAttributes.publish(p, page, m.hidden()));
            }
        });
    }

    private static void checkUnused(InterlockingProject p, Page page) {
        var refs = p.references(page.owner(), page.member());
        if (!refs.isEmpty()) throw new IllegalArgumentException("仍被引用 " + refs.getFirst().title());
    }

    private void input(Page page, DigitalPort port) {
        var ops = List.of("修改 ID", "修改名称", port.all() ? "逻辑与" : "逻辑或", port.initial() ? "默认接通" : "默认断开",
                port.hidden() ? "隐藏" : "公开", port.attribute() ? "属性输入" : "普通输入",
                port.exported() ? "已引出" : "未引出", "删除");
        ui.choose(port.name(),ops,s -> s,s -> {
            int k = ops.indexOf(s);
            if (k == 7) {
                ui.edit(p -> {
                    checkUnused(p,page);
                    p.edits.inputs.remove(page.id());
                    p.edits.graphs.remove(page.id());
                });
                return;
            }
            Consumer<String> change = v -> ui.edit(p -> p.combinations.changeInput(page,
                    new DigitalPort(k == 0 ? v : port.id(), k == 1 ? v : port.name(),
                            port.all() ^ (k == 2), port.initial() ^ (k == 3), port.hidden() ^ (k == 4),
                            port.attribute() ^ (k == 5), port.exported() ^ (k == 6))));
            if (k < 2) ui.prompt(s, k == 0 ? port.id() : port.name(), change);
            else change.accept("");
        });
    }

    private void board(WorkbenchList out) {
        var row = out.bar();
        out.cell(row, "＋ 端子", false, () -> ui.prompt("端子名称","",v ->
                ui.edit(p -> p.edits.draft.board.terminal(v,false))));
        out.cell(row, "＋ 电路", false, () -> ui.prompt("电路名称","",name ->
                ui.prompt("线号（空白为独立电路）", "", fields -> ui.edit(p ->
                        p.edits.draft.board.add(name, fields.isBlank() ? List.of() : CircuitBoard.fields(fields))))));
        var board = template().board;
        board.terminals.forEach((key,t) -> {
            var line = out.bar();
            out.cell(line,t.name(),false,()->ui.prompt("端子名",t.name(),v ->
                    ui.edit(p -> p.edits.draft.board.terminal(key,v,t.right()))));
            out.cell(line,t.right()?"右侧":"左侧",false,()->ui.edit(p ->
                    p.edits.draft.board.terminal(key,t.name(),!t.right())));
            out.cell(line,"删除",false,()->ui.edit(p -> p.edits.draft.board.removeTerminal(key)));
        });
        board.circuits.forEach((name,c) -> {
            var line = out.bar();
            out.cell(line,name + "  " + String.join(" ",c.fields),false,()->open(SELF,"",name));
            out.cell(line,"删除",false,()->ui.confirm("移除电路「"+name+"」？","移除",()->
                    ui.edit(p -> p.edits.draft.board.circuits.remove(name))));
        });
    }

    private void property(WorkbenchList out, String title, String value, BiConsumer<CombinationTemplate,String> edit) {
        out.add(title + "  " + value, () -> ui.prompt(title, value, text ->
                ui.edit(p -> edit.accept(p.edits.draft,text))));
    }

    private void toggle(WorkbenchList out, String title, boolean enabled, Consumer<CombinationTemplate> edit) {
        out.add(title, enabled, () -> ui.edit(p -> edit.accept(p.edits.draft)));
    }

    private static void change(Set<String> keys, String id) {
        if (!keys.remove(id)) keys.add(id);
    }

    private void chooseLamps(String key) {
        var choices = new LinkedHashMap<String,List<String>>();
        var station = ui.project();
        if (station != null) station.plan.signals.keySet().forEach(id -> {
            var lamps = station.lamps(id);
            if (!lamps.isEmpty())
                choices.put(station.name(id) + " · " + String.join(" ", lamps), lamps);
        });
        for (var preset : SignalConfiguration.Preset.values())
            for (var sample : preset.templates) {
                var lamps = ObjectSchema.lamps(sample.layout());
                choices.putIfAbsent(sample.title() + " · " + String.join(" ",lamps),lamps);
            }
        ui.choose("灯位样本", choices.keySet(), s -> s, s ->
                ui.edit(p -> p.edits.draft.samples.put(key, choices.get(s))));
    }

    private void reference(RoleUsage.Use use) {
        if (use.page().startsWith("%")) open(SELF, "", use.page().substring(1));
        else {
            var page = Page.parse(use.page());
            follow(page.owner(), page.member());
        }
        if (inDetail()) detail.selectNode(use.node());
    }

    @Override void inspect(WorkbenchList out) {
        if (inDetail()) { detail.inspect(out); return; }
        var t = template();
        var key = selected;
        var r = t.roles.get(key);
        if (r == null) {
            property(out,"模板 ID",t.id,(a,v)->a.id=v);
            property(out,"模板名称",t.name,(a,v)->a.name=v);
            property(out,"分类",t.category,(a,v)->a.category=v);
            property(out,"说明",t.description,(a,v)->a.description=v);
            return;
        }
        out.heading(r.kind().title);
        var usage = RoleUsage.inspect(t, project().edits.graphs, key);
        if (!usage.references.isEmpty())
            out.add("查看引用  (" + usage.references.size() + ")", () -> ui.choose("角色引用",
                    usage.references, u -> u.action() + "  " + u.field() + " · " +
                            (u.page().startsWith("%") ? u.page().substring(1) :
                                    CircuitAttributes.title(project(), Page.parse(u.page()))), this::reference));
        property(out,"角色 ID",r.id(),(a,v)->{
            if (v.isBlank() || a.roles.entrySet().stream()
                    .anyMatch(e -> !e.getKey().equals(key) && e.getValue().id().equals(v)))
                throw new IllegalArgumentException("角色 ID 无效或重复");
            a.roles.put(key,new Role(v,r.name(),r.kind(),r.template(),r.x(),r.y()));
        });
        property(out,"名称",r.name(),(a,v)->a.roles.put(key,
                new Role(r.id(),v,r.kind(),r.template(),r.x(),r.y())));
        if (t.interfaces.containsKey(key)) {
            var spec = t.interfaces.get(key);
            property(out,"组合代号", spec.purpose, (a,v)->a.interfaces.get(key).purpose=v);
            toggle(out,"上级组合",key.equals(t.parentRole),a->a.parentRole=key.equals(a.parentRole)?"":key);
            for (var type : CombinationInterface.Type.values()) {
                String title = type == CombinationInterface.Type.INPUT ? "输入" : "公开状态";
                out.add("＋ "+title, () -> ui.prompt(title+" ID","",name ->
                        ui.edit(p -> p.edits.draft.interfaces.get(key).require(name,type))));
            }
            spec.required.forEach((id,type) -> {
                var row=out.bar();
                out.cell(row,id,!spec.sampled.contains(id),()->ui.edit(p ->
                        change(p.edits.draft.interfaces.get(key).sampled,id)));
                if(type==CombinationInterface.Type.SIGNAL)
                    out.cell(row,"记忆",spec.memory.contains(id),()->ui.edit(p ->
                            change(p.edits.draft.interfaces.get(key).memory,id)));
                out.cell(row,"移除",false,()->ui.edit(p -> {
                    checkUnused(p,new Page(key,CombinationInterface.local(id,type)));
                    var next=p.edits.draft.interfaces.get(key);
                    next.required.remove(id);next.memory.remove(id);next.sampled.remove(id);
                }));
            });
        } else {
            if (!t.searches.contains(key))
                toggle(out,"宿主",t.master.equals(key),a->a.master=key.equals(a.master)?"":key);
            if (!t.master.equals(key)) {
                toggle(out,"搜索引用",t.searches.contains(key),a->{
                    change(a.searches,key);
                    if (!a.searches.contains(key)) a.opposite.remove(key);
                });
                if (t.searches.contains(key))
                    toggle(out,"对侧",t.opposite.contains(key),a->change(a.opposite,key));
            }
            if (r.kind() == Kind.SIGNAL) {
                var lamps = t.samples.get(key);
                out.add("灯位样本  " + (lamps == null ? "按接点推断" : String.join(" ", lamps)),
                        () -> chooseLamps(key));
                if(t.samples.containsKey(key)) out.add("按接点推断灯位",()->ui.edit(p->p.edits.draft.samples.remove(key)));
            }
            if (!r.template().isEmpty()) out.add("打开子模板", this::enter);
        }
        out.add("移除角色",this::delete);
    }
}
