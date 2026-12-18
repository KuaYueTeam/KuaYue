package cn.kycraft.kuayue.interlocking.signal;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.*;
import com.simibubi.create.content.trains.schedule.condition.ScheduledDelay;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.track.*;

import net.minecraft.core.*;
import net.minecraft.gametest.framework.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public class ChangZhuGameTest {
    record Stop(String name, int x, List<Integer> lanes) {}

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 11000)
    public static void jingguangPassengerRun(GameTestHelper helper) {
        var site = new Site(helper);
        site.buildGradually();
        helper.onEachTick(site::observe);
    }

    static class Site extends StationSurveyGameTest.Site {
        final Path data = Path.of(System.getenv("KUAYUE_CHANGZHU_DATA"));
        final Path out = Path.of("changzhu");
        final List<Stop> stations = new ArrayList<>();
        final List<String> trace =
                new ArrayList<>(List.of("tick,从发车起游戏秒,累计实驶方块,速度kmh,前轮局部X,前轮局部Z,事件"));
        StationBlockEntity origin, destination;
        Train train;
        int departureTick, nextStop = 1;
        net.minecraft.world.phys.Vec3 previous;
        double travelled, peak;

        Site(GameTestHelper test) {
            super(test, 6000);
        }

        @Override
        BlockPos rail(int x, int z) {
            return base.offset(x, 0, z);
        }

        List<String[]> table(String name) {
            try (var lines = Files.lines(data.resolve(name + ".tsv"))) {
                return lines.skip(1).map(line -> line.split("\t")).toList();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        void placeRail(BlockPos pos) {
            var chunk = new net.minecraft.world.level.ChunkPos(pos);
            if (level.setChunkForced(chunk.x, chunk.z, true)) forced.add(chunk);
            if (level.getBlockState(pos).getBlock() instanceof ITrackBlock) return;
            level.setBlockAndUpdate(pos.below(), Blocks.ANDESITE.defaultBlockState());
            level.setBlockAndUpdate(
                    pos,
                    AllBlocks.TRACK.getDefaultState().setValue(TrackBlock.SHAPE, TrackShape.XO));
        }

        BlockPos end(String[] row, boolean second) {
            return rail(
                            Integer.parseInt(row[second ? 3 : 1]),
                            Integer.parseInt(row[second ? 4 : 2]))
                    .above(Integer.parseInt(row[second ? 6 : 5]));
        }

        void buildGradually() {
            var batches = new TreeMap<Integer, List<String[]>>();
            for (var edge : table("track"))
                batches.computeIfAbsent(
                                Math.floorDiv(Integer.parseInt(edge[1]), 96),
                                x -> new ArrayList<>())
                        .add(edge);
            buildNext(batches.values().iterator());
        }

        void buildNext(Iterator<List<String[]>> batches) {
            if (!batches.hasNext()) {
                furniture();
                for (var stop : List.of(stations.getFirst(), stations.getLast())) {
                    var chunk = new net.minecraft.world.level.ChunkPos(rail(stop.x, 0));
                    for (int z = -2; z <= 2; z++) {
                        if (level.setChunkForced(chunk.x, chunk.z + z, true))
                            forced.add(
                                    new net.minecraft.world.level.ChunkPos(chunk.x, chunk.z + z));
                    }
                }
                test.runAfterDelay(20, this::mountSignals);
                test.runAfterDelay(45, this::devices);
                test.runAfterDelay(105, this::assemble);
                test.runAfterDelay(145, this::depart);
                return;
            }
            var edges = batches.next();
            layBatch(edges);
            test.runAfterDelay(
                    12,
                    () -> {
                        for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
                        forced.clear();
                        buildNext(batches);
                    });
        }

        void mountSignals() {
            for (var row : table("signals")) {
                int x = Integer.parseInt(row[2]),
                        z = Integer.parseInt(row[3]),
                        y = Integer.parseInt(row[4]);
                var targetRail = rail(x, z).above(y);
                var chunk = new net.minecraft.world.level.ChunkPos(targetRail);
                level.getChunk(chunk.x - 1, chunk.z);
                level.getChunk(chunk.x + 1, chunk.z);
                boolean east = row[5].equals("1");
                var mount = rail(x, Integer.parseInt(row[6])).above(y + 1);
                require(
                        !(level.getBlockState(mount.below()).getBlock() instanceof ITrackBlock),
                        row[0] + " free signal foundation " + mount);
                require(
                        !(level.getBlockState(mount).getBlock() instanceof ITrackBlock),
                        row[0] + " free signal mount " + mount);
                var type =
                        row[1].equals("entry")
                                ? SignalModule.STATION_ENTRY
                                : SignalModule.STATION_EXIT;
                if (level.isEmptyBlock(mount.below()))
                    level.setBlockAndUpdate(mount.below(), Blocks.ANDESITE.defaultBlockState());
                level.setBlockAndUpdate(mount, type.getBlock().getEntry().defaultBlockState());
                var be =
                        (com.simibubi.create.foundation.blockEntity.SmartBlockEntity)
                                level.getBlockEntity(mount);
                var target =
                        be.getBehaviour(
                                com.simibubi.create.content.trains.track.TrackTargetingBehaviour
                                        .TYPE);
                RailTestTrack.bind(level, mount, targetRail, target, true);
                var loc = target.determineGraphLocation();
                require(loc != null, row[0] + " signal target " + targetRail);
                if (east != (loc.edge.getSecond().getX() > loc.edge.getFirst().getX()))
                    RailTestTrack.bind(level, mount, targetRail, target, false);
            }
        }

        void build() {
            layBatch(table("track"));
            furniture();
        }

        void layBatch(List<String[]> connections) {
            var straight = new HashSet<BlockPos>();
            for (var edge : connections) {
                var a = end(edge, false);
                var b = end(edge, true);
                require(b.getX() > a.getX(), edge[0] + " schematic leg direction");
                straight.add(a);
                straight.add(b);
                if (a.getZ() == b.getZ() && a.getY() == b.getY())
                    for (int dx = 1; dx < b.getX() - a.getX(); dx++) straight.add(a.east(dx));
            }
            straight.forEach(this::placeRail);
            for (var edge : connections) {
                var a = end(edge, false);
                var b = end(edge, true);
                if (a.getZ() != b.getZ() || a.getY() != b.getY()) curve(a, b);
            }
        }

        void furniture() {
            for (var row : table("platform")) {
                int x = Integer.parseInt(row[1]),
                        z = Integer.parseInt(row[2]),
                        side = Integer.parseInt(row[3]);
                for (int dx = -6; dx < 6; dx++)
                    for (int k = 2; k <= 4; k++) {
                        var p = rail(x + dx, z + side * k);
                        level.setBlockAndUpdate(p.below(), Blocks.ANDESITE.defaultBlockState());
                        level.setBlockAndUpdate(
                                p,
                                k == 2
                                        ? Blocks.SMOOTH_SANDSTONE.defaultBlockState()
                                        : Blocks.SMOOTH_STONE.defaultBlockState());
                    }
            }
            var marks = new ArrayList<String>(List.of("站,断面世界X,轨面Y,断面世界Z"));
            for (var row : table("stop")) {
                int x = Integer.parseInt(row[1]);
                var lanes = Arrays.stream(row[2].split(",")).map(Integer::parseInt).toList();
                stations.add(new Stop(row[0], x, lanes));
                for (int dx = -144; dx <= 144; dx++)
                    for (int z = lanes.getFirst() - 52; z <= lanes.getLast() + 52; z++)
                        level.setBlock(
                                rail(x + dx, z).below(3),
                                Blocks.BLACK_CONCRETE.defaultBlockState(),
                                2);
                var center = rail(x, 0);
                marks.add(row[0] + "," + center.getX() + "," + center.getY() + "," + center.getZ());
                var signPos = rail(x, lanes.getFirst() - 5);
                level.setBlockAndUpdate(signPos.below(), Blocks.STONE_BRICKS.defaultBlockState());
                level.setBlockAndUpdate(signPos, Blocks.BIRCH_SIGN.defaultBlockState());
                var sign = (SignBlockEntity) level.getBlockEntity(signPos);
                for (boolean front : List.of(true, false))
                    sign.setText(
                            sign.getText(front).setMessage(1, Component.literal(row[0] + "站")),
                            front);
            }
            save("车站坐标.csv", marks);
            var spawn = rail(stations.getFirst().x, -5).above(2);
            level.setDefaultSpawnPos(spawn, 90);
            level.getGameRules().getRule(GameRules.RULE_SPAWN_RADIUS).set(0, level.getServer());
            level.setDayTime(1000);
        }

        void devices() {
            // Check the persisted Create connections at both ends of every curve.
            for (var edge : table("track")) {
                var a = end(edge, false);
                var b = end(edge, true);
                if (a.getZ() == b.getZ() && a.getY() == b.getY()) {
                    for (int dx = 0; dx <= b.getX() - a.getX(); dx++)
                        require(
                                level.getBlockState(a.east(dx)).getBlock() instanceof ITrackBlock,
                                edge[0] + " straight rail " + a.east(dx));
                    continue;
                }
                require(
                        level.getBlockEntity(a) instanceof TrackBlockEntity ta
                                && ta.getConnections().containsKey(b),
                        edge[0] + " forward curve");
                require(
                        level.getBlockEntity(b) instanceof TrackBlockEntity tb
                                && tb.getConnections().containsKey(a),
                        edge[0] + " reverse curve");
            }
            int[] published = {16, 5, 5, 4, 5, 5, 6, 15};
            for (int i = 0; i < published.length; i++) {
                var s = stations.get(i);
                var lanes = new ArrayList<Integer>();
                for (int z = -112; z <= 112; z++)
                    if (level.getBlockState(rail(s.x, z)).getBlock() instanceof ITrackBlock)
                        lanes.add(z);
                require(
                        lanes.equals(s.lanes) && lanes.size() == published[i],
                        s.name + " station cross section " + lanes);
            }
            origin = station(stations.getFirst());
            destination = station(stations.getLast());
        }

        StationBlockEntity station(Stop s) {
            var target = rail(s.x + 3, s.name.equals("株洲") ? -16 : 0);
            var p = target.above().north(2);
            level.setBlockAndUpdate(p.below(), Blocks.STONE_BRICKS.defaultBlockState());
            level.setBlockAndUpdate(p, AllBlocks.TRACK_STATION.getDefaultState());
            var station = (StationBlockEntity) level.getBlockEntity(p);
            var track = (ITrackBlock) level.getBlockState(target).getBlock();
            boolean west =
                    track.getTrackAxes(level, target, level.getBlockState(target)).getFirst().x < 0;
            RailTestTrack.bind(level, p, target, station.edgePoint, west);
            return station;
        }

        void save(String name, List<String> rows) {
            try {
                Files.createDirectories(out);
                Files.write(out.resolve(name), rows);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        void assemble() {
            origin.getStation().name = "长沙 · 演示始发";
            destination.getStation().name = "株洲 · 演示终到";
            require(origin.enterAssemblyMode(null), "长沙组装模式");
            var direction = origin.getAssemblyDirection();
            require(direction == Direction.WEST, "车头须朝株洲");
            var first = origin.edgePoint.getGlobalPosition().above().relative(direction);
            for (int i = 0; i <= 7; i++) {
                var p = first.relative(direction, i);
                if (i == 0 || i == 7)
                    level.setBlockAndUpdate(
                            p,
                            AllBlocks.SMALL_BOGEY
                                    .getDefaultState()
                                    .setValue(
                                            BlockStateProperties.HORIZONTAL_AXIS,
                                            Direction.Axis.X));
                for (int z = -1; z <= 1; z++) {
                    var floor = p.above().south(z);
                    level.setBlockAndUpdate(floor, Blocks.GREEN_CONCRETE.defaultBlockState());
                    if (Math.abs(z) == 1 || i == 0 || i == 7)
                        level.setBlockAndUpdate(
                                floor.above(),
                                (i % 3 == 1 ? Blocks.GREEN_CONCRETE : Blocks.GLASS)
                                        .defaultBlockState());
                    level.setBlockAndUpdate(floor.above(2), Blocks.IRON_BLOCK.defaultBlockState());
                }
            }
            level.setBlockAndUpdate(
                    first.above(),
                    AllBlocks.TRAIN_CONTROLS
                            .getDefaultState()
                            .setValue(BlockStateProperties.HORIZONTAL_FACING, direction));
            level.setBlockAndUpdate(
                    first.above().relative(direction),
                    AllBlocks.BLAZE_BURNER
                            .getDefaultState()
                            .setValue(
                                    BlazeBurnerBlock.HEAT_LEVEL,
                                    BlazeBurnerBlock.HeatLevel.SMOULDERING));
            level.addFreshEntity(
                    new SuperGlueEntity(
                            level,
                            new AABB(first.north())
                                    .minmax(
                                            new AABB(
                                                    first.relative(direction, 7)
                                                            .south()
                                                            .above(3)))));
            origin.assemble(UUID.randomUUID());
            origin.exitAssemblyMode();
        }

        void depart() {
            train = origin.getStation().getPresentTrain();
            require(train != null && train.hasForwardConductor(), "长沙始发实车与司机");
            require(
                    train.navigation.findPathTo(destination.getStation(), Double.MAX_VALUE) != null,
                    "株洲到发线可达");
            train.name = Component.literal("长株演示客车");
            var go = new DestinationInstruction();
            go.getData().putString("Text", destination.getStation().name);
            train.runtime.setSchedule(
                    new Schedule(
                            List.of(new ScheduleEntry(go, List.of(List.of(new ScheduledDelay())))),
                            false,
                            0),
                    false);
            departureTick = (int) test.getTick();
        }

        void observe() {
            if (train == null) return;
            var pos = train.carriages.getFirst().getLeadingPoint().getPosition(train.graph);
            int tick = (int) test.getTick();
            double x = pos.x - base.getX(), z = pos.z - base.getZ();
            var event = "";
            if (previous == null) event = "长沙始发";
            else travelled += pos.distanceTo(previous);
            previous = pos;
            peak = Math.max(peak, Math.abs(train.speed));
            if (nextStop < stations.size() - 1 && x >= stations.get(nextStop).x + .5) {
                var s = stations.get(nextStop++);
                require(
                        s.lanes.stream().anyMatch(lane -> Math.abs(z - lane - .5) < .15)
                                && train.speed > 0,
                        s.name + "通过已核对的站场股道 z=" + z);
                event = s.name + "通过";
            }
            boolean arrived =
                    train.getCurrentStation() == destination.getStation()
                            && Math.abs(train.speed) < 1e-6;
            if (arrived) event = "株洲停车";
            if (tick % 5 == 0 || !event.isEmpty())
                trace.add(
                        String.format(
                                Locale.ROOT,
                                "%d,%.2f,%.3f,%.3f,%.3f,%.3f,%s",
                                tick,
                                (tick - departureTick) / 20d,
                                travelled,
                                Math.abs(train.speed) * 72,
                                x,
                                z,
                                event));
            if (!arrived) return;
            require(
                    nextStop == stations.size() - 1
                            && travelled > 4000
                            && peak > 0
                            && Math.abs(z + 15.5) < .15,
                    "沿途通过六站并在株洲停车");
            save("实车运行.csv", trace);
            System.out.printf(
                    Locale.ROOT,
                    "CHANGZHU ARRIVAL %.2f m, %.2f km/h peak, %.2f game seconds%n",
                    travelled,
                    peak * 72,
                    (tick - departureTick) / 20d);
            for (var chunk : forced) level.setChunkForced(chunk.x, chunk.z, false);
            train = null;
            test.succeed();
        }
    }
}
