package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.design.QingheTurnoutGameTest.carriage;

import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.survey.CreateSurveyRails;
import cn.kycraft.kuayue.interlocking.survey.TurnoutSurveyAcceptance;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.*;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

public final class TurnoutGroupGameTest {
    private static void require(boolean value, String why) {
        if (!value) throw new IllegalStateException(why);
    }

    private static TrackNodeLocation.DiscoveredLocation node(
            TrackGraph g, ServerLevel level, Vec3 pos) {
        var d =
                new TrackNodeLocation.DiscoveredLocation(level, pos)
                        .materialA(TrackMaterial.ANDESITE)
                        .withNormal(new Vec3(0, 1, 0));
        g.createNodeIfAbsent(d);
        return d;
    }

    private static LogicalTurnoutBlockEntity place(
            ServerLevel level,
            TrackGraph graph,
            SwitchGeometry fan,
            int slot,
            BlockPos pos,
            BlockPos selectFrom) {
        var player = FakePlayerFactory.getMinecraft(level);
        var stack = new ItemStack(SignalModule.LOGICAL_TURNOUT.getBlock().getEntry(), 2);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var item = (TurnoutItem) stack.getItem();
        if (selectFrom == null)
            TurnoutItem.select(stack, player, TurnoutItem.Selection.of(fan, graph, slot), slot);
        else {
            item.onItemUseFirst(
                    stack,
                    new UseOnContext(
                            player,
                            InteractionHand.MAIN_HAND,
                            new BlockHitResult(
                                    selectFrom.getCenter(), Direction.UP, selectFrom, false)));
            var sel = TurnoutItem.selection(stack, level);
            require(sel != null, "未从转辙机取得方向");
            if (sel.slot() != slot) TurnoutItem.select(stack, player, sel, slot);
        }
        var preview = TurnoutItem.selection(stack, level);
        require(preview != null && Arrays.stream(preview.sites()).anyMatch(k -> k == pos.asLong()),
                "机位预览与实际安装不一致 " + pos);
        var result =
                item.onItemUseFirst(
                        stack,
                        new UseOnContext(
                                player,
                                InteractionHand.MAIN_HAND,
                                new BlockHitResult(pos.getCenter(), Direction.UP, pos, false)));
        require(result.consumesAction(), "安装失败 " + pos + " " + result);
        var be = (LogicalTurnoutBlockEntity) level.getBlockEntity(pos);
        require(be != null && be.turnout() != null, "方块无对应主机");
        return be;
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void machineSitesFollowTheFrog(GameTestHelper helper) {
        var level = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(3, 5, 3));
        var toe = origin.getBottomCenter();
        var up = new Vec3(0, 1, 0);
        for (var direction : List.of(new Vec3(1, 0, 0), new Vec3(-1, 0, 1).normalize())) {
            var graph = new TrackGraph();
            var axis = direction.x > 0 ? direction : new Vec3(-1, 0, 1);
            var side = new Vec3(-axis.z, 0, axis.x);
            var site = node(graph, level, toe);
            var stem = node(graph, level, toe.subtract(axis.scale(8)));
            graph.connectNodes(level, stem, site, null);
            // A real 48-block switch can have several straight edges before the frog.
            var previous = site;
            for (int length : new int[] {5, 15, 31, 48}) {
                var cut = node(graph, level, toe.add(axis.scale(length)));
                graph.connectNodes(level, previous, cut, null);
                previous = cut;
            }
            var end = toe.add(axis.scale(48)).add(side.scale(6));
            graph.connectNodes(level, site, node(graph, level, end),
                    new BezierConnection(Couple.create(origin, BlockPos.containing(end)),
                            Couple.create(toe, end), Couple.create(direction, direction.scale(-1)),
                            Couple.create(up, up), true, false, TrackMaterial.ANDESITE));
            var fan = SwitchGeometry.find(graph, site);
            require(fan != null, "长岔几何无效");
            var layout = new TurnoutPlacement(graph, fan);
            double last = layout.fork(0) - 1;
            require(last > 15 && last < 34, "心轨未按曲线分离 " + last);
            var sites = layout.positions(0);
            for (var pos : sites) {
                double u = pos.getCenter().subtract(toe).dot(direction);
                require(u >= -1.00001 && u <= last + .00001 && pos.getY() == origin.getY(),
                        "机位越过岔前一格或心轨分开前一格 " + pos);
            }
            for (int sign : new int[] {-1, 1}) {
                double furthest = sites.stream().map(pos -> pos.getCenter().subtract(toe))
                        .filter(v -> v.dot(side) * sign > 0)
                        .mapToDouble(direction::dot).max().orElseThrow();
                require(furthest >= last - 1.45, "外侧机位被截断 " + furthest + " / " + last);
            }
            if (axis.x < 0) continue;
            for (int u = -1; u <= last; u++)
                require(sites.contains(origin.offset(u, 0, -2)), "直股缺失机位 " + u);
            require(!sites.contains(origin.offset(-2, 0, -2))
                    && !sites.contains(origin.offset((int) last + 1, 0, -2))
                    && !sites.contains(origin.offset((int) last, 0, 2)), "允许压轨或越过前界");
            Create.RAILWAYS.putGraphWithDefaultGroup(graph);
            var far = origin.offset((int) last, 0, -2);
            var near = origin.offset(-1, 0, -2);
            try {
                var root = place(level, graph, fan, 0, near, null);
                var follower = place(level, graph, fan, 0, far, near);
                require(follower.follower && follower.turnout() == root.turnout(), "远侧从机未归组");
            } finally {
                level.removeBlock(far, false);
                level.removeBlock(near, false);
                Create.RAILWAYS.removeGraphAndGroup(graph);
            }
        }
        helper.succeed();
    }

