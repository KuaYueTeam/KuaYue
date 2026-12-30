package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.cbi.CbiWorld;
import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulator;
import cn.kycraft.kuayue.interlocking.signal.turnout.LogicalTurnout;

import net.minecraft.server.level.ServerLevel;

import java.util.*;
import java.util.function.Consumer;

/**
 * One server-thread field circuit per dimension. A plan, a console and a read contact have no
 * output rights. An installed machine requests a whole set of physical outputs at once.
 * Reconstructible from the commissioned CBI machines and wired relay frames on level load.
 */
public final class FieldControl {
    /** All interlocking technologies in a dimension must use this same circuit. */
    public static FieldControl get(ServerLevel level) {
        return RelayWorld.get(level).control;
    }

    /** Lazy shared snapshot for one topology change, before either machine type can sample or drive. */
    public static final class Scan {
        private final String dimension;
        private FieldIndex index;
        private final List<Proposal> current = new ArrayList<>();
        private final List<Proposal> pending = new ArrayList<>();

        private Scan(String dimension) {
            this.dimension = dimension;
        }

        public FieldIndex index() {
            if (index == null) index = new FieldIndex(dimension);
            return index;
        }

        public void add(Proposal p, boolean commissioned, Runnable finish) {
            (commissioned ? current : pending).add(p);
            p.onChange = finish;
        }
    }

    private long circuitGeneration;

    /** Settle restored connections before newcomers and before either technology starts sampling. */
    public static Scan refresh(ServerLevel level, long now) {
        var world = RelayWorld.get(level);
        long generation = TrackInsulator.circuitGeneration();
        if (world.control.circuitGeneration != generation) {
            world.control.circuitGeneration = generation;
            RelayWorld.markRescan(level);
        }
        var scan = new Scan(level.dimension().location().toString());
        for (var plant : world.plants.values()) {
            var field = plant.field;
            if (plant.units.isEmpty() || plant.bindings.isEmpty()) continue;
            if (!field.rescan && !(retry(now, plant.id) && (!field.missing.isEmpty()
                    || field.control.conflict().isPresent()))) continue;
            var next = field.proposal(scan.index(), plant.bindings.keySet());
            scan.current.add(next);
        }
        CbiWorld.get(level).scan(level, now, scan);
        world.control.reconcile(scan.current);
        world.control.connect(scan.pending);
        return scan;
    }

    /** Stagger fallback checks. Topology events still wake all affected circuits immediately. */
    public static boolean retry(long now, UUID machine) {
        return Math.floorMod(now, 200) == Math.floorMod(machine.hashCode(), 200);
    }

    /** Only station controls on this bus drive the cabinet. Feedback uses the opposite path. */
    static String blockDrive(ChannelKey channel) {
        if (channel.local() != null || !channel.boundary().startsWith("cbi_64d:")) return null;
        return switch (channel.slot()) {
            case "field:bsa", "field:fua", "field:sga", "field:jsbj", "field:fsbj" -> channel.boundary();
            default -> null;
        };
    }

    public enum Kind { RELAY, CBI }

    private record Machine(Kind kind, UUID id) {}
    private enum Type { LAMPS, TURNOUT, TRACK, TERMINAL, BLOCK_BUS }
    private record Resource(Type type, String address) {}
    private record Output(Resource resource, Object device) {}

    /** Bound to exactly one incarnation of a machine, including when a USB replacement reuses its ID. */
    public static final class Connection {
        private final Machine machine;
        private final Consumer<Proposal> apply;
        private FieldControl network;
        private Proposal grant;
        private String fault;

        public Connection(Kind kind, UUID id) {
            this(kind, id, p -> {});
        }

        public Connection(Kind kind, UUID id, Consumer<Proposal> apply) {
            machine = new Machine(Objects.requireNonNull(kind), Objects.requireNonNull(id));
            this.apply = Objects.requireNonNull(apply);
        }

        public Proposal propose(Map<String, Object> resolved) {
            return new Proposal(this, resolved);
        }

        public Optional<String> conflict() {
            return Optional.ofNullable(fault);
        }

        /** A duplicate field connection is a wiring indication, never a power cut. */
        public Optional<String> duplicate() {
            return network == null || grant == null ? Optional.empty() : network.check(grant);
        }

