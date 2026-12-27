package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation.*;

import cn.kycraft.kuayue.interlocking.design.DesignApplication.Operation;
import cn.kycraft.kuayue.storage.VolumeFile;

import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ScrollerView;

import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Client side of the shared workstation. File dialogs and replies belong to the initiating session. */
final class DesignDisk {
    private final DesignLayout ui;
    private final DesignRequests requests = new DesignRequests();
    private DesignMenu.Frame navigation;
    private Object sentRevision;
    private String sentFocus = "";
    private boolean started;
    String currentFile = "";
    private String scanTitle = "";
    private long document = -1;

    // Existing status messages only. These are local replies, never proof of field installation.
    private Object outputRevision;
    private final LinkedHashMap<Operation, String> outputs = new LinkedHashMap<>();

    List<String> receipts() {
        if (ui.root.current != ui.root.home || ui.update != null
                || outputRevision != ui.session().revision()) return List.of();
        return List.copyOf(outputs.values());
    }

    private void output(Operation op, Runnable transmit) {
        var owner = ui.session();
        var revision = owner.revision();
        outputs.remove(op);
        requests.send(op, owner, transmit, result -> {
            if (owner != ui.root.home.session || owner.revision() != revision || result.message().isBlank()) return;
            if (outputRevision != revision) outputs.clear();
            outputRevision = revision;
            outputs.put(op, result.message());
        });
    }

    DesignDisk(DesignLayout ui) {
        this.ui = ui;
    }

    boolean waiting() { return requests.waiting(); }

    long revision() { return requests.revision(); }

    void pick(Operation op, String title, String initial, Consumer<String> chosen) {
        ui.attempt(() -> {
            if (ui.busy()) throw new IllegalArgumentException("请等待工作盘读取完成");
            if (ui.root.panelSelected()) ui.panel.finish();
            var owner = ui.session();
            if (ui.flow != null) ui.flow.sync();
            requests.send(PICK, owner, () -> DesignMenu.request(ui.player, PICK, op.name(), null), result -> {
                if (owner != ui.session()) return;
                ui.status("");
                var selection = new DesignRequests.Selection(owner, revision());
                Consumer<VolumeFile> accept = file -> ui.attempt(() -> {
                    selection.check(ui.session(), revision());
                    chosen.accept(file.token());
                });
                new DiskPicker(ui, op, title, result.files(), initial, accept).show(ui.root);
            });
            ui.status("正在读取工作盘…");
        });
    }

    void importAtlas() {
        pick(IMPORT,"从扫描件新建",null,s -> ask(IMPORT,s));
    }

    void update() {
        pick(UPDATE,"选择测绘扫描件",null,s -> ask(UPDATE,s));
    }

    void browse() {
        pick(OPEN,"打开工程",null,s -> ask(OPEN,s));
    }

    void printStation() {
        ui.attempt(() -> ask(PRINT, currentFile));
    }

    void printBlockCabinet() {
        ui.attempt(() -> ask(PRINT_BLOCK_CABINET, currentFile));
    }

    void exportCbiPlan() {
        String initial = projectName();
        pick(EXPORT_CBI_PLAN,"导出 CBI 联锁计划",initial,name -> ask(EXPORT_CBI_PLAN,name));
    }

    void exportCbiScreen() {
        if (ui.project == null) {
            pick(IMPORT, "选择画面底图", null, name -> ask(IMPORT, name, this::exportCbiScreen));
            return;
        }
        String initial = projectName();
        if (ui.project.edits.cbiScreens.isEmpty()) {
            pick(EXPORT_CBI_SCREEN, "导出 CBI 操表画面", initial, name -> ask(EXPORT_CBI_SCREEN, name));
            return;
        }
        var dialog = new SelectorDialog("导出哪一张操表画面");
        var rows = new ScrollerView();
        rows.layout(l -> l.widthPercent(100).height(128));
        BiConsumer<String, String> choice = (id, label) -> rows.addScrollViewChild(
                new Button().setText(label, false).setOnClick(e -> {
                    dialog.close();
                    pick(EXPORT_CBI_SCREEN, "导出 CBI 操表画面", initial, name -> {
                        if (ui.flow != null) ui.flow.sync();
                        var edits = ui.project.edits.copy();
                        edits.cbiScreens.keySet().removeIf(k -> !k.equals(id));
                        if (id != null && edits.cbiScreens.isEmpty())
                            throw new IllegalArgumentException("画面已变更，请重新选择");
                        output(EXPORT_CBI_SCREEN,
                                () -> DesignMenu.request(ui.player, EXPORT_CBI_SCREEN, name, edits));
                    });
                }).layout(l -> l.widthPercent(100).height(18).flexShrink(0)));
        choice.accept(null, "按当前测绘图重新生成");
        ui.project.edits.cbiScreens.forEach((id, screen) -> choice.accept(id, screen.title() + " · " + id));
        dialog.addContent(rows);
        dialog.addButton(new Button().setText("取消", false).setOnClick(e -> dialog.close()));
        dialog.show(ui.root);
    }

