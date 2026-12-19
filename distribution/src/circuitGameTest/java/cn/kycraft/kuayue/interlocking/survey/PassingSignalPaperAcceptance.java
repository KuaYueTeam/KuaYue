package cn.kycraft.kuayue.interlocking.survey;


import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Reuses real survey paper input and archive persistence before the offline LKJ import. */
public final class PassingSignalPaperAcceptance extends PaperAcceptance {
    private ItemStack sheet;
    private UUID forwardId, reverseId, exitId;

    public PassingSignalPaperAcceptance(
            GameTestHelper test,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal) {
        super(test, rail, signal, "通过信号测绘验收线");
    }

    public void capture(UUID forward, UUID reverse, UUID coJoint, UUID soloJoint, UUID exit) {
        exitId = exit;
        forwardId = forward;
        reverseId = reverse;
        sheet = survey("通过信号验收站", "PS", 20, 0);
        // Exercise the current visual tool flow: stock -> name -> mainline context -> ends ->
        // Finish.
        click(sheet, StationSheet.Mode.TRACK, rail.apply(50, 0), false);
        var tools = StockSurvey.get(player);
        tools.selectAction(SurveyToolState.Action.FINISH.ordinal(), true, player);
        tools.answer(player, "answer", "Ⅰ股", tools.dialogToken());
        check(StationSheet.of(sheet).document.stocks.size() == 1, "当前工具完成股道登记");
        tools.context(player);
        tools.answer(
                player,
                "answer",
                StationSheet.of(sheet).document.selection.line + "/down",
                tools.dialogToken());
        click(sheet, StationSheet.Mode.ROUTE, rail.apply(50, 0), false);
        click(sheet, StationSheet.Mode.ROUTE, rail.apply(10, 0), false);
        click(sheet, StationSheet.Mode.ROUTE, rail.apply(90, 0), false);
        tools.selectAction(SurveyToolState.Action.FINISH.ordinal(), true, player);
        check(!StationSheet.pathOf(StationSheet.of(sheet).visit(false)).isEmpty(), "当前工具保存完整正线");
        var saved = PaperArchive.read(test.getLevel(), PaperArchive.id(sheet)).orElseThrow();
        check(
                saved.map().gates.stream()
                                .filter(g -> g.kind() == SurveyRails.SignalKind.BLOCK)
                                .count()
                        == 2,
                "真实测绘捕获两个通过信号，未作为进站边界截断线路");
        var a =
                saved.map().gates.stream()
                        .filter(g -> forwardId.equals(g.id()))
                        .findFirst()
                        .orElseThrow();
        var b =
                saved.map().gates.stream()
                        .filter(g -> reverseId.equals(g.id()))
                        .findFirst()
                        .orElseThrow();
        check(a.number().equals("T401") && b.number().equals("T602"), "测绘保存地面通过信号原编号和UUID");
        check(a.forward() != b.forward(), "测绘保存两种实际绑定朝向");
        check(
                saved.map().insulators.stream()
                        .map(SurveyRails.Insulator::id)
                        .collect(java.util.stream.Collectors.toSet())
                        .equals(java.util.Set.of(coJoint, soloJoint)),
                "同位绝缘与独立绝缘均保留，进站边界以外的绝缘不采集");
        check(
                saved.map().insulators.stream()
                        .filter(j -> j.id().equals(coJoint))
                        .findFirst()
                        .orElseThrow()
                        .point()
                        .equals(a.point()),
                "同一 TEP 断面的信号机和绝缘节在图上完全对齐");
        check(
                a.configuration().columns().size() == 2
                        && a.configuration().columns().getFirst().codes().equals("L H2 U"),
                "真实灯柱配置从方块同步到 TEP，再进入测绘快照");
    }

    public void importSaved() {
        var saved = PaperArchive.read(test.getLevel(), PaperArchive.id(sheet)).orElseThrow();
        // Exercise the exact persisted survey codec as well as the server archive boundary.
        var restored = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(saved));
        check(restored.map().insulators.size() == 2, "删除地面绝缘不改变已经保存的图纸");
        check(
                restored.map().gates.stream()
                                .filter(g -> g.id().equals(forwardId))
                                .findFirst()
                                .orElseThrow()
                                .configuration()
                                .columns()
                                .size()
                        == 2,
                "修改地面灯柱不改写已经保存的灯位图");
        var combined =
                restored.map().gates.stream()
                        .filter(g -> exitId.equals(g.id()))
                        .findFirst()
                        .orElseThrow();
        check(
                combined.kind() == SurveyRails.SignalKind.EXIT
                        && combined.configuration()
                                .equals(SignalConfiguration.Preset.EXIT_SHUNT.configuration()),
                "出站兼调车仍属出站，改回普通出站后存档图纸保留月白灯");
        var project =
                cn.kycraft.kuayue.driving.survey.SurveyImportGameTestAccess.extract(
                        LkjData.Project.empty("通过信号快照提取"),
                        List.of(restored),
                        restored.routes().stream()
                                .map(SurveyDocument.Route::id)
                                .collect(java.util.stream.Collectors.toSet()));
        check(project.routes().size() == 1, "明确采用的实测径路离线提取（不是完整交路导入验收）");
        var route = project.routes().getFirst();
        check(
                route.signals().stream()
                                .filter(
                                        s ->
                                                s.id().equals(exitId)
                                                        && s.kind() == LkjData.SignalKind.EXIT)
                                .count()
                        == 1,
                "出站兼调车在 LKJ 径路中保留为一架出站信号机");
        var a =
                route.signals().stream()
                        .filter(s -> s.id().equals(forwardId))
                        .findFirst()
                        .orElseThrow();
        var b =
                route.signals().stream()
                        .filter(s -> s.id().equals(reverseId))
                        .findFirst()
                        .orElseThrow();
        check(
                a.kind() == LkjData.SignalKind.BLOCK && b.kind() == LkjData.SignalKind.BLOCK,
                "原生通过信号导入为BLOCK");
        check(a.number().equals("T401") && b.number().equals("T602"), "保存后改号或拆除地面信号不会改变导入快照");
        check(
                a.direction() == LkjData.Direction.FORWARD
                        && b.direction() == LkjData.Direction.REVERSE,
                "实际相反朝向相对人工采用径路保持正反向");
        check(Math.abs(a.at() - 35) < .001 && Math.abs(b.at() - 55) < .001, "通过信号保持实际轨道位置而非机柱偏置位置");
        check(
                route.signals().stream().filter(s -> s.kind() == LkjData.SignalKind.BLOCK).count()
                        == 2,
                "导入无重复通过信号");
        System.out.println(
                "LKJ PASSING SIGNAL SURVEY PASS: actual blocks -> TEP -> paper actions ->"
                        + " archive/codec -> offline import; T401 +35m forward, T602 +55m reverse");
    }
}