        /** Share the physical detector contacts with read-only connections. */
        public void publishDetector(String key, ConfiguredSignal signal, LampFeed feed) {
            if (canWrite(key, signal)) network.detectors.put(signal, new Detector(this, feed));
        }

        /** A detached lamp or a missing writer has no proved aspect. */
        public LampFeed detector(ConfiguredSignal signal) {
            var detector = network == null ? null : network.detectors.get(signal);
            return detector == null ? null : detector.feed();
        }

        /** The live grant must name this very device instance, not just a reusable survey key. */
        public boolean canWrite(String key, Object device) {
            var output = grant == null ? null : grant.outputs.get(key);
            return output != null && device != null && output.device == device;
        }

        public boolean granted() {
            return grant != null;
        }

        public boolean hasContact(String key) {
            return grant != null && (grant.outputs.containsKey(key) || grant.protectedSections.contains(key));
        }

        /** Withdraw changed outputs before granting any replacement, including during a remap. */
        private void revokeExcept(Proposal next) {
            if (grant == null) return;
            for (var entry : grant.outputs.entrySet()) {
                var key = entry.getKey();
                var out = entry.getValue();
                var retained = next == null ? null : next.outputs.get(key);
                if (retained == null || retained.device != out.device || !retained.resource.equals(out.resource))
                    reset(key, out.device);
            }
            grant = null;
        }

        private void reset(String key, Object device) {
            if (!canWrite(key, device)) return;
            if (device instanceof ConfiguredSignal signal) {
                var detector = network.detectors.get(signal);
                if (detector != null && detector.writer() == this) network.detectors.remove(signal);
            }
            // Unplugging one source must not send a clearing command through another live source.
            if (network.shared(this, device)) return;
            if (device instanceof ConfiguredSignal signal) signal.levels(Map.of());
            else if (device instanceof LogicalTurnout.Drive drive) drive.motor.command(0);
            else if (device instanceof TrackCircuitSegment segment) segment.codes(Map.of());
        }

        /** Remove a single conductor while retaining the machine's other live contacts. */
        public void disconnect(String key) {
            if (network == null) return;
            var current = network.installed.get(machine);
            if (current == null || current.source != this) return;
            var out = current.outputs.get(key);
            if (out == null) return;
            reset(key, out.device);
            current.outputs.remove(key);
            if (current.outputs.values().stream().noneMatch(o -> o.resource.equals(out.resource)))
                network.remove(out.resource, machine);
        }

        /** Disconnect this machine, idempotently. A superseded machine has nothing left to reset. */
        public void close() {
            revokeExcept(null);
            if (network != null) {
                var current = network.installed.get(machine);
                if (current != null && current.source == this) network.unregister(current);
                network = null;
            }
            fault = null;
        }
    }

    /** All input bindings plus the subset capable of driving the world or a local block interface. */
    public static final class Proposal {
        private final Connection source;
        private final Map<String, Object> resolved;
        private final Map<String, Output> outputs = new LinkedHashMap<>();
        private final Set<String> protectedSections = new HashSet<>();
        private final Map<Resource, Set<Integer>> slots = new HashMap<>();
        private String invalid;
        private boolean submitted;
        private Runnable onChange = () -> {};

        private void publish() {
            source.apply.accept(this);
            onChange.run();
        }

        private Proposal(Connection source, Map<String, Object> resolved) {
            this.source = source;
            this.resolved = Map.copyOf(resolved);
        }

        public Map<String, Object> resolved() {
            return resolved;
        }

        /** Request the entire physical actuator or complete circuit code map if it is present. */
        public void drive(String key) {
            var device = resolved.get(key);
            if (device == null) return;
            if (device instanceof ConfiguredSignal signal)
                add(key, Type.LAMPS, signal.id, 0, device);
            else if (device instanceof LogicalTurnout.Drive drive)
                add(key, Type.TURNOUT, drive.group().id, drive.slot, device);
            else if (device instanceof TrackCircuitSegment segment)
                add(key, Type.TRACK, segment.id(), 0, device);
            else invalid = key;
        }

        /** Keep a section contact for local route locking. Only drive() connects a code output. */
        public void protect(String key) {
            if (submitted) throw new IllegalStateException("现场接线已经提交");
            if (resolved.get(key) instanceof TrackCircuitSegment) protectedSections.add(key);
        }

        /** Request the station side of a local terminal, independent of the remote station. */
        public void terminal(String key, UUID id) {
            add(key, Type.TERMINAL, id, 0, null);
        }