    private static void wrench(ServerLevel level, LogicalTurnoutBlockEntity machine) {
        var player = FakePlayerFactory.getMinecraft(level);
        var pos = machine.getBlockPos();
        var state = level.getBlockState(pos);
        var stack = com.simibubi.create.AllItems.WRENCH.asStack();
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var result = ((LogicalTurnoutBlock) state.getBlock()).useItemOn(
                stack, state, level, pos, player, InteractionHand.MAIN_HAND,
                new BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
        require(result == net.minecraft.world.ItemInteractionResult.SUCCESS, "扳手操作未处理");
    }

    private static void crank(
            ServerLevel l,
            TrackGraph graph,
            LogicalTurnoutBlockEntity root,
            LogicalTurnoutBlockEntity slave) {
        var player = FakePlayerFactory.getMinecraft(l);
        var machine = root.turnout().motor;
        var pos = root.getBlockPos();
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        var block = (LogicalTurnoutBlock) l.getBlockState(pos).getBlock();
        Runnable use = () -> block.useWithoutItem(l.getBlockState(pos), l, pos, player, hit);
        player.setItemInHand(
                InteractionHand.MAIN_HAND, new ItemStack(SignalModule.CRANK.getEntry()));
        use.run();
        require(machine.cranked(), "曲柄未插入");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        use.run();
        for (int t = 0; t < 99; t++) {
            if (t % 4 == 0) use.run();
            root.tick();
            graph.tickPoints(true);
            require(slave.stroke == root.stroke && !machine.motor(), "曲柄从动错误");
        }
        require(machine.proof() == TurnoutLogic.Position.REVERSE, "曲柄未转至反位");
        player.setShiftKeyDown(true);
        try {
            use.run();
        } finally {
            player.setShiftKeyDown(false);
        }
        require(!machine.cranked(), "曲柄未拔出");
        machine.command(9);
        for (int i = 0; i < 55; i++) graph.tickPoints(true);
        require(machine.proof() == TurnoutLogic.Position.NORMAL, "拔出后未恢复电动");
        System.out.println("TURNOUT crank insert, hand stroke, follower and withdrawal passed");
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 160)
    public static void trainOnLongEdge(GameTestHelper helper) {
        var g = new TrackGraph();
        var l = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(3, 5, 3));
        var pos = origin.getBottomCenter();
        Create.RAILWAYS.putGraphWithDefaultGroup(g);
        try {
            var stem = node(g, l, pos.add(-160, 0, 0));
            var site = node(g, l, pos);
            var exit = node(g, l, pos.add(160, 0, 0));
            g.connectNodes(l, stem, site, null);
            g.connectNodes(l, site, exit, null);
            g.connectNodes(l, site, node(g, l, pos.add(40, 0, 10)), null);
            var point = LogicalTurnout.install(g, SwitchGeometry.find(g, site), 0, origin, UUID.randomUUID());
            var entry = g.getConnectionsFrom(g.locateNode(stem)).get(g.locateNode(site));
            var lead = carriage(g, entry, 156);
            var tail = carriage(g, entry, 76);
            var train = new Train(UUID.randomUUID(), UUID.randomUUID(), g, List.of(lead, tail),
                    List.of(78), true, 0);
            Create.RAILWAYS.trains.put(train.id, train);
            try {
                for (int step : new int[] {10, -10, 10, 80, -80}) {
                    if (step < 0) tail.travel(l, g, step, lead.getTrailingPoint(), null, 2);
                    lead.travel(l, g, step, null, tail.getLeadingPoint(), 0);
                    if (step > 0) tail.travel(l, g, step, lead.getTrailingPoint(), null, 2);
                    LogicalTurnout.finishTravel();
                    require(!train.derailed && !lead.blocked && !tail.blocked, "长编组通过或折返失败");
                    for (int t = 0; t < 80; t++) g.tickPoints(true);
                    boolean spanning = lead.getLeadingPoint().edge != tail.getTrailingPoint().edge;
                    require(point.isPassing(train.id) == spanning, "跨岔记录异常 " + step + " " + spanning);
                }
                require(point.isPassing(train.id), "停车期间丢失过车记录");
                var tag = new CompoundTag();
                var palette = new DimensionPalette();
                point.write(tag, l.registryAccess(), palette);
                var saved = LogicalTurnout.type().create();
                saved.read(tag, l.registryAccess(), false, palette);
                saved.prunePassing(g);
                require(saved.isPassing(train.id), "读档丢失过车记录");
            } finally {
                Create.RAILWAYS.trains.remove(train.id);
            }
            point.prunePassing(g);
            require(!point.isPassing(train.id), "拆解后过车记录未清除");
            System.out.println("TURNOUT long train, reversal, reload, stop and removal passed");
            helper.succeed();
        } finally {
            Create.RAILWAYS.removeGraphAndGroup(g);
        }
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 160)
    public static void curvedExits(GameTestHelper helper) {
        var origin = helper.absolutePos(new BlockPos(3, 5, 3));
        for (var face : Direction.Plane.HORIZONTAL) {
            var along = Vec3.atLowerCornerOf(face.getNormal());
            checkPaths(helper.getLevel(), origin, along, 0, -6, 6);
            checkPaths(helper.getLevel(), origin, along, 1, -8, 3);
            checkPaths(helper.getLevel(), origin, along, 1, -12, 2, 12);
            checkPaths(helper.getLevel(), origin, along, 1, -12, -4, 4, 12);
            checkPaths(helper.getLevel(), origin, along, 2, -12, -6, 2, 10);
            checkPaths(helper.getLevel(), origin, along, 1, -8, 0, 8, 16);
        }
        helper.succeed();
    }

