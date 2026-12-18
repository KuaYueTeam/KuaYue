package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.content.trains.track.TrackTargetingBehaviour;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;

import java.util.*;
import java.util.function.*;

/** Exercise physical signal posts, raw paper, the route field UI and the atlas calculation. */
public final class IntervalPaperAcceptance extends PaperAcceptance {
    public IntervalPaperAcceptance(
            GameTestHelper test,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal) {
        super(test, rail, signal, "区间验收线");
    }

    private ItemStack station(String name, int start, int z) {
        var result = survey(name, "", start + 10, z);
        route(result, signal.apply(start + "/" + z), signal.apply((start + 20) + "/" + z));
        return result;
    }

    private ItemStack measure(int x, int z) {
        var item = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        click(item, Mode.SURVEY, rail.apply(x, z), false);
        check(StationSheet.of(item).measured(), "已测绘区间 " + x + "/" + z);
        return item;
    }

    ItemStack oldStation, oldInterval, offsetSheet;
    PaperMenu stale;
    SurveyDocument before;

    public void beforeReplacement() {
        oldStation = station("甲", 0, 0);
        oldInterval = measure(25, 0);
        offsetSheet = survey("偏置站", "", 10, 80);
        route(offsetSheet, signal.apply("offsetWest"), signal.apply("offsetEast"));
        var sheet = StationSheet.of(offsetSheet);
        check(!pathOf(sheet.visit(false)).isEmpty(), "12格与2格偏置机柱均可用，东端反装也可采用");
        check(
                PaperArchive.get(offsetSheet).field == null
                        && !SurveyDocumentCodec.encode(sheet.document)
                                .toString()
                                .contains("Device"),
                "档案不保存临时作业目标或径路点的机柱绑定");
        // Signal identities are static LKJ survey data. They must not become the identity
        // of a route waypoint or the source of later interval matching after replacement.
        var physicalSignals = new HashSet<UUID>();
        for (var name : List.of("offsetWest", "offsetEast")) {
            var block = (SmartBlockEntity) test.getLevel().getBlockEntity(signal.apply(name));
            physicalSignals.add(block.getBehaviour(TrackTargetingBehaviour.TYPE).getEdgePoint().id);
        }
        check(
                sheet.map().gates.size() == 2
                        && sheet.map().gates.stream()
                                .allMatch(g -> g.entry() && physicalSignals.contains(g.id()))
                        && sheet.map().gates.stream()
                                .map(SurveyRails.Gate::id)
                                .collect(java.util.stream.Collectors.toSet())
                                .equals(physicalSignals),
                "仅静态信号记录保存对应实测进站信号身份；径路仍按轨位保存");
        click(offsetSheet, Mode.ROUTE, signal.apply("offsetWest"), true);
        var open =
                (com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu) player.containerMenu;
        stale = (PaperMenu) open.uiHolder;
        before = StationSheet.of(offsetSheet).document.copy();
    }

