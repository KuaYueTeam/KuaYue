package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.Mark;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyToolState.Tool;

import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/**
 * Commands from a held drawing. Never accept geometry, inventory contents or completed routes from
 * a client.
 */
final class SurveyEditorActions {
    static void handle(ServerPlayer player, StockSurvey session, String input, long revision) {
        var stack = player.getMainHandItem();
        var data = PaperArchive.get(stack);
        if (input.equals("close")) {
            session.closeEditor();
            return;
        }
        if (data == null || !session.editor) return;
        try {
            if (input.equals("refresh")) {
                long oldRevision = data.revision;
                session.update(data);
                if (oldRevision == data.revision && session.warning.isEmpty())
                    session.report("已核对现场 · 底图无变化");
                else session.refresh();
                return;
            }
            if (data.sheet.sealed) throw new IllegalArgumentException("图纸已封装，请在制图台创建修订稿");
            if (input.equals("cancel")) {
                session.cancel();
                return;
            }
            if (!session.hasAddition() && (input.equals("apply") || input.startsWith("name\t")))
                session.update(data);
            if (revision != data.revision) {
                session.refresh();
                throw new IllegalArgumentException("图纸已更新，请重新确认");
            }
            var sheet = new StationSheet(data.sheet);
            var doc = sheet.document;
            String[] a = input.split("\t", -1);
            if (session.draft != null
                    && !Set.of(
                                    "select", "row", "focus", "undo", "start", "end", "reverse",
                                    "apply", "name")
                            .contains(a[0])) throw new IllegalArgumentException("请先确认或取消本次绘制");
            if (a[0].equals("apply") && session.hasAddition()) {
                session.selectAction(SurveyToolState.Action.FINISH.ordinal(), true, player);
                return;
            }
            if (session.hasAddition()) throw new IllegalArgumentException("请先确认或取消范围调整");
            String result;
            switch (a[0]) {
                case "station" -> {
                    if (a[1].length() > 60) throw new IllegalArgumentException("请输入站名");
                    sheet.station(a[1], a[2].strip());
                    result = "已登记 " + sheet.name();
                }
                case "line" -> {
                    int slot = Integer.parseInt(a[1]);
                    if (slot < 0
                            || slot >= 36
                            || !sheet.register(player.getInventory().getItem(slot)))
                        throw new IllegalArgumentException("请携带已核准的正式线路卡");
                    result = "线路已登记，线路卡保留在背包";
                }
                case "signal" -> {
                    doc.map = SurveySignalNumbers.rename(sheet.map(), UUID.fromString(a[1]), a[2]);
                    result = "图纸编号已更新";
                }
                case "range", "replace" -> {
                    session.closeEditor();
                    session.replaceArea = a[0].equals("replace");
                    session.selectTool(Tool.APPEND.ordinal());
                    session.report("请到现场右键钢轨预览范围");
                    return;
                }
                case "stock" -> {
                    session.tool = Tool.STOCK;
                    session.select(player, sheet, point(sheet, a));
                    return;
                }
                case "remove" -> result = sheet.removeTrack(point(sheet, a), "");
                case "batch" -> {
                    var assignments =
                            new EnumMap<RouteService.Direction, UUID>(RouteService.Direction.class);
                    for (int i = 3; i < a.length; i += 2) {
                        var dir = RouteService.Direction.parse(a[i]);
                        if (assignments.put(dir, UUID.fromString(a[i + 1])) != null)
                            throw new IllegalArgumentException("行别重复");
                    }
                    session.focus(
                            session.operation.beginLine(
                                    sheet,
                                    UUID.fromString(a[1]),
                                    Integer.parseInt(a[2]),
                                    assignments));
                    return;
                }
                case "row" -> {
                    var service = service(sheet, a, 3);
                    sheet.restoreChoice(service);
                    doc.selection.route = null;
                    var row = session.operation.begin(sheet, point(sheet, a), session.draft);
                    session.focus(row);
                    return;
                }
                case "focus" -> {
                    if (session.draft == null) return;
                    var id = UUID.fromString(a[1]);
                    session.drafts().stream()
                            .filter(r -> r.identity().equals(id))
                            .findFirst()
                            .ifPresent(session::focus);
                    return;
                }
                case "start", "end", "reverse" -> {
                    if (session.draft == null || !session.draft.mainline) return;
                    session.operation.change(session.draft, a[0]);
                    session.focus(session.draft);
                    return;
                }
                case "select" -> {
                    if (session.draft != null) session.select(player, sheet, point(sheet, a));
                    return;
                }
                case "undo" -> {
                    session.undo();
                    return;
                }
                case "apply" -> {
                    if (!session.warning.isBlank())
                        throw new IllegalArgumentException(session.warning);
                    if (session.draft == null || !session.draft.mainline) return;
                    session.finishRoutes(stack);
                    return;
                }
                case "name" -> {
                    if (!session.warning.isBlank())
                        throw new IllegalArgumentException(session.warning);
                    if (session.draft == null || session.draft.mainline) return;
                    session.draft.commit(doc, a[1]).save(stack);
                    session.done("股道已保存");
                    return;
                }
                case "mark" -> {
                    var pt = point(sheet, a);
                    var id = UUID.fromString(a[3]);
                    var route =
                            doc.routes.stream()
                                    .filter(r -> r.id.equals(id))
                                    .findFirst()
                                    .orElseThrow(() -> new IllegalArgumentException("请重新选择正线"));
                    sheet.restoreChoice(route.service);
                    doc.selection.route = route.id;
                    var mark = Mark.valueOf(a[4]);
                    if (!Set.of(Mark.CENTRE, Mark.MILEAGE, Mark.BASE, Mark.PAIR).contains(mark))
                        return;
                    result = sheet.annotate(mark, pt, a[5], sheet.map().tangent(pt), false);
                }
                case "interval" -> {
                    if (sheet.isStation()) throw new IllegalArgumentException("请选择线路及其股道");
                    var pt = point(sheet, a);
                    sheet.restoreChoice(service(sheet, a, 3));
                    sheet.selectVisitAt(pt);
                    String op = a[6];
                    if (op.equals("adopt")) result = sheet.adopt();
                    else if (op.equals("removeVia")) result = sheet.removeVia(pt);
                    else if (op.equals("reset")) result = sheet.cancelPreview();
                    else if (op.equals("automatic")) result = sheet.restoreAutomatic();
                    else {
                        var mark = Mark.valueOf(op);
                        if (!Set.of(Mark.START, Mark.END, Mark.VIA, Mark.TURNBACK, Mark.MILEAGE)
                                .contains(mark)) return;
                        result =
                                sheet.annotate(
                                        mark,
                                        pt,
                                        a[7],
                                        sheet.map().tangent(pt),
                                        sheet.map().boundaryAt(pt));
                    }
                }
                case "rebind" -> {
                    var p = point(sheet, a);
                    result =
                            sheet.annotate(
                                    Mark.REBIND,
                                    p,
                                    a[3],
                                    sheet.map().tangent(p),
                                    sheet.map().boundaryAt(p));
                }
                default -> {
                    return;
                }
            }
            sheet.save(stack);
            session.report(result);
        } catch (IllegalArgumentException | IndexOutOfBoundsException ex) {
            session.report(Objects.requireNonNullElse(ex.getMessage(), "请重新选择目标"));
        }
    }

    private static Point point(StationSheet sheet, String[] a) {
        return new SurveyTarget(Integer.parseInt(a[1]), Double.parseDouble(a[2]))
                .resolve(sheet.map());
    }

    private static RouteService service(StationSheet sheet, String[] a, int offset) {
        var line = UUID.fromString(a[offset]);
        if (sheet.document.lines.stream().noneMatch(l -> l.id().equals(line)))
            throw new IllegalArgumentException("请先登记线路");
        int pass = Integer.parseInt(a[offset + 2]);
        if (pass < 0 || pass >= Integer.MAX_VALUE) throw new IllegalArgumentException("请检查经过次数");
        return new RouteService(line, RouteService.Direction.parse(a[offset + 1]), pass);
    }
}
