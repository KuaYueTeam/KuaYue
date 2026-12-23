package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.length;

import com.simibubi.create.content.trains.graph.TrackGraphHelper;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.*;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.*;

public final class ExtremePaperAcceptance extends PaperAcceptance {
    ItemStack yard, ring, upper, old;
    List<Leg> adopted;

    public ExtremePaperAcceptance(
            GameTestHelper t,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal) {
        super(t, rail, signal);
    }

    Point pin(int x, int z) {
        var location =
                TrackGraphHelper.getGraphLocationAt(
                        test.getLevel(),
                        rail.apply(x, z),
                        Direction.AxisDirection.POSITIVE,
                        new Vec3(1, 0, 0));
        return CreateSurveyRails.point(Objects.requireNonNull(location));
    }

    ItemStack blankAt(String name, int x, int z) {
        return survey(name, "EX" + z, x, z);
    }

    static List<Leg> path(ItemStack item) {
        return pathOf(StationSheet.of(item).visit(false));
    }

    int designHits(List<Leg> path) {
        int n = 0;
        for (int i = 0; i < 8; i++)
            if (!offsets(path, pin(37 + 44 * i, i % 2 == 0 ? 8 : -8)).isEmpty()) n++;
        return n;
    }

    public void surveyYard() {
        yard = survey("八级三股咽喉", "TH", 12, 0);
        route(yard, signal.apply("west"), signal.apply("east"));
        observed("默认最短径路经过人工指定侧股数", 0, designHits(path(yard)), "10-default");
        image("10-default", List.of(yard));
        for (int i = 0; i < 8; i++) {
            var pos = rail.apply(37 + 44 * i, i % 2 == 0 ? 8 : -8);
            field(yard, Mark.TRACK, "侧" + (i + 1), pos);
            field(yard, Mark.VIA, "侧" + (i + 1), pos);
        }
        click(yard, Mode.ROUTE, signal.apply("east"), false);
        observed("交替纠正八个侧股后命中数", 8, designHits(path(yard)), "11-corrected");
        image("11-corrected", List.of(yard));
        old = PaperArchive.copy(yard);
        adopted = path(yard);
        // A preview exists when construction physically breaks its first mandatory track.
        field(yard, Mark.END, "", signal.apply("east"));
        check(
                (StationSheet.of(yard).visit(false).draft != null
                        && !StationSheet.of(yard).visit(false).draft.preview.isEmpty()),
                "施工前预览已经形成");
        upper = blankAt("高架独立股", 12, 80);
        route(upper, signal.apply("upperWest"), signal.apply("upperEast"));
        observed(
                "相同平面坐标的地面线在高架快照中",
                false,
                StationSheet.of(upper).map().rail(pin(15, 0)) != null,
                "12-stacked");
        field(upper, Mark.MILEAGE, "K3+000", rail.apply(12, 80));
        field(upper, Mark.MILEAGE, "K4+000", rail.apply(79, 80));
        var r = StationSheet.of(upper).visit(false);
        var miles = PaperMileage.local(r);
        double cut = offsets(path(upper), pin(79, 80)).getFirst();
        observed("实轨67米后校准", "K3+067 | K4+000", miles.at(cut).display(), "13-equation");
        observed("断后行进20米", "K4+020", miles.at(cut + 20).display(), "13-equation");
        observed("反查跳过的 K3+500", 0, miles.find(3500000).size(), "13-equation");
        image("13-equation", List.of(upper));
        image("12-stacked", List.of(yard, upper));
        var longChain = PaperArchive.copy(upper);
        field(longChain, Mark.MILEAGE, "K3+050", rail.apply(79, 80));
        observed(
                "长链 K3+060 的实轨位置数",
                2,
                PaperMileage.local(StationSheet.of(longChain).visit(false)).find(3060000).size(),
                "14-repeat");
        image("14-repeat", List.of(longChain));
        field(upper, Mark.CENTRE, "客站中心", rail.apply(45, 80));
        var left = PaperArchive.copy(upper);
        var right = PaperArchive.copy(upper);
        field(left, Mark.CENTRE, "客站中心", rail.apply(48, 80));
        field(right, Mark.CENTRE, "客站中心", rail.apply(51, 80));
        var desk = new PaperMenu(player, PaperMenu.Kind.DESK);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, left);
        desk = new PaperMenu(player, PaperMenu.Kind.DESK);
        desk.slots.setItem(0, right);
        desk.slots.setItem(1, new ItemStack(Items.PAPER));
        desk.action(player, "marks", "");
        var merged = desk.slots.getItem(2);
        check(new PaperNetwork(List.of(merged)).conflicts.isEmpty(), "合图直接采用来图中心");
        var centre = StationSheet.of(left).visit(false).centres.getFirst().copy();
        observed(
                "采用来图中心",
                StationSheet.of(right).visit(false).centres.getFirst().point.at(),
                StationSheet.of(merged).visit(false).centres.getFirst().point.at(),
                "15-merge");
        check(centre.equals(StationSheet.of(left).visit(false).centres.getFirst()), "制图台合图保留原件");
        image("15-merge", List.of(merged));
        ring = blankAt("环状联络线", 21, 96);
        for (int i = 0; i < 3; i++) {
            if (i > 0) at(ring, Mode.ROUTE, signal.apply("ringGate"), "next", "");
            field(ring, Mark.START, "", signal.apply("ringGate"));
            field(ring, Mark.VIA, "", rail.apply(40, 96));
            field(ring, Mark.VIA, "", rail.apply(40, 126));
            field(ring, Mark.END, "", signal.apply("ringGate"));
            click(ring, Mode.ROUTE, signal.apply("ringGate"), false);
            check(!path(ring).isEmpty() && length(path(ring)) > 175, "闭合环线经过 " + (i + 1));
        }
        var m = edit(ring);
        m.slots.setItem(0, issue("环线支线"));
        m.slots.setItem(0, ItemStack.EMPTY);
        at(ring, Mode.ROUTE, signal.apply("ringGate"), "routeChoice", "down");
        field(ring, Mark.START, "", signal.apply("ringGate"));
        field(ring, Mark.VIA, "", rail.apply(40, 96));
        field(ring, Mark.VIA, "", rail.apply(40, 126));
        field(ring, Mark.END, "", signal.apply("ringGate"));
        click(ring, Mode.ROUTE, signal.apply("ringGate"), false);
        check(length(path(ring)) > 175, "第二条线路经过同一圈实轨");
        observed("同一环线图独立经过数", 4, StationSheet.of(ring).document.routes.size(), "17-shared-loop");
        image("17-shared-loop", List.of(ring));
        at(ring, Mode.ROUTE, signal.apply("ringGate"), "next", "");
        field(ring, Mark.START, "", signal.apply("ringGate"));
        field(ring, Mark.TURNBACK, "", rail.apply(50, 96));
        field(ring, Mark.END, "", signal.apply("ringGate"));
        click(ring, Mode.ROUTE, signal.apply("ringGate"), false);
        observed("从进站机至折返点往返30+30米", 60L, Math.round(length(path(ring))), "18-turnback");
        field(ring, Mark.MILEAGE, "K1+000", rail.apply(35, 96));
        var onRing = StationSheet.of(ring);
        observed(
                "折返两次经过同一断面的本线桩号",
                "K1+000",
                onRing.mileageText(onRing.visit(false), pin(35, 96)),
                "18-turnback");
        var crossings = offsets(path(ring), pin(35, 96));
        var scale =
                new PaperNetwork(List.of(ring))
                        .mileage(new PaperNetwork.Visit(onRing, onRing.visit(false)));
        check(
                crossings.size() == 2
                        && crossings.stream().allMatch(d -> "K1+000".equals(scale.at(d).display()))
                        && scale.find(1_030_000L).isEmpty(),
                "正反两次里程查询一致，反查不生成虚构的 K1+030");
        image("18-turnback", List.of(ring));
    }

    public void afterDemolition() {
        var before = StationSheet.of(yard).document.map;
        var drawing = StationSheet.of(yard);
        drawing.adopt();
        drawing.save(yard);
        var route = StationSheet.of(yard).visit(false);
        check(
                !(route.draft != null && !route.draft.preview.isEmpty())
                        && path(yard).equals(adopted),
                "拆轨后在图上采用保存的预览");
        check(before.equals(StationSheet.of(yard).document.map), "纸面采用保留原轨形");
        check(path(old).equals(adopted), "旧版图纸独立");
        image("19-construction", List.of(yard));
        var cutSheet = PaperArchive.copy(upper);
        var originalId = PaperArchive.id(cutSheet);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, cutSheet);
        new PaperMenu(player, PaperMenu.Kind.DESK).action(player, "clear", "");
        click(cutSheet, Mode.SURVEY, rail.apply(12, 80), false);
        check(
                !originalId.equals(PaperArchive.id(cutSheet))
                        && PaperArchive.read(player.serverLevel(), originalId).isPresent(),
                "清空再测取得新档案，旧档案可按 ID 读取");
        try {
            java.nio.file.Files.writeString(
                    OUT.resolve("retained-archive.txt"), originalId.toString());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        observed(
                "新增进站机后开放端重新切界",
                false,
                StationSheet.of(cutSheet).map().rail(pin(90, 80)) != null,
                "16-open-boundary");
        image("16-open-boundary", List.of(cutSheet));
    }

    public void afterUnload() {
        observed("区块卸载后环线图按册可读", 5, new PaperNetwork(List.of(ring)).visits.size(), "20-unloaded");
        image("20-unloaded", List.of(ring));
        writeEvidence("extreme");
    }
}
