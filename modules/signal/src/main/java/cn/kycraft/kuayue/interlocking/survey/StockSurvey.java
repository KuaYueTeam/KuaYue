package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyToolState.*;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.*;

/** A player's per-file drafts live only for this login. Putting the file away only pauses them. */
@EventBusSubscriber(modid = "kuayue")
final class StockSurvey {
    private static final Map<ServerPlayer, Map<UUID, StockSurvey>> sessions = new WeakHashMap<>();
    private static final Map<ServerPlayer, UUID> visible = new WeakHashMap<>();
    private static long nextDialog;
    final UUID document;
    Tool tool = Tool.VIEW;
    Action action = Action.SELECT;
    SurveyDraft draft;
    final SurveyOperation operation = new SurveyOperation();
    Point target;
    boolean editor, replaceArea;
    String warning = "";
    private int nextUpdate;
    private long expires;

    String message() {
        return message;
    }

    boolean hasAddition() {
        return addition != null;
    }

    SurveyDocument previewSheet(SurveyDocument original) {
        return addition == null ? original : addition.candidate.document;
    }

    SurveyRails addedRails() {
        return addition == null ? null : addition.captured;
    }

    void openEditor(Point at) {
        target = at;
        editor = true;
        dialogId = ++nextDialog;
        version++;
    }

    void closeEditor() {
        editor = false;
        target = null;
        version++;
    }

    Collection<SurveyDraft> drafts() {
        return draft == null ? List.of() : draft.mainline ? operation.rows() : List.of(draft);
    }

    void focus(SurveyDraft selected) {
        draft = selected;
        tool = draft.mainline ? Tool.MAINLINE : Tool.STOCK;
        action =
                (draft.mainline ? operation.ready() : draft.complete())
                        ? Action.FINISH
                        : Action.SELECT;
        report(draft.instruction());
    }

    void undo() {
        if (draft == null) return;
        var prev = operation.undo(draft);
        if (prev != null) focus(prev);
        else report("没有可撤销的选轨步骤");
    }

    void done(String note) {
        draft = null;
        operation.clear();
        addition = null;
        action = Action.SELECT;
        if (tool == Tool.APPEND || editor) tool = Tool.VIEW;
        replaceArea = false;
        target = null;
        report(note);
    }

    void cancel() {
        done("已取消草稿");
    }

    void finishRoutes(ItemStack item) {
        operation.commit(StationSheet.of(item).document).save(item);
        done("正线已保存");
    }

    void update(PaperArchive.Document data) {
        String old = warning;
        try {
            String change = SurveyCapture.refresh(data);
            warning = "";
            if (draft != null) {
                var repair = operation.rebase(draft, data.sheet);
                if (!repair.isEmpty()) {
                    action = Action.SELECT;
                    change = repair;
                }
            }
            if (!change.isEmpty()) {
                report(change);
                if (target != null && data.sheet.map.rail(target) == null) target = null;
            }
        } catch (IllegalArgumentException ex) {
            warning = ex.getMessage();
        }
        if (!old.equals(warning)) version++;
    }

    private record Addition(
            SurveyDocument original, SurveyRails captured, StationSheet candidate) {}

    private Addition addition;

    private boolean editing() {
        return draft != null || addition != null;
    }

    String previewAddition(
            StationSheet sheet, com.simibubi.create.content.trains.graph.TrackGraphLocation loc) {
        var rail = CreateSurveyRails.capture(loc);
        var dim = loc.edge.getFirst().dimension.location().toString();
        if (!sheet.document.dimension.equals(dim)) throw new IllegalArgumentException("请在原图所在维度操作");
        StationSheet candidate;
        if (replaceArea) {
            candidate = new StationSheet(sheet.document);
            candidate.document.map = SurveySignalNumbers.initialise(sheet.map(), rail);
            candidate.document.seed = CreateSurveyRails.point(loc);
            candidate.document.extensions.clear();
            candidate.revalidate(candidate.map(), sheet.map());
        } else
            candidate = SheetMerge.append(sheet.document, rail, CreateSurveyRails.point(loc), dim);
        addition = new Addition(sheet.snapshot(), rail, candidate);
        action = Action.FINISH;
        return (replaceArea ? "替换全部范围 " : "扩展范围 ") + rail.rails.size() + " 段 · 完成或取消";
    }

