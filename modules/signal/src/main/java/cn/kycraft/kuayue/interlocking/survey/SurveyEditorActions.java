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
            if (!session.hasAddition() && (input.equals("apply") || input.startsWith("name\t") || input.startsWith("mainline\t")))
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
                case "mainline" -> {
                    var service = service(sheet, a, 3);
                    var end = new SurveyTarget(Integer.parseInt(a[6]), Double.parseDouble(a[7])).resolve(sheet.map());
                    var preview = SurveyLinePreview.replay(sheet, point(sheet, a), a[9], end);
                    var replace = a[8].isBlank() ? null : UUID.fromString(a[8]);
                    preview.adopt(service, replace);
                    result = "已采用正线";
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
                case "centre" -> {
                    var pt = point(sheet, a);
                    result = sheet.annotate(Mark.CENTRE, pt, a[3], sheet.map().tangent(pt), false);
                }
                case "centres" -> {
                    int added = sheet.markCentres(point(sheet, a), Double.parseDouble(a[3]), a[4]);
                    if (added == 0) {
                        session.report("所选位置已有站中心");
                        return;
                    }
                    result = "已标记 " + added + " 处站中心";
                }
                case "removeCentre" -> {
                    var id = UUID.fromString(a[1]);
                    var centre = doc.centres.stream().filter(c -> c.id.equals(id)).findFirst().orElseThrow();
                    var used = !centre.pending && doc.routes.stream().anyMatch(r ->
                            PaperNetwork.matches(centre, r.startPoint()) || PaperNetwork.matches(centre, r.endPoint()));
                    if (used) throw new IllegalArgumentException("请先调整以此站中心为端点的正线");
                    doc.centres.remove(centre);
                    result = "已删除站中心";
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
                    if (!Set.of(Mark.MILEAGE, Mark.BASE, Mark.PAIR).contains(mark))
                        return;
                    result = sheet.annotate(mark, pt, a[5], sheet.map().tangent(pt), false);
                }
                case "interval" -> {
                    if (sheet.isStation()) throw new IllegalArgumentException("请选择线路及其股道");
                    var pt = point(sheet, a);
                    sheet.restoreChoice(service(sheet, a, 3));
                    sheet.selectVisitAt(pt);
                    if (!a[6].equals("MILEAGE")) throw new IllegalArgumentException("区间由进站信号机自动推导");
                    result = sheet.annotate(Mark.MILEAGE, pt, a[7], sheet.map().tangent(pt), false);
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
        return new RouteService(line, switch (a[offset + 1]) {
            case "single" -> true;
            case "double" -> false;
            default -> throw new IllegalArgumentException("请选择单线或复线");
        }, pass);
    }
}
