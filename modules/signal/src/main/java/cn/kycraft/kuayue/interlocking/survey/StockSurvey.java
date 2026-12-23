package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyToolState.*;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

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
    private record Addition(SurveyDocument original, SurveyRails captured, StationSheet candidate) {}
    private Addition addition;

    private boolean editing() { return draft != null || addition != null; }

    String previewAddition(StationSheet sheet, com.simibubi.create.content.trains.graph.TrackGraphLocation loc) {
        var rail = CreateSurveyRails.capture(loc);
        var candidate = SheetMerge.append(sheet.document, rail, CreateSurveyRails.point(loc),
                loc.edge.getFirst().dimension.location().toString());
        addition = new Addition(sheet.snapshot(), rail, candidate);
        action = Action.FINISH;
        return "追加 " + rail.rails.size() + " 段 · 完成或取消";
    }
    private long sent = -1, version, sentVersion = -1;
    private String message = "", dialog = "", value = "";
    private long dialogId;
    private UUID signal;

    StockSurvey(UUID document) { this.document = document; }

    static StockSurvey get(ServerPlayer player) {
        var item = player.getMainHandItem();
        var id = PaperArchive.id(item);
        if (id == null) {
            var sheet = StationSheet.of(item); sheet.id(); sheet.save(item); id = PaperArchive.id(item);
        }
        return sessions.computeIfAbsent(player, p -> new HashMap<>()).computeIfAbsent(id, StockSurvey::new);
    }

    static boolean active(ServerPlayer player, ItemStack item) {
        var map = sessions.get(player); var s = map == null ? null : map.get(PaperArchive.id(item));
        return s != null && s.editing();
    }

    static void stop(ServerPlayer player) {
        var map = sessions.get(player);
        if (map != null) map.remove(PaperArchive.id(player.getMainHandItem()));
        hide(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) { sessions.remove(p); visible.remove(p); }
    }

    private static void hide(ServerPlayer p) {
        var id = visible.remove(p);
        if (id != null) StockPreviewTransport.send(p, p.inventoryMenu.containerId, id, null);
        var map = sessions.get(p);
        if (map != null) map.values().forEach(s -> s.sent = -1);
    }

    void refresh() { sent = -1; }

    void context(ServerPlayer player) {
        if (editing()) { report("先完成或取消当前草稿，才能更换线路和行别"); return; }
        if (!dialog.isEmpty()) return;
        tool = Tool.MAINLINE;
        var sheet = StationSheet.of(player.getMainHandItem()); PaperMenu.resume(player, sheet);
        show("context", sheet.document.selection.line == null ? "" : sheet.document.selection.line + "/" + sheet.document.selection.direction.token);
    }

    void selectTool(int index) {
        if (editing() || !dialog.isEmpty() || index < 0 || index >= Tool.values().length) return;
        tool = Tool.values()[index]; version++;
    }

    void selectAction(int index, boolean execute, ServerPlayer player) {
        if (!editing() || !dialog.isEmpty() || index < 0 || index >= Action.values().length) return;
        if (!SurveyToolState.actions(tool).contains(Action.values()[index])) return;
        action = Action.values()[index]; version++;
        if (execute && action != Action.SELECT) action(player);
    }

    void cycle(int step) {
        if (!dialog.isEmpty()) return;
        if (!editing()) tool = Tool.values()[Math.floorMod(tool.ordinal() + Integer.signum(step), Tool.values().length)];
        else {
            var actions = SurveyToolState.actions(tool);
            action = actions.get(Math.floorMod(actions.indexOf(action) + Integer.signum(step), actions.size()));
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
                    report("原图已变化，请重新追加测绘");
                } else {
                    addition.candidate().save(item);
                    report("已追加测绘");
                }
            } else report("已取消追加测绘");
            addition = null;
            action = Action.SELECT;
            return true;
        }
        if (draft == null || action == Action.SELECT) return false;
        switch (action) {
            case UNDO -> { message = draft.undo() ? "已撤销一步" : "没有可撤销的选轨步骤"; action = Action.SELECT; }
            case CANCEL -> { draft = null; action = Action.SELECT; message = "已取消草稿"; }
            case FINISH -> {
                if (!draft.mainline) {
                    message = draft.complete() ? "两端出站边界完整" : "股道未到两端出站信号机 · 将保存为不完整股道";
                    show("name", draft.name());
                } else {
                    var item = player.getMainHandItem();
                    try { draft.commit(StationSheet.of(item).document, "").save(item); draft = null; action = Action.SELECT; message = "正线已保存"; }
                    catch (IllegalArgumentException e) { message = e.getMessage(); }
                }
            }
            default -> {}
        }
        version++; return true;
    }

    String select(ServerPlayer player, StationSheet sheet, Point point) {
        if (point == null) return report("未测绘");
        if (draft != null) return report(draft.select(point));
        if (tool == Tool.STOCK) {
            draft = SurveyDraft.stock(sheet.document, point); action = Action.SELECT;
            return report(draft.complete() ? "股道两端已到出站边界 · 请选择完成后命名保存" : "股道草稿 · 请选择接线，完成后命名保存");
        }
        if (tool == Tool.MAINLINE) {
            PaperMenu.resume(player, sheet);
            if (sheet.document.selection.line == null || PlayerRoutePreferences.read(player, sheet.document.selection.line) == null) {
                show("context", ""); return report("先选择线路和行别，再点已登记股道");
            }
            draft = SurveyDraft.mainline(sheet.document, point); action = Action.SELECT;
            return report("正线草稿 · 先选起端接线，再选另一端");
        }
        return "";
    }

    String report(String text) { message = text; version++; return text; }
    void show(String kind, String initial) { dialog = kind; value = initial; dialogId = ++nextDialog; version++; }
    long dialogToken() { return dialogId; }

    void signal(UUID id, String number) { signal = id; show("signal", number); }

    void answer(ServerPlayer player, String op, String text, long token) {
        if (token != dialogId || dialog.isEmpty()) return;
        if (op.equals("dismiss")) { dialog = ""; action = Action.SELECT; version++; return; }
        var item = player.getMainHandItem(); var sheet = StationSheet.of(item);
        try {
            switch (dialog) {
                case "name" -> {
                    if (draft == null || draft.mainline) return;
                    draft.commit(sheet.document, text).save(item); draft = null; action = Action.SELECT; message = "股道已保存";
                }
                case "context" -> {
                    if (draft != null) return;
                    var parts = text.split("/", -1);
                    if (parts.length != 2) return;
                    var dir = RouteService.Direction.parse(parts[1]);
                    if (dir == null) return;
                    var id = UUID.fromString(parts[0]);
                    if (sheet.document.lines.stream().noneMatch(l -> l.id().equals(id))) return;
                    sheet.activate(id); sheet.direction(dir); PaperMenu.remember(player, sheet); sheet.save(item);
                    message = "已固定线路和行别，请点已登记股道";
                }
                case "signal" -> {
                    sheet.document.map = SurveySignalNumbers.rename(sheet.map(), signal, text); sheet.save(item); message = "信号编号已保存";
                }
                default -> { return; }
            }
            dialog = "";
        } catch (IllegalArgumentException e) { message = e.getMessage(); value = text; dialogId = ++nextDialog; }
        version++;
    }

    static void sync(ServerPlayer player) {
        var item = player.getMainHandItem();
        if (!SurveyPaper.isSheet(item)
                || player.containerMenu != player.inventoryMenu
                || PaperArchive.id(item) == null
                || !SurveyPaper.available(player, item)) {
            hide(player);
            return;
        }
        var s = get(player); var archive = PaperArchive.get(item);
        if (archive == null) return;
        var doc = archive.sheet;
        if (!doc.dimension.isEmpty() && !doc.dimension.equals(player.level().dimension().location().toString())) { hide(player); return; }
        if (s.sent == archive.revision && s.sentVersion == s.version && Objects.equals(visible.get(player), s.document)) return;
        var geometry = doc;
        if (s.tool == Tool.MAINLINE && s.draft == null) {
            var selected = new StationSheet(doc); PaperMenu.resume(player, selected); geometry = selected.document;
        }
        if (s.draft != null && s.draft.mainline) { geometry = doc.copy(); geometry.selection = s.draft.original.selection.copy(); geometry.selection.route = s.draft.route.id; }
        StockPreviewTransport.send(player, player.inventoryMenu.containerId, s.document,
                s.addition != null ? StockPreview.addition(s.addition.candidate().document, s.addition.captured())
                        : StockPreview.of(geometry, geometry.selection.line, s.draft == null || s.draft.mainline ? null : s.draft.stock.id,
                        s.draft == null ? null : s.draft.path(), null, null));
        String title = new StationSheet(doc).name();
        if (s.tool == Tool.MAINLINE) {
            var selection = s.draft == null ? geometry.selection : s.draft.original.selection;
            title += " · " + doc.lines.stream().filter(l -> l.id().equals(selection.line)).map(SurveyDocument.Line::name).findFirst().orElse("未选线路")
                    + " · " + (selection.line == null || PlayerRoutePreferences.read(player, selection.line) == null ? "未选行别" : selection.direction.title);
        } else if (s.draft != null) title += " · " + (s.draft.name().isBlank() ? "未命名股道" : s.draft.name());
        new SurveyToolState(s.document, s.tool, s.action, s.editing(), title, s.message, s.dialogId, s.dialog, s.value, List.copyOf(doc.lines)).send(player);
        visible.put(player, s.document); s.sent = archive.revision; s.sentVersion = s.version;
    }
}
