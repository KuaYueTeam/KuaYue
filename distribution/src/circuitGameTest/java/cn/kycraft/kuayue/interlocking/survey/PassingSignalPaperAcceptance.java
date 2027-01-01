package cn.kycraft.kuayue.interlocking.survey;


import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.driving.data.LkjRecordSchema;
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

    public void boundaries() {
        var level = test.getLevel();
        var module = cn.kycraft.kuayue.interlocking.signal.SignalModule.BOUNDARY_SIGN;
        var item = new ItemStack(module.getEntry());
        check(item.getItem() instanceof BoundarySignItem, "管界标物品注册");
        var machine = (cn.kycraft.kuayue.interlocking.signal.passing.PassingSignalBlockEntity)
                level.getBlockEntity(signal.apply("signal"));
        var target = machine.signal();
        var site = rail.apply(18, 4);
        level.setBlockAndUpdate(site.below(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, item);
        for (var point : List.of(signal.apply("signal"), site.below())) {
            player.setPos(point.getCenter().add(0, 1, 0));
            var hit = new net.minecraft.world.phys.BlockHitResult(point.getCenter(), net.minecraft.core.Direction.UP, point, false);
            item.onItemUseFirst(new net.minecraft.world.item.context.UseOnContext(
                    player, net.minecraft.world.InteractionHand.MAIN_HAND, hit));
        }
        var links = BoundaryLinks.get(level);
        check(level.getBlockState(site).is(module.getEntry()) && target.managed(), "选通过信号机再放标");
        var pos = rail.apply(31, 8);
        var loc = com.simibubi.create.content.trains.graph.TrackGraphHelper.getGraphLocationAt(
                level, pos, net.minecraft.core.Direction.AxisDirection.POSITIVE, new net.minecraft.world.phys.Vec3(1, 0, 0));
        check(loc != null, "第二股实轨");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                com.simibubi.create.AllItems.WRENCH.asStack());
        player.setPos(site.getCenter().add(0, 1, 0));
        BoundaryEditor.open(player, site, false);
        player.setPos(pos.getCenter().add(0, 1, 0));
        var hover = new BoundaryEditor.Request(BoundaryEditor.Op.HOVER, pos, null, null);
        var reply = BoundaryEditor.handle(player, hover);
        check(reply != null && reply.token() != null && reply.hint().contains("绑定"), "扳手预选钢轨");
        var apply = new BoundaryEditor.Request(BoundaryEditor.Op.APPLY, pos, null, reply.token());
        BoundaryEditor.handle(player, apply);
        BoundaryEditor.handle(player, apply);
        check(links.index.targets(site).size() == 2, "一牌两股，重复请求不反向解绑");
        var link = links.index.targets(site).getLast();
        check(link.owned(), "第二股创建独立切点");
        check(!links.bind(site.above(), link), "不能抢绑");
        var copy = BoundaryArchive.load(BoundaryArchive.get(level).save(
                new net.minecraft.nbt.CompoundTag(), level.registryAccess()), level.registryAccess()).links;
        check(copy.index.targets(site).equals(links.index.targets(site)), "目标存盘重读");
        var type = cn.kycraft.kuayue.interlocking.signal.SignalModule.DIVISION_POINT.getEntry();
        loc.graph.removePoint(type, link.pointId());
        check(loc.graph.getPoint(type, link.pointId()) == null, "模拟重建后切点遗失");
        copy.tick(level);
        check(loc.graph.getPoint(type, link.pointId()) != null, "重读后按原轨位恢复切点");
        BoundaryEditor.handle(player, new BoundaryEditor.Request(BoundaryEditor.Op.CLOSE,site,null,null));
        var first = survey(null, "", 10, 0);
        var original = StationSheet.of(first).snapshot();
        check(original.map.gates.size() == 1 && original.map.gates.getFirst().division(), "通过信号分管切图");
        check(original.map.insulators.size() == 1, "保留同址绝缘节");
        var restoredCut = loc.graph.getPoint(type, link.pointId());
        check(new BoundaryOwner(site, link.bindingId()).equals(restoredCut.owner), "恢复原切点归属");
        check(target.boundaryOwner().sign().equals(site), "通过信号机记住管界标");
        var archive = BoundaryArchive.get(level);
        var broken = archive.save(new net.minecraft.nbt.CompoundTag(), level.registryAccess());
        broken.putString("Bindings", "not-a-list");
        var damaged = BoundaryArchive.load(broken, level.registryAccess());
        check(damaged.links.damaged, "损坏档案不能充当空表");
        var tools = StockSurvey.get(player);
        tools.openEditor(null);
        SurveyEditorActions.handle(player, tools, "range", PaperArchive.get(first).revision);
        player.setPos(rail.apply(10, 8).getCenter().add(0, 1, 0));
        try {
            level.getDataStorage().set("kuayue_signal_boundaries", damaged);
            damaged.links.tick(level);
            SurveyPaper.apply(player, rail.apply(10, 8), null);
            SurveyEditorActions.handle(player, tools, "cancel", PaperArchive.get(first).revision);
            check(loc.graph.getPoint(type, link.pointId()) == restoredCut, "取消测绘保留切点");
            SurveyEditorActions.handle(player, tools, "range", PaperArchive.get(first).revision);
            player.setPos(rail.apply(10, 0).getCenter().add(0, 1, 0));
            SurveyPaper.apply(player, rail.apply(10, 0), null);
            SurveyEditorActions.handle(player, tools, "cancel", PaperArchive.get(first).revision);
            check(target.managed(), "损坏档案不清除分管属性");
        } finally {
            level.getDataStorage().set("kuayue_signal_boundaries", archive);
            player.setPos(rail.apply(10, 8).getCenter().add(0, 1, 0));
        }
        check(original.equals(StationSheet.of(first).snapshot()), "取消追加不改图");
        tools.closeEditor();
        SurveyPaper.apply(player, site, null, true);
        check(!tools.hasAddition() && tools.editor, "准星离开钢轨直接回图，不追加测绘");
        tools.closeEditor();
        SurveyPaper.apply(player, null, null);
        check(!tools.hasAddition() && tools.editor, "对空直接回图");
        tools.closeEditor();
        SurveyPaper.apply(player, rail.apply(10, 8), null, true);
        check(tools.editor && tools.hasAddition(), "采集后返回图内核对范围");
        tools.closeEditor();
        SurveyPaper.apply(player, rail.apply(10, 8), null);
        check(tools.editor && tools.hasAddition() && original.equals(StationSheet.of(first).snapshot()),
                "再次右键只恢复预览，不提交追加");
        SurveyEditorActions.handle(player, tools, "apply", PaperArchive.get(first).revision);
        var saved = StationSheet.of(first).snapshot();
        check(saved.map.divisions.size() == 1 && saved.map.gates.size() == 1, "普通管界点不生成信号机");
        check(saved.map.path(saved.map.boundaries()).isEmpty(), "不连通的两股没有虚构路径");
        check(saved.map.rails.size() > original.map.rails.size(), "追加钢轨随图纸保存");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                com.simibubi.create.AllItems.WRENCH.asStack());
        player.setPos(site.getCenter().add(0, 1, 0));
        BoundaryEditor.open(player, site, false);
        player.setPos(pos.getCenter().add(0, 1, 0));
        var remove = BoundaryEditor.handle(player, hover);
        check(remove != null && remove.hint().contains("解除"), "扳手命中原切点");
        var release = new BoundaryEditor.Request(BoundaryEditor.Op.APPLY, pos, null, remove.token());
        BoundaryEditor.handle(player, release);
        BoundaryEditor.handle(player, release);
        check(links.index.targets(site).size() == 1 && target.managed(), "逐点解绑");
        check(!links.remove(site, link.bindingId()), "重复解除不反向添加");
        check(loc.graph.getPoint(cn.kycraft.kuayue.interlocking.signal.SignalModule.DIVISION_POINT.getEntry(),link.pointId()) == null,
                "移除自有轨道点");
        // Simulate an old point arriving after its sign was removed during graph migration.
        var oldOwner = target.boundaryOwner();
        level.destroyBlock(site, false);
        check(!target.managed(), "正常拆除立即解绑");
        links.tick(level);
        check(!links.pending, "拆牌清理已完成");
        target.boundaryOwner(oldOwner);
        loc.graph.addPoint(type, restoredCut);
        restoredCut.tick(loc.graph, true);
        check(links.pending, "迁回的旧点触发归属检查");
        links.tick(level);
        check(loc.graph.getPoint(type, link.pointId()) == null, "无人测绘也自动清理旧切点");
        check(machine.signal() == target && !target.managed(), "拆牌不拆信号机");
        check(links.index.targets(site).isEmpty(), "拆牌清空绑定");
        System.out.println("SIGNAL BOUNDARY PASS: item / signal / joint / separate line / survey / detach");
    }

    public void capture(UUID forward, UUID reverse, UUID coJoint, UUID soloJoint, UUID exit) {
        exitId = exit;
        forwardId = forward;
        reverseId = reverse;
        sheet = survey("通过信号验收站", "PS", 20, 0);
        click(sheet, StationSheet.Mode.SURVEY, rail.apply(50, 0), false);
        var tools = StockSurvey.get(player);
        check(tools.editor && tools.draft == null, "现场右键只打开图纸");
        var loc = com.simibubi.create.content.trains.graph.TrackGraphHelper.getGraphLocationAt(
                player.serverLevel(), rail.apply(50, 0), net.minecraft.core.Direction.AxisDirection.POSITIVE,
                new net.minecraft.world.phys.Vec3(1, 0, 0));
        var map = StationSheet.of(sheet).map();
        var point = SurveyTarget.of(map, map.rebind(CreateSurveyRails.point(loc), new net.minecraft.world.phys.Vec3(1, 0, 0)));
        SurveyEditorActions.handle(player, tools, "stock\t" + point.rail() + "\t" + point.metres(), PaperArchive.get(sheet).revision);
        SurveyEditorActions.handle(player, tools, "name\tⅠ股", PaperArchive.get(sheet).revision);
        check(StationSheet.of(sheet).document.stocks.size() == 1, "在图内完成股道登记");
        var data = PaperArchive.get(sheet);
        var entries = data.sheet.map.gates.stream().filter(SurveyRails.Gate::entry)
                .map(SurveyRails.Gate::point)
                .sorted(java.util.Comparator.comparingDouble(p -> p.xyz().x)).toList();
        check(entries.size() == 2, "实测两端进站信号机");
        var west = SurveyTarget.of(data.sheet.map, entries.getFirst());
        var east = SurveyTarget.of(data.sheet.map, entries.getLast());
        SurveyEditorActions.handle(player, tools,
                "centre\t" + point.rail() + "\t" + point.metres() + "\t正场", data.revision);
        check(StationSheet.of(sheet).document.centres.size() == 1, "在Ⅰ股单独标站中心");
        SurveyEditorActions.handle(player, tools,
                "mainline\t" + west.rail() + "\t" + west.metres() + "\t" + data.sheet.selection.line
                        + "\tsingle\t0\t" + east.rail() + "\t" + east.metres() + "\t\t",
                PaperArchive.get(sheet).revision);
        var routes = StationSheet.of(sheet).document.routes;
        check(routes.size() == 1, "单线只画一条正线");
        var id = routes.getFirst().id();
        SurveyEditorActions.handle(player, tools,
                "mark\t" + west.rail() + "\t" + west.metres() + "\t" + id + "\tMILEAGE\tK0+000",
                PaperArchive.get(sheet).revision);
        SurveyEditorActions.handle(player, tools,
                "mark\t" + east.rail() + "\t" + east.metres() + "\t" + id + "\tMILEAGE\tK0+090",
                PaperArchive.get(sheet).revision);
        tools.closeEditor();
        var saved = PaperArchive.read(test.getLevel(), PaperArchive.id(sheet)).orElseThrow();
        check(saved.routes().size() == 1 && saved.centresOn(saved.routes().getFirst().path()).size() == 1,
                "两端进站信号机间的正线经过实标站中心");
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
        var source = restored.routes().getFirst().id();
        var down = RouteMileage.derivedId(source, 1);
        var up = RouteMileage.derivedId(source, -1);
        var project =
                cn.kycraft.kuayue.driving.survey.SurveyImportGameTestAccess.extract(
                        LkjData.Project.empty("通过信号快照提取"),
                        List.of(restored), java.util.Set.of(down, up));
        check(project.routes().size() == 2, "单线测绘快照按公里标生成上、下行两条径路");
        var route = project.route(down).orElseThrow();
        check(
                route.signals().stream()
                                .filter(
                                        s ->
                                                s.equipment().equals(exitId)
                                                        && s.kind() == LkjData.SignalKind.EXIT)
                                .count()
                        == 1,
                "出站兼调车在 LKJ 径路中保留为一架出站信号机");
        var a =
                route.signals().stream()
                        .filter(s -> s.equipment().equals(forwardId))
                        .findFirst()
                        .orElseThrow();
        var b =
                route.signals().stream()
                        .filter(s -> s.equipment().equals(reverseId))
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
        var opposite = project.route(up).orElseThrow().signals().stream()
                .filter(s -> s.equipment().equals(forwardId)).findFirst().orElseThrow();
        check(opposite.direction() == LkjData.Direction.REVERSE && Math.abs(opposite.at() - 55) < .001,
                "同一通过信号机在上行径路中反向经过");
        var kind = LkjProjectEdits.Kind.SIGNAL;
        var row = LkjProjectEdits.rows(project, down).stream()
                .filter(r -> r.kind() == kind && r.index() == route.signals().indexOf(a)).findFirst().orElseThrow();
        var fields = LkjRecordSchema.displayFields(kind, row.values());
        fields.put("automatic", "true");
        var edited = LkjProjectEdits.edit(project, down, kind, row.index(), fields);
        var corrections = edited.route(down).orElseThrow().corrections();
        check(corrections.size() == 1 && corrections.getFirst().automatic()
                        && corrections.getFirst().signalId().equals(a.id())
                        && edited.route(up).orElseThrow().corrections().isEmpty(),
                "开启下行 T401 过节校正不改变上行同一架信号机");
        System.out.println(
                "LKJ PASSING SIGNAL SURVEY PASS: actual blocks -> TEP -> paper actions ->"
                        + " archive/codec -> offline import; T401 +35m forward, T602 +55m reverse");
    }
}