    String projectName() {
        if (!currentFile.isEmpty()) return DesignApplication.projectTitle(currentFile);
        if (!scanTitle.isBlank()) return scanTitle;
        if (ui.root.home.data() != null) {
            var p = ui.root.home.data();
            var sheets = p.sheets.isEmpty() ? p.available : p.sheets;
            if (!sheets.isEmpty() && !sheets.getFirst().name().isBlank()) return sheets.getFirst().name();
        }
        return "新工程";
    }

    void save(boolean as) {
        save(as, null);
    }

    void save(boolean as, Runnable afterSave) {
        pick(SAVE, as ? "另存工程" : "保存工程", projectName(), name -> ask(SAVE, name, afterSave));
    }

    private String focus() {
        String tab = ui.page != null ? "G" + ui.page.id()
                : ui.root.drawing != null ? "D" + ui.root.drawing.key.id()
                : ui.root.panelSelected() ? "P" : "S";
        return ui.root.modes.active().name() + "\n" + ui.selected + "\n" + tab;
    }

    private void follow(String value) {
        if (ui.project == null || ui.busy() || ui.root.current != ui.root.home || value.isEmpty()) return;
        var parts = value.split("\n", -1);
        if (parts.length != 3) return;
        DesignModes.Mode mode;
        try { mode = DesignModes.Mode.valueOf(parts[0]); }
        catch (IllegalArgumentException invalid) { return; }
        if (ui.root.modes.active() != mode) ui.root.modes.followHome(mode);
        String tab = parts[2];
        if (tab.equals("P") && !ui.root.panelSelected()) ui.root.openPanel();
        else if (tab.equals("S") && (ui.root.panelSelected() || ui.page != null || ui.root.drawing != null))
            ui.root.openDocument(ui.root.home);
        else if (tab.indexOf('/') > 1) {
            var target = InterlockingProject.Page.parse(tab.substring(1));
            if (tab.startsWith("G") && !target.equals(ui.page)
                    && ui.project.objects.containsKey(target.owner()) && ui.project.definition(target) != null)
                ui.openPage(target);
            if (tab.startsWith("D") && (ui.root.drawing == null || !target.equals(ui.root.drawing.key))
                    && ui.root.home.hasDrawing(target)) ui.root.drawing(target.owner(), target.member());
        }
        if (ui.project.objects.containsKey(parts[1]) && !ui.selected.equals(parts[1])) ui.select(parts[1]);
        sentFocus = focus();
    }

    private void share() {
        if (ui.player == null || ui.busy() || ui.trials.occupied() || ui.root.home.session.project() == null) return;
        var view = DesignMenu.VIEW.get(DesignMenu.FOCUS);
        if (view != null && view != navigation) {
            navigation = view;
            if (view.revision() == revision()) follow(view.focus());
        }
        if (sentRevision != ui.root.home.session.revision()) {
            if (ui.root.current == ui.root.home && ui.flow != null) ui.flow.sync();
            var home = ui.root.home.session;
            sentRevision = home.revision();
            ui.attempt(() -> requests.send(EDIT, home,
                    () -> DesignMenu.request(ui.player, EDIT, "", home.project().edits), null));
        } else if (ui.root.current == ui.root.home && !sentFocus.equals(focus())) {
            sentFocus = focus();
            if (sentFocus.length() <= 1024) DesignMenu.send(ui.player, FOCUS, sentFocus, new byte[0]);
        }
    }

    void start() {
        if (started) return;
        started = true;
        ask(LIST, "");
    }

    void tick() {
        if (!ui.trials.occupied()) {
            var delivery = requests.receive(DesignMenu.VIEW.get(DesignMenu.VIEW_ID),
                    DesignMenu.VIEW.get(DesignMenu.MIRROR));
            if (delivery != null) receive(delivery);
        }
        if (DesignMenu.VIEW.failed(DesignMenu.VIEW_ID) && requests.failed(DesignMenu.VIEW.version())) {
            ui.status("接收工程失败");
            ui.panel.error("接收工程失败", "请重新打开工程或重新导入扫描件");
        }
        share();
    }