        /** Request the named control bus. The corresponding feedback is independently readable. */
        public void blockBus(String key, String address) {
            add(key, Type.BLOCK_BUS, address, 0, null);
        }

        private void add(String key, Type type, Object id, int slot, Object device) {
            if (submitted) throw new IllegalStateException("现场输出已经提交");
            if (id == null) {
                invalid = key;
                return;
            }
            var resource = new Resource(type, id.toString());
            // A plan may list each physical turnout drive once.
            if (!slots.computeIfAbsent(resource, k -> new HashSet<>()).add(slot)
                    || outputs.putIfAbsent(key, new Output(resource, device)) != null)
                invalid = key;
        }
    }

    private record Detector(Connection writer, LampFeed feed) {}
    private final Map<ConfiguredSignal, Detector> detectors = new IdentityHashMap<>();

    private boolean shared(Connection source, Object device) {
        if (device == null) return false;
        for (var p : installed.values()) {
            if (p.source == source || p.source.grant != p) continue;
            for (var other : p.outputs.values()) if (other.device == device) return true;
        }
        return false;
    }

    private final Map<Machine, Proposal> installed = new HashMap<>();
    private final Map<Resource, Set<Machine>> writers = new HashMap<>();

    private void remove(Resource resource, Machine owner) {
        var group = writers.get(resource);
        if (group != null && group.remove(owner) && group.isEmpty()) writers.remove(resource);
    }

    private void unregister(Proposal p) {
        installed.remove(p.source.machine);
        for (var out : p.outputs.values()) remove(out.resource, p.source.machine);
    }

    private void register(Proposal p) {
        p.submitted = true;
        p.source.network = this;
        installed.put(p.source.machine, p);
        for (var out : p.outputs.values())
            writers.computeIfAbsent(out.resource, k -> new HashSet<>()).add(p.source.machine);
    }

    /** Return the first duplicate for the wiring indication, including aliases within a plan. */
    public Optional<String> check(Proposal p) {
        if (p.invalid != null) return Optional.of(p.invalid);
        for (var e : p.outputs.entrySet()) {
            var others = writers.get(e.getValue().resource);
            if (others != null && (others.size() > 1 || !others.contains(p.source.machine)))
                return Optional.of(e.getKey());
        }
        return Optional.empty();
    }

    /** A replacement must name the exact live connection. A stale host cannot take it over by UUID. */
    public void replace(Connection previous, Proposal next) {
        if (next.source.network != null && next.source.network != this)
            throw new IllegalStateException("联锁机已有其他现场接线");
        if (previous != null && (!previous.machine.equals(next.source.machine)
                || previous.network != null && previous.network != this))
            throw new IllegalStateException("现场联锁机编号不符");
        var current = installed.get(next.source.machine);
        if (current != null && current.source != previous)
            throw new IllegalStateException("现场联锁机编号重复");
        if (next.invalid != null) throw new IllegalStateException("本机输出定义重复或无效 " + next.invalid);
        if (previous != null) previous.close();
        register(next);
        next.source.fault = null;
        next.source.grant = next;
        next.publish();
    }

    /**
     * Replace the complete set of changed connections before publishing the scan. Independent
     * machines can drive the same device. Within one machine every output needs a unique target.
     */
    public void reconcile(Collection<Proposal> changes) {
        if (changes.isEmpty()) return;
        var seen = new HashSet<Machine>();
        for (var p : changes) {
            var current = installed.get(p.source.machine);
            if (p.source.network != null && p.source.network != this
                    || !seen.add(p.source.machine) || current != null && current.source != p.source)
                throw new IllegalStateException("现场联锁机编号重复");
        }
        for (var p : changes) {
            var old = installed.get(p.source.machine);
            if (old != null) unregister(old);
        }
        changes.forEach(this::register);
        for (var p : changes) {
            p.source.fault = p.invalid;
            p.source.revokeExcept(p.invalid == null ? p : null);
        }
        for (var p : changes) if (p.invalid == null) p.source.grant = p;
        for (var p : changes) p.publish();
    }

    /** Separate machines may share wiring. Malformed aliases inside one plan remain invalid. */
    public void connect(Collection<Proposal> pending) {
        for (var p : pending) {
            if (p.invalid == null) replace(null, p);
            else {
                p.source.fault = p.invalid;
                p.publish();
            }
        }
    }
}
