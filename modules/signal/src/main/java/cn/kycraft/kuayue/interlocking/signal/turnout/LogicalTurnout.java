package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.SignalModule.LOGICAL_TURNOUT;

import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;

import cn.kycraft.lattice.create.content.train.device.*;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.util.*;

/** One graph point on the common stem. Independent drives are channels of this point. */
public final class LogicalTurnout extends SingleBlockEntityEdgePoint implements AxleJunction {
    public TrackNodeLocation site;
    private int slot;
    final Map<Integer, Drive> members = new TreeMap<>();

    public final class Drive {
        public final int slot;
        public final BlockPos pos;
        public final PointMachine motor = new PointMachine();
        final Set<BlockPos> followers = new HashSet<>();
        private boolean installed = true;
        private int last = -1;

        private Drive(int slot, BlockPos pos) {
            this.slot = slot;
            this.pos = pos.immutable();
        }

        public boolean isRoot() {
            return slot == LogicalTurnout.this.slot;
        }

        public boolean active() {
            return installed && LogicalTurnout.this.active() && members.get(slot) == this;
        }

        public LogicalTurnout group() {
            return LogicalTurnout.this;
        }

        private void changed(TrackGraph graph) {
            int state =
                    motor.stroke()
                            | motor.phase().ordinal() << 8
                            | (motor.cranked() ? 4096 : 0)
                            | (motor.locked() ? 8192 : 0)
                            | (motor.reversing() ? 16384 : 0)
                            | (active() ? 32768 : 0);
            if (last == state) return;
            last = state;
            graph.markDirty();
            if (installed) updateBlock(pos, this);
            for (var p : followers) updateBlock(p, this);
        }
    }

    private final Map<UUID, Integer> passing = new HashMap<>();
    private static final Set<Train> derail = Collections.newSetFromMap(new IdentityHashMap<>());
    private SwitchGeometry fan;
    private int expectedCount, expectedNormal;
    private PointMachine[] motors;

    private boolean fits(TrackGraph g) {
        if (fan == null) return false;
        var node = g.locateNode(site);
        if (node == null) return false;
        var links = g.getConnectionsFrom(node);
        if (links.size() != fan.count() + 2 || !links.containsKey(g.locateNode(fan.stem())))
            return false;
        for (var end : fan.exits()) if (!links.containsKey(g.locateNode(end))) return false;
        return true;
    }

    private boolean removed;
    private boolean online = true;

    public static EdgePointType<LogicalTurnout> type() {
        return LOGICAL_TURNOUT.getEdgePoint().getEntry();
    }

    public Drive drive(int index) {
        var d = members.get(index);
        return d != null && d.installed ? d : null;
    }

    public Drive rootDrive() {
        return drive(slot);
    }

    public int fitted() {
        int mask = 0;
        for (var d : members.values()) if (d.active()) mask |= 1 << d.slot;
        return mask;
    }

    public boolean active() {
        return !removed && online && site != null && rootDrive() != null;
    }

    public boolean linked(TrackGraph graph) {
        return active() && graph.getPoint(type(), id) == this;
    }

    public static LogicalTurnout at(TrackGraph graph, TrackNodeLocation site) {
        if (AxleJunction.Index.get(graph, site) instanceof LogicalTurnout point
                && !point.removed
                && graph.getPoint(type(), point.id) == point) return point;
        for (var t : graph.getPoints(type())) if (!t.removed && site.equals(t.site)) return t;
        return null;
    }

    public static void finishTravel() {
        for (var train : derail) if (!train.derailed) train.crash();
        derail.clear();
    }

    public static LogicalTurnout install(
            TrackGraph graph, SwitchGeometry shape, int slot, BlockPos pos, UUID id) {
        if (slot < 0 || slot >= shape.count()) throw new IllegalArgumentException("无此可动轨");

        if (at(graph, shape.site()) != null) throw new IllegalStateException("岔点已有主机");
        var t = new LogicalTurnout();
        t.setId(id);
        t.setType(type());
        t.fan = shape;
        t.expectedCount = shape.count();
        t.expectedNormal = shape.normal();
        t.site = shape.site();
        t.slot = slot;
        t.blockEntityPos = pos.immutable();
        t.blockEntityDimension = t.site.dimension;
        var nodes = Couple.create(t.site, shape.stem());
        t.setLocation(
                nodes,
                Math.min(.5, graph.getConnection(nodes.map(graph::locateNode)).getLength() / 2));
        t.members.put(slot, t.new Drive(slot, pos));
        graph.addPoint(type(), t);
        AxleJunction.Index.put(graph, t.site, t);
        return t;
    }

    String check(int index, BlockPos pos) {
        if (index < 0 || index >= expectedCount) return "岔点已改变，请重新选择";
        if (rootDrive() == null && (!blockEntityPos.equals(pos) || index != slot))
            return "请在 " + blockEntityPos.toShortString() + " 补装原方向首台主机";
        var previous = members.get(index);
        if (previous != null && !previous.installed && !previous.pos.equals(pos))
            return "请在 " + previous.pos.toShortString() + " 补装本方向主机";
        return "";
    }

    Drive register(TrackGraph g, int index, BlockPos pos) {
        var error = check(index, pos);
        if (!error.isEmpty()) throw new IllegalStateException(error);
        var current = members.get(index);
        if (current == null || !current.installed) {
            var next = new Drive(index, pos);
            if (current != null) next.followers.addAll(current.followers);
            members.put(index, next);
            current = next;
        } else if (!current.pos.equals(pos)) current.followers.add(pos.immutable());
        g.markDirty();
        return current;
    }

