package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.design.QingheTurnoutGameTest.carriage;

import cn.kycraft.kuayue.interlocking.design.InterlockingField;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.survey.CreateSurveyRails;
import cn.kycraft.lattice.create.content.train.device.AxleJunction;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.track.*;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

public final class DoubleSlipGameTest {
    private static void require(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    private static TrackBlockEntity track(ServerLevel level, BlockPos pos, TrackShape shape) {
        level.setBlockAndUpdate(pos, AllBlocks.TRACK.getDefaultState()
                .setValue(TrackBlock.SHAPE, shape).setValue(TrackBlock.HAS_BE, true));
        return (TrackBlockEntity) level.getBlockEntity(pos);
    }

    private static Vec3 axis(TrackBlockEntity host) {
        var axis = host.getBlockState().getValue(TrackBlock.SHAPE).getAxes().getFirst();
        return axis.x < 0 ? axis.scale(-1) : axis;
    }

    private static void connect(ServerLevel level, TrackBlockEntity host, BlockPos end, int sign) {
        var other = track(level, end, host.getBlockState().getValue(TrackBlock.SHAPE));
        var origin = host.getBlockPos();
        var axis = axis(host).scale(sign);
        var up = new Vec3(0, 1, 0);
        var curve = new BezierConnection(Couple.create(origin, end),
                Couple.create(origin.getBottomCenter().add(axis.scale(.5)),
                        end.getBottomCenter().subtract(axis.scale(.5))),
                Couple.create(axis.normalize(), axis.normalize().scale(-1)), Couple.create(up, up),
                true, false, TrackMaterial.ANDESITE);
        host.addConnection(curve);
        other.addConnection(curve.secondary());
    }

    private static LogicalTurnoutBlockEntity install(ServerLevel level, BlockPos center, BlockPos pos, int sign) {
        var player = FakePlayerFactory.getMinecraft(level);
        var stack = new ItemStack(SignalModule.LOGICAL_TURNOUT.getBlock().getEntry(), 2);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var item = (TurnoutItem) stack.getItem();
        for (var click : List.of(center, pos)) {
            var hit = new BlockHitResult(click.getCenter().add(.43 * sign, 0, 0), Direction.UP, click, false);
            var result = item.onItemUseFirst(stack, new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
            require(result.consumesAction(), "转辙机未安装 " + click);
        }
        return (LogicalTurnoutBlockEntity) level.getBlockEntity(pos);
    }

    private static TrackEdge entry(TrackGraph graph, SwitchGeometry end, int exit) {
        return graph.getConnectionsFrom(graph.locateNode(end.exits().get(exit)))
                .get(graph.locateNode(end.site()));
    }

    private static void blocked(ServerLevel level, TrackGraph graph, SwitchGeometry end, int exit) {
        var edge = entry(graph, end, exit);
        var car = carriage(graph, edge, edge.getLength() - 3);
        car.travel(level, graph, 7, null, null, 3);
        require(car.blocked && car.getLeadingPoint().edge == edge, "未开通的入口仍放行");
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 120)
    public static void doubleSlip(GameTestHelper helper) {
        verify(helper.getLevel(), helper.absolutePos(new BlockPos(3, 17, 3)), TrackShape.XO);
        verify(helper.getLevel(), helper.absolutePos(new BlockPos(3, 23, 3)), TrackShape.PD);
        helper.succeed();
    }

    private static void verify(ServerLevel level, BlockPos center, TrackShape shape) {
        var host = track(level, center, shape);
        var axis = axis(host);
        var side = new Vec3(-axis.z, 0, axis.x);
        var blocks = new ArrayList<BlockPos>();
        blocks.add(center);
        try {
            for (int sign : new int[]{-1, 1})
                for (int z : new int[]{-5, 5}) {
                    var end = BlockPos.containing(center.getBottomCenter()
                            .add(axis.scale(sign * 14)).add(side.scale(z)));
                    blocks.add(end);
                    connect(level, host, end, sign);
                }
            var graph = TrackPropagator.onRailAdded(level, center, host.getBlockState());
            require(graph != null, "交分道岔未入图");
            var west = new TrackNodeLocation(center.getBottomCenter().subtract(axis.scale(.5))).in(level.dimension());
            var east = new TrackNodeLocation(center.getBottomCenter().add(axis.scale(.5))).in(level.dimension());
            var first = SwitchGeometry.find(graph, west);
            var second = SwitchGeometry.find(graph, east);
            require(first != null && second != null, "未生成两端岔尖");
            require(DoubleSlip.matches(level, graph, first), "四条曲线未识别");
            // A stale graph alone must not activate a double slip.
            var one = host.getConnections().keySet().iterator().next();
            var arm = host.getConnections().remove(one);
            require(!DoubleSlip.matches(level, graph, first), "仅三条曲线时误判");
            host.getConnections().put(one, arm);
            require(LogicalTurnout.at(graph, west) == null && LogicalTurnout.at(graph, east) == null,
                    "未安装时不应接管选路");
            var left = DoubleSlip.positions(level, graph, first, 0).iterator().next();
            var right = DoubleSlip.positions(level, graph, second, 0).iterator().next();
            var leftFrog = BlockPos.containing(center.getBottomCenter().subtract(side.scale(2)));
            var rightFrog = BlockPos.containing(center.getBottomCenter().add(side.scale(2)));
            blocks.addAll(List.of(left, leftFrog, right, rightFrog));
            var a = install(level, center, left, -1).turnout();
            require(a.group().doubleSlip() && !a.active() && a.group().fitted() == 0,
                    "首台转辙机未识别复式交分或误报装齐");
            blocked(level, graph, second, 0);
            var heart = install(level, left, leftFrog, -1);
            require(heart.follower && heart.turnout() == a && a.active(), "心轨机未随尖轨机归组");
            var b = install(level, center, right, 1).turnout();
            require(a != b && !b.active(), "两端未独立控制");
            blocked(level, graph, first, 0);
            var otherHeart = install(level, right, rightFrog, 1);
            require(otherHeart.follower && otherHeart.turnout() == b && b.active(), "对端心轨机未安装");
            var seed = new TrackGraphLocation();
            seed.graph = graph;
            seed.edge = Couple.create(west, east);
            seed.position = .25;
            var map = CreateSurveyRails.capture(seed);
            require(map.forks.size() == 2 && map.forks.values().stream().allMatch(f -> f.fitted() == 1),
                    "测绘未得到两组独立转辙设备");
            for (int mode : new int[]{0, 1, 3, 2, 0}) {
                int l = mode & 1, r = mode >> 1;
                a.motor.command(9 + l);
                b.motor.command(9 + r);
                for (int tick = 0; tick < 60; tick++) graph.tickPoints(true);
                require(a.motor.stroke() == l * PointMachine.END && b.motor.stroke() == r * PointMachine.END
                        && heart.stroke == a.motor.stroke() && otherHeart.stroke == b.motor.stroke(),
                        "尖轨机和心轨机未联动 " + mode);
                for (var end : List.of(first, second)) {
                    var other = end == first ? second : first;
                    int in = (end == first ? l : r) ^ end.normal();
                    int out = (end == first ? r : l) ^ other.normal();
                    var entry = entry(graph, end, in);
                    var car = carriage(graph, entry, entry.getLength() - 3);
                    car.travel(level, graph, 9, null, null, 3);
                    LogicalTurnout.finishTravel();
                    require(!car.blocked && !car.train.derailed
                            && car.getLeadingPoint().node2.getLocation().equals(other.exits().get(out)),
                            "选路错误 " + end.site() + " / " + in + " 模式 " + mode);
                    require(a.group().passingCount() == 0 && b.group().passingCount() == 0,
                            "尾轴离岔后仍占用");
                    car.travel(level, graph, -9, null, null, 3);
                    LogicalTurnout.finishTravel();
                    require(!car.blocked && !car.train.derailed && car.getTrailingPoint().edge == entry,
                            "未原路倒回");
                    blocked(level, graph, end, in ^ 1);
                }
            }
            var approach = entry(graph, first, first.normal());
            var paused = carriage(graph, approach, approach.getLength() - 3);
            paused.travel(level, graph, 3.5, null, null, 3);
            require(a.group().isPassing(paused.train.id), "前轴未登记占用");
            b.motor.command(10);
            for (int tick = 0; tick < 60; tick++) graph.tickPoints(true);
            require(b.motor.proof() == TurnoutLogic.Position.NORMAL
                    && !b.group().setNormalExit(graph, second.normal() ^ 1).isEmpty(),
                    "车轮在共用岔心时允许扳动另一端");
            paused.travel(level, graph, 6, null, null, 3);
            require(!paused.blocked && a.group().passingCount() == 0 && b.group().passingCount() == 0,
                    "共用岔心出清失败");

            var frog = heart.actuator(a);
            require(frog != a.motor, "尖、心轨动作机共用了行程");
            frog.singleLock(true);
            InterlockingField.writePointCommand(a, 10);
            for (int i = 0; i < 15; i++) graph.tickPoints(true);
            blocked(level, graph, second, second.normal());
            for (int i = 0; i < 45; i++) graph.tickPoints(true);
            require(a.motor.proof() == TurnoutLogic.Position.REVERSE && frog.proof() == TurnoutLogic.Position.NORMAL
                    && InterlockingField.readPointFeedback(a).position() == TurnoutLogic.Position.UNKNOWN, "心轨未到位却有表示");
            blocked(level, graph, second, second.normal());
            var palette = new DimensionPalette();
            var tag = new net.minecraft.nbt.CompoundTag();
            a.group().write(tag, level.registryAccess(), palette);
            var restored = LogicalTurnout.type().create();
            restored.read(tag, level.registryAccess(), false, palette);
            require(restored.doubleSlip() && restored.rootDrive().actuator(true).proof() == TurnoutLogic.Position.NORMAL
                    && restored.rootDrive().contacts().position() == TurnoutLogic.Position.UNKNOWN, "心轨存档丢失");
            frog.singleLock(false);
            for (int i = 0; i < 60; i++) graph.tickPoints(true);
            require(a.contacts().position() == TurnoutLogic.Position.REVERSE, "心轨恢复后仍失表示");
            level.removeBlock(leftFrog, false);
            require(!a.active(), "拆心轨机后仍有表示");
            blocked(level, graph, second, second.normal());
            install(level, left, leftFrog, -1);
            require(a.active(), "补装失败");
            require(a.contacts().position() == TurnoutLogic.Position.UNKNOWN, "补装不能伪造同位表示");
            a.motor.command(10);
            for (int i = 0; i < 60; i++) graph.tickPoints(true);
            require(a.contacts().position() == TurnoutLogic.Position.REVERSE, "补装心轨机不能联动");
            level.removeBlock(left, false);
            blocked(level, graph, second, second.normal());
            var replaced = install(level, center, left, -1).turnout();
            require(replaced.active() && replaced.actuator(true).proof() == TurnoutLogic.Position.REVERSE
                    && replaced.contacts().position() == TurnoutLogic.Position.UNKNOWN,
                    "补装尖轨机不应复位原心轨机");
            for (var pos : List.of(leftFrog, left, rightFrog, right)) level.removeBlock(pos, false);
            require(AxleJunction.Index.get(graph, west) == null && AxleJunction.Index.get(graph, east) == null,
                    "拆机后仍接管选路");
            System.out.println("SLIP four machines, four paths in both directions, reverse travel, loss of proof and refit passed");
        } finally {
            for (var pos : blocks.reversed()) level.removeBlock(pos, false);
        }
    }
}