    public void afterReplacement() {
        stale.action(player, "START", "");
        check(before.equals(StationSheet.of(offsetSheet).document), "开窗后机柱改绑不会把旧操作落在新轨位");
        var clientChart = survey("偏置站", "PZ", 10, 80);
        click(clientChart, Mode.ROUTE, signal.apply("offsetWest"), true);
        var chestPos = rail.apply(10, 80).above(3);
        var level = test.getLevel();
        level.setBlockAndUpdate(
                chestPos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        var chest =
                (net.minecraft.world.level.block.entity.ChestBlockEntity)
                        level.getBlockEntity(chestPos);
        chest.setItem(0, clientChart);
        chest.setChanged();
        try {
            java.nio.file.Files.writeString(
                    OUT.resolve("offset-checkpoint.txt"), Long.toString(chestPos.asLong()));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        var replacement = station("乙", 100, 0);
        var net = new PaperNetwork(List.of(oldStation, oldInterval, replacement));
        check(net.links.size() == 1 && net.conflicts.isEmpty(), "原位换机后旧区间图直接拼接新站图");
    }

    public void verify() {
        var a = station("甲", 0, 0);
        var b = station("乙", 100, 0);
        var c = station("丙", 180, 0);
        var ab = measure(25, 0);
        var left = measure(130, 0);
        var right = measure(170, 0);
        var raw = StationSheet.of(ab).document.copy();
        var net = new PaperNetwork(List.of(right, b, ab, c, left, a));
        check(net.conflicts.isEmpty() && net.links.size() == 2, "乱序入册能推导两段");
        var first =
                net.links.stream()
                        .filter(l -> l.from().sheet().name().equals("甲"))
                        .findFirst()
                        .orElseThrow();
        check(
                first.measured()
                        && first.sections().size() == 1
                        && Math.abs(length(pathOf(first.sections().getFirst().route())) - 80)
                                < .001,
                "甲乙自动取80米直股");
        check(
                net.links.stream()
                        .anyMatch(
                                l -> l.to().sheet().name().equals("丙") && l.sections().size() == 2),
                "跨两张区间图计算");
        check(
                StationSheet.of(ab).document.equals(raw)
                        && raw.routes.isEmpty()
                        && raw.lines.isEmpty(),
                "自动结果不写回区间图");
        check(new PaperNetwork(List.of(ab, b)).links.isEmpty(), "缺站图时不生成实测接续");
        check(new PaperNetwork(List.of(b, c, left)).links.isEmpty(), "缺一幅时不跨越缺图");
        var a2 = PaperArchive.copy(a);
        at(a2, Mode.ROUTE, signal.apply("0/0"), "next", "");
        route(a2, signal.apply("0/0"), signal.apply("20/0"));
        var b1 = PaperArchive.copy(b);
        link(a2, signal.apply("20/0"), b1, signal.apply("100/0"));
        var declared = new PaperNetwork(List.of(a2, ab, b1));
        check(
                declared.links.stream()
                        .anyMatch(
                                l ->
                                        l.measured()
                                                && l.from().route().service.pass() == 1
                                                && l.to().route().service.pass() == 0),
                "显式声明甲第二次经过衔接乙第一次，保留实测区间");
        at(a2, Mode.ROUTE, signal.apply("0/0"), "prev", "");
        var manual = PaperArchive.copy(ab);
        register(manual, card);
        var start = signal.apply("20/0");
        var end = signal.apply("100/0");
        route(manual, start, end);
        field(manual, Mark.VIA, "", rail.apply(55, 0));
        click(manual, Mode.ROUTE, end, false);
        var same = new PaperNetwork(List.of(manual, b, a));
        check(
                same.conflicts.isEmpty() && same.links.size() == 1 && same.visits.size() == 3,
                "同股中间补点仍与自动一致");
        var wrong = PaperArchive.copy(ab);
        register(wrong, card);
        at(wrong, Mode.ROUTE, start, "routeChoice", "down");
        field(wrong, Mark.START, "", start);
        field(wrong, Mark.VIA, "", rail.apply(55, 8));
        field(wrong, Mark.END, "", end);
        click(wrong, Mode.ROUTE, end, false);
        var adopted = pathOf(StationSheet.of(wrong).visit(false));
        check(length(adopted) > 80.1, "人工确已采用绕行股");
        var conflict = new PaperNetwork(List.of(a, wrong, b));
        check(
                conflict.conflicts.size() == 1
                        && conflict.conflicts.getFirst().contains("中间径路不符")
                        && conflict.links.isEmpty(),
                "同端不同股报错并停止接续");
        check(pathOf(StationSheet.of(wrong).visit(false)).equals(adopted), "报错保留人工径路");
        check(new PaperNetwork(List.of(a, wrong)).conflicts.isEmpty(), "缺端站不报分歧");
        var duplicateSurvey = measure(27, 0);
        var duplicateConflict = new PaperNetwork(List.of(a, wrong, b, duplicateSurvey));
        check(
                duplicateConflict.links.isEmpty() && duplicateConflict.conflicts.size() == 1,
                "两份独立测绘覆盖相同实轨仍可核对人工绕行");
        var duplicateMatch = new PaperNetwork(List.of(a, manual, b, duplicateSurvey));
        check(
                duplicateMatch.conflicts.isEmpty() && duplicateMatch.links.size() == 1,
                "同一径路的重复测绘只接续一次");
        var reverse = PaperArchive.copy(ab);
        register(reverse, card);
        route(reverse, end, start);
        var reversed = new PaperNetwork(List.of(reverse, b, a));
        check(
                reversed.links.isEmpty()
                        && reversed.conflicts.size() == 1
                        && reversed.conflicts.getFirst().contains("端点或方向"),
                "两端对调报错");
        var d = station("丁", 0, 40);
        var e = station("戊", 100, 40);
        var twin = measure(25, 40);
        var tie = new PaperNetwork(List.of(d, twin, e));
        check(tie.conflicts.isEmpty() && tie.links.isEmpty(), "两条对称等长曲线不任取一条");
        register(twin, card);
        start = signal.apply("20/40");
        end = signal.apply("100/40");
        at(twin, Mode.ROUTE, start, "routeChoice", "down");
        field(twin, Mark.START, "", start);
        field(twin, Mark.VIA, "", rail.apply(55, 48));
        field(twin, Mark.END, "", end);
        click(twin, Mode.ROUTE, end, false);
        var chosen = new PaperNetwork(List.of(d, twin, e));
        check(chosen.conflicts.isEmpty() && chosen.links.size() == 1, "等长时采用人工选股");
        var secondLine = issue("共线铁路");
        for (var station : List.of(a, b)) {
            register(station, secondLine);
            int offset = station == a ? 0 : 100;
            route(station, signal.apply(offset + "/0"), signal.apply((offset + 20) + "/0"));
        }
        var shared = new PaperNetwork(List.of(a, ab, b));
        check(shared.links.size() == 2 && shared.conflicts.isEmpty(), "同一张纯区间图可供两条已登记线路独立推导");
        var annotations = PaperArchive.copy(ab);
        for (var line : List.of(card, secondLine)) {
            register(annotations, line);
            at(annotations, Mode.ROUTE, signal.apply("20/0"), "routeChoice", "down");
            field(
                    annotations,
                    Mark.MILEAGE,
                    line == card ? "K888+999" : "K1+023",
                    rail.apply(55, 0));
        }
        field(annotations, Mark.MILEAGE, "K9+010", rail.apply(55, 8));
        var annotated = new PaperNetwork(List.of(a, annotations, b));
        var savedMarks = StationSheet.of(annotations).document.copy();
        check(annotated.links.size() == 2, "双线可先在自动区间的同一轨位分别标定");
        for (var link : annotated.links) {
            var visit = link.sections().getFirst();
            var marks = PaperMileage.calibration(visit.route(), pathOf(visit.route()));
            long km =
                    visit.route().service.line().equals(LineApproval.data(card).id())
                            ? 888_999_000L
                            : 1_023_000L;
            check(marks.size() == 1 && marks.getFirst().mm() == km, "在线路上下文中仅启用本线正线上标定 " + km);
        }
        check(
                new PaperNetwork(List.of(a, annotations)).links.isEmpty()
                        && new PaperNetwork(List.of(b, annotations, a)).links.size() == 2
                        && savedMarks.equals(StationSheet.of(annotations).document),
                "抽出邻图再入册保留原标定");
        var incoming = PaperArchive.copy(a);
        at(incoming, Mode.SURVEY, rail.apply(10, 0), "station", "丙图\nB2");
        at(a, Mode.SURVEY, rail.apply(10, 0), "station", "甲图\nA1");
        field(incoming, Mark.MILEAGE, "K9+125", rail.apply(10, 0));
        var union = SheetMerge.merge(StationSheet.of(a), StationSheet.of(incoming), true);
        check(
                union.name().equals("甲图")
                        && union.document.routes.stream()
                                .anyMatch(
                                        v ->
                                                PaperMileage.calibration(v, pathOf(v)).stream()
                                                        .anyMatch(m -> m.mm() == 9_125_000L)),
                "不同手填站码的合图保留目标站名，并导入来图本线公里标");
        var isolated = new PaperNetwork(List.of(b, wrong, a));
        check(
                isolated.conflicts.size() == 1
                        && isolated.links.size() == 1
                        && isolated.links
                                .getFirst()
                                .from()
                                .route()
                                .service
                                .line()
                                .equals(LineApproval.data(secondLine).id()),
                "人工分歧只阻断对应线路");
        field(wrong, Mark.MILEAGE, "K5+000", rail.apply(25, 0));
        var saved = StationSheet.of(wrong).visit(false).copy();
        at(wrong, Mode.ROUTE, signal.apply("20/0"), "automatic", "");
        var bare = StationSheet.of(wrong).visit(false);
        check(
                !(bare.adopted != null)
                        && bare.via().isEmpty()
                        && bare.mileage.equals(saved.mileage),
                "恢复自动保留里程标定");
        var repaired = new PaperNetwork(List.of(a, wrong, b));
        check(repaired.conflicts.isEmpty() && repaired.links.size() == 2, "恢复自动后实测接续与另一线路均正常");
        var effective =
                repaired.routes(StationSheet.of(wrong)).stream()
                        .filter(r -> r.id.equals(saved.id))
                        .findFirst()
                        .orElseThrow();
        var mark = effective.mileage.getFirst().point;
        var effectiveVisit =
                repaired.visits.stream()
                        .filter(
                                v ->
                                        v.source().id().equals(StationSheet.of(wrong).id())
                                                && v.route().id.equals(effective.id))
                        .findFirst()
                        .orElseThrow();
        check(
                repaired.mileage(effectiveVisit)
                                .at(SurveyRails.offsets(pathOf(effective), mark).getFirst())
                                .after()
                        == 5_000_000L,
                "位于推导径路上的旧标定继续参与计算");
        System.out.println("INTERVAL INFERENCE PASS " + evidence);
    }
}
