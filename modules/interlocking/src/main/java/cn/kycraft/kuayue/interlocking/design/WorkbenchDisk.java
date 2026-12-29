package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;
import cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation;
import cn.kycraft.kuayue.storage.VolumeFile;
import java.util.*;
import java.util.function.Consumer;

/** The computer owns the edit history. A locally edited snapshot is committed on its reply. */
final class WorkbenchDisk {
    final InterlockingWorkbench ui;
    final DesignRequests requests = new DesignRequests();
    final DesignEditSession session = new DesignEditSession();
    TemplateLibrary.Catalog library = TemplateLibrary.Catalog.empty();
    String file = "", scan = "";
    StationDiff review;
    InterlockingProject candidate;
    private boolean started;
    private long document;

    WorkbenchDisk(InterlockingWorkbench ui) { this.ui = ui; }
    boolean busy() { return requests.waiting(); }
    String title() { return file.isBlank() ? (scan.isBlank() ? "未命名" : scan) : DesignApplication.projectTitle(file); }
    private void transmit(Operation op, String target, byte[] bytes, Consumer<DesignApplication.Snapshot> then) {
        requests.send(op, session, () -> DesignMenu.send(ui.player,op,target,bytes),then);
    }
    void send(Operation op) { transmit(op,"",new byte[0],null); }
    void edit(InterlockingProject next, Runnable after) {
        if (review != null) throw new IllegalArgumentException("请先核对测绘变更");
        transmit(EDIT,"",DesignFiles.edits(next.edits),r -> {
            session.replace(next);
            ui.changed(false);
            if (after != null) after.run();
            ui.publishView();
            ui.report("已编辑");
        });
    }
    void pick(Operation op, String caption, String initial, byte[] payload) {
        var guard = new DesignRequests.Selection(session,requests.revision());
        transmit(PICK,op.name(),new byte[0],r ->
                new DiskPicker(ui, op, caption, r.files(), initial, location -> ui.attempt(() -> {
                    guard.check(session, requests.revision());
                    transmit(op,location.token(),payload,null);
                })).show(ui));
    }
    void open(Operation op) {
        Runnable browse = () -> pick(op, op == OPEN ? "打开工程" : "选择测绘扫描件", null,
                op == UPDATE ? DesignFiles.edits(ui.project().edits) : new byte[0]);
        if (op != UPDATE && session.modified()) ui.confirm("替换当前未保存工程？","继续",browse);
        else browse.run();
    }
    void save(boolean choose) {
        byte[] bytes = DesignFiles.edits(ui.project().edits);
        if (choose || !VolumeFile.selected(file)) pick(SAVE,"保存工程",title(),bytes);
        else transmit(SAVE,file,bytes,null);
    }
    void print(boolean block) {
        transmit(block ? PRINT_BLOCK_CABINET : PRINT, title(), DesignFiles.edits(ui.project().edits), null);
    }
    void choice(StationDiff.Change c,boolean retain) {
        if (!c.optional()) return;
        var next = new StationDiff(candidate);
        next.readChoices(review.choices());
        if(retain)next.keep(c);else next.toggle(c);
        transmit(CHOOSE,"",next.choices(),r -> { review = next; ui.refresh(); });
    }
    void store(CombinationTemplate.Pack pack, boolean export) {
        store(pack, export, null);
    }
    void store(CombinationTemplate.Pack pack, boolean export, Runnable saved) {
        var data = TemplateLibrary.encode(pack);
        if (export) pick(EXPORT_TEMPLATE,"导出组合",pack.main().name,data);
        else transmit(STORE_TEMPLATE,"",data,r -> {
            if (r.stored() && saved != null) saved.run();
        });
    }
    void deleteTemplate(String key) { transmit(DELETE_TEMPLATE,key,new byte[0],null); }
    void tick() {
        if (!started && DesignMenu.holder(ui.player)!=null) { send(LIST); started=true; }
        var stream = DesignMenu.VIEW;
        var delivery = requests.receive(stream.get(DesignMenu.VIEW_ID),stream.get(DesignMenu.MIRROR));
        if (stream.failed(DesignMenu.VIEW_ID) && requests.failed(stream.version())) ui.report("工程传输中断，请重新读取");
        if (delivery == null) return;
        var frame = delivery.frame();
        var menu = DesignMenu.holder(ui.player);
        if (menu != null) menu.received(frame.revision());
        var r = frame.result();
        boolean replace = document != frame.document();
        if (r.catalog()!=null) library = r.catalog();
        if (r.project()!=null && !r.update()) {
            document = frame.document();
            session.open(r.project(),frame.dirty());
            file = r.name();
            scan = frame.scanTitle();
            ui.changed(replace);
        }
        if (r.saved()) {
            file = r.name();
            session.modified(false);
        }
        if (r.update() || r.applied() || r.cancelled() || delivery.remote() || r.project()!=null) {
            candidate = r.update() ? r.project() : frame.preview();
            review = candidate == null ? null : new StationDiff(candidate);
            if (review!=null && frame.choices().length>0) review.readChoices(frame.choices());
        }
        if (!r.message().isBlank()) ui.report(r.message());
        if (delivery.request()!=null) delivery.request().complete(r);
        if (r.catalog()!=null&&!r.error()&&delivery.request()!=null)
            ui.assets.received(delivery.request().operation());
        ui.refresh();
    }
}
