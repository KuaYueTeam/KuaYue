package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.simibubi.create.content.trains.graph.TrackGraphHelper;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.*;

public final class DatuopuPaperAcceptance extends PaperAcceptance {
    public DatuopuPaperAcceptance(
            GameTestHelper test,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal) {
        super(test, rail, signal, "京广演示线");
    }

    private boolean passes(List<Leg> path, int x, int z) {
        var loc =
                TrackGraphHelper.getGraphLocationAt(
                        test.getLevel(),
                        rail.apply(x, z),
                        Direction.AxisDirection.POSITIVE,
                        new Vec3(1, 0, 0));
        return !offsets(path, CreateSurveyRails.point(Objects.requireNonNull(loc))).isEmpty();
    }

    private void endpoints(ItemStack sheet, BlockPos start, BlockPos end) {
        field(sheet, Mark.START, "", start);
        field(sheet, Mark.END, "", end);
        click(sheet, Mode.ROUTE, end, false);
        check(!pathOf(StationSheet.of(sheet).visit(false)).isEmpty(), "采用径路");
    }

    public void verify() {
        var sheet = survey("大托铺 · 信号测试副本", "", 1296, 0);
        for (int lane : List.of(-8, 0, 8, 16)) {
            String name = "测试股" + lane;
            field(sheet, Mark.TRACK, name, rail.apply(1296, lane));
            var stock =
                    StationSheet.of(sheet).document.stocks.stream()
                            .filter(t -> name.equals(t.name))
                            .findFirst()
                            .orElseThrow();
            var path = pathOf(stock);
            check(
                    passes(path, 1260, lane)
                            && passes(path, 1320, lane)
                            && !passes(path, 1259, lane)
                            && !passes(path, 1321, lane),
                    "实测两端出站机之间的完整股道 " + lane);
        }
        var from = signal.apply("N8");
        var to = signal.apply("S8");
        at(sheet, Mode.ROUTE, from, "routeChoice", "down");
        // Exercise both on-track right-click and the explicit endpoint field.
        click(sheet, Mode.ROUTE, signal.apply("n-8"), false);
        field(sheet, Mark.START, "", rail.apply(1296, -8));
        var rejected = StationSheet.of(sheet).visit(false);
        check(
                rejected == null || rejected.draft == null || rejected.draft.start == null,
                "出站机和普通钢轨不能设置正线起点");
        click(sheet, Mode.ROUTE, from, false);
        field(sheet, Mark.END, "", signal.apply("s-8"));
        var draft = StationSheet.of(sheet).visit(false);
        check(
                !(draft.draft.end != null)
                        && !(draft.draft != null && !draft.draft.preview.isEmpty()),
                "出站机不能设置正线终点");
        endpoints(sheet, from, to);
        var wrong = pathOf(StationSheet.of(sheet).visit(false));
        check(passes(wrong, 1296, 8) && !passes(wrong, 1296, 0), "错误径路实际经过相邻正线");
        image("01-wrong", "大托铺配线 · 错选相邻正线", List.of(sheet));
        endpoints(sheet, signal.apply("N0"), signal.apply("S0"));
        var correct = pathOf(StationSheet.of(sheet).visit(false));
        check(passes(correct, 1296, 0) && !passes(correct, 1296, -8), "同图更正为京广贯通股道");
        image("02-correct", "大托铺配线 · 演示信号 · 更正正线", List.of(sheet));
    }
}