    void detach(TrackGraph g, int index, BlockPos pos) {
        var d = members.get(index);
        if (d == null) return;
        if (d.pos.equals(pos)) {
            d.installed = false;
            d.motor.disconnect();
            if (index == slot) for (var other : members.values()) other.motor.disconnect();
        } else d.followers.remove(pos);
        if (!d.installed && d.followers.isEmpty()) members.remove(index);
        d.changed(g);
        if (members.isEmpty()) g.removePoint(type(), id);
        g.markDirty();
    }

    public SwitchGeometry geometry(TrackGraph graph) {
        if (!fits(graph) && site != null) fan = SwitchGeometry.find(graph, site);
        if (fan != null && (fan.count() != expectedCount || fan.normal() != expectedNormal))
            return null;
        return fan;
    }

    private PointMachine[] drives(TrackGraph graph) {
        if (motors == null || motors.length != fan.count()) motors = new PointMachine[fan.count()];
        var machines = motors;
        Arrays.fill(machines, null);

        for (var d : members.values()) if (d.active()) machines[d.slot] = d.motor;
        return machines;
    }

    @Override
    public void tick(TrackGraph graph, boolean pre) {
        if (!pre || site == null || removed) return;
        if (AxleJunction.Index.get(graph, site) != this) {
            AxleJunction.Index.put(graph, site, this);
            fan = null;
        }
        online = geometry(graph) != null;
        if (active()) SwitchGeometry.move(drives(graph), fan.normal());
        else for (var d : members.values()) d.motor.disconnect();
        for (var d : members.values()) d.changed(graph);
    }

    private void updateBlock(BlockPos pos, Drive drive) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        var level = server.getLevel(blockEntityDimension);
        if (level != null
                && level.hasChunkAt(pos)
                && level.getBlockEntity(pos) instanceof LogicalTurnoutBlockEntity be)
            be.sync(drive);
    }

    @Override
    public TrackNodeLocation select(
            TrackGraph graph,
            TrackNodeLocation from,
            TrainDeviceManager owner,
            AxleReference axle) {
        if (!active() || graph.getPoint(type(), id) != this || geometry(graph) == null) return null;
        var machines = drives(graph).clone();
        for (var m : machines) if (m == null) return null;
        int open = SwitchGeometry.open(machines, fan.normal());
        boolean facing = from.equals(fan.stem());
        int exit = facing ? open : fan.exits().indexOf(from);
        var train = owner.getTrain();
        var history = passing.get(train.id);
        if (exit < 0 || history != null && (history != exit || open != history)) {
            owner.notifyAxlePassage(
                    (o, b) -> {
                        passing.remove(train.id);
                        derail.add(train);
                    },
                    true);
            return null;
        }
        var shape = fan;
        owner.notifyAxlePassage(
                (o, b) -> {
                    if (!facing && open != exit) {
                        for (int i = 0; i < machines.length; i++) {
                            boolean required = shape.needsReverse(i, exit);
                            if (machines[i].stroke() != (required ? PointMachine.END : 0))
                                machines[i].runThrough(required);
                        }
                        graph.markDirty();
                    }
                    if (axle == null) return;
                    if (axle.direction() > 0 ? axle.reverseReference() : axle.forwardReference())
                        passing.remove(train.id);
                    else if (axle.direction() > 0
                            ? axle.forwardReference()
                            : axle.reverseReference()) passing.put(train.id, exit);
                },
                true);
        return facing ? fan.exits().get(exit) : fan.stem();
    }

    private void offline() {
        removed = true;
        for (var d : members.values()) d.motor.disconnect();
    }

    @Override
    public void invalidate(LevelAccessor level) {
        offline();
        super.invalidate(level);
    }

    @Override
    public void onRemoved(TrackGraph graph) {
        offline();
        if (site != null) AxleJunction.Index.remove(graph, site, this);
    }

    @Override
    public void write(CompoundTag t, HolderLookup.Provider r, DimensionPalette d) {
        super.write(t, r, d);
        if (site == null) return;
        t.putInt("Pairs", expectedCount);
        t.putInt("Normal", expectedNormal);
        t.put("Site", site.write(d));
        t.putInt("Slot", slot);
        var units = new ListTag();
        for (var unit : members.values()) {
            var entry = new CompoundTag();
            entry.putInt("Slot", unit.slot);
            entry.putLong("Pos", unit.pos.asLong());
            entry.putBoolean("Installed", unit.installed);
            entry.put("Motor", unit.motor.save());
            entry.putLongArray(
                    "Followers", unit.followers.stream().mapToLong(BlockPos::asLong).toArray());
            units.add(entry);
        }
        t.put("Drives", units);
        var inside = new CompoundTag();
        passing.forEach((u, i) -> inside.putInt(u.toString(), i));
        t.put("Inside", inside);
    }

    @Override
    public void read(
            CompoundTag t, HolderLookup.Provider r, boolean migration, DimensionPalette d) {
        super.read(t, r, migration, d);
        if (!t.contains("Site")) return;
        expectedCount = t.getInt("Pairs");
        expectedNormal = t.getInt("Normal");
        site = TrackNodeLocation.read(t.getCompound("Site"), d);
        slot = t.getInt("Slot");
        members.clear();
        for (var raw : t.getList("Drives", Tag.TAG_COMPOUND)) {
            var e = (CompoundTag) raw;
            var unit = new Drive(e.getInt("Slot"), BlockPos.of(e.getLong("Pos")));
            unit.installed = e.getBoolean("Installed");
            unit.motor.load(e.getCompound("Motor"));
            for (long pos : e.getLongArray("Followers")) unit.followers.add(BlockPos.of(pos));
            members.put(unit.slot, unit);
        }
        passing.clear();
        var inside = t.getCompound("Inside");
        for (var key : inside.getAllKeys()) passing.put(UUID.fromString(key), inside.getInt(key));
    }
}
