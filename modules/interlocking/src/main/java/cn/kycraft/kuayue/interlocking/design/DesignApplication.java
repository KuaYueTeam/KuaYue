package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.WorkVolume;
import cn.kycraft.kuayue.storage.VolumeFile;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec;

import java.io.IOException;
import java.util.*;

/** Application workflow for one design session, independent of menus and players. */
public final class DesignApplication {
    public enum Operation {
        LIST,
        IMPORT,
        OPEN,
        UPDATE,
        APPLY,
        SAVE,
        PRINT,
        CANCEL,
        STORE_TEMPLATE,
        EXPORT_TEMPLATE,
        DELETE_TEMPLATE,
        LIBRARY,
        DIAGNOSE,
        EXPORT_CBI_SCREEN,
        EXPORT_CBI_PLAN,
        PRINT_BLOCK_CABINET,
        PICK,
        IMPORT_TEMPLATE,
        UNDO_SURVEY,
        REDO_SURVEY,
        EDIT, UNDO, REDO, FOCUS, CHOOSE
    }

    public record Snapshot(
            String name,
            String message,
            List<String> files,
            InterlockingProject project,
            boolean imported,
            boolean error,
            boolean update,
            boolean saved,
            boolean applied,
            boolean cancelled,
            TemplateLibrary.Catalog catalog,
            boolean stored) {}

    public interface Host {
        WorkVolume volume();
        default WorkVolume usb() { return null; }
        default List<String> scans() throws IOException { return List.of(); }
        default void selectScan(String path) throws IOException { throw new IOException("扫描件不可用"); }

        List<SurveyDocument> survey() throws IOException;

        Map<String, CombinationTemplate.Pack> builtin() throws IOException;

        String print(String name, InterlockingProject project) throws IOException;

        default String terminalStatus(UUID id) {
            return "现场未连接";
        }
    }

    private final Host host;
    private final DesignFiles disk;
    private final TemplateLibrary library;
    private Map<String, CombinationTemplate.Pack> standards;

    private Map<String, CombinationTemplate.Pack> standards() throws IOException {
        if (standards == null) standards = host.builtin();
        return standards;
    }

    static String suffix(Operation op) {
        return switch (op) {
            case EXPORT_CBI_PLAN -> CbiPlanCodec.FILE_EXTENSION;
            case EXPORT_CBI_SCREEN -> CbiScreenLayout.FILE_EXT;
            case OPEN, SAVE, IMPORT_TEMPLATE, EXPORT_TEMPLATE, IMPORT, UPDATE -> ".nbt";
            default -> throw new IllegalArgumentException("不是文件操作");
        };
    }

    private Snapshot pick(Operation op) throws IOException {
        var files = new ArrayList<String>();
        var errors = new ArrayList<String>();
        if (op == Operation.IMPORT || op == Operation.UPDATE) {
            for (var s : host.scans()) files.add(new VolumeFile(false, host.volume().id(), s).token());
        } else {
            for (boolean usb : List.of(false, true)) {
                try {
                    var drive = usb ? host.usb() : host.volume();
                    if (drive != null) files.addAll(VolumeFile.index(drive, usb, suffix(op)));
                } catch (IOException | IllegalArgumentException problem) {
                    errors.add((usb ? "U 盘" : "本机盘") + "读取失败 " + problem.getMessage());
                }
            }
        }
        return new Snapshot(state.name, String.join("，", errors), files, null,
                false, false, false, false, false, false, null, false);
    }
    private final DesignEditSession session;
    private record Preview(InterlockingProject before, InterlockingProject candidate) {}
    // No player, menu, inventory or connection may be retained in machine memory.
    static final class State {
        final DesignEditSession session = new DesignEditSession();
        private Map<String, CombinationTemplate.Pack> importedTemplates = Map.of();
        private Preview pending;
        private byte[] choices = new byte[0];
        private String name = "";
        long revision;
        // Opening even the same path starts a new document. Edits, saves and undo do not.
        long document;
        String scanTitle = "";
        long lastPrintTick = Long.MIN_VALUE;
    }
    private final State state;