    private long sent = -1, version, sentVersion = -1;
    private String message = "", dialog = "", value = "";
    private long dialogId;

    StockSurvey(UUID document) {
        this.document = document;
    }

    static StockSurvey get(ServerPlayer player) {
        var item = player.getMainHandItem();
        var id = PaperArchive.id(item);
        if (id == null) {
            var sheet = StationSheet.of(item);
            sheet.id();
            sheet.save(item);
            id = PaperArchive.id(item);
        }
        return sessions.computeIfAbsent(player, p -> new HashMap<>())
                .computeIfAbsent(id, StockSurvey::new);
    }

    static boolean active(ServerPlayer player, ItemStack item) {
        var map = sessions.get(player);
        var s = map == null ? null : map.get(PaperArchive.id(item));
        return s != null && s.editing();
    }

    static void stop(ServerPlayer player) {
        var map = sessions.get(player);
        if (map != null) map.remove(PaperArchive.id(player.getMainHandItem()));
        hide(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            sessions.remove(p);
            visible.remove(p);
        }
    }

    private static void hide(ServerPlayer p) {
        var id = visible.remove(p);
        if (id != null) StockPreviewTransport.send(p, p.inventoryMenu.containerId, id, null);
        var map = sessions.get(p);
        if (map != null && id != null && map.containsKey(id)) {
            var session = map.get(id);
            session.sent = -1;
            if (session.editor) session.closeEditor();
        }
    }

    void refresh() {
        sent = -1;
    }

    void selectTool(int index) {
        if (editing() || !dialog.isEmpty() || index < 0 || index >= Tool.values().length) return;
        tool = Tool.values()[index];
        version++;
    }

    void selectAction(int index, boolean execute, ServerPlayer player) {
        if (!editing() || !dialog.isEmpty() || index < 0 || index >= Action.values().length) return;
        if (!SurveyToolState.actions(tool).contains(Action.values()[index])) return;
        action = Action.values()[index];
        version++;
        if (execute && action != Action.SELECT) action(player);
    }

    void cycle(int step) {
        if (!dialog.isEmpty()) return;
        if (!editing()) {
            var tools = SurveyToolState.tools();
            tool =
                    tools.get(
                            Math.floorMod(
                                    Math.max(0, tools.indexOf(tool)) + Integer.signum(step),
                                    tools.size()));
            message = "";
            replaceArea = false;
        } else {
            var actions = SurveyToolState.actions(tool);
            action =
                    actions.get(
                            Math.floorMod(
                                    actions.indexOf(action) + Integer.signum(step),
                                    actions.size()));
        }
        version++;
    }

    /** Returns true when the current edit action consumed the click, including clicks in air. */
    boolean action(ServerPlayer player) {
        if (!dialog.isEmpty()) return true;
        if (addition != null) {
            if (action == Action.SELECT) return false;
            if (action == Action.FINISH) {
                var item = player.getMainHandItem();
                if (!Objects.equals(addition.original(), StationSheet.of(item).document)) {
                    report("原图已变化，请重新选取测绘范围");
                } else {
                    addition.candidate().save(item);
                    warning = "";
                    report("测绘范围已更新");
                }
            } else report("已取消范围调整");
            done(message);
            return true;
        }
        if (draft == null || action == Action.SELECT) return false;
        switch (action) {
            case UNDO -> {
                undo();
            }
            case CANCEL -> cancel();
            case FINISH -> {
                if (player != null) update(PaperArchive.get(player.getMainHandItem()));
                if (!warning.isEmpty()) {
                    report(warning);
                    return true;
                }
                if (!draft.mainline) {
                    message = draft.complete() ? "两端出站边界完整" : "股道未到两端出站信号机 · 将保存为不完整股道";
                    show("name", draft.name());
                } else {
                    var item = player.getMainHandItem();
                    try {
                        finishRoutes(item);
                    } catch (IllegalArgumentException e) {
                        message = e.getMessage();
                    }
                }
            }
            default -> {}
        }
        version++;
        return true;
    }

    String select(ServerPlayer player, StationSheet sheet, Point point) {
        if (point == null) return report("未测绘");
        if (draft != null) {
            if (!warning.isEmpty()) return report(warning);
            String result = operation.select(draft, point);
            focus(draft);
            return report(result);
        }
        if (tool == Tool.STOCK) {
            focus(SurveyDraft.stock(sheet.document, point));
        } else if (tool == Tool.MAINLINE) {
            openEditor(point);
            return report("请选择线路及本次行别");
        }
        return message;
    }

