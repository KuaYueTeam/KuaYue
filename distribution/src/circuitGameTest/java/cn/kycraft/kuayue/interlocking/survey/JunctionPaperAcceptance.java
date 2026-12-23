package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.length;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.simibubi.create.content.trains.graph.TrackGraphHelper;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.function.*;

public final class JunctionPaperAcceptance extends PaperAcceptance {
    private final ItemStack direct;
    private ItemStack b, construction;
    private static final String INITIAL = "25-two-lines",
            CORRECTED = "26-b-correction",
            LINK = "27-yard-connection",
            STOCK = "28-stock-turnout",
            CUT = "29-stock-cut";

    public JunctionPaperAcceptance(
            GameTestHelper t,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal) {
        super(t, rail, signal, "经乙线");
        direct = issue("甲丙直达线");
    }

    private Point point(int x, int z) {
        return CreateSurveyRails.point(
                Objects.requireNonNull(
                        TrackGraphHelper.getGraphLocationAt(
                                test.getLevel(),
                                rail.apply(x, z),
                                Direction.AxisDirection.POSITIVE,
                                new Vec3(1, 0, 0))));
    }

    private boolean passes(List<Leg> path, int x, int z) {
        return !offsets(path, point(x, z)).isEmpty();
    }

    private List<Leg> stock(ItemStack s, String name) {
        return pathOf(
                StationSheet.of(s).document.stocks.stream()
                        .filter(t -> name.equals(t.name))
                        .findFirst()
                        .orElseThrow());
    }

    private ItemStack station(String name, int c) {
        var s = survey(name, name.equals("甲站") ? "JA" : name.equals("乙站") ? "YI" : "BG", c, 0);
        String[] names = {"Ⅰ", "Ⅱ", "3", "4", "5", "6", "Ⅶ", "Ⅷ"};
        int[] lanes = {0, 30, -8, -16, 38, 46, 72, 102};
        int count = c == 224 ? 6 : 8;
        for (int i = 0; i < count; i++) {
            int z = lanes[i];
            field(s, Mark.TRACK, names[i], rail.apply(c, z));
            // From z30 / z102 looking west, a facing crossover needs a second pick.
            for (int side : List.of(-1, 1))
                for (int distance = 1; distance <= 19; distance++) {
                    int x = c + side * distance;
                    if (!passes(stock(s, names[i]), x, z))
                        field(s, Mark.EXTEND, names[i], rail.apply(x, z));
                }
            var path = stock(s, names[i]);
            check(
                    passes(path, c - 20, z)
                            && passes(path, c + 20, z)
                            && !passes(path, c - 21, z)
                            && !passes(path, c + 21, z),
                    name + " " + names[i] + " 股两端均在出站机轨位");
        }
        var map = StationSheet.of(s).map();
        observed(name + "登记股道数", count, StationSheet.of(s).document.stocks.size(), INITIAL);
        observed(
                name + "进站机数",
                c == 224 ? 4L : 8L,
                map.gates.stream().filter(Gate::entry).count(),
                INITIAL);
        observed(name + "出站机数", count * 2L, map.gates.stream().filter(Gate::exit).count(), INITIAL);
        check(
                map.rail(point(c - 59, 0)) != null && map.rail(point(c - 61, 0)) == null,
                name + "向外在进站机处截断");
        check((map.rail(point(c, 72)) != null) == (c != 224), name + "测绘覆盖与实际场间联通一致");
        bind(s, card, c, c, 0, false, true);
        bind(s, card, c, c, 30, true, true);
        if (c != 224) {
            bind(s, direct, c, c, 72, false, true);
            bind(s, direct, c, c, 102, true, true);
        }
        return s;
    }

    private BlockPos gate(String side, int c, int z) {
        return signal.apply(side + c + "/" + z);
    }

    private void bind(
            ItemStack s, ItemStack line, int left, int right, int z, boolean up, boolean station) {
        register(s, line);
        var west = gate(station ? "W" : "E", left, z);
        var east = gate(station ? "E" : "W", right, z);
        at(s, Mode.ROUTE, up ? east : west, "routeChoice", up ? "up" : "down");
        route(s, up ? east : west, up ? west : east);
    }

    private ItemStack interval(int left, int right, int z, ItemStack line, boolean up) {
        var s = survey(null, "", (left + right) / 2, z, line);
        bind(s, line, left, right, z, up, false);
        return s;
    }