    private void receive(DesignRequests.Delivery delivery) {
        var frame = delivery.frame();
        var result = frame.result();
        var holder = DesignMenu.holder(ui.player);
        if (holder != null) holder.received(revision());
        ui.library.received(result);
        if (result.project() != null) {
            boolean same = document == frame.document() && ui.root.home.data() != null;
            if (ui.root.current != ui.root.home && (!same || result.update() || frame.preview() != null))
                ui.root.openDocument(ui.root.home);
            if (result.update() && ui.project != null) {
                ui.preview(result.project(), frame.choices());
            } else {
                document = frame.document();
                scanTitle = frame.scanTitle();
                currentFile = result.name();
                if (result.applied()) ui.applyProject(result.project());
                else if (same) ui.refreshProject(result.project(), frame.dirty(), delivery.request() != null
                        && (delivery.request().operation() == UNDO || delivery.request().operation() == REDO));
                else {
                    ui.root.releaseProjectTemplates();
                    ui.openProject(result.project(), frame.dirty());
                }
                sentRevision = ui.root.home.session.revision();
                if (frame.preview() != null) ui.preview(frame.preview(), frame.choices());
                else if (delivery.remote() || !same && !result.imported()) follow(frame.focus());
            }
        }
        if (result.cancelled()) ui.clearPreview();
        var request = delivery.request();
        if (!result.message().isEmpty()) ui.status(result.message());
        if (request != null) ui.attempt(() -> request.complete(result));
        if (result.error()) {
            String title = request == null ? "联锁设计" : switch (request.operation()) {
                case PRINT -> "6502 出图失败";
                case PRINT_BLOCK_CABINET -> "64D 闭塞柜出图失败";
                case EXPORT_CBI_PLAN, EXPORT_CBI_SCREEN, EXPORT_TEMPLATE -> "导出失败";
                case STORE_TEMPLATE, DELETE_TEMPLATE, IMPORT_TEMPLATE -> "模板操作失败";
                case IMPORT, UPDATE, APPLY, CANCEL -> "测绘图处理失败";
                case EDIT, UNDO, REDO, UNDO_SURVEY, REDO_SURVEY -> "修改失败";
                default -> "工程读写失败";
            };
            boolean retryPrint = result.project() == null && request != null && request.owner() == ui.session()
                    && (request.operation() == PRINT || request.operation() == PRINT_BLOCK_CABINET);
            ui.panel.error(title, result.message(), retryPrint ? () -> ask(request.operation(), currentFile) : null);
        }
        ui.dirtyTree = ui.dirtyInspector = true;
    }

    void shareChoices(StationDiff diff) {
        if (ui.update == null || waiting()) return;
        send(CHOOSE, "", diff.choices());
    }

    void applySurvey() {
        if (waiting() || ui.update == null) return;
        send(APPLY, "", new byte[0]);
        ui.status("正在应用底图变更…");
    }

    void cancelSurvey() {
        ask(CANCEL, "");
    }

    void diagnose(UUID id) {
        ui.attempt(() -> ask(DIAGNOSE, id.toString()));
    }

    void send(Operation op, String name, byte[] bytes) {
        requests.send(op, ui.session(), () -> DesignMenu.send(ui.player, op, name, bytes), null);
    }

    void importTemplate(CombinationTemplate.Pack pack) {
        var bytes = TemplateLibrary.encode(pack);
        requests.send(STORE_TEMPLATE, ui.session(),
                () -> DesignMenu.send(ui.player, STORE_TEMPLATE, "", bytes),
                result -> ui.library.stored(pack.root()));
    }

    void saveTemplate(byte[] bytes, Runnable onSaved) {
        if (ui.busy()) throw new IllegalArgumentException("请等待当前操作完成");
        requests.save(STORE_TEMPLATE, ui.session(),
                () -> DesignMenu.send(ui.player, STORE_TEMPLATE, "", bytes), result -> onSaved.run());
    }

    void ask(Operation op, String name) {
        ask(op, name, op == IMPORT ? ui.panel::ask : null);
    }

    private void ask(Operation op, String name, Runnable afterSuccess) {
        if (waiting()) throw new IllegalArgumentException("正在读写工程");
        if ((op == SAVE || op == UPDATE || op == PRINT || op == PRINT_BLOCK_CABINET || op == EXPORT_CBI_PLAN) && ui.project == null)
            throw new IllegalArgumentException("请先导入或打开工程");
        if (ui.update != null && op != APPLY && op != CANCEL)
            throw new IllegalArgumentException("请先核对底图差异");
        var owner = ui.session();
        Runnable transmit = () -> {
            if (owner != ui.session()) throw new IllegalArgumentException("当前文档已变更，请重新选择");
            if (ui.flow != null) ui.flow.sync();
            boolean sendEdits = switch (op) {
                case UPDATE, UNDO_SURVEY, REDO_SURVEY, SAVE, PRINT, PRINT_BLOCK_CABINET,
                        EXPORT_CBI_PLAN, EXPORT_CBI_SCREEN -> ui.project != null;
                default -> false;
            };
            Runnable request = () -> DesignMenu.request(ui.player, op, name, sendEdits ? ui.project.edits : null);
            if (op == SAVE) {
                requests.save(op, owner, request, result -> {
                    currentFile = result.name();
                    sentRevision = owner.revision();
                    if (afterSuccess != null && owner == ui.session()) afterSuccess.run();
                });
            } else if (op == PRINT || op == PRINT_BLOCK_CABINET
                    || op == EXPORT_CBI_PLAN || op == EXPORT_CBI_SCREEN) {
                output(op, request);
            } else {
                requests.send(op, owner, request, result -> {
                    if (result.imported() && afterSuccess != null) afterSuccess.run();
                });
            }
            ui.status("正在读取工作盘…");
        };
        if (ui.modified() && (op == IMPORT || op == OPEN))
            ui.unsaved(projectName(), () -> save(false, transmit), transmit);
        else transmit.run();
    }
}
