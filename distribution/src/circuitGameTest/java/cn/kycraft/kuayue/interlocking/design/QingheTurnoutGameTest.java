package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayPlant.Kind;
import static cn.kycraft.kuayue.interlocking.signal.SignalModule.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiEquipment;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlan;
import cn.kycraft.kuayue.interlocking.cbi.CbiPlanCodec;
import cn.kycraft.kuayue.interlocking.cbi.CbiWorld;
import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.circuit.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;
import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import com.simibubi.create.*;
import com.simibubi.create.content.trains.entity.*;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;
import com.simibubi.create.content.trains.track.*;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.nio.file.*;
import java.util.*;

/** Rebuild Qinghe from the supplied drawing. No loopback outputs or trial inputs. */
public final class QingheTurnoutGameTest {
    private final TrackGraph graph = new TrackGraph();
    private final Map<String, TrackEdge> rails = new HashMap<>();
    private final Map<String, LogicalTurnout> drives = new TreeMap<>();
    private final List<String> log = new ArrayList<>();
    private RelayPlant plant;
    private RelayPlant.Unit desk;
    private List<SwitchZones.SwitchZone> zones;
    private ConfiguredSignal x;
    private ServerLevel level;
    private BlockPos contenderHost;
    private final Vec3 east = new Vec3(1, 0, 0), up = new Vec3(0, 1, 0);

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void onlyServerThreadOwnsRailwayStore(GameTestHelper helper) throws Exception {
        var manager = cn.kycraft.lattice.Lattice.getBean(
                cn.kycraft.lattice.create.content.train.graph.RailwayManager.class);
        var data = manager.getData();
        var source = new TrackGraph();
        var target = new TrackGraph();
        var detached = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            source.transferAll(target);
            try {
                manager.getData();
                return false;
            } catch (IllegalStateException expected) {
                return true;
            }
        });
        check(detached.get(5, java.util.concurrent.TimeUnit.SECONDS), "非服务器线程读到存档");
        check(!data.extraData.containsKey(source.id) && !data.extraData.containsKey(target.id),
                "非服务器图写入了存档");
        helper.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 600)
    public static void qingheReceive(GameTestHelper helper) {
        exercise(helper, Scenario.RECEIVE);
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 600)
    public static void qingheDisconnected(GameTestHelper helper) {
        exercise(helper, Scenario.DISCONNECTED);
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 600)
    public static void qingheDoubleYellowLoss(GameTestHelper helper) {
        exercise(helper, Scenario.SECOND_YELLOW);
    }

    @PrefixGameTestTemplate(false)
    @GameTest(batch = "relay_drawing", templateNamespace = "kuayue", template = "circuit_probe",
            timeoutTicks = 240)
    public static void fieldTesterReadsOnlyTheClickedMachine(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var program = Station6502.generate(station(),
                TemplateLibrary.builtin(level.getServer().getResourceManager()).values()).project();
        var plan = new RelayPlan(program);
        var world = RelayWorld.get(level);
        var here = new RelayPlant(UUID.randomUUID(), "现场甲", "minecraft:overworld", plan);
        var other = new RelayPlant(UUID.randomUUID(), "图纸乙", "minecraft:overworld", plan);
        world.plants.put(here.id, here);
        world.plants.put(other.id, other);
        var pos = helper.absolutePos(new BlockPos(1, 1, 1));
        var player = cn.kycraft.kuayue.GameTestPlayers.player(helper, "tester", pos.south());
        var hand = InteractionHand.MAIN_HAND;
        var paper = new ItemStack(RelayEquipment.indoor);
        CustomData.update(DataComponents.CUSTOM_DATA, paper, tag -> tag.putUUID("Station", other.id));
        var meter = BuiltInRegistries.ITEM.get(ResourceLocation.parse("kuayue:vehicle_tester")).getDefaultInstance();
        var rack = RelayEquipment.blocks.get(Kind.RACK);
        var hit = new BlockHitResult(pos.getCenter(), Direction.SOUTH, pos, false);
        try {
            player.setItemInHand(hand, paper);
            paper.use(level, player, hand);
            int menu = player.containerMenu.containerId;
            var drawing = RelayMenu.dispatch(player, new RelayMenu.Action(menu, ""));
            check(drawing != null && drawing.getString("Name").equals("图纸乙")
                    && drawing.contains("Design") && drawing.contains("Definition"), "纸图缺设计");
            for (var key : List.of("Up", "Installed", "Panels", "Status", "Error"))
                check(!drawing.contains(key), "纸图泄漏现场状态 " + key);
            check(RelayMenu.dispatch(player, new RelayMenu.Action(menu, "?")) == null, "纸图轮询");
            player.setItemInHand(hand, meter);
            check(RelayMenu.dispatch(player, new RelayMenu.Action(menu, "")) == null, "丢弃图纸后仍可读");
            player.closeContainer();
            var unit = here.install(Kind.RACK, pos, Direction.SOUTH, 2, 3);
            for (int x = 0; x < 2; x++) for (int y = 0; y < 3; y++)
                level.setBlockAndUpdate(unit.at(x,y), rack.defaultBlockState());
            check(meter.is(RelayEquipment.TESTERS), "调试仪物品标签");
            check(player.gameMode.useItemOn(player, level, meter, hand, hit).consumesAction(),
                    "调试仪右键未交给柜体");
            int live = player.containerMenu.containerId;
            var view = RelayMenu.dispatch(player, new RelayMenu.Action(live, ""));
            check(view != null && view.getString("Name").equals("现场甲")
                    && view.getString("Mode").equals("tester") && view.contains("Up")
                    && view.contains("Installed") && view.contains("Status"), "调试仪未读取现场");
            check(RelayMenu.dispatch(player, new RelayMenu.Action(menu, "?")) == null, "旧会话");
            var terminal = plan.terminals.getFirst();
            check(RelayMenu.dispatch(player, new RelayMenu.Action(live, "+" + terminal)) == null
                    && here.bindings.isEmpty(), "调试仪接线");
            var poll = new RelayMenu.Action(live, "?");
            check(RelayMenu.dispatch(player, poll) != null, "现场轮询");
            var socket = here.insert(unit, plan.rackSockets.get(unit.number()).getFirst().type());
            long now = level.getGameTime();
            here.tick(now);
            var refreshed = RelayMenu.dispatch(player, poll);
            check(here.indicationsChanged(now) && !here.indicationsChanged(now + 1), "现场变化时刻");
            check(refreshed != null && !refreshed.contains("Design") && !refreshed.contains("Definition")
                    && refreshed.contains("Status") && refreshed.contains("Panels") && refreshed.contains("Error")
                    && java.util.BitSet.valueOf(refreshed.getLongArray("Installed")).get(socket.index()),
                    "现场刷新未显示刚插入的继电器");
            player.setPos(pos.getCenter().add(10, 0, 0));
            check(RelayMenu.dispatch(player, poll) == null, "超距仍能读取");
            player.setPos(pos.getCenter());
            player.setItemInHand(hand, paper);
            check(RelayMenu.dispatch(player, poll) == null, "收起调试仪后仍能读取");
            player.setItemInHand(hand, meter);
            level.removeBlock(pos, false);
            check(RelayMenu.dispatch(player, poll) == null, "拆除后仍能读取");
            level.setBlockAndUpdate(pos, rack.defaultBlockState());
            here.install(Kind.RACK, pos, Direction.SOUTH, 2, 3);
            check(RelayMenu.dispatch(player, poll) == null, "原调试会话跟随同址换装的柜体");
        } finally {
            player.closeContainer();
            world.plants.remove(here.id);
            world.plants.remove(other.id);
        }
        helper.succeed();
    }

    /** A sleeping CBI keeps ticking. Manual wire ends never migrate to a replacement frame. */
    @PrefixGameTestTemplate(false)
    // The stored survey shares Qinghe's physical identities. Run in a separate batch so that
    // this host cannot issue stop commands during the independent reception tests.
    @GameTest(batch = "remote_interlocking", templateNamespace = "kuayue", template = "circuit_probe",
            timeoutTicks = 300)
    public static void sleepingCbiAndFrameReplacement(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var frame = helper.absolutePos(new BlockPos(1, 1, 1));
        var host = frame.east(1024).atY(level.getMaxBuildHeight() - 8);
        var model = BuiltInRegistries.BLOCK.get(CbiEquipment.DISTRIBUTION_FRAME_ID).defaultBlockState();
        var plan = CbiPlan.compile(station(), "清河");
        check(level.isEmptyBlock(host) && level.isEmptyBlock(frame), "测试位置被占用");
        level.setBlockAndUpdate(host, CbiEquipment.BLOCK.defaultBlockState());
        level.setBlockAndUpdate(frame, model);
        try {
            var device = (CbiEquipment.CbiInterlockingBlockEntity) level.getBlockEntity(host);
            check(device != null && device.linkFrame(frame), "远处分线盘接线失败");
            var cbi = CbiWorld.get(level).install(level, host, plan);
            // getChunk's temporary ticket expires. No force-load ticket is held by this test.
            helper.runAfterDelay(80, () -> {
                try {
                    check(!level.hasChunkAt(host), "联锁机区块未卸载");
                    check(cbi.hostOnline(), "远处联锁机随区块停机");
                    long tick = cbi.engine.tickCount();
                    helper.runAfterDelay(8, () -> {
                        try {
                            check(!level.hasChunkAt(host) && cbi.engine.tickCount() > tick,
                                    "休眠区块中的联锁没有继续运行");
                            level.removeBlock(frame, false);
                            level.setBlockAndUpdate(frame, model);
                            FieldControl.refresh(level, level.getGameTime());
                            check(!cbi.hostOnline() && WireIndex.wired(level, host).isEmpty(),
                                    "远处同址换盘继承旧接线");
                            check(!level.hasChunkAt(host), "拆线意外常载了远处主机");
                            level.getChunkAt(host);
                            var restored = (CbiEquipment.CbiInterlockingBlockEntity) level.getBlockEntity(host);
                            check(restored != null && restored.activeFrames().isEmpty(), "主机加载后旧线复活");
                            check(restored.linkFrame(frame), "新分线盘无法接线");
                            FieldControl.refresh(level, level.getGameTime());
                            check(cbi.hostOnline(), "重接后主机未恢复");
                            helper.succeed();
                        } finally {
                            level.removeBlock(host, false);
                            level.removeBlock(frame, false);
                        }
                    });
                } catch (RuntimeException | Error failure) {
                    level.removeBlock(host, false);
                    level.removeBlock(frame, false);
                    throw failure;
                }
            });
        } catch (RuntimeException | Error failure) {
            level.removeBlock(host, false);
            level.removeBlock(frame, false);
            throw failure;
        }
    }

    private enum Scenario { RECEIVE, DISCONNECTED, SECOND_YELLOW }

    private static void exercise(GameTestHelper helper, Scenario scenario) {
        var t = new QingheTurnoutGameTest();
        t.level = helper.getLevel();
        t.contenderHost = helper.absolutePos(new BlockPos(6, 1, 1));
        try {
            t.run(scenario);
            if (scenario == Scenario.RECEIVE) {
                t.alarm();
                t.wheelFaults();
            }
            helper.succeed();
        } catch (Throwable ex) {
            ex.printStackTrace();
            helper.fail(ex.toString());
        } finally {
            try {
                Files.write(
                        Path.of(switch (scenario) {
                            case RECEIVE -> "qinghe-turnout.tsv";
                            case DISCONNECTED -> "qinghe-disconnected.tsv";
                            case SECOND_YELLOW -> "qinghe-lamp-loss.tsv";
                        }),
                        t.log);
            } catch (Exception ignored) {
            }
            if (t.plant != null) {
                t.plant.field.control.close();
                RelayWorld.get(t.level).plants.remove(t.plant.id);
            }
            Create.RAILWAYS.removeGraphAndGroup(t.graph);
        }
    }

    private static void check(boolean b, String why) {
        if (!b) throw new IllegalStateException(why);
    }

    private TrackNodeLocation.DiscoveredLocation node(Vec3 p) {
        var n =
                new TrackNodeLocation.DiscoveredLocation(level, p)
                        .withNormal(up)
                        .materialA(TrackMaterial.ANDESITE);
        graph.createNodeIfAbsent(n);
        return n;
    }

    private TrackEdge connect(Vec3 a, Vec3 b, Vec3 start, Vec3 end, boolean curve) {
        var left = node(a);
        var right = node(b);
        var turn =
                curve
                        ? new BezierConnection(
                                Couple.create(BlockPos.containing(a), BlockPos.containing(b)),
                                Couple.create(a, b),
                                Couple.create(start, end.scale(-1)),
                                Couple.create(up, up),
                                true,
                                false,
                                TrackMaterial.ANDESITE)
                        : null;
        graph.connectNodes(level, left, right, turn);
        return graph.getConnectionsFrom(graph.locateNode(left)).get(graph.locateNode(right));
    }

    private void track(SurveyRails.Rail rail) {
        var a = rail.shape().getFirst();
        var b = rail.shape().getLast();
        if (a.x == 0) a = a.add(-60, 0, 0);
        if (b.x == 1420) b = b.add(60, 0, 0);
        // The paper uses straight chords. Keep the crossover joints on those chords,
        // and the tangents at both switch toes parallel to the main lines.
        if (a.z != b.z && Math.abs(a.z) == 38 && Math.abs(b.z) == 38) {
            var l = a.lerp(b, .25);
            var r = a.lerp(b, .75);
            var dir = b.subtract(a).normalize();
            connect(a, l, east, dir, true);
            connect(r, b, dir, east, true);
            rails.put(rail.edge(), connect(l, r, dir, dir, false));
        } else rails.put(rail.edge(), connect(a, b, east, east, a.z != b.z));
    }

    private <T extends SingleBlockEntityEdgePoint> T attach(
            EdgePointType<T> type, SurveyRails.Point p, boolean forward) {
        var edge = rails.get(p.edge());
        var t = type.create();
        t.setId(UUID.randomUUID());
        t.blockEntityPos = BlockPos.containing(p.xyz());
        t.blockEntityDimension = level.dimension();
        double at = edge.node1.getLocation().getLocation().distanceTo(p.xyz());
        var nodes = Couple.create(edge.node1.getLocation(), edge.node2.getLocation());
        t.setLocation(forward ? nodes : nodes.swap(), forward ? at : edge.getLength() - at);
        graph.addPoint(type, t);
        return t;
    }

    private void press(String label, int tick) {
        var b = plant.plan.panels.getFirst();
        var sf = PanelSurface.of(desk, b);
        var xy =
                b.fixtures().stream()
                        .filter(f -> b.elements().get(f.element()).name().equals(label))
                        .findFirst()
                        .orElseThrow()
                        .pos();
        var actual =
                plant.press(
                        desk,
                        Vec3.atLowerCornerOf(desk.origin())
                                .add(sf.x(xy.x()), 1 - sf.y(xy.y()), PanelSurface.FRONT),
                        tick);
        check(label.equals(actual), "TD5 " + label + " -> " + actual);
    }

    public static Carriage carriage(TrackGraph graph, TrackEdge edge, double head) {
        var a = new TravellingPoint(edge.node1, edge.node2, edge, head, false);
        var b = new TravellingPoint(edge.node1, edge.node2, edge, head - 2, false);
        var bogey = new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, new CompoundTag(), a, b);
        var car =
                new Carriage(bogey, null, 0) {
                    @Override
                    public void manageEntities(Level l) {} // No rendered contraption body.
                };
        new Train(UUID.randomUUID(), UUID.randomUUID(), graph, List.of(car), List.of(), true, 0);
        return car;
    }

    private void alarm() {
        var b = plant.plan.panels.getFirst();
        String west = Td5Layout.elementId(b.area(), b.area(), zones.getFirst().id() + " DSD");
        String east = Td5Layout.elementId(b.area(), b.area(), zones.getLast().id() + " DSD");
        String key = Td5Layout.elementId(b.area(), b.area(), zones.getFirst().id() + " DSA");
        var chimes = new ArrayList<Integer>();
        for (int t = 1200; t < 1380; t++) {
            switch (t) {
                case 1200, 1260 -> x.filaments.set("H", Filaments.Fault.MAIN);
                case 1258, 1360 -> x.filaments.set("H", Filaments.Fault.NORMAL);
                case 1334, 1370 -> press(b.elements().get(key).name(), t);
            }
            plant.tick(t);
            check(plant.sim.fault.isEmpty(), plant.sim.fault);
            if (plant.bellDue(desk, t)) chimes.add(t);
            check(x.levels().getOrDefault("H", 0) >= 30, "副灯丝未接替主灯丝 " + t);
            check(!plant.lights(desk).containsKey(east), "跨咽喉误报 " + t);
            check(
                    plant.lights(desk).getOrDefault(west, 0) == (t >= 1320 && t < 1361 ? 2 : 0),
                    "DSJ 缓吸或复原 " + t);
            check(
                    plant.bells(desk).contains(key)
                            == (t >= 1320 && t < 1334 || t >= 1361 && t < 1370),
                    "断丝电铃 " + t);
        }
        check(chimes.equals(List.of(1320, 1332, 1361)), "电铃节奏 " + chimes);
        System.out.println("QINGHE DSJ +60, DSA mute, restore, chimes " + chimes);
    }

    private void wheelFaults() {
        // Approach the reversed 17 from the straight track with a negative displacement.
        var machine = drives.get("17").rootDrive().motor;
        var back = carriage(graph, rails.get("17_4"), 4);
        back.travel(level, graph, -8, null, null, 3);
        LogicalTurnout.finishTravel();
        check(
                !back.blocked && !back.train.derailed && machine.damaged() && machine.stroke() == 0,
                "顺向挤岔");
        machine.crank(true);
        machine.repair();
        for (int i = 0; i < 18; i++) {
            machine.turnHandle(true);
            graph.tickPoints(true);
        }
        check(machine.stroke() > 0 && machine.stroke() < 80, "手摇未离开端位");
        var front = carriage(graph, rails.get("15_17"), 118);
        front.travel(level, graph, 6, null, null, 3);
        check(front.blocked && !front.train.derailed, "换边过程中提前提交事故");
        LogicalTurnout.finishTravel();
        check(front.train.derailed, "尖轨中途未脱轨");
        System.out.println("QINGHE trailing run-through, crank and facing derailment passed");
    }

    private void buildTrack(InterlockingProject p) {
        var sheet = p.sheets.getFirst().map();
        Create.RAILWAYS.putGraphWithDefaultGroup(graph);
        sheet.rails.forEach(this::track);
        for (var g : sheet.gates) {
            ConfiguredSignal signal =
                    g.kind() == SurveyRails.SignalKind.ENTRY
                            ? attach(
                                    STATION_ENTRY.getEdgePoint().getEntry(), g.point(), g.forward())
                            : attach(
                                    STATION_EXIT.getEdgePoint().getEntry(), g.point(), g.forward());
            if (g.terminal() != null) {
                var terminal = TERMINAL.getEntry().create();
                terminal.setId(g.terminal().id());
                terminal.setLocation(signal.edgeLocation, signal.position);
                graph.addPoint(TERMINAL.getEntry(), terminal);
            }
            if (g.configuration() != null) signal.configuration(g.configuration());
            if (g.number().equals("X")) x = signal;
        }
        for (var j : sheet.insulators) attach(INSULATOR.getEdgePoint().getEntry(), j.point(), true);
        for (var id : p.plan.of(InterlockingPlan.Kind.POINTS)) {
            var pos = p.plan.devices.get(id).point();
            var shape = SwitchGeometry.find(graph, new TrackNodeLocation(pos).in(level));
            check(shape != null, "岔点 " + pos);
            drives.put(
                    p.name(id).replace("号岔", ""),
                    LogicalTurnout.install(
                            graph, shape, 0, BlockPos.containing(pos), UUID.randomUUID()));
        }
        graph.tickPoints(true);
        graph.tickPoints(false);
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 600)
    public static void qingheCbiReceive(GameTestHelper helper) throws Exception {
        var t = new QingheTurnoutGameTest();
        t.level = helper.getLevel();
        t.contenderHost = helper.absolutePos(new BlockPos(6, 1, 1));
        var host = helper.absolutePos(new BlockPos(1, 1, 1));
        var frame = host.east();
        try {
            t.level.setBlockAndUpdate(host, CbiEquipment.BLOCK.defaultBlockState());
            t.level.setBlockAndUpdate(frame, BuiltInRegistries.BLOCK
                    .get(CbiEquipment.DISTRIBUTION_FRAME_ID).defaultBlockState());
            t.runCbi(host, frame);
            helper.succeed();
        } finally {
            CbiWorld.get(t.level).removeAt(host);
            t.level.removeBlock(host, false);
            t.level.removeBlock(frame, false);
            Create.RAILWAYS.removeGraphAndGroup(t.graph);
        }
    }

    private void exerciseContender(CbiPlan plan, int tick, Runnable firstStillSafe) {
        var world = CbiWorld.get(level);
        var other = contenderHost;
        var frame = other.east();
        check(world.plantAt(other) == null, "测试位置已有联锁机");
        check(!CbiEquipment.CbiInterlockingBlockEntity.isDistributionFrame(level, frame),
                "第二台测试分线盘位置已占用");
        level.setBlockAndUpdate(other, CbiEquipment.BLOCK.defaultBlockState());
        try {
            var be = level.getBlockEntity(other);
            check(be instanceof CbiEquipment.CbiInterlockingBlockEntity,
                    "第二台不是联锁机实体");
            var host = (CbiEquipment.CbiInterlockingBlockEntity) be;
            check(host.activeFrames().isEmpty(), "第二台初始仍与分线盘邻接");
            var second = world.install(level, other, plan);
            check(world.plantAt(other) == second, "离线装机未保留第二台计划");
            CbiWorld.tickLevel(level, tick);
            check(!second.hostOnline(), "未接分线盘的第二台取得了输出");
            firstStillSafe.run();

            level.setBlockAndUpdate(frame, BuiltInRegistries.BLOCK
                    .get(CbiEquipment.DISTRIBUTION_FRAME_ID).defaultBlockState());
            check(host.activeFrames().contains(frame), "第二台未自动发现邻接分线盘");
            // Complete both field connections before the next drive cycle. The two machines
            // may contradict each other once driven, so do not assume a winning lamp aspect.
            FieldControl.refresh(level, tick + 1);
            check(second.hostOnline() && second.field.duplicate().isPresent(),
                    "第二台应继续在线并提示重复接线");
            firstStillSafe.run();
            var replacement = world.install(level, other, plan);
            FieldControl.refresh(level, tick + 2);
            check(world.plantAt(other) == replacement && replacement.hostOnline()
                            && replacement.field.duplicate().isPresent(),
                    "已有分线盘时应允许重复装机并提示");
            firstStillSafe.run();
        } finally {
            level.removeBlock(other, false);
            level.removeBlock(frame, false);
            world.removeAt(other);
            CbiWorld.tickLevel(level, tick + 2);
            firstStillSafe.run();
        }
    }

    private void runCbi(BlockPos host, BlockPos frame) throws Exception {
        var p = station();
        buildTrack(p);
        var plan = CbiPlanCodec.decodeBytes(CbiPlanCodec.encodeBytes(CbiPlan.compile(p, "清河")));
        var route = plan.table().routes().values().stream()
                .filter(r -> r.name().equals("接车 X → S3")).findFirst().orElseThrow();
        var cbi = CbiWorld.get(level).install(level, host, plan);
        var console = UUID.randomUUID();
        var car = carriage(graph, rails.get("WS_9"), 44);
        var bogey = new BogeyCircuitConnectorDevice(TrainDeviceManager.getManager(car.train));
        var index = new FieldIndex(plan.dimension());
        var motor = drives.get("17").rootDrive().motor;
        var start = route.startPort().signalId();
        var point = plan.table().points().values().stream().filter(e -> e.name().equals("17号岔"))
                .findFirst().orElseThrow();
        var zone = plan.table().zones().stream().filter(z -> z.forkIds().contains(point.forkId()))
                .findFirst().orElseThrow();
        var ca = new StandardPorts.PointPort(point.area(),point.forkId(),StandardPorts.Role.CA);
        int opened = -1;
        boolean moved = false, entered = false, stopped = false;
        for (int tick = 0; tick < 780; tick++) {
            graph.tickPoints(true);
            index.segments.values().forEach(TrackCircuitSegment::onEarlyGlobalTick);
            bogey.earlyTick(level);
            if (opened >= 0 && tick > opened + 20 && !entered) {
                car.travel(level, graph, 1, null, null, 3);
                LogicalTurnout.finishTravel();
                check(!car.blocked && !car.train.derailed, "CBI 接车轮对受阻");
            }
            bogey.tick(level);
            if (tick == 70 || tick == 200) {
                var prefix = zone.port(tick == 70 ? StandardPorts.Role.ZFA : StandardPorts.Role.ZDA);
                var result = cbi.pressComboPorts(console,prefix,ca,tick,false);
                check(result.accepted(), "CBI 总定总反未受理 " + result.message());
            }
            if (tick == 190 || tick == 320) {
                boolean normal = tick == 320;
                var position = normal ? TurnoutLogic.Position.NORMAL : TurnoutLogic.Position.REVERSE;
                var returned = cbi.telemetrySnapshot().points().stream()
                        .filter(v -> v.forkId().equals(point.forkId())).findFirst().orElseThrow();
                check(motor.proof() == position && !motor.moving(), "17 号岔实际未到位 " + motor.proof());
                check(returned.online() && returned.valid() == LogicGraph.Value.ON
                                && returned.position().name().equals(position.name()),
                        "操表道岔反馈不符 " + returned);
                System.out.println("QINGHE CBI 17 " + position + " motor and telemetry proved");
                moved = false;
            }
            if (tick == 350 || tick == 385) {
                var port = tick == 350 ? route.startPort() : route.terminalPort();
                check(cbi.pressPort(console, port, tick, false).accepted(), "CBI 操表拒绝 " + port);
            }
            CbiWorld.tickLevel(level, tick);
            graph.tickPoints(false);
            check(cbi.hostOnline() && cbi.field.missing().isEmpty(), "CBI 失联 " + cbi.field.missing());
            if (motor.moving()) moved = true;
            var proof = cbi.engine.signalFeedbackValue(start);
            if (opened < 0 && proof.hasOpenAspectProof()) {
                check(x.levels().getOrDefault("U1", 0) >= 30 && x.levels().getOrDefault("U2", 0) >= 30,
                        "CBI X 缺双黄实际灯位");
                check(moved && motor.locked() && motor.proof() == TurnoutLogic.Position.REVERSE,
                        "CBI 未锁闭 17 号岔");
                exerciseContender(plan, tick, () -> {
                    check(cbi.hostOnline(), "第一台因冲突离线");
                    check(cbi.engine.isSectionLocked(route.sections().getFirst()),
                            "第二台改变第一台区段锁闭");
                    check(motor.locked() && x.levels().getOrDefault("U1", 0) >= 30
                                    && x.levels().getOrDefault("U2", 0) >= 30,
                            "第二台清掉第一台开灯或道岔锁闭");
                });
                opened = tick;
            }
            if (opened >= 0 && cbi.engine.sectionOccupiedValue(route.sections().getFirst())
                    == LogicGraph.Value.ON) {
                check(!TrainSignalCollector.collectOccupiedSegments(car.train).isEmpty(),
                        "CBI 缺少轮对占用");
                entered = true;
                if (proof.hasRedOrBlueProof() && x.levels().getOrDefault("H", 0) >= 30) {
                    stopped = true;
                    break;
                }
            }
        }
        check(opened >= 0, "CBI 未开放 " + cbi.engine.lastReason() + " " + x.levels());
        check(entered && stopped, "CBI 压入未关闭 " + x.levels());
        var cancel = cbi.pressComboPorts(console,zone.port(StandardPorts.Role.ZQA),route.startPort(),780,false);
        var active = cbi.engine.activeRoute(route.id()).orElseThrow();
        check(!cancel.accepted() && active.enteredRoute
                        && active.phase == cn.kycraft.kuayue.interlocking.cbi.CbiRuntimeEngine.RoutePhase.RELEASING,
                "列车压入后应拒绝整条取消并保持分段解锁 " + cancel);
        check(cbi.engine.isSectionLocked(route.sections().getFirst()), "CBI 车下解锁");
        System.out.println("QINGHE CBI X -> S3, 17 locked, UU at " + opened + ", wheel shunt -> H");
    }

    private static InterlockingProject station() throws Exception {
        var file =
                Path.of(
                        "../../../modules/interlocking/src/test/resources/fixtures/qinghe/清河列车进路.nbt");
        var source =
                HistoricalDesignFixture.read(
                        NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
        HistoricalSurveyFixture.wireEntries(source.sheets.getFirst());
        // Retain the survey and the numbered machines, then generate current wiring.
        var p = new InterlockingProject(source.sheets, new InterlockingProject.Edits());
        for (var id : p.plan.of(InterlockingPlan.Kind.POINTS))
            p.edits.names.put(id, source.name(id));
        for (var end : p.station.ends.values()) {
            p.station.configure(end.gate(), new StationDesign.Profile(
                    StationDesign.LineLayout.DOUBLE,
                    end.use() == StationDesign.Use.UNKNOWN ? StationDesign.Use.BOTH : end.use(),
                    StationDesign.BlockEquipment.AUTO_FOUR, StationDesign.Detection.TRACK_CIRCUIT,
                    StationDesign.BlockMode.AUTOMATIC, true, false));
        }
        p.rebuild();
        return p;
    }

    private void run(Scenario scenario) throws Exception {
        boolean disconnected = scenario == Scenario.DISCONNECTED;
        var wired = Station6502.generate(station(),
                TemplateLibrary.builtin(level.getServer().getResourceManager()).values()).project();
        var p = DesignFiles.decode(DesignFiles.encode(wired));
        var board = p.edits.panels.values().iterator().next();
        zones = SwitchZones.decompose(p.plan, board.area());
        buildTrack(p);
        var plan = new RelayPlan(p);
        plant = new RelayPlant(UUID.randomUUID(), "清河", "minecraft:overworld", plan);
        RelayWorld.get(level).plants.put(plant.id, plant);
        desk =
                plant.install(
                        Kind.DESK,
                        new BlockPos(0, 80, 0),
                        Direction.SOUTH,
                        PanelSurface.width(board),
                        PanelSurface.height(board));
        var prev = desk;
        for (int i = 0; i < plan.racks; i++) {
            var unit = plant.install(Kind.RACK, new BlockPos(i * 4, 80, 10), Direction.SOUTH, 2, 3);
            plant.link(prev, unit, false);
            prev = unit;
        }
        var frame = plant.install(Kind.FRAME, new BlockPos(0, 80, 14), Direction.SOUTH, 2, 3);
        plant.link(prev, frame, false);
        plant.sim.installed.set(0, plan.list.size());
        for (var key : plan.terminals) plant.bind(frame, key);
        var index = new FieldIndex(plant.dimension);
        plant.field.rebind(index, FieldControl.get(level));
        System.out.println(
                "QINGHE drives "
                        + drives.keySet()
                        + " sections "
                        + index.segments.size()
                        + " relays "
                        + plan.list.size());
        check(
                plant.field.missing.isEmpty(),
                "失联 " + plant.field.missing.stream().map(p::name).toList());
        check(x != null, "X");
        var e = rails.get("WS_9");
        var car = carriage(graph, e, 44);
        var train = car.train;
        var a = car.getLeadingPoint();
        var b = car.getTrailingPoint();
        var collector = new BogeyCircuitConnectorDevice(TrainDeviceManager.getManager(train));
        var m = drives.get("17").rootDrive().motor;
        var id17 =
                p.plan.of(InterlockingPlan.Kind.POINTS).stream()
                        .filter(i -> p.name(i).equals("17号岔"))
                        .findFirst()
                        .orElseThrow();
        var xId = p.plan.signals.keySet().stream()
                .filter(k -> p.plan.signals.get(k).number().equals("X")).findFirst().orElseThrow();
        var lxj = plan.list.stream().filter(socket -> socket.page().member().equals("@LXJ")
                && plan.host(socket.page().owner()).equals(xId)).toList();
        check(!lxj.isEmpty(),"X 未装 LXJ");
        var trackHistory = new LinkedHashSet<UUID>();
        boolean releasedThroat = false;
        int green = -1;
        boolean moved = false, locked = false;
        log.add("tick\tinput\t17command\tphase\tstroke\tproof\tlocks\tX\tcontact\toccupied\tpanel\tX-LXJ");
        for (int t = 0; t < (disconnected ? 320 : 1200); t++) {
            if (disconnected && t == 50)
                graph.removePoint(LogicalTurnout.type(), drives.get("11").id);
            if (plant.field.rescan || t % 20 == 0)
                plant.field.rebind(
                        index = new FieldIndex(plant.dimension), FieldControl.get(level));
            graph.tickPoints(true);
            String button = t == 70 ? "X LA" : t == 105 ? "S3 LA" : "";
            if (!button.isEmpty()) press(button, t);
            index.segments.values().forEach(TrackCircuitSegment::onEarlyGlobalTick);
            collector.earlyTick(level);
            if (scenario == Scenario.SECOND_YELLOW && green >= 0) {
                if (t == green + 20) x.filaments.set("U2", Filaments.Fault.BOTH);
                if (t == green + 80) x.filaments.set("U2", Filaments.Fault.NORMAL);
            } else if (green >= 0 && t > green + 20 && a.getPosition(graph).x < 660) {
                car.travel(level, graph, 1, null, null, 3);
                LogicalTurnout.finishTravel();
                check(!car.blocked && !train.derailed, "轮对受阻 " + a.getPosition(graph));
            }
            collector.tick(level);
            plant.tick(t);
            graph.tickPoints(false);
            check(plant.sim.fault.isEmpty(), plant.sim.fault);
            var locks =
                    drives.entrySet().stream()
                            .filter(d -> d.getValue().rootDrive().motor.locked())
                            .map(Map.Entry::getKey)
                            .toList();
            if (m.stroke() > 0 && m.stroke() < PointMachine.END) moved = true;
            var lights = x.levels();
            boolean lxjUp = lxj.stream().anyMatch(socket -> plant.sim.up.get(socket.index()));
            if (disconnected) check(!lxjUp, "11 号缺失时 X-LXJ 错误吸起");
            if (disconnected)
                check(
                        lights.getOrDefault("U1", 0) < 30 && lights.getOrDefault("U2", 0) < 30,
                        "11 号缺失仍开放");
            if (green < 0
                    && lights.getOrDefault("U1", 0) >= 30
                    && lights.getOrDefault("U2", 0) >= 30) {
                check(lxjUp,"双黄亮灯前 X-LXJ 未吸起");
                green = t;
                locked = locks.containsAll(List.of("9", "11", "13", "15", "17"));
                check(moved && locked && m.proof() == TurnoutLogic.Position.REVERSE, "越过锁闭检查");
                if (!disconnected) {
                    exerciseContender(CbiPlan.compile(p, "清河"), t, () ->
                            check(m.locked()
                                            && x.levels().getOrDefault("U1", 0) >= 30
                                            && x.levels().getOrDefault("U2", 0) >= 30,
                                    "第二台清掉 6502 开灯或道岔锁闭"));
                }
            }
            var occupied = TrainSignalCollector.collectOccupiedSegments(train);
            trackHistory.addAll(occupied);
            if (locked && locks.equals(List.of("17"))) releasedThroat = true;
            var row =
                    t
                            + "\t"
                            + button
                            + "\t"
                            + plant.sim.points.getOrDefault(id17, 0)
                            + "\t"
                            + m.phase()
                            + "\t"
                            + m.stroke()
                            + "\t"
                            + m.proof()
                            + "\t"
                            + locks
                            + "\t"
                            + lights
                            + "\t"
                            + a.getPosition(graph)
                            + "\t"
                            + occupied
                            + "\t"
                            + plant.lights(desk).size();
            log.add(row + "\t" + lxjUp);
            if (scenario == Scenario.SECOND_YELLOW && green >= 0 && t >= green + 20) {
                String id = p.plan.signals.keySet().stream()
                        .filter(k -> p.plan.signals.get(k).number().equals("X")).findFirst().orElseThrow();
                var modes = plant.sim.lamps.getOrDefault(id, Map.of());
                check(!"亮".equals(modes.get("U1")) || "亮".equals(modes.get("U2")),
                        "失去第二黄后改送单黄 " + row);
                check(m.locked(), "断丝丢失进路锁闭 " + row);
                if (t >= green + 60)
                    check(lights.getOrDefault("H", 0) == 100 && lights.getOrDefault("U1", 0) == 0
                            && lights.getOrDefault("U2", 0) == 0, "断丝未关闭或修复后自行重开 " + row);
                if (t >= green + 140) {
                    check(!lxjUp,"断丝关闭后 X-LXJ 未落下");
                    System.out.println("QINGHE second yellow loss, route lock and repair passed");
                    return;
                }
            }
            if (t % 100 == 0 || t == green)
                System.out.println((disconnected ? "CONTROL " : "QINGHE ") + row);
            if (green < 0 && t > 350) throw new IllegalStateException("未开放 " + row);
        }
        if (disconnected) {
            check(
                    plant.field.missing.stream().map(plant.plan::name).anyMatch("11号岔"::equals),
                    "11号断线未检出");
            check(x.levels().getOrDefault("H", 0) == 100, "断线未保持红灯");
            check(a.getPosition(graph).x < 0 && trackHistory.size() == 1, "列车未停在接近区段");
            System.out.println("QINGHE disconnected 11, X " + x.levels());
            return;
        }
        check(trackHistory.size() >= 4 && releasedThroat, "轨道电路未逐段释放");
        check(a.getPosition(graph).z == 114 && b.getPosition(graph).z == 114, "未进入3道");
        check(
                !m.locked()
                        && m.proof() == TurnoutLogic.Position.REVERSE
                        && x.levels().getOrDefault("H", 0) >= 30,
                "进路未正常释放");
    }
}
