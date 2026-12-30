package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.SignalModule.LOGICAL_TURNOUT;

import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.SingleBlockEntityEdgePoint;

import cn.kycraft.lattice.create.content.train.device.*;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import org.slf4j.Logger;

import java.lang.ref.WeakReference;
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
        private PointMachine frog;
        private int last = -1, lastFrog = -1;

        private void updateFrog() {
            if (opposite == null || followers.isEmpty()) frog = null;
            else if (frog == null) frog = new PointMachine();
        }

        PointMachine actuator(boolean follower) {
            return follower && frog != null ? frog : motor;
        }

        /** Combined indication of the switch and its movable frog, in a single control circuit. */
        public PointMachine.Contacts contacts() {
            var a = motor.contacts();
            if (opposite == null) return a;
            if (frog == null) return new PointMachine.Contacts(TurnoutLogic.Position.UNKNOWN,
                    false, false, false, true, a.singleLock(), a.request());
            var b = frog.contacts();
            return new PointMachine.Contacts(
                    a.position() == b.position() ? a.position() : TurnoutLogic.Position.UNKNOWN,
                    a.locked() && b.locked(), a.motor() || b.motor(), a.moving() || b.moving(),
                    a.inhibited() || b.inhibited(), a.singleLock() || b.singleLock(), a.request());
        }

        private void disconnect() {
            motor.disconnect();
            if (frog != null) frog.disconnect();
        }

        private Drive(int slot, BlockPos pos) {
            this.slot = slot;
            this.pos = pos.immutable();
        }

        public boolean isRoot() {
            return slot == LogicalTurnout.this.slot;
        }

        public boolean active() {
            return installed && LogicalTurnout.this.active() && members.get(slot) == this
                    && (opposite == null || frog != null);
        }

        public LogicalTurnout group() {
            return LogicalTurnout.this;
        }

        private int state(PointMachine motor) {
            return motor.stroke() | motor.persistenceBits()
                    | motor.phase().ordinal() << 8
                    | (motor.cranked() ? 4096 : 0)
                    | (motor.locked() ? 8192 : 0)
                    | (motor.reversing() ? 16384 : 0)
                    | (active() ? 32768 : 0);
        }

        private void changed(TrackGraph graph) {
            int state = state(motor);
            int other = frog == null ? -1 : state(frog);
            if (last == state && lastFrog == other) return;
            lastFrog = other;
            last = state;
            graph.markDirty();
            if (installed) updateBlock(pos, this);
            for (var p : followers) updateBlock(p, this);
        }
    }

    private static final Logger LOGGER = LogUtils.getLogger();

    private record PassingRef(WeakReference<Train> ref, boolean registered) {}

    private final Map<UUID, Integer> passing = new HashMap<>();
    private final Map<UUID, PassingRef> passingRefs = new HashMap<>();
    private static final Set<Train> derail = Collections.newSetFromMap(new IdentityHashMap<>());
    private SwitchGeometry fan;
    private TrackNodeLocation opposite;
    // Guard the unbuilt end as well. Never let Create choose a free exit through half a slip.
    private final AxleJunction missingEnd = (g, from, owner, axle) -> null;

    /** True after the first machine is installed on a two-by-two, four-curve track block. */
    public boolean doubleSlip() {
        return opposite != null;
    }

    private LogicalTurnout peer(TrackGraph graph) {
        return opposite != null && AxleJunction.Index.get(graph, opposite) instanceof LogicalTurnout other
                ? other : null;
    }

    private void refreshSlip(TrackGraph graph) {
        TrackNodeLocation next = null;
        if (online && fan != null && fan.count() == 1 && DoubleSlip.shortStem(fan)) {
            var server = ServerLifecycleHooks.getCurrentServer();
            var level = server == null ? null : server.getLevel(site.dimension);
            if (level == null || !level.hasChunkAt(DoubleSlip.center(fan))) {
                if (fan.stem().equals(opposite)) next = opposite;
            } else if (DoubleSlip.matches(level, graph, fan)) next = fan.stem();
        }
        if (!Objects.equals(opposite, next)) {
            if (opposite != null) AxleJunction.Index.remove(graph, opposite, missingEnd);
            opposite = next;
            for (var drive : members.values()) {
                drive.updateFrog();
                drive.last = -1;
            }
            graph.markDirty();
        }
        if (opposite != null && AxleJunction.Index.get(graph, opposite) == null)
            AxleJunction.Index.put(graph, opposite, missingEnd);
    }

    private boolean occupied(TrackGraph graph) {
        var other = peer(graph);
        return !passing.isEmpty() || other != null && !other.passing.isEmpty();
    }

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

    /** Logical normal (定位) exit index, or -1 before installation. */
    public int normalExit() {
        return site == null ? -1 : expectedNormal;
    }

    /**
     * Construction-state change of the normal exit. Only allowed while no train occupies the
     * turnout and every machine is seated and unlocked. The blades keep their physical position;
     * only the normal/reverse labelling of each drive is remapped.
     *
     * @return empty on success, otherwise the reason it was refused
     */
    public String setNormalExit(TrackGraph graph, int exit) {
        var shape = geometry(graph);
        if (!active() || shape == null) return "道岔未联网或几何已变化";
        if (exit < 0 || exit > shape.count()) return "无此出口";
        if (exit == expectedNormal) return "";
        if (occupied(graph)) return "道岔上有车占用";
        var machines = drives(graph);
        for (var m : machines)
            if (m == null) return "须装齐全部转辙机后才能改定位";
            else if (!m.canRemap())
                return "转辙机未处于解锁静止状态";
        var frog = rootDrive().frog;
        if (frog != null && (!frog.canRemap() || frog.proof() != rootDrive().motor.proof()))
            return "心轨未到位或已锁闭";
        int open = SwitchGeometry.open(machines, expectedNormal);
        if (open < 0) return "尖轨未到位";
        for (int i = 0; i < machines.length; i++)
            machines[i].reseat((open <= i) != (exit <= i));
        if (frog != null) frog.reseat(open != exit);
        expectedNormal = exit;
        fan = shape.withNormal(exit);
        for (var d : members.values()) d.changed(graph);
        graph.markDirty();
        return "";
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

    public static void clearPendingDerails() {
        derail.clear();
    }

    public int passingCount() {
        return passing.size();
    }

    public boolean isPassing(UUID trainId) {
        return passing.containsKey(trainId);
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
        t.members.put(slot, t.new Drive(slot, pos));
        t.refreshSlip(graph);
        // The two edge points share one stem. Leave space between them even on a one-block edge.
        var nodes = Couple.create(t.site, shape.stem());
        t.setLocation(
                nodes,
                Math.min(.5, graph.getConnection(nodes.map(graph::locateNode)).getLength()
                        / (t.doubleSlip() ? 3 : 2)));
        graph.addPoint(type(), t);
        AxleJunction.Index.put(graph, t.site, t);
        return t;
    }

    String check(int index, BlockPos pos) {
        if (index < 0 || index >= expectedCount) return "岔点已改变，请重新选择";
        if (rootDrive() == null && (!blockEntityPos.equals(pos) || index != slot))
            return "请在 " + blockEntityPos.toShortString() + " 补装原方向首台主机";
        var previous = members.get(index);
        if (doubleSlip() && previous != null && previous.installed
                && !previous.followers.isEmpty() && !previous.followers.contains(pos))
            return "本端已装齐尖轨机和心轨机，请切换至另一端";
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
            if (current != null) {
                next.followers.addAll(current.followers);
                next.frog = current.frog;
            }
            members.put(index, next);
            current = next;
        } else if (!current.pos.equals(pos)) current.followers.add(pos.immutable());
        current.updateFrog();
        g.markDirty();
        return current;
    }

    void detach(TrackGraph g, int index, BlockPos pos) {
        var d = members.get(index);
        if (d == null) return;
        if (d.pos.equals(pos)) {
            d.installed = false;
            d.disconnect();
            if (index == slot) for (var other : members.values()) other.disconnect();
        } else d.followers.remove(pos);
        d.updateFrog();
        if (!d.installed && d.followers.isEmpty()) members.remove(index);
        d.changed(g);
        if (members.isEmpty()) g.removePoint(type(), id);
        g.markDirty();
    }

    public SwitchGeometry geometry(TrackGraph graph) {
        if (!fits(graph) && site != null) fan = SwitchGeometry.find(graph, site);
        if (fan != null && fan.count() != expectedCount) return null;
        if (fan != null && fan.normal() != expectedNormal) fan = fan.withNormal(expectedNormal);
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
        prunePassing(graph);
        online = geometry(graph) != null;
        refreshSlip(graph);
        if (!active()) {
            for (var d : members.values()) d.disconnect();
        } else if (!doubleSlip()) {
            SwitchGeometry.move(drives(graph), fan.normal());
        } else {
            var drive = rootDrive();
            if (!drive.active() || occupied(graph)) drive.disconnect();
            else {
                drive.frog.command(drive.motor.contacts().request());
                drive.motor.tick();
                drive.frog.tick();
            }
        }
        for (var d : members.values()) d.changed(graph);
    }

    public void prunePassing(TrackGraph graph) {
        if (passing.isEmpty()) return;
        var railways = Create.RAILWAYS;
        var it = passing.entrySet().iterator();
        while (it.hasNext()) {
            UUID trainId = it.next().getKey();
            Train registeredTrain = railways == null ? null : railways.trains.get(trainId);
            PassingRef tracked = passingRefs.get(trainId);
            Train train = registeredTrain;
            if (train == null && tracked != null && !tracked.registered()) {
                train = tracked.ref().get();
            }
            if (train == null
                    || train.derailed
                    || train.graph != graph
                    || train.carriages.isEmpty()
                    || !isTrainNearSite(train, site)) {
                it.remove();
                passingRefs.remove(trainId);
                graph.markDirty();
            }
        }
    }

    private static boolean isTrainNearSite(Train train, TrackNodeLocation site) {
        if (site == null) return false;
        var center = site.getLocation();
        for (var carriage : train.carriages) {
            for (CarriageBogey bogey : carriage.bogeys) {
                if (bogey == null) continue;
                var lead = bogey.leading();
                var trail = bogey.trailing();
                if (lead != null && lead.edge != null
                        && (site.equals(lead.edge.node1.getLocation())
                                || site.equals(lead.edge.node2.getLocation()))) return true;
                if (trail != null && trail.edge != null
                        && (site.equals(trail.edge.node1.getLocation())
                                || site.equals(trail.edge.node2.getLocation()))) return true;
                var leadDim =
                        lead != null && lead.edge != null
                                ? lead.edge.node1.getLocation().dimension
                                : null;
                var trailDim =
                        trail != null && trail.edge != null
                                ? trail.edge.node1.getLocation().dimension
                                : null;
                var dim = leadDim != null ? leadDim : trailDim;
                if (dim != null && !site.dimension.equals(dim)) continue;
                var pos = bogey.getAnchorPosition();
                if (pos != null && pos.distanceToSqr(center) <= 64.0 * 64.0) return true;
            }
        }
        return false;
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
        if (doubleSlip()) {
            var other = peer(graph);
            if (other == null || !other.linked(graph) || !site.equals(other.opposite)
                    || !other.rootDrive().active()
                    || rootDrive().contacts().position() == TurnoutLogic.Position.UNKNOWN
                    || other.rootDrive().contacts().position() == TurnoutLogic.Position.UNKNOWN
                    || !facing && fan.exits().indexOf(from) != open) return null;
        }
        int exit = facing ? open : fan.exits().indexOf(from);
        var train = owner.getTrain();
        var history = passing.get(train.id);
        if (exit < 0 || history != null && (history != exit || open != history)) {
            owner.notifyAxlePassage(
                    (o, b) -> {
                        passing.remove(train.id);
                        passingRefs.remove(train.id);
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
                    if (axle.direction() > 0 ? axle.reverseReference() : axle.forwardReference()) {
                        passing.remove(train.id);
                        passingRefs.remove(train.id);
                    } else if (axle.direction() > 0
                            ? axle.forwardReference()
                            : axle.reverseReference()) {
                        passing.put(train.id, exit);
                        boolean reg =
                                Create.RAILWAYS != null
                                        && Create.RAILWAYS.trains.containsKey(train.id);
                        passingRefs.put(train.id, new PassingRef(new WeakReference<>(train), reg));
                    }
                },
                true);
        return facing ? fan.exits().get(exit) : fan.stem();
    }

    private void offline() {
        removed = true;
        for (var d : members.values()) d.disconnect();
    }

    @Override
    public void invalidate(LevelAccessor level) {
        super.invalidate(level);
        offline();
    }

    @Override
    public void onRemoved(TrackGraph graph) {
        offline();
        if (site != null) AxleJunction.Index.remove(graph, site, this);
        if (opposite != null) {
            AxleJunction.Index.remove(graph, opposite, missingEnd);
            var other = peer(graph);
            if (other != null && site.equals(other.opposite) && AxleJunction.Index.get(graph, site) == null)
                AxleJunction.Index.put(graph, site, other.missingEnd);
        }
    }

    @Override
    public void write(CompoundTag t, HolderLookup.Provider r, DimensionPalette d) {
        super.write(t, r, d);
        if (site == null) return;
        t.putInt("Pairs", expectedCount);
        t.putInt("Normal", expectedNormal);
        t.put("Site", site.write(d));
        if (opposite != null) t.put("SlipEnd", opposite.write(d));
        t.putInt("Slot", slot);
        var units = new ListTag();
        for (var unit : members.values()) {
            var entry = new CompoundTag();
            entry.putInt("Slot", unit.slot);
            entry.putLong("Pos", unit.pos.asLong());
            entry.putBoolean("Installed", unit.installed);
            entry.put("Motor", unit.motor.save());
            if (unit.frog != null) entry.put("Frog", unit.frog.save());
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
        opposite = t.contains("SlipEnd", Tag.TAG_COMPOUND)
                ? TrackNodeLocation.read(t.getCompound("SlipEnd"), d) : null;
        slot = t.contains("Slot", Tag.TAG_INT) ? t.getInt("Slot") : -1;
        members.clear();
        var seen = new HashSet<Integer>();
        for (var raw : t.getList("Drives", Tag.TAG_COMPOUND)) {
            var e = (CompoundTag) raw;
            int index = e.getInt("Slot");
            if (!e.contains("Slot", Tag.TAG_INT) || !e.contains("Pos", Tag.TAG_LONG)
                    || index < 0 || index >= expectedCount || index >= SwitchGeometry.MAX_DRIVES) {
                LOGGER.warn("Ignoring invalid turnout drive slot {} at {}", index, site);
                continue;
            }
            if (!seen.add(index)) {
                members.remove(index);
                LOGGER.warn("Discarding conflicting drives for slot {} at {}", index, site);
                continue;
            }
            var unit = new Drive(index, BlockPos.of(e.getLong("Pos")));
            unit.installed = e.getBoolean("Installed");
            unit.motor.load(e.getCompound("Motor"));
            for (long pos : e.getLongArray("Followers")) unit.followers.add(BlockPos.of(pos));
            unit.updateFrog();
            if (unit.frog != null) unit.frog.load(e.getCompound("Frog"));
            members.put(unit.slot, unit);
        }
        passing.clear();
        passingRefs.clear();
        var inside = t.getCompound("Inside");
        for (var key : inside.getAllKeys()) {
            try {
                int exit = inside.getInt(key);
                if (inside.contains(key, Tag.TAG_INT) && exit >= 0 && exit <= expectedCount)
                    passing.put(UUID.fromString(key), exit);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("Ignoring malformed train UUID '{}' in LogicalTurnout Inside NBT", key);
            }
        }
    }
}
