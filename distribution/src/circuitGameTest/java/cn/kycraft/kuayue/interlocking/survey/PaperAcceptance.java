package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;

import com.mojang.authlib.GameProfile;
import com.simibubi.create.content.trains.track.*;
import com.simibubi.create.content.trains.graph.TrackGraphLocation;
import com.simibubi.create.content.trains.graph.TrackGraphHelper;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.*;

public class PaperAcceptance {
    static final Path OUT = Path.of("v2-survey");
    final GameTestHelper test;
    final FakePlayer player;
    final BiFunction<Integer, Integer, BlockPos> rail;
    final Function<String, BlockPos> signal;
    final List<String> evidence = new ArrayList<>();
    final List<String> table = new ArrayList<>(List.of("操作,预期,实测,结果,线路图"));
    int documented;
    final ItemStack card;
    int surveyClicks;

    PaperAcceptance(
            GameTestHelper t,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal) {
        this(t, rail, signal, "京沪线");
    }

    PaperAcceptance(
            GameTestHelper t,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal,
            String lineName) {
        test = t;
        this.rail = rail;
        this.signal = signal;
        player =
                new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "paper-surveyor")) {
                    @Override
                    public java.util.OptionalInt openMenu(
                            net.minecraft.world.MenuProvider provider,
                            java.util.function.Consumer<
                                            net.minecraft.network.RegistryFriendlyByteBuf>
                                    writer) {
                        containerMenu = provider.createMenu(1, getInventory(), this);
                        return java.util.OptionalInt.of(1);
                    }
                };
        player.giveExperienceLevels(20);
        card = issue(lineName);
    }

    ItemStack issue(String name) {
        var menu = new AnvilMenu(1, player.getInventory(), ContainerLevelAccess.NULL);
        menu.getSlot(0).set(new ItemStack(SignalModule.LINE_APPROVAL.getEntry()));
        menu.getSlot(1).set(new ItemStack(SignalModule.SEAL.getEntry()));
        menu.setItemName(name);
        menu.clicked(2, 0, ClickType.PICKUP, player);
        var approval = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        var seal = menu.getSlot(1).remove(1);
        menu.getSlot(0).set(new ItemStack(SignalModule.BLANK_LINE_CARD.getEntry()));
        menu.getSlot(1).set(approval);
        menu.setItemName(name);
        menu.clicked(2, 0, ClickType.PICKUP, player);
        var pending = menu.getCarried();
        menu.setCarried(ItemStack.EMPTY);
        menu.getSlot(0).set(pending);
        menu.getSlot(1).set(seal);
        menu.setItemName("");
        menu.clicked(2, 0, ClickType.PICKUP, player);
        return menu.getCarried();
    }

    public static SurveyDocument terminalStation(
            GameTestHelper helper,
            BiFunction<Integer, Integer, BlockPos> rail,
            int center,
            String label) {
        var form = new PaperAcceptance(helper, rail, id -> null, "站间外线试验");
        var sheet = form.survey(label, label, center, 0);
        form.field(sheet, Mark.TRACK, "1G", rail.apply(center, 0));
        return StationSheet.of(sheet).snapshot();
    }

    public static void run(
            GameTestHelper t,
            BiFunction<Integer, Integer, BlockPos> rail,
            Function<String, BlockPos> signal) {
        new PaperAcceptance(t, rail, signal).survey();
    }

    void check(boolean condition, String label) {
        test.assertTrue(condition, label);
        evidence.add(label);
    }

    PaperMenu edit(ItemStack sheet) {
        player.setItemInHand(InteractionHand.MAIN_HAND, sheet);
        return new PaperMenu(player, PaperMenu.Kind.PLAN);
    }

    // These tests exercise PaperMenu's server-side field operations. The handheld
    // stock and mainline tools have a separate, per-player SurveyDraft workflow.
    private void fieldMenu(ItemStack stack, Mode mode, BlockPos pos, boolean menu) {
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        var device =
                level.getBlockEntity(pos) instanceof SmartBlockEntity be
                        ? be.getBehaviour(TrackTargetingBehaviour.TYPE)
                        : null;
        var target = device == null ? null : device.getEdgePoint();
        TrackGraphLocation loc = null;
        if (device != null) loc = device.determineGraphLocation();
        else if (state.getBlock() instanceof ITrackBlock track) {
            var axis = track.getNearestTrackAxis(level, pos, state, player.getLookAngle());
            loc =
                    TrackGraphHelper.getGraphLocationAt(
                            level, pos, axis.getSecond(), axis.getFirst());
        }
        if (loc == null) return;
        var s = StationSheet.of(stack);
        var point =
                s.map()
                        .rebind(
                                CreateSurveyRails.point(loc),
                                loc.graph
                                        .getConnection(loc.edge.map(loc.graph::locateNode))
                                        .getDirectionAt(loc.position));
        if (point == null) return;
        s.mode(mode);
        PaperMenu.resume(player, s);
        if (menu) {
            s.save(stack);
            PaperMenu.openField(
                    player,
                    new FieldTarget(
                            RailRef.of(loc),
                            point,
                            target == null ? null : pos,
                            target == null ? null : target.getType().getId().toString(),
                            mode));
        } else if (mode == Mode.ROUTE) {
            var r = s.visit(false);
            if (r != null && r.draft != null && !r.draft.preview.isEmpty()) s.adopt();
            else
                s.field(
                        r == null || r.draft == null || r.draft.start == null
                                ? Mark.START
                                : Mark.END,
                        loc,
                        target,
                        "",
                        player.getLookAngle());
            s.save(stack);
        } else if (!s.document.stocks.isEmpty()) {
            var stock = s.document.stocks.getLast();
            s.field(Mark.EXTEND, loc, target, stock.name, player.getLookAngle());
            s.save(stack);
        }
    }

    void click(ItemStack sheet, Mode mode, BlockPos pos, boolean sneak) {
        interact(sheet, mode, pos, sneak, false);
    }

    void toolClick(ItemStack sheet, Mode mode, BlockPos pos, boolean sneak) {
        interact(sheet, mode, pos, sneak, true);
    }

    private void interact(
            ItemStack sheet, Mode mode, BlockPos pos, boolean sneak, boolean handheld) {
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        player.setItemInHand(InteractionHand.MAIN_HAND, sheet);
        var tool =
                switch (mode) {
                    case SURVEY -> SurveyToolState.Tool.VIEW;
                    case TRACK -> SurveyToolState.Tool.STOCK;
                    case ROUTE -> SurveyToolState.Tool.MAINLINE;
                    case MILEAGE -> SurveyToolState.Tool.MILEAGE;
                };
        var session = StockSurvey.get(player);
        if (session.draft != null && session.tool != tool)
            throw new IllegalStateException("先完成或取消当前测绘草稿");
        if (session.editor) session.closeEditor();
        session.selectTool(tool.ordinal());
        player.setPos(pos.getX() + .5, pos.getY() + 1.1, pos.getZ() + .5);
        player.setYRot(-90);
        player.setShiftKeyDown(sneak);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        if (!handheld && mode != Mode.SURVEY)
            fieldMenu(sheet, mode, pos, sneak || mode == Mode.MILEAGE);
        else sheet.onItemUseFirst(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        player.setShiftKeyDown(false);
    }

    void at(ItemStack s, Mode mode, BlockPos pos, String op, String arg) {
        click(s, mode, pos, mode == Mode.ROUTE || mode == Mode.TRACK);
        if (mode == Mode.SURVEY && op.equals("station")) {
            var session = StockSurvey.get(player);
            check(session.editor, "从已测绘的图打开编辑器");
            SurveyEditorActions.handle(player, session, "station\t" + arg.replace('\n', '\t'), PaperArchive.get(s).revision);
            session.closeEditor();
            return;
        }
        check(
                player.containerMenu
                        instanceof com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu,
                "现场打开 " + op + " " + pos.toShortString());
        var menu =
                (com.lowdragmc.lowdraglib2.gui.holder.ModularUIContainerMenu) player.containerMenu;
        ((PaperMenu) menu.uiHolder).action(player, op, arg);
    }

    void field(ItemStack s, Mark mark, String arg, BlockPos pos) {
        var mode =
                switch (mark) {
                    case TRACK, EXTEND -> Mode.TRACK;
                    case CENTRE, MILEAGE, BASE, PAIR -> Mode.MILEAGE;
                    default -> Mode.ROUTE;
                };
        at(s, mode, pos, mark.name(), arg);
    }

    ItemStack survey(String name, String code, int x, int lane) {
        return survey(name, code, x, lane, card);
    }

    ItemStack survey(String name, String code, int x, int lane, ItemStack line) {
        var item = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        var pos = rail.apply(x, lane);
        click(item, Mode.SURVEY, pos, false);
        surveyClicks++;
        check(StationSheet.of(item).measured(), "从实际钢轨测绘 " + pos.toShortString());
        if (name != null) at(item, Mode.SURVEY, pos, "station", name + "\n" + code);
        register(item, line);
        return item;
    }

    void register(ItemStack item, ItemStack line) {
        var menu = edit(item);
        menu.slots.setItem(0, line.copy());
        menu.slots.setItem(0, ItemStack.EMPTY);
        check((StationSheet.of(item).document.selection.line != null), "正式卡登记");
    }

    private SurveyRails.Point entryPoint(StationSheet sheet, BlockPos pos) {
        var device = ((SmartBlockEntity) player.serverLevel().getBlockEntity(pos))
                .getBehaviour(TrackTargetingBehaviour.TYPE);
        var loc = device.determineGraphLocation();
        var point = CreateSurveyRails.point(loc);
        return sheet.map().gates.stream().filter(SurveyRails.Gate::entry)
                .map(SurveyRails.Gate::point).filter(p -> PaperNetwork.matches(p, point))
                .findFirst().orElseThrow();
    }

    void route(ItemStack s, BlockPos start, BlockPos end) {
        var sheet = StationSheet.of(s);
        if (sheet.isStation()) {
            var from = entryPoint(sheet, start);
            var to = entryPoint(sheet, end);
            var stroke = new SurveyLinePreview(sheet, from);
            stroke.finish(to);
            check(stroke.complete(), "进站机间正线唯一");
            SurveyLinePreview.replay(sheet, from, stroke.choices(), to).adopt(sheet.selectedService(), null);
            sheet.save(s);
            check(!pathOf(StationSheet.of(s).visit(false)).isEmpty(), "按实测径路采用正线");
            return;
        }
        var msg = sheet.annotate(Mark.START, entryPoint(sheet, start), "", player.getLookAngle(), true);
        check(msg.contains("自动推导") && sheet.document.routes.isEmpty(), "区间禁止手选端点");
    }

    void link(ItemStack a, BlockPos aPos, ItemStack b, BlockPos bPos) {
        player.setItemInHand(InteractionHand.OFF_HAND, b);
        at(a, Mode.SURVEY, aPos, "declare", "");
        player.setItemInHand(InteractionHand.OFF_HAND, a);
        at(b, Mode.SURVEY, bPos, "declare", "");
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
    }

    void image(String slug, List<ItemStack> sheets) {
        image(slug, slug, sheets);
    }

    void image(String slug, String title, List<ItemStack> sheets) {
        for (; documented < evidence.size(); documented++)
            table.add(csv(evidence.get(documented)) + ",断言成立,游戏内已核对,通过," + slug + ".svg");
        var network = new PaperNetwork(sheets);
        try {
            Files.createDirectories(OUT);
            Files.writeString(
                    OUT.resolve(slug + ".svg"),
                    PaperDiagram.of(sheets.stream().map(StationSheet::of).toList(), network)
                            .svg(title));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String csv(Object v) {
        return "\"" + v.toString().replace("\"", "\"\"") + "\"";
    }

    void observed(String action, Object expected, Object actual, String diagram) {
        test.assertTrue(
                expected.equals(actual), action + " expected " + expected + " found " + actual);
        table.add(
                csv(action) + "," + csv(expected) + "," + csv(actual) + ",通过," + diagram + ".svg");
    }

    void writeEvidence(String filename) {
        try {
            Files.createDirectories(OUT);
            Files.write(OUT.resolve(filename + ".csv"), table);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void identities(ItemStack a, ItemStack b, ItemStack c, BlockPos bSeed) {
        var revised = PaperArchive.copy(b);
        at(revised, Mode.SURVEY, bSeed, "station", "柳河\nDH");
        observed(
                "同名不同身份可共存",
                0,
                new PaperNetwork(List.of(a, revised)).conflicts.size(),
                "21-identities");
        at(revised, Mode.SURVEY, bSeed, "station", "柳河\nLH");
        check(
                new PaperNetwork(List.of(a, revised))
                        .conflicts.stream().anyMatch(e -> e.contains("车站码")),
                "手填车站码冲突");
        at(revised, Mode.SURVEY, bSeed, "station", "错误\na1");
        check(
                StationSheet.of(revised).code().equals("LH")
                        && StationSheet.of(revised).name().equals("柳河"),
                "非法代码不能部分写入");
        check(
                new PaperNetwork(List.of(b, PaperArchive.copy(b)))
                        .conflicts.stream().anyMatch(e -> e.contains("车站 ID")),
                "复制导致系统 ID 冲突");
        var cross = PaperArchive.copy(b);
        at(cross, Mode.SURVEY, bSeed, "station", "东河\n" + StationSheet.of(a).generatedCode());
        for (var pair : List.of(List.of(a, cross), List.of(cross, a)))
            check(
                    new PaperNetwork(pair)
                            .conflicts.stream().noneMatch(e -> e.contains("车站码与自动编号冲突")),
                    "自动编号仅作显示，不与正式车站码构成身份冲突");
        var local = PaperArchive.copy(c);
        player.setItemInHand(InteractionHand.MAIN_HAND, local);
        var desk = new PaperMenu(player, PaperMenu.Kind.DESK);
        desk.slots.setItem(0, PaperArchive.copy(c));
        desk.slots.setItem(1, new ItemStack(Items.PAPER));
        desk.action(player, "marks", "");
        check(
                desk.slots.getItem(2).isEmpty() && !desk.slots.getItem(1).isEmpty(),
                "同 ID 无车站码拒绝迁移且纸张保留");
        image("21-identities", List.of(a, revised, b));
    }

    private void verifyCraftedCopy(ItemStack source) {
        var level = player.serverLevel();
        var table =
                new net.minecraft.world.inventory.CraftingMenu(
                        52,
                        player.getInventory(),
                        ContainerLevelAccess.create(level, player.blockPosition()));
        table.getSlot(1).set(source.copy());
        table.getSlot(2).set(new ItemStack(Items.PAPER));
        var id = PaperArchive.id(table.getSlot(0).getItem());
        check(id != null && !id.equals(PaperArchive.id(source)), "工作台预览独立的存储 ID");
        check(PaperArchive.read(level, id).isEmpty(), "合成预览不创建外部档案");
        table.clicked(0, 0, ClickType.PICKUP, player);
        var output = table.getCarried();
        check(id.equals(PaperArchive.id(output)), "取出的物品引用预览的存储 ID");
        var original = table.getSlot(1).getItem();
        check(PaperArchive.id(source).equals(PaperArchive.id(original)), "合成保留原图存储 ID");
        var imported = PaperArchive.read(level, id).orElseThrow();
        check(imported.equals(StationSheet.of(source).document), "无需客户端按 UUID 同步导入完整实测图");
        imported.map = null;
        check((PaperArchive.read(level, id).orElseThrow().map != null), "导入方得到独立快照");
        check(!output.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA), "物品不含图纸正文");
        var edited = StationSheet.of(output);
        edited.document.name = "副本";
        edited.save(output);
        check(!StationSheet.of(source).name().equals("副本"), "编辑工作台副本不改原图");
    }

    void transcribe(ItemStack source, ChestBlockEntity chest) {
        var target = new ItemStack(SignalModule.STATION_PLAN.getEntry());
        var seed = rail.apply(24, 0);
        click(target, Mode.SURVEY, seed, false);
        at(target, Mode.SURVEY, seed, "station", "柳河\nZZ");
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        player.setItemInHand(InteractionHand.MAIN_HAND, target);
        var desk = new PaperMenu(player, PaperMenu.Kind.DESK);
        desk.slots.setItem(0, source);
        desk.slots.setItem(1, new ItemStack(Items.PAPER));
        desk.action(player, "marks", "");
        check(
                desk.slots.getItem(2).isEmpty() && desk.slots.getItem(1).getCount() == 1,
                "同名但车站码不同不能转录");
        at(target, Mode.SURVEY, seed, "station", "\nLH");
        if (player.containerMenu != player.inventoryMenu) player.closeContainer();
        verifyCraftedCopy(source);
        var originalSource = PaperArchive.copy(source);
        var originalTarget = PaperArchive.copy(target);
        var dest = StationSheet.of(target);
        var donor = StationSheet.of(source);
        check(
                !dest.id().equals(donor.id())
                        && !dest.document.station.equals(donor.document.station),
                "源和目标均为独立测绘生成的身份");
        check(!dest.document.map.equals(donor.document.map), "目标底图在不同轨点起测");
        desk = new PaperMenu(player, PaperMenu.Kind.DESK);
        desk.slots.setItem(0, source);
        desk.slots.setItem(1, new ItemStack(Items.PAPER));
        desk.action(player, "marks", "");
        var result = desk.slots.getItem(2);
        check(!result.isEmpty() && desk.slots.getItem(1).isEmpty(), "同码转录产出一张图且消耗一张纸");
        var sheet = StationSheet.of(result);
        observed("转录保留目标图幅身份", dest.id(), sheet.id(), "24-transcribe");
        observed("转录保留目标车站身份", dest.document.station, sheet.document.station, "24-transcribe");
        check(
                dest.document.map.equals(sheet.document.map)
                        && dest.document.seed.equals(sheet.document.seed),
                "目标底图和起测位置不变");
        observed("新图继承来源站名", "柳河", sheet.name(), "24-transcribe");
        observed("新图转录已登记股道", 2, sheet.document.stocks.size(), "24-transcribe");
        check(
                sheet.document.routes.stream().allMatch(r -> !pathOf(r).isEmpty()),
                "不同起测点的同一径路可在新图复核");
        check(
                sheet.document.routes.stream()
                        .anyMatch(
                                r ->
                                        PaperMileage.calibration(r, pathOf(r)).stream()
                                                .anyMatch(m -> m.mm() == 3000000)),
                "新图转录 K3+000 标定");
        check(
                StationSheet.of(target).document.equals(StationSheet.of(originalTarget).document)
                        && StationSheet.of(source)
                                .document
                                .equals(StationSheet.of(originalSource).document),
                "转录不改两件输入图纸");
        player.setItemInHand(InteractionHand.MAIN_HAND, result);
        var again = new PaperMenu(player, PaperMenu.Kind.DESK);
        again.slots.setItem(0, source);
        again.slots.setItem(1, new ItemStack(Items.PAPER));
        again.action(player, "marks", "");
        var output = again.slots.getItem(2);
        check(
                !output.isEmpty()
                        && new PaperNetwork(List.of(output)).conflicts.isEmpty()
                        && StationSheet.of(output).document.routes.size()
                                == sheet.document.routes.size(),
                "同一来源再次转录不重复登记且不产生分歧");
        var otherSide = PaperArchive.copy(target);
        click(otherSide, Mode.SURVEY, rail.apply(45, 0), true);
        check(dest.document.map.equals(StationSheet.of(otherSide).document.map), "跨进站机误点复测保留目标原图");
        image("24-transcribe", List.of(result));
        chest.setItem(3, originalTarget);
        chest.setItem(4, originalSource);
        var errors = new ItemStack(SignalModule.RAILWAY_ATLAS.getEntry());
        player.setItemInHand(InteractionHand.MAIN_HAND, errors);
        var binder = new PaperMenu(player, PaperMenu.Kind.ATLAS);
        binder.slots.setItem(0, PaperArchive.copy(source));
        binder.slots.setItem(1, PaperArchive.copy(source));
        chest.setItem(5, errors);
        chest.setChanged();
    }

    private static double inferredLength(PaperNetwork net, ItemStack paper) {
        var id = StationSheet.of(paper).id();
        return net.links.stream().flatMap(link -> link.sections().stream())
                .filter(v -> v.source().id().equals(id)).mapToDouble(v -> length(pathOf(v.route())))
                .findFirst().orElseThrow();
    }

    void survey() {
        var a = survey("柳河", "LH", 22, 0);
        var b = survey("东河", "DH", 88, 0);
        var ab = survey(null, "", 45, 0);
        var abUp = survey(null, "", 45, 10);
        observed("甲乙双线有效测绘点击", 4, surveyClicks, "01-three-stations");
        var c = survey("", "", 139, 0);
        var bc = survey(null, "", 112, 0);
        var bcUp = survey(null, "", 112, 10);
        observed("三站双线有效测绘点击", 7, surveyClicks, "01-three-stations");
        var westA = signal.apply("W0-0");
        var eastA = signal.apply("E0-0");
        var westB = signal.apply("W1-0");
        var eastB = signal.apply("E1-0");
        var westC = signal.apply("W2-0");
        var eastC = signal.apply("E2-0");
        var aMap = StationSheet.of(a).map();
        var interval = StationSheet.of(ab).map();
        var ends =
                StationSheet.of(abUp).map().gates.stream()
                        .filter(SurveyRails.Gate::entry)
                        .map(gate -> gate.point().key())
                        .distinct()
                        .toList();
        var sameSide = new PaperNetwork(List.of(abUp, PaperArchive.copy(abUp)));
        check(
                ends.size() == 2 && ends.stream().allMatch(cut -> sameSide.openBoundary(cut, null)),
                "同侧区间图重复入册，两端站界仍显示黄圈");
        var oppositeSides = new PaperNetwork(List.of(a, abUp, b));
        check(
                ends.stream().noneMatch(cut -> oppositeSides.openBoundary(cut, null)),
                "尚未设正线和邻站时，加入两端站图按实测轨段消圈");
        check(
                PaperDiagram.of(List.of(StationSheet.of(a)), null).openBoundaries.size() == 4,
                "单张站图只圈四个进站断面");
        check(aMap.gates.stream().filter(SurveyRails.Gate::entry).count() == 4, "两股两端进站机封闭站场");
        check(interval.rails.stream().anyMatch(r -> r.shape().size() > 2), "区间保存曲线三维采样");
        field(a, Mark.TRACK, "Ⅰ", rail.apply(25, 0));
        field(a, Mark.TRACK, "Ⅱ", rail.apply(25, 10));
        check(StationSheet.of(a).document.stocks.size() == 2, "同站台两股分别登记");
        route(a, westA, eastA);
        route(b, westB, eastB);
        route(c, westC, eastC);
        route(ab, eastA, westB);
        route(bc, eastB, westC);
        var onlyCurve = new PaperNetwork(List.of(a, ab, b));
        observed("只收弯股径路的接续数", 1, onlyCurve.links.size(), "22-separate-tracks");
        var wa = signal.apply("W0-10");
        var ea = signal.apply("E0-10");
        var wb = signal.apply("W1-10");
        var eb = signal.apply("E1-10");
        var wc = signal.apply("W2-10");
        var ec = signal.apply("E2-10");
        for (var pair :
                List.of(
                        new Object[] {a, ea, wa},
                        new Object[] {b, eb, wb},
                        new Object[] {c, ec, wc},
                        new Object[] {abUp, wb, ea},
                        new Object[] {bcUp, wc, eb})) {
            var item = (ItemStack) pair[0];
            var start = (BlockPos) pair[1];
            route(item, start, (BlockPos) pair[2]);
        }
        var bothTracks = new PaperNetwork(List.of(a, b, ab, abUp));
        var directDistance = inferredLength(bothTracks, abUp);
        var curvedDistance = inferredLength(bothTracks, ab);
        check(
                curvedDistance > directDistance + .1,
                "分股实长为 " + curvedDistance + " / " + directDistance);
        observed(
                "抽走直股图保留弯股",
                1,
                new PaperNetwork(List.of(a, b, ab)).links.size(),
                "22-separate-tracks");
        observed(
                "两股各有一条接续",
                2,
                new PaperNetwork(List.of(a, b, ab, abUp)).links.size(),
                "22-separate-tracks");
        image("22-separate-tracks", List.of(a, ab, abUp, b));
        for (var item : List.of(a, b, c)) {
            var sheet = StationSheet.of(item);
            sheet.document.selection.route = sheet.document.routes.getFirst().id;
            sheet.save(item);
        }
        var warningItems =
                List.of(
                        PaperArchive.copy(a),
                        PaperArchive.copy(ab),
                        PaperArchive.copy(b),
                        PaperArchive.copy(bc),
                        PaperArchive.copy(c),
                        PaperArchive.copy(abUp),
                        PaperArchive.copy(bcUp));
        field(abUp, Mark.MILEAGE, "K7+000", rail.apply(45, 10));
        var unmarked = new PaperNetwork(warningItems);
        observed("连通段三站无标定", 3, unmarked.uncalibrated.size(), "07-no-mileage");
        check(StationSheet.of(c).name().matches("未命名车站 #[0-9A-F]{6}"), "未命名站使用 ID 末六位");
        image("07-no-mileage", warningItems);
        field(ab, Mark.MILEAGE, "K4+000", rail.apply(68, 0));
        var segment = new PaperNetwork(List.of(a, ab, b, bc, c, abUp, bcUp));
        observed("区间基准解除整段三个站的告警", 0, segment.uncalibrated.size(), "08-calibrated");
        observed(
                "抽走唯一基准图后三站重新告警",
                3,
                new PaperNetwork(List.of(a, b, bc, c)).uncalibrated.size(),
                "09-withdraw-calibration");
        var otherLine = PaperArchive.copy(b);
        var otherMenu = edit(otherLine);
        otherMenu.slots.setItem(0, issue("京沪线"));
        otherMenu.slots.setItem(0, ItemStack.EMPTY);
        observed(
                "登记同名第二线尚未绑正线",
                0,
                new PaperNetwork(List.of(a, ab, otherLine, bc, c, abUp, bcUp)).uncalibrated.size(),
                "23-independent-line");
        route(otherLine, westB, eastB);
        var independent = new PaperNetwork(List.of(a, ab, otherLine, bc, c, abUp, bcUp));
        observed("同股同名不同线路独立告警", 1, independent.uncalibrated.size(), "23-independent-line");
        image("23-independent-line", List.of(a, ab, otherLine, bc, c, abUp, bcUp));
        image("08-calibrated", List.of(a, ab, b, bc, c));
        image("09-withdraw-calibration", List.of(a, b, bc, c));
        field(a, Mark.MILEAGE, "K3+000", eastA);
        field(b, Mark.CENTRE, "站中心", rail.apply(88, 0));
        link(a, eastA, b, westB);
        link(b, eastB, c, westC);
        var stationOnly = new PaperNetwork(List.of(a, b, c));
        check(
                stationOnly.links.size() == 2
                        && stationOnly.links.stream().noneMatch(PaperNetwork.Connection::measured),
                "相邻站图只有声明时区间待测");
        var revisedB = PaperArchive.copy(b);
        var incomplete = new PaperNetwork(List.of(a, b, revisedB, c));
        for (var paper : List.of(b, revisedB)) {
            var key = PaperArchive.id(paper);
            check(
                    incomplete.sheetErrors.containsKey(key)
                            && incomplete.sheetGaps.containsKey(key),
                    "重复车站图格同时保留身份冲突与空缺区间的明细");
        }
        var sheets = List.of(a, ab, b, bc, c, abUp, bcUp);
        var net = new PaperNetwork(sheets);
        check(
                net.conflicts.isEmpty()
                        && net.links.size() == 4
                        && net.links.stream().allMatch(PaperNetwork.Connection::measured),
                "实测两段按两端断面对合");
        var permuted = new PaperNetwork(List.of(c, a, bc, ab, b, bcUp, abUp));
        check(
                permuted.links.size() == net.links.size()
                        && permuted.conflicts.equals(net.conflicts),
                "异序收图一致");
        check(new PaperNetwork(List.of(a, c)).links.isEmpty(), "缺乙图不越站");
        check(!new PaperNetwork(List.of(a, PaperArchive.copy(a))).conflicts.isEmpty(), "同图两版入册标红");
        var v =
                net.visits.stream()
                        .filter(i -> i.sheet().name().equals("东河") && i.route().sign() > 0)
                        .findFirst()
                        .orElseThrow();
        check(
                net.mileage(v).at(0).after() != null
                        && PaperMileage.local(v.route()).at(0).after() == null,
                "邻图补算且不回写中心里程");
        image("01-three-stations", sheets);
        image("02-uncalibrated", List.of(a, b, c));
        image("03-withdraw-middle", List.of(a, c));
        image("04-two-platform-tracks", List.of(a));
        image("05-curve-equation", List.of(ab));
        SurveyReviewRegression.run(test, sheets);
        var duplicate = PaperArchive.copy(a);
        var ds = StationSheet.of(duplicate);
        ds.document.name = "修订本";
        ds.save(duplicate);
        check(StationSheet.of(a).name().equals("柳河"), "副本独立且保留图幅身份");
        var atlas = new ItemStack(SignalModule.RAILWAY_ATLAS.getEntry());
        player.setItemInHand(InteractionHand.MAIN_HAND, atlas);
        var binder = new PaperMenu(player, PaperMenu.Kind.ATLAS);
        for (int i = 0; i < sheets.size(); i++) binder.slots.setItem(i, sheets.get(i).copy());
        check(AtlasPages.sheets(atlas).size() == 7, "册内实物槽持久化");
        var level = test.getLevel();
        var pos = rail.apply(21, 0).above(3);
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        var chest = (ChestBlockEntity) level.getBlockEntity(pos);
        chest.setItem(0, atlas);
        var warnAtlas = new ItemStack(SignalModule.RAILWAY_ATLAS.getEntry());
        player.setItemInHand(InteractionHand.MAIN_HAND, warnAtlas);
        var warnMenu = new PaperMenu(player, PaperMenu.Kind.ATLAS);
        for (int i = 0; i < warningItems.size(); i++)
            warnMenu.slots.setItem(i, warningItems.get(i));
        chest.setItem(1, warnAtlas);
        chest.setItem(2, card.copy());
        chest.setChanged();
        identities(a, b, c, rail.apply(88, 0));
        transcribe(a, chest);
        try {
            Files.writeString(OUT.resolve("checkpoint.txt"), Long.toString(pos.asLong()));
            image("06-duplicate", List.of(a, duplicate));
            writeEvidence("acceptance");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