    private Preview preview(List<SurveyDocument> incoming, byte[] data) throws IOException {
        if (current() == null) throw new IllegalArgumentException("请先打开工程");
        var edits = data.length == 0 ? current().edits.copy() : DesignFiles.decodeEdits(data);
        if (edits.draft != null) throw new IllegalArgumentException("模板不能更新底图");
        var before = new InterlockingProject(current().available, edits);
        var available = new LinkedHashMap<UUID, SurveyDocument>();
        for (var sheet : before.available) available.put(sheet.id(), sheet);
        var seen = new HashMap<UUID, SurveyDocument>();
        for (var sheet : incoming) {
            if (edits.parked.containsKey(sheet.id().toString())) continue;
            // New sheets can be selected later. Unmanaged sheets cannot change the active plan.
            if (available.containsKey(sheet.id()) && !edits.station.managedAreas.contains(sheet.id())) continue;
            var previous = seen.putIfAbsent(sheet.id(), sheet);
            if (previous != null && !previous.equals(sheet))
                throw new IllegalArgumentException("同一图幅有不同扫描件，请只保留一份 " + sheet.name());
            var old = available.get(sheet.id());
            available.put(sheet.id(), old == null ? sheet : sheet.inScanOrderOf(old));
        }
        if (seen.isEmpty()) throw new IllegalArgumentException("扫描件中没有可更新或新增的图幅");
        var candidate = edits.copy();
        if (!edits.instances.isEmpty()) DesignProposal.identifyStandardParts(before, candidate, standards().values());
        return new Preview(before, new InterlockingProject(List.copyOf(available.values()), candidate));
    }

    public DesignApplication(Host host) {
        this(host, new State());
    }

    DesignApplication(Host host, State state) {
        this.state = state;
        this.session = state.session;
        this.host = Objects.requireNonNull(host);
        disk = new DesignFiles(host.volume());
        library = new TemplateLibrary(host.volume());
    }

    static String projectTitle(String name) {
        if (!VolumeFile.selected(name)) return name;
        var leaf = VolumeFile.leaf(VolumeFile.parse(name).path());
        return leaf.substring(0, leaf.length() - 4);
    }

    private String outputTitle() {
        return state.name.isEmpty() ? state.scanTitle : projectTitle(state.name);
    }

    public InterlockingProject current() {
        return session.project();
    }

    InterlockingProject preview() {
        return state.pending == null ? null : state.pending.candidate;
    }

    byte[] choices() {
        return state.pending == null ? new byte[0] : state.choices.clone();
    }

    Snapshot currentView(String message, boolean error, TemplateLibrary.Catalog catalog) {
        return new Snapshot(state.name, message, List.of(), current(), false, error, false, false,
                false, false, catalog, false);
    }

    Snapshot submit(long expected, Operation operation, String target, byte[] data) {
        if (operation != Operation.LIST && expected != state.revision)
            return currentView("电脑上的工程已变化，已同步，请核对后再操作", true, null);
        var result = execute(operation, target, data);
        if (!result.error() && switch (operation) {
            case IMPORT, OPEN, UPDATE, CHOOSE, APPLY, CANCEL, SAVE, EDIT, UNDO, REDO, UNDO_SURVEY,
                    REDO_SURVEY, STORE_TEMPLATE, DELETE_TEMPLATE, IMPORT_TEMPLATE -> true;
            default -> false;
        }) state.revision++;
        if (!result.error() && (operation == Operation.IMPORT || operation == Operation.OPEN)) {
            state.document = state.revision;
            state.scanTitle = operation == Operation.IMPORT && VolumeFile.selected(target)
                    ? projectTitle(target) : "";
        }
        if (operation == Operation.LIST && current() != null)
            return currentView(result.error() ? result.message() : "已接入当前工程", result.error(), result.catalog());
        return result;
    }