    String report(String text) {
        message = text;
        expires = 0;
        version++;
        return text;
    }

    void show(String kind, String initial) {
        dialog = kind;
        value = initial;
        dialogId = ++nextDialog;
        version++;
    }

    long dialogToken() {
        return dialogId;
    }

    void answer(ServerPlayer player, String op, String text, long token) {
        if (token != dialogId || dialog.isEmpty()) return;
        if (op.equals("dismiss")) {
            dialog = "";
            action = Action.SELECT;
            version++;
            return;
        }
        var item = player.getMainHandItem();
        try {
            if (!dialog.equals("name") || draft == null || draft.mainline) return;
            update(PaperArchive.get(item));
            if (!warning.isBlank()) throw new IllegalArgumentException(warning);
            draft.commit(StationSheet.of(item).document, text).save(item);
            done("股道已保存");
            dialog = "";
        } catch (IllegalArgumentException e) {
            message = e.getMessage();
            value = text;
            dialogId = ++nextDialog;
        }
        version++;
    }

    static void sync(ServerPlayer player) {
        var item = player.getMainHandItem();
        if (!SurveyPaper.isSheet(item)
                || player.containerMenu != player.inventoryMenu
                || PaperArchive.id(item) == null
                || PaperArchive.get(item) == null) {
            hide(player);
            return;
        }
        var s = get(player);
        var archive = PaperArchive.get(item);
        if (archive == null) return;
        var doc = archive.sheet;
        if (!doc.dimension.isEmpty()
                && !doc.dimension.equals(player.level().dimension().location().toString())) {
            hide(player);
            return;
        }
        if (s.nextUpdate <= player.tickCount || s.sent < 0) {
            s.nextUpdate = player.tickCount + 80;
            if (!s.hasAddition()) s.update(archive);
            doc = archive.sheet;
        }
        if (!s.message.isBlank() && !s.editor && !s.editing() && s.dialog.isEmpty()) {
            if (s.expires == 0) s.expires = player.tickCount + 100;
            else if (s.expires <= player.tickCount) s.report("");
        }
        if (s.sent == archive.revision
                && s.sentVersion == s.version
                && Objects.equals(visible.get(player), s.document)) return;
        if (s.editor) StockPreviewTransport.send(player, s, archive);
        else {
            var geometry = doc;
            if (s.draft != null && s.draft.mainline) {
                geometry = doc.copy();
                geometry.selection.route = s.draft.route.id;
                for (var row : s.drafts()) {
                    var r = row.route.copy();
                    r.adopted = new SurveyDocument.RoutePlan();
                    r.adopted.path = row.path();
                    geometry.routes.removeIf(v -> v.id.equals(r.id));
                    geometry.routes.add(r);
                }
            }
            StockPreviewTransport.send(
                    player,
                    player.inventoryMenu.containerId,
                    s.document,
                    s.addition != null
                            ? StockPreview.addition(
                                    s.addition.candidate().document, s.addition.captured())
                            : StockPreview.of(
                                    geometry,
                                    geometry.selection.line,
                                    s.draft == null || s.draft.mainline ? null : s.draft.stock.id,
                                    s.draft == null ? null : s.draft.path(),
                                    null,
                                    null));
        }
        String title = new StationSheet(doc).name();
        if (s.draft != null && s.draft.mainline) {
            var service = s.draft.route.service;
            title +=
                    " · "
                            + doc.lines.stream()
                                    .filter(l -> l.id().equals(service.line()))
                                    .map(SurveyDocument.Line::name)
                                    .findFirst()
                                    .orElse("")
                            + " · "
                            + service.direction().title
                            + " · "
                            + s.draft.stock.name;
        }
        if (doc.sealed) title += " · 已封装";
        new SurveyToolState(
                        s.document,
                        s.tool,
                        s.action,
                        s.editing(),
                        title,
                        s.warning.isEmpty() || s.replaceArea ? s.message : s.warning,
                        s.dialogId,
                        s.editor ? "editor" : s.dialog,
                        s.value)
                .send(player);
        visible.put(player, s.document);
        s.sent = archive.revision;
        s.sentVersion = s.version;
    }
}