    private List<Leg> visit(ItemStack s, ItemStack line, boolean up) {
        var id = LineApproval.data(line).id();
        return pathOf(
                StationSheet.of(s).document.routes.stream()
                        .filter(v -> id.equals(v.service.line()) && v.service.direction() == (up ? RouteService.Direction.UP : RouteService.Direction.DOWN))
                        .findFirst()
                        .orElseThrow());
    }

    private ItemStack atlas(List<ItemStack> sheets) {
        var atlas = new ItemStack(SignalModule.RAILWAY_ATLAS.getEntry());
        player.setItemInHand(InteractionHand.MAIN_HAND, atlas);
        var slots = new PaperMenu(player, PaperMenu.Kind.ATLAS).slots;
        for (int i = 0; i < sheets.size(); i++) slots.setItem(i, sheets.get(i).copy());
        return atlas;
    }

    public void verify() {
        var a = station("甲站", 64);
        b = station("乙站", 224);
        var c = station("丙站", 384);
        var all =
                List.of(
                        a,
                        b,
                        c,
                        interval(64, 224, 0, card, false),
                        interval(64, 224, 30, card, true),
                        interval(224, 384, 0, card, false),
                        interval(224, 384, 30, card, true),
                        interval(64, 384, 72, direct, false),
                        interval(64, 384, 102, direct, true));
        var net = new PaperNetwork(all);
        observed("三站加三个双线区间各股独立测绘", 9, surveyClicks, INITIAL);
        observed(
                "已实测的站与站有向连接",
                6L,
                net.links.stream().filter(PaperNetwork.Connection::measured).count(),
                INITIAL);
        observed("路网冲突", List.of(), net.conflicts, INITIAL);
        var pairs = new TreeSet<String>();
        for (var link : net.links)
            pairs.add(link.from().sheet().name() + ">" + link.to().sheet().name());
        observed(
                "六条接续的端站",
                new TreeSet<>(List.of("甲站>乙站", "乙站>甲站", "乙站>丙站", "丙站>乙站", "甲站>丙站", "丙站>甲站")),
                pairs,
                INITIAL);
        for (var link : net.links) {
            boolean bypass =
                    link.from().route().service.line().equals(LineApproval.data(direct).id());
            boolean touchesB =
                    link.from().sheet().name().equals("乙站")
                            || link.to().sheet().name().equals("乙站");
            check(bypass != touchesB && link.sections().size() == 1, "按线路身份拼接且只经过一张对应的区间图");
        }
        var down = visit(b, card, false);
        var up = visit(b, card, true);
        var directAtA = visit(a, direct, false);
        check(passes(down, 224, 0) && !passes(down, 224, -8), "乙站默认走Ⅰ股");
        var initial = atlas(all.stream().map(PaperArchive::copy).toList());
        for (var sheet : List.of(a, c)) {
            var map = StationSheet.of(sheet).map();
            long crossings =
                    StationSheet.of(sheet).document.routes.stream()
                            .flatMap(v -> pathOf(v).stream())
                            .filter(
                                    l -> {
                                        double z =
                                                map.pointAt(l.edge(), (l.from() + l.to()) / 2)
                                                                .xyz()
                                                                .z
                                                        - rail.apply(64, 0).getZ();
                                        return z > 48 && z < 58;
                                    })
                            .count();
            observed(StationSheet.of(sheet).name() + "正式上下行正线经过场间联络线次数", 0L, crossings, INITIAL);
        }
        image(INITIAL, "甲—乙—丙及甲—丙两条复线 · 正式路网", all);
        at(b, Mode.ROUTE, gate("W", 224, 0), "routeChoice", "down");
        field(b, Mark.VIA, "3", rail.apply(224, -8));
        click(b, Mode.ROUTE, gate("E", 224, 0), false);
        var corrected = visit(b, card, false);
        check(passes(corrected, 224, -8) && !passes(corrected, 224, 0), "指定乙站3股，已采用的下行正线绕入侧线");
        check(passes(corrected, 204, -8) && passes(corrected, 244, -8), "正线完整贯穿指定3股的两架出站机");
        check(
                up.equals(visit(b, card, true)) && directAtA.equals(visit(a, direct, false)),
                "上行和直达线各自保持选定的径路");
        observed("乙站默认径路长度（米）", 120.0, length(down), CORRECTED);
        check(
                length(corrected) > length(down),
                "乙站改线后实长 " + String.format(Locale.ROOT, "%.2f m", length(corrected)));
        field(b, Mark.MILEAGE, "K3+000", rail.apply(224, -8));
        image(CORRECTED, "乙站 · 下行经 3 股，上行经Ⅱ股", List.of(b));
        var copy = PaperArchive.copy(b);
        click(copy, Mode.SURVEY, rail.apply(224, 0), true);
        check(
                continuousLegs(visit(copy, card, false)).equals(continuousLegs(corrected)),
                "潜行点已测原点保留原图与已采用的正线");

        var yards = PaperArchive.copy(a);
        register(yards, card);
        register(yards, issue("联络线通行试验"));
        at(yards, Mode.ROUTE, gate("W", 64, 30), "routeChoice", "down");
        var yardMap = StationSheet.of(yards).map();
        var yardPath = yardMap.path(List.of(point(5, 30), point(123, 72)));
        check(!yardPath.isEmpty(), "联络曲线在实轨图上可通行；轨段数 " + yardMap.rails.size());
        field(yards, Mark.START, "", gate("W", 64, 30));
        field(yards, Mark.END, "", gate("E", 64, 72));
        var yardPreview = PaperArchive.copy(yards);
        check(
                (StationSheet.of(yardPreview).visit(false).draft != null
                        && !StationSheet.of(yardPreview).visit(false).draft.preview.isEmpty()),
                "副本预览跨场径路");
        click(yards, Mode.ROUTE, gate("E", 64, 72), false);
        var connector = pathOf(StationSheet.of(yards).visit(false));
        check(
                passes(connector, 64 - 58, 30)
                        && passes(connector, 64 + 40, 72)
                        && connector.stream()
                                .anyMatch(
                                        l -> {
                                            var p =
                                                    StationSheet.of(yards)
                                                            .map()
                                                            .pointAt(
                                                                    l.edge(),
                                                                    (l.from() + l.to()) / 2);
                                            double z = p.xyz().z - rail.apply(64, 0).getZ();
                                            return z > 48 && z < 58;
                                        }),
                "从一场Ⅱ股方向进入，经实际场间曲线到二场Ⅶ股方向驶出");
        var curveRails =
                yardMap.rails.stream()
                        .filter(r -> r.shape().size() > 2)
                        .filter(
                                r -> {
                                    double z =
                                            r.xyz((r.lo() + r.hi()) / 2).z
                                                    - rail.apply(64, 0).getZ();
                                    return z > 48 && z < 58;
                                })
                        .toList();
        observed("甲站到二场实存两条场间曲线", 2, curveRails.size(), LINK);
        for (var curve : curveRails) {
            double x = curve.xyz((curve.lo() + curve.hi()) / 2).x - rail.apply(64, 0).getX();
            boolean used = connector.stream().anyMatch(l -> l.edge().equals(curve.edge()));
            observed(x < -20 ? "过急联络线不进入采用径路" : "平缓联络线进入采用径路", x >= -20, used, LINK);
            if (x < -20)
                check(
                        yardMap.turns.stream().noneMatch(turn -> turn.contains(curve.edge())),
                        "Create 不允许列车从邻轨接入过急曲线");
        }
        image(LINK, "甲站 · 联络线通行试验（橙色预览）　红色为正式正线", List.of(yardPreview));

        var branch = PaperArchive.copy(b);
        field(branch, Mark.TRACK, "试验股", rail.apply(207, 0));
        check(
                !passes(stock(branch, "试验股"), 229, 0) && passes(stock(branch, "试验股"), 204, 0),
                "对向多解只在待选岔口停止");
        click(branch, Mode.TRACK, rail.apply(229, 0), false);
        var chosen = stock(branch, "试验股");
        check(passes(chosen, 244, 0) && !passes(chosen, 245, 0), "岔后只补一次，继行至本股东端出站机");
        click(branch, Mode.TRACK, rail.apply(253, 0), false);
        check(chosen.equals(stock(branch, "试验股")), "试图越过出站机补点，股道保持原长");
        var base = StationSheet.of(branch);
        var map = base.map();
        var seed = point(207, 0);
        var fork =
                map.branches(map.track(seed), false).stream()
                        .filter(option -> !offsets(option.tail(), point(229, 0)).isEmpty())
                        .findFirst()
                        .orElseThrow()
                        .turnout();
        click(branch, Mode.TRACK, BlockPos.containing(fork.xyz()), false);
        check(chosen.equals(stock(branch, "试验股")), "点回岔口仍保留原选支");
        // This drawing already has a stock on the same track. Select the
        // named test stock explicitly before redoing the branch choice.
        at(branch, Mode.TRACK, rail.apply(207, 0), "removeTrack", "试验股");
        field(branch, Mark.TRACK, "试验股", rail.apply(207, 0));
        for (var branchOption : map.branches(map.track(seed), false)) {
            if (!offsets(branchOption.tail(), point(229, 0)).isEmpty()) continue;
            var leg = branchOption.tail().getFirst();
            if (!branchOption.turnout().equals(fork)) continue;
            var mid = map.pointAt(leg.edge(), (leg.from() + leg.to()) / 2);
            var revised = StationSheet.of(branch);
            var track =
                    revised.document.stocks.stream()
                            .filter(v -> v.name.equals("试验股"))
                            .findFirst()
                            .orElseThrow();
            var selected = map.extend(track.path, mid, false);
            if (!selected.isEmpty()) {
                StockEdits.replacePath(revised, track, List.of(seed, mid), selected);
                revised.save(branch);
                break;
            }
        }
        for (int x = 225; x <= 243; x++)
            if (!passes(stock(branch, "试验股"), x, 30))
                field(branch, Mark.EXTEND, "试验股", rail.apply(x, 30));
        check(
                passes(stock(branch, "试验股"), 244, 30) && !passes(stock(branch, "试验股"), 244, 0),
                "同一岔口补在另一出口，可选另一条合法股道");
        image(STOCK, "乙站 · 中岔两种合法去路", List.of(branch));
        var single = PaperArchive.copy(b);
        register(single, issue("4股通行试验"));
        at(single, Mode.ROUTE, gate("E", 224, 0), "routeChoice", "up");
        field(single, Mark.START, "", gate("E", 224, 0));
        field(single, Mark.VIA, "4", rail.apply(224, -16));
        field(single, Mark.END, "", gate("W", 224, 0));
        click(single, Mode.ROUTE, gate("W", 224, 0), false);
        check(passes(pathOf(StationSheet.of(single).visit(false)), 224, -16), "行别由线路径路指定，向西可采用");
        at(single, Mode.ROUTE, gate("W", 224, 0), "routeChoice", "down");
        field(single, Mark.START, "", gate("W", 224, 0));
        field(single, Mark.VIA, "4", rail.apply(224, -16));
        field(single, Mark.END, "", gate("E", 224, 0));
        click(single, Mode.ROUTE, gate("E", 224, 0), false);
        check(passes(pathOf(StationSheet.of(single).visit(false)), 224, -16), "4股向东经过可采用");
        image("30-one-way-stock", "乙站 · 4 股双向通行试验", List.of(single));
        construction = PaperArchive.copy(b);
        var box = rail.apply(224, 0).above(4);
        var level = test.getLevel();
        level.setBlockAndUpdate(box, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(box);
        chest.setItem(0, atlas(all));
        chest.setItem(1, initial);
        chest.setItem(2, atlas(List.of(b)));
        chest.setItem(3, atlas(List.of(yardPreview)));
        chest.setItem(4, branch);
        chest.setChanged();
        try {
            Files.writeString(OUT.resolve("junction-checkpoint.txt"), Long.toString(box.asLong()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void resurvey() {
        var incoming = construction;
        construction = survey("乙站", "YI", 224, 0);
        var transferred =
                SheetMerge.merge(StationSheet.of(construction), StationSheet.of(incoming), false);
        transferred.save(construction);
        var track = stock(construction, "3");
        check(
                passes(track, 204, -8) && passes(track, 235, -8) && !passes(track, 236, -8),
                "增设出站机复测，原选点侧止于新机，另一侧等待另行标记");
        check(StationSheet.of(construction).map().rail(point(243, -8)) != null, "增设出站机后站场仍包含另一侧钢轨");
        var open = stock(construction, "6");
        check(
                passes(open, 204, 46) && passes(open, 244, 46) && !passes(open, 282, 30),
                "6股撤掉东端出站机，复测股道在合流岔停止，不能吞并公共咽喉");
        check(!passes(open, 286, 30) && !passes(open, 203, 46), "单端股道既不越站界，也不越剩余的出站机");
        var level = test.getLevel();
        var chest = (ChestBlockEntity) level.getBlockEntity(rail.apply(224, 0).above(4));
        chest.setItem(5, atlas(List.of(construction)));
        chest.setChanged();
        image(CUT, "乙站复测 · 3 股增设出站机，6 股撤去东端出站机", List.of(construction));
        writeEvidence("junction");
    }
}