    private static void checkPaths(
            ServerLevel level, BlockPos origin, Vec3 axis, int normal, int... offsets) {
        var graph = new TrackGraph();
        var pos = origin.getBottomCenter();
        var right = new Vec3(-axis.z, 0, axis.x);
        var up = new Vec3(0, 1, 0);
        String name = axis + " " + Arrays.toString(offsets);
        Create.RAILWAYS.putGraphWithDefaultGroup(graph);
        try {
            var stem = node(graph, level, pos.subtract(axis.scale(15)));
            var site = node(graph, level, pos);
            graph.connectNodes(level, stem, site, null);
            List<TrackNodeLocation> targets = new ArrayList<>();
            // Insert the right exit first. Neither graph iteration nor world axes
            // may decide a tie.
            for (int k = offsets.length - 1; k >= 0; k--) {
                var end = pos.add(axis.scale(40)).add(right.scale(offsets[k]));
                var target = node(graph, level, end);
                targets.addFirst(target);
                graph.connectNodes(
                        level,
                        site,
                        target,
                        offsets[k] == 0
                                ? null
                                : new BezierConnection(
                                        Couple.create(origin, BlockPos.containing(end)),
                                        Couple.create(pos, end),
                                        Couple.create(axis, axis.scale(-1)),
                                        Couple.create(up, up),
                                        true,
                                        false,
                                        TrackMaterial.ANDESITE));
            }
            var shape = SwitchGeometry.find(graph, site);
            require(
                    shape != null && shape.exits().equals(targets) && shape.normal() == normal,
                    "错选定位或左右股 " + name + " " + shape);
            var root = LogicalTurnout.install(graph, shape, 0, origin, UUID.randomUUID());
            for (int k = 1; k < shape.count(); k++) root.register(graph, k, origin.offset(0, 0, k));
            var seed = new TrackGraphLocation();
            seed.graph = graph;
            seed.edge = Couple.create(stem, site);
            seed.position = 5;
            var fork = CreateSurveyRails.capture(seed).forks.values().iterator().next();
            require(
                    fork.normal() == normal
                            && fork.exits().size() == targets.size()
                            && fork.fitted() == (1 << shape.count()) - 1,
                    "测绘错位 " + name);
            var entry =
                    graph.getConnectionsFrom(graph.locateNode(stem)).get(graph.locateNode(site));
            for (int step = 0; step <= targets.size(); step++) {
                int exit = (step + normal) % targets.size();
                if (step != 0)
                    for (int k = 0; k < shape.count(); k++) {
                        boolean reverse = k >= Math.min(exit, normal) && k < Math.max(exit, normal);
                        root.drive(k).motor.command(reverse ? 10 : 9);
                    }
                for (int tick = 0; tick < 120; tick++) graph.tickPoints(true);
                var car = carriage(graph, entry, 12);
                car.travel(level, graph, 8, null, null, 3);
                require(
                        !car.blocked
                                && car.getLeadingPoint()
                                        .node2
                                        .getLocation()
                                        .equals(targets.get(exit)),
                        "实际去向 " + name + " 预期 " + exit);
                car.travel(level, graph, -9, null, null, 3);
                LogicalTurnout.finishTravel();
                require(
                        !car.blocked && !car.train.derailed && car.getTrailingPoint().edge == entry,
                        "倒回岔前 " + name + " " + exit);
            }
            System.out.println(
                    "TURNOUT curved "
                            + name
                            + " normal="
                            + normal
                            + " all exits, return and restore passed");
        } finally {
            Create.RAILWAYS.removeGraphAndGroup(graph);
        }
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 160)
    public static void installedMachines(GameTestHelper helper) {
        var g = new TrackGraph();
        var l = helper.getLevel();
        var origin = helper.absolutePos(new BlockPos(3, 5, 3));
        var pos = origin.getBottomCenter();
        var up = new Vec3(0, 1, 0);
        var east = new Vec3(1, 0, 0);
        var boxes =
                List.of(
                        origin.offset(0, 0, -2),
                        origin.offset(1, 0, -2),
                        origin.offset(2, 0, -2),
                        origin.offset(0, 0, 2),
                        origin.offset(1, 0, 2),
                        origin.offset(-1, 0, 2));
        Create.RAILWAYS.putGraphWithDefaultGroup(g);
        try {
            var stem = node(g, l, pos.add(-15, 0, 0));
            var site = node(g, l, pos);
            g.connectNodes(l, stem, site, null);
            for (int i = -2; i <= 2; i++) {
                var end = pos.add(40, 0, i * 6);
                var target = node(g, l, end);
                g.connectNodes(
                        l,
                        site,
                        target,
                        i == 0
                                ? null
                                : new BezierConnection(
                                        Couple.create(origin, BlockPos.containing(end)),
                                        Couple.create(pos, end),
                                        Couple.create(east, east.scale(-1)),
                                        Couple.create(up, up),
                                        true,
                                        false,
                                        TrackMaterial.ANDESITE));
            }
            var fan = SwitchGeometry.find(g, site);
            require(fan != null && fan.count() == 4 && fan.normal() == 2, "五向几何");
            var seed = new TrackGraphLocation();
            seed.graph = g;
            seed.edge = Couple.create(stem, site);
            seed.position = 5;
            var root = place(l, g, fan, 2, boxes.get(0), null);
            var slave = place(l, g, fan, 2, boxes.get(1), boxes.get(0));
            var second = place(l, g, fan, 1, boxes.get(2), boxes.get(1));
            var secondaryFollower = place(l, g, fan, 1, boxes.get(5), boxes.get(2));
            var c = root.turnout();
            require(
                    secondaryFollower.follower
                            && secondaryFollower.parent.equals(second.getBlockPos())
                            && secondaryFollower.turnout() == second.turnout(),
                    "MASTER 的从机应指向本方向主机");
            require(
                    c.isRoot()
                            && slave.follower
                            && slave.turnout() == c
                            && c.followers.contains(boxes.get(1))
                            && !second.turnout().isRoot(),
                    "主从关系");
            require(
                    c.group().members.size() == 2
                            && g.getPoints(LogicalTurnout.type()).size() == 1
                            && slave.parent.equals(root.getBlockPos())
                            && second.parent.equals(root.getBlockPos()),
                    "从机不应增加 TEP");
            var snapshot = CreateSurveyRails.capture(seed);
            require(
                    snapshot.forks.size() == 1
                            && snapshot.forks.values().iterator().next().fitted() == 6,
                    "测绘丢失主机 " + snapshot.forks);
            require(!c.group().setNormalExit(g, 4).isEmpty() && c.group().normalExit() == 2, "未装齐不能改定位");
            var design = new TurnoutSurveyAcceptance(seed);
            var a = place(l, g, fan, 0, boxes.get(3), boxes.get(2));
            var d = place(l, g, fan, 3, boxes.get(4), boxes.get(3));
            require(
                    c.group().members.size() == 4
                            && g.getPoints(LogicalTurnout.type()).size() == 1
                            && CreateSurveyRails.capture(seed)
                                            .forks
                                            .values()
                                            .iterator()
                                            .next()
                                            .fitted()
                                    == 15,
                    "补装测绘");
            design.update(seed);
            var turnout = LogicalTurnout.at(g, site);
            require(turnout == c.group(), "现场道岔定位");
            second.turnout().motor.singleLock(true);
            require(!turnout.setNormalExit(g, 4).isEmpty() && turnout.normalExit() == 2, "单锁不能改定位");
            second.turnout().motor.singleLock(false);
            wrench(l, slave);
            wrench(l, slave);
            require(turnout.normalExit() == 2, "从机不能改定位");
            root.wrench(java.util.UUID.randomUUID());
            wrench(l, root);
            require(turnout.normalExit() == 2, "首次操作不能替别的玩家确认");
            wrench(l, root);
            require(turnout.normalExit() == 3, "二次操作未改变定位");
            wrench(l, root);
            require(turnout.normalExit() == 3, "确认未复位");
            wrench(l, root);
            require(turnout.normalExit() == 4, "扳手未选下一出口");
            var changed = SwitchGeometry.find(g, site);
            require(changed != null && changed.normal() == 4
                    && CreateSurveyRails.capture(seed).forks.values().iterator().next().normal() == 4,
                    "复测未读取新定位");
            var machines = new PointMachine[fan.count()];
            for (var drive : turnout.members.values()) {
                machines[drive.slot] = drive.motor;
                require(drive.motor.stroke() == (changed.needsReverse(drive.slot, 2) ? PointMachine.END : 0),
                        "改变定位后表示不符 " + drive.slot);
            }
            require(SwitchGeometry.open(machines, changed.normal()) == 2, "改定位不应移动尖轨");
            require(turnout.setNormalExit(g, 2).isEmpty() && SwitchGeometry.find(g, site).normal() == 2,
                    "恢复原定位");
            crank(l, g, root, slave);
            c.motor.command(10);
            d.turnout().motor.command(10);
            for (int i = 0; i < 52; i++) {
                g.tickPoints(true);
                require(slave.stroke == root.stroke && a.stroke == 0 && second.stroke == 0, "从机串动");
            }
            require(c.motor.stroke() == 80 && d.turnout().motor.stroke() == 80, "同侧转换");
            var palette = new DimensionPalette();
            var tag = new CompoundTag();
            c.group().write(tag, l.registryAccess(), palette);
            var recovered = LogicalTurnout.type().create();
            recovered.read(tag, l.registryAccess(), false, palette);
            var invalid = tag.copy();
            var units = invalid.getList("Drives", Tag.TAG_COMPOUND);
            var extra = units.getCompound(0).copy();
            extra.putInt("Slot", 4);
            units.add(extra);
            var isolated = LogicalTurnout.type().create();
            isolated.read(invalid, l.registryAccess(), false, palette);
            require(isolated.drive(4) == null && isolated.fitted() == 15, "越界机位影响正常组");
            require(
                    recovered.fitted() == 15
                            && recovered.rootDrive().followers.equals(c.followers)
                            && recovered.rootDrive().motor.stroke() == 80
                            && recovered.drive(3).motor.stroke() == 80
                            && recovered.drive(1).motor.stroke() == 0
                            && recovered.drive(1).followers.equals(Set.of(boxes.get(5)))
                            && recovered.site.equals(site),
                    "TEP 重读");
            var entry = g.getConnectionsFrom(g.locateNode(stem)).get(g.locateNode(site));
            for (int exit : new int[] {0, 1, 2, 3, 4}) {
                for (var drive : c.group().members.values())
                    drive.motor.command(fan.needsReverse(drive.slot, exit) ? 10 : 9);
                for (int i = 0; i < 120; i++) g.tickPoints(true);
                var car = carriage(g, entry, 12);
                car.travel(l, g, 8, null, null, 3);
                require(
                        !car.blocked
                                && car.getLeadingPoint()
                                        .node2
                                        .getLocation()
                                        .equals(fan.exits().get(exit)),
                        "五向选股 " + exit);
                car.travel(l, g, -9, null, null, 3);
                require(!car.blocked && car.getTrailingPoint().edge == entry, "五向倒退 " + exit);
                LogicalTurnout.finishTravel();
                require(!car.train.derailed, "返程脱轨 " + exit);
            }
            var straight =
                    g.getConnectionsFrom(g.locateNode(site)).get(g.locateNode(fan.exits().get(2)));
            var probe = carriage(g, straight, 4);
            var discarded =
                    TrainDeviceManager.getManager(probe.train)
                            .collectAxlePassages(() -> probe.travel(l, g, -8, null, null, 3));
            require(
                    !discarded.isEmpty() && !c.motor.damaged() && !d.turnout().motor.damaged(),
                    "未提交走行损伤了道岔");
            // Leave the point between two cars. The axle gap must not end this train's passage.
            var lead = carriage(g, entry, 12);
            var tail = carriage(g, entry, 4);
            var pair =
                    new Train(
                            UUID.randomUUID(),
                            UUID.randomUUID(),
                            g,
                            List.of(lead, tail),
                            List.of(6),
                            true,
                            0);
            lead.travel(l, g, 7, null, tail.getLeadingPoint(), 0);
            tail.travel(l, g, 7, lead.getTrailingPoint(), null, 2);
            LogicalTurnout.finishTravel();
            require(
                    !pair.derailed
                            && lead.getTrailingPoint()
                                    .node2
                                    .getLocation()
                                    .equals(fan.exits().get(4))
                            && tail.getLeadingPoint().edge == entry,
                    "两节车未跨骑岔点");
            for (var drive : c.group().members.values()) drive.motor.command(9);
            for (int i = 0; i < 60; i++) g.tickPoints(true);
            require(c.motor.stroke() == 0 && d.turnout().motor.stroke() == 0, "车下变岔测试未回直股");
            lead.travel(l, g, 8, null, tail.getLeadingPoint(), 0);
            tail.travel(l, g, 8, lead.getTrailingPoint(), null, 2);
            LogicalTurnout.finishTravel();
            require(pair.derailed, "轴间空隙导致后车被带向另一股");
            System.out.println(
                    "TURNOUT two carriages straddled the toe; changed exit detected on rear"
                            + " approach");
            l.removeBlock(boxes.get(3), false);
            var incomplete = carriage(g, entry, 12);
            incomplete.travel(l, g, 8, null, null, 3);
            LogicalTurnout.finishTravel();
            require(incomplete.blocked && !incomplete.train.derailed, "缺主机仍放行或误脱轨");
            require(
                    c.group().members.size() == 3 && g.getPoints(LogicalTurnout.type()).size() == 1,
                    "拆除 MASTER");
            var old = c.group();
            l.removeBlock(boxes.get(0), false);
            require(!second.turnout().active(), "ROOT 拆除后仍有表示");
            g.tickPoints(true);
            require(old.fitted() == 0 && !old.check(2, boxes.get(3)).isEmpty(), "拆主机后整组应等待原位补装");
            require(
                    !old.check(1, boxes.get(0)).isEmpty()
                            && !secondaryFollower.connected
                            && !second.connected,
                    "不得在原位置换方向接管");
            var dormant = new CompoundTag();
            old.write(dormant, l.registryAccess(), palette);
            var pending = LogicalTurnout.type().create();
            pending.read(dormant, l.registryAccess(), false, palette);
            require(
                    !pending.active()
                            && pending.fitted() == 0
                            && pending.check(2, boxes.get(0)).isEmpty()
                            && !pending.check(2, boxes.get(3)).isEmpty()
                            && !pending.drive(1).active(),
                    "待补装组读档后误启用");
            var restored = place(l, g, fan, 2, boxes.get(0), null);
            g.tickPoints(true);
            slave.lazyTick();
            require(
                    old == restored.turnout().group()
                            && !c.active()
                            && g.getPoints(LogicalTurnout.type()).size() == 1
                            && restored.turnout().group().members.size() == 3
                            && second.turnout().active()
                            && secondaryFollower.connected
                            && slave.turnout() == restored.turnout(),
                    "重装 ROOT");
            l.removeBlock(boxes.get(2), false);
            require(
                    old.drive(1) == null && !secondaryFollower.connected && old.active(),
                    "只拆 MASTER 时未正确隔离所属从机");
            var replacement = place(l, g, fan, 1, boxes.get(2), boxes.get(0));
            g.tickPoints(true);
            require(
                    secondaryFollower.turnout() == replacement.turnout()
                            && secondaryFollower.connected,
                    "原位置补回 MASTER 失败");
            for (var posToRemove : boxes) l.removeBlock(posToRemove, false);
            require(
                    g.getPoints(LogicalTurnout.type()).isEmpty()
                            && LogicalTurnout.at(g, site) == null,
                    "最后一台拆除后未交还原生轨道");
            System.out.println(
                    "TURNOUT five-way, follower, survey, reload, removal and rebinding passed");
            helper.succeed();
        } catch (Throwable ex) {
            ex.printStackTrace();
            helper.fail(ex.toString());
        } finally {
            for (var b : boxes)
                if (l.getBlockEntity(b) instanceof LogicalTurnoutBlockEntity)
                    l.removeBlock(b, false);
            Create.RAILWAYS.removeGraphAndGroup(g);
        }
    }
}
