package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.storage.WorkVolume;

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
        EXPORT_CBI_PLAN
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
    private final DesignEditSession session = new DesignEditSession();
    private InterlockingProject pending;
    private String name = "";

    public DesignApplication(Host host) {
        this.host = Objects.requireNonNull(host);
        disk = new DesignFiles(host.volume());
        library = new TemplateLibrary(host.volume());
    }

    public InterlockingProject current() {
        return session.project();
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
            String message;
            switch (operation) {
                case LIST -> message = "导入电脑上选中的扫描件，或打开已保存工程";
                case IMPORT, UPDATE -> {
                    var replacement =
                            new InterlockingProject(host.survey(), new InterlockingProject.Edits());
                    update = operation == Operation.UPDATE;
                    if (update) pending = replacement;
                    else {
                        session.open(replacement, true);
                        pending = null;
                        name = "";
                        imported = true;
                    }
                    send = replacement;
                    message = update ? "请核对底图差异" : "已导入 " + replacement.available.size() + " 幅图";
                }
                case APPLY -> {
                    if (pending == null) throw new IllegalArgumentException("请重新预览底图");
                    session.open(pending, true);
                    pending = null;
                    applied = true;
                    message = "已应用底图，保存后生效";
                }
                case CANCEL -> {
                    pending = null;
                    cancelled = true;
                    message = "已取消更新";
                }
                case OPEN -> {
                    var replacement = disk.open(target);
                    session.open(replacement, false);
                    name = target;
                    pending = null;
                    send = replacement;
                    message = "已打开 " + name;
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
                    Set<String> managed = new LinkedHashSet<>();
                    if (data.length != 0) {
                        if (current() == null || pending != null)
                            throw new IllegalArgumentException("请先导入或完成底图更新");
                        var edits = DesignFiles.decodeEdits(data);
                        if (edits.draft != null) throw new IllegalArgumentException("请打开站场工程");
                        var project = new InterlockingProject(current().available, edits);
                        sheets = project.sheets;
                        for (var id : edits.station.managedAreas) {
                            managed.add(id.toString());
                        }
                    } else {
                        sheets = host.survey();
                    }
                    String screenName = target == null ? "" : target.strip();
                    if (screenName.isEmpty()) {
                        screenName =
                                sheets.isEmpty() ? "CBI画面" : sheets.getFirst().name() + "_CBI";
                    }
                    var layout = CbiScreenLayout.generate(sheets, managed, screenName);
                    CbiScreenLayout.exportToVolume(host.volume(), screenName, layout);
                    message = "已导出 CBI 画面 " + CbiScreenCodec.path(screenName);
                }
                case LIBRARY -> message = "组合库已刷新";
                case DELETE_TEMPLATE -> {
                    library.delete(target);
                    message = "已从本机库移除";
                }
                case STORE_TEMPLATE, EXPORT_TEMPLATE -> {
                    var pack = TemplateLibrary.decode(data, CombinationTemplate.Pack.class);
                    boolean exchange = operation == Operation.EXPORT_TEMPLATE;
                    library.save(pack, exchange);
                    stored = !exchange;
                    message =
                            exchange
                                    ? "已导出到组合交换/" + pack.root() + ".nbt"
                                    : "已保存模板 " + pack.main().name;
                }
                case SAVE, PRINT, EXPORT_CBI_PLAN -> {
                    if (current() == null || pending != null)
                        throw new IllegalArgumentException("请先导入或完成底图更新");
                    var edits = DesignFiles.decodeEdits(data);
                    if (edits.draft != null) throw new IllegalArgumentException("模板不能覆盖站场工程");
                    var replacement = new InterlockingProject(current().available, edits);
                    if (operation == Operation.EXPORT_CBI_PLAN) {
                        var plan = cn.kycraft.kuayue.interlocking.cbi.CbiPlan.compile(replacement, target);
                        if (plan.table().routes().isEmpty())
                            throw new IllegalArgumentException("请先在站场页配置进路");
                        message = "已导出 CBI 联锁计划 " +
                                cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec.writeToVolume(
                                        host.volume(), target, plan);
                    } else if (operation == Operation.PRINT) message = host.print(name, replacement);
                    else {
                        disk.save(target, replacement);
                        session.open(replacement, false);
                        name = target;
                        saved = true;
                        message = "已保存 " + name;
                    }
                }
                default -> throw new IllegalArgumentException("无此工程操作");
            }
            if (switch (operation) {
                case LIST, LIBRARY, STORE_TEMPLATE, EXPORT_TEMPLATE, DELETE_TEMPLATE -> true;
                default -> false;
            })
                catalog =
                        new TemplateLibrary.Catalog(
                                host.builtin(), library.list(false), library.list(true));
            return new Snapshot(
                    name,
                    message,
                    disk.list(),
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
                    name,
                    failure instanceof IllegalArgumentException && failure.getMessage() != null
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