    public Snapshot execute(Operation operation, String target, byte[] data) {
        InterlockingProject send = null;
        boolean imported = false,
                update = false,
                saved = false,
                applied = false,
                cancelled = false,
                stored = false;
        TemplateLibrary.Catalog catalog = null;
        try {
            if (state.pending != null && (operation == Operation.UPDATE || operation == Operation.IMPORT || operation == Operation.OPEN))
                throw new IllegalArgumentException("请先完成当前底图预览");
            if (operation == Operation.PICK) return pick(Operation.valueOf(target));
            var file = VolumeFile.selected(target) && operation != Operation.PRINT && operation != Operation.PRINT_BLOCK_CABINET
                    ? VolumeFile.parse(target) : null;
            var drive = file == null ? host.volume() : file.require(file.usb() ? host.usb() : host.volume(), suffix(operation));
            var title = file == null ? target : VolumeFile.leaf(file.path()).substring(0,
                    VolumeFile.leaf(file.path()).length() - suffix(operation).length());
            String message;
            switch (operation) {
                case EDIT -> {
                    if (current() == null || state.pending != null) throw new IllegalArgumentException("请先完成底图操作");
                    var edits = DesignFiles.decodeEdits(data);
                    if (edits.draft != null) throw new IllegalArgumentException("模板不能覆盖站场工程");
                    session.replace(new InterlockingProject(current().available, edits));
                    message = "";
                }
                case UNDO, REDO -> {
                    if (state.pending != null || !(operation == Operation.REDO ? session.redo() : session.undo()))
                        throw new IllegalArgumentException("当前没有可恢复的编辑");
                    send = current();
                    message = operation == Operation.REDO ? "已重做" : "已撤销";
                }
                case LIST -> message = "选择测绘扫描件，或打开已保存工程";
                case IMPORT, UPDATE -> {
                    if (file != null) {
                        if (file.usb() || !host.scans().contains(file.path())) throw new IllegalArgumentException("扫描件已移除");
                        host.selectScan(file.path());
                    }
                    update = operation == Operation.UPDATE;
                    var survey = host.survey();
                    if (update) {
                        state.pending = preview(survey, data);
                        state.choices = new byte[0];
                        send = state.pending.candidate;
                        var retained = send.sheets.stream()
                                .filter(old -> survey.stream().noneMatch(s -> s.id().equals(old.id())))
                                .map(SurveyDocument::name).toList();
                        message = "请核对底图差异" + (retained.isEmpty() ? "" : "，沿用原图 " + String.join("、", retained));
                    } else {
                        send = new InterlockingProject(survey, new InterlockingProject.Edits());
                        session.open(send, true);
                        state.pending = null;
                        state.name = "";
                        imported = true;
                        message = "已导入 " + send.available.size() + " 幅图";
                    }
                }
                case CHOOSE -> {
                    if (state.pending == null) throw new IllegalArgumentException("请重新预览底图");
                    var diff = new StationDiff(state.pending.candidate);
                    diff.readChoices(data);
                    state.choices = diff.choices();
                    message = "";
                }
                case APPLY -> {
                    if (state.pending == null) throw new IllegalArgumentException("请重新预览底图");
                    var candidate = state.pending.candidate;
                    var accepted = new InterlockingProject(candidate.available, candidate.edits.copy());
                    new StationDiff(accepted).applyChoices(data.length == 0 ? state.choices : data);
                    session.sync(state.pending.before);
                    session.replaceSurvey(accepted);
                    state.pending = null;
                    send = accepted;
                    applied = true;
                    message = accepted.edits.instances.isEmpty() && accepted.edits.panels.isEmpty()
                            ? "已应用底图，保存后生效" : "已应用底图，原电路和盘面未改动，请在组合图核对变更";
                }
                case UNDO_SURVEY, REDO_SURVEY -> {
                    boolean forward = operation == Operation.REDO_SURVEY;
                    if (state.pending != null || !session.crossesSurvey(forward))
                        throw new IllegalArgumentException("底图历史不可用，请先完成当前操作");
                    if (data.length != 0) {
                        var edits = DesignFiles.decodeEdits(data);
                        if (edits.draft != null) throw new IllegalArgumentException("模板不能更新底图");
                        session.sync(new InterlockingProject(current().available, edits));
                    }
                    if (forward) session.redo();
                    else session.undo();
                    send = current();
                    message = forward ? "已重做底图更新" : "已撤销底图更新";
                }
                case CANCEL -> {
                    state.pending = null;
                    cancelled = true;
                    message = "已取消更新";
                }
                case OPEN -> {
                    var replacement = file == null ? disk.open(target) : new DesignFiles(drive).openPath(file.path());
                    session.open(replacement, false);
                    state.name = target;
                    state.pending = null;
                    send = replacement;
                    message = "已打开 " + (file == null ? state.name : file.label());
                }
                case DIAGNOSE -> {
                    var id = UUID.fromString(target);
                    if (current() == null
                            || current().available.stream()
                                    .flatMap(s -> s.map().gates.stream())
                                    .noneMatch(
                                            g ->
                                                    g.terminal() != null
                                                            && id.equals(g.terminal().id())))
                        throw new IllegalArgumentException("当前测绘资料中没有该端子");
                    message = host.terminalStatus(id);
                }
                case EXPORT_CBI_SCREEN -> {
                    List<SurveyDocument> sheets;
                    CbiScreenLayout authored = null;
                    Set<String> managed = new LinkedHashSet<>();
                    if (data.length != 0) {
                        if (current() == null || state.pending != null)
                            throw new IllegalArgumentException("请先导入或完成底图更新");
                        var edits = DesignFiles.decodeEdits(data);
                        if (edits.draft != null) throw new IllegalArgumentException("请打开站场工程");
                        var project = new InterlockingProject(current().available, edits);
                        sheets = project.sheets;
                        if (edits.cbiScreens.size() > 1) throw new IllegalArgumentException("请选择一张操表画面");
                        if (!edits.cbiScreens.isEmpty()) authored = edits.cbiScreens.values().iterator().next();
                        for (var id : edits.station.managedAreas) {
                            managed.add(id.toString());
                        }
                    } else {
                        sheets = host.survey();
                    }
                    String screenName = title == null ? "" : title.strip();
                    if (screenName.isEmpty()) {
                        screenName =
                                sheets.isEmpty() ? "CBI画面" : sheets.getFirst().name() + "_CBI";
                    }
                    var layout = authored != null ? authored : CbiScreenLayout.generate(sheets, managed, screenName);
                    if (authored != null && (!managed.containsAll(layout.managedAreas())
                            || layout.controlPorts().stream().anyMatch(port -> !managed.contains(port.area()))
                            || layout.pages().stream().anyMatch(page -> page.diagram() != null
                                    && !managed.contains(page.diagram().area()))))
                        throw new IllegalArgumentException("画面包含未受管图幅");
                    if (file == null) CbiScreenLayout.exportToVolume(drive, screenName, layout);
                    else drive.write(file.path(), CbiScreenCodec.encode(layout));
                    message = "已导出 CBI 画面 " + (file == null ? CbiScreenCodec.path(screenName) : file.label());
                }
                case IMPORT_TEMPLATE -> {
                    if (file == null) throw new IllegalArgumentException("请先选择组合模板");
                    var pack = TemplateLibrary.read(drive, file.path());
                    state.importedTemplates = Map.of(pack.root(), pack);
                    message = "已打开交换模板 " + pack.main().name;
                }
                case LIBRARY -> {
                    library.invalidate();
                    standards = null;
                    message = "组合库已刷新";
                }
                case DELETE_TEMPLATE -> {
                    library.delete(target);
                    message = "已从本机库移除";
                }
                case STORE_TEMPLATE, EXPORT_TEMPLATE -> {
                    var pack = TemplateLibrary.decode(data, CombinationTemplate.Pack.class);
                    boolean exchange = operation == Operation.EXPORT_TEMPLATE;
                    if (exchange && file != null) TemplateLibrary.write(drive, file.path(), pack);
                    else library.save(pack, exchange);
                    stored = !exchange;
                    message =
                            exchange
                                    ? "已导出到 " + (file == null ? pack.root() : file.label())
                                    : "已保存到本机库 · " + pack.main().name;
                }
                case SAVE, PRINT, PRINT_BLOCK_CABINET, EXPORT_CBI_PLAN -> {
                    if (current() == null || state.pending != null)
                        throw new IllegalArgumentException("请先导入或完成底图更新");
                    var edits = DesignFiles.decodeEdits(data);
                    if (edits.draft != null) throw new IllegalArgumentException("模板不能覆盖站场工程");
                    var replacement = new InterlockingProject(current().available, edits);
                    if (operation == Operation.EXPORT_CBI_PLAN) {
                        var plan = cn.kycraft.kuayue.interlocking.cbi.CbiPlan.compile(replacement, title);
                        String path = file == null ? CbiPlanCodec.pathFor(title) : file.path();
                        drive.write(path, CbiPlanCodec.encodeBytes(plan));
                        message = "已导出 CBI 联锁计划（" + plan.table().routes().size() + " 条进路）"
                                + (file == null ? path : file.label());
                    } else if (operation == Operation.PRINT_BLOCK_CABINET) {
                        var cabinet = Station6502.blockCabinet(replacement, host.builtin().values());
                        message = host.print(outputTitle() + " 64D 闭塞柜", cabinet);
                    } else if (operation == Operation.PRINT) message = host.print(outputTitle(), replacement);
                    else {
                        if (file == null) disk.save(target, replacement);
                        else new DesignFiles(drive).savePath(file.path(), replacement);
                        session.sync(replacement);
                        session.modified(false);
                        state.name = target;
                        saved = true;
                        message = "已保存 " + (file == null ? state.name : file.label());
                    }
                }
                default -> throw new IllegalArgumentException("无此工程操作");
            }
            if (switch (operation) {
                case LIST, LIBRARY, IMPORT_TEMPLATE, STORE_TEMPLATE, DELETE_TEMPLATE -> true;
                default -> false;
            }) {
                try {
                    catalog = new TemplateLibrary.Catalog(standards(), library.list(false), state.importedTemplates);
                } catch (IOException | RuntimeException refresh) {
                    if (operation != Operation.STORE_TEMPLATE && operation != Operation.DELETE_TEMPLATE)
                        throw refresh;
                    message += "，组合库刷新失败，请重新加载列表";
                }
            }
            return new Snapshot(
                    state.name,
                    message,
                    List.of(),
                    send,
                    imported,
                    false,
                    update,
                    saved,
                    applied,
                    cancelled,
                    catalog,
                    stored);
        } catch (IOException | RuntimeException failure) {
            return new Snapshot(
                    state.name,
                    (failure instanceof IllegalArgumentException
                            || failure instanceof cn.kycraft.kuayue.storage.VfsWorkVolume.Full)
                            && failure.getMessage() != null
                            ? failure.getMessage()
                            : "工程读写失败，请检查工作盘",
                    List.of(),
                    null,
                    false,
                    true,
                    false,
                    false,
                    false,
                    false,
                    null,
                    false);
        }
    }
}
